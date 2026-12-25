package com.antigravity.ekobag.model

enum class DeviceRole(val platform: String, val labelTr: String) {
    PAD("pad", "Tablet · Harici Ekran"),
    PHONE("phone", "Telefon · Ekosistem")
}

enum class DisplayPreset(
    val labelTr: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateMbps: Int
) {
    PAD8_NET("Pad 8 Net (2560×1600 · 60 Hz)", 2560, 1600, 60, 16),
    SMOOTH_90("Akıcı (1920×1200 · 90 Hz)", 1920, 1200, 90, 16),
    ULTRA_120("Ultra (1600×1000 · 120 Hz)", 1600, 1000, 120, 18)
}

data class PeerDevice(
    val id: String,
    val name: String,
    val platform: String,
    val ipAddress: String,
    val controlPort: Int = EkoPorts.CONTROL_TCP,
    val videoPort: Int = EkoPorts.VIDEO_TCP,
    val phoneStreamPort: Int = EkoPorts.PHONE_STREAM_TCP,
    val battery: Int = 100,
    val charging: Boolean = false,
    val lastSeenMs: Long = System.currentTimeMillis()
) {
    val platformLabelTr: String
        get() = when (platform) {
            "mac" -> "Mac"
            "pad" -> "Tablet"
            "phone" -> "Telefon"
            else -> "Cihaz"
        }
}

data class ClipboardItem(
    val id: String,
    val senderName: String,
    val text: String,
    val timestampMs: Long
)

data class NotificationItem(
    val id: String,
    val senderName: String,
    val appName: String,
    val title: String,
    val body: String,
    val timestampMs: Long
)

data class TransferItem(
    val id: String,
    val fileName: String,
    val peerName: String,
    val totalBytes: Long,
    val doneBytes: Long,
    val incoming: Boolean,
    val completed: Boolean = false,
    val localPath: String? = null
) {
    val progress: Float
        get() = if (totalBytes <= 0L) {
            if (completed) 1f else 0f
        } else {
            (doneBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        }
}

data class ActiveDisplaySession(
    val hostIp: String,
    val port: Int,
    val title: String,
    val mode: String // virtual | mirror | phone
)

object EkoPorts {
    const val DISCOVERY_UDP = 48200
    const val CONTROL_TCP = 48201
    const val VIDEO_TCP = 48202
    const val PHONE_STREAM_TCP = 48203
}

object FrameType {
    const val HELLO: Byte = 0x01
    const val CLIPBOARD: Byte = 0x02
    const val NOTIFICATION: Byte = 0x03
    const val OPEN_URL: Byte = 0x04
    const val FILE_START: Byte = 0x05
    const val FILE_CHUNK: Byte = 0x06
    const val FILE_END: Byte = 0x07
    const val BATTERY_STATUS: Byte = 0x08
    const val DISPLAY_CMD: Byte = 0x09

    const val VIDEO_CONFIG: Byte = 0x10
    const val VIDEO_KEYFRAME: Byte = 0x11
    const val VIDEO_DELTA: Byte = 0x12
    const val VIDEO_META: Byte = 0x13
    const val TOUCH_INPUT: Byte = 0x20
}
