package com.realitywar.ar.net

import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.Vec3
import java.net.Inet4Address
import java.net.NetworkInterface

data class DiscoveredLanRoom(
    val roomCode: String,
    val hostIp: String,
    val port: Int,
    val hostName: String,
    val mode: GameMode,
    val playerCount: Int,
    val maxPlayers: Int,
    val lastSeenMs: Long
)

data class NetPlayerState(
    val id: String,
    val name: String,
    val team: TeamSide,
    val slotIndex: Int,
    val weaponId: String,
    var hp: Int,
    val maxHp: Int,
    var kills: Int,
    var deaths: Int,
    var score: Int,
    var respawnSec: Float,
    var isCalibrated: Boolean,
    var targetSharedPos: Vec3,
    var renderSharedPos: Vec3,
    var sharedForward: Vec3,
    var hitFlash: Float = 0f
) {
    val isAlive: Boolean get() = hp > 0 && respawnSec <= 0f
}

data class NetLaserEvent(
    val startShared: Vec3,
    val endShared: Vec3,
    val weaponId: String,
    val r: Float,
    val g: Float,
    val b: Float,
    val width: Float,
    val isHit: Boolean,
    val isKill: Boolean,
    val hitPosShared: Vec3?
)

data class LobbySnapshot(
    val roomCode: String,
    val mode: GameMode,
    val started: Boolean,
    val hostId: String,
    val players: List<NetPlayerState>,
    val blueScore: Int,
    val redScore: Int,
    val timeRemainingSec: Int
)

object NetUtils {
    const val DEFAULT_WS_PORT = 8765
    const val DEFAULT_UDP_PORT = 8766

    fun getLocalIpv4Address(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            var fallback = "127.0.0.1"
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        // Prefer Wi-Fi / Hotspot interfaces (wlan0, ap0, swlan0)
                        if (name.contains("wlan") || name.contains("ap") || name.contains("wifi")) {
                            return ip
                        }
                        fallback = ip
                    }
                }
            }
            return fallback
        } catch (_: Throwable) {
            return "127.0.0.1"
        }
    }
}
