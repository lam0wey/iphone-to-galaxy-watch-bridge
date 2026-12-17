import SwiftUI

struct HealthTabView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @AppStorage("bridge_steps_goal") private var stepsGoal: Int = 10_000
    @AppStorage("bridge_calories_goal") private var caloriesGoal: Int = 500
    @AppStorage("bridge_water_goal_ml") private var waterBaseGoalMl: Int = 2000
    @AppStorage("bridge_profile_height_cm") private var profileHeightCm: Int = 175
    @AppStorage("bridge_profile_weight_kg") private var profileWeightKg: Int = 75
    @AppStorage("bridge_profile_age") private var profileAge: Int = 25
    @AppStorage("bridge_profile_gender") private var profileGender: Int = 0
    @State private var showGoals = false
    @State private var showBodyProfile = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    activityRingsCard
                    energyScoreCard
                    historyEntryCard
                    hydrationCard
                    allMetricsGridCard
                    remoteBioActiveCard
                    ecgCard
                    biaCard
                    ppgAndSweatCard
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

    private var historyEntryCard: some View {
        let snap = bridge.healthKit.analytics
        let subtitle = snap.avgSleepMinutes > 0
            ? "Ср. сон: \(snap.avgSleepMinutes / 60)ч \(snap.avgSleepMinutes % 60)м • Качество: \(snap.avgSleepQuality)%"
            : "Графики сна, пульса, HRV и архив замеров"

        return NavigationLink {
            HealthHistoryView(healthKit: bridge.healthKit)
        } label: {
            HStack(spacing: 14) {
                Image(systemName: "chart.xyaxis.line")
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(.indigo)
                    .frame(width: 40, height: 40)
                    .background(Color.indigo.opacity(0.16), in: RoundedRectangle(cornerRadius: 12, style: .continuous))

                VStack(alignment: .leading, spacing: 2) {
                    Text("История и графики")
                        .font(.headline)
                        .foregroundStyle(.primary)
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }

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

    private var energyScoreCard: some View {
        let snap = bridge.healthKit.analytics
        let progress = Double(snap.energyScore) / 100.0
        let ringColor: Color = snap.energyScore >= 80 ? .green : (snap.energyScore >= 60 ? .cyan : (snap.energyScore >= 40 ? .orange : .red))

        return HStack(spacing: 16) {
            ZStack {
                MetricRingView(progress: progress, color: ringColor, lineWidth: 9)
                    .frame(width: 68, height: 68)
                Text(snap.energyScore > 0 ? "\(snap.energyScore)" : "—")
                    .font(.system(.title3, design: .rounded, weight: .bold))
                    .foregroundStyle(snap.energyScore > 0 ? ringColor : .secondary)
            }
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Индекс готовности")
                        .font(.headline)
                    Spacer()
                    Text(snap.energyLabel)
                        .font(.caption.weight(.bold))
                        .foregroundStyle(ringColor)
                }
                Text(snap.energyAdvice)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(16)
        .liquidGlass(cornerRadius: 22)
    }

    private var hydrationCard: some View {
        let sweatBonus = bridge.healthKit.analytics.todaySweatMl
        let totalGoal = max(waterBaseGoalMl + sweatBonus, 500)
        let current = bridge.healthKit.todayWaterMl
        let progress = min(Double(current) / Double(totalGoal), 1.0)

        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Вода и гидратация", systemImage: "drop.fill")
                    .font(.headline)
                    .foregroundStyle(.cyan)
                Spacer()
                Text("\(current) / \(totalGoal) мл")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.cyan)
            }

            ProgressView(value: progress)
                .tint(.cyan)

            if sweatBonus > 0 {
                Text("База \(waterBaseGoalMl) мл + \(sweatBonus) мл за потерю пота")
                    .font(.caption2)
                    .foregroundStyle(.teal)
            }

            HStack(spacing: 8) {
                Button("-250") {
                    bridge.healthKit.addWater(deltaMl: -250)
                }
                .buttonStyle(.bordered)
                .tint(.secondary)

                Button("+250 мл") {
                    bridge.healthKit.addWater(deltaMl: 250)
                }
                .buttonStyle(.borderedProminent)
                .tint(.cyan)
                .frame(maxWidth: .infinity)

                Button("+500 мл") {
                    bridge.healthKit.addWater(deltaMl: 500)
                }
                .buttonStyle(.bordered)
                .tint(.cyan)
            }
            .font(.caption.weight(.semibold))
        }
        .padding(16)
        .liquidGlass(cornerRadius: 22)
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
                metricBox(
                    title: "Темп. среды",
                    value: ext.latestAmbientTempC != nil ? String(format: "%.1f°C", ext.latestAmbientTempC!) : "—",
                    sub: "Окружение",
                    icon: "sun.max.fill",
                    color: .yellow
                )
                metricBox(
                    title: "EDA",
                    value: ext.latestEdaMicroS != nil ? String(format: "%.2f µS", ext.latestEdaMicroS!) : "—",
                    sub: "Стресс/кожа",
                    icon: "bolt.heart.fill",
                    color: .teal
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

    private var remoteBioActiveCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Удалённый запуск BioActive", systemImage: "sensor.tag.radiowaves.forward.fill")
                    .font(.headline)
                    .foregroundStyle(.blue)
                Spacer()
                if bridge.watchSensorMeasuring {
                    Text("\(bridge.watchSensorProgress)%")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.orange)
                }
            }

            if bridge.watchSensorMeasuring || !bridge.watchSensorStatusText.isEmpty {
                HStack(spacing: 10) {
                    Text(bridge.watchSensorStatusText.isEmpty ? bridge.watchActiveSensor : bridge.watchSensorStatusText)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(bridge.watchSensorMeasuring ? .orange : .green)
                    Spacer()
                    if bridge.watchSensorMeasuring {
                        Button("Стоп") {
                            bridge.sendRemoteSensorCommand("stop")
                        }
                        .font(.caption.weight(.bold))
                        .buttonStyle(.borderedProminent)
                        .tint(.red)
                    }
                }
                if bridge.watchSensorMeasuring {
                    ProgressView(value: Double(bridge.watchSensorProgress), total: 100.0)
                        .tint(.orange)
                }
            }

            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                remoteSensorButton(title: "Пульс / HRV", icon: "heart.fill", color: .red, cmd: "hrv")
                remoteSensorButton(title: "SpO2", icon: "lungs.fill", color: .cyan, cmd: "spo2")
                remoteSensorButton(title: "Температура", icon: "thermometer.medium", color: .mint, cmd: "skin_temp")
                remoteSensorButton(title: "Дыхание (PPG)", icon: "wind", color: .teal, cmd: "ppg")
                remoteSensorButton(title: "Пот (Sweat)", icon: "drop.degreesign.fill", color: .blue, cmd: "sweat")
                remoteSensorButton(title: "EDA", icon: "bolt.heart.fill", color: .purple, cmd: "eda")
            }

            Button {
                bridge.sendRemoteSensorCommand("sleep_toggle")
            } label: {
                Label(
                    bridge.watchSleepTracking ? "Остановить ночной сон" : "Запустить ночной сон",
                    systemImage: bridge.watchSleepTracking ? "moon.zzz.fill" : "moon.stars.fill"
                )
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity)
                .padding(.vertical, 9)
            }
            .buttonStyle(.borderedProminent)
            .tint(bridge.watchSleepTracking ? .orange : .indigo)
            .disabled(!bridge.l2capReady)

            if !bridge.l2capReady {
                Text("Подключите L2CAP для удалённого запуска датчиков.")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private func remoteSensorButton(title: String, icon: String, color: Color, cmd: String) -> some View {
        Button {
            bridge.sendRemoteSensorCommand(cmd)
        } label: {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(color)
                Text(title)
                    .font(.caption.weight(.semibold))
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 10)
            .padding(.vertical, 10)
            .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(!bridge.l2capReady || bridge.watchSensorMeasuring)
    }

    private var ecgCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("ЭКГ (BioActive)", systemImage: "waveform.path.ecg")
                    .font(.headline)
                    .foregroundStyle(.red)
                Spacer()
                if let ecg = bridge.healthKit.latestEcg {
                    let date = Date(timeIntervalSince1970: Double(ecg.timestampMs) / 1000.0)
                    Text(date.formatted(date: .omitted, time: .shortened))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            if let ecg = bridge.healthKit.latestEcg, ecg.samplesMv.count > 2 {
                EcgWaveformView(samples: ecg.samplesMv)
                    .frame(height: 110)
                    .background(Color.red.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            } else {
                Text("Откройте «Здоровье → ЭКГ» на Galaxy Watch 7 и приложите палец к верхней кнопке на 15 секунд.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var biaCard: some View {
        let snap = bridge.healthKit.analytics
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Состав тела (BIA)", systemImage: "figure.stand")
                    .font(.headline)
                    .foregroundStyle(.blue)
                Spacer()
                if snap.bmiValue > 0 {
                    Text(String(format: "ИМТ %.1f • %@", snap.bmiValue, snap.bmiCategory))
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                }
            }

            if let bia = bridge.healthKit.latestBia {
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    metricBox(title: "Жир", value: String(format: "%.1f%%", bia.bodyFatRatio), sub: "Body Fat", icon: "drop.fill", color: .orange)
                    metricBox(title: "Мышцы", value: String(format: "%.1f кг", bia.skeletalMuscleMass), sub: "Skeletal", icon: "figure.strengthtraining.traditional", color: .green)
                    metricBox(title: "Вода", value: String(format: "%.1f кг", bia.totalBodyWater), sub: "Body Water", icon: "humidity.fill", color: .cyan)
                    metricBox(title: "Метаболизм", value: "\(Int(bia.basalMetabolicRate))", sub: "ккал/день", icon: "flame.fill", color: .red)
                    if let fatMass = bia.bodyFatMass, fatMass > 0 {
                        metricBox(title: "Масса жира", value: String(format: "%.1f кг", fatMass), sub: "Fat Mass", icon: "scalemass.fill", color: .orange)
                    }
                    if let ffm = bia.fatFreeMass, ffm > 0 {
                        metricBox(title: "Безжировая", value: String(format: "%.1f кг", ffm), sub: "Fat-Free", icon: "figure.arms.open", color: .blue)
                    }
                }
            } else {
                Text("Запустите замер «BIA» на часах и приложите 2 пальца к обеим кнопкам.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            DisclosureGroup("Профиль тела (рост/вес/возраст)", isExpanded: $showBodyProfile) {
                VStack(spacing: 10) {
                    Stepper("Рост: \(profileHeightCm) см", value: $profileHeightCm, in: 120...230)
                    Stepper("Вес: \(profileWeightKg) кг", value: $profileWeightKg, in: 35...200)
                    Stepper("Возраст: \(profileAge) лет", value: $profileAge, in: 10...100)
                    Picker("Пол", selection: $profileGender) {
                        Text("Мужской").tag(0)
                        Text("Женский").tag(1)
                    }
                    .pickerStyle(.segmented)
                    Button {
                        bridge.sendUserProfile(
                            heightCm: profileHeightCm,
                            weightKg: profileWeightKg,
                            age: profileAge,
                            gender: profileGender
                        )
                    } label: {
                        Label("Синхронизировать с часами", systemImage: "arrow.triangle.2.circlepath")
                            .font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(.blue)
                    .disabled(!bridge.l2capReady)
                }
                .font(.subheadline)
                .padding(.top, 6)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var ppgAndSweatCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Дыхание (PPG) и Пот", systemImage: "wind")
                    .font(.headline)
                    .foregroundStyle(.cyan)
                Spacer()
                if let ppg = bridge.healthKit.latestPpgResp {
                    Text("\(ppg.respiratoryRateBpm) вд/мин")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(.cyan)
                }
            }

            if let ppg = bridge.healthKit.latestPpgResp, ppg.samples.count > 2 {
                EcgWaveformView(samples: ppg.samples)
                    .frame(height: 80)
                    .background(Color.cyan.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            } else {
                Text("Запустите «Дых» на часах (20с) для расчёта частоты дыхания и пульсовой волны PPG.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            if let sweat = bridge.healthKit.latestSweatLoss {
                Divider().overlay(Color.white.opacity(0.12))
                HStack {
                    Label("Потеря пота", systemImage: "drop.degreesign.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.teal)
                    Spacer()
                    Text("\(Int(sweat.sweatLossMl)) мл")
                        .font(.subheadline.weight(.bold))
                }
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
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
                    let mins = max((w.activeDurationSec ?? Int((w.endMs - w.startMs) / 1000)) / 60, 1)
                    let title: String = {
                        switch w.type {
                        case "running": return "Бег"
                        case "walking": return "Ходьба"
                        case "cycling": return "Вело"
                        case "strength": return "Силовая"
                        default: return w.type.capitalized
                        }
                    }()
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(title)
                                .font(.subheadline.weight(.semibold))
                            Spacer()
                            Text("\(mins) мин • \(Int(w.calories)) ккал")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        HStack(spacing: 12) {
                            if let avgHr = w.avgHr, avgHr > 0 {
                                Text("ЧСС \(avgHr)\(w.maxHr.map { " (макс \($0))" } ?? "")")
                            }
                            if let pace = w.paceSecPerKm, pace > 0 {
                                Text("Темп \(pace / 60):\(String(format: "%02d", pace % 60))/км")
                            }
                            if let sweat = w.sweatLossMl, sweat > 0 {
                                Text("Пот \(Int(sweat)) мл")
                            }
                        }
                        .font(.caption2)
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

struct EcgWaveformView: View {
    let samples: [Double]

    var body: some View {
        GeometryReader { geo in
            let sorted = samples.sorted()
            let p2Idx = max(Int(Double(sorted.count - 1) * 0.02), 0)
            let p98Idx = min(Int(Double(sorted.count - 1) * 0.98), max(sorted.count - 1, 0))
            let minVal = sorted.isEmpty ? -1 : sorted[p2Idx]
            let maxVal = sorted.isEmpty ? 1 : sorted[p98Idx]
            let span = max(maxVal - minVal, 0.0001)

            ZStack {
                // Subtle ECG grid
                Path { grid in
                    let cols = 10
                    let rows = 4
                    for c in 1..<cols {
                        let x = geo.size.width * CGFloat(c) / CGFloat(cols)
                        grid.move(to: CGPoint(x: x, y: 0))
                        grid.addLine(to: CGPoint(x: x, y: geo.size.height))
                    }
                    for r in 1..<rows {
                        let y = geo.size.height * CGFloat(r) / CGFloat(rows)
                        grid.move(to: CGPoint(x: 0, y: y))
                        grid.addLine(to: CGPoint(x: geo.size.width, y: y))
                    }
                }
                .stroke(Color.red.opacity(0.14), lineWidth: 0.5)

                Path { path in
                    for (index, value) in samples.enumerated() {
                        let x = geo.size.width * CGFloat(index) / CGFloat(max(samples.count - 1, 1))
                        let clamped = min(max(value, minVal), maxVal)
                        let normY = (clamped - minVal) / span
                        let y = geo.size.height * (1.0 - CGFloat(normY) * 0.82 - 0.09)
                        if index == 0 {
                            path.move(to: CGPoint(x: x, y: y))
                        } else {
                            path.addLine(to: CGPoint(x: x, y: y))
                        }
                    }
                }
                .stroke(Color.red, style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round))
            }
        }
        .padding(8)
    }
}
