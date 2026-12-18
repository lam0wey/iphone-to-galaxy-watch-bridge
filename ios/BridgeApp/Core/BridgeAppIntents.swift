import AppIntents
import Foundation
import WidgetKit

enum WatchPowerPreset: String, AppEnum {
    case eco
    case balanced
    case max

    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Пресет автономности"
    static var caseDisplayRepresentations: [WatchPowerPreset: DisplayRepresentation] = [
        .eco: "Эко (~3 дня)",
        .balanced: "Баланс (~2 дня)",
        .max: "Максимум датчиков (~1.5 дня)"
    ]
}

@available(iOS 16.0, *)
struct ToggleWatchDndIntent: AppIntent {
    static var title: LocalizedStringResource = "Не беспокоить / Bedtime Dim на часах"
    static var description = IntentDescription("Синхронизирует режим Фокусирования iPhone с Galaxy Watch 7.")

    @Parameter(title: "Включить Не беспокоить")
    var enabled: Bool

    @Parameter(title: "Снизить яркость (Bedtime Dim)", default: true)
    var bedtimeDim: Bool

    func perform() async throws -> some IntentResult {
        AppGroupStore.defaults.set(enabled, forKey: "pending_focus_dnd")
        AppGroupStore.defaults.set(bedtimeDim, forKey: "pending_focus_bedtime_dim")
        NotificationCenter.default.post(
            name: Notification.Name("BridgeApplyFocusDnd"),
            object: nil,
            userInfo: ["dnd": enabled, "bedtimeDim": bedtimeDim]
        )
        return .result()
    }
}

@available(iOS 16.0, *)
struct SetPowerPresetIntent: AppIntent {
    static var title: LocalizedStringResource = "Сменить пресет автономности часов"

    @Parameter(title: "Пресет")
    var preset: WatchPowerPreset

    func perform() async throws -> some IntentResult {
        AppGroupStore.defaults.set(preset.rawValue, forKey: "pending_power_preset")
        NotificationCenter.default.post(
            name: Notification.Name("BridgeApplyPowerPreset"),
            object: nil,
            userInfo: ["preset": preset.rawValue]
        )
        return .result()
    }
}

@available(iOS 16.0, *)
struct AddWaterWidgetIntent: AppIntent {
    static var title: LocalizedStringResource = "Добавить +250 мл воды"

    func perform() async throws -> some IntentResult {
        var snap = AppGroupStore.loadWidgetSnapshot()
        snap.waterMl += 250
        snap.updatedAt = Date()
        AppGroupStore.saveWidgetSnapshot(snap)
        let prevDelta = AppGroupStore.defaults.integer(forKey: "pending_water_delta_ml")
        AppGroupStore.defaults.set(prevDelta + 250, forKey: "pending_water_delta_ml")
        WidgetCenter.shared.reloadAllTimelines()
        NotificationCenter.default.post(name: Notification.Name("BridgeAddWater250"), object: nil)
        return .result()
    }
}
