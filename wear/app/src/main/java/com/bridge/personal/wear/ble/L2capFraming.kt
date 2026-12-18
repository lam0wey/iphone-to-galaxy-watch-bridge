package com.bridge.personal.wear.ble

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object PacketType {
    const val PROTOCOL_VERSION: Int = 2

    const val HELLO: Byte = 0x01
    const val BATTERY_STATUS: Byte = 0x02
    const val FIND_DEVICE: Byte = 0x03
    const val CLIPBOARD_SYNC: Byte = 0x04
    const val MUTE_RULE: Byte = 0x05
    const val DISCOVERED_APPS: Byte = 0x06
    const val QUICK_REPLY: Byte = 0x07
    const val DIAGNOSTICS_SNAPSHOT: Byte = 0x08

    const val HEALTH_BATCH: Byte = 0x10
    const val HEALTH_ACK: Byte = 0x11
    const val HEALTH_SUMMARY: Byte = 0x12
    const val WORKOUT_RECORD: Byte = 0x13
    const val ECG_RECORD: Byte = 0x14
    const val BIA_RECORD: Byte = 0x15
    const val USER_PROFILE: Byte = 0x16
    const val PPG_RESP_RECORD: Byte = 0x17
    const val SWEAT_LOSS_RECORD: Byte = 0x18
    const val REMOTE_SENSOR_CMD: Byte = 0x19
    const val SENSOR_STATUS: Byte = 0x1A
    const val WATER_LOG: Byte = 0x1B

    const val PHOTO_META: Byte = 0x20
    const val PHOTO_CHUNK: Byte = 0x21
    const val PHOTO_ACK: Byte = 0x22
    const val WIFI_TRANSFER_INFO: Byte = 0x30

    const val ALARM_SYNC: Byte = 0x40
    const val ALARM_ACTION: Byte = 0x41

    const val DEVICE_CONTROL: Byte = 0x50
    const val DEVICE_STATUS: Byte = 0x51
    const val POWER_PRESET: Byte = 0x52
    const val FOCUS_DND_SYNC: Byte = 0x53

    const val BACKUP_SYNC: Byte = 0x60
    const val BACKUP_REQUEST: Byte = 0x61

    const val CALENDAR_SYNC: Byte = 0x70
    const val WEATHER_SYNC: Byte = 0x71
    const val CAMERA_PREVIEW_FRAME: Byte = 0x72
    const val CAMERA_CONTROL: Byte = 0x73
    const val QR_WALLET_SYNC: Byte = 0x74
    const val WATCHFACE_CONFIG: Byte = 0x75
}

data class BridgeFrame(
    val type: Byte,
    val payload: ByteArray
)

/**
 * Binary framing for BLE L2CAP CoC:
 * [0..1] Magic "BR" (0x42, 0x52)
 * [2]    PacketType (1 byte)
 * [3..6] Payload length N (UInt32 Big-Endian)
 * [7..]  Payload (N bytes)
 */
object L2capFraming {
    private const val MAGIC_0: Byte = 0x42 // 'B'
    private const val MAGIC_1: Byte = 0x52 // 'R'
    private const val MAX_FRAME_BYTES = 8 * 1024 * 1024 // 8 MB safety cap

    fun writeFrame(out: OutputStream, type: Byte, payload: ByteArray) {
        val header = ByteBuffer.allocate(7).order(ByteOrder.BIG_ENDIAN)
        header.put(MAGIC_0)
        header.put(MAGIC_1)
        header.put(type)
        header.putInt(payload.size)
        synchronized(out) {
            out.write(header.array())
            if (payload.isNotEmpty()) {
                out.write(payload)
            }
            out.flush()
        }
    }

    fun readFrame(input: InputStream): BridgeFrame {
        val header = readExact(input, 7)
        if (header[0] != MAGIC_0 || header[1] != MAGIC_1) {
            throw IllegalStateException("Invalid L2CAP frame magic: ${header[0]}, ${header[1]}")
        }
        val type = header[2]
        val length = ByteBuffer.wrap(header, 3, 4).order(ByteOrder.BIG_ENDIAN).int
        if (length < 0 || length > MAX_FRAME_BYTES) {
            throw IllegalStateException("Invalid L2CAP frame length: $length")
        }
        val payload = if (length == 0) ByteArray(0) else readExact(input, length)
        return BridgeFrame(type, payload)
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buf, offset, count - offset)
            if (read < 0) throw EOFException("L2CAP stream closed")
            offset += read
        }
        return buf
    }
}
