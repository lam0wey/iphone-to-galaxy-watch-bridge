import SwiftUI

struct BridgeDiagnosticsView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @Environment(\.dismiss) private var dismiss
    @State private var exportURL: URL?
    @State private var showShare = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    statusSummaryCard
                    actionsCard
                    logsCard
                }
                .padding(16)
            }
            .navigationTitle("Состояние моста")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Готово") { dismiss() }
                }
            }
            .sheet(isPresented: $showShare) {
                if let url = exportURL {
                    DiagnosticShareSheet(items: [url])
                }
            }
            .onAppear {
                bridge.refreshRssi()
            }
        }
    }

    private var statusSummaryCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("Каналы и протокол", systemImage: "antenna.radiowaves.left.and.right")
                    .font(.headline)
                Spacer()
                Text("v\(BridgePacketType.protocolVersion) ↔ v\(bridge.watchProtocolVersion)")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.secondary)
            }

            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                statusBadge("GATT", ok: bridge.status == .connected)
                statusBadge("L2CAP", ok: bridge.l2capReady)
                statusBadge("ANCS", ok: bridge.watchAncsReady)
                statusBadge("AMS", ok: bridge.watchAmsReady)
            }

            Divider().overlay(Color.white.opacity(0.1))

            HStack {
                Text("RSSI: \(bridge.watchRssiDbm != 0 ? "\(bridge.watchRssiDbm) dBm" : "—")")
                Spacer()
                Text("Переподкл.: \(bridge.reconnectCount)")
            }
            .font(.caption.monospacedDigit())
            .foregroundStyle(.secondary)

            if let started = bridge.sessionStartedAt {
                Text("Аптайм сессии: \(started, style: .relative)")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            if !bridge.lastErrorText.isEmpty {
                Text("Последняя ошибка: \(bridge.lastErrorText)")
                    .font(.caption)
                    .foregroundStyle(.orange)
            }
        }
        .padding(16)
        .liquidGlass(cornerRadius: 20)
    }

    private var actionsCard: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                Button {
                    bridge.softReconnect()
                } label: {
                    Label("Мягкий реконнект", systemImage: "arrow.triangle.2.circlepath")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.borderedProminent)

                Button {
                    bridge.refreshRssi()
                } label: {
                    Label("RSSI", systemImage: "wifi")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.bordered)
            }

            Button {
                let header = "Bridge Personal Diagnostics | iOS v\(BridgePacketType.protocolVersion) | Watch v\(bridge.watchProtocolVersion) | RSSI=\(bridge.watchRssiDbm) | Reconnects=\(bridge.reconnectCount)"
                if let url = bridge.logBuffer.exportSanitizedReport(header: header) {
                    exportURL = url
                    showShare = true
                }
            } label: {
                Label("Экспорт логов (без личных данных)", systemImage: "square.and.arrow.up")
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
            }
            .buttonStyle(.bordered)
        }
        .padding(16)
        .liquidGlass(cornerRadius: 20)
    }

    private var logsCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Последние события")
                .font(.headline)
            ForEach(bridge.logs.prefix(25), id: \.self) { line in
                Text(line)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .padding(16)
        .liquidGlass(cornerRadius: 20)
    }

    private func statusBadge(_ title: String, ok: Bool) -> some View {
        HStack {
            Circle()
                .fill(ok ? Color.green : Color.orange)
                .frame(width: 8, height: 8)
            Text(title)
                .font(.subheadline.weight(.semibold))
            Spacer()
            Text(ok ? "OK" : "Нет")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .padding(10)
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 12))
    }
}

private struct DiagnosticShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
