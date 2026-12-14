import CoreBluetooth

enum BridgeUuids {
    static let bridgeService = CBUUID(string: "B71D0001-6F3A-4E21-9A4B-100000000001")
    static let l2capPsmChar = CBUUID(string: "B71D0002-6F3A-4E21-9A4B-100000000001")
    static let controlChar = CBUUID(string: "B71D0003-6F3A-4E21-9A4B-100000000001")
    static let deviceInfoChar = CBUUID(string: "B71D0004-6F3A-4E21-9A4B-100000000001")
}
