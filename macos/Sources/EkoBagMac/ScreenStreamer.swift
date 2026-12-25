import Foundation
import CoreGraphics
import CoreMedia
import CoreVideo
import ScreenCaptureKit
import VideoToolbox
import AppKit
import Darwin

final class ScreenStreamer: NSObject, SCStreamOutput, SCStreamDelegate, @unchecked Sendable {
    var onStatusChange: (@Sendable (Bool, String, Int) -> Void)?

    private let serverQueue = DispatchQueue(label: "com.antigravity.ekobag.videoServer", qos: .userInteractive)
    private let encodeQueue = DispatchQueue(label: "com.antigravity.ekobag.videoEncode", qos: .userInteractive)
    private let inputQueue = DispatchQueue(label: "com.antigravity.ekobag.videoInput", qos: .userInteractive)

    private var listenFd: Int32 = -1
    private var runningServer = false
    private var clientFds: [Int32] = []
    private let clientsLock = NSLock()

    private var captureStream: SCStream?
    private var vtSession: VTCompressionSession?
    private var activeDisplayID: CGDirectDisplayID = CGMainDisplayID()
    private var streamWidth: Int = 1920
    private var streamHeight: Int = 1200
    private var streamFps: Int = 60
    private var streamBitrateMbps: Int = 14
    private var streamMode: String = "virtual"
    private var cachedConfigAnnexB: Data?
    private var isStreaming = false
    private var forceNextKeyframe = false
    private var isLeftMouseDown = false
    private var framesSentWindow = 0
    private var lastFpsTick = Date()
    private var currentFps = 0

    func startTCPServer() {
        guard !runningServer else { return }
        runningServer = true
        serverQueue.async { [weak self] in
            self?.runAcceptLoop()
        }
    }

    func stopAll() {
        stopCapture()
        runningServer = false
        if listenFd >= 0 {
            Darwin.close(listenFd)
            listenFd = -1
        }
        clientsLock.lock()
        let fds = clientFds
        clientFds.removeAll()
        clientsLock.unlock()
        fds.forEach { Darwin.close($0) }
    }

    func startCapture(
        displayID: CGDirectDisplayID,
        width: Int,
        height: Int,
        fps: Int,
        bitrateMbps: Int,
        mode: String
    ) async throws {
        stopCapture()
        activeDisplayID = displayID
        streamWidth = (width / 2) * 2
        streamHeight = (height / 2) * 2
        streamFps = max(15, min(120, fps))
        streamBitrateMbps = max(4, min(35, bitrateMbps))
        streamMode = mode
        cachedConfigAnnexB = nil
        forceNextKeyframe = true

        let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: false)
        guard let scDisplay = content.displays.first(where: { $0.displayID == displayID }) ?? content.displays.first else {
            throw NSError(domain: "EkoBag", code: 1, userInfo: [NSLocalizedDescriptionKey: "Yayınlanacak ekran bulunamadı."])
        }
        activeDisplayID = scDisplay.displayID

        let filter = SCContentFilter(display: scDisplay, excludingWindows: [])
        let config = SCStreamConfiguration()
        config.width = streamWidth
        config.height = streamHeight
        config.minimumFrameInterval = CMTime(value: 1, timescale: CMTimeScale(streamFps))
        config.pixelFormat = kCVPixelFormatType_420YpCbCr8BiPlanarFullRange
        config.queueDepth = 4
        config.showsCursor = true

        try setupVideoToolbox(width: streamWidth, height: streamHeight, fps: streamFps, bitrateMbps: streamBitrateMbps)

        let stream = SCStream(filter: filter, configuration: config, delegate: self)
        try stream.addStreamOutput(self, type: .screen, sampleHandlerQueue: encodeQueue)
        try await stream.startCapture()
        captureStream = stream
        isStreaming = true

