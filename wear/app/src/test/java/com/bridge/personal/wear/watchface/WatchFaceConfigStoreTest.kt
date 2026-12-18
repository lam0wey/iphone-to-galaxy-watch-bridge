package com.bridge.personal.wear.watchface

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchFaceConfigStoreTest {

    @Test
    fun parseConfigJson_validPayload_parsesAllFields() {
        val obj = JSONObject()
            .put("style", "california")
            .put("theme", "deep_blue")
            .put("accentHex", "#34D399")
            .put("font", "serif")
            .put("timeScale", 1.2)
            .put("showSeconds", false)
            .put("use24Hour", false)
            .put("topSlot", "weather")
            .put("leftSlot", "energy")
            .put("rightSlot", "water")

        val cfg = WatchFaceConfigStore.parseConfigJson(obj)
        assertEquals("california", cfg.style)
        assertEquals("deep_blue", cfg.theme)
        assertEquals("#34D399", cfg.accentHex)
        assertEquals("serif", cfg.font)
        assertEquals(1.2f, cfg.timeScale, 0.01f)
        assertFalse(cfg.showSeconds)
        assertFalse(cfg.use24Hour)
        assertEquals("weather", cfg.topSlot)
        assertEquals("energy", cfg.leftSlot)
        assertEquals("water", cfg.rightSlot)
    }

    @Test
    fun parseConfigJson_invalidHexAndOutOfBoundsScale_appliesSafeFallbacks() {
        val obj = JSONObject()
            .put("accentHex", "not_a_color")
            .put("timeScale", 5.0)

        val cfg = WatchFaceConfigStore.parseConfigJson(obj)
        assertEquals("#38BDF8", cfg.accentHex)
        assertEquals(1.35f, cfg.timeScale, 0.01f)
        assertTrue(cfg.showSeconds)
    }
}
