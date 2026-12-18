package com.bridge.personal.wear.ble

import com.bridge.personal.wear.photos.PhotoReceiver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class L2capFramingResumeTest {

    @Test
    fun newProtocolV2PacketTypes_roundTrip() {
        val types = listOf(
            PacketType.DIAGNOSTICS_SNAPSHOT,
            PacketType.POWER_PRESET,
            PacketType.FOCUS_DND_SYNC,
            PacketType.BACKUP_SYNC,
            PacketType.CALENDAR_SYNC,
            PacketType.WEATHER_SYNC,
            PacketType.QR_WALLET_SYNC
        )
        val payload = """{"protocolVersion":2}""".toByteArray(Charsets.UTF_8)
        for (t in types) {
            val out = ByteArrayOutputStream()
            L2capFraming.writeFrame(out, t, payload)
            val frame = L2capFraming.readFrame(ByteArrayInputStream(out.toByteArray()))
            assertEquals(t, frame.type)
            assertArrayEquals(payload, frame.payload)
        }
    }

    @Test
    fun photoResumeOffset_validatesChunkBounds() {
        assertTrue(PhotoReceiver.isValidChunkBounds(16384L, 16384, 65536L))
        assertFalse(PhotoReceiver.isValidChunkBounds(60000L, 16384, 65536L))
        assertFalse(PhotoReceiver.isValidChunkBounds(Long.MAX_VALUE - 10L, 100, 65536L))
    }
}
