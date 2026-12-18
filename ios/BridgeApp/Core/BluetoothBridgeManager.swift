import AudioToolbox
import AVFoundation
import Combine
import CoreBluetooth
import Foundation
import UIKit
import UserNotifications
import WidgetKit

enum BridgeConnectionStatus: String {
    case bluetoothOff = "Bluetooth выключен"
    case scanning = "Поиск Galaxy Watch 7..."
    case connecting = "Подключение..."
    case connected = "Подключено"
    case idle = "Остановлено"
}

struct BridgeAlarm: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var hour: Int
    var minute: Int
    var daysMask: Int = 0
    var enabled: Bool = true
    var vibrateOnly: Bool = true
    var label: String = "Будильник"
}

struct SentPhotoRecord: Identifiable {
    let id: String
    let fileName: String
    let sizeBytes: Int64
    var verified: Bool
    let sentAt: Date
}

struct BridgeBackupBundle: Codable {
    let version: Int
    let exportedAtMs: Int64
    let health: HealthKitManager.HealthStoreBackupPayload
    let todayWaterMl: Int
    let waterDayKey: String
    let profileHeightCm: Int
    let profileWeightKg: Int
    let profileAge: Int
    let profileGender: Int
    let stepsGoal: Int
    let caloriesGoal: Int
    let waterBaseGoalMl: Int
    let alarms: [BridgeAlarm]
    let muteAll: Bool
    let mutedBundleIds: [String]
    let allowedBundleIds: [String]
    let discoveredBundleIds: [String]
    let watchTimeoutMs: Int
    let watchEcoMode: Bool
    let backgroundKeepAliveEnabled: Bool
}

final class BluetoothBridgeManager: NSObject, ObservableObject {
    @Published private(set) var status: BridgeConnectionStatus = .idle
    @Published private(set) var watchName: String?
    @Published private(set) var deviceInfoText: String = "—"
    @Published private(set) var watchBatteryPercent: Int = -1
    @Published private(set) var watchIsCharging: Bool = false
    @Published private(set) var l2capReady: Bool = false
    @Published private(set) var photoTransferStatus: String = ""
    @Published private(set) var photoTransferProgress: Double = 0
    @Published private(set) var logs: [String] = []
    @Published var alarms: [BridgeAlarm] = []
    @Published var mutedBundleIds: Set<String> = []
    @Published var allowedBundleIds: Set<String> = []
    @Published var tempMutedUntilMs: [String: Int64] = [:]
    @Published var muteAll: Bool = false
    @Published private(set) var discoveredBundleIds: Set<String> = []
    @Published private(set) var watchFreeStorageMb: Int = -1
    @Published private(set) var watchTotalStorageMb: Int = -1
    @Published private(set) var watchCanWriteSettings: Bool = false
    @Published private(set) var lastSyncDate: Date?
    @Published private(set) var latestHeartRateBpm: Int = 0
    @Published private(set) var recentWorkouts: [IncomingWorkoutRecord] = []
    @Published private(set) var sentPhotosHistory: [SentPhotoRecord] = []
    @Published private(set) var watchSensorMeasuring: Bool = false
    @Published private(set) var watchActiveSensor: String = ""
    @Published private(set) var watchSensorStatusText: String = ""
    @Published private(set) var watchSensorProgress: Int = 0
    @Published private(set) var watchSleepTracking: Bool = false
    @Published var watchEcoMode: Bool = UserDefaults.standard.bool(forKey: "bridge_watch_eco_mode")
    @Published var powerPreset: String = UserDefaults.standard.string(forKey: "bridge_power_preset") ?? "balanced"
    @Published var backgroundKeepAliveEnabled: Bool = UserDefaults.standard.bool(forKey: "bridge_ios_bg_keep_alive")
    @Published var qrWalletCards: [QrWalletCard] = []
    @Published var watchFaceConfig: WatchFaceConfig = WatchFaceConfig()
    var onCameraControlCommand: ((String) -> Void)?
    @Published private(set) var isFindingIphone: Bool = false
    @Published var lastBackupStatusText: String = ""
    @Published private(set) var watchRssiDbm: Int = 0
    @Published private(set) var sessionStartedAt: Date? = nil
    @Published private(set) var reconnectCount: Int = 0
    @Published private(set) var lastErrorText: String = ""
    @Published private(set) var watchProtocolVersion: Int = 1
    @Published private(set) var watchAncsReady: Bool = false
    @Published private(set) var watchAmsReady: Bool = false

    let healthKit = HealthKitManager()
    let logBuffer = DiagnosticLogBuffer()

    private var centralManager: CBCentralManager!
    private var connectedPeripheral: CBPeripheral?
    private var controlCharacteristic: CBCharacteristic?
    private var psmCharacteristic: CBCharacteristic?

