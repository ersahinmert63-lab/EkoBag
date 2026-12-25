import SwiftUI
import AppKit
import CoreGraphics

@MainActor
final class EkoBagAppState: ObservableObject {
    @Published var peers: [PeerInfo] = []
    @Published var adbDevices: [AdbDevice] = []
    @Published var clipboardHistory: [ClipboardPacket] = []
    @Published var notifications: [NotificationPacket] = []
    @Published var transfers: [TransferRecord] = []
    @Published var localIPs: [String] = []
    @Published var selectedPreset: DisplayPreset = .usb120Retina {
        didSet {
            selectedFps = selectedPreset.defaultFps
            selectedBitrate = selectedPreset.defaultBitrateMbps
        }
    }
    @Published var displayPosition: DisplayPosition = {
        let saved = UserDefaults.standard.string(forKey: "ekobag_display_position")
        return DisplayPosition(rawValue: saved ?? "") ?? .right
    }()
    @Published var selectedFps: Int = 120
    @Published var selectedBitrate: Int = 45
    @Published var isStreaming: Bool = false
    @Published var isVideoClientConnected: Bool = false
    @Published var isUsbVideoConnected: Bool = false
    @Published var streamStatus: String = "Hazır"
    @Published var streamFps: Int = 0
    @Published var lastError: String?
    @Published var screenCaptureGranted: Bool = false
    @Published var accessibilityGranted: Bool = false
    @Published var urlDraft: String = ""
    @Published var isDropTargeted: Bool = false

    let selfId: String = {
        let key = "ekobag_mac_self_id"
        if let saved = UserDefaults.standard.string(forKey: key), !saved.isEmpty {
            return saved
        }
        let id = UUID().uuidString
        UserDefaults.standard.set(id, forKey: key)
        return id
    }()
    let selfName: String = Host.current().localizedName ?? "MacBook"

    let virtualDisplay = VirtualDisplayManager()
    let streamer = ScreenStreamer()
    lazy var discovery = DiscoveryService(selfId: selfId, selfName: selfName) { [weak self] peer in
        Task { @MainActor in self?.upsertPeer(peer) }
    }
    lazy var server = EcosystemServer(selfId: selfId, selfName: selfName)

