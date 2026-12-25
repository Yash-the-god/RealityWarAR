package com.realitywar.ar.net

import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.Vec3
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.random.Random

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

/**
 * Encodes a Host's real Wi-Fi / Hotspot LAN IPv4 into a short 6-character shareable Room Code
 * (e.g. "H4K9M2") so friends NEVER have to type IP addresses — just type the code and join!
 */
object RoomCodeCodec {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // 32 unambiguous chars

    fun encodeLanIpToRoomCode(ip: String): String {
        val parts = ip.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) {
            return "R" + encodeBits(Random.nextLong(0, 1L shl 25), 5)
        }
        val (a, b, c, d) = parts
        val salt = Random.nextInt(0, 512).toLong() // 9-bit random room salt

        return when {
            a == 192 && b == 168 -> {
                val packed = (c.toLong() shl 17) or (d.toLong() shl 9) or salt
                "H" + encodeBits(packed, 5)
            }
            a == 172 && b in 16..31 -> {
                val packed = ((b - 16).toLong() shl 21) or (c.toLong() shl 13) or (d.toLong() shl 5) or (salt and 31L)
                "S" + encodeBits(packed, 5)
            }
            a == 10 -> {
                val packed = (b.toLong() shl 22) or (c.toLong() shl 14) or (d.toLong() shl 6) or (salt and 63L)
                "T" + encodeBits(packed, 6)
            }
            else -> {
                val packed = (a.toLong() shl 24) or (b.toLong() shl 16) or (c.toLong() shl 8) or d.toLong()
                "Z" + encodeBits(packed, 7)
            }
        }
    }

    fun decodeRoomCodeToLanIp(rawCode: String): String? {
        val clean = rawCode.uppercase().replace("-", "").replace(" ", "").trim()
        if (clean.length < 6) return null
        val prefix = clean[0]
        val body = clean.substring(1)
        val packed = decodeBits(body) ?: return null

        return when (prefix) {
            'H' -> if (body.length == 5) {
                val c = ((packed shr 17) and 0xFF).toInt()
                val d = ((packed shr 9) and 0xFF).toInt()
                "192.168.$c.$d"
            } else null
            'S' -> if (body.length == 5) {
                val b = 16 + ((packed shr 21) and 0xF).toInt()
                val c = ((packed shr 13) and 0xFF).toInt()
                val d = ((packed shr 5) and 0xFF).toInt()
                "172.$b.$c.$d"
            } else null
            'T' -> if (body.length == 6) {
                val b = ((packed shr 22) and 0xFF).toInt()
                val c = ((packed shr 14) and 0xFF).toInt()
                val d = ((packed shr 6) and 0xFF).toInt()
                "10.$b.$c.$d"
            } else null
            'Z' -> if (body.length == 7) {
                val a = ((packed shr 24) and 0xFF).toInt()
                val b = ((packed shr 16) and 0xFF).toInt()
                val c = ((packed shr 8) and 0xFF).toInt()
                val d = (packed and 0xFF).toInt()
                "$a.$b.$c.$d"
            } else null
            else -> null
        }
    }

    private fun encodeBits(value: Long, charCount: Int): String {
        val sb = StringBuilder(charCount)
        for (i in charCount - 1 downTo 0) {
            val idx = ((value shr (i * 5)) and 31L).toInt()
            sb.append(ALPHABET[idx])
        }
        return sb.toString()
    }

    private fun decodeBits(str: String): Long? {
        var acc = 0L
        for (ch in str) {
            val idx = ALPHABET.indexOf(ch)
            if (idx < 0) return null
            acc = (acc shl 5) or idx.toLong()
        }
        return acc
    }
}

object NetUtils {
    const val DEFAULT_WS_PORT = 8765
    const val DEFAULT_UDP_PORT = 8766

    /**
     * Strictly filters out cellular 464XLAT dummy IPs (192.0.0.x), link-local (169.254.x.x),
     * and mobile data interfaces (rmnet/ccmni/clat) so Android Hotspot & Wi-Fi IPs are always chosen!
     */
    fun getLocalIpv4Address(): String {
        var bestIp = "127.0.0.1"
        var bestScore = -1
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return bestIp
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                if (name.contains("rmnet") || name.contains("ccmni") || name.contains("clat") ||
                    name.contains("tun") || name.contains("dummy") || name.contains("pdp")
                ) continue

                val isWifiOrAp = name.contains("wlan") || name.contains("ap") ||
                    name.contains("swlan") || name.contains("wifi") || name.contains("softap")

                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                    val ip = addr.hostAddress ?: continue

                    // Skip 464XLAT (192.0.0.x), link-local (169.254.x.x), CGNAT (100.64.x.x)
                    if (ip.startsWith("192.0.0.") || ip.startsWith("169.254.") || ip.startsWith("127.")) continue

                    val is192168 = ip.startsWith("192.168.")
                    val is10 = ip.startsWith("10.")
                    val is172Priv = ip.startsWith("172.") && (ip.split(".").getOrNull(1)?.toIntOrNull() in 16..31)

                    val score = when {
                        isWifiOrAp && is192168 -> 100
                        isWifiOrAp && (is10 || is172Priv) -> 90
                        is192168 -> 75
                        is10 || is172Priv -> 60
                        else -> 10
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestIp = ip
                    }
                }
            }
        } catch (_: Throwable) { }
        return bestIp
    }

    fun hasLanWifiOrHotspot(): Boolean = getLocalIpv4Address() != "127.0.0.1"
}
