package com.bridge.personal.wear.tiles

import android.content.Context
import androidx.wear.tiles.TileService
import com.bridge.personal.wear.ble.BridgeRepository
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class TileVitalPoint(
    val id: String,
    val inRange: Boolean,
    val position: Float
)

data class WatchTileSnapshot(
    val totalSteps: Int = 0,
    val activeCalories: Int = 0,
    val distanceMeters: Int = 0,
    val updatedAtMs: Long = 0L,
    val energyScore: Int = 0,
    val energyLabel: String = "Нет данных",
    val sleepMinutes: Int = 0,
    val sleepScore: Int = 0,
    val restingHrBpm: Int = 0,
    val latestHrBpm: Int = 0,
    val vo2Max: Double = 0.0,
    val vo2MaxLevel: String = "—",
    val vitalsOutOfRange: Int = 0,
    val vitalsItems: List<TileVitalPoint> = emptyList(),
    val waterMl: Int = 0,
    val waterGoalMl: Int = 2200,
    val stepsGoal: Int = 10000,
    val caloriesGoal: Int = 500,
    val dayKey: String = "",
    val sleepDeepPct: Float = 0f,
    val sleepLightPct: Float = 0f,
    val sleepRemPct: Float = 0f,
    val sleepAwakePct: Float = 0f,
    val lastWorkoutType: String = "",
    val lastWorkoutMins: Int = 0,
    val lastWorkoutKcal: Int = 0,
    val lastWorkoutAvgHr: Int = 0
)

object WatchTileStore {
    private const val PREFS = "bridge_tile_snapshot"
    private const val KEY_JSON = "latest_summary_json"
    private const val KEY_PENDING_WATER = "pending_water_events"

    @Volatile
    private var cachedSnapshot: WatchTileSnapshot? = null

    fun currentDayKey(nowMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy_MM_dd", Locale.US).format(Date(nowMs))
    }

    fun parseHealthSummaryJson(
        obj: JSONObject,
        existing: WatchTileSnapshot = WatchTileSnapshot()
    ): WatchTileSnapshot {
        val vitalsArray = obj.optJSONArray("vitalsItems")
        val vitals = if (vitalsArray != null) {
            buildList {
                for (i in 0 until vitalsArray.length()) {
                    val item = vitalsArray.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    val inRange = item.optBoolean("inRange", true)
                    val pos = item.optDouble("position", 0.5).toFloat().coerceIn(0.08f, 0.92f)
                    add(TileVitalPoint(id = id, inRange = inRange, position = pos))
                }
            }
        } else {
            existing.vitalsItems
        }

        return WatchTileSnapshot(
            totalSteps = obj.optInt("totalSteps", existing.totalSteps),
            activeCalories = obj.optInt("activeCalories", existing.activeCalories),
            distanceMeters = obj.optInt("distanceMeters", existing.distanceMeters),
            updatedAtMs = obj.optLong("updatedAtMs", existing.updatedAtMs),
            energyScore = obj.optInt("energyScore", existing.energyScore),
            energyLabel = obj.optString("energyLabel", existing.energyLabel).ifBlank { existing.energyLabel },
            sleepMinutes = obj.optInt("sleepMinutes", existing.sleepMinutes),
            sleepScore = obj.optInt("sleepScore", existing.sleepScore),
            restingHrBpm = obj.optInt("restingHrBpm", existing.restingHrBpm),
            latestHrBpm = obj.optInt("latestHrBpm", existing.latestHrBpm),
            vo2Max = obj.optDouble("vo2Max", existing.vo2Max),
            vo2MaxLevel = obj.optString("vo2MaxLevel", existing.vo2MaxLevel).ifBlank { existing.vo2MaxLevel },
            vitalsOutOfRange = obj.optInt("vitalsOutOfRange", existing.vitalsOutOfRange),
            vitalsItems = vitals,
            waterMl = obj.optInt("waterMl", existing.waterMl),
            waterGoalMl = obj.optInt("waterGoalMl", existing.waterGoalMl).coerceAtLeast(500),
            stepsGoal = obj.optInt("stepsGoal", existing.stepsGoal).coerceAtLeast(1000),
            caloriesGoal = obj.optInt("caloriesGoal", existing.caloriesGoal).coerceAtLeast(100),
            dayKey = obj.optString("dayKey", existing.dayKey).ifBlank { currentDayKey() },
            sleepDeepPct = obj.optDouble("sleepDeepPct", existing.sleepDeepPct.toDouble()).toFloat().coerceIn(0f, 1f),
            sleepLightPct = obj.optDouble("sleepLightPct", existing.sleepLightPct.toDouble()).toFloat().coerceIn(0f, 1f),
            sleepRemPct = obj.optDouble("sleepRemPct", existing.sleepRemPct.toDouble()).toFloat().coerceIn(0f, 1f),
            sleepAwakePct = obj.optDouble("sleepAwakePct", existing.sleepAwakePct.toDouble()).toFloat().coerceIn(0f, 1f),
            lastWorkoutType = obj.optString("lastWorkoutType", existing.lastWorkoutType),
            lastWorkoutMins = obj.optInt("lastWorkoutMins", existing.lastWorkoutMins),
            lastWorkoutKcal = obj.optInt("lastWorkoutKcal", existing.lastWorkoutKcal),
            lastWorkoutAvgHr = obj.optInt("lastWorkoutAvgHr", existing.lastWorkoutAvgHr)
        )
    }

