package com.antigravity.ekobag.model

enum class DeviceRole(val platform: String, val labelTr: String) {
    PAD("pad", "Tablet · Harici Ekran"),
    PHONE("phone", "Telefon · Ekosistem")
}

enum class DisplayPosition(val wireValue: String, val labelTr: String) {
    LEFT("left", "Sol"),
    RIGHT("right", "Sağ"),
    TOP("top", "Üst"),
    BOTTOM("bottom", "Alt");

    companion object {
        fun fromWire(value: String?): DisplayPosition =
            entries.firstOrNull { it.wireValue == value } ?: RIGHT
    }
}

enum class DisplayPreset(
    val labelTr: String,
    val subtitleTr: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateMbps: Int,
    val hiDPI: Boolean
) {
    USB_120_RETINA(
        labelTr = "USB-C 120 Hz Retina",
        subtitleTr = "2560×1708 · 45 Mbps · En Akıcı & Net",
        width = 2560,
        height = 1708,
        fps = 120,
        bitrateMbps = 45,
        hiDPI = true
    ),
    USB_3K_NET(
        labelTr = "USB-C Ultra Net 3K",
        subtitleTr = "2880×1920 · 50 Mbps · Maksimum Keskinlik",
        width = 2880,
        height = 1920,
        fps = 60,
        bitrateMbps = 50,
        hiDPI = true
    ),
    WIFI_SMOOTH(
        labelTr = "Wi-Fi Akıcı",
        subtitleTr = "1920×1280 · 18 Mbps · Kablosuz Dengeli",
        width = 1920,
        height = 1280,
        fps = 60,
        bitrateMbps = 18,
        hiDPI = false
    )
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
