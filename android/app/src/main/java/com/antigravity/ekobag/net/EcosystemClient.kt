package com.antigravity.ekobag.net

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import com.antigravity.ekobag.model.ClipboardItem
import com.antigravity.ekobag.model.DeviceRole
import com.antigravity.ekobag.model.EkoPorts
import com.antigravity.ekobag.model.FrameType
import com.antigravity.ekobag.model.NotificationItem
import com.antigravity.ekobag.model.TransferItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class EcosystemClient(
    private val context: Context,
    private val selfId: String,
    private val selfName: String,
    private val roleProvider: () -> DeviceRole,
    private val onClipboardReceived: (ClipboardItem) -> Unit,
    private val onNotificationReceived: (NotificationItem) -> Unit,
    private val onTransferUpdate: (TransferItem) -> Unit,
    private val onStatusMessage: (String) -> Unit
) {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _connectedHost = MutableStateFlow<String?>(null)
    val connectedHost: StateFlow<String?> = _connectedHost.asStateFlow()

    private var socket: Socket? = null
    private var outStream: OutputStream? = null
    private val writeLock = Any()
    private var connJob: Job? = null
    private var batteryJob: Job? = null
    private var lastSyncedClipboard = ""

    private data class IncomingFile(
        val id: String,
        val name: String,
        val peerName: String,
        val totalSize: Long,
        val file: File,
        val out: FileOutputStream,
        var done: Long = 0L
    )
    private val incomingFiles = mutableMapOf<String, IncomingFile>()

    fun connect(scope: CoroutineScope, hostIp: String, port: Int = EkoPorts.CONTROL_TCP) {
        disconnect()
        val target = hostIp.trim()
        if (target.isEmpty()) return

        connJob = scope.launch(Dispatchers.IO) {
            try {
                onStatusMessage("$target bağlanılıyor…")
                val s = Socket()
                s.connect(InetSocketAddress(target, port), 5000)
                s.tcpNoDelay = true
                socket = s
                val out = s.getOutputStream()
                outStream = out
                val input = DataInputStream(s.getInputStream())

                _isConnected.value = true
                _connectedHost.value = target
                onStatusMessage("Bağlandı: $target")

                val (bat, chg) = LanDiscovery.readBattery(context)
                val hello = JSONObject()
                    .put("id", selfId)
                    .put("name", selfName)
                    .put("platform", roleProvider().platform)
                    .put("controlPort", EkoPorts.CONTROL_TCP)
                    .put("videoPort", EkoPorts.VIDEO_TCP)
                    .put("phoneStreamPort", EkoPorts.PHONE_STREAM_TCP)
                    .put("battery", bat)
                    .put("charging", chg)
                sendFrame(FrameType.HELLO, hello.toString().toByteArray(Charsets.UTF_8))

                batteryJob = launch {
                    while (isActive && _isConnected.value) {
                        delay(30_000L)
                        val (b, c) = LanDiscovery.readBattery(context)
                        val json = JSONObject()
                            .put("senderId", selfId)
                            .put("battery", b)
                            .put("charging", c)
                        sendFrame(FrameType.BATTERY_STATUS, json.toString().toByteArray(Charsets.UTF_8))
                    }
                }

                while (isActive) {
                    val frame = WireProtocol.readFrame(input) ?: break
                    handleFrame(frame)
                }
            } catch (ex: Exception) {
                onStatusMessage("Bağlantı kesildi: ${ex.localizedMessage ?: "Bilinmiyor"}")
            } finally {
                cleanupSocket()
            }
        }
    }

    fun disconnect() {
        connJob?.cancel()
        batteryJob?.cancel()
        connJob = null
        batteryJob = null
        cleanupSocket()
    }

    private fun cleanupSocket() {
        _isConnected.value = false
        _connectedHost.value = null
        runCatching { outStream?.close() }
        runCatching { socket?.close() }
        outStream = null
        socket = null
        synchronized(incomingFiles) {
            incomingFiles.values.forEach { runCatching { it.out.close() } }
            incomingFiles.clear()
        }
    }

    private fun handleFrame(frame: WireProtocol.Frame) {
        when (frame.type) {
            FrameType.CLIPBOARD -> {
                val obj = runCatching { JSONObject(String(frame.payload, Charsets.UTF_8)) }.getOrNull() ?: return
                val text = obj.optString("text")
                if (text.isBlank() || text == lastSyncedClipboard) return
                lastSyncedClipboard = text
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("EkoBağ", text))
                onClipboardReceived(
                    ClipboardItem(
                        id = "${obj.optLong("timestampMs")}-${text.take(12)}",
                        senderName = obj.optString("senderName", "Mac"),
                        text = text,
                        timestampMs = obj.optLong("timestampMs", System.currentTimeMillis())
                    )
                )
            }

            FrameType.NOTIFICATION -> {
                val obj = runCatching { JSONObject(String(frame.payload, Charsets.UTF_8)) }.getOrNull() ?: return
                onNotificationReceived(
                    NotificationItem(
                        id = "${obj.optLong("timestampMs")}-${obj.optString("appName")}",
                        senderName = obj.optString("senderName", "Telefon"),
                        appName = obj.optString("appName", "Uygulama"),
                        title = obj.optString("title"),
                        body = obj.optString("body"),
                        timestampMs = obj.optLong("timestampMs", System.currentTimeMillis())
                    )
                )
            }

            FrameType.OPEN_URL -> {
                val obj = runCatching { JSONObject(String(frame.payload, Charsets.UTF_8)) }.getOrNull() ?: return
                val url = obj.optString("url")
                if (url.isNotBlank()) {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                }
            }

            FrameType.FILE_START -> {
                val obj = runCatching { JSONObject(String(frame.payload, Charsets.UTF_8)) }.getOrNull() ?: return
                val id = obj.optString("id")
                val name = obj.optString("name", "dosya").replace('/', '_')
                val size = obj.optLong("size", 0L)
                val sender = obj.optString("senderName", "Mac")
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                    "EkoBag"
                ).apply { mkdirs() }
                val outFile = uniqueFile(dir, name)
                val fos = FileOutputStream(outFile)
                synchronized(incomingFiles) {
                    incomingFiles[id] = IncomingFile(id, name, sender, size, outFile, fos)
                }
                onTransferUpdate(
                    TransferItem(id, name, sender, size, 0L, incoming = true, completed = false, localPath = outFile.absolutePath)
                )
            }

            FrameType.FILE_CHUNK -> {
                if (frame.payload.size < 2) return
                val idLen = ByteBuffer.wrap(frame.payload, 0, 2).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF
                if (frame.payload.size < 2 + idLen) return
                val id = String(frame.payload, 2, idLen, Charsets.UTF_8)
                val entry = synchronized(incomingFiles) { incomingFiles[id] } ?: return
                val chunkOffset = 2 + idLen
                val chunkLen = frame.payload.size - chunkOffset
                entry.out.write(frame.payload, chunkOffset, chunkLen)
                entry.done += chunkLen.toLong()
                onTransferUpdate(
                    TransferItem(
                        id = id,
                        fileName = entry.name,
                        peerName = entry.peerName,
                        totalBytes = entry.totalSize,
                        doneBytes = entry.done,
                        incoming = true,
                        completed = false,
                        localPath = entry.file.absolutePath
                    )
                )
            }

            FrameType.FILE_END -> {
                val obj = runCatching { JSONObject(String(frame.payload, Charsets.UTF_8)) }.getOrNull() ?: return
                val id = obj.optString("id")
                val entry = synchronized(incomingFiles) { incomingFiles.remove(id) } ?: return
                runCatching { entry.out.flush(); entry.out.close() }
                onTransferUpdate(
                    TransferItem(
                        id = id,
                        fileName = entry.name,
                        peerName = entry.peerName,
                        totalBytes = entry.totalSize,
                        doneBytes = entry.done,
                        incoming = true,
                        completed = true,
                        localPath = entry.file.absolutePath
                    )
                )
                onStatusMessage("Alındı: ${entry.name}")
            }
        }
    }

    fun sendClipboard(scope: CoroutineScope, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        lastSyncedClipboard = clean
        val payload = JSONObject()
            .put("senderId", selfId)
            .put("senderName", selfName)
            .put("text", clean)
            .put("timestampMs", System.currentTimeMillis())
        scope.launch(Dispatchers.IO) {
            sendFrame(FrameType.CLIPBOARD, payload.toString().toByteArray(Charsets.UTF_8))
        }
    }

    fun sendNotification(scope: CoroutineScope, appName: String, title: String, body: String) {
        if (!_isConnected.value) return
        val payload = JSONObject()
            .put("senderId", selfId)
            .put("senderName", selfName)
            .put("appName", appName)
            .put("title", title)
            .put("body", body)
            .put("timestampMs", System.currentTimeMillis())
        scope.launch(Dispatchers.IO) {
            sendFrame(FrameType.NOTIFICATION, payload.toString().toByteArray(Charsets.UTF_8))
        }
    }

    fun sendOpenUrl(scope: CoroutineScope, url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val payload = JSONObject()
            .put("senderId", selfId)
            .put("url", normalized)
        scope.launch(Dispatchers.IO) {
            sendFrame(FrameType.OPEN_URL, payload.toString().toByteArray(Charsets.UTF_8))
        }
    }

    fun sendDisplayCmd(
        scope: CoroutineScope,
        action: String,
        mode: String = "virtual",
        width: Int = 2560,
        height: Int = 1708,
        fps: Int = 120,
        bitrateMbps: Int = 45,
        hiDPI: Boolean = true,
        position: String = "right"
    ) {
        val payload = JSONObject()
            .put("action", action)
            .put("mode", mode)
            .put("width", width)
            .put("height", height)
            .put("fps", fps)
            .put("bitrateMbps", bitrateMbps)
            .put("hiDPI", hiDPI)
            .put("position", position)
        scope.launch(Dispatchers.IO) {
            sendFrame(FrameType.DISPLAY_CMD, payload.toString().toByteArray(Charsets.UTF_8))
        }
    }

    fun sendDisplayPosition(scope: CoroutineScope, position: String) {
        val payload = JSONObject()
            .put("action", "position")
            .put("position", position)
        scope.launch(Dispatchers.IO) {
            sendFrame(FrameType.DISPLAY_CMD, payload.toString().toByteArray(Charsets.UTF_8))
        }
    }

    fun sendFile(scope: CoroutineScope, uri: Uri) {
        scope.launch(Dispatchers.IO) {
            if (!_isConnected.value) {
                onStatusMessage("Dosya göndermek için önce Mac'e bağlanın")
                return@launch
            }
            val (name, size) = queryFileMeta(uri)
            val id = UUID.randomUUID().toString()
            val startJson = JSONObject()
                .put("id", id)
                .put("name", name)
                .put("size", size)
                .put("mime", context.contentResolver.getType(uri) ?: "application/octet-stream")
                .put("senderId", selfId)
                .put("senderName", selfName)
            sendFrame(FrameType.FILE_START, startJson.toString().toByteArray(Charsets.UTF_8))

            val idBytes = id.toByteArray(Charsets.UTF_8)
            val idHeader = ByteBuffer.allocate(2 + idBytes.size).order(ByteOrder.BIG_ENDIAN)
                .putShort(idBytes.size.toShort())
                .put(idBytes)
                .array()

            var sent = 0L
            onTransferUpdate(TransferItem(id, name, _connectedHost.value ?: "Mac", size, 0L, incoming = false))
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    val payload = ByteArray(idHeader.size + read)
                    System.arraycopy(idHeader, 0, payload, 0, idHeader.size)
                    System.arraycopy(buf, 0, payload, idHeader.size, read)
                    sendFrame(FrameType.FILE_CHUNK, payload)
                    sent += read.toLong()
                    onTransferUpdate(TransferItem(id, name, _connectedHost.value ?: "Mac", size, sent, incoming = false))
                }
            }
            val endJson = JSONObject().put("id", id).put("status", "ok")
            sendFrame(FrameType.FILE_END, endJson.toString().toByteArray(Charsets.UTF_8))
            onTransferUpdate(TransferItem(id, name, _connectedHost.value ?: "Mac", size, sent, incoming = false, completed = true))
            onStatusMessage("Gönderildi: $name")
        }
    }

    private fun sendFrame(type: Byte, payload: ByteArray) {
        val out = outStream ?: return
        synchronized(writeLock) {
            runCatching { WireProtocol.writeFrame(out, type, payload) }
        }
    }

    private fun queryFileMeta(uri: Uri): Pair<String, Long> {
        var name = "dosya_${System.currentTimeMillis()}"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nIdx >= 0) name = c.getString(nIdx) ?: name
                if (sIdx >= 0) size = c.getLong(sIdx)
            }
        }
        return name to size
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists()) {
            f = File(dir, "${stem}_$i$ext")
            i++
        }
        return f
    }
}
