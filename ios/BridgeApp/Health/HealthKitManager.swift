import Foundation
import HealthKit
import UIKit

struct IncomingHealthSample: Codable {
    let syncId: String
    let metric: String
    let value: Double
    let startMs: Int64
    let endMs: Int64
}

struct IncomingWorkoutRecord: Codable {
    let syncId: String
    let type: String
    let startMs: Int64
    let endMs: Int64
    let calories: Double
    let distance: Double
}

struct DailyHealthSummary: Codable {
    let totalSteps: Int
    let activeCalories: Int
    let distanceMeters: Int
    let updatedAtMs: Int64
}

struct EcgRecord: Codable, Identifiable {
    var id: Int64 { timestampMs }
    let timestampMs: Int64
    let durationSec: Int
    let samplesMv: [Double]
}

struct BiaRecord: Codable, Identifiable {
    var id: Int64 { timestampMs }
    let timestampMs: Int64
    let bodyFatRatio: Double
    let skeletalMuscleMass: Double
    let totalBodyWater: Double
    let basalMetabolicRate: Double
    let bodyFatMass: Double?
    let fatFreeMass: Double?
    let skeletalMuscleRatio: Double?
    let impedanceMagnitude: Double?
}

struct PpgRespRecord: Codable, Identifiable {
    var id: Int64 { timestampMs }
    let timestampMs: Int64
    let respiratoryRateBpm: Int
    let samples: [Double]
}

struct SweatLossRecord: Codable, Identifiable {
    var id: Int64 { timestampMs }
    let timestampMs: Int64
    let sweatLossMl: Double
    let exerciseType: String
}

struct ExtendedHealthMetrics {
    var latestHeartRate: Int = 0
    var minHeartRate: Int = 0
    var maxHeartRate: Int = 0
    var latestSpO2: Int = 0
    var latestHrvMs: Int = 0
    var latestSkinTempC: Double = 0
    var latestAmbientTempC: Double? = nil
    var latestEdaMicroS: Double? = nil
    var sleepMinutes: Int = 0
    var floorsToday: Int = 0
    var recentWorkouts: [IncomingWorkoutRecord] = []
}

/// Manages health metrics with a built-in local persistent store (works on free Apple IDs
/// without HealthKit entitlement) and optional Apple Health (HealthKit) sync when authorized.
final class HealthKitManager: ObservableObject {
    @Published private(set) var isAuthorized = false
    @Published private(set) var usingLocalFallback = true
    @Published private(set) var authErrorMessage: String?
    @Published private(set) var todaySummary = DailyHealthSummary(
        totalSteps: 0,
        activeCalories: 0,
        distanceMeters: 0,
        updatedAtMs: 0
    )
    @Published private(set) var extended = ExtendedHealthMetrics()
    @Published private(set) var latestEcg: EcgRecord?
    @Published private(set) var latestBia: BiaRecord?
    @Published private(set) var latestPpgResp: PpgRespRecord?
    @Published private(set) var latestSweatLoss: SweatLossRecord?
    @Published private(set) var pendingBufferCount = 0

    private let store = HKHealthStore()
    private let bufferQueue = DispatchQueue(label: "com.bridge.health.buffer")
    private let watchDevice = HKDevice(
        name: "Galaxy Watch 7",
        manufacturer: "Samsung",
        model: "Galaxy Watch 7",
        hardwareVersion: "Exynos W1000",
        firmwareVersion: "WearOS 5",
        softwareVersion: "Bridge",
        localIdentifier: "gw7-bridge",
        udiDeviceIdentifier: nil
    )

    private var pendingSamples: [IncomingHealthSample] = []
    private var pendingWorkouts: [IncomingWorkoutRecord] = []
    private var localSamples: [String: IncomingHealthSample] = [:]
    private var localWorkouts: [String: IncomingWorkoutRecord] = [:]
    private var localEcg: EcgRecord?
    private var localBia: BiaRecord?
    private var localPpgResp: PpgRespRecord?
    private var localSweatLoss: SweatLossRecord?

    private var appSupportDir: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private var bufferURL: URL { appSupportDir.appendingPathComponent("health_pending_buffer.json") }
    private var localStoreURL: URL { appSupportDir.appendingPathComponent("local_health_store.json") }

