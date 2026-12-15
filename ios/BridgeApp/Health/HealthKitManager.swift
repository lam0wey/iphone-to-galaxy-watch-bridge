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

/// Manages Apple Health (HealthKit) read/write with HKDevice attribution,
/// HKMetadataKeySyncIdentifier deduplication, and an encrypted-when-locked pending buffer.
final class HealthKitManager: ObservableObject {
    @Published private(set) var isAuthorized = false
    @Published private(set) var authErrorMessage: String?
    @Published private(set) var todaySummary = DailyHealthSummary(
        totalSteps: 0,
        activeCalories: 0,
        distanceMeters: 0,
        updatedAtMs: 0
    )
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

    private var bufferURL: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("health_pending_buffer.json")
    }

    init() {
        loadPendingBuffer()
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
        if !isProtectedDataAvailableSync() {
            bufferQueue.async {
                self.pendingSamples.append(contentsOf: samples)
                self.savePendingBufferLocked()
            }
            ackHandler(samples.map(\.syncId))
            return
        }

        let hkObjects = samples.compactMap { buildSample($0) }
        guard !hkObjects.isEmpty else {
            ackHandler(samples.map(\.syncId))
            return
        }

        store.save(hkObjects) { [weak self] success, _ in
            if success {
                ackHandler(samples.map(\.syncId))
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

    func refreshTodaySummary(completion: ((DailyHealthSummary) -> Void)?) {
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
                totalSteps: steps,
                activeCalories: cals,
                distanceMeters: dist,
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
        guard isProtectedDataAvailableSync() else { return }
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
}
