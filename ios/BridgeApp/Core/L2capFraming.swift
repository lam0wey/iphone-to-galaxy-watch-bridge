import Foundation

enum BridgePacketType: UInt8 {
    static let protocolVersion = 2

    case hello = 0x01
    case batteryStatus = 0x02
    case findDevice = 0x03
    case clipboardSync = 0x04
    case muteRule = 0x05
    case discoveredApps = 0x06
    case quickReply = 0x07
    case diagnosticsSnapshot = 0x08

    case healthBatch = 0x10
    case healthAck = 0x11
    case healthSummary = 0x12
    case workoutRecord = 0x13
    case ecgRecord = 0x14
    case biaRecord = 0x15
    case userProfile = 0x16
    case ppgRespRecord = 0x17
    case sweatLossRecord = 0x18
    case remoteSensorCmd = 0x19
    case sensorStatus = 0x1A
    case waterLog = 0x1B

    case photoMeta = 0x20
    case photoChunk = 0x21
    case photoAck = 0x22
    case wifiTransferInfo = 0x30

    case alarmSync = 0x40
    case alarmAction = 0x41

    case deviceControl = 0x50
    case deviceStatus = 0x51
    case powerPreset = 0x52
    case focusDndSync = 0x53

    case backupSync = 0x60
    case backupRequest = 0x61

    case calendarSync = 0x70
    case weatherSync = 0x71
    case cameraPreviewFrame = 0x72
    case cameraControl = 0x73
    case qrWalletSync = 0x74
    case watchFaceConfig = 0x75
}

struct BridgeFrame {
    let type: BridgePacketType
    let payload: Data
}

enum L2capFraming {
    private static let magic0: UInt8 = 0x42 // 'B'
    private static let magic1: UInt8 = 0x52 // 'R'
    private static let headerSize = 7
    private static let maxFrameBytes = 8 * 1024 * 1024

    static func encode(type: BridgePacketType, payload: Data) -> Data {
        var data = Data(capacity: headerSize + payload.count)
        data.append(magic0)
        data.append(magic1)
        data.append(type.rawValue)
        var lengthBE = UInt32(payload.count).bigEndian
        withUnsafeBytes(of: &lengthBE) { data.append(contentsOf: $0) }
        data.append(payload)
        return data
    }

    static func decodeNext(from buffer: inout Data) -> BridgeFrame? {
        while buffer.count >= headerSize {
            guard buffer[buffer.startIndex] == magic0,
                  buffer[buffer.startIndex + 1] == magic1 else {
                // Resync by dropping invalid leading byte
                buffer.removeFirst()
                continue
            }
            let rawType = buffer[buffer.startIndex + 2]
            let lenStart = buffer.startIndex + 3
            let length = Int(buffer[lenStart]) << 24
                | Int(buffer[lenStart + 1]) << 16
                | Int(buffer[lenStart + 2]) << 8
                | Int(buffer[lenStart + 3])

            guard length >= 0, length <= maxFrameBytes else {
                buffer.removeFirst()
                continue
            }
            guard buffer.count >= headerSize + length else { return nil }

            let payloadStart = buffer.startIndex + headerSize
            let payload = buffer.subdata(in: payloadStart..<(payloadStart + length))
            buffer.removeFirst(headerSize + length)

            guard let packetType = BridgePacketType(rawValue: rawType) else { continue }
            return BridgeFrame(type: packetType, payload: payload)
        }
        return nil
    }
}