    init() {
        loadLocalStore()
        loadPendingBuffer()
        refreshTodaySummary(completion: nil)
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(onProtectedDataAvailable),
            name: UIApplication.protectedDataDidBecomeAvailableNotification,
            object: nil
        )
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
    }

    private func isProtectedDataAvailableSync() -> Bool {
        if Thread.isMainThread {
            return UIApplication.shared.isProtectedDataAvailable
        }
        return DispatchQueue.main.sync { UIApplication.shared.isProtectedDataAvailable }
    }

    func requestAuthorization() {
        guard HKHealthStore.isHealthDataAvailable() else {
            DispatchQueue.main.async {
                self.authErrorMessage = "HealthKit недоступен на этом устройстве"
            }
            return
        }

        let typesToShare: Set<HKSampleType> = [
            HKQuantityType(.stepCount),
            HKQuantityType(.activeEnergyBurned),
            HKQuantityType(.distanceWalkingRunning),
            HKQuantityType(.flightsClimbed),
            HKQuantityType(.heartRate),
            HKQuantityType(.oxygenSaturation),
            HKQuantityType(.heartRateVariabilitySDNN),
            HKCategoryType(.sleepAnalysis),
            HKWorkoutType.workoutType()
        ]
        let typesToRead: Set<HKObjectType> = [
            HKQuantityType(.stepCount),
            HKQuantityType(.activeEnergyBurned),
            HKQuantityType(.distanceWalkingRunning),
            HKQuantityType(.heartRate)
        ]

        store.requestAuthorization(toShare: typesToShare, read: typesToRead) { [weak self] ok, error in
            DispatchQueue.main.async {
                self?.isAuthorized = ok
                self?.usingLocalFallback = !ok
                if let error {
                    self?.authErrorMessage = error.localizedDescription
                } else {
                    self?.authErrorMessage = nil
                }
                if ok {
                    self?.flushPendingBuffer()
                    self?.refreshTodaySummary(completion: nil)
                }
            }
        }
    }

    func ingestBatch(_ samples: [IncomingHealthSample], ackHandler: @escaping ([String]) -> Void) {
        bufferQueue.async {
            for s in samples {
                self.localSamples[s.syncId] = s
            }
            self.pruneAndSaveLocalStoreLocked()
            let local = self.computeLocalSummaryLocked()
            let ext = self.computeExtendedMetricsLocked()
            DispatchQueue.main.async {
                self.todaySummary = local
                self.extended = ext
            }
        }

        // Always ACK watch so its SQLite queue drains cleanly
        ackHandler(samples.map(\.syncId))

        guard isAuthorized else { return }

        if !isProtectedDataAvailableSync() {
            bufferQueue.async {
                self.pendingSamples.append(contentsOf: samples)
                self.savePendingBufferLocked()
            }
            return
        }

        let hkObjects = samples.compactMap { buildSample($0) }
        guard !hkObjects.isEmpty else { return }

        store.save(hkObjects) { [weak self] success, _ in
            if success {
                self?.refreshTodaySummary(completion: nil)
            } else {
                self?.bufferQueue.async {
                    self?.pendingSamples.append(contentsOf: samples)
                    self?.savePendingBufferLocked()
                }
            }
        }
    }

    func ingestWorkout(_ record: IncomingWorkoutRecord) {
        bufferQueue.async {
            self.localWorkouts[record.syncId] = record
            self.pruneAndSaveLocalStoreLocked()
            let local = self.computeLocalSummaryLocked()
            let ext = self.computeExtendedMetricsLocked()
            DispatchQueue.main.async {
                self.todaySummary = local
                self.extended = ext
            }
        }

        guard isAuthorized else { return }

        if !isProtectedDataAvailableSync() {
            bufferQueue.async {
                self.pendingWorkouts.append(record)
                self.savePendingBufferLocked()
            }
            return
        }

        let start = Date(timeIntervalSince1970: Double(record.startMs) / 1000.0)
        let end = max(start, Date(timeIntervalSince1970: Double(record.endMs) / 1000.0))
        let activityType: HKWorkoutActivityType = switch record.type {
        case "walking": .walking
        case "cycling": .cycling
        case "strength": .traditionalStrengthTraining
        default: .running
        }

        let config = HKWorkoutConfiguration()
        config.activityType = activityType
        let builder = HKWorkoutBuilder(healthStore: store, configuration: config, device: watchDevice)
        builder.beginCollection(withStart: start) { _, _ in
            var samples: [HKSample] = []
            if record.calories > 0 {
                samples.append(
                    HKQuantitySample(
                        type: HKQuantityType(.activeEnergyBurned),
                        quantity: HKQuantity(unit: .kilocalorie(), doubleValue: record.calories),
                        start: start,
                        end: end,
                        device: self.watchDevice,
                        metadata: [HKMetadataKeySyncIdentifier: "\(record.syncId)_cal", HKMetadataKeySyncVersion: 1]
                    )
                )
            }
            if record.distance > 0 {
                samples.append(
                    HKQuantitySample(
                        type: HKQuantityType(.distanceWalkingRunning),
                        quantity: HKQuantity(unit: .meter(), doubleValue: record.distance),
                        start: start,
                        end: end,
                        device: self.watchDevice,
                        metadata: [HKMetadataKeySyncIdentifier: "\(record.syncId)_dist", HKMetadataKeySyncVersion: 1]
                    )
                )
            }
            let finish = {
                builder.endCollection(withEnd: end) { _, _ in
                    builder.finishWorkout { _, _ in
                        self.refreshTodaySummary(completion: nil)
                    }
                }
            }
            if samples.isEmpty {
                finish()
            } else {
                builder.add(samples) { _, _ in finish() }
            }
        }
    }

    func ingestEcg(_ record: EcgRecord) {
        bufferQueue.async {
            self.localEcg = record
            DispatchQueue.main.async { self.latestEcg = record }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    func ingestBia(_ record: BiaRecord) {
        bufferQueue.async {
            self.localBia = record
            DispatchQueue.main.async { self.latestBia = record }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    func ingestPpgResp(_ record: PpgRespRecord) {
        bufferQueue.async {
            self.localPpgResp = record
            DispatchQueue.main.async { self.latestPpgResp = record }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    func ingestSweatLoss(_ record: SweatLossRecord) {
        bufferQueue.async {
            self.localSweatLoss = record
            DispatchQueue.main.async { self.latestSweatLoss = record }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    func refreshTodaySummary(completion: ((DailyHealthSummary) -> Void)?) {
        let (local, ext) = bufferQueue.sync {
            (computeLocalSummaryLocked(), computeExtendedMetricsLocked())
        }
        guard isAuthorized else {
            DispatchQueue.main.async {
                self.todaySummary = local
                self.extended = ext
                completion?(local)
            }
            return
        }

        let startOfDay = Calendar.current.startOfDay(for: Date())
        let predicate = HKQuery.predicateForSamples(withStart: startOfDay, end: Date(), options: .strictStartDate)

        let group = DispatchGroup()
        var steps = 0
        var cals = 0
        var dist = 0

        group.enter()
        querySum(.stepCount, unit: .count(), predicate: predicate) { val in
            steps = Int(val)
            group.leave()
        }

        group.enter()
        querySum(.activeEnergyBurned, unit: .kilocalorie(), predicate: predicate) { val in
            cals = Int(val)
            group.leave()
        }

        group.enter()
        querySum(.distanceWalkingRunning, unit: .meter(), predicate: predicate) { val in
            dist = Int(val)
            group.leave()
        }

        group.notify(queue: .main) {
            let summary = DailyHealthSummary(
                totalSteps: max(steps, local.totalSteps),
                activeCalories: max(cals, local.activeCalories),
                distanceMeters: max(dist, local.distanceMeters),
                updatedAtMs: Int64(Date().timeIntervalSince1970 * 1000)
            )
            self.todaySummary = summary
            completion?(summary)
        }
    }

    private func querySum(
        _ id: HKQuantityTypeIdentifier,
        unit: HKUnit,
        predicate: NSPredicate,
        completion: @escaping (Double) -> Void
    ) {
        let query = HKStatisticsQuery(
            quantityType: HKQuantityType(id),
            quantitySamplePredicate: predicate,
            options: .cumulativeSum
        ) { _, stats, _ in
            completion(stats?.sumQuantity()?.doubleValue(for: unit) ?? 0)
        }
        store.execute(query)
    }

    private func buildSample(_ item: IncomingHealthSample) -> HKSample? {
        let start = Date(timeIntervalSince1970: Double(item.startMs) / 1000.0)
        let end = max(start, Date(timeIntervalSince1970: Double(item.endMs) / 1000.0))
        let meta: [String: Any] = [
            HKMetadataKeySyncIdentifier: item.syncId,
            HKMetadataKeySyncVersion: 1
        ]

        switch item.metric {
        case "steps":
            return HKQuantitySample(
                type: HKQuantityType(.stepCount),
                quantity: HKQuantity(unit: .count(), doubleValue: item.value),
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        case "calories":
            return HKQuantitySample(
                type: HKQuantityType(.activeEnergyBurned),
                quantity: HKQuantity(unit: .kilocalorie(), doubleValue: item.value),
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        case "distance":
            return HKQuantitySample(
                type: HKQuantityType(.distanceWalkingRunning),
                quantity: HKQuantity(unit: .meter(), doubleValue: item.value),
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        case "floors":
            return HKQuantitySample(
                type: HKQuantityType(.flightsClimbed),
                quantity: HKQuantity(unit: .count(), doubleValue: item.value),
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        case "heart_rate":
            return HKQuantitySample(
                type: HKQuantityType(.heartRate),
                quantity: HKQuantity(unit: HKUnit.count().unitDivided(by: .minute()), doubleValue: item.value),
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        case "spo2":
            let ratio = min(max(item.value / 100.0, 0.0), 1.0)
            return HKQuantitySample(
                type: HKQuantityType(.oxygenSaturation),
                quantity: HKQuantity(unit: .percent(), doubleValue: ratio),
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        case "hrv":
            return HKQuantitySample(
                type: HKQuantityType(.heartRateVariabilitySDNN),
                quantity: HKQuantity(unit: .secondUnit(with: .milli), doubleValue: item.value),
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        case "sleep":
            return HKCategorySample(
                type: HKCategoryType(.sleepAnalysis),
                value: HKCategoryValueSleepAnalysis.asleepUnspecified.rawValue,
                start: start,
                end: end,
                device: watchDevice,
                metadata: meta
            )
        default:
            return nil
        }
    }

    @objc private func onProtectedDataAvailable() {
        flushPendingBuffer()
    }

    private func flushPendingBuffer() {
        guard isAuthorized, isProtectedDataAvailableSync() else { return }
        bufferQueue.async {
            let samplesCopy = self.pendingSamples
            let workoutsCopy = self.pendingWorkouts
            guard !samplesCopy.isEmpty || !workoutsCopy.isEmpty else { return }
            self.pendingSamples.removeAll()
            self.pendingWorkouts.removeAll()
            self.savePendingBufferLocked()

            if !samplesCopy.isEmpty {
                self.ingestBatch(samplesCopy) { _ in }
            }
            workoutsCopy.forEach { self.ingestWorkout($0) }
        }
    }

    private struct BufferPayload: Codable {
        let samples: [IncomingHealthSample]
        let workouts: [IncomingWorkoutRecord]
        var latestEcg: EcgRecord?
        var latestBia: BiaRecord?
        var latestPpgResp: PpgRespRecord?
        var latestSweatLoss: SweatLossRecord?
    }

    private func savePendingBufferLocked() {
        let payload = BufferPayload(samples: pendingSamples, workouts: pendingWorkouts)
        if let data = try? JSONEncoder().encode(payload) {
            try? data.write(to: bufferURL, options: .completeFileProtectionUntilFirstUserAuthentication)
        }
        let count = pendingSamples.count + pendingWorkouts.count
        DispatchQueue.main.async {
            self.pendingBufferCount = count
        }
    }

    private func loadPendingBuffer() {
        bufferQueue.sync {
            guard let data = try? Data(contentsOf: bufferURL),
                  let payload = try? JSONDecoder().decode(BufferPayload.self, from: data) else { return }
            pendingSamples = payload.samples
            pendingWorkouts = payload.workouts
            pendingBufferCount = pendingSamples.count + pendingWorkouts.count
        }
    }

    private func computeLocalSummaryLocked() -> DailyHealthSummary {
        let startOfDayMs = Int64(Calendar.current.startOfDay(for: Date()).timeIntervalSince1970 * 1000)
        var steps = 0.0
        var cals = 0.0
        var dist = 0.0

        for s in localSamples.values where s.startMs >= startOfDayMs {
            switch s.metric {
            case "steps": steps += s.value
            case "calories": cals += s.value
            case "distance": dist += s.value
            default: break
            }
        }
        return DailyHealthSummary(
            totalSteps: Int(steps),
            activeCalories: Int(cals),
            distanceMeters: Int(dist),
            updatedAtMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
    }

    private func pruneAndSaveLocalStoreLocked() {
        let cutoffMs = Int64(Date().addingTimeInterval(-7 * 86400).timeIntervalSince1970 * 1000)
        localSamples = localSamples.filter { $0.value.startMs >= cutoffMs }
        localWorkouts = localWorkouts.filter { $0.value.startMs >= cutoffMs }
        let payload = BufferPayload(
            samples: Array(localSamples.values),
            workouts: Array(localWorkouts.values),
            latestEcg: localEcg,
            latestBia: localBia,
            latestPpgResp: localPpgResp,
            latestSweatLoss: localSweatLoss
        )
        if let data = try? JSONEncoder().encode(payload) {
            try? data.write(to: localStoreURL, options: .completeFileProtectionUntilFirstUserAuthentication)
        }
    }

    private func loadLocalStore() {
        bufferQueue.sync {
            guard let data = try? Data(contentsOf: localStoreURL),
                  let payload = try? JSONDecoder().decode(BufferPayload.self, from: data) else { return }
            localSamples = Dictionary(uniqueKeysWithValues: payload.samples.map { ($0.syncId, $0) })
            localWorkouts = Dictionary(uniqueKeysWithValues: payload.workouts.map { ($0.syncId, $0) })
            localEcg = payload.latestEcg
            localBia = payload.latestBia
            localPpgResp = payload.latestPpgResp
            localSweatLoss = payload.latestSweatLoss
            let ecg = payload.latestEcg
            let bia = payload.latestBia
            let ppg = payload.latestPpgResp
            let sweat = payload.latestSweatLoss
            DispatchQueue.main.async {
                self.latestEcg = ecg
                self.latestBia = bia
                self.latestPpgResp = ppg
                self.latestSweatLoss = sweat
            }
        }
    }

    private func computeExtendedMetricsLocked() -> ExtendedHealthMetrics {
        let startOfDayMs = Int64(Calendar.current.startOfDay(for: Date()).timeIntervalSince1970 * 1000)
        var ext = ExtendedHealthMetrics()
        var hrValues: [Int] = []
        var latestHrTs: Int64 = 0
        var latestSpo2Ts: Int64 = 0
        var latestHrvTs: Int64 = 0
        var latestTempTs: Int64 = 0
        var latestAmbientTs: Int64 = 0
        var latestEdaTs: Int64 = 0
        var sleepIntervals: [(Int64, Int64)] = []

        for s in localSamples.values where s.startMs >= startOfDayMs || (s.metric == "sleep" && s.endMs >= startOfDayMs) {
            switch s.metric {
            case "heart_rate":
                let v = Int(s.value)
                if v > 0 {
                    hrValues.append(v)
                    if s.startMs >= latestHrTs {
                        latestHrTs = s.startMs
                        ext.latestHeartRate = v
                    }
                }
            case "spo2":
                if s.startMs >= latestSpo2Ts {
                    latestSpo2Ts = s.startMs
                    ext.latestSpO2 = Int(s.value)
                }
            case "hrv":
                if s.startMs >= latestHrvTs {
                    latestHrvTs = s.startMs
                    ext.latestHrvMs = Int(s.value)
                }
            case "skin_temp":
                if s.startMs >= latestTempTs {
                    latestTempTs = s.startMs
                    ext.latestSkinTempC = s.value
                }
            case "ambient_temp":
                if s.startMs >= latestAmbientTs {
                    latestAmbientTs = s.startMs
                    ext.latestAmbientTempC = s.value
                }
            case "eda":
                if s.startMs >= latestEdaTs {
                    latestEdaTs = s.startMs
                    ext.latestEdaMicroS = s.value
                }
            case "floors":
                ext.floorsToday += Int(s.value)
            case "sleep":
                if s.endMs > s.startMs {
                    sleepIntervals.append((s.startMs, s.endMs))
                }
            default:
                break
            }
        }
        if !sleepIntervals.isEmpty {
            let sorted = sleepIntervals.sorted { $0.0 < $1.0 }
            var merged: [(Int64, Int64)] = [sorted[0]]
            for interval in sorted.dropFirst() {
                if interval.0 <= merged[merged.count - 1].1 {
                    merged[merged.count - 1].1 = max(merged[merged.count - 1].1, interval.1)
                } else {
                    merged.append(interval)
                }
            }
            let totalMs = merged.reduce(Int64(0)) { $0 + max($1.1 - $1.0, 0) }
            ext.sleepMinutes = Int(totalMs / 60_000)
        }
        ext.minHeartRate = hrValues.min() ?? 0
        ext.maxHeartRate = hrValues.max() ?? 0
        ext.recentWorkouts = localWorkouts.values
            .sorted { $0.startMs > $1.startMs }
            .prefix(10)
            .map { $0 }
        return ext
    }
}
