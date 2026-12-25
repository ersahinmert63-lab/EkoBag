package com.antigravity.ekobag.net

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import com.antigravity.ekobag.model.DeviceRole
import com.antigravity.ekobag.model.EkoPorts
import com.antigravity.ekobag.model.PeerDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class LanDiscovery(
    private val context: Context,
    private val selfId: String,
    private val selfName: String,
    private val roleProvider: () -> DeviceRole,
    private val onPeerSeen: (PeerDevice) -> Unit
) {
    private var listenJob: Job? = null
    private var beaconJob: Job? = null
    private var socket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start(scope: CoroutineScope) {
        stop()
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wm.createMulticastLock("ekobag_udp").apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        listenJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val sock = DatagramSocket(EkoPorts.DISCOVERY_UDP).apply {
                    reuseAddress = true
                    broadcast = true
                }
                socket = sock
                val buf = ByteArray(4096)
                while (isActive) {
                    val packet = DatagramPacket(buf, buf.size)
                    sock.receive(packet)
                    val jsonStr = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    val obj = JSONObject(jsonStr)
                    val peerId = obj.optString("id")
                    if (peerId.isBlank() || peerId == selfId) continue
                    val ip = packet.address?.hostAddress.orEmpty()
                    if (ip.isBlank()) continue
                    onPeerSeen(
                        PeerDevice(
                            id = peerId,
                            name = obj.optString("name", "Cihaz"),
                            platform = obj.optString("platform", "mac"),
                            ipAddress = ip,
                            controlPort = obj.optInt("controlPort", EkoPorts.CONTROL_TCP),
                            videoPort = obj.optInt("videoPort", EkoPorts.VIDEO_TCP),
                            phoneStreamPort = obj.optInt("phoneStreamPort", EkoPorts.PHONE_STREAM_TCP),
                            battery = obj.optInt("battery", 100),
                            charging = obj.optBoolean("charging", false),
                            lastSeenMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        beaconJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                runCatching { sendBeacon() }
                delay(2000L)
            }
        }
    }

    private fun sendBeacon() {
        val (bat, chg) = readBattery(context)
        val payload = JSONObject()
            .put("id", selfId)
            .put("name", selfName)
            .put("platform", roleProvider().platform)
            .put("controlPort", EkoPorts.CONTROL_TCP)
            .put("videoPort", EkoPorts.VIDEO_TCP)
            .put("phoneStreamPort", EkoPorts.PHONE_STREAM_TCP)
            .put("battery", bat)
            .put("charging", chg)
            .toString()
            .toByteArray(Charsets.UTF_8)

        DatagramSocket().use { s ->
            s.broadcast = true
            val packet = DatagramPacket(
                payload,
                payload.size,
                InetAddress.getByName("255.255.255.255"),
                EkoPorts.DISCOVERY_UDP
            )
            s.send(packet)
        }
    }

    fun stop() {
        listenJob?.cancel()
        beaconJob?.cancel()
        listenJob = null
        beaconJob = null
        runCatching { socket?.close() }
        socket = null
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }

    companion object {
        fun readBattery(context: Context): Pair<Int, Boolean> {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?: return 100 to false
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = ((level.toFloat() / scale.toFloat()) * 100f).toInt().coerceIn(0, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            return pct to charging
        }
    }
}
