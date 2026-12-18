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
    var avgHr: Int? = nil
    var maxHr: Int? = nil
    var activeDurationSec: Int? = nil
    var paceSecPerKm: Int? = nil
    var sweatLossMl: Double? = nil
}

struct SleepStagesBreakdown: Codable {
    let deepPct: Double
    let lightPct: Double
    let remPct: Double
    let awakePct: Double
}

struct TileVitalItem: Codable {
    let id: String
    let inRange: Bool
    let position: Double
}

struct DailyHealthSummary: Codable {
    let totalSteps: Int
    let activeCalories: Int
    let distanceMeters: Int
    let updatedAtMs: Int64
    var energyScore: Int = 0
    var energyLabel: String = "Нет данных"
    var sleepMinutes: Int = 0
    var sleepScore: Int = 0
    var restingHrBpm: Int = 0
    var latestHrBpm: Int = 0
    var vo2Max: Double = 0
    var vo2MaxLevel: String = "—"
    var vitalsOutOfRange: Int = 0
    var vitalsItems: [TileVitalItem] = []
    var waterMl: Int = 0
    var waterGoalMl: Int = 2200
    var stepsGoal: Int = 10000
    var caloriesGoal: Int = 500
    var sleepDeepPct: Double = 0
    var sleepLightPct: Double = 0
    var sleepRemPct: Double = 0
    var sleepAwakePct: Double = 0
    var lastWorkoutType: String = ""
    var lastWorkoutMins: Int = 0
    var lastWorkoutKcal: Int = 0
    var lastWorkoutAvgHr: Int = 0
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

struct DailyMetricPoint: Identifiable {
    let id: String
    let date: Date
    let label: String
    let value: Double
}

struct SleepDayStat: Identifiable {
    let id: Date
    let date: Date
    let label: String
    let minutes: Int
    let qualityScore: Int
    let avgHr: Int
    let avgHrv: Int
    var stages: SleepStagesBreakdown? = nil
}

struct HealthTrendItem: Identifiable {
    let id: String
    let title: String
    let detail: String
    let isPositive: Bool
    let isUp: Bool
}

struct VitalMetricStatus: Identifiable {
    let id: String
    let title: String
    let valueText: String
    let baselineText: String
    let isInRange: Bool
    let icon: String
}

struct HrZoneStat: Identifiable {
    let id: Int
    let name: String
    let rangeText: String
    let count: Int
    let percent: Double
}

struct HealthAnalyticsSnapshot {
    var sleepDays: [SleepDayStat] = []
    var avgSleepMinutes: Int = 0
    var avgSleepQuality: Int = 0
    var stepsDays: [DailyMetricPoint] = []
    var avgSteps: Int = 0
    var hrPoints: [DailyMetricPoint] = []
    var hrvDays: [DailyMetricPoint] = []
    var spo2Days: [DailyMetricPoint] = []
    var tempDays: [DailyMetricPoint] = []
    var recentSamples: [IncomingHealthSample] = []
    var restingHrBpm: Int = 0
    var latestHrRecoveryBpm: Int = 0
    var vo2MaxEstimate: Double = 0
    var vo2MaxLevel: String = "—"
    var trends: [HealthTrendItem] = []
    var energyScore: Int = 0
    var energyLabel: String = "Нет данных"
    var energyAdvice: String = "Носите часы днём и ночью для расчёта индекса готовности."
    var vitals: [VitalMetricStatus] = []
    var vitalsOutOfRangeCount: Int = 0
    var hrZones: [HrZoneStat] = []
    var bmiValue: Double = 0
    var bmiCategory: String = "—"
    var todaySweatMl: Int = 0
    var sleepDebtMinutes: Int = 0
    var latestSleepStages: SleepStagesBreakdown? = nil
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
    @Published private(set) var ecgHistory: [EcgRecord] = []
    @Published private(set) var biaHistory: [BiaRecord] = []
    @Published private(set) var ppgHistory: [PpgRespRecord] = []
    @Published private(set) var sweatHistory: [SweatLossRecord] = []
    @Published private(set) var analytics = HealthAnalyticsSnapshot()
    @Published private(set) var todayWaterMl: Int = 0
    @Published private(set) var pendingBufferCount = 0
    @Published private(set) var totalArchivedDays: Int = 0
    @Published private(set) var totalArchivedMonths: Int = 0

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
    private var localEcgHistory: [EcgRecord] = []
    private var localBiaHistory: [BiaRecord] = []
    private var localPpgHistory: [PpgRespRecord] = []
    private var localSweatHistory: [SweatLossRecord] = []
    private var localRollupArchive = HealthRollupArchive()

