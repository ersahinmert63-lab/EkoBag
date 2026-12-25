import Foundation
import CoreGraphics
import CGVirtualDisplayBridge

enum DisplayPreset: String, CaseIterable, Identifiable, Sendable {
    case pad8HiDPI = "2560×1600 HiDPI (Pad 8 Net)"
    case balanced120 = "1920×1200 (Akıcı)"
    case fast1600 = "1600×1000 (Ultra Hızlı)"

    var id: String { rawValue }

    var width: Int {
        switch self {
        case .pad8HiDPI: return 1920
        case .balanced120: return 1920
        case .fast1600: return 1600
        }
    }

    var height: Int {
        switch self {
        case .pad8HiDPI: return 1200
        case .balanced120: return 1200
        case .fast1600: return 1000
        }
    }

    var streamWidth: Int {
        switch self {
        case .pad8HiDPI: return 2560
        case .balanced120: return 1920
        case .fast1600: return 1600
        }
    }

    var streamHeight: Int {
        switch self {
        case .pad8HiDPI: return 1600
        case .balanced120: return 1200
        case .fast1600: return 1000
        }
    }

    var hiDPI: Bool {
        self == .pad8HiDPI
    }
}

@MainActor
final class VirtualDisplayManager: ObservableObject {
    @Published private(set) var virtualDisplayID: CGDirectDisplayID?
    @Published private(set) var activeSize: CGSize = .zero
    private var handle: EkoVirtualDisplayHandle?

    var isActive: Bool { virtualDisplayID != nil }

    func create(width: Int, height: Int, refreshRate: Double, hiDPI: Bool, name: String = "EkoBağ Pad 8") -> CGDirectDisplayID? {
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
        return created.displayID
    }

    func destroy() {
        handle?.invalidate()
        handle = nil
        virtualDisplayID = nil
        activeSize = .zero
    }
}
