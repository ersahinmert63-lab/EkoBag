package com.antigravity.ekobag.display

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.view.Surface
import com.antigravity.ekobag.model.EkoPorts
import com.antigravity.ekobag.model.FrameType
import com.antigravity.ekobag.net.WireProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket

/**
 * Streams this Android device's screen (e.g. Oppo Find N5) directly over TCP :48203
 * using hardware H.264 MediaCodec so Xiaomi Pad 8 can view it without a Mac.
 */
class PhoneScreenSender(
    private val onStatus: (Boolean, String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var acceptJob: Job? = null
    private var encodeJob: Job? = null
    private val clients = mutableListOf<Socket>()
    private val clientsLock = Any()
    @Volatile private var cachedCsd: ByteArray? = null

    fun start(
        scope: CoroutineScope,
        projection: MediaProjection,
        width: Int,
        height: Int,
        dpi: Int
    ) {
        stop()
        val encW = ((width.coerceAtMost(1440)) / 16) * 16
        val encH = ((height.coerceAtMost(2400)) / 16) * 16

        runCatching {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 60)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()

            encoder = codec
            inputSurface = surface
            virtualDisplay = projection.createVirtualDisplay(
                "EkoBagPhoneShare",
                encW,
                encH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                null
            )

            acceptJob = scope.launch(Dispatchers.IO) {
                val ss = ServerSocket(EkoPorts.PHONE_STREAM_TCP).apply { reuseAddress = true }
                serverSocket = ss
                onStatus(true, "Telefon ekranı yayında (:${EkoPorts.PHONE_STREAM_TCP})")
                while (isActive) {
                    val c = runCatching { ss.accept() }.getOrNull() ?: break
                    c.tcpNoDelay = true
                    synchronized(clientsLock) { clients += c }
                    runCatching {
                        val out = c.getOutputStream()
                        val meta = JSONObject()
                            .put("width", encW)
                            .put("height", encH)
                            .put("fps", 60)
                            .put("mode", "phone")
                            .toString()
                            .toByteArray(Charsets.UTF_8)
                        WireProtocol.writeVideoFrame(out, FrameType.VIDEO_META, 0L, meta)
                        cachedCsd?.let { WireProtocol.writeVideoFrame(out, FrameType.VIDEO_CONFIG, 0L, it) }
                    }
                }
            }

            encodeJob = scope.launch(Dispatchers.IO) {
                val info = MediaCodec.BufferInfo()
                while (isActive) {
                    val outIdx = codec.dequeueOutputBuffer(info, 15_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val fmt = codec.outputFormat
                        val sps = fmt.getByteBuffer("csd-0")
                        val pps = fmt.getByteBuffer("csd-1")
                        if (sps != null && pps != null) {
                            val combined = ByteArray(sps.remaining() + pps.remaining())
                            sps.get(combined, 0, sps.remaining())
                            pps.get(combined, combined.size - pps.remaining(), pps.remaining())
                            cachedCsd = combined
                            broadcast(FrameType.VIDEO_CONFIG, 0L, combined)
                        }
                    } else if (outIdx >= 0) {
                        val buf = codec.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0) {
                            val bytes = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.get(bytes)
                            val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            val isKey = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                            when {
                                isConfig -> {
                                    cachedCsd = bytes
                                    broadcast(FrameType.VIDEO_CONFIG, info.presentationTimeUs, bytes)
                                }
                                isKey -> {
                                    val csd = cachedCsd
                                    val payload = if (csd != null) csd + bytes else bytes
                                    broadcast(FrameType.VIDEO_KEYFRAME, info.presentationTimeUs, payload)
                                }
                                else -> broadcast(FrameType.VIDEO_DELTA, info.presentationTimeUs, bytes)
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                }
            }
        }.onFailure { ex ->
            onStatus(false, "Yayın başlatılamadı: ${ex.localizedMessage}")
            stop()
        }
    }

    private fun broadcast(type: Byte, ptsUs: Long, payload: ByteArray) {
        val snapshot: List<Socket> = synchronized(clientsLock) { clients.toList() }
        if (snapshot.isEmpty()) return
        val dead = mutableListOf<Socket>()
        for (c in snapshot) {
            runCatching {
                val out: OutputStream = c.getOutputStream()
                WireProtocol.writeVideoFrame(out, type, ptsUs, payload)
            }.onFailure {
                dead += c
            }
        }
        if (dead.isNotEmpty()) {
            synchronized(clientsLock) { clients.removeAll(dead) }
            dead.forEach { runCatching { it.close() } }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        encodeJob?.cancel()
        acceptJob = null
        encodeJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        synchronized(clientsLock) {
            clients.forEach { runCatching { it.close() } }
            clients.clear()
        }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        encoder = null
        runCatching { inputSurface?.release() }
        inputSurface = null
        cachedCsd = null
        onStatus(false, "Yayın durduruldu")
    }
}