    fun applyMidnightResetIfNeeded(snapshot: WatchTileSnapshot, todayKey: String = currentDayKey()): WatchTileSnapshot {
        if (snapshot.dayKey.isNotBlank() && snapshot.dayKey != todayKey) {
            return snapshot.copy(
                totalSteps = 0,
                activeCalories = 0,
                distanceMeters = 0,
                waterMl = 0,
                dayKey = todayKey
            )
        }
        return if (snapshot.dayKey.isBlank()) snapshot.copy(dayKey = todayKey) else snapshot
    }

    fun saveFromHealthSummaryJson(context: Context, obj: JSONObject): WatchTileSnapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prev = loadRawSnapshot(prefs)
        val parsed = parseHealthSummaryJson(obj, prev)
        prefs.edit().putString(KEY_JSON, toJson(parsed).toString()).apply()
        return parsed
    }

    fun load(context: Context): WatchTileSnapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = loadRawSnapshot(prefs)
        val base = applyMidnightResetIfNeeded(raw)
        if (base != raw) {
            prefs.edit().putString(KEY_JSON, toJson(base).toString()).apply()
        }
        val localHr = BridgeRepository.latestHeartRate.value
        return if (localHr > 0) base.copy(latestHrBpm = localHr) else base
    }

    fun incrementLocalWater(context: Context, deltaMl: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = applyMidnightResetIfNeeded(loadRawSnapshot(prefs))
        val updated = current.copy(
            waterMl = (current.waterMl + deltaMl).coerceAtLeast(0),
            updatedAtMs = System.currentTimeMillis()
        )
        prefs.edit().putString(KEY_JSON, toJson(updated).toString()).apply()
    }

    @Synchronized
    fun enqueuePendingWater(context: Context, deltaMl: Int): JSONObject {
        incrementLocalWater(context, deltaMl)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val event = JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("deltaMl", deltaMl)
            .put("timestampMs", System.currentTimeMillis())
        val arr = runCatching { JSONArray(prefs.getString(KEY_PENDING_WATER, "[]")) }.getOrElse { JSONArray() }
        arr.put(event)
        prefs.edit().putString(KEY_PENDING_WATER, arr.toString()).apply()
        return event
    }

    @Synchronized
    fun getPendingWaterEvents(context: Context): List<JSONObject> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY_PENDING_WATER, "[]")) }.getOrElse { JSONArray() }
        return List(arr.length()) { i -> arr.optJSONObject(i) }.filterNotNull()
    }

    @Synchronized
    fun removePendingWaterEvent(context: Context, id: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY_PENDING_WATER, "[]")) }.getOrElse { JSONArray() }
        val next = JSONArray()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") != id) next.put(obj)
        }
        prefs.edit().putString(KEY_PENDING_WATER, next.toString()).apply()
    }

    fun requestTileUpdate(context: Context, serviceClass: Class<out TileService>) {
        val updater = runCatching { TileService.getUpdater(context) }.getOrNull() ?: return
        runCatching { updater.requestUpdate(serviceClass) }
    }

    fun requestAllTileUpdates(context: Context) {
        val updater = runCatching { TileService.getUpdater(context) }.getOrNull() ?: return
        runCatching { updater.requestUpdate(VitalsTileService::class.java) }
        runCatching { updater.requestUpdate(RecoverySleepTileService::class.java) }
        runCatching { updater.requestUpdate(CardioTileService::class.java) }
        runCatching { updater.requestUpdate(ActivityWaterTileService::class.java) }
        runCatching { updater.requestUpdate(WorkoutsTileService::class.java) }
    }

    private fun loadRawSnapshot(prefs: android.content.SharedPreferences): WatchTileSnapshot {
        val raw = prefs.getString(KEY_JSON, null) ?: return WatchTileSnapshot()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return WatchTileSnapshot()
        return parseHealthSummaryJson(obj)
    }

    private fun toJson(s: WatchTileSnapshot): JSONObject = JSONObject().apply {
        put("totalSteps", s.totalSteps)
        put("activeCalories", s.activeCalories)
        put("distanceMeters", s.distanceMeters)
        put("updatedAtMs", s.updatedAtMs)
        put("energyScore", s.energyScore)
        put("energyLabel", s.energyLabel)
        put("sleepMinutes", s.sleepMinutes)
        put("sleepScore", s.sleepScore)
        put("restingHrBpm", s.restingHrBpm)
        put("latestHrBpm", s.latestHrBpm)
        put("vo2Max", s.vo2Max)
        put("vo2MaxLevel", s.vo2MaxLevel)
        put("vitalsOutOfRange", s.vitalsOutOfRange)
        put("waterMl", s.waterMl)
        put("waterGoalMl", s.waterGoalMl)
        put("stepsGoal", s.stepsGoal)
        put("caloriesGoal", s.caloriesGoal)
        put("dayKey", s.dayKey.ifBlank { currentDayKey() })
        put("sleepDeepPct", s.sleepDeepPct.toDouble())
        put("sleepLightPct", s.sleepLightPct.toDouble())
        put("sleepRemPct", s.sleepRemPct.toDouble())
        put("sleepAwakePct", s.sleepAwakePct.toDouble())
        put("lastWorkoutType", s.lastWorkoutType)
        put("lastWorkoutMins", s.lastWorkoutMins)
        put("lastWorkoutKcal", s.lastWorkoutKcal)
        put("lastWorkoutAvgHr", s.lastWorkoutAvgHr)
        val arr = JSONArray()
        s.vitalsItems.forEach { v ->
            arr.put(
                JSONObject()
                    .put("id", v.id)
                    .put("inRange", v.inRange)
                    .put("position", v.position.toDouble())
            )
        }
        put("vitalsItems", arr)
    }
}
