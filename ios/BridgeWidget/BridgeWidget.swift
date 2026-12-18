import SwiftUI
import WidgetKit

struct BridgeWidgetEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot
}

struct BridgeWidgetProvider: TimelineProvider {
    func placeholder(in context: Context) -> BridgeWidgetEntry {
        BridgeWidgetEntry(date: Date(), snapshot: WidgetSnapshot())
    }

    func getSnapshot(in context: Context, completion: @escaping (BridgeWidgetEntry) -> Void) {
        completion(BridgeWidgetEntry(date: Date(), snapshot: AppGroupStore.loadWidgetSnapshot()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<BridgeWidgetEntry>) -> Void) {
        let entry = BridgeWidgetEntry(date: Date(), snapshot: AppGroupStore.loadWidgetSnapshot())
        let next = Calendar.current.date(byAdding: .minute, value: 15, to: Date()) ?? Date().addingTimeInterval(900)
        completion(Timeline(entries: [entry], policy: .after(next)))
    }
}

private extension View {
    @ViewBuilder
    func widgetBackground() -> some View {
        if #available(iOS 17.0, *) {
            self.containerBackground(.fill.tertiary, for: .widget)
        } else {
            self
        }
    }
}

struct BridgeWidgetEntryView: View {
    var entry: BridgeWidgetProvider.Entry
    @Environment(\.widgetFamily) var family

    var body: some View {
        switch family {
        case .accessoryCircular:
            ZStack {
                AccessoryWidgetBackground()
                VStack(spacing: 1) {
                    Image(systemName: "applewatch")
                        .font(.caption2)
                    Text(entry.snapshot.watchBattery >= 0 ? "\(entry.snapshot.watchBattery)%" : "—")
                        .font(.caption.bold())
                }
            }
        case .accessoryRectangular:
            VStack(alignment: .leading, spacing: 2) {
                Text("GW7 \(entry.snapshot.watchBattery >= 0 ? "\(entry.snapshot.watchBattery)%" : "—") • Готовн. \(entry.snapshot.energyScore)")
                    .font(.caption.bold())
                Text("Шаги \(entry.snapshot.steps) • Вода \(entry.snapshot.waterMl) мл")
                    .font(.caption2)
            }
        default:
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Label(entry.snapshot.isConnected ? "GW7" : "Оффлайн", systemImage: "applewatch")
                        .font(.caption.bold())
                        .foregroundStyle(entry.snapshot.isConnected ? .green : .secondary)
                    Spacer()
                    Text(entry.snapshot.watchBattery >= 0 ? "\(entry.snapshot.watchBattery)%" : "—")
                        .font(.caption.bold())
                }
                HStack(spacing: 12) {
                    VStack(alignment: .leading) {
                        Text("Готовность")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                        Text("\(entry.snapshot.energyScore)")
                            .font(.title2.bold())
                            .foregroundStyle(.green)
                    }
                    VStack(alignment: .leading) {
                        Text("Шаги")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                        Text("\(entry.snapshot.steps)")
                            .font(.subheadline.bold())
                    }
                    VStack(alignment: .leading) {
                        Text("Вода")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                        Text("\(entry.snapshot.waterMl) мл")
                            .font(.subheadline.bold())
                            .foregroundStyle(.cyan)
                    }
                }
            }
            .padding()
            .widgetBackground()
        }
    }
}

@main
struct BridgeWidget: Widget {
    let kind: String = "BridgeWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: BridgeWidgetProvider()) { entry in
            BridgeWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("Bridge Personal")
        .description("Заряд Galaxy Watch 7, готовность, шаги и вода.")
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular, .accessoryRectangular])
    }
}
