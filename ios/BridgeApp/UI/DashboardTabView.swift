import SwiftUI

struct DashboardTabView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @State private var findWatchActive = false
    @State private var showWatchFaceStudio = false
    @State private var showCameraViewfinder = false
    @AppStorage("bridge_watch_brightness") private var watchBrightness: Double = 140
    @AppStorage("bridge_watch_timeout_ms") private var watchTimeoutMs: Int = 15000

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    watchHeroCard
                    watchFaceStudioCard
                    cameraViewfinderCard
                    quickActionsGrid
                    hardwareCard
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 96)
            }
            .scrollContentBackground(.hidden)
            .navigationTitle("Часы")
            .sheet(isPresented: $showWatchFaceStudio) {
                WatchFaceStudioView(bridge: bridge)
            }
            .fullScreenCover(isPresented: $showCameraViewfinder) {
                CameraViewfinderView(bridge: bridge)
            }
        }
    }

    private var cameraViewfinderCard: some View {
        Button {
            showCameraViewfinder = true
        } label: {
            HStack(spacing: 14) {
                Image(systemName: "camera.viewfinder")
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(.indigo)
                    .frame(width: 44, height: 44)
                    .background(Color.indigo.opacity(0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text("Видоискатель камеры")
                        .font(.headline)
                        .foregroundStyle(.primary)
                    Text("Живое превью и спуск затвора с часов")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .padding(16)
            .liquidGlass(cornerRadius: 20)
        }
        .buttonStyle(.plain)
    }

    private var watchFaceStudioCard: some View {
        Button {
            showWatchFaceStudio = true
        } label: {
            HStack(spacing: 14) {
                Image(systemName: "applewatch.watchface")
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(.cyan)
                    .frame(width: 44, height: 44)
                    .background(Color.cyan.opacity(0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text("Конструктор циферблатов")
                        .font(.headline)
                        .foregroundStyle(.primary)
                    Text("Стили Apple / Samsung, цвета и слоты")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .padding(16)
            .liquidGlass(cornerRadius: 20)
        }
        .buttonStyle(.plain)
    }

    private var watchHeroCard: some View {
        VStack(spacing: 16) {
            HStack(spacing: 14) {
                Image(systemName: "applewatch.watchface")
                    .font(.system(size: 38, weight: .medium))
                    .foregroundStyle(.blue)
                    .frame(width: 58, height: 58)
                    .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .overlay {
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .strokeBorder(Color.white.opacity(0.35), lineWidth: 0.8)
                    }

                VStack(alignment: .leading, spacing: 5) {
                    Text(bridge.watchName ?? "Galaxy Watch 7")
                        .font(.title3.weight(.bold))
                    HStack(spacing: 8) {
                        StatusPill(text: bridge.status.rawValue, color: statusColor)
                        if bridge.l2capReady {
                            StatusPill(text: "L2CAP", color: .green)
                        }
                    }
                    if let syncDate = bridge.lastSyncDate {
                        Text("Синхр.: \(syncDate.formatted(date: .omitted, time: .shortened))")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }
                Spacer()
            }

            Divider().overlay(Color.white.opacity(0.15))

            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Батарея часов")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    HStack(spacing: 6) {
                        Text(bridge.watchBatteryPercent >= 0 ? "\(bridge.watchBatteryPercent)%" : "—")
                            .font(.system(.title2, design: .rounded, weight: .bold))
                        if bridge.watchIsCharging {
                            Image(systemName: "bolt.fill")
                                .font(.subheadline)
                                .foregroundStyle(.green)
                        }
                    }
                }

                Spacer()

                ZStack {
                    MetricRingView(
                        progress: bridge.watchBatteryPercent >= 0 ? Double(bridge.watchBatteryPercent) / 100.0 : 0,
                        color: batteryColor,
                        lineWidth: 6
                    )
                    .frame(width: 48, height: 48)
                    Image(systemName: bridge.watchIsCharging ? "bolt.fill" : "battery.100")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(batteryColor)
                }
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24, geminiGlow: bridge.status == .connected)
    }

    private var quickActionsGrid: some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
            QuickActionTile(
                title: findWatchActive ? "Остановить" : "Найти часы",
                subtitle: findWatchActive ? "Сигнал активен" : "Звук и вибро",
                systemImage: "bell.and.waves.left.and.right.fill",
                tint: .red,
                isActive: findWatchActive,
                isDisabled: !bridge.l2capReady
            ) {
                findWatchActive.toggle()
                bridge.sendFindWatch(start: findWatchActive)
            }

            QuickActionTile(
                title: "Буфер обмена",
                subtitle: "Отправить текст",
                systemImage: "doc.on.clipboard.fill",
                tint: .blue,
                isDisabled: !bridge.l2capReady
            ) {
                bridge.sendClipboardToWatch()
            }

            QuickActionTile(
                title: "Синхронизация",
                subtitle: "Шаги и пульс",
                systemImage: "arrow.triangle.2.circlepath",
                tint: .green,
                isDisabled: !bridge.l2capReady
            ) {
                bridge.syncHealthSummaryToWatch()
            }

            QuickActionTile(
                title: "Поиск часов",
                subtitle: "Обновить BLE",
                systemImage: "dot.radiowaves.left.and.right",
                tint: .orange
            ) {
                bridge.startScanning()
            }
        }
    }

    private var hardwareCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("Оборудование")
                    .font(.headline)
                Spacer()
                Button("Обновить") {
                    bridge.requestWatchStatus()
                }
                .font(.subheadline.weight(.medium))
                .disabled(!bridge.l2capReady)
            }

            if bridge.watchFreeStorageMb >= 0 && bridge.watchTotalStorageMb > 0 {
                let used = max(bridge.watchTotalStorageMb - bridge.watchFreeStorageMb, 0)
                let ratio = Double(used) / Double(bridge.watchTotalStorageMb)
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("Память часов")
                            .font(.subheadline)
                        Spacer()
                        Text("\(bridge.watchFreeStorageMb) МБ свободно")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    ProgressView(value: ratio)
                        .tint(.blue)
                }
            }

            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("Яркость экрана")
                        .font(.subheadline)
                    Spacer()
                    Text("\(Int((watchBrightness / 255.0) * 100))%")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
                HStack(spacing: 10) {
                    Image(systemName: "sun.min")
                        .foregroundStyle(.secondary)
                    Slider(value: $watchBrightness, in: 20...255, step: 5) {
                        Text("Яркость")
                    } onEditingChanged: { editing in
                        if !editing {
                            bridge.setWatchBrightness(Int(watchBrightness))
                        }
                    }
                    .disabled(!bridge.l2capReady)
                    Image(systemName: "sun.max.fill")
                        .foregroundStyle(.orange)
                }
            }

            VStack(alignment: .leading, spacing: 6) {
                Text("Таймаут экрана")
                    .font(.subheadline)
                Picker("Таймаут", selection: $watchTimeoutMs) {
                    Text("15с").tag(15000)
                    Text("30с").tag(30000)
                    Text("60с").tag(60000)
                }
                .pickerStyle(.segmented)
                .disabled(!bridge.l2capReady)
                .onChange(of: watchTimeoutMs) { newVal in
                    bridge.setWatchScreenTimeout(newVal)
                }
            }

            if bridge.l2capReady && !bridge.watchCanWriteSettings {
                Text("Для яркости и таймаута выполните по ADB: adb shell appops set com.bridge.personal.wear WRITE_SETTINGS allow")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24, geminiGlow: bridge.status == .connected)
    }

    private var statusColor: Color {
        switch bridge.status {
        case .connected: return .green
        case .scanning, .connecting: return .blue
        case .bluetoothOff: return .red
        case .idle: return .gray
        }
    }

    private var batteryColor: Color {
        if bridge.watchBatteryPercent < 0 { return .gray }
        if bridge.watchIsCharging { return .green }
        return bridge.watchBatteryPercent <= 20 ? .red : .green
    }
}
