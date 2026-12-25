import Foundation
import AppKit
import Darwin

final class EcosystemServer: @unchecked Sendable {
    let selfId: String
    let selfName: String
    let downloadsDir: URL

    var onPeerConnected: (@Sendable (PeerInfo) -> Void)?
    var onPeerDisconnected: (@Sendable (String) -> Void)?
    var onClipboardReceived: (@Sendable (ClipboardPacket) -> Void)?
    var onNotificationReceived: (@Sendable (NotificationPacket) -> Void)?
    var onTransferUpdate: (@Sendable (TransferRecord) -> Void)?
    var onDisplayCmd: (@Sendable (DisplayCmdPacket, String) -> Void)?
    var onBatteryUpdate: (@Sendable (String, Int, Bool) -> Void)?

    private final class ClientConn {
        let id: String
        let fd: Int32
        var peerId: String = UUID().uuidString
        var peerName: String = "Android Cihaz"
        var platform: String = "phone"
        var ip: String
        let writeLock = NSLock()
        init(id: String, fd: Int32, ip: String) {
            self.id = id
            self.fd = fd
            self.ip = ip
        }
        func send(_ data: Data) -> Bool {
            writeLock.lock()
            defer { writeLock.unlock() }
            return SocketIO.writeAll(fd: fd, data: data)
        }
    }

    private var listenFd: Int32 = -1
    private var running = false
    private let acceptQueue = DispatchQueue(label: "com.antigravity.ekobag.ctrlAccept", qos: .userInitiated)
    private let ioQueue = DispatchQueue(label: "com.antigravity.ekobag.ctrlIO", attributes: .concurrent)
    private let clientsLock = NSLock()
    private var clients: [ClientConn] = []

    private var pasteboardTimer: DispatchSourceTimer?
    private var lastChangeCount = NSPasteboard.general.changeCount
    private var lastSyncedClipboard = ""

    private struct IncomingFile {
        var meta: FileStartPacket
        var handle: FileHandle
        var url: URL
        var done: Int64
    }
    private var incomingFiles: [String: IncomingFile] = [:]
    private let filesLock = NSLock()

    init(selfId: String, selfName: String) {
        self.selfId = selfId
        self.selfName = selfName
        let dl = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Downloads")
        self.downloadsDir = dl.appendingPathComponent("EkoBag", isDirectory: true)
        try? FileManager.default.createDirectory(at: downloadsDir, withIntermediateDirectories: true)
    }

    func start() {
        guard !running else { return }
        running = true
        acceptQueue.async { [weak self] in
            self?.runAcceptLoop()
        }
        startClipboardWatcher()
    }

    func stop() {
        running = false
        pasteboardTimer?.cancel()
        pasteboardTimer = nil
        if listenFd >= 0 {
            Darwin.close(listenFd)
            listenFd = -1
        }
        clientsLock.lock()
        let copy = clients
        clients.removeAll()
        clientsLock.unlock()
        copy.forEach { Darwin.close($0.fd) }
    }

