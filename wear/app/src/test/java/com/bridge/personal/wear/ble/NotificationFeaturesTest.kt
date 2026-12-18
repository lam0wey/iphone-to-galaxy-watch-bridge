package com.bridge.personal.wear.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NotificationFeaturesTest {

    @Before
    fun setup() {
        NotificationBurstThrottler.reset()
    }

    @Test
    fun otpParser_extractsValidCodesAndRejectsFalsePositives() {
        assertEquals("482910", OtpCodeParser.extractOtp("Telegram", "Ваш код подтверждения: 482910"))
        assertEquals("7391", OtpCodeParser.extractOtp("Bank", "Verification code is 7391"))
        assertNull(OtpCodeParser.extractOtp("Bank", "Списание 4500 ₽ в магазине"))
        assertNull(OtpCodeParser.extractOtp("Contact", "Позвоните +7 999 123-45-67"))
        assertNull(OtpCodeParser.extractOtp("Calendar", "Встреча в 2026 году"))
    }

    @Test
    fun burstThrottler_silencesRapidSameAppNotifications() {
        val d1 = NotificationBurstThrottler.evaluate("ph.telegra.Telegraph", nowMs = 1000L)
        val d2 = NotificationBurstThrottler.evaluate("ph.telegra.Telegraph", nowMs = 3000L)
        val d3 = NotificationBurstThrottler.evaluate("ph.telegra.Telegraph", nowMs = 15000L)

        assertTrue(d1.shouldVibrate)
        assertEquals(1, d1.burstCount)
        assertFalse(d2.shouldVibrate)
        assertEquals(2, d2.burstCount)
        assertTrue(d3.shouldVibrate)
        assertEquals(1, d3.burstCount)
    }
}
