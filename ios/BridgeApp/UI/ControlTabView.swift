import SwiftUI
import UniformTypeIdentifiers

struct ControlTabView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @State private var newAlarmDate = Date()
    @State private var newAlarmVibrateOnly = true
    @State private var newAlarmLabel = ""
    @State private var newAlarmDaysMask = 0
    @State private var newMuteBundleId = ""
    @State private var muteSearchQuery = ""
    @State private var showLogs = false
    @State private var showBackupImporter = false
    @State private var exportBackupURL: URL?
    @State private var showShareSheet = false
    @State private var showDiagnostics = false
    @State private var showOnboarding = false
    @State private var showQrWallet = false

    private let weekdays: [(title: String, bit: Int)] = [
        ("Пн", 1 << 1),
        ("Вт", 1 << 2),
        ("Ср", 1 << 3),
        ("Чт", 1 << 4),
        ("Пт", 1 << 5),
        ("Сб", 1 << 6),
        ("Вс", 1 << 0)
    ]

    private let mutePresets: [(name: String, id: String, icon: String, color: Color)] = [
        ("Telegram", "ph.telegra.Telegraph", "paperplane.fill", .cyan),
        ("WhatsApp", "net.whatsapp.WhatsApp", "message.fill", .green),
        ("Instagram", "com.burbn.instagram", "camera.fill", .pink),
        ("VK", "com.vk.vkclient", "bubble.left.and.bubble.right.fill", .blue),
        ("Discord", "com.hammerandchisel.discord", "headphones", .indigo),
        ("YouTube", "com.google.ios.youtube", "play.rectangle.fill", .red),
        ("Mail", "com.apple.mobilemail", "envelope.fill", .blue),
        ("Сбер", "ru.sberbank.sberbankonline", "building.columns.fill", .green),
        ("Т-Банк", "com.tinkoff.Tinkoff", "creditcard.fill", .yellow),
        ("Ozon", "ru.ozon.app", "bag.fill", .blue),
        ("Wildberries", "ru.wildberries.wb", "bag.fill", .purple)
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    ecoModeCard
                    backgroundKeepAliveCard
                    onboardingButtonCard
                    diagnosticsButtonCard
                    qrWalletButtonCard
                    backupCard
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
            .fileImporter(
                isPresented: $showBackupImporter,
                allowedContentTypes: [.json]
            ) { result in
                if case .success(let url) = result {
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    if let data = try? Data(contentsOf: url) {
                        bridge.importBackupJsonData(data, source: "Файлы")
                    }
                }
            }
            .sheet(isPresented: $showShareSheet) {
                if let url = exportBackupURL {
                    ActivityShareSheet(items: [url])
                }
            }
            .sheet(isPresented: $showDiagnostics) {
                BridgeDiagnosticsView(bridge: bridge)
            }
            .sheet(isPresented: $showOnboarding) {
                OnboardingChecklistView(bridge: bridge)
            }
            .sheet(isPresented: $showQrWallet) {
                QrWalletView(bridge: bridge)
            }
        }
    }

    private var ecoModeCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Пресет автономности", systemImage: "leaf.fill")
                .font(.headline)
                .foregroundStyle(.green)

            Picker("Пресет", selection: Binding(
                get: { bridge.powerPreset },
                set: { bridge.setPowerPreset($0) }
            )) {
                Text("Эко (~3д)").tag("eco")
                Text("Баланс (~2д)").tag("balanced")
                Text("Максимум (~1.5д)").tag("max")
            }
            .pickerStyle(.segmented)

            Text("Эко отключает ночной SpO2 и авто-тренировки (синк 15 мин). Баланс — оптимальный режим. Максимум — частые замеры.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .padding(16)
        .liquidGlass(cornerRadius: 22)
    }

    private var onboardingButtonCard: some View {
        Button {
            showOnboarding = true
        } label: {
            HStack {
                Label("Чек-лист настройки и прав", systemImage: "checklist")
                    .font(.headline)
                    .foregroundStyle(.primary)
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .padding(16)
            .liquidGlass(cornerRadius: 22)
        }
        .buttonStyle(.plain)
    }

    private var backgroundKeepAliveCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Toggle(isOn: Binding(
                get: { bridge.backgroundKeepAliveEnabled },
                set: { bridge.setBackgroundKeepAlive($0) }
            )) {
                Label("Не выгружать в фоне", systemImage: "bolt.shield.fill")
                    .font(.headline)
                    .foregroundStyle(.blue)
            }
            .tint(.blue)

            Text("Удерживает L2CAP-связь при блокировке экрана для фоновой выгрузки телеметрии, обновления плиток часов и мгновенного Поиска iPhone. Не мешает музыке и звонкам.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .padding(16)
        .liquidGlass(cornerRadius: 22)
    }

    private var diagnosticsButtonCard: some View {
        Button {
            showDiagnostics = true
        } label: {
            HStack {
                Label("Состояние моста и диагностика", systemImage: "stethoscope")
                    .font(.headline)
                    .foregroundStyle(.primary)
                Spacer()
                Text("v\(BridgePacketType.protocolVersion)")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.secondary)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .padding(16)
            .liquidGlass(cornerRadius: 22)
        }
        .buttonStyle(.plain)
    }

    private var qrWalletButtonCard: some View {
        Button {
            showQrWallet = true
        } label: {
            HStack {
                Label("QR-кошелёк и карты", systemImage: "qrcode")
                    .font(.headline)
                    .foregroundStyle(.primary)
                Spacer()
                Text("\(bridge.qrWalletCards.count)")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.secondary)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .padding(16)
            .liquidGlass(cornerRadius: 22)
        }
        .buttonStyle(.plain)
    }

    private var backupCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Резервная копия и защита", systemImage: "externaldrive.fill.badge.checkmark")
                .font(.headline)
                .foregroundStyle(.cyan)

            HStack(spacing: 10) {
                Button {
                    bridge.sendBackupToWatch(manual: true)
                } label: {
                    Label("На часы", systemImage: "applewatch")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.borderedProminent)
                .tint(.cyan)
                .disabled(!bridge.l2capReady)

                Button {
                    bridge.requestBackupFromWatch()
                } label: {
                    Label("С часов", systemImage: "arrow.down.circle")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.bordered)
                .disabled(!bridge.l2capReady)
            }

            HStack(spacing: 10) {
                Button {
                    if let url = bridge.writeExportBackupTempFile() {
                        exportBackupURL = url
                        showShareSheet = true
                    }
                } label: {
                    Label("Экспорт JSON", systemImage: "square.and.arrow.up")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.bordered)

                Button {
                    showBackupImporter = true
                } label: {
                    Label("Импорт JSON", systemImage: "square.and.arrow.down")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.bordered)
            }

            if !bridge.lastBackupStatusText.isEmpty {
                Text(bridge.lastBackupStatusText)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.cyan)
            }

            Text("База здоровья хранится в папке «Файлы → Bridge Personal» и автоматически копируется на Galaxy Watch 7 раз в сутки для автовосстановления после переустановки.")
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
        .padding(16)
        .liquidGlass(cornerRadius: 22)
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

            Toggle(isOn: Binding(
                get: { bridge.muteAll },
                set: { bridge.setMuteAll($0) }
            )) {
                Label("Замьютить все приложения", systemImage: "bell.slash.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(bridge.muteAll ? .red : .primary)
            }
            .disabled(!bridge.l2capReady)

            if bridge.muteAll {
                Text("Все приложения (включая новые) замьючены. Включите ползунки для тех, от кого хотите получать уведомления:")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Divider().overlay(Color.white.opacity(0.12))

            TextField("Поиск среди всех приложений...", text: $muteSearchQuery)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .padding(8)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 10))

            ForEach(filteredMuteApps, id: \.id) { app in
                Toggle(isOn: Binding(
                    get: {
                        bridge.muteAll
                            ? bridge.allowedBundleIds.contains(app.id)
                            : bridge.mutedBundleIds.contains(app.id)
                    },
                    set: { isOn in
                        if bridge.muteAll {
                            bridge.setMuteRule(bundleId: app.id, muted: !isOn)
                        } else {
                            bridge.setMuteRule(bundleId: app.id, muted: isOn)
                        }
                    }
                )) {
                    HStack(spacing: 10) {
                        Image(systemName: app.icon)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.white)
                            .frame(width: 26, height: 26)
                            .background(app.color, in: Circle())
                        VStack(alignment: .leading, spacing: 1) {
                            Text(app.name)
                            if app.name != app.id {
                                Text(app.id)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                    }
                }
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

    private var filteredMuteApps: [(name: String, id: String, icon: String, color: Color)] {
        let presetMap = Dictionary(uniqueKeysWithValues: mutePresets.map { ($0.id, $0) })
        let allIds = Set(mutePresets.map(\.id))
            .union(bridge.discoveredBundleIds)
            .union(bridge.mutedBundleIds)

        let combined = allIds.map { id -> (name: String, id: String, icon: String, color: Color) in
            if let preset = presetMap[id] {
                return preset
            }
            let fallbackName = id.split(separator: ".").last.map(String.init) ?? id
            return (fallbackName, id, "app.fill", .gray)
        }
        .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }

        let q = muteSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return combined }
        return combined.filter {
            $0.name.localizedCaseInsensitiveContains(q) || $0.id.localizedCaseInsensitiveContains(q)
        }
    }
}

private struct ActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