    private var l2capChannel: CBL2CAPChannel?
    private var activeOutputStream: OutputStream?
    private var incomingBuffer = Data()
    private let l2capWriteQueue = DispatchQueue(label: "com.bridge.l2cap.write")
    private let offlinePhotoServer = OfflinePhotoServer()
    private let calendarWeatherService = CalendarWeatherSyncService()
    private var notifiedFullCharge = false
    private var notifiedLowBattery = false
    private var lastHighHrAlertDate: Date?
    private var findSoundTimer: Timer?
    private var findAudioPlayer: AVAudioPlayer?
    private var keepAliveAudioPlayer: AVAudioPlayer?
    private var cancellables = Set<AnyCancellable>()
    private var pendingWifiTransferIds: Set<String> = []
    private var tempPhotoURLs: [String: URL] = [:]
    private var activeBlePhotoQueue: [PreparedOriginalPhoto] = []
    private var photoResumeOffsets: [String: Int64] = [:]
    private var photoAckSemaphores: [String: DispatchSemaphore] = [:]
    private var isSendingBlePhotos = false
    private var completedPhotoIds: Set<String> = []
    private static let logTimeFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateFormat = "HH:mm:ss"
        return df
    }()
    private var l2capRetryCount = 0
    private var isOpeningL2cap = false
    private var l2capRetryWorkItem: DispatchWorkItem?
    private var bleRecycleCount = 0
    private var isRecyclingBleLink = false
    private var directConnectFallbackWorkItem: DispatchWorkItem?
    private var reconnectWorkItem: DispatchWorkItem?
    private var handshakeWatchdogWorkItem: DispatchWorkItem?
    private var lastConnectedAt: Date?
    private var consecutiveQuickDrops = 0
    private var didRetryFullServiceDiscovery = false
    private var didRequestAutoRestore = false
    private let lastWatchBackupMsKey = "bridge_last_watch_backup_ms"

    private let restoreIdentifier = "com.bridge.personal.ios.central"
    private let alarmsDefaultsKey = "bridge_saved_alarms_v1"
    private let lastWatchUuidKey = "bridge_last_watch_uuid"
    private let muteAllDefaultsKey = "bridge_mute_all_v1"
    private let mutedIdsDefaultsKey = "bridge_muted_ids_v1"
    private let allowedIdsDefaultsKey = "bridge_allowed_ids_v1"
    private let discoveredIdsDefaultsKey = "bridge_discovered_ids_v1"
    private let watchTimeoutDefaultsKey = "bridge_watch_timeout_ms"
    private let profileHeightKey = "bridge_profile_height_cm"
    private let profileWeightKey = "bridge_profile_weight_kg"
    private let profileAgeKey = "bridge_profile_age"
    private let profileGenderKey = "bridge_profile_gender"

    override init() {
        super.init()
        UIDevice.current.isBatteryMonitoringEnabled = true
        loadAlarms()
        loadMuteRules()
        loadQrWalletCards()
        loadWatchFaceConfig()
        UNUserNotificationCenter.current().delegate = self
        requestLocalNotificationPermission()

        healthKit.objectWillChange
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in
                self?.objectWillChange.send()
            }
            .store(in: &cancellables)

        NotificationCenter.default.addObserver(
            self,
            selector: #selector(onIphoneBatteryChanged),
            name: UIDevice.batteryLevelDidChangeNotification,
            object: nil
        )
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(onIphoneBatteryChanged),
            name: UIDevice.batteryStateDidChangeNotification,
            object: nil
        )
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(onAppWillEnterForeground),
            name: UIApplication.willEnterForegroundNotification,
            object: nil
        )
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(onAudioSessionInterruption(_:)),
            name: AVAudioSession.interruptionNotification,
            object: nil
        )
        if backgroundKeepAliveEnabled {
            startSilentKeepAlive()
        }
        NotificationCenter.default.addObserver(
            forName: Notification.Name("BridgeApplyFocusDnd"),
            object: nil,
            queue: .main
        ) { [weak self] note in
            let dnd = note.userInfo?["dnd"] as? Bool ?? false
            let dim = note.userInfo?["bedtimeDim"] as? Bool ?? true
            self?.sendFocusDndSync(dndEnabled: dnd, bedtimeDim: dim)
        }
        NotificationCenter.default.addObserver(
            forName: Notification.Name("BridgeApplyPowerPreset"),
            object: nil,
            queue: .main
        ) { [weak self] note in
            if let preset = note.userInfo?["preset"] as? String {
                self?.setPowerPreset(preset)
            }
        }
        NotificationCenter.default.addObserver(
            forName: Notification.Name("BridgeAddWater250"),
            object: nil,
            queue: .main
        ) { [weak self] _ in
            self?.healthKit.addWater(deltaMl: 250)
            self?.syncHealthSummaryToWatch()
        }

        centralManager = CBCentralManager(
            delegate: self,
            queue: .main,
            options: [
                CBCentralManagerOptionRestoreIdentifierKey: restoreIdentifier,
                CBCentralManagerOptionShowPowerAlertKey: true
            ]
        )
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
        findSoundTimer?.invalidate()
        keepAliveAudioPlayer?.stop()
        offlinePhotoServer.stop()
    }

    @objc private func onIphoneBatteryChanged() {
        if l2capReady {
            sendIphoneBattery()
        }
    }

    @objc private func onAppWillEnterForeground() {
        if centralManager.state == .poweredOn && !l2capReady {
            l2capRetryCount = 0
            bleRecycleCount = 0
            startScanning()
        }
    }

    func startScanning() {
        guard centralManager.state == .poweredOn else {
            log("Bluetooth not powered on")
            return
        }
        reconnectWorkItem?.cancel()
        reconnectWorkItem = nil

        let connectOptions: [String: Any] = [
            CBConnectPeripheralOptionNotifyOnConnectionKey: true,
            CBConnectPeripheralOptionNotifyOnDisconnectionKey: true
        ]

        if let current = connectedPeripheral {
            if current.state == .connected {
                status = .connected
                current.delegate = self
                if !l2capReady && !isOpeningL2cap {
                    if psmCharacteristic != nil {
                        scheduleL2capPsmRead(after: 0.4)
                        scheduleHandshakeWatchdog(for: current)
                    } else {
                        current.discoverServices([BridgeUuids.bridgeService])
                        scheduleHandshakeWatchdog(for: current)
                        log("Re-discovering services on connected Watch...")
                    }
                }
                return
            }
            if current.state == .connecting {
                status = .connecting
                log("Already connecting to Watch...")
                if directConnectFallbackWorkItem == nil {
                    scheduleDirectConnectFallback(for: current, after: 8.0)
                }
                return
            }
        }

        centralManager.stopScan()

        let alreadyConnected = centralManager.retrieveConnectedPeripherals(withServices: [BridgeUuids.bridgeService])
        if let existing = alreadyConnected.first {
            connectedPeripheral = existing
            watchName = existing.name ?? "Galaxy Watch 7"
            existing.delegate = self
            status = .connecting
            centralManager.connect(existing, options: connectOptions)
            scheduleDirectConnectFallback(for: existing, after: 8.0)
            log("Connecting to already-connected Watch...")
            return
        }

        if let uuidStr = UserDefaults.standard.string(forKey: lastWatchUuidKey),
           let savedUuid = UUID(uuidString: uuidStr),
           let known = centralManager.retrievePeripherals(withIdentifiers: [savedUuid]).first {
            connectedPeripheral = known
            known.delegate = self
            status = .connecting
            centralManager.connect(known, options: connectOptions)
            scheduleDirectConnectFallback(for: known, after: 8.0)
            log("Reconnecting to saved Watch UUID...")
            return
        }

        status = .scanning
        centralManager.scanForPeripherals(
            withServices: [BridgeUuids.bridgeService],
            options: [CBCentralManagerScanOptionAllowDuplicatesKey: false]
        )
        log("Scanning for Bridge Service...")
    }

    func resetConnection() {
        centralManager.stopScan()
        cancelConnectionTimers()
        cancelPendingL2capRetry()
        isOpeningL2cap = false
        bleRecycleCount = 0
        isRecyclingBleLink = false
        consecutiveQuickDrops = 0
        didRetryFullServiceDiscovery = false
        lastConnectedAt = nil
        if let p = connectedPeripheral {
            centralManager.cancelPeripheralConnection(p)
        }
        connectedPeripheral = nil
        controlCharacteristic = nil
        psmCharacteristic = nil
        closeL2capChannel()
        l2capRetryCount = 0
        UserDefaults.standard.removeObject(forKey: lastWatchUuidKey)
        log("Connection reset; starting fresh scan")
        startScanning()
    }

    func softReconnect() {
        guard let p = connectedPeripheral else {
            startScanning()
            return
        }
        cancelConnectionTimers()
        cancelPendingL2capRetry()
        isOpeningL2cap = false
        closeL2capChannel()
        isRecyclingBleLink = true
        log("Soft reconnect requested...")
        centralManager.cancelPeripheralConnection(p)
    }

    func refreshRssi() {
        guard let p = connectedPeripheral, p.state == .connected else { return }
        p.readRSSI()
    }

    func sendCameraPreviewFrame(_ jpegData: Data) {
        guard l2capReady else { return }
        sendFrame(type: .cameraPreviewFrame, payload: jpegData)
    }

    func sendPing() {
        guard let peripheral = connectedPeripheral, let char = controlCharacteristic else {
            log("Ping failed: not connected")
            return
        }
        if !l2capReady {
            l2capRetryCount = 0
            bleRecycleCount = 0
            isOpeningL2cap = false
            scheduleL2capPsmRead(after: 1.0, resetWatchServer: true)
        }
        peripheral.writeValue(Data("PING".utf8), for: char, type: .withResponse)
        sendIphoneBattery()
        log("Sent PING & battery")
    }

    func sendIphoneBattery() {
        let level = UIDevice.current.batteryLevel
        let percent = level >= 0 ? Int(level * 100) : -1
        let charging = UIDevice.current.batteryState == .charging || UIDevice.current.batteryState == .full
        let payload: [String: Any] = ["percent": percent, "isCharging": charging]
        sendJsonFrame(type: .batteryStatus, dict: payload)
    }

    func sendFindWatch(start: Bool) {
        sendJsonFrame(type: .findDevice, dict: ["action": start ? "start" : "stop"])
        log(start ? "Find Watch: ON" : "Find Watch: OFF")
    }

    func sendClipboardToWatch() {
        let text = UIPasteboard.general.string ?? ""
        guard !text.isEmpty else {
            log("Clipboard is empty")
            return
        }
        sendJsonFrame(type: .clipboardSync, dict: [
            "text": text,
            "timestampMs": Int64(Date().timeIntervalSince1970 * 1000)
        ])
        log("Sent clipboard (\(text.count) chars)")
    }

    func setMuteRule(bundleId: String, muted: Bool) {
        if bundleId == "*" {
            setMuteAll(muted)
            return
        }
        if muted {
            mutedBundleIds.insert(bundleId)
            allowedBundleIds.remove(bundleId)
        } else {
            mutedBundleIds.remove(bundleId)
            allowedBundleIds.insert(bundleId)
        }
        saveMuteRules()
        sendJsonFrame(type: .muteRule, dict: ["bundleId": bundleId, "muted": muted])
        log("\(muted ? "Muted" : "Allowed") \(bundleId)")
    }

    func setMuteAll(_ muted: Bool) {
        muteAll = muted
        saveMuteRules()
        sendJsonFrame(type: .muteRule, dict: ["bundleId": "*", "muted": muted])
        log(muted ? "Muted ALL notifications" : "Unmuted ALL notifications")
    }

    private func loadMuteRules() {
        muteAll = UserDefaults.standard.bool(forKey: muteAllDefaultsKey)
        if let arr = UserDefaults.standard.stringArray(forKey: mutedIdsDefaultsKey) {
            mutedBundleIds = Set(arr)
        }
        if let allowed = UserDefaults.standard.stringArray(forKey: allowedIdsDefaultsKey) {
            allowedBundleIds = Set(allowed)
        }
        if let disc = UserDefaults.standard.stringArray(forKey: discoveredIdsDefaultsKey) {
            discoveredBundleIds = Set(disc)
        }
    }

    private func saveMuteRules() {
        UserDefaults.standard.set(muteAll, forKey: muteAllDefaultsKey)
        UserDefaults.standard.set(Array(mutedBundleIds), forKey: mutedIdsDefaultsKey)
        UserDefaults.standard.set(Array(allowedBundleIds), forKey: allowedIdsDefaultsKey)
    }

    private func syncMuteRulesToWatch() {
        sendJsonFrame(type: .muteRule, dict: ["bundleId": "*", "muted": muteAll])
        for id in mutedBundleIds {
            sendJsonFrame(type: .muteRule, dict: ["bundleId": id, "muted": true])
        }
        for id in allowedBundleIds {
            sendJsonFrame(type: .muteRule, dict: ["bundleId": id, "muted": false])
        }
    }

    func requestWatchStatus() {
        sendJsonFrame(type: .deviceControl, dict: ["action": "getStatus"])
    }

    func setWatchBrightness(_ value: Int) {
        sendJsonFrame(type: .deviceControl, dict: ["action": "setBrightness", "value": value])
    }

    func setWatchScreenTimeout(_ ms: Int) {
        UserDefaults.standard.set(ms, forKey: watchTimeoutDefaultsKey)
        sendJsonFrame(type: .deviceControl, dict: ["action": "setScreenTimeout", "value": ms])
    }

    func setWatchEcoMode(_ enabled: Bool) {
        watchEcoMode = enabled
        UserDefaults.standard.set(enabled, forKey: "bridge_watch_eco_mode")
        sendJsonFrame(type: .deviceControl, dict: ["action": "setEcoMode", "value": enabled])
        log(enabled ? "Watch Eco Mode: ON" : "Watch Eco Mode: OFF")
    }

    func setPowerPreset(_ preset: String) {
        powerPreset = preset
        UserDefaults.standard.set(preset, forKey: "bridge_power_preset")
        let eco = (preset == "eco")
        watchEcoMode = eco
        UserDefaults.standard.set(eco, forKey: "bridge_watch_eco_mode")
        sendJsonFrame(type: .powerPreset, dict: ["preset": preset])
        log("Power preset: \(preset)")
    }

    func sendFocusDndSync(dndEnabled: Bool, bedtimeDim: Bool) {
        sendJsonFrame(type: .focusDndSync, dict: ["dndEnabled": dndEnabled, "bedtimeDim": bedtimeDim])
        log("Focus/DND sync: dnd=\(dndEnabled)")
    }

    private func updateWidgetSnapshot() {
        let s = healthKit.todaySummary
        let snap = WidgetSnapshot(
            watchBattery: watchBatteryPercent,
            watchCharging: watchIsCharging,
            isConnected: status == .connected,
            energyScore: s.energyScore,
            sleepMinutes: s.sleepMinutes,
            steps: s.totalSteps,
            stepsGoal: s.stepsGoal,
            calories: s.activeCalories,
            caloriesGoal: s.caloriesGoal,
            waterMl: healthKit.todayWaterMl,
            waterGoalMl: s.waterGoalMl,
            updatedAt: Date()
        )
        AppGroupStore.saveWidgetSnapshot(snap)
        WidgetCenter.shared.reloadAllTimelines()
    }

    private func evaluateContextualReminders() {
        let hour = Calendar.current.component(.hour, from: Date())
        let df = DateFormatter()
        df.dateFormat = "yyyy_MM_dd"
        let today = df.string(from: Date())
        if hour >= 21 && (1...20).contains(watchBatteryPercent) && !watchIsCharging {
            let key = "bridge_evening_charge_remind_day"
            if UserDefaults.standard.string(forKey: key) != today {
                UserDefaults.standard.set(today, forKey: key)
                postLocalNotification(title: "Зарядите часы перед сном", body: "Осталось \(watchBatteryPercent)% — поставьте Galaxy Watch 7 на зарядку на 15 минут.")
            }
        }
        if (7...11).contains(hour) && watchIsCharging && watchBatteryPercent >= 90 {
            let key = "bridge_morning_onwrist_remind_day"
            if UserDefaults.standard.string(forKey: key) != today {
                UserDefaults.standard.set(today, forKey: key)
                postLocalNotification(title: "Часы заряжены", body: "Galaxy Watch 7 готовы (\(watchBatteryPercent)%) — можно надеть на руку.")
            }
        }
    }

    func setBackgroundKeepAlive(_ enabled: Bool) {
        backgroundKeepAliveEnabled = enabled
        UserDefaults.standard.set(enabled, forKey: "bridge_ios_bg_keep_alive")
        if enabled {
            startSilentKeepAlive()
        } else {
            stopSilentKeepAlive()
        }
        log(enabled ? "Background Keep-Alive: ON" : "Background Keep-Alive: OFF")
    }

    private func startSilentKeepAlive() {
        guard !isFindingIphone else { return }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default, options: [.mixWithOthers])
            try session.setActive(true)
            if keepAliveAudioPlayer == nil {
                let player = try AVAudioPlayer(data: makeSilentWavData())
                player.numberOfLoops = -1
                player.volume = 0.0
                player.prepareToPlay()
                keepAliveAudioPlayer = player
            }
            if keepAliveAudioPlayer?.isPlaying != true {
                keepAliveAudioPlayer?.play()
            }
        } catch {
            log("Keep-Alive audio error: \(error.localizedDescription)")
        }
    }

    private func stopSilentKeepAlive() {
        keepAliveAudioPlayer?.stop()
        keepAliveAudioPlayer = nil
        if !isFindingIphone {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    @objc private func onAudioSessionInterruption(_ notification: Notification) {
        guard let info = notification.userInfo,
              let typeRaw = info[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: typeRaw),
              type == .ended,
              backgroundKeepAliveEnabled,
              !isFindingIphone else {
            return
        }
        startSilentKeepAlive()
    }

    private func makeSilentWavData() -> Data {
        let sampleRate = 8000
        let totalSamples = sampleRate
        let dataSize = UInt32(totalSamples * 2)
        var wav = Data(capacity: 44 + Int(dataSize))
        wav.append(contentsOf: Array("RIFF".utf8))
        var chunkSize = (36 + dataSize).littleEndian
        wav.append(Data(bytes: &chunkSize, count: 4))
        wav.append(contentsOf: Array("WAVEfmt ".utf8))
        var subchunk1: UInt32 = UInt32(16).littleEndian
        var audioFormat: UInt16 = UInt16(1).littleEndian
        var numChannels: UInt16 = UInt16(1).littleEndian
        var srLE: UInt32 = UInt32(sampleRate).littleEndian
        var byteRate: UInt32 = UInt32(sampleRate * 2).littleEndian
        var blockAlign: UInt16 = UInt16(2).littleEndian
        var bitsPerSample: UInt16 = UInt16(16).littleEndian
        wav.append(Data(bytes: &subchunk1, count: 4))
        wav.append(Data(bytes: &audioFormat, count: 2))
        wav.append(Data(bytes: &numChannels, count: 2))
        wav.append(Data(bytes: &srLE, count: 4))
        wav.append(Data(bytes: &byteRate, count: 4))
        wav.append(Data(bytes: &blockAlign, count: 2))
        wav.append(Data(bytes: &bitsPerSample, count: 2))
        wav.append(contentsOf: Array("data".utf8))
        var dataLE = dataSize.littleEndian
        wav.append(Data(bytes: &dataLE, count: 4))
        wav.append(Data(count: Int(dataSize)))
        return wav
    }

    func syncHealthSummaryToWatch() {
        healthKit.refreshTodaySummary { [weak self] summary in
            guard let self, let data = try? JSONEncoder().encode(summary) else { return }
            self.sendFrame(type: .healthSummary, payload: data)
            self.lastSyncDate = Date()
            self.updateWidgetSnapshot()
            self.log("Sent daily summary to Watch: \(summary.totalSteps) steps")
        }
    }

    func sendRemoteSensorCommand(_ sensor: String) {
        sendJsonFrame(type: .remoteSensorCmd, dict: ["sensor": sensor])
        log("Remote sensor cmd: \(sensor)")
    }

    // MARK: - Backup & Auto-Restore

    private static func currentWaterDayKey() -> String {
        let df = DateFormatter()
        df.dateFormat = "yyyy_MM_dd"
        return "bridge_water_\(df.string(from: Date()))"
    }

    func buildBackupBundle() -> BridgeBackupBundle {
        let ud = UserDefaults.standard
        return BridgeBackupBundle(
            version: 1,
            exportedAtMs: Int64(Date().timeIntervalSince1970 * 1000),
            health: healthKit.exportHealthBackupPayload(),
            todayWaterMl: healthKit.todayWaterMl,
            waterDayKey: Self.currentWaterDayKey(),
            profileHeightCm: ud.integer(forKey: profileHeightKey),
            profileWeightKg: ud.integer(forKey: profileWeightKey),
            profileAge: ud.integer(forKey: profileAgeKey),
            profileGender: ud.integer(forKey: profileGenderKey),
            stepsGoal: ud.integer(forKey: "bridge_goal_steps"),
            caloriesGoal: ud.integer(forKey: "bridge_goal_calories"),
            waterBaseGoalMl: ud.integer(forKey: "bridge_water_base_goal_ml"),
            alarms: alarms,
            muteAll: muteAll,
            mutedBundleIds: Array(mutedBundleIds),
            allowedBundleIds: Array(allowedBundleIds),
            discoveredBundleIds: Array(discoveredBundleIds),
            watchTimeoutMs: ud.integer(forKey: watchTimeoutDefaultsKey),
            watchEcoMode: watchEcoMode,
            backgroundKeepAliveEnabled: backgroundKeepAliveEnabled
        )
    }

    func buildBackupJsonData(pretty: Bool = true) -> Data? {
        let encoder = JSONEncoder()
        if pretty {
            encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        }
        return try? encoder.encode(buildBackupBundle())
    }

    func writeExportBackupTempFile() -> URL? {
        guard let data = buildBackupJsonData(pretty: true) else { return nil }
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd"
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("BridgeBackup_\(df.string(from: Date())).json")
        do {
            try data.write(to: url, options: .atomic)
            return url
        } catch {
            return nil
        }
    }

    @discardableResult
    func importBackupJsonData(_ data: Data, source: String) -> Bool {
        guard let bundle = try? JSONDecoder().decode(BridgeBackupBundle.self, from: data) else {
            lastBackupStatusText = "Ошибка чтения бэкапа"
            log("Failed to decode backup from \(source)")
            return false
        }
        let ud = UserDefaults.standard
        healthKit.importHealthBackupPayload(bundle.health)
        if bundle.waterDayKey == Self.currentWaterDayKey() && bundle.todayWaterMl > 0 {
            healthKit.setTodayWater(ml: bundle.todayWaterMl)
        }
        if bundle.profileHeightCm > 0 { ud.set(bundle.profileHeightCm, forKey: profileHeightKey) }
        if bundle.profileWeightKg > 0 { ud.set(bundle.profileWeightKg, forKey: profileWeightKey) }
        if bundle.profileAge > 0 { ud.set(bundle.profileAge, forKey: profileAgeKey) }
        ud.set(bundle.profileGender, forKey: profileGenderKey)
        if bundle.stepsGoal > 0 { ud.set(bundle.stepsGoal, forKey: "bridge_goal_steps") }
        if bundle.caloriesGoal > 0 { ud.set(bundle.caloriesGoal, forKey: "bridge_goal_calories") }
        if bundle.waterBaseGoalMl > 0 { ud.set(bundle.waterBaseGoalMl, forKey: "bridge_water_base_goal_ml") }

        alarms = bundle.alarms
        saveAndSyncAlarms()

        muteAll = bundle.muteAll
        mutedBundleIds = Set(bundle.mutedBundleIds)
        allowedBundleIds = Set(bundle.allowedBundleIds)
        discoveredBundleIds = Set(bundle.discoveredBundleIds)
        ud.set(Array(discoveredBundleIds), forKey: discoveredIdsDefaultsKey)
        saveMuteRules()
        if l2capReady {
            syncMuteRulesToWatch()
            syncSavedUserProfileToWatch()
            syncHealthSummaryToWatch()
        }
        if bundle.watchTimeoutMs >= 5000 {
            setWatchScreenTimeout(bundle.watchTimeoutMs)
        }
        if bundle.watchEcoMode != watchEcoMode {
            setWatchEcoMode(bundle.watchEcoMode)
        }
        if bundle.backgroundKeepAliveEnabled != backgroundKeepAliveEnabled {
            setBackgroundKeepAlive(bundle.backgroundKeepAliveEnabled)
        }

        lastBackupStatusText = "Восстановлено из \(source)"
        log("Restored full backup from \(source)")
        return true
    }

    func sendBackupToWatch(manual: Bool = false) {
        guard l2capReady, let raw = buildBackupJsonData(pretty: false) else {
            if manual { lastBackupStatusText = "Подключите часы для бэкапа" }
            return
        }
        let compressed = (try? (raw as NSData).compressed(using: .zlib) as Data) ?? raw
        sendFrame(type: .backupSync, payload: compressed)
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        UserDefaults.standard.set(nowMs, forKey: lastWatchBackupMsKey)
        let kb = max(compressed.count / 1024, 1)
        lastBackupStatusText = "Бэкап сохранён на часы (\(kb) КБ)"
        log("Sent compressed backup to Watch (\(kb) KB)")
    }

    func requestBackupFromWatch() {
        guard l2capReady else {
            lastBackupStatusText = "Подключите часы для восстановления"
            return
        }
        sendFrame(type: .backupRequest, payload: Data())
        lastBackupStatusText = "Запрос бэкапа с часов..."
        log("Requested backup from Watch...")
    }

    // MARK: - Calendar, Weather & QR Wallet

    func syncCalendarAndWeatherToWatch() {
        calendarWeatherService.fetchUpcomingEvents { [weak self] events in
            guard let self, let data = try? JSONEncoder().encode(events) else { return }
            self.sendFrame(type: .calendarSync, payload: data)
            self.log("Synced \(events.count) calendar events")
        }
        calendarWeatherService.fetchWeather { [weak self] weather in
            guard let self, let weather, let data = try? JSONEncoder().encode(weather) else { return }
            self.sendFrame(type: .weatherSync, payload: data)
            self.log("Synced weather: \(Int(weather.tempC))°C")
        }
    }

    func addQrWalletCard(title: String, codeValue: String, format: String) {
        qrWalletCards.append(QrWalletCard(title: title, codeValue: codeValue, format: format))
        saveAndSyncQrWallet()
    }

    func deleteQrWalletCards(at offsets: IndexSet) {
        qrWalletCards.remove(atOffsets: offsets)
        saveAndSyncQrWallet()
    }

    private func loadQrWalletCards() {
        if let data = UserDefaults.standard.data(forKey: "bridge_qr_wallet_v1"),
           let decoded = try? JSONDecoder().decode([QrWalletCard].self, from: data) {
            qrWalletCards = decoded
        }
    }

    private func saveAndSyncQrWallet() {
        if let data = try? JSONEncoder().encode(qrWalletCards) {
            UserDefaults.standard.set(data, forKey: "bridge_qr_wallet_v1")
            sendFrame(type: .qrWalletSync, payload: data)
            log("Synced \(qrWalletCards.count) QR wallet cards")
        }
    }

    func sendUserProfile(heightCm: Int, weightKg: Int, age: Int, gender: Int) {
        UserDefaults.standard.set(heightCm, forKey: profileHeightKey)
        UserDefaults.standard.set(weightKg, forKey: profileWeightKey)
        UserDefaults.standard.set(age, forKey: profileAgeKey)
        UserDefaults.standard.set(gender, forKey: profileGenderKey)
        sendJsonFrame(type: .userProfile, dict: [
            "heightCm": Double(heightCm),
            "weightKg": Double(weightKg),
            "age": age,
            "gender": gender
        ])
        log("Synced body profile: \(heightCm)cm, \(weightKg)kg")
    }

    private func syncSavedUserProfileToWatch() {
        let h = UserDefaults.standard.integer(forKey: profileHeightKey)
        let w = UserDefaults.standard.integer(forKey: profileWeightKey)
        let a = UserDefaults.standard.integer(forKey: profileAgeKey)
        let g = UserDefaults.standard.integer(forKey: profileGenderKey)
        if h > 0 && w > 0 && a > 0 {
            sendJsonFrame(type: .userProfile, dict: [
                "heightCm": Double(h),
                "weightKg": Double(w),
                "age": a,
                "gender": g
            ])
        }
    }

    func addAlarm(hour: Int, minute: Int, daysMask: Int = 0, vibrateOnly: Bool, label: String) {
        let finalLabel = label.trimmingCharacters(in: .whitespacesAndNewlines)
        alarms.append(
            BridgeAlarm(
                hour: hour,
                minute: minute,
                daysMask: daysMask,
                vibrateOnly: vibrateOnly,
                label: finalLabel.isEmpty ? "Будильник" : finalLabel
            )
        )
        saveAndSyncAlarms()
    }

    func toggleAlarm(_ alarm: BridgeAlarm) {
        guard let idx = alarms.firstIndex(where: { $0.id == alarm.id }) else { return }
        alarms[idx].enabled.toggle()
        saveAndSyncAlarms()
    }

    func deleteAlarms(at offsets: IndexSet) {
        alarms.remove(atOffsets: offsets)
        saveAndSyncAlarms()
    }

    func saveAndSyncAlarms() {
        if let data = try? JSONEncoder().encode(alarms) {
            UserDefaults.standard.set(data, forKey: alarmsDefaultsKey)
            sendFrame(type: .alarmSync, payload: data)
            log("Synced \(alarms.count) alarms")
        }
    }

    private func loadAlarms() {
        if let data = UserDefaults.standard.data(forKey: alarmsDefaultsKey),
           let decoded = try? JSONDecoder().decode([BridgeAlarm].self, from: data) {
            alarms = decoded
        }
    }

    // MARK: - Lossless Offline Photo Transfer

    func sendPhotosLossless(_ photos: [PreparedOriginalPhoto], useWifiTurbo: Bool) {
        guard l2capReady else {
            photoTransferStatus = "Ошибка: L2CAP не подключён"
            return
        }
        if useWifiTurbo {
            sendPhotosViaLocalWifi(photos)
        } else {
            sendPhotosViaL2cap(photos)
        }
    }

    private func sendPhotosViaLocalWifi(_ photos: [PreparedOriginalPhoto]) {
        var map: [String: URL] = [:]
        var descriptors: [[String: Any]] = []
        pendingWifiTransferIds.removeAll()
        for p in photos {
            let id = p.transferId.uuidString.lowercased()
            map[id] = p.fileURL
            tempPhotoURLs[id] = p.fileURL
            pendingWifiTransferIds.insert(id)
            recordSentPhoto(id: id, fileName: p.fileName, sizeBytes: p.sizeBytes)
            descriptors.append([
                "transferId": id,
                "fileName": p.fileName,
                "mimeType": p.mimeType,
                "sizeBytes": p.sizeBytes,
                "sha256": p.sha256
            ])
        }

        do {
            guard let info = try offlinePhotoServer.start(serving: map) else {
                pendingWifiTransferIds.removeAll()
                photoTransferStatus = "Нет локального Wi-Fi / Hotspot, отправка по BLE..."
                sendPhotosViaL2cap(photos)
                return
            }
            sendJsonFrame(type: .wifiTransferInfo, dict: [
                "url": info.url,
                "token": info.token,
                "files": descriptors
            ])
            photoTransferStatus = "Турбо Wi-Fi: передача \(photos.count) фото..."
            log("Started offline HTTP photo server at \(info.url)")
        } catch {
            pendingWifiTransferIds.removeAll()
            photoTransferStatus = "Ошибка Wi-Fi, откат на BLE..."
            sendPhotosViaL2cap(photos)
        }
    }

    private func sendPhotosViaL2cap(_ photos: [PreparedOriginalPhoto]) {
        activeBlePhotoQueue = photos
        for p in photos {
            let id = p.transferId.uuidString.lowercased()
            tempPhotoURLs[id] = p.fileURL
            recordSentPhoto(id: id, fileName: p.fileName, sizeBytes: p.sizeBytes)
        }
        l2capWriteQueue.async { [weak self] in
            guard let self else { return }
            let chunkSize = 16 * 1024
            for (idx, photo) in photos.enumerated() {
                guard self.l2capReady else { break }
                let id = photo.transferId.uuidString.lowercased()
                let sem = DispatchSemaphore(value: 0)
                DispatchQueue.main.sync {
                    self.photoAckSemaphores[id] = sem
                }
                DispatchQueue.main.async {
                    self.photoTransferStatus = "BLE (\(idx + 1)/\(photos.count)): \(photo.fileName)"
                    self.photoTransferProgress = 0
                }
                let meta: [String: Any] = [
                    "transferId": id,
                    "fileName": photo.fileName,
                    "mimeType": photo.mimeType,
                    "sizeBytes": photo.sizeBytes,
                    "sha256": photo.sha256
                ]
                if let metaData = try? JSONSerialization.data(withJSONObject: meta) {
                    self.writeL2capSync(L2capFraming.encode(type: .photoMeta, payload: metaData))
                }
                _ = sem.wait(timeout: .now() + 1.2)
                var resumeOffset: Int64 = 0
                DispatchQueue.main.sync {
                    self.photoAckSemaphores.removeValue(forKey: id)
                    resumeOffset = self.photoResumeOffsets[id] ?? 0
                }

                guard let data = try? Data(contentsOf: photo.fileURL) else { continue }
                var offset = min(max(Int(resumeOffset), 0), data.count)
                if offset > 0 {
                    self.log("Resuming \(photo.fileName) from \(offset) bytes")
                }
                let uuidBytes = withUnsafeBytes(of: photo.transferId.uuid) { Data($0) }

                while offset < data.count && self.l2capReady {
                    let end = min(offset + chunkSize, data.count)
                    var chunkPayload = Data(capacity: 24 + (end - offset))
                    chunkPayload.append(uuidBytes)
                    var offsetBE = UInt64(offset).bigEndian
                    withUnsafeBytes(of: &offsetBE) { chunkPayload.append(contentsOf: $0) }
                    chunkPayload.append(data.subdata(in: offset..<end))

                    self.writeL2capSync(L2capFraming.encode(type: .photoChunk, payload: chunkPayload))
                    offset = end
                    let progress = Double(offset) / Double(max(data.count, 1))
                    DispatchQueue.main.async {
                        self.photoTransferProgress = progress
                    }
                }
            }
        }
    }

    // MARK: - L2CAP Transport

    private func sendJsonFrame(type: BridgePacketType, dict: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: dict) else { return }
        sendFrame(type: type, payload: data)
    }

    func sendFrame(type: BridgePacketType, payload: Data) {
        let encoded = L2capFraming.encode(type: type, payload: payload)
        l2capWriteQueue.async { [weak self] in
            self?.writeL2capSync(encoded)
        }
    }

    private func closeL2capChannel() {
        if let ch = l2capChannel {
            ch.inputStream.delegate = nil
            ch.inputStream.remove(from: .main, forMode: .common)
            ch.inputStream.close()
            ch.outputStream.close()
        }
        l2capChannel = nil
        l2capReady = false
        l2capWriteQueue.async { [weak self] in
            self?.activeOutputStream = nil
        }
    }

    private func cancelConnectionTimers() {
        directConnectFallbackWorkItem?.cancel()
        directConnectFallbackWorkItem = nil
        reconnectWorkItem?.cancel()
        reconnectWorkItem = nil
        handshakeWatchdogWorkItem?.cancel()
        handshakeWatchdogWorkItem = nil
    }

    private func scheduleDirectConnectFallback(for peripheral: CBPeripheral, after delay: TimeInterval = 8.0) {
        directConnectFallbackWorkItem?.cancel()
        let item = DispatchWorkItem { [weak self, weak peripheral] in
            guard let self,
                  let peripheral,
                  self.connectedPeripheral === peripheral,
                  peripheral.state != .connected,
                  !self.l2capReady else {
                return
            }
            self.log("Direct reconnect timed out — falling back to BLE scan...")
            self.centralManager.cancelPeripheralConnection(peripheral)
            self.connectedPeripheral = nil
            self.status = .scanning
            self.centralManager.scanForPeripherals(
                withServices: [BridgeUuids.bridgeService],
                options: [CBCentralManagerScanOptionAllowDuplicatesKey: false]
            )
        }
        directConnectFallbackWorkItem = item
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: item)
    }

    private func scheduleHandshakeWatchdog(for peripheral: CBPeripheral) {
        handshakeWatchdogWorkItem?.cancel()
        let item = DispatchWorkItem { [weak self, weak peripheral] in
            guard let self,
                  let peripheral,
                  self.connectedPeripheral === peripheral,
                  peripheral.state == .connected,
                  !self.l2capReady else {
                return
            }
            self.log("GATT/L2CAP handshake stalled (services=\(peripheral.services?.count ?? 0), psmChar=\(self.psmCharacteristic != nil), opening=\(self.isOpeningL2cap))")
            if !self.didRetryFullServiceDiscovery {
                self.didRetryFullServiceDiscovery = true
                peripheral.discoverServices(nil)
                self.scheduleHandshakeWatchdog(for: peripheral)
            } else if self.bleRecycleCount < 3 {
                self.bleRecycleCount += 1
                self.isRecyclingBleLink = true
                self.log("Handshake watchdog — recycling BLE link (\(self.bleRecycleCount)/3)...")
                self.centralManager.cancelPeripheralConnection(peripheral)
            }
        }
        handshakeWatchdogWorkItem = item
        DispatchQueue.main.asyncAfter(deadline: .now() + 8.0, execute: item)
    }

    private func cancelPendingL2capRetry() {
        l2capRetryWorkItem?.cancel()
        l2capRetryWorkItem = nil
    }

    private func scheduleL2capPsmRead(after delay: TimeInterval, resetWatchServer: Bool = false) {
        cancelPendingL2capRetry()
        guard let p = connectedPeripheral,
              p.state == .connected,
              let psmChar = psmCharacteristic,
              !l2capReady else {
            return
        }
        if resetWatchServer, let ctrl = controlCharacteristic {
            p.writeValue(Data("RESET_L2CAP".utf8), for: ctrl, type: .withResponse)
        }
        let item = DispatchWorkItem { [weak self, weak p] in
            guard let self,
                  let p,
                  self.connectedPeripheral === p,
                  p.state == .connected,
                  !self.l2capReady,
                  !self.isOpeningL2cap else {
                return
            }
            p.readValue(for: psmChar)
        }
        l2capRetryWorkItem = item
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: item)
    }

    private func handlePartialWriteRecovery() {
        log("L2CAP partial write — resetting channel")
        closeL2capChannel()
        scheduleL2capPsmRead(after: 1.5, resetWatchServer: true)
    }

    private func writeL2capSync(_ data: Data) {
        guard let out = activeOutputStream else { return }
        var partialCorruption = false
        data.withUnsafeBytes { rawBuffer in
            guard let base = rawBuffer.bindMemory(to: UInt8.self).baseAddress else { return }
            var writtenTotal = 0
            var retries = 0
            while writtenTotal < data.count {
                let n = out.write(base.advanced(by: writtenTotal), maxLength: data.count - writtenTotal)
                if n > 0 {
                    writtenTotal += n
                    retries = 0
                } else if n == 0 && out.streamStatus == .open && retries < 400 {
                    retries += 1
                    Thread.sleep(forTimeInterval: 0.005)
                } else {
                    if writtenTotal > 0 && writtenTotal < data.count {
                        partialCorruption = true
                    }
                    break
                }
            }
        }
        if partialCorruption {
            activeOutputStream = nil
            DispatchQueue.main.async { [weak self] in
                self?.handlePartialWriteRecovery()
            }
        }
    }

    private func handleIncomingFrame(_ frame: BridgeFrame) {
        switch frame.type {
        case .batteryStatus:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any] {
                let pct = obj["percent"] as? Int ?? -1
                let charging = obj["isCharging"] as? Bool ?? false
                watchBatteryPercent = pct
                watchIsCharging = charging
                if pct == 100 && charging && !notifiedFullCharge {
                    notifiedFullCharge = true
                    postLocalNotification(title: "Galaxy Watch 7 заряжены", body: "Батарея часов достигла 100%.")
                } else if pct < 95 {
                    notifiedFullCharge = false
                }
                if (1...15).contains(pct) && !charging && !notifiedLowBattery {
                    notifiedLowBattery = true
                    postLocalNotification(title: "Низкий заряд Galaxy Watch 7", body: "Осталось \(pct)%. Поставьте часы на зарядку.")
                } else if pct >= 25 || charging {
                    notifiedLowBattery = false
                }
                updateWidgetSnapshot()
                evaluateContextualReminders()
            }
        case .findDevice:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any] {
                let action = obj["action"] as? String
                if action == "start" {
                    startFindIphoneAlert()
                } else {
                    stopFindIphoneAlert()
                }
            }
        case .clipboardSync:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let text = obj["text"] as? String {
                UIPasteboard.general.string = text
                log("Clipboard updated from Watch")
            }
        case .photoAck:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any] {
                let status = obj["status"] as? String ?? ""
                let id = (obj["transferId"] as? String ?? "").lowercased()
                let receivedBytes = (obj["receivedBytes"] as? NSNumber)?.int64Value ?? 0
                if status == "progress" {
                    photoResumeOffsets[id] = receivedBytes
                    photoAckSemaphores[id]?.signal()
                }
                if status == "verified" || status == "error" {
                    photoAckSemaphores[id]?.signal()
                    photoResumeOffsets.removeValue(forKey: id)
                    activeBlePhotoQueue.removeAll { $0.transferId.uuidString.lowercased() == id }
                    pendingWifiTransferIds.remove(id)
                    if let tempURL = tempPhotoURLs.removeValue(forKey: id) {
                        try? FileManager.default.removeItem(at: tempURL)
                    }
                    if pendingWifiTransferIds.isEmpty {
                        offlinePhotoServer.stop()
                    }
                }
                if status == "verified" {
                    if let idx = sentPhotosHistory.firstIndex(where: { $0.id == id }) {
                        sentPhotosHistory[idx].verified = true
                    }
                    photoTransferStatus = "Фото доставлено (SHA-256 OK)"
                    photoTransferProgress = 1.0
                } else if status == "error" {
                    photoTransferStatus = "Ошибка проверки фото"
                }
            }
        case .alarmAction:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let action = obj["action"] as? String {
                log("Watch alarm action: \(action)")
            }
        case .healthBatch:
            struct BatchWrapper: Codable { let samples: [IncomingHealthSample] }
            if let batch = try? JSONDecoder().decode(BatchWrapper.self, from: frame.payload) {
                if let latestHr = batch.samples.last(where: { $0.metric == "heart_rate" }) {
                    let bpm = Int(latestHr.value)
                    latestHeartRateBpm = bpm
                    if bpm >= 135 && !watchSleepTracking {
                        let now = Date()
                        if lastHighHrAlertDate == nil || now.timeIntervalSince(lastHighHrAlertDate!) > 1800 {
                            lastHighHrAlertDate = now
                            postLocalNotification(title: "Высокий пульс на часах", body: "Зафиксирован пульс \(bpm) уд/мин.")
                        }
                    }
                }
                lastSyncDate = Date()
                let hasSleep = batch.samples.contains(where: { $0.metric == "sleep" })
                healthKit.ingestBatch(batch.samples) { [weak self] ackIds in
                    self?.sendJsonFrame(type: .healthAck, dict: ["syncIds": ackIds])
                    if batch.samples.count < 50 {
                        self?.syncHealthSummaryToWatch()
                    }
                    if hasSleep {
                        self?.postMorningReadinessIfNeeded()
                    }
                }
                log("Synced \(batch.samples.count) health samples")
            }
        case .workoutRecord:
            if let record = try? JSONDecoder().decode(IncomingWorkoutRecord.self, from: frame.payload) {
                recentWorkouts.insert(record, at: 0)
                if recentWorkouts.count > 10 { recentWorkouts.removeLast() }
                lastSyncDate = Date()
                healthKit.ingestWorkout(record)
                syncHealthSummaryToWatch()
                log("Saved workout: \(record.type)")
            }
        case .ecgRecord:
            if let ecg = try? JSONDecoder().decode(EcgRecord.self, from: frame.payload) {
                healthKit.ingestEcg(ecg)
                lastSyncDate = Date()
                log("Received ECG (\(ecg.samplesMv.count) pts)")
            }
        case .biaRecord:
            if let bia = try? JSONDecoder().decode(BiaRecord.self, from: frame.payload) {
                healthKit.ingestBia(bia)
                lastSyncDate = Date()
                log("Received BIA body composition")
            }
        case .ppgRespRecord:
            if let ppg = try? JSONDecoder().decode(PpgRespRecord.self, from: frame.payload) {
                healthKit.ingestPpgResp(ppg)
                lastSyncDate = Date()
                log("Received PPG/Resp (\(ppg.respiratoryRateBpm) br/min)")
            }
        case .sweatLossRecord:
            if let sweat = try? JSONDecoder().decode(SweatLossRecord.self, from: frame.payload) {
                healthKit.ingestSweatLoss(sweat)
                lastSyncDate = Date()
                log("Received Sweat Loss (\(Int(sweat.sweatLossMl)) ml)")
            }
        case .sensorStatus:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any] {
                watchSensorMeasuring = obj["isMeasuring"] as? Bool ?? false
                watchActiveSensor = obj["activeSensor"] as? String ?? ""
                watchSensorStatusText = obj["statusText"] as? String ?? ""
                watchSensorProgress = obj["progressPercent"] as? Int ?? 0
                watchSleepTracking = obj["isSleepTracking"] as? Bool ?? false
            }
        case .waterLog:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any] {
                let delta = obj["deltaMl"] as? Int ?? 250
                let eventId = obj["id"] as? String
                healthKit.addWater(deltaMl: delta, eventId: eventId)
                syncHealthSummaryToWatch()
                log("Logged +\(delta) ml water from Watch")
            }
        case .deviceStatus:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any] {
                watchFreeStorageMb = obj["freeStorageMb"] as? Int ?? -1
                watchTotalStorageMb = obj["totalStorageMb"] as? Int ?? -1
                watchCanWriteSettings = obj["canWriteSettings"] as? Bool ?? false
            }
        case .muteRule:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let bundleId = obj["bundleId"] as? String,
               let muted = obj["muted"] as? Bool {
                let expiresAt = (obj["expiresAtMs"] as? NSNumber)?.int64Value ?? 0
                if expiresAt > 0 && muted {
                    tempMutedUntilMs[bundleId] = expiresAt
                    log("Muted \(bundleId) for 1h")
                    return
                }
                tempMutedUntilMs.removeValue(forKey: bundleId)
                if bundleId == "*" {
                    muteAll = muted
                } else if muted {
                    mutedBundleIds.insert(bundleId)
                    allowedBundleIds.remove(bundleId)
                } else {
                    mutedBundleIds.remove(bundleId)
                    allowedBundleIds.insert(bundleId)
                }
                saveMuteRules()
            }
        case .discoveredApps:
            if let arr = try? JSONDecoder().decode([String].self, from: frame.payload) {
                discoveredBundleIds.formUnion(arr)
                UserDefaults.standard.set(Array(discoveredBundleIds), forKey: discoveredIdsDefaultsKey)
                log("Discovered \(discoveredBundleIds.count) apps from Watch")
            }
        case .quickReply:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let replyText = obj["replyText"] as? String {
                let title = obj["title"] as? String ?? "Уведомление"
                UIPasteboard.general.string = replyText
                postLocalNotification(
                    title: "Быстрый ответ с часов",
                    body: "«\(replyText)» для \(title) скопировано в буфер обмена"
                )
                log("Quick reply copied (\(replyText.count) chars)")
            }
        case .backupSync:
            let jsonData = (try? (frame.payload as NSData).decompressed(using: .zlib) as Data) ?? frame.payload
            DispatchQueue.main.async {
                self.importBackupJsonData(jsonData, source: "Galaxy Watch 7")
            }
        case .diagnosticsSnapshot:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any] {
                watchProtocolVersion = obj["protocolVersion"] as? Int ?? 1
                watchAncsReady = obj["ancsReady"] as? Bool ?? false
                watchAmsReady = obj["amsReady"] as? Bool ?? false
                if let err = obj["lastError"] as? String, !err.isEmpty {
                    lastErrorText = err
                }
            }
        case .cameraControl:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let action = obj["action"] as? String {
                DispatchQueue.main.async { [weak self] in
                    self?.onCameraControlCommand?(action)
                }
            }
        default:
            break
        }
    }

    private func startFindIphoneAlert() {
        isFindingIphone = true
        keepAliveAudioPlayer?.stop()
        findSoundTimer?.invalidate()
        findAudioPlayer?.stop()

        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default, options: [.duckOthers])
            try session.setActive(true)
            let player = try AVAudioPlayer(data: makeSonarPingWavData())
            player.numberOfLoops = -1
            player.volume = 1.0
            player.prepareToPlay()
            player.play()
            findAudioPlayer = player
        } catch {
            AudioServicesPlayAlertSound(SystemSoundID(1005))
        }

        AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
        findSoundTimer = Timer.scheduledTimer(withTimeInterval: 1.2, repeats: true) { [weak self] _ in
            AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
            if self?.findAudioPlayer?.isPlaying != true {
                AudioServicesPlayAlertSound(SystemSoundID(1005))
            }
        }
        postLocalNotification(title: "Поиск iPhone", body: "Сигнал запущен с Galaxy Watch 7.", timeSensitive: true)
    }

    func stopFindIphoneAlert() {
        findSoundTimer?.invalidate()
        findSoundTimer = nil
        findAudioPlayer?.stop()
        findAudioPlayer = nil
        isFindingIphone = false
        if backgroundKeepAliveEnabled {
            startSilentKeepAlive()
        } else {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    private func makeSonarPingWavData() -> Data {
        let sampleRate = 44100
        let totalSamples = sampleRate // 1.0s loop
        var pcm = [Int16](repeating: 0, count: totalSamples)
        for i in 0..<totalSamples {
            let t = Double(i) / Double(sampleRate)
            var env = 0.0
            var freq = 1320.0
            if t < 0.18 {
                freq = 1320.0
                env = min(t / 0.015, 1.0) * max(1.0 - (t / 0.18), 0.0)
            } else if t >= 0.24 && t < 0.50 {
                let dt = t - 0.24
                freq = 1760.0
                env = min(dt / 0.015, 1.0) * max(1.0 - (dt / 0.26), 0.0)
            }
            let sample = sin(2.0 * Double.pi * freq * t) * env * 0.9
            pcm[i] = Int16(max(min(sample, 1.0), -1.0) * Double(Int16.max))
        }
        let dataSize = UInt32(totalSamples * 2)
        var wav = Data(capacity: 44 + Int(dataSize))
        wav.append(contentsOf: Array("RIFF".utf8))
        var chunkSize = (36 + dataSize).littleEndian
        wav.append(Data(bytes: &chunkSize, count: 4))
        wav.append(contentsOf: Array("WAVEfmt ".utf8))
        var subchunk1: UInt32 = UInt32(16).littleEndian
        var audioFormat: UInt16 = UInt16(1).littleEndian
        var numChannels: UInt16 = UInt16(1).littleEndian
        var srLE: UInt32 = UInt32(sampleRate).littleEndian
        var byteRate: UInt32 = UInt32(sampleRate * 2).littleEndian
        var blockAlign: UInt16 = UInt16(2).littleEndian
        var bitsPerSample: UInt16 = UInt16(16).littleEndian
        wav.append(Data(bytes: &subchunk1, count: 4))
        wav.append(Data(bytes: &audioFormat, count: 2))
        wav.append(Data(bytes: &numChannels, count: 2))
        wav.append(Data(bytes: &srLE, count: 4))
        wav.append(Data(bytes: &byteRate, count: 4))
        wav.append(Data(bytes: &blockAlign, count: 2))
        wav.append(Data(bytes: &bitsPerSample, count: 2))
        wav.append(contentsOf: Array("data".utf8))
        var dataLE = dataSize.littleEndian
        wav.append(Data(bytes: &dataLE, count: 4))
        pcm.withUnsafeBytes { wav.append(contentsOf: $0) }
        return wav
    }

    private func requestLocalNotificationPermission() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    private func postMorningReadinessIfNeeded() {
        let df = DateFormatter()
        df.dateFormat = "yyyy_MM_dd"
        let today = df.string(from: Date())
        let key = "bridge_morning_brief_day"
        if UserDefaults.standard.string(forKey: key) == today { return }
        UserDefaults.standard.set(today, forKey: key)
        let snap = healthKit.analytics
        let mins = healthKit.extended.sleepMinutes
        let sleepStr = mins > 0 ? "\(mins / 60)ч \(mins % 60)м" : "—"
        let vitalsStr = snap.vitalsOutOfRangeCount > 0 ? "\(snap.vitalsOutOfRangeCount) вне нормы" : "в норме"
        postLocalNotification(
            title: "Утренний отчёт",
            body: "Сон \(sleepStr) • Готовность \(snap.energyScore) • Показатели \(vitalsStr)"
        )
    }

    private func postLocalNotification(title: String, body: String, timeSensitive: Bool = false) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        if timeSensitive {
            content.interruptionLevel = .timeSensitive
        }
        let req = UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(req)
    }

    private func recordSentPhoto(id: String, fileName: String, sizeBytes: Int64) {
        let entry = SentPhotoRecord(id: id, fileName: fileName, sizeBytes: sizeBytes, verified: false, sentAt: Date())
        sentPhotosHistory.insert(entry, at: 0)
        if sentPhotosHistory.count > 100 { sentPhotosHistory.removeLast() }
    }

    private func log(_ message: String) {
        logBuffer.append(level: "INFO", category: "BLE", message: message)
        let line = "[\(Self.logTimeFormatter.string(from: Date()))] \(message)"
        let append = {
            self.logs.insert(line, at: 0)
            if self.logs.count > 40 { self.logs.removeLast() }
        }
        if Thread.isMainThread {
            append()
        } else {
            DispatchQueue.main.async(execute: append)
        }
    }
}

