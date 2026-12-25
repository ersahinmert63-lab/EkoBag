import Foundation
import Darwin

enum EkoPorts {
    static let discoveryUDP: UInt16 = 48200
    static let controlTCP: UInt16 = 48201
    static let videoTCP: UInt16 = 48202
    static let phoneStreamTCP: UInt16 = 48203
}

enum FrameType: UInt8 {
    case hello = 0x01
    case clipboard = 0x02
    case notification = 0x03
    case openURL = 0x04
    case fileStart = 0x05
    case fileChunk = 0x06
    case fileEnd = 0x07
    case batteryStatus = 0x08
    case displayCmd = 0x09

    case videoConfig = 0x10
    case videoKeyframe = 0x11
    case videoDelta = 0x12
    case videoMeta = 0x13
    case touchInput = 0x20
}

struct DiscoveryBeacon: Codable, Sendable {
    var id: String
    var name: String
    var platform: String
    var controlPort: Int
    var videoPort: Int
    var phoneStreamPort: Int
    var battery: Int
    var charging: Bool
}

struct PeerInfo: Identifiable, Hashable, Sendable {
    var id: String
    var name: String
    var platform: String
    var ipAddress: String
    var controlPort: Int
    var videoPort: Int
    var phoneStreamPort: Int
    var battery: Int
    var charging: Bool
    var lastSeen: Date
    var isConnected: Bool = false

    var platformLabelTr: String {
        switch platform {
        case "pad": return "Tablet"
        case "phone": return "Telefon"
        case "mac": return "Mac"
        default: return "Cihaz"
        }
    }
}

struct ClipboardPacket: Codable, Identifiable, Sendable {
    var id: String { "\(timestampMs)-\(text.prefix(16))" }
    var senderId: String
    var senderName: String
    var text: String
    var timestampMs: Int64
}

struct NotificationPacket: Codable, Identifiable, Sendable {
    var id: String { "\(timestampMs)-\(appName)-\(title)" }
    var senderId: String
    var senderName: String
    var appName: String
    var title: String
    var body: String
    var timestampMs: Int64
}

struct OpenURLPacket: Codable, Sendable {
    var senderId: String
    var url: String
}

struct FileStartPacket: Codable, Sendable {
    var id: String
    var name: String
    var size: Int64
    var mime: String
    var senderId: String
    var senderName: String
}

struct FileEndPacket: Codable, Sendable {
    var id: String
    var status: String
}

struct BatteryPacket: Codable, Sendable {
    var senderId: String
    var battery: Int
    var charging: Bool
}

struct DisplayCmdPacket: Codable, Sendable {
    var action: String // start | stop | mirror | virtual | position
    var mode: String?  // virtual | mirror
    var width: Int?
    var height: Int?
    var fps: Int?
    var bitrateMbps: Int?
    var hiDPI: Bool?
    var position: String? // left | right | top | bottom
}

struct VideoMetaPacket: Codable, Sendable {
    var width: Int
    var height: Int
    var fps: Int
    var mode: String
}

struct TouchInputPacket: Codable, Sendable {
    var kind: String // down | move | up | rightClick | scroll | text | keyframe
    var nx: Double?
    var ny: Double?
    var dx: Double?
    var dy: Double?
    var text: String?
}

struct TransferRecord: Identifiable, Sendable {
    var id: String
    var fileName: String
    var peerName: String
    var totalBytes: Int64
    var doneBytes: Int64
    var incoming: Bool
    var localPath: String?
    var isCompleted: Bool
    var error: String?

    var progress: Double {
        guard totalBytes > 0 else { return isCompleted ? 1.0 : 0.0 }
        return min(1.0, max(0.0, Double(doneBytes) / Double(totalBytes)))
    }
}

enum SocketIO {
    static func writeAll(fd: Int32, data: Data) -> Bool {
        data.withUnsafeBytes { rawBuf -> Bool in
            guard let base = rawBuf.baseAddress else { return true }
            var sent = 0
            let total = rawBuf.count
            while sent < total {
                let n = Darwin.send(fd, base.advanced(by: sent), total - sent, 0)
                if n <= 0 {
                    if n < 0 && errno == EINTR { continue }
                    return false
                }
                sent += n
            }
            return true
        }
    }

    static func readExact(fd: Int32, count: Int) -> Data? {
        var buffer = Data(count: count)
        let ok = buffer.withUnsafeMutableBytes { rawBuf -> Bool in
            guard let base = rawBuf.baseAddress else { return false }
            var recvd = 0
            while recvd < count {
                let n = Darwin.recv(fd, base.advanced(by: recvd), count - recvd, 0)
                if n <= 0 {
                    if n < 0 && errno == EINTR { continue }
                    return false
                }
                recvd += n
            }
            return true
        }
        return ok ? buffer : nil
    }

    static func makeFrame(type: FrameType, payload: Data) -> Data {
        var lengthBE = UInt32(1 + payload.count).bigEndian
        var data = Data(capacity: 5 + payload.count)
        withUnsafeBytes(of: &lengthBE) { data.append(contentsOf: $0) }
        data.append(type.rawValue)
        data.append(payload)
        return data
    }

    static func makeVideoFrame(type: FrameType, ptsUs: Int64, payload: Data) -> Data {
        var lengthBE = UInt32(1 + 8 + payload.count).bigEndian
        var ptsBE = ptsUs.bigEndian
        var data = Data(capacity: 13 + payload.count)
        withUnsafeBytes(of: &lengthBE) { data.append(contentsOf: $0) }
        data.append(type.rawValue)
        withUnsafeBytes(of: &ptsBE) { data.append(contentsOf: $0) }
        data.append(payload)
        return data
    }

    static func readFrame(fd: Int32) -> (UInt8, Data)? {
        guard let lenData = readExact(fd: fd, count: 4) else { return nil }
        let length = lenData.withUnsafeBytes { $0.load(as: UInt32.self).bigEndian }
        guard length >= 1, length <= 32 * 1024 * 1024 else { return nil }
        guard let body = readExact(fd: fd, count: Int(length)) else { return nil }
        let typeByte = body[body.startIndex]
        let payload = body.dropFirst()
        return (typeByte, Data(payload))
    }

    static func localIPv4Addresses() -> [String] {
        var results: [String] = []
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return results }
        defer { freeifaddrs(first) }
        var ptr: UnsafeMutablePointer<ifaddrs>? = first
        while let current = ptr {
            let addr = current.pointee.ifa_addr
            if addr != nil, addr!.pointee.sa_family == UInt8(AF_INET) {
                let name = String(cString: current.pointee.ifa_name)
                if name != "lo0" {
                    var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
                    getnameinfo(addr, socklen_t(addr!.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST)
                    let ip = String(cString: host)
                    if !ip.isEmpty && !results.contains(ip) {
                        results.append(ip)
                    }
                }
            }
            ptr = current.pointee.ifa_next
        }
        return results
    }

    static func makeTCPServerSocket(port: UInt16) -> Int32 {
        let fd = Darwin.socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else { return -1 }
        var yes: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        setsockopt(fd, SOL_SOCKET, SO_REUSEPORT, &yes, socklen_t(MemoryLayout<Int32>.size))
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = port.bigEndian
        addr.sin_addr = in_addr(s_addr: INADDR_ANY)
        let bindRes = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                Darwin.bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        if bindRes != 0 || Darwin.listen(fd, 8) != 0 {
            Darwin.close(fd)
            return -1
        }
        return fd
    }
}
