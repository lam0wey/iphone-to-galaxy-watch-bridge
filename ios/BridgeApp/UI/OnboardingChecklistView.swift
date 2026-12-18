import SwiftUI

struct OnboardingChecklistView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    checkRow(
                        title: "BLE-сопряжение с часами",
                        ok: bridge.status == .connected,
                        hint: "Включите Bluetooth на iPhone и запустите Bridge Watch на часах."
                    )
                    checkRow(
                        title: "Канал данных L2CAP",
                        ok: bridge.l2capReady,
                        hint: "Откроется автоматически через 1–2 с после подключения BLE."
                    )
                    checkRow(
                        title: "Уведомления iOS (ANCS)",
                        ok: bridge.watchAncsReady,
                        hint: "Настройки Bluetooth → (i) напротив Galaxy Watch 7 → «Общие уведомления системы»."
                    )
                    checkRow(
                        title: "Доступ к Apple Health",
                        ok: bridge.healthKit.isAuthorized,
                        hint: "На бесплатном Apple ID (Sideloadly) используется локальное хранилище — это нормально."
                    )
                    checkRow(
                        title: "Управление яркостью часов (WRITE_SETTINGS)",
                        ok: bridge.watchCanWriteSettings,
                        hint: "Выдаётся с ПК: adb shell appops set com.bridge.personal.wear WRITE_SETTINGS allow"
                    )
                    checkRow(
                        title: "Режим разработчика Samsung BioActive",
                        ok: true,
                        hint: "На часах: Настройки → Приложения → Платформа «Здоровье» → Версия (нажать 10 раз до [Dev mode])."
                    )
                }
                .padding(16)
            }
            .navigationTitle("Чек-лист настройки")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Готово") { dismiss() }
                }
            }
        }
    }

    private func checkRow(title: String, ok: Bool, hint: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Image(systemName: ok ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                    .foregroundStyle(ok ? .green : .orange)
                Text(title)
                    .font(.subheadline.weight(.semibold))
                Spacer()
                Text(ok ? "Готово" : "Проверить")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(ok ? .green : .orange)
            }
            Text(hint)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .padding(14)
        .liquidGlass(cornerRadius: 18)
    }
}
