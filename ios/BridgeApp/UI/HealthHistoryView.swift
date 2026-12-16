import Charts
import SwiftUI

struct HealthHistoryView: View {
    @ObservedObject var healthKit: HealthKitManager
    @State private var selectedSection = 0
    @State private var historyFilter = 0

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                Picker("Раздел", selection: $selectedSection) {
                    Text("Сон").tag(0)
                    Text("Графики").tag(1)
                    Text("История").tag(2)
                }
                .pickerStyle(.segmented)

                switch selectedSection {
                case 0:
                    sleepSection
                case 1:
                    chartsSection
                default:
                    archiveSection
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 96)
        }
        .scrollContentBackground(.hidden)
        .navigationTitle("История и графики")
        .navigationBarTitleDisplayMode(.inline)
    }

    // MARK: - Sleep Section

    private var sleepSection: some View {
        let snap = healthKit.analytics
        let nightsCount = snap.sleepDays.filter { $0.minutes > 0 }.count

        return VStack(spacing: 16) {
            VStack(alignment: .leading, spacing: 14) {
                Label("Сводка сна (7 дней)", systemImage: "moon.stars.fill")
                    .font(.headline)
                    .foregroundStyle(.indigo)

                HStack(spacing: 12) {
                    statPill(
                        title: "Средний сон",
                        value: snap.avgSleepMinutes > 0 ? "\(snap.avgSleepMinutes / 60)ч \(snap.avgSleepMinutes % 60)м" : "—",
                        color: .indigo
                    )
                    statPill(
                        title: "Качество",
                        value: snap.avgSleepQuality > 0 ? "\(snap.avgSleepQuality)/100" : "—",
                        color: qualityColor(snap.avgSleepQuality)
                    )
                    statPill(
                        title: "Ночей",
                        value: "\(nightsCount)",
                        color: .purple
                    )
                }
            }
            .padding(18)
            .liquidGlass(cornerRadius: 24)

            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text("Длительность по дням")
                        .font(.headline)
                    Spacer()
                    Text("Цель: 8 ч")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Chart {
                    ForEach(snap.sleepDays) { day in
                        BarMark(
                            x: .value("День", day.label),
                            y: .value("Часы", Double(day.minutes) / 60.0)
                        )
                        .foregroundStyle(
                            LinearGradient(
                                colors: [.indigo, .purple],
                                startPoint: .bottom,
                                endPoint: .top
                            )
                        )
                        .cornerRadius(6)
                    }
                    RuleMark(y: .value("Цель", 8.0))
                        .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                        .foregroundStyle(.white.opacity(0.35))
                }
                .chartYScale(domain: 0...10)
                .frame(height: 180)
            }
            .padding(18)
            .liquidGlass(cornerRadius: 24)

            VStack(alignment: .leading, spacing: 10) {
                Text("Детали по ночам")
                    .font(.headline)

                let activeNights = snap.sleepDays.filter { $0.minutes > 0 }.reversed()
                if activeNights.isEmpty {
                    Text("Пока нет записей сна. Авто-сон сработает ночью или запустите его вручную.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(Array(activeNights)) { day in
                        Divider().overlay(Color.white.opacity(0.1))
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(day.date.formatted(date: .abbreviated, time: .omitted))
                                    .font(.subheadline.weight(.semibold))
                                HStack(spacing: 8) {
                                    if day.avgHr > 0 {
                                        Text("Пульс: \(day.avgHr)")
                                    }
                                    if day.avgHrv > 0 {
                                        Text("HRV: \(day.avgHrv) мс")
                                    }
                                }
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 2) {
                                Text("\(day.minutes / 60)ч \(day.minutes % 60)м")
                                    .font(.subheadline.weight(.bold))
                                    .foregroundStyle(.indigo)
                                Text("Качество \(day.qualityScore)%")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(qualityColor(day.qualityScore))
                            }
                        }
                    }
                }
            }
            .padding(18)
            .liquidGlass(cornerRadius: 24)
        }
    }

    // MARK: - Charts Section

    private var chartsSection: some View {
        let snap = healthKit.analytics

        return VStack(spacing: 16) {
            VStack(alignment: .leading, spacing: 12) {
                Label("Кардио и восстановление", systemImage: "bolt.heart.fill")
                    .font(.headline)
                    .foregroundStyle(.pink)

                HStack(spacing: 10) {
                    statPill(
                        title: "Пульс покоя",
                        value: snap.restingHrBpm > 0 ? "\(snap.restingHrBpm)" : "—",
                        color: .red
                    )
                    statPill(
                        title: "Восст. (1м)",
                        value: snap.latestHrRecoveryBpm > 0 ? "-\(snap.latestHrRecoveryBpm)" : "—",
                        color: .green
                    )
                    statPill(
                        title: "VO2 Max",
                        value: snap.vo2MaxEstimate > 0 ? String(format: "%.1f", snap.vo2MaxEstimate) : "—",
                        color: .cyan
                    )
                }
                if snap.vo2MaxEstimate > 0 {
                    Text("Кардиовыносливость: \(snap.vo2MaxLevel)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            .padding(18)
            .liquidGlass(cornerRadius: 24)

            if !snap.trends.isEmpty {
                VStack(alignment: .leading, spacing: 10) {
                    Label("Тренды (7 дней)", systemImage: "chart.line.uptrend.xyaxis")
                        .font(.headline)
                        .foregroundStyle(.orange)

                    ForEach(snap.trends) { trend in
                        Divider().overlay(Color.white.opacity(0.1))
                        HStack(spacing: 10) {
                            Image(systemName: trend.isUp ? "arrow.up.right.circle.fill" : "arrow.down.right.circle.fill")
                                .font(.title3)
                                .foregroundStyle(trend.isPositive ? .green : .orange)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(trend.title)
                                    .font(.subheadline.weight(.semibold))
                                Text(trend.detail)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                        }
                    }
                }
                .padding(18)
                .liquidGlass(cornerRadius: 24)
            }
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Label("Шаги (7 дней)", systemImage: "figure.walk")
                        .font(.headline)
                        .foregroundStyle(.green)
                    Spacer()
                    if snap.avgSteps > 0 {
                        Text("Ср: \(snap.avgSteps)")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                    }
                }
                Chart(snap.stepsDays) { pt in
                    BarMark(
                        x: .value("День", pt.label),
                        y: .value("Шаги", pt.value)
                    )
                    .foregroundStyle(.green.gradient)
                    .cornerRadius(6)
                }
                .frame(height: 150)
            }
            .padding(18)
            .liquidGlass(cornerRadius: 24)

            VStack(alignment: .leading, spacing: 12) {
                Label("Пульс (48 часов)", systemImage: "heart.fill")
                    .font(.headline)
                    .foregroundStyle(.red)

                if snap.hrPoints.count < 2 {
                    Text("Недостаточно точек пульса для графика.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    Chart(snap.hrPoints) { pt in
                        AreaMark(
                            x: .value("Время", pt.date),
                            y: .value("Пульс", pt.value)
                        )
                        .foregroundStyle(.red.opacity(0.18))
                        LineMark(
                            x: .value("Время", pt.date),
                            y: .value("Пульс", pt.value)
                        )
                        .foregroundStyle(.red)
                        .interpolationMethod(.catmullRom)
                    }
                    .frame(height: 150)
                }
            }
            .padding(18)
            .liquidGlass(cornerRadius: 24)

            VStack(alignment: .leading, spacing: 12) {
                Label("HRV (7 дней)", systemImage: "waveform.path.ecg")
                    .font(.headline)
                    .foregroundStyle(.purple)

                if snap.hrvDays.isEmpty {
                    Text("Нет замеров HRV за последние 7 дней.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    Chart(snap.hrvDays) { pt in
                        LineMark(
                            x: .value("День", pt.label),
                            y: .value("мс", pt.value)
                        )
                        .foregroundStyle(.purple)
                        PointMark(
                            x: .value("День", pt.label),
                            y: .value("мс", pt.value)
                        )
                        .foregroundStyle(.purple)
                    }
                    .frame(height: 130)
                }
            }
            .padding(18)
            .liquidGlass(cornerRadius: 24)

            if !snap.spo2Days.isEmpty || !snap.tempDays.isEmpty {
                VStack(alignment: .leading, spacing: 14) {
                    if !snap.spo2Days.isEmpty {
                        Label("SpO2 (7 дней)", systemImage: "lungs.fill")
                            .font(.headline)
                            .foregroundStyle(.cyan)
                        Chart(snap.spo2Days) { pt in
                            LineMark(x: .value("День", pt.label), y: .value("%", pt.value))
                                .foregroundStyle(.cyan)
                            PointMark(x: .value("День", pt.label), y: .value("%", pt.value))
                                .foregroundStyle(.cyan)
                        }
                        .chartYScale(domain: 88...100)
                        .frame(height: 110)
                    }

                    if !snap.tempDays.isEmpty {
                        Label("Температура кожи (7 дней)", systemImage: "thermometer.medium")
                            .font(.headline)
                            .foregroundStyle(.mint)
                        Chart(snap.tempDays) { pt in
                            LineMark(x: .value("День", pt.label), y: .value("°C", pt.value))
                                .foregroundStyle(.mint)
                            PointMark(x: .value("День", pt.label), y: .value("°C", pt.value))
                                .foregroundStyle(.mint)
                        }
                        .chartYScale(domain: 28...40)
                        .frame(height: 110)
                    }
                }
                .padding(18)
                .liquidGlass(cornerRadius: 24)
            }
        }
    }

    // MARK: - Archive Section

    private var archiveSection: some View {
        VStack(spacing: 14) {
            Picker("Фильтр", selection: $historyFilter) {
                Text("Все").tag(0)
                Text("ЭКГ").tag(1)
                Text("BIA").tag(2)
                Text("PPG/Пот").tag(3)
                Text("Датчики").tag(4)
            }
            .pickerStyle(.segmented)

            if historyFilter == 0 || historyFilter == 1 {
                ForEach(healthKit.ecgHistory) { ecg in
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Label("ЭКГ", systemImage: "waveform.path.ecg")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.red)
                            Spacer()
                            Text(formatTimestamp(ecg.timestampMs))
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        EcgWaveformView(samples: ecg.samplesMv)
                            .frame(height: 70)
                            .background(Color.red.opacity(0.05), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .padding(14)
                    .liquidGlass(cornerRadius: 18)
                }
            }

            if historyFilter == 0 || historyFilter == 2 {
                ForEach(healthKit.biaHistory) { bia in
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Label("Состав тела (BIA)", systemImage: "figure.stand")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.blue)
                            Spacer()
                            Text(formatTimestamp(bia.timestampMs))
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        Text(String(format: "Жир: %.1f%% • Мышцы: %.1f кг • Вода: %.1f кг • %d ккал",
                                    bia.bodyFatRatio, bia.skeletalMuscleMass, bia.totalBodyWater, Int(bia.basalMetabolicRate)))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .padding(14)
                    .liquidGlass(cornerRadius: 18)
                }
            }

            if historyFilter == 0 || historyFilter == 3 {
                ForEach(healthKit.ppgHistory) { ppg in
                    HStack {
                        Label("Дыхание (PPG)", systemImage: "wind")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.cyan)
                        Spacer()
                        Text("\(ppg.respiratoryRateBpm) вд/мин • \(formatTimestamp(ppg.timestampMs))")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .padding(14)
                    .liquidGlass(cornerRadius: 18)
                }

                ForEach(healthKit.sweatHistory) { sweat in
                    HStack {
                        Label("Пот (\(sweat.exerciseType))", systemImage: "drop.degreesign.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.teal)
                        Spacer()
                        Text("\(Int(sweat.sweatLossMl)) мл • \(formatTimestamp(sweat.timestampMs))")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .padding(14)
                    .liquidGlass(cornerRadius: 18)
                }
            }

            if historyFilter == 0 || historyFilter == 4 {
                ForEach(healthKit.analytics.recentSamples, id: \.syncId) { sample in
                    HStack {
                        Text(metricTitle(sample.metric))
                            .font(.subheadline.weight(.medium))
                        Spacer()
                        Text("\(formatSampleValue(sample)) • \(formatTimestamp(sample.startMs))")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .padding(12)
                    .liquidGlass(cornerRadius: 16)
                }
            }
        }
    }

    // MARK: - Helpers

    private func statPill(title: String, value: String, color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.system(.title3, design: .rounded, weight: .bold))
                .foregroundStyle(color)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func qualityColor(_ score: Int) -> Color {
        if score >= 80 { return .green }
        if score >= 60 { return .orange }
        return .red
    }

    private func formatTimestamp(_ ms: Int64) -> String {
        Date(timeIntervalSince1970: Double(ms) / 1000.0)
            .formatted(date: .abbreviated, time: .shortened)
    }

    private func metricTitle(_ metric: String) -> String {
        switch metric {
        case "heart_rate": return "Пульс"
        case "spo2": return "SpO2"
        case "hrv": return "HRV"
        case "skin_temp": return "Темп. кожи"
        case "ambient_temp": return "Темп. среды"
        case "eda": return "EDA"
        case "sleep": return "Сон"
        case "hr_recovery": return "Восстановление пульса"
        default: return metric
        }
    }

    private func formatSampleValue(_ s: IncomingHealthSample) -> String {
        switch s.metric {
        case "heart_rate": return "\(Int(s.value)) уд/мин"
        case "spo2": return "\(Int(s.value))%"
        case "hrv": return "\(Int(s.value)) мс"
        case "skin_temp", "ambient_temp": return String(format: "%.1f°C", s.value)
        case "eda": return String(format: "%.2f µS", s.value)
        case "sleep":
            let m = Int(s.value)
            return "\(m / 60)ч \(m % 60)м"
        case "hr_recovery":
            return "-\(Int(s.value)) уд/мин"
        default: return String(format: "%.1f", s.value)
        }
    }
}