    init() {
        localIPs = SocketIO.localIPv4Addresses()
        refreshPermissions()
        setupCallbacks()
        discovery.start()
        server.start()
        streamer.startTCPServer()
        refreshAdbDevices()

        NotificationCenter.default.addObserver(
            forName: NSApplication.didBecomeActiveNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.refreshPermissions()
            }
        }
    }

    private func setupCallbacks() {
        streamer.onStatusChange = { [weak self] active, status, fps in
            Task { @MainActor in
                self?.isStreaming = active
                self?.streamStatus = status
                self?.streamFps = fps
            }
        }
        streamer.onClientConnectionType = { [weak self] connected, isUsb in
            Task { @MainActor in
                self?.isVideoClientConnected = connected
                self?.isUsbVideoConnected = isUsb
            }
        }
        server.onPeerConnected = { [weak self] peer in
            Task { @MainActor in self?.upsertPeer(peer, forceConnected: true) }
        }
        server.onPeerDisconnected = { [weak self] peerId in
            Task { @MainActor in
                guard let self else { return }
                if let idx = self.peers.firstIndex(where: { $0.id == peerId }) {
                    self.peers[idx].isConnected = false
                }
            }
        }
        server.onClipboardReceived = { [weak self] pkt in
            Task { @MainActor in
                guard let self else { return }
                self.clipboardHistory.removeAll { $0.text == pkt.text }
                self.clipboardHistory.insert(pkt, at: 0)
                if self.clipboardHistory.count > 20 { self.clipboardHistory.removeLast() }
            }
        }
        server.onNotificationReceived = { [weak self] pkt in
            Task { @MainActor in
                self?.notifications.insert(pkt, at: 0)
                if (self?.notifications.count ?? 0) > 40 { self?.notifications.removeLast() }
            }
        }
        server.onTransferUpdate = { [weak self] rec in
            Task { @MainActor in
                guard let self else { return }
                if let idx = self.transfers.firstIndex(where: { $0.id == rec.id }) {
                    self.transfers[idx] = rec
                } else {
                    self.transfers.insert(rec, at: 0)
                }
            }
        }
        server.onBatteryUpdate = { [weak self] id, bat, chg in
            Task { @MainActor in
                guard let self else { return }
                if let idx = self.peers.firstIndex(where: { $0.id == id }) {
                    self.peers[idx].battery = bat
                    self.peers[idx].charging = chg
                }
            }
        }
        server.onDisplayCmd = { [weak self] cmd, _ in
            Task { @MainActor in
                guard let self else { return }
                if let posRaw = cmd.position, let pos = DisplayPosition(rawValue: posRaw) {
                    self.setDisplayPosition(pos)
                }
                switch cmd.action {
                case "position":
                    break
                case "start", "virtual":
                    let w = cmd.width ?? self.selectedPreset.streamWidth
                    let h = cmd.height ?? self.selectedPreset.streamHeight
                    let fps = cmd.fps ?? self.selectedFps
                    let br = cmd.bitrateMbps ?? self.selectedBitrate
                    let hi = cmd.hiDPI ?? (w >= 2500)
                    if cmd.mode == "mirror" {
                        self.startMainMirror(width: w, height: h, fps: fps, bitrate: br)
                    } else {
                        self.startVirtualSecondDisplay(width: w, height: h, fps: fps, bitrate: br, hiDPI: hi)
                    }
                case "mirror":
                    self.startMainMirror(
                        width: cmd.width ?? self.selectedPreset.streamWidth,
                        height: cmd.height ?? self.selectedPreset.streamHeight,
                        fps: cmd.fps ?? self.selectedFps,
                        bitrate: cmd.bitrateMbps ?? self.selectedBitrate
                    )
                case "stop":
                    self.stopDisplayStream()
                default:
                    break
                }
            }
        }
    }

    private func upsertPeer(_ peer: PeerInfo, forceConnected: Bool = false) {
        if let idx = peers.firstIndex(where: { $0.id == peer.id }) {
            let wasConnected = peers[idx].isConnected
            var updated = peer
            updated.isConnected = forceConnected || wasConnected
            peers[idx] = updated
        } else {
            var added = peer
            added.isConnected = forceConnected
            peers.append(added)
        }
    }

    func setDisplayPosition(_ position: DisplayPosition) {
        displayPosition = position
        UserDefaults.standard.set(position.rawValue, forKey: "ekobag_display_position")
        if virtualDisplay.isActive {
            virtualDisplay.applyPosition(position)
        }
    }

    func refreshPermissions() {
        screenCaptureGranted = CGPreflightScreenCaptureAccess()
        accessibilityGranted = AXIsProcessTrusted()
    }

    func openScreenRecordingSettings() {
        CGRequestScreenCaptureAccess()
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_ScreenCapture") {
            NSWorkspace.shared.open(url)
        }
        refreshPermissions()
    }

    func openAccessibilitySettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility") {
            NSWorkspace.shared.open(url)
        }
        refreshPermissions()
    }

    func startVirtualSecondDisplay(
        width: Int? = nil,
        height: Int? = nil,
        fps: Int? = nil,
        bitrate: Int? = nil,
        hiDPI: Bool? = nil
    ) {
        lastError = nil
        refreshPermissions()
        let preset = selectedPreset
        let outW = width ?? preset.streamWidth
        let outH = height ?? preset.streamHeight
        let useHiDPI = hiDPI ?? preset.hiDPI
        let logicalW = useHiDPI ? (outW / 2) : outW
        let logicalH = useHiDPI ? (outH / 2) : outH
        let targetFps = fps ?? selectedFps
        let targetBr = bitrate ?? selectedBitrate

        guard let displayID = virtualDisplay.create(
            width: logicalW,
            height: logicalH,
            refreshRate: Double(targetFps),
            hiDPI: useHiDPI,
            position: displayPosition,
            name: "EkoBağ Pad 8"
        ) else {
            lastError = "Sanal ekran oluşturulamadı."
            return
        }

        Task {
            try? await Task.sleep(nanoseconds: 650_000_000)
            virtualDisplay.applyPosition(displayPosition)
            do {
                try await streamer.startCapture(
                    displayID: displayID,
                    width: outW,
                    height: outH,
                    fps: targetFps,
                    bitrateMbps: targetBr,
                    mode: "virtual"
                )
            } catch {
                lastError = "Yayın hatası (Ekran Kaydı iznini kontrol edin): \(error.localizedDescription)"
            }
        }
    }

    func startMainMirror(width: Int? = nil, height: Int? = nil, fps: Int? = nil, bitrate: Int? = nil) {
        lastError = nil
        refreshPermissions()
        virtualDisplay.destroy()
        let outW = width ?? selectedPreset.streamWidth
        let outH = height ?? selectedPreset.streamHeight
        let targetFps = fps ?? selectedFps
        let targetBr = bitrate ?? selectedBitrate

        Task {
            do {
                try await streamer.startCapture(
                    displayID: CGMainDisplayID(),
                    width: outW,
                    height: outH,
                    fps: targetFps,
                    bitrateMbps: targetBr,
                    mode: "mirror"
                )
            } catch {
                lastError = "Yansıtma hatası: \(error.localizedDescription)"
            }
        }
    }

    func stopDisplayStream() {
        streamer.stopCapture()
        virtualDisplay.destroy()
    }

    func refreshAdbDevices() {
        localIPs = SocketIO.localIPv4Addresses()
        DispatchQueue.global(qos: .utility).async {
            let devs = ScrcpyBridge.listDevices()
            DispatchQueue.main.async {
                self.adbDevices = devs
            }
        }
    }

    func enableUsbTunnel(for device: AdbDevice) {
        DispatchQueue.global(qos: .utility).async {
            let ok = ScrcpyBridge.setupReverseTunnel(serial: device.serial)
            DispatchQueue.main.async {
                if !ok {
                    self.lastError = "USB tüneli kurulamadı: \(device.serial)"
                } else {
                    self.lastError = nil
                }
            }
        }
    }

    func sendClipboard(_ text: String) { server.sendClipboardText(text) }
    func sendURL(_ url: String) { server.sendOpenURL(url) }
    func sendFile(url: URL) { server.sendFile(url: url) }

    func pickAndSendFiles() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = true
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.title = "Cihazlara gönderilecek dosyaları seçin"
        if panel.runModal() == .OK {
            panel.urls.forEach { server.sendFile(url: $0) }
        }
    }

    func openDownloadsFolder() {
        NSWorkspace.shared.open(server.downloadsDir)
    }

    func shutdown() {
        streamer.stopAll()
        virtualDisplay.destroy()
        server.stop()
        discovery.stop()
    }
}

