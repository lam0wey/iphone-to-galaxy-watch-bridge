import SwiftUI

struct HealthTabView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @AppStorage("bridge_steps_goal") private var stepsGoal: Int = 10_000
    @AppStorage("bridge_calories_goal") private var caloriesGoal: Int = 500
    @State private var showGoals = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    activityRingsCard
                    allMetricsGridCard
                    heartAndWorkoutsCard
                    syncCard
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 96)
            }
            .scrollContentBackground(.hidden)
            .navigationTitle("Здоровье")
        }
    }

    private var activityRingsCard: some View {
        let summary = bridge.healthKit.todaySummary
        let stepsProgress = Double(summary.totalSteps) / Double(max(stepsGoal, 1))
        let calProgress = Double(summary.activeCalories) / Double(max(caloriesGoal, 1))

        return VStack(spacing: 18) {
            HStack(spacing: 20) {
                ZStack {
                    MetricRingView(progress: stepsProgress, color: .green, lineWidth: 12)
                        .frame(width: 112, height: 112)
                    MetricRingView(progress: calProgress, color: .orange, lineWidth: 12)
                        .frame(width: 82, height: 82)
                    Image(systemName: "figure.walk")
                        .font(.title3.weight(.semibold))
                        .foregroundStyle(.green)
                }

                VStack(alignment: .leading, spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("ШАГИ")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.secondary)
                        Text("\(summary.totalSteps)")
                            .font(.system(.title2, design: .rounded, weight: .bold))
                            .foregroundStyle(.green)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text("АКТИВНЫЕ ККАЛ")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.secondary)
                        Text("\(summary.activeCalories)")
                            .font(.system(.title3, design: .rounded, weight: .bold))
                            .foregroundStyle(.orange)
                    }
                }
                Spacer()
            }

            Divider().overlay(Color.white.opacity(0.15))

            HStack {
                metricColumn(title: "Дистанция", value: formatDistance(summary.distanceMeters), color: .blue)
                Spacer()
                metricColumn(title: "Цель шагов", value: "\(stepsGoal)", color: .secondary)
                Spacer()
                metricColumn(title: "Буфер", value: "\(bridge.healthKit.pendingBufferCount)", color: bridge.healthKit.pendingBufferCount > 0 ? .orange : .secondary)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var syncCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Хранилище и Apple Health")
                .font(.headline)

            if bridge.healthKit.isAuthorized {
                Label("Синхронизация с Apple Health активна", systemImage: "checkmark.shield.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.green)
            } else {
                Text("Локальный режим активен: шаги, пульс, калории и тренировки с Galaxy Watch 7 сохраняются внутри Bridge Personal. Для записи в родной Apple Health требуется сертификат с правом HealthKit.")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                Button {
                    bridge.healthKit.requestAuthorization()
                } label: {
                    Label("Подключить Apple Health", systemImage: "heart.text.square.fill")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                }
                .buttonStyle(.bordered)
                .tint(.red)
            }

            if let err = bridge.healthKit.authErrorMessage {
                Text("HealthKit: \(err)")
                    .font(.caption2)
                    .foregroundStyle(.orange)
            }

            Button {
                bridge.syncHealthSummaryToWatch()
            } label: {
                Label("Отправить итог дня на часы", systemImage: "applewatch.and.arrow.forward")
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
            }
            .buttonStyle(.bordered)
            .disabled(!bridge.l2capReady)

            Text("Чтобы шаги iPhone и Galaxy Watch 7 не удваивались, в приложении «Здоровье → Шаги → Источники данных» поднимите Bridge Personal выше iPhone.")
                .font(.caption)
                .foregroundStyle(.secondary)

            DisclosureGroup("Настроить дневные цели", isExpanded: $showGoals) {
                VStack(spacing: 10) {
                    Stepper("Шаги: \(stepsGoal)", value: $stepsGoal, in: 2000...30000, step: 1000)
                    Stepper("Ккал: \(caloriesGoal)", value: $caloriesGoal, in: 100...2000, step: 50)
                }
                .font(.subheadline)
                .padding(.top, 6)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var allMetricsGridCard: some View {
        let ext = bridge.healthKit.extended
        let hrVal = ext.latestHeartRate > 0 ? ext.latestHeartRate : bridge.latestHeartRateBpm
        let hrRange = (ext.minHeartRate > 0 && ext.maxHeartRate > 0) ? "\(ext.minHeartRate)–\(ext.maxHeartRate)" : "уд/мин"
        let sleepText = ext.sleepMinutes > 0 ? "\(ext.sleepMinutes / 60)ч \(ext.sleepMinutes % 60)м" : "—"

        return VStack(alignment: .leading, spacing: 12) {
            Text("Все показатели")
                .font(.headline)

            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                metricBox(
                    title: "Пульс",
                    value: hrVal > 0 ? "\(hrVal)" : "—",
                    sub: hrRange,
                    icon: "heart.fill",
                    color: .red
                )
                metricBox(
                    title: "SpO2",
                    value: ext.latestSpO2 > 0 ? "\(ext.latestSpO2)%" : "—",
                    sub: "Кислород",
                    icon: "lungs.fill",
                    color: .cyan
                )
                metricBox(
                    title: "HRV",
                    value: ext.latestHrvMs > 0 ? "\(ext.latestHrvMs) мс" : "—",
                    sub: "Вариабельность",
                    icon: "waveform.path.ecg",
                    color: .purple
                )
                metricBox(
                    title: "Сон",
                    value: sleepText,
                    sub: "За ночь",
                    icon: "bed.double.fill",
                    color: .indigo
                )
                metricBox(
                    title: "Этажи",
                    value: "\(ext.floorsToday)",
                    sub: "Подъёмы",
                    icon: "stairs",
                    color: .orange
                )
                metricBox(
                    title: "Темп. кожи",
                    value: ext.latestSkinTempC > 0 ? String(format: "%.1f°C", ext.latestSkinTempC) : "—",
                    sub: "Сенсор",
                    icon: "thermometer.medium",
                    color: .mint
                )
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private func metricBox(title: String, value: String, sub: String, icon: String, color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(color)
                Text(title)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
            }
            Text(value)
                .font(.system(.title3, design: .rounded, weight: .bold))
            Text(sub)
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(Color.white.opacity(0.12), lineWidth: 0.75)
        }
    }

    private var heartAndWorkoutsCard: some View {
        let workouts = bridge.healthKit.extended.recentWorkouts.isEmpty
            ? bridge.recentWorkouts
            : bridge.healthKit.extended.recentWorkouts

        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Тренировки", systemImage: "figure.run")
                    .font(.headline)
                    .foregroundStyle(.green)
                Spacer()
                Text("\(workouts.count)")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }

            if workouts.isEmpty {
                Text("Запустите тренировку на Galaxy Watch 7 — она автоматически появится здесь.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(workouts.prefix(5), id: \.syncId) { w in
                    Divider().overlay(Color.white.opacity(0.12))
                    let mins = max(Int((w.endMs - w.startMs) / 60000), 1)
                    HStack {
                        Text(w.type.capitalized)
                            .font(.subheadline.weight(.semibold))
                        Spacer()
                        Text("\(mins) мин • \(Int(w.calories)) ккал")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private func metricColumn(title: String, value: String, color: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(color)
        }
    }

    private func formatDistance(_ meters: Int) -> String {
        if meters >= 1000 {
            return String(format: "%.2f км", Double(meters) / 1000.0)
        }
        return "\(meters) м"
    }
}
