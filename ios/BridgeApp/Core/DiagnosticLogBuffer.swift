import Foundation

struct DiagnosticLogEntry: Identifiable, Codable {
    let id: UUID
    let timestamp: Date
    let level: String
    let category: String
    let message: String
}

/// Thread-safe ring buffer of structured diagnostic logs with PII/OTP sanitization for safe export.
final class DiagnosticLogBuffer {
    private let queue = DispatchQueue(label: "com.bridge.diagnostics.logs")
    private var entries: [DiagnosticLogEntry] = []
    private let maxEntries = 300

    func append(level: String = "INFO", category: String = "BLE", message: String) {
        let sanitized = Self.sanitize(message)
        let entry = DiagnosticLogEntry(
            id: UUID(),
            timestamp: Date(),
            level: level,
            category: category,
            message: sanitized
        )
        queue.async {
            self.entries.append(entry)
            if self.entries.count > self.maxEntries {
                self.entries.removeFirst(self.entries.count - self.maxEntries)
            }
        }
    }

    func snapshot() -> [DiagnosticLogEntry] {
        queue.sync { entries }
    }

    private static let compiledRules: [(NSRegularExpression, String)] = {
        let patterns: [(String, String)] = [
            (#"[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}"#, "[EMAIL]"),
            (#"\+?\d[\d\-\s\(\)]{7,}\d"#, "[PHONE]"),
            (#"\b\d{4,8}\b"#, "[CODE]")
        ]
        return patterns.compactMap { pattern, replacement in
            guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return nil }
            return (regex, replacement)
        }
    }()

    static func sanitize(_ text: String) -> String {
        var result = text
        for (regex, replacement) in compiledRules {
            let range = NSRange(result.startIndex..<result.endIndex, in: result)
            result = regex.stringByReplacingMatches(in: result, options: [], range: range, withTemplate: replacement)
        }
        return result
    }

    func exportSanitizedReport(header: String) -> URL? {
        let items = snapshot()
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd HH:mm:ss"
        var lines = [header, "---"]
        for item in items {
            lines.append("[\(df.string(from: item.timestamp))] [\(item.level)] [\(item.category)] \(item.message)")
        }
        let content = lines.joined(separator: "\n")
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("BridgeDiagnostics_\(Int(Date().timeIntervalSince1970)).txt")
        do {
            try content.write(to: url, atomically: true, encoding: .utf8)
            return url
        } catch {
            return nil
        }
    }
}
