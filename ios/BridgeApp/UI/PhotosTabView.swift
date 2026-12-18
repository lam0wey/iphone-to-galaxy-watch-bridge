import Photos
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

struct PhotosTabView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @State private var selectedPhotoItems: [PhotosPickerItem] = []
    @State private var showFilesImporter = false
    @State private var useWifiTurbo = false
    @State private var exportStatusText: String = ""

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    transportCard
                    pickerCard
                    if !bridge.photoTransferStatus.isEmpty {
                        progressCard
                    }
                    if !bridge.sentPhotosHistory.isEmpty {
                        historyCard
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 96)
            }
            .scrollContentBackground(.hidden)
            .navigationTitle("Фото")
        }
    }

    private var transportCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Офлайн-передача оригиналов")
                    .font(.headline)
                Spacer()
                if bridge.watchFreeStorageMb >= 0 {
                    Text("\(bridge.watchFreeStorageMb) МБ своб.")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                }
            }

            Picker("Транспорт", selection: $useWifiTurbo) {
                Text("Bluetooth (L2CAP)").tag(false)
                Text("Wi-Fi Турбо (Hotspot)").tag(true)
            }
            .pickerStyle(.segmented)

            Text(
                useWifiTurbo
                    ? "Включите «Режим модема» на iPhone (интернет не нужен). Оригиналы сохраняются в стандартную Галерею часов со скоростью 5–20 МБ/с."
                    : "Прямая передача байт-в-байт по Bluetooth L2CAP без интернета. Фото сохраняются в Bridge и в стандартную Галерею Galaxy Watch 7."
            )
            .font(.caption)
            .foregroundStyle(.secondary)
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var pickerCard: some View {
        VStack(spacing: 12) {
            PhotosPicker(
                selection: $selectedPhotoItems,
                matching: .images,
                photoLibrary: .shared()
            ) {
                HStack {
                    Image(systemName: "photo.on.rectangle.angled")
                        .font(.title3)
                    Text("Выбрать оригиналы фото")
                        .font(.headline)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 14)
                .foregroundStyle(.white)
                .background(
                    bridge.l2capReady ? Color.blue.opacity(0.85) : Color.gray.opacity(0.6),
                    in: RoundedRectangle(cornerRadius: 16, style: .continuous)
                )
                .overlay {
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .strokeBorder(Color.white.opacity(0.35), lineWidth: 0.8)
                }
            }
            .disabled(!bridge.l2capReady)
            .onChange(of: selectedPhotoItems) { newItems in
                guard !newItems.isEmpty else { return }
                Task {
                    if PHPhotoLibrary.authorizationStatus(for: .readWrite) == .notDetermined {
                        _ = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
                    }
                    var prepared: [PreparedOriginalPhoto] = []
                    let total = newItems.count
                    for (idx, item) in newItems.enumerated() {
                        exportStatusText = "Подготовка \(idx + 1) из \(total)..."
                        if let p = try? await PhotoExportHelper.exportOriginal(from: item, index: idx) {
                            prepared.append(p)
                        }
                    }
                    exportStatusText = ""
                    prepared.sort {
                        $0.fileName.localizedStandardCompare($1.fileName) == .orderedAscending
                    }
                    if !prepared.isEmpty {
                        bridge.sendPhotosLossless(prepared, useWifiTurbo: useWifiTurbo)
                    }
                    selectedPhotoItems = []
                }
            }

            Button {
                showFilesImporter = true
            } label: {
                HStack {
                    Image(systemName: "folder.badge.plus")
                        .font(.title3)
                    Text("Выбрать из «Файлов»")
                        .font(.headline)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 14)
                .foregroundStyle(.white)
                .background(
                    bridge.l2capReady ? Color.blue.opacity(0.32) : Color.gray.opacity(0.35),
                    in: RoundedRectangle(cornerRadius: 16, style: .continuous)
                )
                .overlay {
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .strokeBorder(Color.white.opacity(0.28), lineWidth: 0.8)
                }
            }
            .disabled(!bridge.l2capReady)
            .fileImporter(
                isPresented: $showFilesImporter,
                allowedContentTypes: [.image],
                allowsMultipleSelection: true
            ) { result in
                switch result {
                case .success(let urls):
                    guard !urls.isEmpty else { return }
                    Task { @MainActor in
                        var prepared: [PreparedOriginalPhoto] = []
                        let total = urls.count
                        for (idx, url) in urls.enumerated() {
                            exportStatusText = "Подготовка \(idx + 1) из \(total)..."
                            if let p = try? await PhotoExportHelper.exportOriginal(from: url, index: idx) {
                                prepared.append(p)
                            }
                        }
                        exportStatusText = ""
                        prepared.sort {
                            $0.fileName.localizedStandardCompare($1.fileName) == .orderedAscending
                        }
                        if !prepared.isEmpty {
                            bridge.sendPhotosLossless(prepared, useWifiTurbo: useWifiTurbo)
                        }
                    }
                case .failure(let err):
                    exportStatusText = "Ошибка: \(err.localizedDescription)"
                }
            }

            if !exportStatusText.isEmpty {
                Text(exportStatusText)
                    .font(.caption)
                    .foregroundStyle(.blue)
            }

            if !bridge.l2capReady {
                Text("Подключитесь к Galaxy Watch 7 для отправки фото")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var progressCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Image(systemName: bridge.photoTransferProgress >= 1.0 ? "checkmark.seal.fill" : "arrow.up.circle.fill")
                    .foregroundStyle(bridge.photoTransferProgress >= 1.0 ? .green : .blue)
                Text(bridge.photoTransferStatus)
                    .font(.subheadline.weight(.medium))
                Spacer()
                Text("\(Int(bridge.photoTransferProgress * 100))%")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            ProgressView(value: bridge.photoTransferProgress)
                .tint(bridge.photoTransferProgress >= 1.0 ? .green : .blue)
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }

    private var historyCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("История отправки")
                .font(.headline)

            ForEach(bridge.sentPhotosHistory) { item in
                Divider().overlay(Color.white.opacity(0.12))
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.fileName)
                            .font(.subheadline.weight(.medium))
                        let mb = Double(item.sizeBytes) / (1024.0 * 1024.0)
                        Text(String(format: "%.2f МБ", mb))
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Image(systemName: item.verified ? "checkmark.seal.fill" : "clock")
                        .foregroundStyle(item.verified ? .green : .secondary)
                }
            }
        }
        .padding(18)
        .liquidGlass(cornerRadius: 24)
    }
}
