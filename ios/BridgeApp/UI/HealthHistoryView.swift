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
                        title: "Долг сна",
                        value: snap.sleepDebtMinutes > 0 ? "\(snap.sleepDebtMinutes / 60)ч \(snap.sleepDebtMinutes % 60)м" : "0м",
                        color: snap.sleepDebtMinutes > 120 ? .orange : .green
                    )
                }

                if let stages = snap.latestSleepStages {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Фазы последней ночи")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                        GeometryReader { geo in
                            HStack(spacing: 2) {
                                RoundedRectangle(cornerRadius: 3).fill(Color.indigo)
                                    .frame(width: max(geo.size.width * stages.deepPct, 4))
                                RoundedRectangle(cornerRadius: 3).fill(Color.cyan)
                                    .frame(width: max(geo.size.width * stages.lightPct, 4))
                                RoundedRectangle(cornerRadius: 3).fill(Color.purple)
                                    .frame(width: max(geo.size.width * stages.remPct, 4))
                                RoundedRectangle(cornerRadius: 3).fill(Color.orange)
                                    .frame(width: max(geo.size.width * stages.awakePct, 4))
                            }
                        }
                        .frame(height: 8)
                        HStack(spacing: 10) {
                            Text("Глуб \(Int(stages.deepPct * 100))%").foregroundStyle(.indigo)
                            Text("Лёгк \(Int(stages.lightPct * 100))%").foregroundStyle(.cyan)
                            Text("REM \(Int(stages.remPct * 100))%").foregroundStyle(.purple)
                            Text("Бодр \(Int(stages.awakePct * 100))%").foregroundStyle(.orange)
                        }
                        .font(.caption2)
                    }
                    .padding(.top, 4)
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

            if !snap.vitals.isEmpty {
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        Label("Ночные показатели (Vitals)", systemImage: "waveform.path.ecg.rectangle.fill")
                            .font(.headline)
                            .foregroundStyle(.teal)
                        Spacer()
                        Text(snap.vitalsOutOfRangeCount >= 2 ? "Внимание" : "В норме")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(snap.vitalsOutOfRangeCount >= 2 ? .orange : .green)
                    }

                    if snap.vitalsOutOfRangeCount >= 2 {
                        Text("\(snap.vitalsOutOfRangeCount) показателя вышли за пределы вашей 7-дневной нормы. Рекомендуется отдых.")
                            .font(.caption)
                            .foregroundStyle(.orange)
                    }

                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                        ForEach(snap.vitals) { v in
                            VStack(alignment: .leading, spacing: 4) {
                                HStack {
                                    Image(systemName: v.icon)
                                        .font(.caption)
                                        .foregroundStyle(v.isInRange ? .green : .orange)
                                    Text(v.title)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                    Spacer()
                                    Image(systemName: v.isInRange ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                                        .font(.caption2)
                                        .foregroundStyle(v.isInRange ? .green : .orange)
                                }
                                Text(v.valueText)
                                    .font(.subheadline.weight(.bold))
                                Text(v.baselineText)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            .padding(10)
                            .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                    }
                }
                .padding(18)
                .liquidGlass(cornerRadius: 24)
            }

            if !snap.hrZones.isEmpty {
                VStack(alignment: .leading, spacing: 10) {
                    Label("Пульсовые зоны (7 дней)", systemImage: "flame.fill")
                        .font(.headline)
                        .foregroundStyle(.orange)

                    ForEach(snap.hrZones) { z in
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text("Z\(z.id) \(z.name)")
                                    .font(.caption.weight(.semibold))
                                Spacer()
                                Text("\(z.rangeText) • \(Int(z.percent.rounded()))%")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            ProgressView(value: min(max(z.percent / 100.0, 0), 1))
                                .tint(zoneColor(z.id))
                        }
                    }
                }
                .padding(18)
                .liquidGlass(cornerRadius: 24)
            }

            if healthKit.biaHistory.count >= 2 {
                let biaSorted = Array(healthKit.biaHistory.prefix(15).reversed())
                VStack(alignment: .leading, spacing: 12) {
                    Label("Динамика состава тела (BIA)", systemImage: "figure.stand")
                        .font(.headline)
                        .foregroundStyle(.blue)

                    Chart {
                        ForEach(biaSorted) { b in
                            let d = Date(timeIntervalSince1970: Double(b.timestampMs) / 1000.0)
                            LineMark(
                                x: .value("Дата", d),
                                y: .value("Жир %", b.bodyFatRatio),
                                series: .value("Метрика", "Жир %")
                            )
                            .foregroundStyle(.orange)
                            LineMark(
                                x: .value("Дата", d),
                                y: .value("Мышцы кг", b.skeletalMuscleMass),
                                series: .value("Метрика", "Мышцы кг")
                            )
                            .foregroundStyle(.green)
                        }
                    }
                    .frame(height: 150)

                    HStack(spacing: 16) {
                        Label("Жир (%)", systemImage: "circle.fill").font(.caption2).foregroundStyle(.orange)
                        Label("Мышцы (кг)", systemImage: "circle.fill").font(.caption2).foregroundStyle(.green)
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

    private func zoneColor(_ id: Int) -> Color {
        switch id {
        case 1: return .gray
        case 2: return .blue
        case 3: return .green
        case 4: return .orange
        default: return .red
        }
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
