import SwiftUI

enum WatchFaceStyle: String, CaseIterable, Identifiable {
    case modular
    case california
    case infograph
    case numericDuo = "numeric_duo"
    case solarGlow = "solar_glow"
    case minimalAnalog = "minimal_analog"
    case chronograph
    case metropolitan
    case activityRings = "activity_rings"
    case dashboardPro = "dashboard_pro"

    var id: String { rawValue }
    var title: String {
        switch self {
        case .modular: return "Modular Ultra"
        case .california: return "California"
        case .infograph: return "Infograph"
        case .numericDuo: return "Numerals Duo"
        case .solarGlow: return "Solar Glow"
        case .minimalAnalog: return "Classic"
        case .chronograph: return "Chronograph"
        case .metropolitan: return "Metropolitan"
        case .activityRings: return "Activity Rings"
        case .dashboardPro: return "Ultra Dash"
        }
    }
}

enum WatchFaceTheme: String, CaseIterable, Identifiable {
    case oledBlack = "oled_black"
    case graphite
    case deepBlue = "deep_blue"
    case warmObsidian = "warm_obsidian"

    var id: String { rawValue }
    var title: String {
        switch self {
        case .oledBlack: return "OLED Black"
        case .graphite: return "Graphite"
        case .deepBlue: return "Deep Blue"
        case .warmObsidian: return "Obsidian"
        }
    }
    var color: Color {
        switch self {
        case .oledBlack: return .black
        case .graphite: return Color(red: 0.06, green: 0.075, blue: 0.10)
        case .deepBlue: return Color(red: 0.035, green: 0.075, blue: 0.15)
        case .warmObsidian: return Color(red: 0.09, green: 0.067, blue: 0.063)
        }
    }
}

enum WatchFaceFont: String, CaseIterable, Identifiable {
    case rounded
    case sans
    case mono
    case serif

    var id: String { rawValue }
    var title: String {
        switch self {
        case .rounded: return "Rounded"
        case .sans: return "Sans"
        case .mono: return "Mono"
        case .serif: return "Serif"
        }
    }
    var design: Font.Design {
        switch self {
        case .rounded: return .rounded
        case .sans: return .default
        case .mono: return .monospaced
        case .serif: return .serif
        }
    }
}

enum WatchFaceSlot: String, CaseIterable, Identifiable {
    case date
    case steps
    case hr
    case watchBat = "watch_bat"
    case iphoneBat = "iphone_bat"
    case energy
    case water
    case sleep
    case weather
    case none

    var id: String { rawValue }
    var title: String {
        switch self {
        case .date: return "Дата"
        case .steps: return "Шаги"
        case .hr: return "Пульс"
        case .watchBat: return "Батарея часов"
        case .iphoneBat: return "Батарея iPhone"
        case .energy: return "Готовность"
        case .water: return "Вода"
        case .sleep: return "Сон"
        case .weather: return "Погода"
        case .none: return "Пусто"
        }
    }
}

struct WatchFaceConfig: Codable, Equatable {
    var style: String = WatchFaceStyle.modular.rawValue
    var theme: String = WatchFaceTheme.oledBlack.rawValue
    var accentHex: String = "#38BDF8"
    var font: String = WatchFaceFont.rounded.rawValue
    var timeScale: Double = 1.0
    var showSeconds: Bool = true
    var use24Hour: Bool = true
    var topSlot: String = WatchFaceSlot.date.rawValue
    var leftSlot: String = WatchFaceSlot.steps.rawValue
    var rightSlot: String = WatchFaceSlot.hr.rawValue
    var updatedAtMs: Int64 = 0
}

extension BluetoothBridgeManager {
    private static let watchFaceConfigKey = "bridge_watchface_config_v1"

    func loadWatchFaceConfig() {
        guard let data = UserDefaults.standard.data(forKey: Self.watchFaceConfigKey),
              let decoded = try? JSONDecoder().decode(WatchFaceConfig.self, from: data) else {
            return
        }
        watchFaceConfig = decoded
    }

    func saveAndSendWatchFaceConfig(_ config: WatchFaceConfig) {
        var updated = config
        updated.updatedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        watchFaceConfig = updated
        if let data = try? JSONEncoder().encode(updated) {
            UserDefaults.standard.set(data, forKey: Self.watchFaceConfigKey)
        }
        sendWatchFaceConfigToWatch()
    }

