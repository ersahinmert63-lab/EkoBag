import Foundation

struct AdbDevice: Identifiable, Hashable, Sendable {
    var id: String { serial }
    var serial: String
    var model: String
    var isOnline: Bool
}

enum ScrcpyBridge {
    static var adbPath: String {
        let sdkAdb = "\(NSHomeDirectory())/Library/Android/sdk/platform-tools/adb"
        if FileManager.default.isExecutableFile(atPath: sdkAdb) { return sdkAdb }
        if FileManager.default.isExecutableFile(atPath: "/opt/homebrew/bin/adb") { return "/opt/homebrew/bin/adb" }
        return "adb"
    }

    static var scrcpyPath: String {
        if FileManager.default.isExecutableFile(atPath: "/opt/homebrew/bin/scrcpy") { return "/opt/homebrew/bin/scrcpy" }
        return "scrcpy"
    }

    static func listDevices() -> [AdbDevice] {
        let out = run(executable: adbPath, args: ["devices", "-l"])
        var list: [AdbDevice] = []
        for line in out.split(separator: "\n").dropFirst() {
            let parts = line.split(whereSeparator: { $0.isWhitespace })
            guard parts.count >= 2 else { continue }
            let serial = String(parts[0])
            let state = String(parts[1])
            let modelPart = parts.first(where: { $0.hasPrefix("model:") })?.replacingOccurrences(of: "model:", with: "") ?? serial
            list.append(AdbDevice(serial: serial, model: modelPart.replacingOccurrences(of: "_", with: " "), isOnline: state == "device"))
        }
        return list
    }

    static func setupReverseTunnel(serial: String) -> Bool {
        let r1 = run(executable: adbPath, args: ["-s", serial, "reverse", "tcp:\(EkoPorts.controlTCP)", "tcp:\(EkoPorts.controlTCP)"])
        let r2 = run(executable: adbPath, args: ["-s", serial, "reverse", "tcp:\(EkoPorts.videoTCP)", "tcp:\(EkoPorts.videoTCP)"])
        return !r1.contains("error") && !r2.contains("error")
    }

    static func launchScrcpy(serial: String, title: String) {
        let proc = Process()
        proc.executableURL = URL(fileURLWithPath: scrcpyPath)
        proc.arguments = [
            "-s", serial,
            "--window-title", "EkoBağ · \(title)",
            "--max-fps=120",
            "--video-bit-rate=16M",
            "--stay-awake"
        ]
        var env = ProcessInfo.processInfo.environment
        let sdkTools = "\(NSHomeDirectory())/Library/Android/sdk/platform-tools"
        env["PATH"] = "\(sdkTools):/opt/homebrew/bin:\(env["PATH"] ?? "/usr/bin:/bin")"
        proc.environment = env
        try? proc.run()
    }

    private static func run(executable: String, args: [String]) -> String {
        let proc = Process()
        proc.executableURL = URL(fileURLWithPath: executable)
        proc.arguments = args
        let pipe = Pipe()
        proc.standardOutput = pipe
        proc.standardError = pipe
        do {
            try proc.run()
            proc.waitUntilExit()
            let data = pipe.fileHandleForReading.readDataToEndOfFile()
            return String(data: data, encoding: .utf8) ?? ""
        } catch {
            return "error: \(error.localizedDescription)"
        }
    }
}
