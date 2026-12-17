package com.bridge.personal.wear.tiles

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchTileStoreTest {

    @Test
    fun parseHealthSummaryJson_fullEnrichedPayload_parsesAllFields() {
        val vitals = JSONArray().apply {
            put(JSONObject().put("id", "hr").put("inRange", true).put("position", 0.50))
            put(JSONObject().put("id", "hrv").put("inRange", false).put("position", 0.12))
            put(JSONObject().put("id", "spo2").put("inRange", true).put("position", 0.99))
        }
        val json = JSONObject().apply {
            put("totalSteps", 6420)
            put("activeCalories", 310)
            put("distanceMeters", 4800)
            put("updatedAtMs", 1797506000000L)
            put("energyScore", 88)
            put("energyLabel", "Отличная готовность")
            put("sleepMinutes", 450)
            put("sleepScore", 91)
            put("restingHrBpm", 54)
            put("latestHrBpm", 68)
            put("vo2Max", 46.5)
            put("vo2MaxLevel", "Высокий")
            put("vitalsOutOfRange", 1)
            put("vitalsItems", vitals)
            put("waterMl", 1250)
            put("waterGoalMl", 2400)
            put("stepsGoal", 12000)
            put("caloriesGoal", 600)
        }

        val snap = WatchTileStore.parseHealthSummaryJson(json)
        assertEquals(6420, snap.totalSteps)
        assertEquals(88, snap.energyScore)
        assertEquals(450, snap.sleepMinutes)
        assertEquals(91, snap.sleepScore)
        assertEquals(54, snap.restingHrBpm)
        assertEquals(46.5, snap.vo2Max, 0.01)
        assertEquals(1, snap.vitalsOutOfRange)
        assertEquals(3, snap.vitalsItems.size)
        assertFalse(snap.vitalsItems[1].inRange)
        assertTrue(snap.vitalsItems[0].inRange)
        assertEquals(0.92f, snap.vitalsItems[2].position, 0.001f)
        assertEquals(1250, snap.waterMl)
        assertEquals(2400, snap.waterGoalMl)
    }

    @Test
    fun parseHealthSummaryJson_legacyMinimalPayload_preservesDefaults() {
        val legacy = JSONObject().apply {
            put("totalSteps", 1487)
            put("activeCalories", 85)
            put("distanceMeters", 1100)
            put("updatedAtMs", 1797506000000L)
        }
        val snap = WatchTileStore.parseHealthSummaryJson(legacy)
        assertEquals(1487, snap.totalSteps)
        assertEquals(2200, snap.waterGoalMl)
        assertEquals(10000, snap.stepsGoal)
        assertEquals(0, snap.energyScore)
        assertTrue(snap.vitalsItems.isEmpty())
    }

    @Test
    fun applyMidnightResetIfNeeded_resetsDailyCountersOnNewDay() {
        val yesterday = WatchTileSnapshot(
            totalSteps = 8500,
            activeCalories = 420,
            distanceMeters = 6200,
            waterMl = 1750,
            dayKey = "2026_12_16"
        )
        val reset = WatchTileStore.applyMidnightResetIfNeeded(yesterday, todayKey = "2026_12_17")
        assertEquals(0, reset.totalSteps)
        assertEquals(0, reset.activeCalories)
        assertEquals(0, reset.waterMl)
        assertEquals("2026_12_17", reset.dayKey)
    }
}