    private var appSupportDir: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private var documentsDir: URL {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private var bufferURL: URL { appSupportDir.appendingPathComponent("health_pending_buffer.json") }
    private var legacyLocalStoreURL: URL { appSupportDir.appendingPathComponent("local_health_store.json") }
    private var localStoreURL: URL { documentsDir.appendingPathComponent("local_health_store.json") }
    private var localStoreBackupURL: URL { documentsDir.appendingPathComponent("local_health_store.json.bak") }
    private var rollupArchiveURL: URL { documentsDir.appendingPathComponent("health_rollup_archive.json") }

    init() {
        todayWaterMl = UserDefaults.standard.integer(forKey: Self.waterDayKey())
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
        let ackIds = samples.map(\.syncId)
        bufferQueue.async {
            for s in samples {
                self.localSamples[s.syncId] = s
            }
            self.pruneAndSaveLocalStoreLocked()
            let local = self.computeLocalSummaryLocked()
            let ext = self.computeExtendedMetricsLocked()
            let snap = self.computeAnalyticsLocked()
            DispatchQueue.main.async {
                self.todaySummary = local
                self.extended = ext
                self.analytics = snap
                ackHandler(ackIds)
            }
        }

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
            let snap = self.computeAnalyticsLocked()
            DispatchQueue.main.async {
                self.todaySummary = local
                self.extended = ext
                self.analytics = snap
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
            self.localEcgHistory.removeAll { $0.timestampMs == record.timestampMs }
            self.localEcgHistory.insert(record, at: 0)
            if self.localEcgHistory.count > 30 { self.localEcgHistory.removeLast() }
            let hist = self.localEcgHistory
            DispatchQueue.main.async {
                self.latestEcg = record
                self.ecgHistory = hist
            }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    func ingestBia(_ record: BiaRecord) {
        bufferQueue.async {
            self.localBia = record
            self.localBiaHistory.removeAll { $0.timestampMs == record.timestampMs }
            self.localBiaHistory.insert(record, at: 0)
            if self.localBiaHistory.count > 30 { self.localBiaHistory.removeLast() }
            let hist = self.localBiaHistory
            DispatchQueue.main.async {
                self.latestBia = record
                self.biaHistory = hist
            }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    func ingestPpgResp(_ record: PpgRespRecord) {
        bufferQueue.async {
            self.localPpgResp = record
            self.localPpgHistory.removeAll { $0.timestampMs == record.timestampMs }
            self.localPpgHistory.insert(record, at: 0)
            if self.localPpgHistory.count > 30 { self.localPpgHistory.removeLast() }
            let hist = self.localPpgHistory
            DispatchQueue.main.async {
                self.latestPpgResp = record
                self.ppgHistory = hist
            }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    func ingestSweatLoss(_ record: SweatLossRecord) {
        bufferQueue.async {
            self.localSweatLoss = record
            self.localSweatHistory.removeAll { $0.timestampMs == record.timestampMs }
            self.localSweatHistory.insert(record, at: 0)
            if self.localSweatHistory.count > 30 { self.localSweatHistory.removeLast() }
            let hist = self.localSweatHistory
            let snap = self.computeAnalyticsLocked()
            DispatchQueue.main.async {
                self.latestSweatLoss = record
                self.sweatHistory = hist
                self.analytics = snap
            }
            self.pruneAndSaveLocalStoreLocked()
        }
    }

    private static let waterDateFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateFormat = "yyyy_MM_dd"
        return df
    }()

    private static func waterDayKey() -> String {
        "bridge_water_\(waterDateFormatter.string(from: Date()))"
    }

    func addWater(deltaMl: Int, eventId: String? = nil) {
        if let eventId, !eventId.isEmpty {
            let seenKey = "bridge_water_seen_ids"
            var seen = UserDefaults.standard.stringArray(forKey: seenKey) ?? []
            if seen.contains(eventId) {
                return
            }
            seen.append(eventId)
            if seen.count > 100 {
                seen.removeFirst(seen.count - 100)
            }
            UserDefaults.standard.set(seen, forKey: seenKey)
        }
        let key = Self.waterDayKey()
        let current = UserDefaults.standard.integer(forKey: key)
        let updated = max(0, current + deltaMl)
        UserDefaults.standard.set(updated, forKey: key)
        DispatchQueue.main.async {
            self.todayWaterMl = updated
        }
    }

    private func buildEnrichedSummary(
        steps: Int,
        calories: Int,
        distance: Int,
        ext: ExtendedHealthMetrics,
        snap: HealthAnalyticsSnapshot,
        ppgResp: PpgRespRecord?,
        lastWorkoutOverride: IncomingWorkoutRecord? = nil
    ) -> DailyHealthSummary {
        let waterMl = UserDefaults.standard.integer(forKey: Self.waterDayKey())
        let savedBaseWater = UserDefaults.standard.integer(forKey: "bridge_water_base_goal_ml")
        let baseWater = savedBaseWater > 0 ? savedBaseWater : 2200
        let waterGoalMl = baseWater + snap.todaySweatMl
        let savedStepsGoal = UserDefaults.standard.integer(forKey: "bridge_goal_steps")
        let stepsGoal = savedStepsGoal > 0 ? savedStepsGoal : 10000
        let savedCalsGoal = UserDefaults.standard.integer(forKey: "bridge_goal_calories")
        let caloriesGoal = savedCalsGoal > 0 ? savedCalsGoal : 500
        let sleepScore = snap.sleepDays.last?.qualityScore ?? snap.avgSleepQuality

        var vitalsItems: [TileVitalItem] = snap.vitals.enumerated().map { idx, v in
            let pos: Double
            if v.isInRange {
                let offsets = [0.46, 0.54, 0.42, 0.58, 0.50]
                pos = offsets[idx % offsets.count]
            } else {
                pos = (idx % 2 == 0) ? 0.82 : 0.18
            }
            return TileVitalItem(id: v.id, inRange: v.isInRange, position: pos)
        }
        if let rpm = ppgResp?.respiratoryRateBpm, rpm > 0 {
            let respOk = (12...20).contains(rpm)
            let respPos = respOk ? 0.50 : (rpm > 20 ? 0.82 : 0.18)
            vitalsItems.append(TileVitalItem(id: "v_resp", inRange: respOk, position: respPos))
        }

        let lastW = lastWorkoutOverride
        let lastWMins = lastW.map { max(Int(($0.endMs - $0.startMs) / 60000), 1) } ?? 0
        let stages = snap.latestSleepStages

        return DailyHealthSummary(
            totalSteps: steps,
            activeCalories: calories,
            distanceMeters: distance,
            updatedAtMs: Int64(Date().timeIntervalSince1970 * 1000),
            energyScore: snap.energyScore,
            energyLabel: snap.energyLabel,
            sleepMinutes: ext.sleepMinutes,
            sleepScore: sleepScore,
            restingHrBpm: snap.restingHrBpm,
            latestHrBpm: ext.latestHeartRate,
            vo2Max: snap.vo2MaxEstimate,
            vo2MaxLevel: snap.vo2MaxLevel,
            vitalsOutOfRange: snap.vitalsOutOfRangeCount,
            vitalsItems: vitalsItems,
            waterMl: waterMl,
            waterGoalMl: waterGoalMl,
            stepsGoal: stepsGoal,
            caloriesGoal: caloriesGoal,
            sleepDeepPct: stages?.deepPct ?? 0,
            sleepLightPct: stages?.lightPct ?? 0,
            sleepRemPct: stages?.remPct ?? 0,
            sleepAwakePct: stages?.awakePct ?? 0,
            lastWorkoutType: lastW?.type ?? "",
            lastWorkoutMins: lastWMins,
            lastWorkoutKcal: Int(lastW?.calories ?? 0),
            lastWorkoutAvgHr: lastW?.avgHr ?? 0
        )
    }

    func refreshTodaySummary(completion: ((DailyHealthSummary) -> Void)?) {
        let (local, ext, snap, ppg, lastW) = bufferQueue.sync {
            (
                computeLocalSummaryLocked(),
                computeExtendedMetricsLocked(),
                computeAnalyticsLocked(),
                localPpgResp,
                localWorkouts.values.max(by: { $0.endMs < $1.endMs })
            )
        }
        guard isAuthorized else {
            let enriched = buildEnrichedSummary(
                steps: local.totalSteps,
                calories: local.activeCalories,
                distance: local.distanceMeters,
                ext: ext,
                snap: snap,
                ppgResp: ppg,
                lastWorkoutOverride: lastW
            )
            DispatchQueue.main.async {
                self.todaySummary = enriched
                self.extended = ext
                self.analytics = snap
                completion?(enriched)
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
            let summary = self.buildEnrichedSummary(
                steps: max(steps, local.totalSteps),
                calories: max(cals, local.activeCalories),
                distance: max(dist, local.distanceMeters),
                ext: ext,
                snap: snap,
                ppgResp: ppg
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

    struct HealthStoreBackupPayload: Codable {
        let samples: [IncomingHealthSample]
        let workouts: [IncomingWorkoutRecord]
        var latestEcg: EcgRecord?
        var latestBia: BiaRecord?
        var latestPpgResp: PpgRespRecord?
        var latestSweatLoss: SweatLossRecord?
        var ecgHistory: [EcgRecord]?
        var biaHistory: [BiaRecord]?
        var ppgHistory: [PpgRespRecord]?
        var sweatHistory: [SweatLossRecord]?
        var rollupArchive: HealthRollupArchive? = nil
    }

    var isLocalStoreEmpty: Bool {
        bufferQueue.sync {
            localSamples.isEmpty &&
            localWorkouts.isEmpty &&
            localEcgHistory.isEmpty &&
            localBiaHistory.isEmpty &&
            localPpgHistory.isEmpty &&
            localSweatHistory.isEmpty &&
            localRollupArchive.dailyRollups.isEmpty &&
            localRollupArchive.periodRollups.isEmpty
        }
    }

    func setTodayWater(ml: Int) {
        let key = Self.waterDayKey()
        let clamped = max(0, ml)
        UserDefaults.standard.set(clamped, forKey: key)
        DispatchQueue.main.async {
            self.todayWaterMl = clamped
        }
    }

    func exportHealthBackupPayload() -> HealthStoreBackupPayload {
        bufferQueue.sync {
            HealthStoreBackupPayload(
                samples: Array(localSamples.values),
                workouts: Array(localWorkouts.values),
                latestEcg: localEcg,
                latestBia: localBia,
                latestPpgResp: localPpgResp,
                latestSweatLoss: localSweatLoss,
                ecgHistory: localEcgHistory,
                biaHistory: localBiaHistory,
                ppgHistory: localPpgHistory,
                sweatHistory: localSweatHistory,
                rollupArchive: localRollupArchive
            )
        }
    }

    func importHealthBackupPayload(_ payload: HealthStoreBackupPayload) {
        bufferQueue.sync {
            for s in payload.samples {
                localSamples[s.syncId] = s
            }
            for w in payload.workouts {
                localWorkouts[w.syncId] = w
            }
            if let ecgH = payload.ecgHistory, !ecgH.isEmpty {
                localEcgHistory = ecgH
                localEcg = payload.latestEcg ?? ecgH.first
            } else if let ecg = payload.latestEcg {
                localEcg = ecg
                localEcgHistory = [ecg]
            }
            if let biaH = payload.biaHistory, !biaH.isEmpty {
                localBiaHistory = biaH
                localBia = payload.latestBia ?? biaH.first
            } else if let bia = payload.latestBia {
                localBia = bia
                localBiaHistory = [bia]
            }
            if let ppgH = payload.ppgHistory, !ppgH.isEmpty {
                localPpgHistory = ppgH
                localPpgResp = payload.latestPpgResp ?? ppgH.first
            } else if let ppg = payload.latestPpgResp {
                localPpgResp = ppg
                localPpgHistory = [ppg]
            }
            if let sweatH = payload.sweatHistory, !sweatH.isEmpty {
                localSweatHistory = sweatH
                localSweatLoss = payload.latestSweatLoss ?? sweatH.first
            } else if let sweat = payload.latestSweatLoss {
                localSweatLoss = sweat
                localSweatHistory = [sweat]
            }
            if let arch = payload.rollupArchive {
                localRollupArchive = arch
            }
            pruneAndSaveLocalStoreLocked()
            let local = computeLocalSummaryLocked()
            let ext = computeExtendedMetricsLocked()
            let snap = computeAnalyticsLocked()
            let ecg = localEcg
            let bia = localBia
            let ppg = localPpgResp
            let sweat = localSweatLoss
            let ecgHist = localEcgHistory
            let biaHist = localBiaHistory
            let ppgHist = localPpgHistory
            let sweatHist = localSweatHistory
            DispatchQueue.main.async {
                self.todaySummary = local
                self.extended = ext
                self.analytics = snap
                self.latestEcg = ecg
                self.latestBia = bia
                self.latestPpgResp = ppg
                self.latestSweatLoss = sweat
                self.ecgHistory = ecgHist
                self.biaHistory = biaHist
                self.ppgHistory = ppgHist
                self.sweatHistory = sweatHist
            }
        }
    }

    private typealias BufferPayload = HealthStoreBackupPayload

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
        let rolled = HealthRollupService.rollup(
            samples: Array(localSamples.values),
            workouts: Array(localWorkouts.values),
            existingArchive: localRollupArchive
        )
        localSamples = Dictionary(uniqueKeysWithValues: rolled.retainedSamples.map { ($0.syncId, $0) })
        localWorkouts = Dictionary(uniqueKeysWithValues: rolled.retainedWorkouts.map { ($0.syncId, $0) })
        localRollupArchive = rolled.updatedArchive
        let dCount = localRollupArchive.dailyRollups.count
        let mCount = localRollupArchive.periodRollups.count
        DispatchQueue.main.async {
            self.totalArchivedDays = dCount
            self.totalArchivedMonths = mCount
        }
        if let archData = try? JSONEncoder().encode(localRollupArchive) {
            try? archData.write(to: rollupArchiveURL, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        }
        let payload = BufferPayload(
            samples: Array(localSamples.values),
            workouts: Array(localWorkouts.values),
            latestEcg: localEcg,
            latestBia: localBia,
            latestPpgResp: localPpgResp,
            latestSweatLoss: localSweatLoss,
            ecgHistory: localEcgHistory,
            biaHistory: localBiaHistory,
            ppgHistory: localPpgHistory,
            sweatHistory: localSweatHistory
        )
        if let data = try? JSONEncoder().encode(payload) {
            try? data.write(to: localStoreURL, options: .completeFileProtectionUntilFirstUserAuthentication)
        }
    }

    private func loadLocalStore() {
        bufferQueue.sync {
            let fm = FileManager.default
            if let archData = try? Data(contentsOf: rollupArchiveURL),
               let arch = try? JSONDecoder().decode(HealthRollupArchive.self, from: archData) {
                localRollupArchive = arch
                totalArchivedDays = arch.dailyRollups.count
                totalArchivedMonths = arch.periodRollups.count
            }
            if !fm.fileExists(atPath: localStoreURL.path),
               fm.fileExists(atPath: legacyLocalStoreURL.path) {
                try? fm.copyItem(at: legacyLocalStoreURL, to: localStoreURL)
            }
            guard let data = try? Data(contentsOf: localStoreURL) else { return }
            guard let payload = try? JSONDecoder().decode(BufferPayload.self, from: data) else {
                try? data.write(to: localStoreBackupURL, options: .atomic)
                return
            }
            localSamples = Dictionary(uniqueKeysWithValues: payload.samples.map { ($0.syncId, $0) })
            localWorkouts = Dictionary(uniqueKeysWithValues: payload.workouts.map { ($0.syncId, $0) })
            localEcg = payload.latestEcg
            localBia = payload.latestBia
            localPpgResp = payload.latestPpgResp
            localSweatLoss = payload.latestSweatLoss
            localEcgHistory = payload.ecgHistory ?? (payload.latestEcg.map { [$0] } ?? [])
            localBiaHistory = payload.biaHistory ?? (payload.latestBia.map { [$0] } ?? [])
            localPpgHistory = payload.ppgHistory ?? (payload.latestPpgResp.map { [$0] } ?? [])
            localSweatHistory = payload.sweatHistory ?? (payload.latestSweatLoss.map { [$0] } ?? [])
            let ecg = payload.latestEcg
            let bia = payload.latestBia
            let ppg = payload.latestPpgResp
            let sweat = payload.latestSweatLoss
            let ecgH = localEcgHistory
            let biaH = localBiaHistory
            let ppgH = localPpgHistory
            let sweatH = localSweatHistory
            let snap = computeAnalyticsLocked()
            DispatchQueue.main.async {
                self.latestEcg = ecg
                self.latestBia = bia
                self.latestPpgResp = ppg
                self.latestSweatLoss = sweat
                self.ecgHistory = ecgH
                self.biaHistory = biaH
                self.ppgHistory = ppgH
                self.sweatHistory = sweatH
                self.analytics = snap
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

    private static let weekdayFormatter: DateFormatter = {
        let df = DateFormatter()
        df.locale = Locale(identifier: "ru_RU")
        df.dateFormat = "EE"
        return df
    }()

    private func computeAnalyticsLocked() -> HealthAnalyticsSnapshot {
        let cal = Calendar.current
        let todayStart = cal.startOfDay(for: Date())
        let todayStartMs = Int64(todayStart.timeIntervalSince1970 * 1000)
        let windowStartMs = Int64((cal.date(byAdding: .day, value: -6, to: todayStart) ?? todayStart).timeIntervalSince1970 * 1000)
        let cutoff48h = Int64(Date().addingTimeInterval(-48 * 3600).timeIntervalSince1970 * 1000)
        let cutoff7d = todayStartMs - 7 * 86_400_000
        let cutoff14d = todayStartMs - 14 * 86_400_000

        var dayDates: [Date] = []
        var dayLabels: [String] = []
        var daySteps = [Double](repeating: 0, count: 7)
        var dayHrvSum = [Double](repeating: 0, count: 7)
        var dayHrvCnt = [Int](repeating: 0, count: 7)
        var daySpo2Sum = [Double](repeating: 0, count: 7)
        var daySpo2Cnt = [Int](repeating: 0, count: 7)
        var dayTempSum = [Double](repeating: 0, count: 7)
        var dayTempCnt = [Int](repeating: 0, count: 7)
        var daySleepRaw = [[(Int64, Int64)]](repeating: [], count: 7)

        for offset in -6...0 {
            let d = cal.date(byAdding: .day, value: offset, to: todayStart) ?? todayStart
            dayDates.append(d)
            dayLabels.append(Self.weekdayFormatter.string(from: d).capitalized)
        }

        var hrSamples48h: [IncomingHealthSample] = []
        var allHrAndHrv: [IncomingHealthSample] = []
        var recent7Hrs: [Double] = []
        var prev7Hrs: [Double] = []
        var cur7Steps: Double = 0
        var prev7Steps: Double = 0
        var cur7Hrv: [Double] = []
        var prev7Hrv: [Double] = []
        var latestHrr: IncomingHealthSample?
        var discreteSamples: [IncomingHealthSample] = []
        let discreteMetrics: Set<String> = ["heart_rate", "spo2", "hrv", "skin_temp", "ambient_temp", "eda", "sleep", "hr_recovery"]

        // Single O(N) pass over all samples
        for s in localSamples.values {
            if discreteMetrics.contains(s.metric) {
                discreteSamples.append(s)
            }
            if s.metric == "hr_recovery" && s.value > 0 {
                if latestHrr == nil || s.startMs > latestHrr!.startMs { latestHrr = s }
            }
            if s.metric == "sleep" && s.endMs > s.startMs && s.endMs >= windowStartMs {
                let idx = Int((s.endMs - windowStartMs) / 86_400_000)
                if idx >= 0 && idx < 7 {
                    daySleepRaw[idx].append((s.startMs, s.endMs))
                }
            }
            if s.metric == "heart_rate" && s.value > 0 {
                allHrAndHrv.append(s)
                if s.startMs >= cutoff48h { hrSamples48h.append(s) }
                if s.value >= 35 {
                    if s.startMs >= cutoff7d && s.startMs < todayStartMs { recent7Hrs.append(s.value) }
                    else if s.startMs >= cutoff14d && s.startMs < cutoff7d { prev7Hrs.append(s.value) }
                }
            } else if s.metric == "hrv" && s.value > 0 {
                allHrAndHrv.append(s)
                if s.startMs >= cutoff7d && s.startMs < todayStartMs { cur7Hrv.append(s.value) }
                else if s.startMs >= cutoff14d && s.startMs < cutoff7d { prev7Hrv.append(s.value) }
            } else if s.metric == "steps" {
                if s.startMs >= cutoff7d && s.startMs < todayStartMs { cur7Steps += s.value }
                else if s.startMs >= cutoff14d && s.startMs < cutoff7d { prev7Steps += s.value }
            }

            if s.startMs >= windowStartMs {
                let idx = Int((s.startMs - windowStartMs) / 86_400_000)
                if idx >= 0 && idx < 7 {
                    switch s.metric {
                    case "steps": daySteps[idx] += s.value
                    case "hrv" where s.value > 0: dayHrvSum[idx] += s.value; dayHrvCnt[idx] += 1
                    case "spo2" where s.value > 0: daySpo2Sum[idx] += s.value; daySpo2Cnt[idx] += 1
                    case "skin_temp" where s.value > 20: dayTempSum[idx] += s.value; dayTempCnt[idx] += 1
                    default: break
                    }
                }
            }
        }

        var snap = HealthAnalyticsSnapshot()
        for idx in 0..<7 {
            let d = dayDates[idx]
            let label = dayLabels[idx]
            let rawSleep = daySleepRaw[idx].sorted { $0.0 < $1.0 }
            var mergedSleep: [(Int64, Int64)] = []
            for iv in rawSleep {
                if let last = mergedSleep.last, iv.0 <= last.1 {
                    mergedSleep[mergedSleep.count - 1].1 = max(last.1, iv.1)
                } else {
                    mergedSleep.append(iv)
                }
            }
            let sleepMins = Int(mergedSleep.reduce(Int64(0)) { $0 + max($1.1 - $1.0, 0) } / 60_000)

            var sleepHrs: [Double] = []
            var sleepHrvs: [Double] = []
            if !mergedSleep.isEmpty {
                for s in allHrAndHrv {
                    if mergedSleep.contains(where: { s.startMs >= $0.0 && s.startMs <= $0.1 }) {
                        if s.metric == "heart_rate" { sleepHrs.append(s.value) }
                        else if s.metric == "hrv" { sleepHrvs.append(s.value) }
                    }
                }
            }
            let avgSleepHr = sleepHrs.isEmpty ? 0 : Int(sleepHrs.reduce(0, +) / Double(sleepHrs.count))
            let avgSleepHrv = sleepHrvs.isEmpty ? 0 : Int(sleepHrvs.reduce(0, +) / Double(sleepHrvs.count))

            var quality = 0
            var stages: SleepStagesBreakdown? = nil
            if sleepMins > 0 {
                let durScore = min(Double(sleepMins) / 480.0, 1.0) * 60.0
                let hrvScore: Double = avgSleepHrv > 0
                    ? min(max(Double(avgSleepHrv - 20) / 60.0, 0.0), 1.0) * 15.0 + 10.0
                    : 18.0
                let hrScore: Double = avgSleepHr == 0 ? 12.0 : (avgSleepHr <= 65 ? 15.0 : (avgSleepHr <= 75 ? 12.0 : 8.0))
                quality = min(Int(durScore + hrvScore + hrScore), 100)

                let deep = quality >= 80 ? 0.24 : (quality >= 60 ? 0.20 : 0.14)
                let rem = quality >= 75 ? 0.23 : 0.18
                let awake = quality >= 80 ? 0.05 : (quality >= 60 ? 0.08 : 0.14)
                let light = max(0.0, 1.0 - deep - rem - awake)
                stages = SleepStagesBreakdown(deepPct: deep, lightPct: light, remPct: rem, awakePct: awake)
            }
            snap.sleepDays.append(SleepDayStat(id: d, date: d, label: label, minutes: sleepMins, qualityScore: quality, avgHr: avgSleepHr, avgHrv: avgSleepHrv, stages: stages))
            snap.stepsDays.append(DailyMetricPoint(id: "steps_\(idx)", date: d, label: label, value: daySteps[idx]))
            if dayHrvCnt[idx] > 0 {
                snap.hrvDays.append(DailyMetricPoint(id: "hrv_\(idx)", date: d, label: label, value: dayHrvSum[idx] / Double(dayHrvCnt[idx])))
            }
            if daySpo2Cnt[idx] > 0 {
                snap.spo2Days.append(DailyMetricPoint(id: "spo2_\(idx)", date: d, label: label, value: daySpo2Sum[idx] / Double(daySpo2Cnt[idx])))
            }
            if dayTempCnt[idx] > 0 {
                snap.tempDays.append(DailyMetricPoint(id: "temp_\(idx)", date: d, label: label, value: dayTempSum[idx] / Double(dayTempCnt[idx])))
            }
        }

        let validSleep = snap.sleepDays.filter { $0.minutes > 0 }
        if !validSleep.isEmpty {
            snap.avgSleepMinutes = validSleep.reduce(0) { $0 + $1.minutes } / validSleep.count
            snap.avgSleepQuality = validSleep.reduce(0) { $0 + $1.qualityScore } / validSleep.count
            snap.sleepDebtMinutes = max(0, validSleep.count * 480 - validSleep.reduce(0) { $0 + $1.minutes })
            snap.latestSleepStages = validSleep.last?.stages
        }
        let validSteps = snap.stepsDays.filter { $0.value > 0 }
        if !validSteps.isEmpty {
            snap.avgSteps = Int(validSteps.reduce(0.0) { $0 + $1.value } / Double(validSteps.count))
        }

        snap.hrPoints = hrSamples48h
            .sorted { $0.startMs < $1.startMs }
            .suffix(60)
            .map { s in
                let d = Date(timeIntervalSince1970: Double(s.startMs) / 1000.0)
                return DailyMetricPoint(id: s.syncId, date: d, label: "", value: s.value)
            }

        snap.recentSamples = discreteSamples
            .sorted { $0.startMs > $1.startMs }
            .prefix(80)
            .map { $0 }

        if !recent7Hrs.isEmpty {
            let sorted7 = recent7Hrs.sorted()
            let takeCount = max(sorted7.count / 5, 1)
            snap.restingHrBpm = Int(sorted7.prefix(takeCount).reduce(0, +) / Double(takeCount))
        }
        if let hrr = latestHrr {
            snap.latestHrRecoveryBpm = Int(hrr.value)
        }
        if snap.restingHrBpm > 0 {
            let savedAge = UserDefaults.standard.integer(forKey: "bridge_profile_age")
            let age = savedAge > 0 ? savedAge : 25
            let hrMax = 208.0 - 0.7 * Double(age)
            let vo2 = min(max(15.3 * (hrMax / Double(snap.restingHrBpm)), 25.0), 75.0)
            snap.vo2MaxEstimate = vo2
            switch vo2 {
            case 50...: snap.vo2MaxLevel = "Отличная"
            case 42..<50: snap.vo2MaxLevel = "Выше среднего"
            case 35..<42: snap.vo2MaxLevel = "Средняя"
            default: snap.vo2MaxLevel = "Ниже среднего"
            }
        }

        if snap.restingHrBpm > 0 && !prev7Hrs.isEmpty {
            let sortedPrev = prev7Hrs.sorted()
            let prevRest = Int(sortedPrev.prefix(max(sortedPrev.count / 5, 1)).reduce(0, +) / Double(max(sortedPrev.count / 5, 1)))
            let diff = snap.restingHrBpm - prevRest
            if abs(diff) >= 2 {
                snap.trends.append(HealthTrendItem(
                    id: "rhr",
                    title: "Пульс покоя",
                    detail: diff < 0 ? "За 7 дней снизился на \(-diff) уд/мин" : "За 7 дней вырос на \(diff) уд/мин",
                    isPositive: diff < 0,
                    isUp: diff > 0
                ))
            }
        }
        if prev7Steps >= 1000 && cur7Steps > 0 {
            let pct = Int(((cur7Steps - prev7Steps) / prev7Steps) * 100.0)
            if abs(pct) >= 5 {
                snap.trends.append(HealthTrendItem(
                    id: "steps",
                    title: "Активность (шаги)",
                    detail: pct > 0 ? "Шаги выросли на \(pct)%" : "Шаги снизились на \(-pct)%",
                    isPositive: pct > 0,
                    isUp: pct > 0
                ))
            }
        }
        if !prev7Hrv.isEmpty && !cur7Hrv.isEmpty {
            let pAvg = prev7Hrv.reduce(0, +) / Double(prev7Hrv.count)
            let cAvg = cur7Hrv.reduce(0, +) / Double(cur7Hrv.count)
            let pct = Int(((cAvg - pAvg) / max(pAvg, 1.0)) * 100.0)
            if abs(pct) >= 5 {
                snap.trends.append(HealthTrendItem(
                    id: "hrv",
                    title: "Восстановление (HRV)",
                    detail: pct > 0 ? "HRV вырос на \(pct)%" : "HRV снизился на \(-pct)%",
                    isPositive: pct > 0,
                    isUp: pct > 0
                ))
            }
        }

        // Today's Sweat Loss
        snap.todaySweatMl = Int(
            localSweatHistory
                .filter { $0.timestampMs >= todayStartMs }
                .reduce(0.0) { $0 + $1.sweatLossMl }
        )

        // BMI from UserDefaults body profile
        let hCm = UserDefaults.standard.integer(forKey: "bridge_profile_height_cm")
        let wKg = UserDefaults.standard.integer(forKey: "bridge_profile_weight_kg")
        let heightM = Double(hCm > 0 ? hCm : 175) / 100.0
        let weightKg = Double(wKg > 0 ? wKg : 75)
        let bmi = weightKg / (heightM * heightM)
        snap.bmiValue = bmi
        switch bmi {
        case ..<18.5: snap.bmiCategory = "Дефицит"
        case 18.5..<25.0: snap.bmiCategory = "Норма"
        case 25.0..<30.0: snap.bmiCategory = "Избыток"
        default: snap.bmiCategory = "Ожирение"
        }

        // HR Zones (1-5) over last 7 days
        let savedAge = UserDefaults.standard.integer(forKey: "bridge_profile_age")
        let age = savedAge > 0 ? savedAge : 25
        let hrMax = 208.0 - 0.7 * Double(age)
        let hr7d = allHrAndHrv.filter { $0.metric == "heart_rate" && $0.startMs >= windowStartMs }
        if !hr7d.isEmpty {
            var counts = [0, 0, 0, 0, 0]
            for s in hr7d {
                let ratio = s.value / hrMax
                switch ratio {
                case ..<0.60: counts[0] += 1
                case 0.60..<0.70: counts[1] += 1
                case 0.70..<0.80: counts[2] += 1
                case 0.80..<0.90: counts[3] += 1
                default: counts[4] += 1
                }
            }
            let total = Double(hr7d.count)
            let names = ["Разминка", "Жиросжигание", "Кардио", "Анаэробная", "Пик"]
            let ranges = [
                "<\(Int(hrMax * 0.6))",
                "\(Int(hrMax * 0.6))–\(Int(hrMax * 0.7))",
                "\(Int(hrMax * 0.7))–\(Int(hrMax * 0.8))",
                "\(Int(hrMax * 0.8))–\(Int(hrMax * 0.9))",
                "≥\(Int(hrMax * 0.9))"
            ]
            snap.hrZones = (0..<5).map { i in
                HrZoneStat(
                    id: i + 1,
                    name: names[i],
                    rangeText: "\(ranges[i]) уд",
                    count: counts[i],
                    percent: (Double(counts[i]) / total) * 100.0
                )
            }
        }

        // Nocturnal Vitals (4 metrics vs 7-day baseline)
        let sleepHrsValid = snap.sleepDays.filter { $0.avgHr > 0 }
        if let latestSleepHr = sleepHrsValid.last?.avgHr {
            let baseHr = sleepHrsValid.reduce(0) { $0 + $1.avgHr } / sleepHrsValid.count
            let ok = latestSleepHr <= baseHr + 6 && latestSleepHr >= baseHr - 10
            snap.vitals.append(VitalMetricStatus(
                id: "v_hr",
                title: "Пульс во сне",
                valueText: "\(latestSleepHr) уд/мин",
                baselineText: "Норма ~\(baseHr)",
                isInRange: ok,
                icon: "heart.fill"
            ))
        }
        if !snap.hrvDays.isEmpty, let latestHrv = snap.hrvDays.last?.value {
            let baseHrv = snap.hrvDays.reduce(0.0) { $0 + $1.value } / Double(snap.hrvDays.count)
            let ok = latestHrv >= baseHrv * 0.8
            snap.vitals.append(VitalMetricStatus(
                id: "v_hrv",
                title: "HRV",
                valueText: "\(Int(latestHrv)) мс",
                baselineText: "Норма ~\(Int(baseHrv))",
                isInRange: ok,
                icon: "waveform.path.ecg"
            ))
        }
        if !snap.tempDays.isEmpty, let latestTemp = snap.tempDays.last?.value {
            let baseTemp = snap.tempDays.reduce(0.0) { $0 + $1.value } / Double(snap.tempDays.count)
            let diff = latestTemp - baseTemp
            let ok = abs(diff) <= 0.6
            snap.vitals.append(VitalMetricStatus(
                id: "v_temp",
                title: "Темп. кожи",
                valueText: String(format: "%.1f°C", latestTemp),
                baselineText: String(format: "%+.1f° от нормы", diff),
                isInRange: ok,
                icon: "thermometer.medium"
            ))
        }
        if !snap.spo2Days.isEmpty, let latestSpo2 = snap.spo2Days.last?.value {
            let ok = latestSpo2 >= 95.0
            snap.vitals.append(VitalMetricStatus(
                id: "v_spo2",
                title: "SpO2",
                valueText: "\(Int(latestSpo2))%",
                baselineText: "Норма ≥ 95%",
                isInRange: ok,
                icon: "lungs.fill"
            ))
        }
        snap.vitalsOutOfRangeCount = snap.vitals.filter { !$0.isInRange }.count

        // Energy Score (0-100)
        let hasEnergyInputs = snap.avgSleepMinutes > 0 || snap.restingHrBpm > 0 || !snap.hrvDays.isEmpty
        if hasEnergyInputs {
            let latestQuality = validSleep.last?.qualityScore ?? snap.avgSleepQuality
            let sleepPts = latestQuality > 0 ? (Double(latestQuality) / 100.0) * 40.0 : 26.0

            var hrvPts = 20.0
            if !snap.hrvDays.isEmpty, let latestHrv = snap.hrvDays.last?.value {
                let baseHrv = snap.hrvDays.reduce(0.0) { $0 + $1.value } / Double(snap.hrvDays.count)
                hrvPts = latestHrv >= baseHrv ? 28.0 : max(12.0, 28.0 * (latestHrv / max(baseHrv, 1.0)))
            }

            let rhrPts: Double
            if snap.restingHrBpm <= 0 { rhrPts = 15.0 }
            else if snap.restingHrBpm <= 60 { rhrPts = 20.0 }
            else if snap.restingHrBpm <= 70 { rhrPts = 16.0 }
            else if snap.restingHrBpm <= 80 { rhrPts = 12.0 }
            else { rhrPts = 8.0 }

            let yestSteps = snap.stepsDays.count >= 2 ? snap.stepsDays[snap.stepsDays.count - 2].value : 0
            let actPts = (yestSteps >= 4000 && yestSteps <= 15000) ? 10.0 : 6.0

            let score = min(max(Int(sleepPts + hrvPts + rhrPts + actPts), 10), 100)
            snap.energyScore = score
            switch score {
            case 80...:
                snap.energyLabel = "Отлично"
                snap.energyAdvice = "Высокий запас сил — можно смело давать интенсивную нагрузку."
            case 60..<80:
                snap.energyLabel = "Хорошо"
                snap.energyAdvice = "Сбалансированное состояние — подойдёт умеренная тренировка."
            case 40..<60:
                snap.energyLabel = "Умеренно"
                snap.energyAdvice = "Организм восстанавливается — лучше выбрать лёгкую прогулку или растяжку."
            default:
                snap.energyLabel = "Нужен отдых"
                snap.energyAdvice = "Низкая готовность — сфокусируйтесь на сне и восстановлении."
            }
        }

        return snap
    }
}
