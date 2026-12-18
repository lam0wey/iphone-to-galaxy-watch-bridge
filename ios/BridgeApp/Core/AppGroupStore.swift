import Foundation

struct WidgetSnapshot: Codable {
    var watchBattery: Int = -1
    var watchCharging: Bool = false
    var isConnected: Bool = false
    var energyScore: Int = 0
    var sleepMinutes: Int = 0
    var steps: Int = 0
    var stepsGoal: Int = 10000
    var calories: Int = 0
    var caloriesGoal: Int = 500
    var waterMl: Int = 0
    var waterGoalMl: Int = 2200
    var updatedAt: Date = Date()
}

enum AppGroupStore {
    static let suiteName = "group.com.bridge.personal.shared"
    private static let snapshotKey = "bridge_widget_snapshot_v1"

    static var defaults: UserDefaults {
        UserDefaults(suiteName: suiteName) ?? .standard
    }

    static func saveWidgetSnapshot(_ snapshot: WidgetSnapshot) {
        if let data = try? JSONEncoder().encode(snapshot) {
            defaults.set(data, forKey: snapshotKey)
        }
    }

    static func loadWidgetSnapshot() -> WidgetSnapshot {
        guard let data = defaults.data(forKey: snapshotKey),
              let decoded = try? JSONDecoder().decode(WidgetSnapshot.self, from: data) else {
            return WidgetSnapshot()
        }
        return decoded
    }
}
