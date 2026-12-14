import CryptoKit
import Foundation
import Photos
import PhotosUI
import SwiftUI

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
    /// (supporting HEIC, JPEG, PNG) without re-encoding.
    static func exportOriginal(from item: PhotosPickerItem) async throws -> PreparedOriginalPhoto {
        guard let rawData = try await item.loadTransferable(type: Data.self) else {
            throw NSError(domain: "BridgePhoto", code: 1, userInfo: [NSLocalizedDescriptionKey: "Не удалось прочитать файл"])
        }

        let transferId = UUID()
        let ext = item.supportedContentTypes.first?.preferredFilenameExtension ?? "heic"
        let mime = item.supportedContentTypes.first?.preferredMIMEType ?? "image/heic"
        let fileName = "IMG_\(transferId.uuidString.prefix(8)).\(ext)"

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