    func sendWatchFaceConfigToWatch() {
        guard let data = try? JSONEncoder().encode(watchFaceConfig) else { return }
        sendFrame(type: .watchFaceConfig, payload: data)
    }
}

struct WatchFaceStudioView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @Environment(\.dismiss) private var dismiss

    @State private var draft: WatchFaceConfig
    @State private var appliedBanner = false

    private let accentPalette = [
        "#38BDF8", "#34D399", "#FB7185", "#FBBF24",
        "#A78BFA", "#F8FAFC", "#A3E635", "#FB923C"
    ]

    init(bridge: BluetoothBridgeManager) {
        self.bridge = bridge
        _draft = State(initialValue: bridge.watchFaceConfig)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    previewSection
                    styleGallerySection
                    colorsAndThemeSection
                    typographySection
                    slotsSection
                    applyButtonSection
                }
                .padding(16)
            }
            .navigationTitle("Конструктор циферблатов")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Готово") { dismiss() }
                }
            }
        }
    }

    private static let time24SecFmt: DateFormatter = {
        let df = DateFormatter(); df.dateFormat = "HH:mm:ss"; return df
    }()
    private static let time24Fmt: DateFormatter = {
        let df = DateFormatter(); df.dateFormat = "HH:mm"; return df
    }()
    private static let time12SecFmt: DateFormatter = {
        let df = DateFormatter(); df.dateFormat = "h:mm:ss"; return df
    }()
    private static let time12Fmt: DateFormatter = {
        let df = DateFormatter(); df.dateFormat = "h:mm"; return df
    }()
    private static let ruDateFmt: DateFormatter = {
        let df = DateFormatter(); df.locale = Locale(identifier: "ru_RU"); df.dateFormat = "EEE, d MMM"; return df
    }()

    private var previewSection: some View {
        VStack(spacing: 10) {
            let interval: TimeInterval = (draft.showSeconds && draft.style != WatchFaceStyle.numericDuo.rawValue) ? 1 : 60
            TimelineView(.periodic(from: .now, by: interval)) { ctx in
                watchDialPreview(date: ctx.date)
            }
            Text("На часах выберите циферблат Bridge Studio. Тема, цвет и кольца применяются сразу; макет (Modular / Numerals Duo / Аналоговый) переключается на часах: долгий тап → Настроить.")
                .font(.caption2)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .padding(.vertical, 6)
    }

    @ViewBuilder
    private func watchDialPreview(date: Date) -> some View {
        let theme = WatchFaceTheme(rawValue: draft.theme) ?? .oledBlack
        let accent = colorFromHex(draft.accentHex)
        let fontDesign = (WatchFaceFont(rawValue: draft.font) ?? .rounded).design
        let style = WatchFaceStyle(rawValue: draft.style) ?? .modular

        ZStack {
            Circle()
                .fill(Color(white: 0.14))
                .frame(width: 224, height: 224)
                .shadow(color: .black.opacity(0.45), radius: 14, y: 6)

            Circle()
                .fill(theme.color)
                .frame(width: 204, height: 204)

            Group {
                switch style {
                case .modular:
                    modularPreview(date: date, accent: accent, design: fontDesign)
                case .infograph:
                    infographPreview(date: date, accent: accent, design: fontDesign)
                case .numericDuo:
                    numericDuoPreview(date: date, accent: accent, design: fontDesign)
                case .solarGlow:
                    solarGlowPreview(date: date, accent: accent, design: fontDesign)
                case .california:
                    analogPreview(date: date, accent: accent, design: fontDesign, california: true)
                case .minimalAnalog, .chronograph, .metropolitan:
                    analogPreview(date: date, accent: accent, design: fontDesign, california: false)
                case .activityRings:
                    activityRingsPreview(date: date, accent: accent, design: fontDesign)
                case .dashboardPro:
                    modularPreview(date: date, accent: accent, design: fontDesign)
                }
            }
            .frame(width: 204, height: 204)
            .clipShape(Circle())
        }
    }

    private func activityRingsPreview(date: Date, accent: Color, design: Font.Design) -> some View {
        ZStack {
            Circle().stroke(Color.pink.opacity(0.85), lineWidth: 6).padding(12)
            Circle().stroke(Color.green.opacity(0.85), lineWidth: 6).padding(22)
            Circle().stroke(Color.cyan.opacity(0.85), lineWidth: 6).padding(32)
            VStack(spacing: 4) {
                Text(slotText(draft.topSlot, date: date))
                    .font(.system(size: 10, weight: .medium, design: design))
                    .foregroundStyle(.white.opacity(0.8))
                Text(formattedTime(date: date))
                    .font(.system(size: 28 * draft.timeScale, weight: .bold, design: design))
                    .foregroundStyle(.white)
            }
        }
    }

    private func modularPreview(date: Date, accent: Color, design: Font.Design) -> some View {
        ZStack {
            Circle().stroke(accent.opacity(0.28), lineWidth: 3).padding(8)
            VStack(spacing: 8) {
                slotPill(slotText(draft.topSlot, date: date), accent: accent, design: design)
                Text(formattedTime(date: date))
                    .font(.system(size: 34 * draft.timeScale, weight: .bold, design: design))
                    .foregroundStyle(.white)
                    .minimumScaleFactor(0.6)
                    .lineLimit(1)
                HStack(spacing: 8) {
                    slotPill(slotText(draft.leftSlot, date: date), accent: accent, design: design)
                    slotPill(slotText(draft.rightSlot, date: date), accent: accent, design: design)
                }
            }
            .padding(16)
        }
    }

    private func infographPreview(date: Date, accent: Color, design: Font.Design) -> some View {
        ZStack {
            Circle()
                .trim(from: 0.15, to: 0.85)
                .stroke(Color.white.opacity(0.15), style: StrokeStyle(lineWidth: 5, lineCap: .round))
                .rotationEffect(.degrees(90))
                .padding(12)
            Circle()
                .trim(from: 0.15, to: 0.65)
                .stroke(accent, style: StrokeStyle(lineWidth: 5, lineCap: .round))
                .rotationEffect(.degrees(90))
                .padding(12)
            VStack(spacing: 8) {
                Text(slotText(draft.topSlot, date: date))
                    .font(.system(size: 11, weight: .semibold, design: design))
                    .foregroundStyle(accent)
                Text(formattedTime(date: date))
                    .font(.system(size: 32 * draft.timeScale, weight: .bold, design: design))
                    .foregroundStyle(.white)
                Text("\(slotText(draft.leftSlot, date: date)) • \(slotText(draft.rightSlot, date: date))")
                    .font(.system(size: 10, weight: .medium, design: design))
                    .foregroundStyle(.white.opacity(0.8))
            }
        }
    }

    private func numericDuoPreview(date: Date, accent: Color, design: Font.Design) -> some View {
        let comps = Calendar.current.dateComponents([.hour, .minute], from: date)
        let rawHour = comps.hour ?? 12
        let h = draft.use24Hour ? rawHour : ((rawHour + 11) % 12) + 1
        let m = comps.minute ?? 0
        return VStack(spacing: -8) {
            Text(slotText(draft.topSlot, date: date))
                .font(.system(size: 10, weight: .medium, design: design))
                .foregroundStyle(.white.opacity(0.75))
                .padding(.bottom, 4)
            Text(String(format: "%02d", h))
                .font(.system(size: 54 * draft.timeScale, weight: .heavy, design: design))
                .foregroundStyle(.white)
            Text(String(format: "%02d", m))
                .font(.system(size: 54 * draft.timeScale, weight: .heavy, design: design))
                .foregroundStyle(accent)
        }
    }

    private func solarGlowPreview(date: Date, accent: Color, design: Font.Design) -> some View {
        ZStack {
            RadialGradient(
                colors: [accent.opacity(0.5), .clear],
                center: .init(x: 0.5, y: 0.65),
                startRadius: 4,
                endRadius: 96
            )
            VStack(spacing: 10) {
                Text(slotText(draft.topSlot, date: date))
                    .font(.system(size: 11, weight: .medium, design: design))
                    .foregroundStyle(.white.opacity(0.85))
                Text(formattedTime(date: date))
                    .font(.system(size: 36 * draft.timeScale, weight: .bold, design: design))
                    .foregroundStyle(.white)
                Text("\(slotText(draft.leftSlot, date: date))   \(slotText(draft.rightSlot, date: date))")
                    .font(.system(size: 11, weight: .medium, design: design))
                    .foregroundStyle(.white.opacity(0.85))
            }
        }
    }

    private func analogPreview(date: Date, accent: Color, design: Font.Design, california: Bool) -> some View {
        let comps = Calendar.current.dateComponents([.hour, .minute, .second], from: date)
        let sec = Double(comps.second ?? 0)
        let min = Double(comps.minute ?? 0) + sec / 60.0
        let hour = Double((comps.hour ?? 0) % 12) + min / 60.0
        let labels = ["12", "I", "II", "3", "IV", "V", "6", "VII", "VIII", "9", "X", "XI"]

        return ZStack {
            ForEach(0..<12, id: \.self) { i in
                let angle = Angle.degrees(Double(i) * 30.0)
                if california {
                    Text(labels[i])
                        .font(.system(size: 12, weight: .bold, design: design))
                        .foregroundStyle(.white)
                        .offset(y: -80)
                        .rotationEffect(angle)
                } else {
                    Capsule()
                        .fill(Color.white.opacity(i % 3 == 0 ? 0.85 : 0.4))
                        .frame(width: i % 3 == 0 ? 3 : 1.5, height: i % 3 == 0 ? 12 : 7)
                        .offset(y: -86)
                        .rotationEffect(angle)
                }
            }
            VStack {
                Text(slotText(draft.topSlot, date: date))
                    .font(.system(size: 10, weight: .medium, design: design))
                    .foregroundStyle(.white.opacity(0.75))
                Spacer()
                Text("\(slotText(draft.leftSlot, date: date)) • \(slotText(draft.rightSlot, date: date))")
                    .font(.system(size: 10, weight: .medium, design: design))
                    .foregroundStyle(.white.opacity(0.75))
            }
            .padding(.vertical, 36)

            Capsule()
                .fill(.white)
                .frame(width: 4, height: 48)
                .offset(y: -24)
                .rotationEffect(.degrees(hour * 30.0))

            Capsule()
                .fill(.white)
                .frame(width: 2.5, height: 68)
                .offset(y: -34)
                .rotationEffect(.degrees(min * 6.0))

            if draft.showSeconds {
                Capsule()
                    .fill(accent)
                    .frame(width: 1.5, height: 76)
                    .offset(y: -38)
                    .rotationEffect(.degrees(sec * 6.0))
            }
            Circle().fill(accent).frame(width: 8, height: 8)
        }
    }

    private func slotPill(_ text: String, accent: Color, design: Font.Design) -> some View {
        Group {
            if !text.isEmpty {
                Text(text)
                    .font(.system(size: 10, weight: .semibold, design: design))
                    .foregroundStyle(accent)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(Color.white.opacity(0.12), in: Capsule())
            }
        }
    }

    private var styleGallerySection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Стиль циферблата")
                .font(.headline)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(WatchFaceStyle.allCases) { style in
                        let selected = draft.style == style.rawValue
                        Button {
                            draft.style = style.rawValue
                        } label: {
                            VStack(spacing: 6) {
                                Circle()
                                    .fill(selected ? colorFromHex(draft.accentHex).opacity(0.25) : Color.white.opacity(0.06))
                                    .frame(width: 44, height: 44)
                                    .overlay {
                                        Circle()
                                            .strokeBorder(selected ? colorFromHex(draft.accentHex) : Color.white.opacity(0.2), lineWidth: selected ? 2 : 1)
                                    }
                                    .overlay {
                                        Image(systemName: style == .california || style == .minimalAnalog ? "clock" : "applewatch.watchface")
                                            .foregroundStyle(selected ? colorFromHex(draft.accentHex) : .primary)
                                    }
                                Text(style.title)
                                    .font(.caption2.weight(selected ? .bold : .medium))
                                    .foregroundStyle(selected ? .primary : .secondary)
                            }
                            .frame(width: 82)
                            .padding(.vertical, 8)
                            .liquidGlass(cornerRadius: 16)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var colorsAndThemeSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Тема и акцент")
                .font(.headline)

            Picker("Тема", selection: $draft.theme) {
                ForEach(WatchFaceTheme.allCases) { theme in
                    Text(theme.title).tag(theme.rawValue)
                }
            }
            .pickerStyle(.segmented)

            HStack(spacing: 12) {
                ForEach(accentPalette, id: \.self) { hex in
                    let selected = draft.accentHex.uppercased() == hex.uppercased()
                    Button {
                        draft.accentHex = hex
                    } label: {
                        Circle()
                            .fill(colorFromHex(hex))
                            .frame(width: 28, height: 28)
                            .overlay {
                                if selected {
                                    Circle().strokeBorder(.white, lineWidth: 2.5)
                                }
                            }
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(16)
        .liquidGlass(cornerRadius: 20)
    }

    private var typographySection: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Шрифт и размер")
                .font(.headline)

            Picker("Шрифт", selection: $draft.font) {
                ForEach(WatchFaceFont.allCases) { f in
                    Text(f.title).tag(f.rawValue)
                }
            }
            .pickerStyle(.segmented)

            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Размер времени")
                        .font(.subheadline)
                    Spacer()
                    Text("\(Int(draft.timeScale * 100))%")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
                Slider(value: $draft.timeScale, in: 0.8...1.3, step: 0.05)
            }

            Toggle("Показывать секунды", isOn: $draft.showSeconds)
            Toggle("24-часовой формат", isOn: $draft.use24Hour)
        }
        .padding(16)
        .liquidGlass(cornerRadius: 20)
    }

    private var slotsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Информационные слоты")
                .font(.headline)

            slotPicker(title: "Верхний слот", selection: $draft.topSlot)
            slotPicker(title: "Левый слот", selection: $draft.leftSlot)
            slotPicker(title: "Правый слот", selection: $draft.rightSlot)
        }
        .padding(16)
        .liquidGlass(cornerRadius: 20)
    }

    private func slotPicker(title: String, selection: Binding<String>) -> some View {
        HStack {
            Text(title).font(.subheadline)
            Spacer()
            Picker(title, selection: selection) {
                ForEach(WatchFaceSlot.allCases) { slot in
                    Text(slot.title).tag(slot.rawValue)
                }
            }
            .pickerStyle(.menu)
        }
    }

    private var applyButtonSection: some View {
        VStack(spacing: 8) {
            Button {
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                bridge.saveAndSendWatchFaceConfig(draft)
                appliedBanner = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) {
                    appliedBanner = false
                }
            } label: {
                Label("Применить на часы", systemImage: "applewatch.and.arrow.forward")
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
            }
            .buttonStyle(.borderedProminent)
            .tint(colorFromHex(draft.accentHex))

            if appliedBanner {
                Text("Отправлено на Galaxy Watch 7")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.green)
            }
        }
    }

    private func formattedTime(date: Date) -> String {
        let df = draft.use24Hour
            ? (draft.showSeconds ? Self.time24SecFmt : Self.time24Fmt)
            : (draft.showSeconds ? Self.time12SecFmt : Self.time12Fmt)
        return df.string(from: date)
    }

    private func slotText(_ raw: String, date: Date) -> String {
        switch WatchFaceSlot(rawValue: raw) ?? .none {
        case .date:
            return Self.ruDateFmt.string(from: date)
        case .steps:
            return "\(bridge.healthKit.todaySummary.totalSteps) ш"
        case .hr:
            let hr = bridge.healthKit.extended.latestHeartRate
            return hr > 0 ? "♥ \(hr)" : "♥ —"
        case .watchBat:
            return bridge.watchBatteryPercent >= 0 ? "⌚ \(bridge.watchBatteryPercent)%" : "⌚ —"
        case .iphoneBat:
            let pct = Int(UIDevice.current.batteryLevel * 100)
            return pct >= 0 ? "📱 \(pct)%" : "📱 —"
        case .energy:
            return "⚡ \(bridge.healthKit.analytics.energyScore)"
        case .water:
            return "💧 \(bridge.healthKit.todayWaterMl)м"
        case .sleep:
            let mins = bridge.healthKit.extended.sleepMinutes
            return mins > 0 ? "🌙 \(mins / 60)ч\(mins % 60)м" : "🌙 —"
        case .weather:
            return "☀ —"
        case .none:
            return ""
        }
    }

    private func colorFromHex(_ hex: String) -> Color {
        let clean = hex.trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
        var int: UInt64 = 0
        Scanner(string: clean).scanHexInt64(&int)
        let r = Double((int >> 16) & 0xFF) / 255.0
        let g = Double((int >> 8) & 0xFF) / 255.0
        let b = Double(int & 0xFF) / 255.0
        return Color(red: r, green: g, blue: b)
    }
}
