package com.bridge.personal.wear.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BleReconnectPolicyTest {

    @Test
    fun shouldIgnoreDisconnect_whenStillConnectedInProfile_returnsTrue() {
        assertTrue(
            BleReconnectPolicy.shouldIgnoreDisconnect(
                activeAddress = "AA:BB:CC:DD:EE:FF",
                eventAddress = "AA:BB:CC:DD:EE:FF",
                stillConnectedInProfile = true
            )
        )
    }

    @Test
    fun shouldIgnoreDisconnect_whenDifferentAddress_returnsTrue() {
        assertTrue(
            BleReconnectPolicy.shouldIgnoreDisconnect(
                activeAddress = "11:22:33:44:55:66",
                eventAddress = "AA:BB:CC:DD:EE:FF",
                stillConnectedInProfile = false
            )
        )
    }

    @Test
    fun shouldIgnoreDisconnect_whenSameAddressAndDisconnected_returnsFalse() {
        assertFalse(
            BleReconnectPolicy.shouldIgnoreDisconnect(
                activeAddress = "AA:BB:CC:DD:EE:FF",
                eventAddress = "AA:BB:CC:DD:EE:FF",
                stillConnectedInProfile = false
            )
        )
    }

    @Test
    fun computeBackoffMs_scalesAndCapsAtTenSeconds() {
        assertEquals(1_000L, BleReconnectPolicy.computeBackoffMs(0))
        assertEquals(1_200L, BleReconnectPolicy.computeBackoffMs(1))
        assertEquals(2_500L, BleReconnectPolicy.computeBackoffMs(2))
        assertEquals(5_000L, BleReconnectPolicy.computeBackoffMs(3))
        assertEquals(10_000L, BleReconnectPolicy.computeBackoffMs(4))
        assertEquals(10_000L, BleReconnectPolicy.computeBackoffMs(10))
    }

    @Test
    fun l2capFraming_roundTrip() {
        val payload = """{"ok":true,"steps":1487}""".toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        L2capFraming.writeFrame(out, PacketType.HEALTH_SUMMARY, payload)

        val frame = L2capFraming.readFrame(ByteArrayInputStream(out.toByteArray()))
        assertEquals(PacketType.HEALTH_SUMMARY, frame.type)
        assertArrayEquals(payload, frame.payload)
    }
}
