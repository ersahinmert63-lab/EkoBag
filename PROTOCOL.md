# EkoBağ İletişim Protokolü (v1.0)

Mac (`EkoBag.app`), **Xiaomi Pad 8** ve **Oppo Find N5** arasındaki yerel ağ / USB-C (`adb reverse`) haberleşmesi üç sade kanal üzerinden yürütülür:

## 1. Keşif (UDP `:48200`)
Her cihaz 2 saniyede bir `255.255.255.255:48200` adresine UTF-8 JSON yayınlar:
```json
{
  "id": "uuid",
  "name": "MacBook Pro / Xiaomi Pad 8 / Oppo Find N5",
  "platform": "mac | pad | phone",
  "controlPort": 48201,
  "videoPort": 48202,
  "phoneStreamPort": 48203,
  "battery": 95,
  "charging": true
}
```

## 2. Ekosistem Kontrol & Transfer (TCP `:48201`)
Tüm paketler: `[uint32 BE length][uint8 type][payload]` (`length = 1 + payload.size`).

| Kod | Ad | Payload |
| --- | --- | --- |
| `0x01` | `HELLO` | JSON `{id, name, platform, battery, charging}` |
| `0x02` | `CLIPBOARD` | JSON `{senderId, senderName, text, timestampMs}` |
| `0x03` | `NOTIFICATION` | JSON `{senderId, senderName, appName, title, body, timestampMs}` |
| `0x04` | `OPEN_URL` | JSON `{senderId, url}` |
| `0x05` | `FILE_START` | JSON `{id, name, size, mime, senderId, senderName}` |
| `0x06` | `FILE_CHUNK` | `[uint16 BE idLen][id UTF-8][raw bytes]` |
| `0x07` | `FILE_END` | JSON `{id, status}` |
| `0x08` | `BATTERY_STATUS` | JSON `{senderId, battery, charging}` |
| `0x09` | `DISPLAY_CMD` | JSON `{action, mode, width, height, fps, bitrateMbps}` |

## 3. Düşük Gecikmeli H.264 Ekran Akışı (TCP `:48202` Mac / `:48203` Oppo)
Sunucu → İstemci: `[uint32 BE length][uint8 type][int64 BE ptsUs][payload]`.

| Kod | Ad | İçerik |
| --- | --- | --- |
| `0x10` | `CONFIG` | Annex-B (`00 00 00 01`) SPS + PPS |
| `0x11` | `KEYFRAME` | Annex-B SPS + PPS + IDR |
| `0x12` | `DELTA` | Annex-B P-frame |
| `0x13` | `META` | JSON `{width, height, fps, mode}` |

İstemci → Sunucu (Dokunmatik / Trackpad / Klavye):
`[uint32 BE length][uint8 0x20][UTF-8 JSON {kind, nx, ny, dx, dy, text}]`
- `kind`: `down | move | up | rightClick | scroll | text | keyframe`
- `nx`, `ny`: `0.0–1.0` arası normalize edilmiş ekran koordinatı.
