import CryptoKit
import Foundation
import Photos
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

struct PreparedOriginalPhoto {
    let transferId: UUID
    let fileName: String
    let mimeType: String
    let fileURL: URL
    let sizeBytes: Int64
    let sha256: String
}

enum PhotoExportHelper {
    /// Extracts the exact, uncompressed original bytes from PhotosPickerItem
    /// (supporting HEIC, JPEG, PNG) without re-encoding, preserving original filename when available.
    static func exportOriginal(from item: PhotosPickerItem, index: Int) async throws -> PreparedOriginalPhoto {
        guard let rawData = try await item.loadTransferable(type: Data.self) else {
            throw NSError(domain: "BridgePhoto", code: 1, userInfo: [NSLocalizedDescriptionKey: "Не удалось прочитать файл"])
        }

        let transferId = UUID()
        let ext = item.supportedContentTypes.first?.preferredFilenameExtension ?? "heic"
        let mime = item.supportedContentTypes.first?.preferredMIMEType ?? "image/heic"

        var resolvedName: String?
        if let localId = item.itemIdentifier {
            let assets = PHAsset.fetchAssets(withLocalIdentifiers: [localId], options: nil)
            if let asset = assets.firstObject {
                let resources = PHAssetResource.assetResources(for: asset)
                resolvedName = resources.first(where: { $0.type == .photo || $0.type == .fullSizePhoto })?.originalFilename
                    ?? resources.first?.originalFilename
            }
        }
        let fileName = resolvedName ?? String(format: "%03d_IMG.%@", index + 1, ext)

        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("\(transferId.uuidString).\(ext)")
        try rawData.write(to: tempURL, options: .atomic)

        let digest = SHA256.hash(data: rawData)
        let shaHex = digest.map { String(format: "%02x", $0) }.joined()

        return PreparedOriginalPhoto(
            transferId: transferId,
            fileName: fileName,
            mimeType: mime,
            fileURL: tempURL,
            sizeBytes: Int64(rawData.count),
            sha256: shaHex
        )
    }

    static func exportOriginal(from fileURL: URL, index: Int) async throws -> PreparedOriginalPhoto {
        let accessed = fileURL.startAccessingSecurityScopedResource()
        defer {
            if accessed {
                fileURL.stopAccessingSecurityScopedResource()
            }
        }
        let rawData = try Data(contentsOf: fileURL)
        let transferId = UUID()
        let rawExt = fileURL.pathExtension.lowercased()
        let ext = rawExt.isEmpty ? "jpg" : rawExt
        let mime = UTType(filenameExtension: ext)?.preferredMIMEType ?? "image/jpeg"
        let lastComponent = fileURL.lastPathComponent
        let fileName = lastComponent.isEmpty ? String(format: "%03d_FILE.%@", index + 1, ext) : lastComponent

        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("\(transferId.uuidString).\(ext)")
        try rawData.write(to: tempURL, options: .atomic)

        let digest = SHA256.hash(data: rawData)
        let shaHex = digest.map { String(format: "%02x", $0) }.joined()

        return PreparedOriginalPhoto(
            transferId: transferId,
            fileName: fileName,
            mimeType: mime,
            fileURL: tempURL,
            sizeBytes: Int64(rawData.count),
            sha256: shaHex
        )
    }
}
