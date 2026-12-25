package com.antigravity.ekobag.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.antigravity.ekobag.display.H264DisplayReceiver
import com.antigravity.ekobag.display.PhoneScreenSender
import com.antigravity.ekobag.display.VideoStreamStats
import com.antigravity.ekobag.model.ActiveDisplaySession
import com.antigravity.ekobag.model.ClipboardItem
import com.antigravity.ekobag.model.DeviceRole
import com.antigravity.ekobag.model.DisplayPosition
import com.antigravity.ekobag.model.DisplayPreset
import com.antigravity.ekobag.model.EkoPorts
import com.antigravity.ekobag.model.NotificationItem
import com.antigravity.ekobag.model.PeerDevice
import com.antigravity.ekobag.model.TransferItem
import com.antigravity.ekobag.net.EcosystemClient
import com.antigravity.ekobag.net.LanDiscovery
import com.antigravity.ekobag.service.EkoSyncService
import com.antigravity.ekobag.service.NotificationBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class EkoBagUiState(
    val role: DeviceRole = DeviceRole.PAD,
    val selectedPreset: DisplayPreset = DisplayPreset.USB_120_RETINA,
    val displayPosition: DisplayPosition = DisplayPosition.RIGHT,
    val peers: List<PeerDevice> = emptyList(),
    val isConnected: Boolean = false,
    val connectedHost: String? = null,
    val manualHostIp: String = "",
    val clipboardHistory: List<ClipboardItem> = emptyList(),
    val notifications: List<NotificationItem> = emptyList(),
    val transfers: List<TransferItem> = emptyList(),
    val statusMessage: String = "Bağlantı bekleniyor (USB kablo takın veya Wi-Fi'dan seçin)",
    val activeDisplay: ActiveDisplaySession? = null,
    val videoStats: VideoStreamStats = VideoStreamStats(),
    val isSharingOwnScreen: Boolean = false,
    val phoneShareStatus: String = "Hazır",
    val notificationAccessEnabled: Boolean = false
) {
    val isUsbConnected: Boolean
        get() = isConnected && (connectedHost == "127.0.0.1" || connectedHost == "localhost")

    val connectionTypeLabel: String
        get() = when {
            isUsbConnected -> "USB-C Yüksek Hızlı · 45–50 Mbps Retina Hazır"
            isConnected -> "Wi-Fi Bağlı · ${connectedHost.orEmpty()}"
            else -> statusMessage
        }
}

class EkoBagViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("ekobag_prefs", Context.MODE_PRIVATE)

    private val selfId: String = prefs.getString("self_id", null)?.takeIf { it.isNotBlank() }
        ?: UUID.randomUUID().toString().also { prefs.edit().putString("self_id", it).apply() }

    private val selfName: String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Cihaz"

    private val initialRole: DeviceRole = run {
        val saved = prefs.getString("device_role", null)
        DeviceRole.entries.firstOrNull { it.name == saved } ?: run {
            val isTablet = application.resources.configuration.smallestScreenWidthDp >= 600
            if (isTablet) DeviceRole.PAD else DeviceRole.PHONE
        }
    }

    private val _uiState = MutableStateFlow(
        EkoBagUiState(
            role = initialRole,
            displayPosition = DisplayPosition.fromWire(prefs.getString("display_position", "right")),
            manualHostIp = prefs.getString("last_host_ip", "").orEmpty(),
            notificationAccessEnabled = isNotificationServiceEnabled(application)
        )
    )
    val uiState: StateFlow<EkoBagUiState> = _uiState.asStateFlow()

    val displayReceiver = H264DisplayReceiver { stats ->
        _uiState.update { it.copy(videoStats = stats) }
    }

    private val phoneSender = PhoneScreenSender { active, msg ->
        _uiState.update { it.copy(isSharingOwnScreen = active, phoneShareStatus = msg) }
        if (!active) EkoSyncService.stop(getApplication())
    }

    private val discovery = LanDiscovery(
        context = application,
        selfId = selfId,
        selfName = selfName,
        roleProvider = { _uiState.value.role },
        onPeerSeen = { peer -> upsertPeer(peer) }
    )

    private val client = EcosystemClient(
        context = application,
        selfId = selfId,
        selfName = selfName,
        roleProvider = { _uiState.value.role },
        onClipboardReceived = { item ->
            _uiState.update { s ->
                val list = listOf(item) + s.clipboardHistory.filterNot { it.text == item.text }
                s.copy(clipboardHistory = list.take(20), statusMessage = "Pano güncellendi (${item.senderName})")
            }
        },
        onNotificationReceived = { item ->
            _uiState.update { s ->
                s.copy(notifications = (listOf(item) + s.notifications).take(40))
            }
        },
        onTransferUpdate = { rec ->
            _uiState.update { s ->
                val idx = s.transfers.indexOfFirst { it.id == rec.id }
                val updated = if (idx >= 0) {
                    s.transfers.toMutableList().apply { set(idx, rec) }
                } else {
                    listOf(rec) + s.transfers
                }
                s.copy(transfers = updated.take(30))
            }
        },
        onStatusMessage = { msg ->
            _uiState.update { it.copy(statusMessage = msg) }
        }
    )

    init {
        viewModelScope.launch {
            client.isConnected.collect { conn ->
                _uiState.update { it.copy(isConnected = conn) }
            }
        }
        viewModelScope.launch {
            client.connectedHost.collect { host ->
                _uiState.update { s ->
                    val autoPreset = when {
                        host == "127.0.0.1" || host == "localhost" -> {
                            if (s.selectedPreset == DisplayPreset.WIFI_SMOOTH) DisplayPreset.USB_120_RETINA else s.selectedPreset
                        }
                        host != null -> DisplayPreset.WIFI_SMOOTH
                        else -> s.selectedPreset
                    }
                    s.copy(connectedHost = host, selectedPreset = autoPreset)
                }
            }
        }
        viewModelScope.launch {
            NotificationBridge.events.collect { n ->
                client.sendNotification(viewModelScope, n.appName, n.title, n.body)
                _uiState.update { s ->
                    val item = NotificationItem(
                        id = "${System.currentTimeMillis()}-${n.appName}",
                        senderName = selfName,
                        appName = n.appName,
                        title = n.title,
                        body = n.body,
                        timestampMs = System.currentTimeMillis()
                    )
                    s.copy(notifications = (listOf(item) + s.notifications).take(40))
                }
            }
        }
        discovery.start(viewModelScope)
    }

    private fun upsertPeer(peer: PeerDevice) {
        _uiState.update { s ->
            val now = System.currentTimeMillis()
            val cleaned = s.peers.filter { now - it.lastSeenMs < 10_000L && it.id != peer.id }
            s.copy(peers = (listOf(peer) + cleaned).sortedBy { if (it.platform == "mac") 0 else 1 })
        }
        // Auto-connect to first discovered Mac if idle
        if (peer.platform == "mac" && !_uiState.value.isConnected && _uiState.value.connectedHost == null) {
            connectToHost(peer.ipAddress, peer.controlPort)
        }
    }

    fun refreshNotificationPermission() {
        _uiState.update {
            it.copy(notificationAccessEnabled = isNotificationServiceEnabled(getApplication()))
        }
    }

    fun setRole(role: DeviceRole) {
        prefs.edit().putString("device_role", role.name).apply()
        _uiState.update { it.copy(role = role, statusMessage = "Rol: ${role.labelTr}") }
    }

    fun setPreset(preset: DisplayPreset) {
        _uiState.update { it.copy(selectedPreset = preset) }
    }

    fun setDisplayPosition(position: DisplayPosition) {
        prefs.edit().putString("display_position", position.wireValue).apply()
        _uiState.update { it.copy(displayPosition = position) }
        if (_uiState.value.isConnected) {
            client.sendDisplayPosition(viewModelScope, position.wireValue)
        }
    }

    fun setManualHostIp(ip: String) {
        _uiState.update { it.copy(manualHostIp = ip) }
    }

    fun connectToHost(ip: String, port: Int = EkoPorts.CONTROL_TCP) {
        val clean = ip.trim()
        if (clean.isEmpty()) return
        prefs.edit().putString("last_host_ip", clean).apply()
        _uiState.update { it.copy(manualHostIp = clean) }
        client.connect(viewModelScope, clean, port)
    }

    fun disconnect() {
        client.disconnect()
        _uiState.update { it.copy(statusMessage = "Bağlantı kapatıldı") }
    }

    fun startMacDisplay(mode: String) {
        val state = _uiState.value
        val host = state.connectedHost ?: state.manualHostIp.trim().takeIf { it.isNotEmpty() }
            ?: state.peers.firstOrNull { it.platform == "mac" }?.ipAddress
        if (host.isNullOrBlank()) {
            _uiState.update { it.copy(statusMessage = "Önce Mac'e bağlanın veya IP girin") }
            return
        }
        val preset = state.selectedPreset
        if (state.isConnected) {
            client.sendDisplayCmd(
                scope = viewModelScope,
                action = if (mode == "virtual") "virtual" else "mirror",
                mode = mode,
                width = preset.width,
                height = preset.height,
                fps = preset.fps,
                bitrateMbps = preset.bitrateMbps,
                hiDPI = preset.hiDPI,
                position = state.displayPosition.wireValue
            )
        }
        viewModelScope.launch {
            delay(if (mode == "virtual") 950L else 350L)
            _uiState.update {
                it.copy(
                    activeDisplay = ActiveDisplaySession(
                        hostIp = host,
                        port = EkoPorts.VIDEO_TCP,
                        title = if (mode == "virtual") "Mac 2. Ekran" else "Mac Yansıtma",
                        mode = mode
                    )
                )
            }
        }
    }

    fun openPeerPhoneStream(peer: PeerDevice) {
        _uiState.update {
            it.copy(
                activeDisplay = ActiveDisplaySession(
                    hostIp = peer.ipAddress,
                    port = peer.phoneStreamPort,
                    title = peer.name,
                    mode = "phone"
                )
            )
        }
    }

    fun closeDisplaySession() {
        displayReceiver.stop()
        val session = _uiState.value.activeDisplay
        if (session != null && session.mode != "phone" && _uiState.value.isConnected) {
            client.sendDisplayCmd(viewModelScope, action = "stop")
        }
        _uiState.update { it.copy(activeDisplay = null, videoStats = VideoStreamStats()) }
    }

    fun startOwnScreenBroadcast(projection: MediaProjection) {
        val dm = getApplication<Application>().resources.displayMetrics
        EkoSyncService.start(getApplication())
        phoneSender.start(viewModelScope, projection, dm.widthPixels, dm.heightPixels, dm.densityDpi)
    }

    fun stopOwnScreenBroadcast() {
        phoneSender.stop()
        EkoSyncService.stop(getApplication())
    }

    fun sendCurrentClipboard() {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(getApplication())?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Pano boş") }
            return
        }
        client.sendClipboard(viewModelScope, text)
        val item = ClipboardItem("${System.currentTimeMillis()}", selfName, text, System.currentTimeMillis())
        _uiState.update { s ->
            s.copy(
                clipboardHistory = (listOf(item) + s.clipboardHistory.filterNot { it.text == text }).take(20),
                statusMessage = "Pano gönderildi"
            )
        }
    }

    fun sendUrl(url: String) {
        if (url.isBlank()) return
        client.sendOpenUrl(viewModelScope, url)
        _uiState.update { it.copy(statusMessage = "Link gönderildi") }
    }

    fun sendFiles(uris: List<Uri>) {
        uris.forEach { client.sendFile(viewModelScope, it) }
    }

    fun openReceivedFile(item: TransferItem) {
        val path = item.localPath ?: return
        val file = File(path)
        if (!file.exists()) return
        runCatching {
            val uri = FileProvider.getUriForFile(
                getApplication(),
                "${getApplication<Application>().packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(intent)
        }
    }

    fun clearNotifications() {
        _uiState.update { it.copy(notifications = emptyList()) }
    }

    private fun isNotificationServiceEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        return flat.contains(context.packageName)
    }

    override fun onCleared() {
        displayReceiver.stop()
        phoneSender.stop()
        client.disconnect()
        discovery.stop()
        super.onCleared()
    }
}