extension BluetoothBridgeManager: UNUserNotificationCenterDelegate {
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound])
    }
}

extension BluetoothBridgeManager: CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            log("Bluetooth powered on")
            if let restored = connectedPeripheral {
                restored.delegate = self
                if restored.state == .connected {
                    status = .connected
                    restored.discoverServices([BridgeUuids.bridgeService])
                } else {
                    central.connect(restored, options: nil)
                }
            } else {
                startScanning()
            }
        case .poweredOff:
            status = .bluetoothOff
        case .cameraControl:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let action = obj["action"] as? String {
                DispatchQueue.main.async { [weak self] in
                    self?.onCameraControlCommand?(action)
                }
            }
        default:
            status = .idle
        }
    }

    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        if let peripherals = dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral],
           let first = peripherals.first {
            connectedPeripheral = first
            first.delegate = self
            watchName = first.name ?? "Galaxy Watch 7"
            if let services = first.services,
               let bridgeService = services.first(where: { $0.uuid == BridgeUuids.bridgeService }),
               let chars = bridgeService.characteristics {
                for c in chars {
                    if c.uuid == BridgeUuids.controlChar { controlCharacteristic = c }
                    if c.uuid == BridgeUuids.l2capPsmChar { psmCharacteristic = c }
                }
            }
            if first.state == .connected {
                status = .connected
                sessionStartedAt = Date()
                if psmCharacteristic != nil && !l2capReady && !isOpeningL2cap {
                    scheduleL2capPsmRead(after: 0.4)
                }
            }
            log("Restored peripheral from background (state=\(first.state.rawValue))")
        }
    }

    func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        if let current = connectedPeripheral,
           (current.state == .connected || current.state == .connecting) {
            central.stopScan()
            return
        }
        central.stopScan()
        connectedPeripheral = peripheral
        watchName = peripheral.name ?? "Galaxy Watch 7"
        peripheral.delegate = self
        status = .connecting
        central.connect(peripheral, options: [
            CBConnectPeripheralOptionNotifyOnConnectionKey: true,
            CBConnectPeripheralOptionNotifyOnDisconnectionKey: true
        ])
        scheduleDirectConnectFallback(for: peripheral, after: 10.0)
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        status = .connected
        if sessionStartedAt != nil {
            reconnectCount += 1
        }
        sessionStartedAt = Date()
        cancelConnectionTimers()
        cancelPendingL2capRetry()
        isOpeningL2cap = false
        l2capRetryCount = 0
        didRetryFullServiceDiscovery = false
        lastConnectedAt = Date()
        UserDefaults.standard.set(peripheral.identifier.uuidString, forKey: lastWatchUuidKey)
        watchName = peripheral.name ?? "Galaxy Watch 7"
        log("Connected to \(watchName ?? "Watch")")
        peripheral.discoverServices([BridgeUuids.bridgeService])
        scheduleHandshakeWatchdog(for: peripheral)
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        let wasL2capReady = l2capReady
        let sessionDuration = lastConnectedAt.map { Date().timeIntervalSince($0) } ?? 0
        if let error {
            lastErrorText = error.localizedDescription
        }
        watchAncsReady = false
        watchAmsReady = false
        cancelConnectionTimers()
        cancelPendingL2capRetry()
        isOpeningL2cap = false
        didRetryFullServiceDiscovery = false
        controlCharacteristic = nil
        psmCharacteristic = nil
        closeL2capChannel()
        status = .connecting
        log("Disconnected from Watch (\(error?.localizedDescription ?? "clean"))")

        let delay: TimeInterval
        if isRecyclingBleLink {
            isRecyclingBleLink = false
            delay = 1.5
        } else if wasL2capReady && sessionDuration >= 25.0 {
            consecutiveQuickDrops = 0
            delay = 1.0
        } else {
            consecutiveQuickDrops += 1
            delay = min(1.5 * pow(1.8, Double(consecutiveQuickDrops - 1)), 10.0)
        }

        let options: [String: Any] = [
            CBConnectPeripheralOptionNotifyOnConnectionKey: true,
            CBConnectPeripheralOptionNotifyOnDisconnectionKey: true
        ]
        let item = DispatchWorkItem { [weak self, weak peripheral] in
            guard let self else { return }
            if self.consecutiveQuickDrops >= 3 {
                self.consecutiveQuickDrops = 0
                self.connectedPeripheral = nil
                self.status = .scanning
                self.log("Repeated quick drops — scanning fresh...")
                self.centralManager.scanForPeripherals(
                    withServices: [BridgeUuids.bridgeService],
                    options: [CBCentralManagerScanOptionAllowDuplicatesKey: false]
                )
                return
            }
            guard let peripheral,
                  self.connectedPeripheral === peripheral,
                  peripheral.state == .disconnected else {
                return
            }
            self.centralManager.connect(peripheral, options: options)
            self.scheduleDirectConnectFallback(for: peripheral, after: 8.0)
        }
        reconnectWorkItem = item
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: item)
    }
}

