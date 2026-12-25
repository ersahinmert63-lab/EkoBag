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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
    private var readerJob: Job? = null
    private var drainThread: Thread? = null
    private var inputThread: Thread? = null
    private val running = AtomicBoolean(false)

    private var socket: Socket? = null
    private var outStream: OutputStream? = null
    @Volatile private var decoder: MediaCodec? = null
    private val decoderLock = Any()

    // Single ordered pointer/input queue with move coalescing (zero thread spawn per move!)
    private val touchQueue = LinkedBlockingQueue<JSONObject>(64)

    @Volatile private var streamW = 1920
    @Volatile private var streamH = 1200
    @Volatile private var streamMode = "virtual"
    private var configuredW = 0
    private var configuredH = 0
    private var lastCsdBytes: ByteArray? = null
    private var isConfigured = false
    private val renderedFrames = AtomicInteger(0)

    fun start(scope: CoroutineScope, hostIp: String, port: Int, surface: Surface) {
        stop()
        running.set(true)
        touchQueue.clear()
        renderedFrames.set(0)

        readerJob = scope.launch(Dispatchers.IO) {
            try {
                onStats(VideoStreamStats(statusText = "$hostIp:$port bağlanılıyor…"))
                val s = Socket()
                s.receiveBufferSize = 2 * 1024 * 1024
                s.sendBufferSize = 256 * 1024
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(hostIp, port), 6000)
                socket = s
                val out = s.getOutputStream()
                outStream = out
                val input = DataInputStream(s.getInputStream())

                startInputWriterThread(out)
                startOutputDrainThread()

                onStats(VideoStreamStats(connected = true, statusText = "Akış bekleniyor…"))
                enqueueTouch(JSONObject().put("kind", "keyframe"))

                while (isActive && running.get()) {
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
                            // CRITICAL FIX: only reconfigure MediaCodec if resolution or SPS/PPS actually changed!
                            val changed = !isConfigured ||
                                configuredW != streamW ||
                                configuredH != streamH ||
                                lastCsdBytes == null ||
                                !payload.contentEquals(lastCsdBytes)
                            if (changed) {
                                ensureDecoder(surface, streamW, streamH, payload)
                            }
                        }

                        FrameType.VIDEO_KEYFRAME, FrameType.VIDEO_DELTA -> {
                            if (!isConfigured) {
                                ensureDecoder(surface, streamW, streamH, null)
                            }
                            val dec = decoder ?: continue
                            try {
                                val inIdx = dec.dequeueInputBuffer(8_000L)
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
                            } catch (_: IllegalStateException) {
                                // Decoder is being reconfigured
                            }
                        }
                    }
                }
            } catch (ex: Exception) {
                if (running.get()) {
                    onStats(VideoStreamStats(connected = false, statusText = "Akış hatası: ${ex.localizedMessage ?: "Bilinmiyor"}"))
                }
            } finally {
                releaseInternal()
            }
        }
    }

    private fun startOutputDrainThread() {
        drainThread = Thread({
            val info = MediaCodec.BufferInfo()
            var lastTick = System.currentTimeMillis()
            while (running.get()) {
                val dec = decoder
                if (dec == null) {
                    try { Thread.sleep(5) } catch (_: InterruptedException) { break }
                    continue
                }
                try {
                    val outIdx = dec.dequeueOutputBuffer(info, 8_000L)
                    if (outIdx >= 0) {
                        // Immediately render frame to Surface with zero buffering delay
                        dec.releaseOutputBuffer(outIdx, true)
                        renderedFrames.incrementAndGet()
                    }
                } catch (_: IllegalStateException) {
                    try { Thread.sleep(5) } catch (_: InterruptedException) { break }
                }

                val now = System.currentTimeMillis()
                if (now - lastTick >= 1000L) {
                    val fps = renderedFrames.getAndSet(0)
                    onStats(
                        VideoStreamStats(
                            connected = true,
                            width = streamW,
                            height = streamH,
                            fps = fps,
                            mode = streamMode,
                            statusText = "${streamW}×${streamH} · $fps FPS"
                        )
                    )
                    lastTick = now
                }
            }
        }, "EkoBag-VideoDrain").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
    }

    private fun startInputWriterThread(out: OutputStream) {
        inputThread = Thread({
            while (running.get()) {
                val obj = try {
                    touchQueue.poll(100, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: continue
                runCatching {
                    val bytes = obj.toString().toByteArray(Charsets.UTF_8)
                    WireProtocol.writeFrame(out, FrameType.TOUCH_INPUT, bytes)
                }
            }
        }, "EkoBag-TouchWriter").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
    }

    fun sendPointer(kind: String, nx: Float, ny: Float, dx: Float = 0f, dy: Float = 0f) {
        val obj = JSONObject()
            .put("kind", kind)
            .put("nx", nx.coerceIn(0f, 1f).toDouble())
            .put("ny", ny.coerceIn(0f, 1f).toDouble())
            .put("dx", dx.toDouble())
            .put("dy", dy.toDouble())
        enqueueTouch(obj)
    }

    fun sendText(text: String) {
        if (text.isEmpty()) return
        enqueueTouch(JSONObject().put("kind", "text").put("text", text))
    }

    private fun enqueueTouch(obj: JSONObject) {
        if (!running.get()) return
        val kind = obj.optString("kind")
        // Coalesce stale intermediate move events for sub-2ms cursor response
        if (kind == "move" && touchQueue.size >= 1) {
            val iter = touchQueue.iterator()
            while (iter.hasNext()) {
                if (iter.next().optString("kind") == "move") {
                    iter.remove()
                }
            }
        }
        if (!touchQueue.offer(obj) && kind == "move") {
            touchQueue.poll()
            touchQueue.offer(obj)
        }
    }

    private fun ensureDecoder(surface: Surface, width: Int, height: Int, csdBytes: ByteArray?) {
        synchronized(decoderLock) {
            val old = decoder
            decoder = null
            isConfigured = false
            runCatching { old?.stop() }
            runCatching { old?.release() }

            runCatching {
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
                format.setInteger(MediaFormat.KEY_PRIORITY, 0)
                format.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
                format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4 * 1024 * 1024)
                if (csdBytes != null && csdBytes.isNotEmpty()) {
                    format.setByteBuffer("csd-0", ByteBuffer.wrap(csdBytes))
                }
                val dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                dec.configure(format, surface, null, 0)
                dec.start()
                decoder = dec
                configuredW = width
                configuredH = height
                lastCsdBytes = csdBytes?.copyOf()
                isConfigured = true
            }
        }
    }

    fun stop() {
        running.set(false)
        readerJob?.cancel()
        readerJob = null
        releaseInternal()
    }

    private fun releaseInternal() {
        running.set(false)
        drainThread?.interrupt()
        drainThread = null
        inputThread?.interrupt()
        inputThread = null
        synchronized(decoderLock) {
            isConfigured = false
            configuredW = 0
            configuredH = 0
            lastCsdBytes = null
            val old = decoder
            decoder = null
            runCatching { old?.stop() }
            runCatching { old?.release() }
        }
        runCatching { outStream?.close() }
        runCatching { socket?.close() }
        outStream = null
        socket = null
        touchQueue.clear()
    }
}
