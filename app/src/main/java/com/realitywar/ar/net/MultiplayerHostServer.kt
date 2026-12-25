package com.realitywar.ar.net

import com.realitywar.ar.combat.CombatEngine
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.Vec3
import com.realitywar.ar.combat.WeaponRepository
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Authoritative 2-6 Player Game Server embedded directly inside the Host Android phone.
 * Validates fire rate, weapon stats, 3D raycast hits, 500 HP damage, 3s respawn,
 * and Team 3v3 / FFA scores at 20Hz.
 */
class MultiplayerHostServer(
    val roomCode: String,
    @Volatile var mode: GameMode,
    port: Int = NetUtils.DEFAULT_WS_PORT
) : WebSocketServer(InetSocketAddress(port)) {

    private data class ServerPlayer(
        val id: String,
        val conn: WebSocket,
        var name: String,
        var team: TeamSide,
        val slotIndex: Int,
        var weaponId: String = WeaponRepository.weapons.first().id,
        var hp: Int = CombatEngine.MAX_PLAYER_HP,
        var kills: Int = 0,
        var deaths: Int = 0,
        var score: Int = 0,
        var respawnSec: Float = 0f,
        var isCalibrated: Boolean = false,
        var pos: Vec3 = Vec3(0f, 0f, 0f),
        var fwd: Vec3 = Vec3(0f, 0f, -1f),
        var lastFireMs: Long = 0L
    ) {
        val isAlive: Boolean get() = hp > 0 && respawnSec <= 0f
    }

    private val playersBySocket = ConcurrentHashMap<WebSocket, ServerPlayer>()
    private val playersById = ConcurrentHashMap<String, ServerPlayer>()
    private val tickExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    @Volatile var hostPlayerId: String = ""
    @Volatile var matchStarted: Boolean = false
    @Volatile var blueScore: Int = 0
    @Volatile var redScore: Int = 0
    @Volatile var matchTimeRemaining: Float = 180f

    init {
        isReuseAddr = true
        connectionLostTimeout = 15
    }

    fun playerCount(): Int = playersById.size

    fun startHostMatch() {
        synchronized(this) {
            matchStarted = true
            blueScore = 0
            redScore = 0
            matchTimeRemaining = 180f
            for (p in playersById.values) {
                p.hp = CombatEngine.MAX_PLAYER_HP
                p.kills = 0
                p.deaths = 0
                p.score = 0
                p.respawnSec = 0f
            }
        }
        broadcastJson(JSONObject().apply {
            put("type", "MATCH_START")
            put("roomCode", roomCode)
            put("mode", mode.name)
        })
        broadcastStateSnapshot()
    }

    override fun onStart() {
        tickExecutor.scheduleAtFixedRate({ serverTick(0.05f) }, 50L, 50L, TimeUnit.MILLISECONDS)
    }

    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        // Wait for JOIN message
    }

    override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
        val removed = playersBySocket.remove(conn) ?: return
        playersById.remove(removed.id)
        broadcastKillFeed("${removed.name} DISCONNECTED")
        broadcastStateSnapshot()
    }

    override fun onError(conn: WebSocket?, ex: Exception) {
        // Ignore transient socket drop errors
    }

    override fun onMessage(conn: WebSocket, message: String) {
        try {
            val obj = JSONObject(message)
            when (obj.optString("type")) {
                "JOIN" -> handleJoin(conn, obj)
                "TEAM_SWITCH" -> handleTeamSwitch(conn, obj)
                "START_MATCH" -> {
                    val p = playersBySocket[conn]
                    if (p != null && p.id == hostPlayerId) startHostMatch()
                }
                "POSE" -> handlePose(conn, obj)
                "CALIBRATED" -> {
                    playersBySocket[conn]?.isCalibrated = obj.optBoolean("value", true)
                }
                "FIRE" -> handleAuthoritativeFire(conn, obj)
                "PING" -> {
                    safeSend(conn, JSONObject().apply {
                        put("type", "PONG")
                        put("t", obj.optLong("t", 0L))
                    })
                }
            }
        } catch (_: Throwable) { }
    }

    private fun handleJoin(conn: WebSocket, obj: JSONObject) {
        val requestedRoom = obj.optString("roomCode", "")
        if (requestedRoom.isNotEmpty() && requestedRoom != roomCode) {
            safeSend(conn, JSONObject().apply {
                put("type", "ERROR")
                put("msg", "Room code mismatch! Host room is $roomCode")
            })
            conn.close()
            return
        }
        if (playersById.size >= 6) {
            safeSend(conn, JSONObject().apply {
                put("type", "ERROR")
                put("msg", "Room is full (max 6 players)")
            })
            conn.close()
            return
        }

        val id = UUID.randomUUID().toString().substring(0, 8)
        val name = obj.optString("name", "AGENT").take(14).uppercase()
        val weaponId = obj.optString("weaponId", WeaponRepository.weapons.first().id)
        val requestedTeam = try {
            TeamSide.valueOf(obj.optString("team", TeamSide.BLUE.name))
        } catch (_: Exception) { TeamSide.BLUE }

        val assignedTeam = if (mode == GameMode.SQUAD_FFA) {
            TeamSide.NONE
        } else {
            val blueCount = playersById.values.count { it.team == TeamSide.BLUE }
            val redCount = playersById.values.count { it.team == TeamSide.RED }
            when {
                requestedTeam == TeamSide.BLUE && blueCount < 3 -> TeamSide.BLUE
                requestedTeam == TeamSide.RED && redCount < 3 -> TeamSide.RED
                blueCount <= redCount -> TeamSide.BLUE
                else -> TeamSide.RED
            }
        }

        val usedSlots = playersById.values.map { it.slotIndex }.toSet()
        val slot = (0..5).firstOrNull { it !in usedSlots } ?: playersById.size

        val player = ServerPlayer(
            id = id,
            conn = conn,
            name = name,
            team = assignedTeam,
            slotIndex = slot,
            weaponId = weaponId
        )
        playersBySocket[conn] = player
        playersById[id] = player
        if (hostPlayerId.isEmpty()) hostPlayerId = id

        safeSend(conn, JSONObject().apply {
            put("type", "WELCOME")
            put("playerId", id)
            put("slotIndex", slot)
            put("team", assignedTeam.name)
            put("roomCode", roomCode)
            put("mode", mode.name)
            put("isHost", id == hostPlayerId)
            put("started", matchStarted)
        })

        broadcastStateSnapshot()
    }

    private fun handleTeamSwitch(conn: WebSocket, obj: JSONObject) {
        val p = playersBySocket[conn] ?: return
        if (mode != GameMode.SQUAD_TEAM_3V3) return
        val desired = try {
            TeamSide.valueOf(obj.optString("team"))
        } catch (_: Exception) { return }
        if (desired == TeamSide.BLUE || desired == TeamSide.RED) {
            val count = playersById.values.count { it.team == desired }
            if (count < 3) {
                p.team = desired
                broadcastStateSnapshot()
            }
        }
    }

    private fun handlePose(conn: WebSocket, obj: JSONObject) {
        val p = playersBySocket[conn] ?: return
        p.pos = Vec3(
            obj.optDouble("px", 0.0).toFloat(),
            obj.optDouble("py", 0.0).toFloat(),
            obj.optDouble("pz", 0.0).toFloat()
        )
        p.fwd = Vec3(
            obj.optDouble("fx", 0.0).toFloat(),
            obj.optDouble("fy", 0.0).toFloat(),
            obj.optDouble("fz", -1.0).toFloat()
        ).normalized()
        p.weaponId = obj.optString("weaponId", p.weaponId)
    }

    private fun handleAuthoritativeFire(conn: WebSocket, obj: JSONObject) {
        val shooter = playersBySocket[conn] ?: return
        if (!matchStarted || !shooter.isAlive) return

        val weapon = WeaponRepository.getById(obj.optString("weaponId", shooter.weaponId))
        shooter.weaponId = weapon.id

        // Anti-cheat fire-rate validation (allow small jitter tolerance)
        val nowMs = System.currentTimeMillis()
        val minIntervalMs = (weapon.fireIntervalSec * 720f).toLong().coerceAtLeast(45L)
        if (nowMs - shooter.lastFireMs < minIntervalMs) return
        shooter.lastFireMs = nowMs

        val origin = Vec3(
            obj.optDouble("ox", shooter.pos.x.toDouble()).toFloat(),
            obj.optDouble("oy", shooter.pos.y.toDouble()).toFloat(),
            obj.optDouble("oz", shooter.pos.z.toDouble()).toFloat()
        )
        val dir = Vec3(
            obj.optDouble("dx", shooter.fwd.x.toDouble()).toFloat(),
            obj.optDouble("dy", shooter.fwd.y.toDouble()).toFloat(),
            obj.optDouble("dz", shooter.fwd.z.toDouble()).toFloat()
        ).normalized()
        val muzzle = Vec3(
            obj.optDouble("mx", origin.x.toDouble()).toFloat(),
            obj.optDouble("my", origin.y.toDouble()).toFloat(),
            obj.optDouble("mz", origin.z.toDouble()).toFloat()
        )

        // Authoritative 3D ray-vs-avatar-sphere intersection
        var bestVictim: ServerPlayer? = null
        var bestDist = weapon.maxRangeMeters
        val hitRadius = 0.52f // Lag-compensated mobile AR torso+head hitbox

        for (target in playersById.values) {
            if (target.id == shooter.id || !target.isAlive) continue
            if (mode == GameMode.SQUAD_TEAM_3V3 && target.team == shooter.team) continue

            val oc = origin - target.pos
            val b = oc.dot(dir)
            val c = oc.dot(oc) - hitRadius * hitRadius
            val disc = b * b - c
            if (disc >= 0f) {
                val t = -b - sqrt(disc)
                if (t > 0.15f && t < bestDist) {
                    bestDist = t
                    bestVictim = target
                }
            }
        }

        val totalDamage = if (weapon.pelletsPerShot > 1) {
            // Distance-attenuated shotgun blast
            val falloff = (1f - (bestDist / weapon.maxRangeMeters) * 0.45f).coerceIn(0.45f, 1f)
            (weapon.damagePerPellet * weapon.pelletsPerShot * falloff).toInt()
        } else {
            weapon.damagePerPellet
        }

        val endPt = if (bestVictim != null) origin + dir * bestDist else origin + dir * weapon.maxRangeMeters.coerceAtMost(30f)
        var isKill = false

        if (bestVictim != null) {
            bestVictim.hp = (bestVictim.hp - totalDamage).coerceAtLeast(0)
            if (bestVictim.hp <= 0) {
                isKill = true
                bestVictim.deaths++
                bestVictim.respawnSec = 3.0f
                shooter.kills++
                shooter.score += 200
                if (mode == GameMode.SQUAD_TEAM_3V3) {
                    if (shooter.team == TeamSide.BLUE) blueScore++ else redScore++
                }
                broadcastKillFeed("${shooter.name} [${weapon.name}] ELIMINATED ${bestVictim.name}")
            } else {
                shooter.score += 15
            }

            safeSend(bestVictim.conn, JSONObject().apply {
                put("type", "DAMAGED")
                put("by", shooter.name)
                put("dmg", totalDamage)
                put("hp", bestVictim.hp)
            })
        }

        broadcastJson(JSONObject().apply {
            put("type", "LASER_FX")
            put("shooterId", shooter.id)
            put("weaponId", weapon.id)
            put("sx", muzzle.x.toDouble())
            put("sy", muzzle.y.toDouble())
            put("sz", muzzle.z.toDouble())
            put("ex", endPt.x.toDouble())
            put("ey", endPt.y.toDouble())
            put("ez", endPt.z.toDouble())
            put("isHit", bestVictim != null)
            put("isKill", isKill)
            put("victimId", bestVictim?.id ?: "")
        })
    }

    private fun serverTick(dt: Float) {
        try {
            if (matchStarted) {
                matchTimeRemaining = (matchTimeRemaining - dt).coerceAtLeast(0f)
                for (p in playersById.values) {
                    if (p.respawnSec > 0f) {
                        p.respawnSec = (p.respawnSec - dt).coerceAtLeast(0f)
                        if (p.respawnSec <= 0f) {
                            p.hp = CombatEngine.MAX_PLAYER_HP
                        }
                    }
                }
                if (matchTimeRemaining <= 0f) {
                    matchStarted = false
                    val summary = when {
                        mode == GameMode.SQUAD_TEAM_3V3 && blueScore > redScore -> "ALPHA BLUE WINS ($blueScore - $redScore)"
                        mode == GameMode.SQUAD_TEAM_3V3 && redScore > blueScore -> "OMEGA RED WINS ($redScore - $blueScore)"
                        mode == GameMode.SQUAD_TEAM_3V3 -> "TEAM DRAW ($blueScore - $redScore)"
                        else -> {
                            val mvp = playersById.values.maxByOrNull { it.kills }
                            "MATCH OVER - MVP: ${mvp?.name ?: "NONE"} (${mvp?.kills ?: 0} KILLS)"
                        }
                    }
                    broadcastJson(JSONObject().apply {
                        put("type", "MATCH_END")
                        put("summary", summary)
                    })
                }
            }
            if (playersById.isNotEmpty()) {
                broadcastStateSnapshot()
            }
        } catch (_: Throwable) { }
    }

    private fun broadcastStateSnapshot() {
        val arr = JSONArray()
        for (p in playersById.values) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("team", p.team.name)
                put("slot", p.slotIndex)
                put("weaponId", p.weaponId)
                put("hp", p.hp)
                put("maxHp", CombatEngine.MAX_PLAYER_HP)
                put("kills", p.kills)
                put("deaths", p.deaths)
                put("score", p.score)
                put("respawn", p.respawnSec.toDouble())
                put("cal", p.isCalibrated)
                put("px", p.pos.x.toDouble())
                put("py", p.pos.y.toDouble())
                put("pz", p.pos.z.toDouble())
                put("fx", p.fwd.x.toDouble())
                put("fy", p.fwd.y.toDouble())
                put("fz", p.fwd.z.toDouble())
            })
        }
        broadcastJson(JSONObject().apply {
            put("type", "STATE")
            put("roomCode", roomCode)
            put("mode", mode.name)
            put("started", matchStarted)
            put("hostId", hostPlayerId)
            put("blueScore", blueScore)
            put("redScore", redScore)
            put("timeSec", matchTimeRemaining.toInt())
            put("players", arr)
        })
    }

    private fun broadcastKillFeed(msg: String) {
        broadcastJson(JSONObject().apply {
            put("type", "FEED")
            put("msg", msg)
        })
    }

    private fun broadcastJson(obj: JSONObject) {
        val txt = obj.toString()
        for (p in playersById.values) {
            try {
                if (p.conn.isOpen) p.conn.send(txt)
            } catch (_: Throwable) { }
        }
    }

    private fun safeSend(conn: WebSocket, obj: JSONObject) {
        try {
            if (conn.isOpen) conn.send(obj.toString())
        } catch (_: Throwable) { }
    }

    fun shutdownCleanly() {
        try { tickExecutor.shutdownNow() } catch (_: Throwable) { }
        try { stop(500) } catch (_: Throwable) { }
    }
}
