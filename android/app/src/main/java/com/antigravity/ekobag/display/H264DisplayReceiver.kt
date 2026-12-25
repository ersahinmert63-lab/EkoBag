package com.antigravity.ekobag.display

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import com.antigravity.ekobag.model.FrameType
import com.antigravity.ekobag.net.WireProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer

data class VideoStreamStats(
    val connected: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val mode: String = "",
    val statusText: String = "Bağlanıyor…"
)

class H264DisplayReceiver(
    private val onStats: (VideoStreamStats) -> Unit
) {
    private var job: Job? = null
    private var socket: Socket? = null
    private var outStream: OutputStream? = null
    private var decoder: MediaCodec? = null
    private val writeLock = Any()

    private var streamW = 1920
    private var streamH = 1200
    private var streamMode = "virtual"
    private var isConfigured = false

    fun start(scope: CoroutineScope, hostIp: String, port: Int, surface: Surface) {
        stop()
        job = scope.launch(Dispatchers.IO) {
            var frameCount = 0
            var lastTick = System.currentTimeMillis()
            try {
                onStats(VideoStreamStats(statusText = "$hostIp:$port bağlanılıyor…"))
                val s = Socket()
                s.connect(InetSocketAddress(hostIp, port), 6000)
                s.tcpNoDelay = true
                socket = s
                outStream = s.getOutputStream()
                val input = DataInputStream(s.getInputStream())

                onStats(VideoStreamStats(connected = true, statusText = "Akış bekleniyor…"))
                sendTouchJson(JSONObject().put("kind", "keyframe"))

                val bufInfo = MediaCodec.BufferInfo()
                while (isActive) {
                    val (type, ptsUs, payload) = WireProtocol.readVideoFrame(input) ?: break
                    when (type) {
                        FrameType.VIDEO_META -> {
                            val obj = runCatching { JSONObject(String(payload, Charsets.UTF_8)) }.getOrNull()
                            if (obj != null) {
                                streamW = obj.optInt("width", streamW).coerceAtLeast(320)
                                streamH = obj.optInt("height", streamH).coerceAtLeast(240)
                                streamMode = obj.optString("mode", streamMode)
                                onStats(
                                    VideoStreamStats(
                                        connected = true,
                                        width = streamW,
                                        height = streamH,
                                        mode = streamMode,
                                        statusText = "${streamW}×${streamH}"
                                    )
                                )
                            }
                        }

                        FrameType.VIDEO_CONFIG -> {
                            ensureDecoder(surface, streamW, streamH, payload)
                        }

                        FrameType.VIDEO_KEYFRAME, FrameType.VIDEO_DELTA -> {
                            if (!isConfigured) {
                                ensureDecoder(surface, streamW, streamH, null)
                            }
                            val dec = decoder ?: continue
                            val inIdx = dec.dequeueInputBuffer(10_000L)
                            if (inIdx >= 0) {
                                val inBuf: ByteBuffer = dec.getInputBuffer(inIdx) ?: continue
                                inBuf.clear()
                                val copyLen = minOf(payload.size, inBuf.remaining())
                                inBuf.put(payload, 0, copyLen)
                                val flags = if (type == FrameType.VIDEO_KEYFRAME) {
                                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                                } else 0
                                dec.queueInputBuffer(inIdx, 0, copyLen, ptsUs, flags)
                            }
                            drainOutput(dec, bufInfo)

                            frameCount++
                            val now = System.currentTimeMillis()
                            if (now - lastTick >= 1000L) {
                                onStats(
                                    VideoStreamStats(
                                        connected = true,
                                        width = streamW,
                                        height = streamH,
                                        fps = frameCount,
                                        mode = streamMode,
                                        statusText = "${streamW}×${streamH} · $frameCount FPS"
                                    )
                                )
                                frameCount = 0
                                lastTick = now
                            }
                        }
                    }
                }
            } catch (ex: Exception) {
                onStats(VideoStreamStats(connected = false, statusText = "Akış hatası: ${ex.localizedMessage ?: "Bilinmiyor"}"))
            } finally {
                releaseInternal()
            }
        }
    }

    fun sendPointer(kind: String, nx: Float, ny: Float, dx: Float = 0f, dy: Float = 0f) {
        val obj = JSONObject()
            .put("kind", kind)
            .put("nx", nx.coerceIn(0f, 1f).toDouble())
            .put("ny", ny.coerceIn(0f, 1f).toDouble())
            .put("dx", dx.toDouble())
            .put("dy", dy.toDouble())
        sendTouchJson(obj)
    }

    fun sendText(text: String) {
        if (text.isEmpty()) return
        val obj = JSONObject()
            .put("kind", "text")
            .put("text", text)
        sendTouchJson(obj)
    }

    private fun sendTouchJson(obj: JSONObject) {
        val out = outStream ?: return
        val bytes = obj.toString().toByteArray(Charsets.UTF_8)
        Thread {
            synchronized(writeLock) {
                runCatching { WireProtocol.writeFrame(out, FrameType.TOUCH_INPUT, bytes) }
            }
        }.start()
    }

    private fun ensureDecoder(surface: Surface, width: Int, height: Int, csdBytes: ByteArray?) {
        runCatching {
            decoder?.stop()
            decoder?.release()
        }
        decoder = null
        isConfigured = false

        runCatching {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            format.setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (csdBytes != null && csdBytes.isNotEmpty()) {
                format.setByteBuffer("csd-0", ByteBuffer.wrap(csdBytes))
            }
            val dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            dec.configure(format, surface, null, 0)
            dec.start()
            decoder = dec
            isConfigured = true
        }
    }

    private fun drainOutput(dec: MediaCodec, info: MediaCodec.BufferInfo) {
        while (true) {
            val outIdx = dec.dequeueOutputBuffer(info, 0L)
            if (outIdx >= 0) {
                dec.releaseOutputBuffer(outIdx, true)
            } else {
                break
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        releaseInternal()
    }

    private fun releaseInternal() {
        isConfigured = false
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        decoder = null
        runCatching { outStream?.close() }
        runCatching { socket?.close() }
        outStream = null
        socket = null
    }
}
