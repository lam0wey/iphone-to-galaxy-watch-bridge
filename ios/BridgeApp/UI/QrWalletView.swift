import SwiftUI

struct QrWalletCard: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var title: String
    var codeValue: String
    var format: String // QR, Aztec, PDF417, Code128, EAN13
    var colorHex: String = "#0EA5E9"
}

struct QrWalletView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @Environment(\.dismiss) private var dismiss
    @State private var title = ""
    @State private var codeValue = ""
    @State private var format = "QR"

    private let formats = ["QR", "Aztec", "PDF417", "Code128", "EAN13"]

    var body: some View {
        NavigationStack {
            List {
                Section("Добавить карту / пропуск") {
                    TextField("Название (напр. Спортзал)", text: $title)
                    TextField("Значение кода", text: $codeValue)
                    Picker("Формат", selection: $format) {
                        ForEach(formats, id: \.self) { Text($0).tag($0) }
                    }
                    Button("Добавить и отправить на часы") {
                        let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
                        let cleanCode = codeValue.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !cleanTitle.isEmpty, !cleanCode.isEmpty else { return }
                        bridge.addQrWalletCard(title: cleanTitle, codeValue: cleanCode, format: format)
                        title = ""
                        codeValue = ""
                    }
                    .disabled(title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || codeValue.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                Section("Сохранённые карты (\(bridge.qrWalletCards.count))") {
                    ForEach(bridge.qrWalletCards) { card in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(card.title).font(.subheadline.weight(.semibold))
                            Text("\(card.format) • \(card.codeValue)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .onDelete(perform: bridge.deleteQrWalletCards)
                }
            }
            .navigationTitle("QR-кошелёк")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Готово") { dismiss() }
                }
            }
        }
    }
}
