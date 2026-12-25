package com.realitywar.ar.net

import android.content.Context
import android.net.wifi.WifiManager
import com.realitywar.ar.combat.GameMode
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class LanRoomBroadcaster {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    fun start(
        roomCodeProvider: () -> String,
        hostNameProvider: () -> String,
        modeProvider: () -> GameMode,
        playerCountProvider: () -> Int
    ) {
        if (!running.compareAndSet(false, true)) return
        thread = Thread {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                while (running.get()) {
                    try {
                        val ip = NetUtils.getLocalIpv4Address()
                        if (ip != "127.0.0.1") {
                            val json = JSONObject().apply {
                                put("app", "REALITY_WAR_AR")
                                put("room", roomCodeProvider())
                                put("ip", ip)
                                put("port", NetUtils.DEFAULT_WS_PORT)
                                put("host", hostNameProvider())
                                put("mode", modeProvider().name)
                                put("count", playerCountProvider())
                                put("max", 6)
                            }
                            val bytes = json.toString().toByteArray(Charsets.UTF_8)
                            val packet = DatagramPacket(bytes, bytes.size, broadcastAddr, NetUtils.DEFAULT_UDP_PORT)
                            socket.send(packet)
                        }
                    } catch (_: Throwable) { }
                    Thread.sleep(900L)
                }
            } catch (_: Throwable) {
            } finally {
                try { socket?.close() } catch (_: Throwable) { }
            }
        }.apply {
            name = "RW-LanBroadcaster"
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
        thread = null
    }
}

class LanRoomScanner(
    private val context: Context? = null,
    private val onRoomsUpdated: (List<DiscoveredLanRoom>) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val rooms = ConcurrentHashMap<String, DiscoveredLanRoom>()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        rooms.clear()
        acquireMulticastLock()

        Thread {
            try {
                val sock = DatagramSocket(NetUtils.DEFAULT_UDP_PORT).apply {
                    reuseAddress = true
                    soTimeout = 900
                }
                socket = sock
                val buf = ByteArray(1024)
                while (running.get()) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        sock.receive(packet)
                        val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val obj = JSONObject(msg)
                        if (obj.optString("app") == "REALITY_WAR_AR") {
                            val roomCode = obj.optString("room")
                            val ip = packet.address.hostAddress ?: obj.optString("ip")
                            val mode = try {
                                GameMode.valueOf(obj.optString("mode"))
                            } catch (_: Exception) { GameMode.SQUAD_TEAM_3V3 }
                            val room = DiscoveredLanRoom(
                                roomCode = roomCode,
                                hostIp = ip,
                                port = obj.optInt("port", NetUtils.DEFAULT_WS_PORT),
                                hostName = obj.optString("host", "HOST"),
                                mode = mode,
                                playerCount = obj.optInt("count", 1),
                                maxPlayers = obj.optInt("max", 6),
                                lastSeenMs = System.currentTimeMillis()
                            )
                            rooms["$ip:$roomCode"] = room
                        }
                    } catch (_: Throwable) { }

                    val now = System.currentTimeMillis()
                    rooms.entries.removeIf { now - it.value.lastSeenMs > 4500L }
                    onRoomsUpdated(rooms.values.sortedBy { it.roomCode })
                }
            } catch (_: Throwable) {
            } finally {
                try { socket?.close() } catch (_: Throwable) { }
                releaseMulticastLock()
            }
        }.apply {
            name = "RW-LanScanner"
            isDaemon = true
            start()
        }
    }

    private fun acquireMulticastLock() {
        try {
            val wm = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wm?.createMulticastLock("RealityWarAR-LAN")
            lock?.setReferenceCounted(false)
            lock?.acquire()
            multicastLock = lock
        } catch (_: Throwable) { }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Throwable) { }
        multicastLock = null
    }

    fun stop() {
        running.set(false)
        try { socket?.close() } catch (_: Throwable) { }
        socket = null
        releaseMulticastLock()
    }
}
