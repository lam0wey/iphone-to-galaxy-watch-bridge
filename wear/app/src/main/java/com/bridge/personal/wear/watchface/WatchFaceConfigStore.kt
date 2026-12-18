package com.bridge.personal.wear.watchface

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class WatchFaceConfig(
    val style: String = "modular",
    val theme: String = "oled_black",
    val accentHex: String = "#38BDF8",
    val font: String = "rounded",
    val timeScale: Float = 1.0f,
    val showSeconds: Boolean = true,
    val use24Hour: Boolean = true,
    val topSlot: String = "date",
    val leftSlot: String = "steps",
    val rightSlot: String = "hr",
    val updatedAtMs: Long = 0L
)

object WatchFaceConfigStore {
    private const val PREFS_NAME = "bridge_watchface_config"
    private const val KEY_JSON = "config_json"

    @Volatile
    var cachedConfig: WatchFaceConfig? = null
        private set

    private val _configFlow = MutableStateFlow(WatchFaceConfig())
    val configFlow: StateFlow<WatchFaceConfig> = _configFlow.asStateFlow()

    fun parseConfigJson(obj: JSONObject): WatchFaceConfig {
        val rawHex = obj.optString("accentHex", "#38BDF8").trim()
        val validHex = if (Regex("^#[0-9A-Fa-f]{6}$").matches(rawHex)) rawHex else "#38BDF8"
        val scale = obj.optDouble("timeScale", 1.0).toFloat().coerceIn(0.75f, 1.35f)
        return WatchFaceConfig(
            style = obj.optString("style", "modular").ifBlank { "modular" },
            theme = obj.optString("theme", "oled_black").ifBlank { "oled_black" },
            accentHex = validHex,
            font = obj.optString("font", "rounded").ifBlank { "rounded" },
            timeScale = scale,
            showSeconds = obj.optBoolean("showSeconds", true),
            use24Hour = obj.optBoolean("use24Hour", true),
            topSlot = obj.optString("topSlot", "date").ifBlank { "date" },
            leftSlot = obj.optString("leftSlot", "steps").ifBlank { "steps" },
            rightSlot = obj.optString("rightSlot", "hr").ifBlank { "hr" },
            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
        )
    }

    fun saveFromJson(context: Context, obj: JSONObject): WatchFaceConfig {
        val parsed = parseConfigJson(obj)
        cachedConfig = parsed
        _configFlow.value = parsed
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, obj.toString())
            .apply()
        return parsed
    }

    fun load(context: Context): WatchFaceConfig {
        cachedConfig?.let { return it }
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
        val parsed = if (raw.isNullOrBlank()) {
            WatchFaceConfig()
        } else {
            runCatching { parseConfigJson(JSONObject(raw)) }.getOrDefault(WatchFaceConfig())
        }
        cachedConfig = parsed
        _configFlow.value = parsed
        return parsed
    }
}