@main
struct EkoBagMacApp: App {
    @StateObject private var appState = EkoBagAppState()

    var body: some Scene {
        WindowGroup("EkoBağ · Mac + Oppo + Pad 8") {
            DashboardView(appState: appState)
        }
        .defaultSize(width: 960, height: 740)

        MenuBarExtra("EkoBağ", systemImage: appState.isStreaming ? "display.2" : "link.circle.fill") {
            Text(appState.isStreaming ? "Aktif: \(appState.streamStatus)" : "EkoBağ Hazır")
            Divider()
            Button("Mac 2. Ekranı Başlat") { appState.startVirtualSecondDisplay() }
            Button("Ana Ekranı Yansıt") { appState.startMainMirror() }
            if appState.isStreaming {
                Button("Yayını Durdur") { appState.stopDisplayStream() }
            }
            Divider()
            Menu("Tablet Konumu: \(appState.displayPosition.labelTr)") {
                ForEach(DisplayPosition.allCases) { pos in
                    Button(pos.labelTr) { appState.setDisplayPosition(pos) }
                }
            }
            Divider()
            Button("Dosya Gönder…") { appState.pickAndSendFiles() }
            Button("İndirilenler Klasörünü Aç") { appState.openDownloadsFolder() }
            Divider()
            Button("Çıkış") {
                appState.shutdown()
                NSApp.terminate(nil)
            }
        }
    }
}
