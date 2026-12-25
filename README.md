# EkoBağ — Mac + Oppo Find N5 + Xiaomi Pad 8 Ekosistem Köprüsü

O+ Connect benzeri, sıfırdan geliştirilmiş özel **ekosistem ve harici ekran** paketi:

- **macOS (`macos/`)**: Swift 6.4.4, `CGVirtualDisplay` (gerçek 2. monitör), `ScreenCaptureKit`, donanımsal `VideoToolbox` H.264 kodlayıcı, `CGEvent` dokunmatik/klavye enjeksiyonu, 3'lü ortak pano, dosya transferi, bildirim akışı ve `scrcpy` / USB tünel köprüsü.
- **Android (`android/`)**: Kotlin + Jetpack Compose, hem **Xiaomi Pad 8** hem **Oppo Find N5** için tek uyarlanabilir APK (`com.antigravity.ekobag`), donanımsal `MediaCodec` H.264 alıcı, `MediaProjection` telefon ekran yayını, `NotificationListenerService` ve 120 FPS Türkçe arayüz.

## Hızlı Başlangıç

### macOS
```bash
cd macos
bash build_app.sh
open EkoBag.app
```

> İlk kullanımda macOS **Sistem Ayarları → Gizlilik ve Güvenlik** altından **Ekran Kaydı** (2. ekran yayını için) ve **Erişilebilirlik** (tabletten dokunmatik/fare kontrolü için) izinlerini açın.

### Android (Xiaomi Pad 8 ve Oppo Find N5)
```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Ayrıntılı tel protokolü için [PROTOCOL.md](PROTOCOL.md) dosyasına bakın.