    func sendClipboardText(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        lastSyncedClipboard = trimmed
        let pkt = ClipboardPacket(
            senderId: selfId,
            senderName: selfName,
            text: trimmed,
            timestampMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
        broadcastJSON(type: .clipboard, value: pkt)
        onClipboardReceived?(pkt)
    }

    func sendOpenURL(_ rawUrl: String) {
        let trimmed = rawUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let normalized = trimmed.contains("://") ? trimmed : "https://\(trimmed)"
        let pkt = OpenURLPacket(senderId: selfId, url: normalized)
        broadcastJSON(type: .openURL, value: pkt)
    }

    func sendFile(url: URL, targetPeerId: String? = nil) {
        ioQueue.async { [weak self] in
            guard let self else { return }
            let access = url.startAccessingSecurityScopedResource()
            defer { if access { url.stopAccessingSecurityScopedResource() } }

            guard let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
                  let fileSize = attrs[.size] as? Int64,
                  let handle = try? FileHandle(forReadingFrom: url) else {
                return
            }
            defer { try? handle.close() }

            self.clientsLock.lock()
            let targets = targetPeerId == nil
                ? self.clients
                : self.clients.filter { $0.peerId == targetPeerId }
            self.clientsLock.unlock()
            guard !targets.isEmpty else { return }

            let transferId = UUID().uuidString
            let fileName = url.lastPathComponent
            let peerLabel = targets.count == 1 ? targets[0].peerName : "\(targets.count) cihaz"

            var record = TransferRecord(
                id: transferId,
                fileName: fileName,
                peerName: peerLabel,
                totalBytes: fileSize,
                doneBytes: 0,
                incoming: false,
                localPath: url.path,
                isCompleted: false,
                error: nil
            )
            self.onTransferUpdate?(record)

            let startMeta = FileStartPacket(
                id: transferId,
                name: fileName,
                size: fileSize,
                mime: Self.guessMime(ext: url.pathExtension),
                senderId: self.selfId,
                senderName: self.selfName
            )
            guard let startJson = try? JSONEncoder().encode(startMeta) else { return }
            let startFrame = SocketIO.makeFrame(type: .fileStart, payload: startJson)
            targets.forEach { _ = $0.send(startFrame) }

            let idBytes = Array(transferId.utf8)
            var idLenBE = UInt16(idBytes.count).bigEndian
            var idHeader = Data(capacity: 2 + idBytes.count)
            withUnsafeBytes(of: &idLenBE) { idHeader.append(contentsOf: $0) }
            idHeader.append(contentsOf: idBytes)

            var sent: Int64 = 0
            while true {
                let chunk = handle.readData(ofLength: 64 * 1024)
                if chunk.isEmpty { break }
                var payload = Data(capacity: idHeader.count + chunk.count)
                payload.append(idHeader)
                payload.append(chunk)
                let frame = SocketIO.makeFrame(type: .fileChunk, payload: payload)
                targets.forEach { _ = $0.send(frame) }
                sent += Int64(chunk.count)
                record.doneBytes = sent
                self.onTransferUpdate?(record)
            }

            let endMeta = FileEndPacket(id: transferId, status: "ok")
            if let endJson = try? JSONEncoder().encode(endMeta) {
                let endFrame = SocketIO.makeFrame(type: .fileEnd, payload: endJson)
                targets.forEach { _ = $0.send(endFrame) }
            }
            record.doneBytes = fileSize
            record.isCompleted = true
            self.onTransferUpdate?(record)
        }
    }

    private func startClipboardWatcher() {
        let timer = DispatchSource.makeTimerSource(queue: .main)
        timer.schedule(deadline: .now() + 0.8, repeating: 0.5)
        timer.setEventHandler { [weak self] in
            guard let self else { return }
            let pb = NSPasteboard.general
            if pb.changeCount != self.lastChangeCount {
                self.lastChangeCount = pb.changeCount
                if let str = pb.string(forType: .string)?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !str.isEmpty,
                   str != self.lastSyncedClipboard {
                    self.lastSyncedClipboard = str
                    let pkt = ClipboardPacket(
                        senderId: self.selfId,
                        senderName: self.selfName,
                        text: str,
                        timestampMs: Int64(Date().timeIntervalSince1970 * 1000)
                    )
                    self.broadcastJSON(type: .clipboard, value: pkt)
                    self.onClipboardReceived?(pkt)
                }
            }
        }
        timer.resume()
        pasteboardTimer = timer
    }

    private func runAcceptLoop() {
        let fd = SocketIO.makeTCPServerSocket(port: EkoPorts.controlTCP)
        guard fd >= 0 else { return }
        listenFd = fd

        while running {
            var cAddr = sockaddr_in()
            var cLen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let clientFd = withUnsafeMutablePointer(to: &cAddr) { ptr in
                ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sPtr in
                    Darwin.accept(fd, sPtr, &cLen)
                }
            }
            if clientFd < 0 {
                if !running { break }
                continue
            }
            var noSigPipe: Int32 = 1
            setsockopt(clientFd, SOL_SOCKET, SO_NOSIGPIPE, &noSigPipe, socklen_t(MemoryLayout<Int32>.size))

            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            withUnsafePointer(to: &cAddr) { sPtr in
                sPtr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                    getnameinfo(sockPtr, cLen, &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST)
                }
            }
            let ip = String(cString: host)
            let conn = ClientConn(id: UUID().uuidString, fd: clientFd, ip: ip)

            clientsLock.lock()
            clients.append(conn)
            clientsLock.unlock()

            let (bat, chg) = DiscoveryService.readMacBattery()
            let hello = DiscoveryBeacon(
                id: selfId,
                name: selfName,
                platform: "mac",
                controlPort: Int(EkoPorts.controlTCP),
                videoPort: Int(EkoPorts.videoTCP),
                phoneStreamPort: Int(EkoPorts.phoneStreamTCP),
                battery: bat,
                charging: chg
            )
            if let data = try? JSONEncoder().encode(hello) {
                _ = conn.send(SocketIO.makeFrame(type: .hello, payload: data))
            }

            ioQueue.async { [weak self] in
                self?.clientLoop(conn)
            }
        }
    }

    private func clientLoop(_ conn: ClientConn) {
        while running {
            guard let (typeByte, payload) = SocketIO.readFrame(fd: conn.fd) else { break }
            guard let fType = FrameType(rawValue: typeByte) else { continue }

            switch fType {
            case .hello:
                if let beacon = try? JSONDecoder().decode(DiscoveryBeacon.self, from: payload) {
                    conn.peerId = beacon.id
                    conn.peerName = beacon.name
                    conn.platform = beacon.platform
                    let peer = PeerInfo(
                        id: beacon.id,
                        name: beacon.name,
                        platform: beacon.platform,
                        ipAddress: conn.ip,
                        controlPort: beacon.controlPort,
                        videoPort: beacon.videoPort,
                        phoneStreamPort: beacon.phoneStreamPort,
                        battery: beacon.battery,
                        charging: beacon.charging,
                        lastSeen: Date(),
                        isConnected: true
                    )
                    onPeerConnected?(peer)
                }

            case .clipboard:
                if let pkt = try? JSONDecoder().decode(ClipboardPacket.self, from: payload) {
                    if pkt.text != lastSyncedClipboard {
                        lastSyncedClipboard = pkt.text
                        DispatchQueue.main.async {
                            NSPasteboard.general.clearContents()
                            NSPasteboard.general.setString(pkt.text, forType: .string)
                            self.lastChangeCount = NSPasteboard.general.changeCount
                        }
                        onClipboardReceived?(pkt)
                    }
                    // 3-way mesh relay to other connected peers (Oppo ↔ Mac ↔ Pad 8)
                    broadcastJSON(type: .clipboard, value: pkt, excludingConnId: conn.id)
                }

            case .notification:
                if let pkt = try? JSONDecoder().decode(NotificationPacket.self, from: payload) {
                    onNotificationReceived?(pkt)
                    broadcastJSON(type: .notification, value: pkt, excludingConnId: conn.id)
                }

            case .openURL:
                if let pkt = try? JSONDecoder().decode(OpenURLPacket.self, from: payload),
                   let url = URL(string: pkt.url) {
                    DispatchQueue.main.async {
                        NSWorkspace.shared.open(url)
                    }
                }

            case .batteryStatus:
                if let pkt = try? JSONDecoder().decode(BatteryPacket.self, from: payload) {
                    onBatteryUpdate?(pkt.senderId, pkt.battery, pkt.charging)
                    broadcastJSON(type: .batteryStatus, value: pkt, excludingConnId: conn.id)
                }

            case .displayCmd:
                if let cmd = try? JSONDecoder().decode(DisplayCmdPacket.self, from: payload) {
                    onDisplayCmd?(cmd, conn.peerName)
                }

            case .fileStart:
                if let meta = try? JSONDecoder().decode(FileStartPacket.self, from: payload) {
                    let safeName = meta.name.replacingOccurrences(of: "/", with: "_")
                    let outUrl = uniqueFileURL(name: safeName)
                    FileManager.default.createFile(atPath: outUrl.path, contents: nil)
                    if let h = try? FileHandle(forWritingTo: outUrl) {
                        filesLock.lock()
                        incomingFiles[meta.id] = IncomingFile(meta: meta, handle: h, url: outUrl, done: 0)
                        filesLock.unlock()
                        onTransferUpdate?(TransferRecord(
                            id: meta.id,
                            fileName: safeName,
                            peerName: meta.senderName,
                            totalBytes: meta.size,
                            doneBytes: 0,
                            incoming: true,
                            localPath: outUrl.path,
                            isCompleted: false,
                            error: nil
                        ))
                    }
                }

            case .fileChunk:
                guard payload.count >= 2 else { continue }
                let idLen = Int(UInt16(payload[0]) << 8 | UInt16(payload[1]))
                guard payload.count >= 2 + idLen else { continue }
                let idData = payload.subdata(in: 2..<(2 + idLen))
                guard let transferId = String(data: idData, encoding: .utf8) else { continue }
                let chunkData = payload.subdata(in: (2 + idLen)..<payload.count)

                filesLock.lock()
                if var entry = incomingFiles[transferId] {
                    entry.handle.write(chunkData)
                    entry.done += Int64(chunkData.count)
                    incomingFiles[transferId] = entry
                    let snapshot = entry
                    filesLock.unlock()
                    onTransferUpdate?(TransferRecord(
                        id: transferId,
                        fileName: snapshot.meta.name,
                        peerName: snapshot.meta.senderName,
                        totalBytes: snapshot.meta.size,
                        doneBytes: snapshot.done,
                        incoming: true,
                        localPath: snapshot.url.path,
                        isCompleted: false,
                        error: nil
                    ))
                } else {
                    filesLock.unlock()
                }

            case .fileEnd:
                if let end = try? JSONDecoder().decode(FileEndPacket.self, from: payload) {
                    filesLock.lock()
                    let entry = incomingFiles.removeValue(forKey: end.id)
                    filesLock.unlock()
                    if let entry {
                        try? entry.handle.close()
                        onTransferUpdate?(TransferRecord(
                            id: end.id,
                            fileName: entry.meta.name,
                            peerName: entry.meta.senderName,
                            totalBytes: entry.meta.size,
                            doneBytes: entry.done,
                            incoming: true,
                            localPath: entry.url.path,
                            isCompleted: true,
                            error: nil
                        ))
                    }
                }

            default:
                break
            }
        }

        clientsLock.lock()
        clients.removeAll { $0.id == conn.id }
        clientsLock.unlock()
        Darwin.close(conn.fd)
        onPeerDisconnected?(conn.peerId)
    }

    private func broadcastJSON<T: Encodable>(type: FrameType, value: T, excludingConnId: String? = nil) {
        guard let json = try? JSONEncoder().encode(value) else { return }
        let frame = SocketIO.makeFrame(type: type, payload: json)
        clientsLock.lock()
        let targets = clients.filter { $0.id != excludingConnId }
        clientsLock.unlock()
        for t in targets {
            _ = t.send(frame)
        }
    }

    private func uniqueFileURL(name: String) -> URL {
        var url = downloadsDir.appendingPathComponent(name)
        var counter = 1
        let stem = url.deletingPathExtension().lastPathComponent
        let ext = url.pathExtension
        while FileManager.default.fileExists(atPath: url.path) {
            let newName = ext.isEmpty ? "\(stem)_\(counter)" : "\(stem)_\(counter).\(ext)"
            url = downloadsDir.appendingPathComponent(newName)
            counter += 1
        }
        return url
    }

    private static func guessMime(ext: String) -> String {
        switch ext.lowercased() {
        case "jpg", "jpeg": return "image/jpeg"
        case "png": return "image/png"
        case "mp4", "mov": return "video/mp4"
        case "pdf": return "application/pdf"
        case "epub": return "application/epub+zip"
        case "txt", "md": return "text/plain"
        case "apk": return "application/vnd.android.package-archive"
        default: return "application/octet-stream"
        }
    }
}
