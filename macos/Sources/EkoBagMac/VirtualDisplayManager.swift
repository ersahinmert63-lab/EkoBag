import Foundation
import CoreGraphics
import CGVirtualDisplayBridge

enum DisplayPosition: String, CaseIterable, Identifiable, Sendable {
    case left = "left"
    case right = "right"
    case top = "top"
    case bottom = "bottom"

    var id: String { rawValue }

    var labelTr: String {
        switch self {
        case .left: return "Sol"
        case .right: return "Sağ"
        case .top: return "Üst"
        case .bottom: return "Alt"
        }
    }
}

enum DisplayPreset: String, CaseIterable, Identifiable, Sendable {
    case usb120Retina = "USB-C 120 Hz Retina (2560×1708)"
    case usb3kNet = "USB-C Ultra Net 3K (2880×1920)"
    case wifiSmooth = "Wi-Fi Akıcı (1920×1280)"

    var id: String { rawValue }

    var subtitleTr: String {
        switch self {
        case .usb120Retina: return "45 Mbps · 3:2 HiDPI · En akıcı & net"
        case .usb3kNet: return "50 Mbps · 3:2 HiDPI · Maksimum keskinlik"
        case .wifiSmooth: return "18 Mbps · 3:2 Dengeli · Kablosuz kullanım"
        }
    }

    var width: Int {
        switch self {
        case .usb120Retina: return 1280
        case .usb3kNet: return 1440
        case .wifiSmooth: return 1920
        }
    }

    var height: Int {
        switch self {
        case .usb120Retina: return 854
        case .usb3kNet: return 960
        case .wifiSmooth: return 1280
        }
    }

    var streamWidth: Int {
        switch self {
        case .usb120Retina: return 2560
        case .usb3kNet: return 2880
        case .wifiSmooth: return 1920
        }
    }

    var streamHeight: Int {
        switch self {
        case .usb120Retina: return 1708
        case .usb3kNet: return 1920
        case .wifiSmooth: return 1280
        }
    }

    var defaultFps: Int {
        switch self {
        case .usb120Retina: return 120
        case .usb3kNet: return 60
        case .wifiSmooth: return 60
        }
    }

    var defaultBitrateMbps: Int {
        switch self {
        case .usb120Retina: return 45
        case .usb3kNet: return 50
        case .wifiSmooth: return 18
        }
    }

    var hiDPI: Bool {
        switch self {
        case .usb120Retina, .usb3kNet: return true
        case .wifiSmooth: return false
        }
    }
}

@MainActor
final class VirtualDisplayManager: ObservableObject {
    @Published private(set) var virtualDisplayID: CGDirectDisplayID?
    @Published private(set) var activeSize: CGSize = .zero
    private var handle: EkoVirtualDisplayHandle?

    var isActive: Bool { virtualDisplayID != nil }

    func create(
        width: Int,
        height: Int,
        refreshRate: Double,
        hiDPI: Bool,
        position: DisplayPosition,
        name: String = "EkoBağ Pad 8"
    ) -> CGDirectDisplayID? {
        destroy()
        guard let created = EkoVirtualDisplayHandle(
            width: UInt(max(800, width)),
            height: UInt(max(600, height)),
            refreshRate: refreshRate,
            hiDPI: hiDPI,
            name: name
        ) else {
            return nil
        }
        handle = created
        virtualDisplayID = created.displayID
        activeSize = CGSize(width: width, height: height)

        // Position virtual display relative to main MacBook display after WindowServer registers it
        Task {
            try? await Task.sleep(nanoseconds: 250_000_000)
            self.applyPosition(position)
        }
        return created.displayID
    }

    func applyPosition(_ position: DisplayPosition) {
        guard let vID = virtualDisplayID else { return }
        let mainID = CGMainDisplayID()
        let mainBounds = CGDisplayBounds(mainID)
        let vBounds = CGDisplayBounds(vID)

        let vW = vBounds.width > 0 ? vBounds.width : activeSize.width
        let vH = vBounds.height > 0 ? vBounds.height : activeSize.height

        let originX: Int32
        let originY: Int32
        switch position {
        case .left:
            originX = Int32(mainBounds.origin.x - vW)
            originY = Int32(mainBounds.origin.y + (mainBounds.height - vH) / 2.0)
        case .right:
            originX = Int32(mainBounds.origin.x + mainBounds.width)
            originY = Int32(mainBounds.origin.y + (mainBounds.height - vH) / 2.0)
        case .top:
            originX = Int32(mainBounds.origin.x + (mainBounds.width - vW) / 2.0)
            originY = Int32(mainBounds.origin.y - vH)
        case .bottom:
            originX = Int32(mainBounds.origin.x + (mainBounds.width - vW) / 2.0)
            originY = Int32(mainBounds.origin.y + mainBounds.height)
        }

        var config: CGDisplayConfigRef?
        guard CGBeginDisplayConfiguration(&config) == .success, let config else { return }
        CGConfigureDisplayOrigin(config, vID, originX, originY)
        CGCompleteDisplayConfiguration(config, .forSession)
    }

    func destroy() {
        handle?.invalidate()
        handle = nil
        virtualDisplayID = nil
        activeSize = .zero
    }
}
