import SwiftUI
import AppKit
import UniformTypeIdentifiers

struct DashboardView: View {
    @ObservedObject var appState: EkoBagAppState

    private let bgColor = Color(red: 0.03, green: 0.04, blue: 0.07)
    private let cardColor = Color(red: 0.07, green: 0.08, blue: 0.13)
    private let pillColor = Color(red: 0.10, green: 0.12, blue: 0.19)
    private let amber = Color(red: 0.91, green: 0.67, blue: 0.30)
    private let indigo = Color(red: 0.43, green: 0.56, blue: 1.00)
    private let mint = Color(red: 0.20, green: 0.83, blue: 0.60)

    var body: some View {
        ZStack {
            bgColor.ignoresSafeArea()
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    headerSection
                    displaySection
                    HStack(alignment: .top, spacing: 14) {
                        devicesSection.frame(maxWidth: .infinity)
                        clipboardSection.frame(maxWidth: .infinity)
                    }
                    HStack(alignment: .top, spacing: 14) {
                        transferSection.frame(maxWidth: .infinity)
                        notificationsSection.frame(maxWidth: .infinity)
                    }
                }
                .padding(18)
            }
        }
        .preferredColorScheme(.dark)
        .frame(minWidth: 820, minHeight: 620)
    }

    private var headerSection: some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 8) {
                    Text("EkoBağ")
                        .font(.system(size: 24, weight: .bold))
                        .foregroundColor(.white)
                    Text("v1.0")
                        .font(.system(size: 11, weight: .bold, design: .monospaced))
                        .foregroundColor(amber)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(amber.opacity(0.18))
                        .cornerRadius(6)
                    Text(appState.localIPs.first ?? "Ağ aranıyor")
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundColor(mint)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(mint.opacity(0.14))
                        .cornerRadius(6)
                }
                Text("Mac + Oppo Find N5 + Xiaomi Pad 8 · Sanal Ekran & O+ Connect Köprüsü")
                    .font(.system(size: 12))
                    .foregroundColor(.white.opacity(0.68))
            }
            Spacer()
            HStack(spacing: 6) {
                Circle()
                    .fill(appState.isStreaming ? mint : amber)
                    .frame(width: 9, height: 9)
                Text(appState.isStreaming ? "\(appState.streamStatus) · \(appState.streamFps) FPS" : "Sunucu Aktif (:48201 / :48202)")
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundColor(.white.opacity(0.88))
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(pillColor)
            .cornerRadius(99)
        }
    }

    private var displaySection: some View {
        cardBox {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Label("Harici Ekran & Yansıtma (Xiaomi Pad 8)", systemImage: "display.2")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundColor(.white)
                    Spacer()
                    if !appState.screenCaptureGranted {
                        Button("Ekran Kaydı İzni Ver") {
                            appState.openScreenRecordingSettings()
                        }
                        .buttonStyle(.bordered)
                        .tint(.orange)
                    }
                    if !appState.accessibilityGranted {
                        Button("Erişilebilirlik İzni Ver") {
                            appState.openAccessibilitySettings()
                        }
                        .buttonStyle(.bordered)
                        .tint(indigo)
                    }
                }

                HStack(spacing: 12) {
                    Picker("Çözünürlük", selection: $appState.selectedPreset) {
                        ForEach(DisplayPreset.allCases) { p in
                            Text(p.rawValue).tag(p)
                        }
                    }
                    .frame(maxWidth: 270)

                    Picker("FPS", selection: $appState.selectedFps) {
                        Text("60 FPS").tag(60)
                        Text("90 FPS").tag(90)
                        Text("120 FPS").tag(120)
                    }
                    .frame(maxWidth: 130)

                    Picker("Bitrate", selection: $appState.selectedBitrate) {
                        Text("10 Mbps").tag(10)
                        Text("14 Mbps").tag(14)
                        Text("20 Mbps").tag(20)
                        Text("28 Mbps").tag(28)
                    }
                    .frame(maxWidth: 140)
                    Spacer()
                }

                HStack {
                    Button {
                        appState.startVirtualSecondDisplay()
                    } label: {
                        Label("Mac 2. Ekranı Başlat (Genişletilmiş)", systemImage: "rectangle.badge.plus")
                            .font(.system(size: 12.5, weight: .bold))
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(amber)

                    Button {
                        appState.startMainMirror()
                    } label: {
                        Label("Ana Ekranı Yansıt", systemImage: "rectangle.on.rectangle")
                            .font(.system(size: 12.5, weight: .semibold))
                    }
                    .buttonStyle(.bordered)
                    .tint(indigo)

                    Spacer()

                    if appState.isStreaming || appState.virtualDisplay.isActive {
                        Button(role: .destructive) {
                            appState.stopDisplayStream()
                        } label: {
                            Label("Yayını Durdur", systemImage: "stop.fill")
                                .font(.system(size: 12.5, weight: .bold))
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(.red)
                    }
                }

                if let err = appState.lastError {
                    Text(err)
                        .font(.system(size: 11.5))
                        .foregroundColor(.red.opacity(0.92))
                }
            }
        }
    }

    private var devicesSection: some View {
        cardBox {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Label("Bağlı Cihazlar & USB Tüneli", systemImage: "laptopcomputer.and.iphone")
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundColor(.white)
                    Spacer()
                    Button("Yenile") {
                        appState.refreshAdbDevices()
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                }

                if appState.peers.isEmpty {
                    Text("Ağda cihaz bekleniyor… (Android'de EkoBağ uygulamasını açın)")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.55))
                } else {
                    ForEach(appState.peers) { peer in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(peer.name) · \(peer.platformLabelTr)")
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundColor(.white)
                                Text("\(peer.ipAddress) · Pil %\(peer.battery)\(peer.charging ? " ⚡" : "")")
                                    .font(.system(size: 11, design: .monospaced))
                                    .foregroundColor(.white.opacity(0.6))
                            }
                            Spacer()
                            Text(peer.isConnected ? "Bağlı" : "Keşfedildi")
                                .font(.system(size: 10.5, weight: .bold))
                                .foregroundColor(peer.isConnected ? mint : amber)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background((peer.isConnected ? mint : amber).opacity(0.15))
                                .cornerRadius(99)
                        }
                        .padding(9)
                        .background(pillColor)
                        .cornerRadius(10)
                    }
                }

                if !appState.adbDevices.isEmpty {
                    Divider().opacity(0.25)
                    Text("USB Kablolu Cihazlar (ADB)")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundColor(.white.opacity(0.75))
                    ForEach(appState.adbDevices) { dev in
                        HStack {
                            VStack(alignment: .leading, spacing: 1) {
                                Text(dev.model)
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundColor(.white)
                                Text(dev.serial)
                                    .font(.system(size: 10, design: .monospaced))
                                    .foregroundColor(.white.opacity(0.5))
                            }
                            Spacer()
                            Button("USB Tüneli") {
                                appState.enableUsbTunnel(for: dev)
                            }
                            .controlSize(.small)
                            .buttonStyle(.bordered)
                            .tint(mint)
                            Button("scrcpy Aç") {
                                ScrcpyBridge.launchScrcpy(serial: dev.serial, title: dev.model)
                            }
                            .controlSize(.small)
                            .buttonStyle(.borderedProminent)
                            .tint(indigo)
                        }
                        .padding(8)
                        .background(pillColor)
                        .cornerRadius(10)
                    }
                }
            }
        }
    }

    private var clipboardSection: some View {
        cardBox {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Label("Ortak Pano & Hızlı Link", systemImage: "doc.on.clipboard")
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundColor(.white)
                    Spacer()
                    Button("Mac Panosunu Gönder") {
                        if let text = NSPasteboard.general.string(forType: .string) {
                            appState.sendClipboard(text)
                        }
                    }
                    .controlSize(.small)
                    .buttonStyle(.bordered)
                    .tint(amber)
                }

                HStack {
                    TextField("https://… link gönder", text: $appState.urlDraft)
                        .textFieldStyle(.roundedBorder)
                    Button("Gönder") {
                        appState.sendURL(appState.urlDraft)
                        appState.urlDraft = ""
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(indigo)
                }

                if appState.clipboardHistory.isEmpty {
                    Text("Kopyalanan metinler Mac ↔ Oppo Find N5 ↔ Xiaomi Pad 8 arasında otomatik eşitlenir.")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.55))
                } else {
                    ForEach(appState.clipboardHistory.prefix(4)) { item in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.senderName)
                                .font(.system(size: 10, weight: .bold))
                                .foregroundColor(amber)
                            Text(item.text)
                                .font(.system(size: 11.5))
                                .foregroundColor(.white.opacity(0.88))
                                .lineLimit(2)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(8)
                        .background(pillColor)
                        .cornerRadius(9)
                    }
                }
            }
        }
    }

    private var transferSection: some View {
        cardBox {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Label("Dosya Aktarımı", systemImage: "arrow.up.arrow.down.circle")
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundColor(.white)
                    Spacer()
                    Button("Klasörü Aç") {
                        appState.openDownloadsFolder()
                    }
                    .controlSize(.small)
                    .buttonStyle(.bordered)
                    Button("Dosya Gönder") {
                        appState.pickAndSendFiles()
                    }
                    .controlSize(.small)
                    .buttonStyle(.borderedProminent)
                    .tint(mint)
                }

                ZStack {
                    RoundedRectangle(cornerRadius: 12)
                        .strokeBorder(style: StrokeStyle(lineWidth: 1.5, dash: [6]))
                        .foregroundColor(appState.isDropTargeted ? mint : .white.opacity(0.22))
                        .frame(height: 54)
                    Text("Dosyaları bağlı cihazlara göndermek için buraya sürükleyip bırakın")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.6))
                }
                .onDrop(of: [UTType.fileURL], isTargeted: $appState.isDropTargeted) { providers in
                    for p in providers {
                        _ = p.loadObject(ofClass: URL.self) { url, _ in
                            if let url {
                                Task { @MainActor in appState.sendFile(url: url) }
                            }
                        }
                    }
                    return true
                }

                ForEach(appState.transfers.prefix(4)) { rec in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text("\(rec.incoming ? "↓" : "↑") \(rec.fileName)")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundColor(.white)
                                .lineLimit(1)
                            Spacer()
                            Text(rec.isCompleted ? "Tamam" : "%\(Int(rec.progress * 100))")
                                .font(.system(size: 10.5, weight: .bold))
                                .foregroundColor(rec.isCompleted ? mint : amber)
                        }
                        ProgressView(value: rec.progress)
                            .tint(rec.isCompleted ? mint : amber)
                    }
                    .padding(7)
                    .background(pillColor)
                    .cornerRadius(9)
                }
            }
        }
    }

    private var notificationsSection: some View {
        cardBox {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Label("Telefon Bildirimleri", systemImage: "bell.badge")
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundColor(.white)
                    Spacer()
                    if !appState.notifications.isEmpty {
                        Button("Temizle") {
                            appState.notifications.removeAll()
                        }
                        .controlSize(.small)
                        .buttonStyle(.bordered)
                    }
                }
                if appState.notifications.isEmpty {
                    Text("Oppo Find N5 / Xiaomi Pad 8 bildirimleri burada canlı görünür.")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.55))
                } else {
                    ForEach(appState.notifications.prefix(5)) { n in
                        VStack(alignment: .leading, spacing: 2) {
                            HStack {
                                Text(n.appName)
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundColor(indigo)
                                Spacer()
                                Text(n.senderName)
                                    .font(.system(size: 9.5))
                                    .foregroundColor(.white.opacity(0.45))
                            }
                            Text(n.title)
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundColor(.white)
                            Text(n.body)
                                .font(.system(size: 11))
                                .foregroundColor(.white.opacity(0.72))
                                .lineLimit(2)
                        }
                        .padding(8)
                        .background(pillColor)
                        .cornerRadius(9)
                    }
                }
            }
        }
    }

    private func cardBox<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        content()
            .padding(14)
            .background(cardColor)
            .cornerRadius(16)
            .overlay(
                RoundedRectangle(cornerRadius: 16)
                    .stroke(Color.white.opacity(0.10), lineWidth: 1)
            )
    }
}
