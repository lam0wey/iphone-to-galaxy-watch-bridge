package com.bridge.personal.wear.ble

import android.content.Context
import android.os.StatFs
import android.provider.Settings
import org.json.JSONObject

/**
 * Handles remote watch management commands from iPhone:
 * brightness, screen timeout (when WRITE_SETTINGS is granted), and free storage reporting.
 */
object DeviceControlHandler {

    fun handleCommand(context: Context, payload: ByteArray): ByteArray {
        val obj = JSONObject(String(payload, Charsets.UTF_8))
        val action = obj.optString("action")
        var ok = true
        var message = "ok"

        when (action) {
            "setBrightness" -> {
                val value = obj.optInt("value", 128).coerceIn(10, 255)
                if (Settings.System.canWrite(context)) {
                    Settings.System.putInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
                } else {
                    ok = false
                    message = "WRITE_SETTINGS not granted"
                }
            }
            "setScreenTimeout" -> {
                val ms = obj.optInt("value", 15000).coerceIn(5000, 60000)
                if (Settings.System.canWrite(context)) {
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms)
                } else {
                    ok = false
                    message = "WRITE_SETTINGS not granted"
                }
            }
        }

        val stat = StatFs(context.filesDir.absolutePath)
        val freeMb = stat.availableBytes / (1024 * 1024)
        val totalMb = stat.totalBytes / (1024 * 1024)

        return JSONObject().apply {
            put("ok", ok)
            put("message", message)
            put("freeStorageMb", freeMb)
            put("totalStorageMb", totalMb)
            put("canWriteSettings", Settings.System.canWrite(context))
        }.toString().toByteArray(Charsets.UTF_8)
    }
}
