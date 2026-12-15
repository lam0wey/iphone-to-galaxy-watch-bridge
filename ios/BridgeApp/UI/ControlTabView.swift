import SwiftUI

struct ControlTabView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @State private var newAlarmDate = Date()
    @State private var newAlarmVibrateOnly = true
    @State private var newAlarmLabel = ""
    @State private var newAlarmDaysMask = 0
    @State private var newMuteBundleId = ""
    @State private var showLogs = false

    private let weekdays: [(title: String, bit: Int)] = [
        ("Пн", 1 << 1),
        ("Вт", 1 << 2),
        ("Ср", 1 << 3),
        ("Чт", 1 << 4),
        ("Пт", 1 << 5),
        ("Сб", 1 << 6),
        ("Вс", 1 << 0)
    ]

    private let mutePresets: [(name: String, id: String)] = [
        ("Telegram", "ph.telegra.Telegraph"),
        ("WhatsApp", "net.whatsapp.WhatsApp"),
        ("Instagram", "com.burbn.instagram"),
        ("YouTube", "com.google.ios.youtube"),
        ("Mail", "com.apple.mobilemail")
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    alarmsCard
                    muteCard
                    diagnosticsCard
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 96)
            }
            .scrollContentBackground(.hidden)
            .navigationTitle("Управление")
        }
    }

    private var alarmsCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Будильники на часах")
                .font(.headline)

            DatePicker("Время", selection: $newAlarmDate, displayedComponents: .hourAndMinute)
            TextField("Название (напр. Подъём)", text: $newAlarmLabel)
                .padding(8)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 10))
            HStack(spacing: 6) {
                ForEach(weekdays, id: \.bit) { day in
                    let active = (newAlarmDaysMask & day.bit) != 0
                    Button(day.title) {
                        newAlarmDaysMask ^= day.bit
                    }
                    .font(.caption2.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
                    .background(active ? Color.blue.opacity(0.85) : Color.white.opacity(0.10), in: Capsule())
                    .foregroundStyle(active ? .white : .primary)
                    .buttonStyle(.plain)
                }
            }
            Toggle("Только вибрация на запястье", isOn: $newAlarmVibrateOnly)

            Button {
                let comps = Calendar.current.dateComponents([.hour, .minute], from: newAlarmDate)
                bridge.addAlarm(
                    hour: comps.hour ?? 8,
                    minute: comps.minute ?? 0,
                    daysMask: newAlarmDaysMask,
                    vibrateOnly: newAlarmVibrateOnly,
                    label: newAlarmLabel
                )
                newAlarmLabel = ""
                newAlarmDaysMask = 0
            } label: {
                Label("Добавить будильник", systemImage: "plus.circle.fill")
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
            }
            .buttonStyle(.borderedProminent)

            ForEach(bridge.alarms) { alarm in
                Divider().overlay(Color.white.opacity(0.12))
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(String(format: "%02d:%02d", alarm.hour, alarm.minute))
                            .font(.system(.title3, design: .monospaced, weight: .semibold))
                        Text("\(alarm.label) • \(alarm.vibrateOnly ? "Вибро" : "Звук")")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Toggle("", isOn: Binding(
                        get: { alarm.enabled },
                        set: { _ in bridge.toggleAlarm(alarm) }
                    ))
                    .labelsHidden()
                    Button(role: .destructive) {
                        if let idx = bridge.alarms.firstIndex(where: { $0.id == alarm.id }) {
                            bridge.deleteAlarms(at: IndexSet(integer: idx))
                        }
                    } label: {
                        Image(systemName: "trash")
                            .foregroundStyle(.red)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var muteCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Фильтр уведомлений (Mute)")
                .font(.headline)

            ForEach(mutePresets, id: \.id) { preset in
                Toggle(preset.name, isOn: Binding(
                    get: { bridge.mutedBundleIds.contains(preset.id) },
                    set: { muted in bridge.setMuteRule(bundleId: preset.id, muted: muted) }
                ))
                .disabled(!bridge.l2capReady)
            }

            HStack {
                TextField("Другой Bundle ID", text: $newMuteBundleId)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(8)
                    .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 10))
                Button("Mute") {
                    guard !newMuteBundleId.isEmpty else { return }
                    bridge.setMuteRule(bundleId: newMuteBundleId, muted: true)
                    newMuteBundleId = ""
                }
                .buttonStyle(.bordered)
                .disabled(!bridge.l2capReady)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var diagnosticsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Button("Проверить связь (Ping)") {
                    bridge.sendPing()
                }
                .buttonStyle(.bordered)
                .disabled(bridge.status != .connected)
                Spacer()
                Button("Сбросить BLE", role: .destructive) {
                    bridge.resetConnection()
                }
                .buttonStyle(.bordered)
            }

            Button("Остановить звонок поиска iPhone") {
                bridge.stopFindIphoneAlert()
            }
            .font(.subheadline.weight(.medium))

            DisclosureGroup("Лог BLE (\(bridge.logs.count))", isExpanded: $showLogs) {
                if bridge.logs.isEmpty {
                    Text("Событий пока нет")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    VStack(alignment: .leading, spacing: 4) {
                        ForEach(bridge.logs, id: \.self) { line in
                            Text(line)
                                .font(.caption2.monospaced())
                        }
                    }
                }
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }
}