extension BluetoothBridgeManager: CBPeripheralDelegate {
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        if let error {
            log("Service discovery failed: \(error.localizedDescription)")
            return
        }
        guard let services = peripheral.services,
              let bridgeService = services.first(where: { $0.uuid == BridgeUuids.bridgeService }) else {
            log("Bridge service missing in GATT cache — retrying full discovery...")
            if !didRetryFullServiceDiscovery {
                didRetryFullServiceDiscovery = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { [weak peripheral] in
                    if peripheral?.state == .connected {
                        peripheral?.discoverServices(nil)
                    }
                }
            }
            return
        }
        peripheral.discoverCharacteristics(
            [BridgeUuids.deviceInfoChar, BridgeUuids.controlChar, BridgeUuids.l2capPsmChar],
            for: bridgeService
        )
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        if let error {
            log("Characteristic discovery failed: \(error.localizedDescription)")
            return
        }
        guard let chars = service.characteristics else { return }
        for char in chars {
            switch char.uuid {
            case BridgeUuids.deviceInfoChar:
                peripheral.readValue(for: char)
            case BridgeUuids.controlChar:
                controlCharacteristic = char
                peripheral.setNotifyValue(true, for: char)
            case BridgeUuids.l2capPsmChar:
                psmCharacteristic = char
                if !l2capReady && !isOpeningL2cap {
                    scheduleL2capPsmRead(after: 0.6)
                }
            case .cameraControl:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let action = obj["action"] as? String {
                DispatchQueue.main.async { [weak self] in
                    self?.onCameraControlCommand?(action)
                }
            }
        default:
                break
            }
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            log("GATT read failed (\(characteristic.uuid.uuidString.prefix(4))): \(error.localizedDescription)")
            return
        }
        guard let data = characteristic.value else { return }
        if characteristic.uuid == BridgeUuids.deviceInfoChar {
            deviceInfoText = String(decoding: data, as: UTF8.self)
        } else if characteristic.uuid == BridgeUuids.l2capPsmChar, data.count >= 2 {
            let psm = UInt16(data[0]) | (UInt16(data[1]) << 8)
            if psm > 0 {
                guard !l2capReady, !isOpeningL2cap else { return }
                isOpeningL2cap = true
                log("Opening L2CAP channel PSM \(psm)...")
                peripheral.openL2CAPChannel(CBL2CAPPSM(psm))
            }
        } else if characteristic.uuid == BridgeUuids.controlChar {
            let cmd = String(decoding: data, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
            switch cmd {
            case "FIND_START":
                log("GATT wakeup: FIND_START")
                startFindIphoneAlert()
            case "FIND_STOP":
                log("GATT wakeup: FIND_STOP")
                stopFindIphoneAlert()
            case "SYNC_WAKE":
                log("GATT wakeup: SYNC_WAKE")
                if !l2capReady && !isOpeningL2cap {
                    scheduleL2capPsmRead(after: 0.3)
                    scheduleHandshakeWatchdog(for: peripheral)
                }
            case .cameraControl:
            if let obj = try? JSONSerialization.jsonObject(with: frame.payload) as? [String: Any],
               let action = obj["action"] as? String {
                DispatchQueue.main.async { [weak self] in
                    self?.onCameraControlCommand?(action)
                }
            }
        default:
                break
            }
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didOpen channel: CBL2CAPChannel?, error: Error?) {
        isOpeningL2cap = false
        cancelPendingL2capRetry()
        guard error == nil, let channel else {
            log("L2CAP open failed: \(error?.localizedDescription ?? "unknown")")
            if peripheral.state == .connected {
                l2capRetryCount += 1
                if l2capRetryCount == 1 {
                    scheduleL2capPsmRead(after: 1.5, resetWatchServer: false)
                } else if l2capRetryCount == 2 {
                    scheduleL2capPsmRead(after: 2.0, resetWatchServer: true)
                } else if bleRecycleCount < 3 {
                    bleRecycleCount += 1
                    isRecyclingBleLink = true
                    log("L2CAP stuck — recycling BLE link (\(bleRecycleCount)/3)...")
                    centralManager.cancelPeripheralConnection(peripheral)
                } else {
                    log("L2CAP recovery paused — tap Ping or Reconnect")
                }
            }
            return
        }
        handshakeWatchdogWorkItem?.cancel()
        handshakeWatchdogWorkItem = nil
        l2capRetryCount = 0
        bleRecycleCount = 0
        consecutiveQuickDrops = 0
        isRecyclingBleLink = false
        closeL2capChannel()
        l2capChannel = channel
        channel.inputStream.delegate = self
        channel.inputStream.schedule(in: .main, forMode: .common)
        channel.inputStream.open()
        channel.outputStream.open()
        let outStream = channel.outputStream
        l2capWriteQueue.async { [weak self] in
            self?.activeOutputStream = outStream
        }
        l2capReady = true
        log("L2CAP channel ready (PSM \(channel.psm))")
        sendIphoneBattery()
        saveAndSyncAlarms()
        syncMuteRulesToWatch()
        let savedTimeout = UserDefaults.standard.integer(forKey: watchTimeoutDefaultsKey)
        if savedTimeout >= 5000 {
            sendJsonFrame(type: .deviceControl, dict: ["action": "setScreenTimeout", "value": savedTimeout])
        }
        if watchEcoMode {
            sendJsonFrame(type: .deviceControl, dict: ["action": "setEcoMode", "value": true])
        }
        requestWatchStatus()
        syncHealthSummaryToWatch()
        syncSavedUserProfileToWatch()
        saveAndSyncQrWallet()
        syncCalendarAndWeatherToWatch()
        sendWatchFaceConfigToWatch()
        refreshRssi()
        if !activeBlePhotoQueue.isEmpty {
            let pending = activeBlePhotoQueue
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { [weak self] in
                self?.sendPhotosViaL2cap(pending)
            }
        }

        if healthKit.isLocalStoreEmpty && alarms.isEmpty && mutedBundleIds.isEmpty && !didRequestAutoRestore {
            didRequestAutoRestore = true
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { [weak self] in
                self?.requestBackupFromWatch()
            }
        } else if !healthKit.isLocalStoreEmpty {
            let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
            let lastMs = Int64(UserDefaults.standard.double(forKey: lastWatchBackupMsKey))
            if nowMs - lastMs >= 86_400_000 {
                DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) { [weak self] in
                    self?.sendBackupToWatch(manual: false)
                }
            }
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didReadRSSI RSSI: NSNumber, error: Error?) {
        if error == nil {
            watchRssiDbm = RSSI.intValue
        }
    }
}

extension BluetoothBridgeManager: StreamDelegate {
    func stream(_ aStream: Stream, handle eventCode: Stream.Event) {
        if eventCode == .endEncountered || eventCode == .errorOccurred {
            log("L2CAP stream closed/errored, scheduling recovery...")
            closeL2capChannel()
            scheduleL2capPsmRead(after: 2.0, resetWatchServer: false)
            return
        }
        guard eventCode == .hasBytesAvailable, let input = aStream as? InputStream else { return }
        var temp = [UInt8](repeating: 0, count: 4096)
        let readCount = input.read(&temp, maxLength: temp.count)
        if readCount > 0 {
            incomingBuffer.append(temp, count: readCount)
            while let frame = L2capFraming.decodeNext(from: &incomingBuffer) {
                handleIncomingFrame(frame)
            }
        }
    }
}
