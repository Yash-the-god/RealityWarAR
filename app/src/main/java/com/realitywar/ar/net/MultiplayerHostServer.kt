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
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class MultiplayerHostServer(
    val roomCode: String,
    @Volatile var mode: GameMode,
    port: Int = NetUtils.DEFAULT_WS_PORT
) : WebSocketServer(InetSocketAddress(port)) {

    private data class PoseSample(val timeMs: Long, val pos: Vec3)

    private data class SavedStats(
        val team: TeamSide,
        val kills: Int,
        val deaths: Int,
        val score: Int
    )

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
        var spawnProtectSec: Float = 1.5f,
        var isCalibrated: Boolean = false,
        var pos: Vec3 = Vec3(0f, 0f, 0f),
        var vel: Vec3 = Vec3(0f, 0f, 0f),
        var fwd: Vec3 = Vec3(0f, 0f, -1f),
        var lastPoseMs: Long = System.currentTimeMillis(),
        var lastFireMs: Long = 0L,
        val poseHistory: ArrayDeque<PoseSample> = ArrayDeque(32)
    ) {
        val isAlive: Boolean get() = hp > 0 && respawnSec <= 0f
    }

    private val playersBySocket = ConcurrentHashMap<WebSocket, ServerPlayer>()
    private val playersById = ConcurrentHashMap<String, ServerPlayer>()
    private val disconnectedStats = ConcurrentHashMap<String, SavedStats>()
    private val tickExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    @Volatile var hostPlayerId: String = ""
    @Volatile var matchStarted: Boolean = false
    @Volatile var matchEnded: Boolean = false
    @Volatile var blueScore: Int = 0
    @Volatile var redScore: Int = 0
    @Volatile var matchTimeRemaining: Float = 180f

    init {
        isReuseAddr = true
        connectionLostTimeout = 12
    }

    fun playerCount(): Int = playersById.size

    fun startHostMatch() {
        synchronized(this) {
            matchStarted = true
            matchEnded = false
            blueScore = 0
            redScore = 0
            matchTimeRemaining = 180f
            disconnectedStats.clear()
            for (p in playersById.values) {
                p.hp = CombatEngine.MAX_PLAYER_HP
                p.kills = 0
                p.deaths = 0
                p.score = 0
                p.respawnSec = 0f
                p.spawnProtectSec = 1.5f
            }
        }
        broadcastJson(JSONObject().apply {
            put("type", "MATCH_START")
            put("roomCode", roomCode)
            put("mode", mode.name)
        })
        broadcastKillFeed("LIVE MATCH STARTED — 500 HP ARENA!")
        broadcastStateSnapshot()
    }

    override fun onStart() {
        // 30Hz authoritative server tick (~33ms) for ultra-smooth zero-lag running movement
        tickExecutor.scheduleAtFixedRate({ serverTick(0.033f) }, 33L, 33L, TimeUnit.MILLISECONDS)
    }

    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) = Unit

    override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
        val removed = playersBySocket.remove(conn) ?: return
        playersById.remove(removed.id)
        if (matchStarted && !matchEnded) {
            disconnectedStats[removed.name] = SavedStats(removed.team, removed.kills, removed.deaths, removed.score)
        }
        broadcastKillFeed("${removed.name} LOST CONNECTION (CAN REJOIN)")
        broadcastStateSnapshot()
    }

    override fun onError(conn: WebSocket?, ex: Exception) = Unit

    override fun onMessage(conn: WebSocket, message: String) {
        try {
            val obj = JSONObject(message)
            when (obj.optString("type")) {
                "JOIN" -> handleJoin(conn, obj)
                "TEAM_SWITCH" -> handleTeamSwitch(conn, obj)
                "START_MATCH", "REMATCH" -> {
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
        if (requestedRoom.isNotEmpty() && requestedRoom != "CLOUD" && !requestedRoom.equals(roomCode, ignoreCase = true)) {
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
                put("msg", "Room is full (6/6 players)")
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

        // Restore stats if this player briefly disconnected & auto-reconnected!
        val restored = disconnectedStats.remove(name)

        val assignedTeam = when {
            restored != null -> restored.team
            mode == GameMode.SQUAD_FFA -> TeamSide.NONE
            else -> {
                val blueCount = playersById.values.count { it.team == TeamSide.BLUE }
                val redCount = playersById.values.count { it.team == TeamSide.RED }
                when {
                    requestedTeam == TeamSide.BLUE && blueCount < 3 -> TeamSide.BLUE
                    requestedTeam == TeamSide.RED && redCount < 3 -> TeamSide.RED
                    blueCount <= redCount -> TeamSide.BLUE
                    else -> TeamSide.RED
                }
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
            weaponId = weaponId,
            kills = restored?.kills ?: 0,
            deaths = restored?.deaths ?: 0,
            score = restored?.score ?: 0,
            spawnProtectSec = 1.5f
        )
        playersBySocket[conn] = player
        playersById[id] = player
        if (hostPlayerId.isEmpty() || !playersById.containsKey(hostPlayerId)) {
            hostPlayerId = id
        }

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

        if (restored != null) {
            broadcastKillFeed("$name RECONNECTED TO ARENA!")
        }
        broadcastStateSnapshot()
    }

    private fun handleTeamSwitch(conn: WebSocket, obj: JSONObject) {
        val p = playersBySocket[conn] ?: return
        if (mode != GameMode.SQUAD_TEAM_3V3) return
        val desired = try { TeamSide.valueOf(obj.optString("team")) } catch (_: Exception) { return }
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
        val nowMs = System.currentTimeMillis()
        val newPos = Vec3(
            obj.optDouble("px", 0.0).toFloat(),
            obj.optDouble("py", 0.0).toFloat(),
            obj.optDouble("pz", 0.0).toFloat()
        )
        val dtSec = ((nowMs - p.lastPoseMs) / 1000f).coerceIn(0.015f, 0.5f)
        val rawVel = (newPos - p.pos) * (1f / dtSec)
        val speed = rawVel.length()
        // Clamp velocity to realistic sprint speed (<= 8.5 m/s) to prevent AR relocalization glitches
        p.vel = if (speed > 8.5f) rawVel.normalized() * 8.5f else rawVel
        p.pos = newPos
        p.lastPoseMs = nowMs
        p.fwd = Vec3(
            obj.optDouble("fx", 0.0).toFloat(),
            obj.optDouble("fy", 0.0).toFloat(),
            obj.optDouble("fz", -1.0).toFloat()
        ).normalized()
        p.weaponId = obj.optString("weaponId", p.weaponId)

        synchronized(p.poseHistory) {
            p.poseHistory.addLast(PoseSample(nowMs, newPos))
            while (p.poseHistory.size > 24 || (p.poseHistory.isNotEmpty() && nowMs - p.poseHistory.first().timeMs > 650L)) {
                p.poseHistory.removeFirst()
            }
        }
    }

    /**
     * Rewinds a running target's position back by half the shooter's round-trip ping
     * so shots aimed at moving friends register with crisp AAA accuracy.
     */
    private fun getLagCompensatedPos(target: ServerPlayer, rewindMs: Long, nowMs: Long): Vec3 {
        if (rewindMs <= 8L) return target.pos
        val targetTime = nowMs - rewindMs
        synchronized(target.poseHistory) {
            if (target.poseHistory.size < 2) return target.pos
            var before: PoseSample? = null
            var after: PoseSample? = null
            for (sample in target.poseHistory) {
                if (sample.timeMs <= targetTime) {
                    before = sample
                } else {
                    after = sample
                    break
                }
            }
            val rewound = when {
                before != null && after != null && after.timeMs > before.timeMs -> {
                    val alpha = ((targetTime - before.timeMs).toFloat() / (after.timeMs - before.timeMs)).coerceIn(0f, 1f)
                    Vec3(
                        before.pos.x + (after.pos.x - before.pos.x) * alpha,
                        before.pos.y + (after.pos.y - before.pos.y) * alpha,
                        before.pos.z + (after.pos.z - before.pos.z) * alpha
                    )
                }
                before != null -> before.pos
                else -> target.poseHistory.first().pos
            }
            // Sanity cap: never allow lag rewind to shift a player > 2.2 meters
            return if ((rewound - target.pos).length() <= 2.2f) rewound else target.pos
        }
    }

    private fun handleAuthoritativeFire(conn: WebSocket, obj: JSONObject) {
        val shooter = playersBySocket[conn] ?: return
        if (!matchStarted || matchEnded || !shooter.isAlive) return

        val weapon = WeaponRepository.getById(obj.optString("weaponId", shooter.weaponId))
        shooter.weaponId = weapon.id

        val nowMs = System.currentTimeMillis()
        val minIntervalMs = (weapon.fireIntervalSec * 700f).toLong().coerceAtLeast(45L)
        if (nowMs - shooter.lastFireMs < minIntervalMs) return
        shooter.lastFireMs = nowMs

        val clientPingMs = obj.optLong("pingMs", 20L).coerceIn(0L, 350L)
        val rewindMs = (clientPingMs / 2L).coerceIn(0L, 175L)

        val origin = Vec3(
            obj.optDouble("ox", shooter.pos.x.toDouble()).toFloat(),
            obj.optDouble("oy", shooter.pos.y.toDouble()).toFloat(),
            obj.optDouble("oz", shooter.pos.z.toDouble()).toFloat()
        )
        val baseDir = Vec3(
            obj.optDouble("dx", shooter.fwd.x.toDouble()).toFloat(),
            obj.optDouble("dy", shooter.fwd.y.toDouble()).toFloat(),
            obj.optDouble("dz", shooter.fwd.z.toDouble()).toFloat()
        ).normalized()
        val muzzle = Vec3(
            obj.optDouble("mx", origin.x.toDouble()).toFloat(),
            obj.optDouble("my", origin.y.toDouble()).toFloat(),
            obj.optDouble("mz", origin.z.toDouble()).toFloat()
        )

        // Build perpendicular basis for shotgun pellet spread
        val worldUp = if (abs(baseDir.y) > 0.94f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
        val rayRight = cross(baseDir, worldUp).normalized()
        val rayUp = cross(rayRight, baseDir).normalized()

        var primaryVictim: ServerPlayer? = null
        var primaryHitDist = weapon.maxRangeMeters
        var primaryHeadshot = false
        var totalDmgToPrimary = 0

        val damageAccum = HashMap<ServerPlayer, Int>()
        val headshotMap = HashMap<ServerPlayer, Boolean>()
        val hitDistMap = HashMap<ServerPlayer, Float>()

        for (p in 0 until weapon.pelletsPerShot) {
            val sx = if (weapon.pelletsPerShot > 1) (Random.nextFloat() * 2f - 1f) * weapon.spreadAngleRad else 0f
            val sy = if (weapon.pelletsPerShot > 1) (Random.nextFloat() * 2f - 1f) * weapon.spreadAngleRad else 0f
            val pelletDir = (baseDir + rayRight * sx + rayUp * sy).normalized()

            var bestTarget: ServerPlayer? = null
            var bestT = weapon.maxRangeMeters
            var bestIsHead = false

            for (target in playersById.values) {
                if (target.id == shooter.id || !target.isAlive || target.spawnProtectSec > 0f) continue
                if (mode == GameMode.SQUAD_TEAM_3V3 && target.team == shooter.team) continue

                val tPos = getLagCompensatedPos(target, rewindMs, nowMs)
                // 1. Check Head Hitbox (1.5x Critical Damage!)
                val headCenter = Vec3(tPos.x, tPos.y + 0.35f, tPos.z)
                val headT = raySphereHit(origin, pelletDir, headCenter, 0.25f, bestT)
                if (headT != null) {
                    bestT = headT
                    bestTarget = target
                    bestIsHead = true
                }
                // 2. Check Torso + Legs Hitbox
                val torsoCenter = Vec3(tPos.x, tPos.y - 0.08f, tPos.z)
                val torsoT = raySphereHit(origin, pelletDir, torsoCenter, 0.48f, bestT)
                if (torsoT != null) {
                    bestT = torsoT
                    bestTarget = target
                    bestIsHead = false
                }
            }

            if (bestTarget != null) {
                val falloff = if (weapon.pelletsPerShot > 1) {
                    (1f - (bestT / weapon.maxRangeMeters) * 0.40f).coerceIn(0.45f, 1f)
                } else 1.0f
                val mult = if (bestIsHead) 1.5f else 1.0f
                val pelletDmg = (weapon.damagePerPellet * falloff * mult).toInt().coerceAtLeast(1)
                damageAccum[bestTarget] = (damageAccum[bestTarget] ?: 0) + pelletDmg
                if (bestIsHead) headshotMap[bestTarget] = true
                val prevD = hitDistMap[bestTarget] ?: Float.MAX_VALUE
                if (bestT < prevD) hitDistMap[bestTarget] = bestT
            }
        }

        // Apply accumulated damage cleanly (handles shotgun multi-hits + kills)
        var anyKill = false
        for ((victim, dmg) in damageAccum) {
            val isHead = headshotMap[victim] == true
            val dist = hitDistMap[victim] ?: 3f
            if (primaryVictim == null || dmg > totalDmgToPrimary) {
                primaryVictim = victim
                totalDmgToPrimary = dmg
                primaryHeadshot = isHead
                primaryHitDist = dist
            }

            victim.hp = (victim.hp - dmg).coerceAtLeast(0)
            if (victim.hp <= 0) {
                anyKill = true
                victim.deaths++
                victim.respawnSec = 3.0f
                shooter.kills++
                shooter.score += if (isHead) 250 else 200
                if (mode == GameMode.SQUAD_TEAM_3V3) {
                    if (shooter.team == TeamSide.BLUE) blueScore++ else redScore++
                }
                val hsTag = if (isHead) " [HEADSHOT]" else ""
                broadcastKillFeed("${shooter.name} [${weapon.name}]$hsTag ELIMINATED ${victim.name}")
            } else {
                shooter.score += if (isHead) 25 else 15
            }

            safeSend(victim.conn, JSONObject().apply {
                put("type", "DAMAGED")
                put("by", shooter.name)
                put("dmg", dmg)
                put("hp", victim.hp)
                put("headshot", isHead)
            })
        }

        val endPt = if (primaryVictim != null) {
            origin + baseDir * primaryHitDist
        } else {
            origin + baseDir * weapon.maxRangeMeters.coerceAtMost(30f)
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
            put("isHit", primaryVictim != null)
            put("isKill", anyKill)
            put("headshot", primaryHeadshot)
            put("dmg", totalDmgToPrimary)
            put("victimId", primaryVictim?.id ?: "")
            put("victimName", primaryVictim?.name ?: "")
        })
    }

    private fun raySphereHit(origin: Vec3, dir: Vec3, center: Vec3, radius: Float, maxDist: Float): Float? {
        val oc = origin - center
        val b = oc.dot(dir)
        val c = oc.dot(oc) - radius * radius
        val disc = b * b - c
        if (disc < 0f) return null
        val sqrtD = sqrt(disc)
        val t1 = -b - sqrtD
        if (t1 in 0.12f..maxDist) return t1
        val t2 = -b + sqrtD
        // Point-blank shot when inside hitbox radius
        if (t1 < 0.12f && t2 > 0.12f) return 0.18f
        return null
    }

    private fun cross(a: Vec3, b: Vec3) = Vec3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )

    private fun serverTick(dt: Float) {
        try {
            if (matchStarted && !matchEnded) {
                matchTimeRemaining = (matchTimeRemaining - dt).coerceAtLeast(0f)
                for (p in playersById.values) {
                    if (p.spawnProtectSec > 0f) {
                        p.spawnProtectSec = (p.spawnProtectSec - dt).coerceAtLeast(0f)
                    }
                    if (p.respawnSec > 0f) {
                        p.respawnSec = (p.respawnSec - dt).coerceAtLeast(0f)
                        if (p.respawnSec <= 0f) {
                            p.hp = CombatEngine.MAX_PLAYER_HP
                            p.spawnProtectSec = 1.5f
                        }
                    }
                }
                if (matchTimeRemaining <= 0f) {
                    matchEnded = true
                    val summary = when {
                        mode == GameMode.SQUAD_TEAM_3V3 && blueScore > redScore -> "ALPHA BLUE WINS ($blueScore - $redScore)"
                        mode == GameMode.SQUAD_TEAM_3V3 && redScore > blueScore -> "OMEGA RED WINS ($redScore - $blueScore)"
                        mode == GameMode.SQUAD_TEAM_3V3 -> "TEAM DRAW ($blueScore - $redScore)"
                        else -> {
                            val mvp = playersById.values.maxByOrNull { it.kills * 1000 + it.score }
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
                put("prot", p.spawnProtectSec.toDouble())
                put("cal", p.isCalibrated)
                put("px", p.pos.x.toDouble())
                put("py", p.pos.y.toDouble())
                put("pz", p.pos.z.toDouble())
                put("vx", p.vel.x.toDouble())
                put("vy", p.vel.y.toDouble())
                put("vz", p.vel.z.toDouble())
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
            put("ended", matchEnded)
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
            try { if (p.conn.isOpen) p.conn.send(txt) } catch (_: Throwable) { }
        }
    }

    private fun safeSend(conn: WebSocket, obj: JSONObject) {
        try { if (conn.isOpen) conn.send(obj.toString()) } catch (_: Throwable) { }
    }

    fun shutdownCleanly() {
        try { tickExecutor.shutdownNow() } catch (_: Throwable) { }
        try { stop(500) } catch (_: Throwable) { }
    }
}
