#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
echo "==> Swift Release derlemesi başlatılıyor…"
swift build -c release

APP_DIR="EkoBag.app"
rm -rf "$APP_DIR"
mkdir -p "$APP_DIR/Contents/MacOS" "$APP_DIR/Contents/Resources"

cp ".build/release/EkoBagMac" "$APP_DIR/Contents/MacOS/EkoBagMac"
chmod +x "$APP_DIR/Contents/MacOS/EkoBagMac"

cat > "$APP_DIR/Contents/Info.plist" << 'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleName</key>
    <string>EkoBağ</string>
    <key>CFBundleDisplayName</key>
    <string>EkoBağ</string>
    <key>CFBundleIdentifier</key>
    <string>com.antigravity.ekobag.mac</string>
    <key>CFBundleVersion</key>
    <string>3</string>
    <key>CFBundleShortVersionString</key>
    <string>1.2.0</string>
    <key>CFBundleExecutable</key>
    <string>EkoBagMac</string>
    <key>CFBundlePackageType</key>
    <string>APPL</string>
    <key>LSMinimumSystemVersion</key>
    <string>14.0</string>
    <key>NSHighResolutionCapable</key>
    <true/>
    <key>LSUIElement</key>
    <false/>
    <key>NSScreenCaptureUsageDescription</key>
    <string>EkoBağ, Mac ekranınızı veya sanal 2. ekranı Xiaomi Pad 8 tabletinize düşük gecikmeyle aktarmak için Ekran Kaydı izni ister.</string>
    <key>NSLocalNetworkUsageDescription</key>
    <string>EkoBağ, aynı Wi-Fi ağındaki Oppo Find N5 ve Xiaomi Pad 8 cihazlarınızı bulmak ve bağlamak için yerel ağ izni ister.</string>
</dict>
</plist>
EOF

# Prefer persistent local certificate so macOS TCC permissions survive rebuilds!
if security find-certificate -c "EkoBag Local Dev" "$HOME/Library/Keychains/login.keychain-db" >/dev/null 2>&1; then
    echo "==> Sabit yerel sertifika ile imzalanıyor: EkoBag Local Dev"
    codesign --force --deep --sign "EkoBag Local Dev" --identifier com.antigravity.ekobag.mac "$APP_DIR"
else
    IDENTITY=$(security find-identity -v -p codesigning 2>/dev/null | awk -F'"' '/"/{print $2; exit}')
    if [ -n "${IDENTITY:-}" ]; then
        echo "==> İmzalama uygulanıyor: $IDENTITY"
        codesign --force --deep --sign "$IDENTITY" "$APP_DIR"
    else
        echo "==> Ad-hoc imzalama uygulanıyor…"
        codesign --force --deep --sign - "$APP_DIR"
        echo "==> Eski TCC izin kayıtları temizleniyor…"
        tccutil reset ScreenCapture com.antigravity.ekobag.mac 2>/dev/null || true
        tccutil reset Accessibility com.antigravity.ekobag.mac 2>/dev/null || true
    fi
fi
echo "==> Hazır: $(pwd)/$APP_DIR"
