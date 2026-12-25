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
        .frame(minWidth: 880, minHeight: 680)
    }

    private var headerSection: some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 8) {
                    Text("EkoBağ")
                        .font(.system(size: 24, weight: .bold))
                        .foregroundColor(.white)
                    Text("v1.2")
                        .font(.system(size: 11, weight: .bold, design: .monospaced))
                        .foregroundColor(amber)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(amber.opacity(0.18))
                        .cornerRadius(6)
                    Text("Wi-Fi: \(appState.localIPs.first ?? "Ağ aranıyor")")
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundColor(mint)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(mint.opacity(0.14))
                        .cornerRadius(6)
                }
                Text("Mac + Oppo Find N5 + Xiaomi Pad 8 · 3:2 Retina Sanal Ekran & Ekosistem")
                    .font(.system(size: 12))
                    .foregroundColor(.white.opacity(0.68))
            }
            Spacer()
            HStack(spacing: 6) {
                Circle()
                    .fill(appState.isStreaming ? mint : amber)
                    .frame(width: 9, height: 9)
                Text(statusBadgeText)
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundColor(.white.opacity(0.9))
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(pillColor)
            .cornerRadius(99)
        }
    }

    private var statusBadgeText: String {
        if appState.isStreaming {
            let link = appState.isUsbVideoConnected ? "USB-C" : "Wi-Fi"
            return "\(link) · \(appState.streamStatus) · \(appState.streamFps) FPS"
        }
        return "Sunucu Hazır (Bağlantı Bekliyor)"
    }

    private var displaySection: some View {
        cardBox {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 3) {
                        Label("Harici Ekran & Yansıtma (Xiaomi Pad 8)", systemImage: "display.2")
                            .font(.system(size: 14.5, weight: .bold))
                            .foregroundColor(.white)
                        Text("USB-C takılıyken 45–50 Mbps 3:2 Retina kalite ile sıfır gecikmeli akış sağlanır.")
                            .font(.system(size: 11.5))
                            .foregroundColor(.white.opacity(0.58))
                    }
                    Spacer()
                    HStack(spacing: 8) {
                        permissionPill(
                            label: appState.screenCaptureGranted ? "Ekran Kaydı Açık" : "Ekran Kaydı Gerekli",
                            granted: appState.screenCaptureGranted
                        ) { appState.openScreenRecordingSettings() }

                        permissionPill(
                            label: appState.accessibilityGranted ? "Erişilebilirlik Açık" : "Erişilebilirlik Gerekli",
                            granted: appState.accessibilityGranted
                        ) { appState.openAccessibilitySettings() }
                    }
                }

                HStack(alignment: .top, spacing: 16) {
                    // Left: Quality presets & fine tuning
                    VStack(alignment: .leading, spacing: 9) {
                        Text("Görüntü Kalitesi & Mod")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundColor(.white.opacity(0.75))

                        ForEach(DisplayPreset.allCases) { preset in
                            let selected = appState.selectedPreset == preset
                            Button {
                                appState.selectedPreset = preset
                            } label: {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(preset.rawValue)
                                            .font(.system(size: 12, weight: .bold))
                                            .foregroundColor(selected ? amber : .white)
                                        Text(preset.subtitleTr)
                                            .font(.system(size: 10.5))
                                            .foregroundColor(.white.opacity(0.58))
                                    }
                                    Spacer()
                                    if selected {
                                        Image(systemName: "checkmark.circle.fill")
                                            .foregroundColor(amber)
                                    }
                                }
                                .padding(.horizontal, 11)
                                .padding(.vertical, 8)
                                .background(selected ? amber.opacity(0.16) : pillColor)
                                .cornerRadius(10)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 10)
                                        .stroke(selected ? amber : Color.white.opacity(0.08), lineWidth: 1)
                                )
                            }
                            .buttonStyle(.plain)
                        }

                        HStack(spacing: 12) {
                            Picker("FPS", selection: $appState.selectedFps) {
                                Text("60 FPS").tag(60)
                                Text("90 FPS").tag(90)
                                Text("120 FPS").tag(120)
                            }
                            .frame(maxWidth: 130)

                            Picker("Bitrate", selection: $appState.selectedBitrate) {
                                Text("18 Mbps").tag(18)
                                Text("30 Mbps").tag(30)
                                Text("45 Mbps").tag(45)
                                Text("50 Mbps").tag(50)
                                Text("60 Mbps").tag(60)
                            }
                            .frame(maxWidth: 145)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    // Right: Interactive 4-Way Monitor Position Diagram
                    VStack(spacing: 8) {
                        Text("Tablet Mac'in Hangi Tarafında?")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundColor(.white.opacity(0.75))
                        Text("Fare, seçtiğiniz kenardan doğrudan tablete geçer.")
                            .font(.system(size: 10.5))
                            .foregroundColor(.white.opacity(0.52))

                        positionButton(.top)
                        HStack(spacing: 8) {
                            positionButton(.left)
                            VStack(spacing: 3) {
                                Image(systemName: "laptopcomputer")
                                    .font(.system(size: 18))
                                    .foregroundColor(.white.opacity(0.9))
                                Text("MacBook")
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundColor(.white.opacity(0.75))
                            }
                            .frame(width: 98, height: 60)
                            .background(Color.white.opacity(0.08))
                            .cornerRadius(10)
                            .overlay(
                                RoundedRectangle(cornerRadius: 10)
                                    .stroke(Color.white.opacity(0.2), lineWidth: 1)
                            )
                            positionButton(.right)
                        }
                        positionButton(.bottom)
                    }
                    .padding(12)
                    .background(pillColor.opacity(0.7))
                    .cornerRadius(12)
                }

                Divider().opacity(0.2)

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

    private func positionButton(_ pos: DisplayPosition) -> some View {
        let selected = appState.displayPosition == pos
        return Button {
            appState.setDisplayPosition(pos)
        } label: {
            HStack(spacing: 4) {
                Image(systemName: selected ? "ipad.landscape" : "rectangle")
                    .font(.system(size: 11))
                Text(pos.labelTr)
                    .font(.system(size: 11.5, weight: .bold))
            }
            .foregroundColor(selected ? Color(red: 0.05, green: 0.06, blue: 0.09) : .white.opacity(0.85))
            .frame(width: 78, height: 32)
            .background(selected ? amber : Color.white.opacity(0.08))
            .cornerRadius(8)
            .overlay(
                RoundedRectangle(cornerRadius: 8)
                    .stroke(selected ? amber : Color.white.opacity(0.16), lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }

    private func permissionPill(label: String, granted: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Image(systemName: granted ? "checkmark.shield.fill" : "exclamationmark.triangle.fill")
                    .font(.system(size: 11))
                Text(label)
                    .font(.system(size: 11, weight: .bold))
            }
            .foregroundColor(granted ? mint : .orange)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background((granted ? mint : .orange).opacity(0.14))
            .cornerRadius(99)
            .overlay(
                RoundedRectangle(cornerRadius: 99)
                    .stroke((granted ? mint : .orange).opacity(0.45), lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }

    private var devicesSection: some View {
        cardBox {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Label("Bağlı Cihazlar & USB Tüneli", systemImage: "laptopcomputer.and.iphone")
                            .font(.system(size: 13.5, weight: .bold))
                            .foregroundColor(.white)
                        Text("En yüksek netlik ve 50 Mbps için USB kablosu önerilir.")
                            .font(.system(size: 10.5))
                            .foregroundColor(.white.opacity(0.5))
                    }
                    Spacer()
                    Button("Yenile") {
                        appState.refreshAdbDevices()
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                }

                if appState.peers.isEmpty {
                    Text("Ağda cihaz bekleniyor… Android'de EkoBağ'ı açın.")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.55))
                } else {
                    ForEach(appState.peers) { peer in
                        let isUsb = peer.ipAddress == "127.0.0.1"
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(peer.name) · \(peer.platformLabelTr)")
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundColor(.white)
                                Text("\(isUsb ? "USB-C Kablo" : peer.ipAddress) · Pil %\(peer.battery)\(peer.charging ? " ⚡" : "")")
                                    .font(.system(size: 11, design: .monospaced))
                                    .foregroundColor(.white.opacity(0.6))
                            }
                            Spacer()
                            Text(peer.isConnected ? (isUsb ? "USB Bağlı" : "Wi-Fi Bağlı") : "Bulundu")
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
                    VStack(alignment: .leading, spacing: 2) {
                        Label("Ortak Pano & Hızlı Link", systemImage: "doc.on.clipboard")
                            .font(.system(size: 13.5, weight: .bold))
                            .foregroundColor(.white)
                        Text("Kopyalanan metinler 3 cihazda anında eşitlenir.")
                            .font(.system(size: 10.5))
                            .foregroundColor(.white.opacity(0.5))
                    }
                    Spacer()
                    Button("Panoyu Gönder") {
                        if let text = NSPasteboard.general.string(forType: .string) {
                            appState.sendClipboard(text)
                        }
                    }
                    .controlSize(.small)
                    .buttonStyle(.bordered)
                    .tint(amber)
                }

                HStack {
                    TextField("https://… telefona veya tablete link gönder", text: $appState.urlDraft)
                        .textFieldStyle(.roundedBorder)
                    Button("Gönder") {
                        appState.sendURL(appState.urlDraft)
                        appState.urlDraft = ""
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(indigo)
                }

                if appState.clipboardHistory.isEmpty {
                    Text("Henüz eşitlenen pano metni yok.")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.5))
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
                    VStack(alignment: .leading, spacing: 2) {
                        Label("Dosya Aktarımı", systemImage: "arrow.up.arrow.down.circle")
                            .font(.system(size: 13.5, weight: .bold))
                            .foregroundColor(.white)
                        Text("Alınan dosyalar İndirilenler/EkoBag klasörüne kaydedilir.")
                            .font(.system(size: 10.5))
                            .foregroundColor(.white.opacity(0.5))
                    }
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
                    VStack(alignment: .leading, spacing: 2) {
                        Label("Telefon Bildirimleri", systemImage: "bell.badge")
                            .font(.system(size: 13.5, weight: .bold))
                            .foregroundColor(.white)
                        Text("Oppo Find N5 / Xiaomi Pad 8 bildirim akışı.")
                            .font(.system(size: 10.5))
                            .foregroundColor(.white.opacity(0.5))
                    }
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
                    Text("Henüz bildirim gelmedi. Telefonda Bildirim Köprüsü iznini açabilirsiniz.")
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.5))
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
