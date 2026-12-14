package com.bridge.personal.wear.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGattCharacteristic
import android.util.Log
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AncsNotification(
    val uid: Int,
    val categoryId: Int,
    val flags: Int,
    val appId: String,
    val title: String,
    val subtitle: String,
    val message: String,
    val date: String,
    val receivedAtMs: Long = System.currentTimeMillis()
) {
    val hasPositiveAction: Boolean get() = (flags and 0x08) != 0
    val hasNegativeAction: Boolean get() = (flags and 0x10) != 0
    val isSilent: Boolean get() = (flags and 0x01) != 0
    val isImportant: Boolean get() = (flags and 0x02) != 0
}

/**
 * Apple Notification Center Service (ANCS) GATT client.
 * Parses Notification Source events, requests full attributes via Control Point,
 * and reassembles fragmented Data Source packets.
 */
@SuppressLint("MissingPermission")
class AncsClient(
    private val onNotificationAdded: (AncsNotification) -> Unit,
    private val onNotificationRemoved: (Int) -> Unit,
    private val writeCharacteristic: (BluetoothGattCharacteristic, ByteArray) -> Unit
) {
    companion object {
        private const val TAG = "AncsClient"

        private const val EVENT_ADDED: Byte = 0
        private const val EVENT_MODIFIED: Byte = 1
        private const val EVENT_REMOVED: Byte = 2

        private const val CMD_GET_NOTIFICATION_ATTRIBUTES: Byte = 0
        private const val CMD_PERFORM_NOTIFICATION_ACTION: Byte = 2

        private const val ATTR_APP_ID: Byte = 0
        private const val ATTR_TITLE: Byte = 1
        private const val ATTR_SUBTITLE: Byte = 2
        private const val ATTR_MESSAGE: Byte = 3
        private const val ATTR_DATE: Byte = 5

        private const val ACTION_POSITIVE: Byte = 0
        private const val ACTION_NEGATIVE: Byte = 1

        private val REQUESTED_ATTRS = byteArrayOf(
            ATTR_APP_ID,
            ATTR_TITLE,
            ATTR_SUBTITLE,
            ATTR_MESSAGE,
            ATTR_DATE
        )

        private const val MAX_BUFFER_BYTES = 16 * 1024
    }

    private var controlPointChar: BluetoothGattCharacteristic? = null
    private val lock = Any()
    private val pendingMeta = mutableMapOf<Int, Pair<Int, Int>>() // uid -> (categoryId, flags)
    private val dataBuffer = ByteArrayOutputStream()

    fun attachCharacteristics(
        controlPoint: BluetoothGattCharacteristic
    ) {
        controlPointChar = controlPoint
        Log.i(TAG, "ANCS characteristics attached")
    }

    fun onCharacteristicChanged(uuid: java.util.UUID, value: ByteArray) {
        when (uuid) {
            BridgeUuids.ANCS_NOTIFICATION_SOURCE -> handleNotificationSource(value)
            BridgeUuids.ANCS_DATA_SOURCE -> handleDataSource(value)
        }
    }

    fun performAction(uid: Int, positive: Boolean) {
        val cp = controlPointChar ?: return
        val buf = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(CMD_PERFORM_NOTIFICATION_ACTION)
        buf.putInt(uid)
        buf.put(if (positive) ACTION_POSITIVE else ACTION_NEGATIVE)
        writeCharacteristic(cp, buf.array())
    }

    private fun handleNotificationSource(data: ByteArray) {
        if (data.size < 8) return
        val eventId = data[0]
        val eventFlags = data[1].toInt() and 0xFF
        val categoryId = data[2].toInt() and 0xFF
        val uid = ByteBuffer.wrap(data, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int

        when (eventId) {
            EVENT_ADDED, EVENT_MODIFIED -> {
                synchronized(lock) {
                    pendingMeta[uid] = categoryId to eventFlags
                }
                requestAttributes(uid)
            }
            EVENT_REMOVED -> {
                synchronized(lock) {
                    pendingMeta.remove(uid)
                }
                onNotificationRemoved(uid)
            }
        }
    }

    private fun requestAttributes(uid: Int) {
        val cp = controlPointChar ?: return
        val out = ByteArrayOutputStream()
        out.write(CMD_GET_NOTIFICATION_ATTRIBUTES.toInt())
        val uidBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(uid).array()
        out.write(uidBytes)

        for (attr in REQUESTED_ATTRS) {
            out.write(attr.toInt())
            if (attr == ATTR_TITLE || attr == ATTR_SUBTITLE || attr == ATTR_MESSAGE) {
                // Max length 256 bytes (UInt16 LE)
                out.write(0x00)
                out.write(0x01)
            }
        }
        writeCharacteristic(cp, out.toByteArray())
    }

    private fun handleDataSource(chunk: ByteArray) {
        synchronized(lock) {
            if (dataBuffer.size() + chunk.size > MAX_BUFFER_BYTES) {
                Log.w(TAG, "ANCS dataBuffer overflow, resetting")
                dataBuffer.reset()
            }
            dataBuffer.write(chunk)
            tryParseBufferedAttributes()
        }
    }

    private fun tryParseBufferedAttributes() {
        while (true) {
            val bytes = dataBuffer.toByteArray()
            if (bytes.size < 5) return
            if (bytes[0] != CMD_GET_NOTIFICATION_ATTRIBUTES) {
                dataBuffer.reset()
                return
            }

            val uid = ByteBuffer.wrap(bytes, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
            var offset = 5
            val attrs = mutableMapOf<Byte, String>()

            while (attrs.size < REQUESTED_ATTRS.size) {
                if (offset + 3 > bytes.size) return // Wait for next BLE packet
                val attrId = bytes[offset]
                val len = ((bytes[offset + 1].toInt() and 0xFF) or ((bytes[offset + 2].toInt() and 0xFF) shl 8))
                offset += 3
                if (offset + len > bytes.size) return // Wait for remaining payload
                attrs[attrId] = String(bytes, offset, len, Charsets.UTF_8)
                offset += len
            }

            // Successfully parsed full notification; keep any trailing bytes for next message
            val remaining = if (offset < bytes.size) bytes.copyOfRange(offset, bytes.size) else ByteArray(0)
            dataBuffer.reset()
            if (remaining.isNotEmpty()) dataBuffer.write(remaining)

            val (categoryId, flags) = pendingMeta.remove(uid) ?: (0 to 0)
            onNotificationAdded(
                AncsNotification(
                    uid = uid,
                    categoryId = categoryId,
                    flags = flags,
                    appId = attrs[ATTR_APP_ID].orEmpty(),
                    title = attrs[ATTR_TITLE].orEmpty(),
                    subtitle = attrs[ATTR_SUBTITLE].orEmpty(),
                    message = attrs[ATTR_MESSAGE].orEmpty(),
                    date = attrs[ATTR_DATE].orEmpty()
                )
            )
        }
    }
}
