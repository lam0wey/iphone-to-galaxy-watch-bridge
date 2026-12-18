package com.bridge.personal.wear.photos

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.bridge.personal.wear.ble.BackgroundExecutors
import com.bridge.personal.wear.ble.BridgeRepository
import com.bridge.personal.wear.ble.PacketType
import com.bridge.personal.wear.ble.PhotoTransferProgress
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Receives original, uncompressed photos byte-for-byte over BLE L2CAP CoC
 * or offline local HTTP (Personal Hotspot / local Wi-Fi) with SHA-256 verification.
 */
class PhotoReceiver(
    private val context: Context,
    private val sendL2cap: (Byte, ByteArray) -> Unit
) {
    companion object {
        private const val TAG = "PhotoReceiver"
        const val MAX_FILE_BYTES = 100L * 1024L * 1024L
        const val MIN_FREE_MARGIN_BYTES = 5L * 1024L * 1024L

        fun isValidChunkBounds(offset: Long, dataLen: Int, totalBytes: Long): Boolean {
            return offset >= 0L && dataLen >= 0 && totalBytes in 1L..MAX_FILE_BYTES &&
                offset <= totalBytes && dataLen.toLong() <= totalBytes - offset
        }

        fun isPrivateLocalHttpUrl(rawUrl: String): Boolean {
            val uri = runCatching { java.net.URI(rawUrl.trim()) }.getOrNull() ?: return false
            if (!uri.scheme.equals("http", ignoreCase = true)) return false
            val host = uri.host ?: return false
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            return when (octets[0]) {
                10 -> true
                192 -> octets[1] == 168
                172 -> octets[1] in 16..31
                169 -> octets[1] == 254
                else -> false
            }
        }

        fun naturalCompare(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a[i]
                val cb = b[j]
                if (ca.isDigit() && cb.isDigit()) {
                    var sa = i
                    while (sa < a.length && a[sa] == '0') sa++
                    var ea = i
                    while (ea < a.length && a[ea].isDigit()) ea++

                    var sb = j
                    while (sb < b.length && b[sb] == '0') sb++
                    var eb = j
                    while (eb < b.length && b[eb].isDigit()) eb++

                    val lenA = ea - sa
                    val lenB = eb - sb
                    if (lenA != lenB) return lenA.compareTo(lenB)
                    for (k in 0 until lenA) {
                        val cmp = a[sa + k].compareTo(b[sb + k])
                        if (cmp != 0) return cmp
                    }
                    if (ea - i != eb - j) return (ea - i).compareTo(eb - j)
                    i = ea
                    j = eb
                } else {
                    val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                    if (cmp != 0) return cmp
                    i++
                    j++
                }
            }
            return a.length.compareTo(b.length)
        }
    }

    private data class ActiveTransfer(
        val transferId: String,
        val fileName: String,
        val mimeType: String,
        val totalBytes: Long,
        val expectedSha256: String,
        val partFile: File,
        val finalFile: File,
        var receivedBytes: Long = 0L
    )

    private val photosDir: File by lazy {
        File(context.filesDir, "photos").apply { mkdirs() }
    }
    private val transfers = mutableMapOf<String, ActiveTransfer>()
    private val ioExecutor = BackgroundExecutors.newLittleCoreExecutor("PhotoIo")
    private val galleryOrderLock = Any()
    private var lastGalleryOrderMs = 0L

    fun listPhotos(): List<File> {
        return photosDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") }
            ?.sortedWith { a, b -> naturalCompare(a.name, b.name) }
            ?: emptyList()
    }

    fun deletePhoto(file: File): Boolean = file.delete()

    fun handleMeta(payload: ByteArray) {
        val json = JSONObject(String(payload, Charsets.UTF_8))
        val transferId = UUID.fromString(json.getString("transferId")).toString().lowercase()
        val rawName = json.getString("fileName").replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val mimeType = json.optString("mimeType", "image/jpeg")
        val sizeBytes = json.getLong("sizeBytes")
        val sha256 = json.getString("sha256").lowercase()

        if (sizeBytes !in 1L..MAX_FILE_BYTES || photosDir.usableSpace < sizeBytes + MIN_FREE_MARGIN_BYTES) {
            Log.w(TAG, "Rejected photo meta: invalid size ($sizeBytes) or low storage")
            sendAck(transferId, 0, "error")
            return
        }

        val finalFile = uniqueFile(rawName)
        val partFile = File(photosDir, "$transferId.part")
        val existingLen = if (partFile.exists()) partFile.length() else 0L

        synchronized(transfers) {
            transfers[transferId] = ActiveTransfer(
                transferId = transferId,
                fileName = finalFile.name,
                mimeType = mimeType,
                totalBytes = sizeBytes,
                expectedSha256 = sha256,
                partFile = partFile,
                finalFile = finalFile,
                receivedBytes = existingLen
            )
        }

        BridgeRepository.setPhotoProgress(
            PhotoTransferProgress(transferId, finalFile.name, existingLen, sizeBytes, "receiving")
        )
        sendAck(transferId, existingLen, "progress")
    }

    fun handleChunk(payload: ByteArray) {
        if (payload.size < 24) return
        val buf = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        val msb = buf.long
        val lsb = buf.long
        val transferId = UUID(msb, lsb).toString().lowercase()
        val offset = buf.long
        val dataLen = payload.size - 24

        val transfer = synchronized(transfers) { transfers[transferId] } ?: return
        if (!isValidChunkBounds(offset, dataLen, transfer.totalBytes)) {
            Log.w(TAG, "Rejected invalid photo chunk: offset=$offset len=$dataLen total=${transfer.totalBytes}")
            return
        }
        RandomAccessFile(transfer.partFile, "rw").use { raf ->
            raf.seek(offset)
            raf.write(payload, 24, dataLen)
        }
        transfer.receivedBytes = maxOf(transfer.receivedBytes, offset + dataLen)

        BridgeRepository.setPhotoProgress(
            PhotoTransferProgress(
                transferId,
                transfer.fileName,
                transfer.receivedBytes,
                transfer.totalBytes,
                "receiving"
            )
        )

        if (transfer.receivedBytes >= transfer.totalBytes) {
            finalizeTransfer(transfer)
        }
    }

    fun handleWifiTransferInfo(payload: ByteArray) {
        val json = JSONObject(String(payload, Charsets.UTF_8))
        val baseUrl = json.getString("url").trimEnd('/')
        if (!isPrivateLocalHttpUrl(baseUrl)) {
            Log.w(TAG, "Rejected non-local Wi-Fi transfer URL: $baseUrl")
            return
        }
        val token = json.getString("token")
        val files: JSONArray = json.getJSONArray("files")
        val sortedItems = (0 until files.length())
            .map { files.getJSONObject(it) }
            .sortedWith { o1, o2 -> naturalCompare(o1.optString("fileName"), o2.optString("fileName")) }
        val batchBaseMs = System.currentTimeMillis() + sortedItems.size * 2000L

        ioExecutor.execute {
            for ((idx, item) in sortedItems.withIndex()) {
                val transferId = UUID.fromString(item.getString("transferId")).toString().lowercase()
                val fileName = item.getString("fileName").replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val mimeType = item.optString("mimeType", "image/jpeg")
                val sizeBytes = item.getLong("sizeBytes")
                val sha256 = item.getString("sha256").lowercase()

                if (sizeBytes !in 1L..MAX_FILE_BYTES || photosDir.usableSpace < sizeBytes + MIN_FREE_MARGIN_BYTES) {
                    Log.w(TAG, "Rejected Wi-Fi photo $fileName: size=$sizeBytes")
                    sendAck(transferId, 0, "error")
                    continue
                }

                val finalFile = uniqueFile(fileName)
                val partFile = File(photosDir, "$transferId.part")
                var conn: HttpURLConnection? = null

                try {
                    conn = (URL("$baseUrl/$transferId").openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        setRequestProperty("Authorization", "Bearer $token")
                        connectTimeout = 8000
                        readTimeout = 30000
                    }

                    if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                        throw IllegalStateException("HTTP ${conn.responseCode}")
                    }

                    conn.inputStream.use { input ->
                        partFile.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var total = 0L
                            while (total < sizeBytes) {
                                val toRead = minOf(buf.size.toLong(), sizeBytes - total).toInt()
                                val n = input.read(buf, 0, toRead)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                total += n
                                BridgeRepository.setPhotoProgress(
                                    PhotoTransferProgress(transferId, finalFile.name, total, sizeBytes, "wifi")
                                )
                            }
                        }
                    }

                    val actualHash = sha256Hex(partFile)
                    if (actualHash == sha256) {
                        partFile.renameTo(finalFile)
                        exportToSystemGallery(finalFile, mimeType, explicitTimestampMs = batchBaseMs - idx * 2000L)
                        sendAck(transferId, sizeBytes, "verified")
                        BridgeRepository.setPhotoProgress(
                            PhotoTransferProgress(transferId, finalFile.name, sizeBytes, sizeBytes, "verified")
                        )
                    } else {
                        partFile.delete()
                        sendAck(transferId, 0, "error")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Wi-Fi photo download failed: ${e.message}")
                    partFile.delete()
                    sendAck(transferId, 0, "error")
                } finally {
                    conn?.disconnect()
                }
            }
        }
    }

    private fun finalizeTransfer(transfer: ActiveTransfer) {
        val actualHash = sha256Hex(transfer.partFile)
        if (actualHash == transfer.expectedSha256) {
            transfer.partFile.renameTo(transfer.finalFile)
            exportToSystemGallery(transfer.finalFile, transfer.mimeType)
            sendAck(transfer.transferId, transfer.totalBytes, "verified")
            BridgeRepository.setPhotoProgress(
                PhotoTransferProgress(transfer.transferId, transfer.fileName, transfer.totalBytes, transfer.totalBytes, "verified")
            )
            Log.i(TAG, "Photo verified lossless: ${transfer.finalFile.name}")
        } else {
            transfer.partFile.delete()
            sendAck(transfer.transferId, 0, "error")
            BridgeRepository.setPhotoProgress(
                PhotoTransferProgress(transfer.transferId, transfer.fileName, 0, transfer.totalBytes, "error")
            )
            Log.e(TAG, "SHA-256 mismatch for ${transfer.fileName}")
        }
        synchronized(transfers) {
            transfers.remove(transfer.transferId)
        }
    }

    private fun sendAck(transferId: String, receivedBytes: Long, status: String) {
        val ack = JSONObject().apply {
            put("transferId", transferId)
            put("receivedBytes", receivedBytes)
            put("status", status)
        }.toString().toByteArray(Charsets.UTF_8)
        sendL2cap(PacketType.PHOTO_ACK, ack)
    }

    private fun uniqueFile(name: String): File {
        var target = File(photosDir, name)
        if (!target.exists()) return target
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var idx = 1
        while (target.exists()) {
            target = File(photosDir, "${base}_$idx$ext")
            idx++
        }
        return target
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun exportToSystemGallery(file: File, mimeType: String, explicitTimestampMs: Long? = null) {
        runCatching {
            val timestampMs = explicitTimestampMs ?: synchronized(galleryOrderLock) {
                val now = System.currentTimeMillis()
                lastGalleryOrderMs = maxOf(now, lastGalleryOrderMs + 2000L)
                lastGalleryOrderMs
            }
            file.setLastModified(timestampMs)
            val timestampSec = timestampMs / 1000L
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Bridge")
                put(MediaStore.Images.Media.DATE_TAKEN, timestampMs)
                put(MediaStore.Images.Media.DATE_ADDED, timestampSec)
                put(MediaStore.Images.Media.DATE_MODIFIED, timestampSec)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            values.put(MediaStore.Images.Media.DATE_TAKEN, timestampMs)
            values.put(MediaStore.Images.Media.DATE_ADDED, timestampSec)
            values.put(MediaStore.Images.Media.DATE_MODIFIED, timestampSec)
            resolver.update(uri, values, null, null)
            Thread.sleep(120)
            values.clear()
            values.put(MediaStore.Images.Media.DATE_TAKEN, timestampMs)
            values.put(MediaStore.Images.Media.DATE_ADDED, timestampSec)
            values.put(MediaStore.Images.Media.DATE_MODIFIED, timestampSec)
            resolver.update(uri, values, null, null)
            Log.i(TAG, "Exported to Watch system gallery: ${file.name}")
        }.onFailure { e ->
            Log.w(TAG, "Failed to export to system gallery: ${e.message}")
        }
    }
}
