import Foundation
import Darwin
import IOKit.ps

final class DiscoveryService: @unchecked Sendable {
    private let selfId: String
    private let selfName: String
    private let onPeerSeen: @Sendable (PeerInfo) -> Void
    private var running = false
    private var listenFd: Int32 = -1
    private let queue = DispatchQueue(label: "com.antigravity.ekobag.discovery", qos: .utility)
    private var beaconTimer: DispatchSourceTimer?

    init(selfId: String, selfName: String, onPeerSeen: @escaping @Sendable (PeerInfo) -> Void) {
        self.selfId = selfId
        self.selfName = selfName
        self.onPeerSeen = onPeerSeen
    }

    func start() {
        guard !running else { return }
        running = true
        queue.async { [weak self] in
            self?.runListener()
        }

        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + 0.3, repeating: 2.0)
        timer.setEventHandler { [weak self] in
            self?.broadcastBeacon()
        }
        timer.resume()
        beaconTimer = timer
    }

    func stop() {
        running = false
        beaconTimer?.cancel()
        beaconTimer = nil
        if listenFd >= 0 {
            Darwin.close(listenFd)
            listenFd = -1
        }
    }

    private func broadcastBeacon() {
        let (bat, chg) = Self.readMacBattery()
        let beacon = DiscoveryBeacon(
            id: selfId,
            name: selfName,
            platform: "mac",
            controlPort: Int(EkoPorts.controlTCP),
            videoPort: Int(EkoPorts.videoTCP),
            phoneStreamPort: Int(EkoPorts.phoneStreamTCP),
            battery: bat,
            charging: chg
        )
        guard let payload = try? JSONEncoder().encode(beacon) else { return }

        let fd = Darwin.socket(AF_INET, SOCK_DGRAM, 0)
        guard fd >= 0 else { return }
        defer { Darwin.close(fd) }

        var yes: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_BROADCAST, &yes, socklen_t(MemoryLayout<Int32>.size))

        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = EkoPorts.discoveryUDP.bigEndian
        addr.sin_addr = in_addr(s_addr: INADDR_BROADCAST)

        payload.withUnsafeBytes { raw in
            guard let ptr = raw.baseAddress else { return }
            withUnsafePointer(to: &addr) { aPtr in
                aPtr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sPtr in
                    _ = Darwin.sendto(fd, ptr, raw.count, 0, sPtr, socklen_t(MemoryLayout<sockaddr_in>.size))
                }
            }
        }
    }

    private func runListener() {
        let fd = Darwin.socket(AF_INET, SOCK_DGRAM, 0)
        guard fd >= 0 else { return }
        listenFd = fd

        var yes: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        setsockopt(fd, SOL_SOCKET, SO_REUSEPORT, &yes, socklen_t(MemoryLayout<Int32>.size))

        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = EkoPorts.discoveryUDP.bigEndian
        addr.sin_addr = in_addr(s_addr: INADDR_ANY)

        let bound = withUnsafePointer(to: &addr) { aPtr in
            aPtr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sPtr in
                Darwin.bind(fd, sPtr, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        guard bound == 0 else {
            Darwin.close(fd)
            listenFd = -1
            return
        }

        var buffer = [UInt8](repeating: 0, count: 4096)
        while running {
            var sender = sockaddr_in()
            var senderLen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let n = withUnsafeMutablePointer(to: &sender) { sPtr in
                sPtr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                    Darwin.recvfrom(fd, &buffer, buffer.count, 0, sockPtr, &senderLen)
                }
            }
            if n <= 0 {
                if !running { break }
                continue
            }
            let data = Data(buffer[0..<n])
            guard let beacon = try? JSONDecoder().decode(DiscoveryBeacon.self, from: data) else { continue }
            if beacon.id == selfId { continue }

            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            withUnsafePointer(to: &sender) { sPtr in
                sPtr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                    getnameinfo(sockPtr, senderLen, &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST)
                }
            }
            let ip = String(cString: host)
            let peer = PeerInfo(
                id: beacon.id,
                name: beacon.name,
                platform: beacon.platform,
                ipAddress: ip,
                controlPort: beacon.controlPort,
                videoPort: beacon.videoPort,
                phoneStreamPort: beacon.phoneStreamPort,
                battery: beacon.battery,
                charging: beacon.charging,
                lastSeen: Date()
            )
            onPeerSeen(peer)
        }
    }

    static func readMacBattery() -> (Int, Bool) {
        guard let snap = IOPSCopyPowerSourcesInfo()?.takeRetainedValue(),
              let list = IOPSCopyPowerSourcesList(snap)?.takeRetainedValue() as? [CFTypeRef],
              let first = list.first,
              let desc = IOPSGetPowerSourceDescription(snap, first)?.takeUnretainedValue() as? [String: Any] else {
            return (100, true)
        }
        let cur = desc[kIOPSCurrentCapacityKey] as? Int ?? 100
        let maxC = max(1, desc[kIOPSMaxCapacityKey] as? Int ?? 100)
        let pct = min(100, max(0, Int((Double(cur) / Double(maxC)) * 100.0)))
        let charging = (desc[kIOPSIsChargingKey] as? Bool) ?? false
        return (pct, charging)
    }
}
