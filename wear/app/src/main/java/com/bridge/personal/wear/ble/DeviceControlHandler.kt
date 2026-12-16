package com.bridge.personal.wear.ble

import android.content.Context
import android.os.StatFs
import android.provider.Settings
import org.json.JSONObject

/**
 * Handles remote watch management commands from iPhone:
 * brightness, screen timeout (persisted across restarts when WRITE_SETTINGS is granted),
 * and free storage reporting.
 */
object DeviceControlHandler {
    private const val PREFS = "bridge_device_prefs"
    private const val KEY_TIMEOUT_MS = "screen_timeout_ms"
    private const val KEY_BRIGHTNESS = "screen_brightness"
    private const val KEY_ECO_MODE = "eco_mode"

    fun isEcoMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ECO_MODE, false)

    fun applySavedSettings(context: Context) {
        if (!Settings.System.canWrite(context)) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_TIMEOUT_MS)) {
            val ms = prefs.getInt(KEY_TIMEOUT_MS, 15000).coerceIn(5000, 60000)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms)
        }
        if (prefs.contains(KEY_BRIGHTNESS)) {
            val br = prefs.getInt(KEY_BRIGHTNESS, 140).coerceIn(10, 255)
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, br)
        }
    }

    fun handleCommand(context: Context, payload: ByteArray): ByteArray {
        val obj = JSONObject(String(payload, Charsets.UTF_8))
        val action = obj.optString("action")
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
                    prefs.edit().putInt(KEY_BRIGHTNESS, value).apply()
                } else {
                    ok = false
                    message = "WRITE_SETTINGS not granted"
                }
            }
            "setScreenTimeout" -> {
                val ms = obj.optInt("value", 15000).coerceIn(5000, 60000)
                if (Settings.System.canWrite(context)) {
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms)
                    prefs.edit().putInt(KEY_TIMEOUT_MS, ms).apply()
                } else {
                    ok = false
                    message = "WRITE_SETTINGS not granted"
                }
            }
            "setEcoMode" -> {
                val enabled = obj.optBoolean("value", false)
                prefs.edit().putBoolean(KEY_ECO_MODE, enabled).apply()
            }
        }

        val stat = StatFs(context.filesDir.absolutePath)
        val freeMb = stat.availableBytes / (1024 * 1024)
        val totalMb = stat.totalBytes / (1024 * 1024)
        val currentTimeout = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
        }.getOrDefault(prefs.getInt(KEY_TIMEOUT_MS, 15000))

        return JSONObject().apply {
            put("ok", ok)
            put("message", message)
            put("freeStorageMb", freeMb)
            put("totalStorageMb", totalMb)
            put("canWriteSettings", Settings.System.canWrite(context))
            put("screenTimeoutMs", currentTimeout)
            put("ecoMode", isEcoMode(context))
        }.toString().toByteArray(Charsets.UTF_8)
    }
}
