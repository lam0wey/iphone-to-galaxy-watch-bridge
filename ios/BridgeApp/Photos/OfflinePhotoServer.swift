import Foundation
import Network

/// Lightweight local HTTP server (Network.framework) for turbo offline transfer
/// of uncompressed original photos over Personal Hotspot or local Wi-Fi.
final class OfflinePhotoServer {
    private var listener: NWListener?
    private var filesById: [String: URL] = [:]
    private(set) var authToken: String = UUID().uuidString
    private(set) var port: UInt16 = 0

    func start(serving files: [String: URL]) throws -> (url: String, token: String)? {
        stop()
        filesById = Dictionary(uniqueKeysWithValues: files.map { ($0.key.lowercased(), $0.value) })
        authToken = UUID().uuidString

        let params = NWParameters.tcp
        let newListener = try NWListener(using: params, on: .any)
        let semaphore = DispatchSemaphore(value: 0)
        var readyPort: UInt16 = 0

        newListener.stateUpdateHandler = { state in
            if case .ready = state {
                readyPort = newListener.port?.rawValue ?? 0
                semaphore.signal()
            } else if case .failed = state {
                semaphore.signal()
            }
        }

        newListener.newConnectionHandler = { [weak self] conn in
            self?.handleConnection(conn)
        }

        newListener.start(queue: .global(qos: .userInitiated))
        _ = semaphore.wait(timeout: .now() + 3)

        guard readyPort > 0, let ip = Self.localIpAddress() else {
            newListener.cancel()
            return nil
        }

        listener = newListener
        port = readyPort
        return ("http://\(ip):\(readyPort)/files", authToken)
    }

    func stop() {
        listener?.cancel()
        listener = nil
        filesById = [:]
        port = 0
    }

    private func handleConnection(_ conn: NWConnection) {
        conn.start(queue: .global(qos: .userInitiated))
        conn.receive(minimumIncompleteLength: 1, maximumLength: 8192) { [weak self] data, _, _, _ in
            guard let self, let data, let request = String(data: data, encoding: .utf8) else {
                conn.cancel()
                return
            }

            let lines = request.components(separatedBy: "\r\n")
            guard let firstLine = lines.first else {
                conn.cancel()
                return
            }
            let parts = firstLine.split(separator: " ")
            guard parts.count >= 2, parts[0] == "GET" else {
                self.sendStatus(conn, code: "400 Bad Request")
                return
            }

            let authorized = lines.contains {
                $0.lowercased() == "authorization: bearer \(self.authToken.lowercased())"
            }
            guard authorized else {
                self.sendStatus(conn, code: "401 Unauthorized")
                return
            }

            let rawPath = String(parts[1]).split(separator: "?").first.map(String.init) ?? ""
            let id = rawPath.replacingOccurrences(of: "/files/", with: "").lowercased()
            guard let fileURL = self.filesById[id],
                  let fileData = try? Data(contentsOf: fileURL) else {
                self.sendStatus(conn, code: "404 Not Found")
                return
            }

            let header = "HTTP/1.1 200 OK\r\nContent-Length: \(fileData.count)\r\nConnection: close\r\n\r\n"
            var response = Data(header.utf8)
            response.append(fileData)
            conn.send(content: response, completion: .contentProcessed { _ in
                conn.cancel()
            })
        }
    }

    private func sendStatus(_ conn: NWConnection, code: String) {
        let resp = Data("HTTP/1.1 \(code)\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".utf8)
        conn.send(content: resp, completion: .contentProcessed { _ in conn.cancel() })
    }

    /// Finds the local IPv4 address (Personal Hotspot `bridge100` or Wi-Fi `en0`).
    static func localIpAddress() -> String? {
        var address: String?
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let firstAddr = ifaddr else { return nil }
        defer { freeifaddrs(ifaddr) }

        for ptr in sequence(first: firstAddr, next: { $0.pointee.ifa_next }) {
            let interface = ptr.pointee
            let addrFamily = interface.ifa_addr.pointee.sa_family
            guard addrFamily == UInt8(AF_INET) else { continue }
            let name = String(cString: interface.ifa_name)
            if name == "bridge100" || name == "en0" {
                var hostname = [CChar](repeating: 0, count: Int(NI_MAXHOST))
                getnameinfo(
                    interface.ifa_addr,
                    socklen_t(interface.ifa_addr.pointee.sa_len),
                    &hostname,
                    socklen_t(hostname.count),
                    nil,
                    socklen_t(0),
                    NI_NUMERICHOST
                )
                address = String(cString: hostname)
                if name == "bridge100" { break }
            }
        }
        return address
    }
}
