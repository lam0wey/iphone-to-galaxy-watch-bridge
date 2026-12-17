package com.bridge.personal.wear.ble

import android.content.Context
import java.io.File

/**
 * Stores the latest compressed iOS BridgeBackupBundle locally on Watch
 * so iPhone can zero-touch auto-restore after a Sideloadly reinstall.
 */
object WatchBackupStore {
    const val MAX_BACKUP_BYTES = 4 * 1024 * 1024

    fun isValidBackupPayload(payload: ByteArray): Boolean =
        payload.isNotEmpty() && payload.size <= MAX_BACKUP_BYTES

    private fun backupFile(context: Context): File {
        val dir = File(context.filesDir, "backups").apply { mkdirs() }
        return File(dir, "ios_backup.zlib")
    }

    @Synchronized
    fun saveBackup(context: Context, payload: ByteArray): Boolean {
        if (!isValidBackupPayload(payload)) return false
        return runCatching {
            val target = backupFile(context)
            val tmp = File(target.parentFile, "ios_backup.zlib.tmp")
            tmp.writeBytes(payload)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }.getOrDefault(false)
    }

    @Synchronized
    fun loadBackup(context: Context): ByteArray? {
        val file = backupFile(context)
        if (!file.exists() || file.length() <= 0L || file.length() > MAX_BACKUP_BYTES) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun hasBackup(context: Context): Boolean = backupFile(context).exists()
}