        broadcastMeta()
        onStatusChange?(true, "\(mode == "virtual" ? "2. Ekran" : "Yansıtma") · \(streamWidth)×\(streamHeight) @ \(streamFps)Hz", 0)
    }

    func stopCapture() {
        isStreaming = false
        if let s = captureStream {
            captureStream = nil
            Task { try? await s.stopCapture() }
        }
        if let vt = vtSession {
            VTCompressionSessionInvalidate(vt)
            vtSession = nil
        }
        cachedConfigAnnexB = nil
        onStatusChange?(false, "Hazır", 0)
    }

    private func setupVideoToolbox(width: Int, height: Int, fps: Int, bitrateMbps: Int) throws {
        var session: VTCompressionSession?
        let status = VTCompressionSessionCreate(
            allocator: kCFAllocatorDefault,
            width: Int32(width),
            height: Int32(height),
            codecType: kCMVideoCodecType_H264,
            encoderSpecification: [kVTVideoEncoderSpecification_EnableHardwareAcceleratedVideoEncoder: true] as CFDictionary,
            imageBufferAttributes: nil,
            compressedDataAllocator: nil,
            outputCallback: { refcon, _, status, _, sampleBuffer in
                guard status == noErr,
                      let sampleBuffer,
                      let refcon else { return }
                let streamer = Unmanaged<ScreenStreamer>.fromOpaque(refcon).takeUnretainedValue()
                streamer.handleEncodedSample(sampleBuffer)
            },
            refcon: Unmanaged.passUnretained(self).toOpaque(),
            compressionSessionOut: &session
        )
        guard status == noErr, let session else {
            throw NSError(domain: "EkoBag", code: Int(status), userInfo: [NSLocalizedDescriptionKey: "VideoToolbox H.264 oturumu başlatılamadı (\(status))."])
        }

        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_RealTime, value: kCFBooleanTrue)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_ProfileLevel, value: kVTProfileLevel_H264_High_AutoLevel)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_AllowFrameReordering, value: kCFBooleanFalse)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_MaxKeyFrameInterval, value: NSNumber(value: fps))
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_ExpectedFrameRate, value: NSNumber(value: fps))
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_AverageBitRate, value: NSNumber(value: bitrateMbps * 1_000_000))
        VTCompressionSessionPrepareToEncodeFrames(session)
        vtSession = session
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer sampleBuffer: CMSampleBuffer, of type: SCStreamOutputType) {
        guard isStreaming, type == .screen, let vt = vtSession else { return }
        guard let pixelBuffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let pts = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
        let dur = CMSampleBufferGetDuration(sampleBuffer)
        var properties: CFDictionary? = nil
        if forceNextKeyframe {
            forceNextKeyframe = false
            properties = [kVTEncodeFrameOptionKey_ForceKeyFrame: kCFBooleanTrue] as CFDictionary
        }
        VTCompressionSessionEncodeFrame(
            vt,
            imageBuffer: pixelBuffer,
            presentationTimeStamp: pts,
            duration: dur,
            frameProperties: properties,
            sourceFrameRefcon: nil,
            infoFlagsOut: nil
        )
    }

    func stream(_ stream: SCStream, didStopWithError error: Error) {
        isStreaming = false
        onStatusChange?(false, "Akış durdu: \(error.localizedDescription)", 0)
    }

    private func handleEncodedSample(_ sampleBuffer: CMSampleBuffer) {
        guard CMSampleBufferDataIsReady(sampleBuffer) else { return }
        let pts = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
        let ptsUs = Int64(CMTimeGetSeconds(pts) * 1_000_000.0)

        var isKeyframe = false
        if let attachments = CMSampleBufferGetSampleAttachmentsArray(sampleBuffer, createIfNecessary: false) as? [[CFString: Any]],
           let first = attachments.first {
            let notSync = (first[kCMSampleAttachmentKey_NotSync] as? Bool) ?? false
            isKeyframe = !notSync
        }

        let startCode = Data([0x00, 0x00, 0x00, 0x01])
        var configData = Data()
        if let formatDesc = CMSampleBufferGetFormatDescription(sampleBuffer) {
            var count = 0
            CMVideoFormatDescriptionGetH264ParameterSetAtIndex(
                formatDesc,
                parameterSetIndex: 0,
                parameterSetPointerOut: nil,
                parameterSetSizeOut: nil,
                parameterSetCountOut: &count,
                nalUnitHeaderLengthOut: nil
            )
            if count >= 2 {
                for idx in 0..<count {
                    var ptr: UnsafePointer<UInt8>?
                    var size = 0
                    let st = CMVideoFormatDescriptionGetH264ParameterSetAtIndex(
                        formatDesc,
                        parameterSetIndex: idx,
                        parameterSetPointerOut: &ptr,
                        parameterSetSizeOut: &size,
                        parameterSetCountOut: nil,
                        nalUnitHeaderLengthOut: nil
                    )
                    if st == noErr, let ptr, size > 0 {
                        configData.append(startCode)
                        configData.append(ptr, count: size)
                    }
                }
            }
        }

        if !configData.isEmpty && (cachedConfigAnnexB == nil || isKeyframe) {
            cachedConfigAnnexB = configData
            broadcastVideo(type: .videoConfig, ptsUs: ptsUs, payload: configData)
        }

        guard let blockBuffer = CMSampleBufferGetDataBuffer(sampleBuffer) else { return }
        var totalLen = 0
        var dataPtr: UnsafeMutablePointer<Int8>?
        guard CMBlockBufferGetDataPointer(blockBuffer, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &totalLen, dataPointerOut: &dataPtr) == kCMBlockBufferNoErr,
              let dataPtr else { return }

        var annexB = Data(capacity: totalLen + (isKeyframe ? configData.count : 0))
        if isKeyframe && !configData.isEmpty {
            annexB.append(configData)
        }

        var offset = 0
        while offset + 4 <= totalLen {
            var naluLenBE: UInt32 = 0
            memcpy(&naluLenBE, dataPtr.advanced(by: offset), 4)
            let naluLen = Int(naluLenBE.bigEndian)
            offset += 4
            if naluLen <= 0 || offset + naluLen > totalLen { break }
            annexB.append(startCode)
            annexB.append(UnsafeRawBufferPointer(start: dataPtr.advanced(by: offset), count: naluLen).assumingMemoryBound(to: UInt8.self))
            offset += naluLen
        }

        broadcastVideo(type: isKeyframe ? .videoKeyframe : .videoDelta, ptsUs: ptsUs, payload: annexB)

        framesSentWindow += 1
        let now = Date()
        if now.timeIntervalSince(lastFpsTick) >= 1.0 {
            currentFps = framesSentWindow
            framesSentWindow = 0
            lastFpsTick = now
            onStatusChange?(isStreaming, "\(streamMode == "virtual" ? "2. Ekran" : "Yansıtma") · \(streamWidth)×\(streamHeight)", currentFps)
        }
    }

    private func broadcastMeta() {
        let meta = VideoMetaPacket(width: streamWidth, height: streamHeight, fps: streamFps, mode: streamMode)
        guard let data = try? JSONEncoder().encode(meta) else { return }
        broadcastVideo(type: .videoMeta, ptsUs: 0, payload: data)
    }

    private func broadcastVideo(type: FrameType, ptsUs: Int64, payload: Data) {
        clientsLock.lock()
        let fds = clientFds
        clientsLock.unlock()
        guard !fds.isEmpty else { return }

        let packet = SocketIO.makeVideoFrame(type: type, ptsUs: ptsUs, payload: payload)
        var dead: [Int32] = []
        for fd in fds {
            if !SocketIO.writeAll(fd: fd, data: packet) {
                dead.append(fd)
            }
        }
        if !dead.isEmpty {
            clientsLock.lock()
            clientFds.removeAll { dead.contains($0) }
            clientsLock.unlock()
            dead.forEach { Darwin.close($0) }
        }
    }

    private func runAcceptLoop() {
        let fd = SocketIO.makeTCPServerSocket(port: EkoPorts.videoTCP)
        guard fd >= 0 else { return }
        listenFd = fd

        while runningServer {
            var cAddr = sockaddr_in()
            var cLen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let clientFd = withUnsafeMutablePointer(to: &cAddr) { ptr in
                ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sPtr in
                    Darwin.accept(fd, sPtr, &cLen)
                }
            }
            if clientFd < 0 {
                if !runningServer { break }
                continue
            }

            var noDelay: Int32 = 1
            setsockopt(clientFd, IPPROTO_TCP, TCP_NODELAY, &noDelay, socklen_t(MemoryLayout<Int32>.size))
            var noSigPipe: Int32 = 1
            setsockopt(clientFd, SOL_SOCKET, SO_NOSIGPIPE, &noSigPipe, socklen_t(MemoryLayout<Int32>.size))

            clientsLock.lock()
            clientFds.append(clientFd)
            clientsLock.unlock()

            // Immediately send current metadata + SPS/PPS and request keyframe
            let meta = VideoMetaPacket(width: streamWidth, height: streamHeight, fps: streamFps, mode: streamMode)
            if let metaBytes = try? JSONEncoder().encode(meta) {
                _ = SocketIO.writeAll(fd: clientFd, data: SocketIO.makeVideoFrame(type: .videoMeta, ptsUs: 0, payload: metaBytes))
            }
            if let cfg = cachedConfigAnnexB {
                _ = SocketIO.writeAll(fd: clientFd, data: SocketIO.makeVideoFrame(type: .videoConfig, ptsUs: 0, payload: cfg))
            }
            forceNextKeyframe = true

            inputQueue.async { [weak self] in
                self?.readTouchLoop(fd: clientFd)
            }
        }
    }

    private func readTouchLoop(fd: Int32) {
        while runningServer {
            guard let (typeByte, payload) = SocketIO.readFrame(fd: fd) else { break }
            guard typeByte == FrameType.touchInput.rawValue,
                  let input = try? JSONDecoder().decode(TouchInputPacket.self, from: payload) else { continue }
            if input.kind == "keyframe" {
                forceNextKeyframe = true
            } else {
                injectInput(input)
            }
        }
        clientsLock.lock()
        clientFds.removeAll { $0 == fd }
        clientsLock.unlock()
        Darwin.close(fd)
    }

    private func injectInput(_ input: TouchInputPacket) {
        let bounds = CGDisplayBounds(activeDisplayID)
        let nx = max(0.0, min(1.0, input.nx ?? 0.5))
        let ny = max(0.0, min(1.0, input.ny ?? 0.5))
        let pt = CGPoint(x: bounds.origin.x + nx * bounds.width, y: bounds.origin.y + ny * bounds.height)

        let source = CGEventSource(stateID: .hidSystemState)
        switch input.kind {
        case "down":
            isLeftMouseDown = true
            CGEvent(mouseEventSource: source, mouseType: .leftMouseDown, mouseCursorPosition: pt, mouseButton: .left)?.post(tap: .cghidEventTap)
        case "move":
            let mType: CGEventType = isLeftMouseDown ? .leftMouseDragged : .mouseMoved
            CGEvent(mouseEventSource: source, mouseType: mType, mouseCursorPosition: pt, mouseButton: .left)?.post(tap: .cghidEventTap)
        case "up":
            isLeftMouseDown = false
            CGEvent(mouseEventSource: source, mouseType: .leftMouseUp, mouseCursorPosition: pt, mouseButton: .left)?.post(tap: .cghidEventTap)
        case "rightClick":
            CGEvent(mouseEventSource: source, mouseType: .rightMouseDown, mouseCursorPosition: pt, mouseButton: .right)?.post(tap: .cghidEventTap)
            CGEvent(mouseEventSource: source, mouseType: .rightMouseUp, mouseCursorPosition: pt, mouseButton: .right)?.post(tap: .cghidEventTap)
        case "scroll":
            let dy = Int32((input.dy ?? 0.0) * 6.0)
            let dx = Int32((input.dx ?? 0.0) * 6.0)
            if let ev = CGEvent(scrollWheelEvent2Source: source, units: .pixel, wheelCount: 2, wheel1: dy, wheel2: dx, wheel3: 0) {
                ev.location = pt
                ev.post(tap: .cghidEventTap)
            }
        case "text":
            if let txt = input.text, !txt.isEmpty {
                let utf16 = Array(txt.utf16)
                if let down = CGEvent(keyboardEventSource: source, virtualKey: 0, keyDown: true),
                   let up = CGEvent(keyboardEventSource: source, virtualKey: 0, keyDown: false) {
                    down.keyboardSetUnicodeString(stringLength: utf16.count, unicodeString: utf16)
                    up.keyboardSetUnicodeString(stringLength: utf16.count, unicodeString: utf16)
                    down.post(tap: .cghidEventTap)
                    up.post(tap: .cghidEventTap)
                }
            }
        default:
            break
        }
    }
}
