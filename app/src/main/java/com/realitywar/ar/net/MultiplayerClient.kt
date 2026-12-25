package com.realitywar.ar.net

import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.Vec3
import com.realitywar.ar.combat.WeaponRepository
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MultiplayerClient(
    serverUri: URI,
    private val playerName: String,
    private val roomCode: String,
    private val desiredTeam: TeamSide
) : WebSocketClient(serverUri) {

    @Volatile var localPlayerId: String = ""
        private set
    @Volatile var localSlotIndex: Int = 0
        private set
    @Volatile var localTeam: TeamSide = desiredTeam
        private set
    @Volatile var isHost: Boolean = false
        private set
    @Volatile var isConnected: Boolean = false
        private set
    @Volatile var pingMs: Int = 18
        private set
    @Volatile var lastError: String = ""
        private set
    @Volatile var latestLobby: LobbySnapshot? = null
        private set
    @Volatile var lastFeedMsg: String = ""
        private set
    @Volatile var matchEndSummary: String = ""
        private set

    val remotePlayers = ConcurrentHashMap<String, NetPlayerState>()
    val pendingLaserEvents = ConcurrentLinkedQueue<NetLaserEvent>()

    var onLobbyUpdated: ((LobbySnapshot) -> Unit)? = null
    var onMatchStarted: ((GameMode) -> Unit)? = null
    var onLocalDamaged: ((String, Int, Int) -> Unit)? = null
    var onLocalHitConfirm: ((Boolean) -> Unit)? = null
    var onLocalHitDetail: ((dmg: Int, isHeadshot: Boolean, isKill: Boolean, hitPosShared: Vec3) -> Unit)? = null
    var onStatusChanged: ((String) -> Unit)? = null
    var onUnexpectedDisconnect: (() -> Unit)? = null

    private val manuallyClosed = AtomicBoolean(false)
    private val pingExec: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    init {
        connectionLostTimeout = 12
    }

    override fun onOpen(handshakedata: ServerHandshake) {
        isConnected = true
        onStatusChanged?.invoke("CONNECTED")
        sendJson(JSONObject().apply {
            put("type", "JOIN")
            put("name", playerName)
            put("roomCode", roomCode)
            put("team", desiredTeam.name)
            put("weaponId", WeaponRepository.selectedWeaponId)
        })
        pingExec.scheduleAtFixedRate({
            if (isOpen) {
                sendJson(JSONObject().apply {
                    put("type", "PING")
                    put("t", System.currentTimeMillis())
                })
            }
        }, 1L, 2L, TimeUnit.SECONDS)
    }

    override fun onMessage(message: String) {
        try {
            val obj = JSONObject(message)
            when (obj.optString("type")) {
                "WELCOME" -> {
                    localPlayerId = obj.optString("playerId")
                    localSlotIndex = obj.optInt("slotIndex", 0)
                    localTeam = try { TeamSide.valueOf(obj.optString("team")) } catch (_: Exception) { desiredTeam }
                    isHost = obj.optBoolean("isHost", false)
                    if (obj.optBoolean("started", false)) {
                        val m = try { GameMode.valueOf(obj.optString("mode")) } catch (_: Exception) { GameMode.SQUAD_TEAM_3V3 }
                        onMatchStarted?.invoke(m)
                    }
                }
                "STATE" -> handleStateSnapshot(obj)
                "MATCH_START" -> {
                    matchEndSummary = ""
                    val m = try { GameMode.valueOf(obj.optString("mode")) } catch (_: Exception) { GameMode.SQUAD_TEAM_3V3 }
                    onMatchStarted?.invoke(m)
                }
                "LASER_FX" -> handleLaserEvent(obj)
                "DAMAGED" -> {
                    onLocalDamaged?.invoke(
                        obj.optString("by", "ENEMY"),
                        obj.optInt("dmg", 0),
                        obj.optInt("hp", 500)
                    )
                }
                "FEED" -> lastFeedMsg = obj.optString("msg", "")
                "MATCH_END" -> matchEndSummary = obj.optString("summary", "MATCH COMPLETE")
                "PONG" -> {
                    val sent = obj.optLong("t", 0L)
                    if (sent > 0L) {
                        pingMs = (System.currentTimeMillis() - sent).toInt().coerceIn(1, 999)
                    }
                }
                "ERROR" -> {
                    lastError = obj.optString("msg", "Connection rejected")
                    manuallyClosed.set(true)
                    onStatusChanged?.invoke("ERROR: $lastError")
                }
            }
        } catch (_: Throwable) { }
    }

    private fun handleStateSnapshot(obj: JSONObject) {
        val nowMs = System.currentTimeMillis()
        val mode = try { GameMode.valueOf(obj.optString("mode")) } catch (_: Exception) { GameMode.SQUAD_TEAM_3V3 }
        val arr = obj.optJSONArray("players") ?: return
        val activeIds = HashSet<String>()
        val list = ArrayList<NetPlayerState>(arr.length())

        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            val id = p.optString("id")
            activeIds.add(id)
            val pos = Vec3(
                p.optDouble("px", 0.0).toFloat(),
                p.optDouble("py", 0.0).toFloat(),
                p.optDouble("pz", 0.0).toFloat()
            )
            val vel = Vec3(
                p.optDouble("vx", 0.0).toFloat(),
                p.optDouble("vy", 0.0).toFloat(),
                p.optDouble("vz", 0.0).toFloat()
            )
            val fwd = Vec3(
                p.optDouble("fx", 0.0).toFloat(),
                p.optDouble("fy", 0.0).toFloat(),
                p.optDouble("fz", -1.0).toFloat()
            ).normalized()
            val team = try { TeamSide.valueOf(p.optString("team")) } catch (_: Exception) { TeamSide.NONE }

            val existing = remotePlayers[id]
            val state = if (existing != null) {
                existing.hp = p.optInt("hp", 500)
                existing.kills = p.optInt("kills", 0)
                existing.deaths = p.optInt("deaths", 0)
                existing.score = p.optInt("score", 0)
                existing.respawnSec = p.optDouble("respawn", 0.0).toFloat()
                existing.spawnProtectSec = p.optDouble("prot", 0.0).toFloat()
                existing.isCalibrated = p.optBoolean("cal", false)
                existing.targetSharedPos = pos
                existing.sharedVelocity = vel
                existing.targetSharedForward = fwd
                existing.lastStateRecvMs = nowMs
                existing.copy(team = team, weaponId = p.optString("weaponId", existing.weaponId))
            } else {
                NetPlayerState(
                    id = id,
                    name = p.optString("name", "AGENT"),
                    team = team,
                    slotIndex = p.optInt("slot", i),
                    weaponId = p.optString("weaponId", WeaponRepository.weapons.first().id),
                    hp = p.optInt("hp", 500),
                    maxHp = p.optInt("maxHp", 500),
                    kills = p.optInt("kills", 0),
                    deaths = p.optInt("deaths", 0),
                    score = p.optInt("score", 0),
                    respawnSec = p.optDouble("respawn", 0.0).toFloat(),
                    spawnProtectSec = p.optDouble("prot", 0.0).toFloat(),
                    isCalibrated = p.optBoolean("cal", false),
                    targetSharedPos = pos,
                    renderSharedPos = pos,
                    sharedVelocity = vel,
                    targetSharedForward = fwd,
                    renderSharedForward = fwd,
                    lastStateRecvMs = nowMs
                )
            }
            if (id == localPlayerId) {
                localTeam = team
                localSlotIndex = state.slotIndex
                isHost = id == obj.optString("hostId", "")
            }
            remotePlayers[id] = state
            list.add(state)
        }
        remotePlayers.keys.retainAll(activeIds)

        val snap = LobbySnapshot(
            roomCode = obj.optString("roomCode", roomCode),
            mode = mode,
            started = obj.optBoolean("started", false),
            matchEnded = obj.optBoolean("ended", false),
            hostId = obj.optString("hostId", ""),
            players = list,
            blueScore = obj.optInt("blueScore", 0),
            redScore = obj.optInt("redScore", 0),
            timeRemainingSec = obj.optInt("timeSec", 180)
        )
        latestLobby = snap
        onLobbyUpdated?.invoke(snap)
    }

    private fun handleLaserEvent(obj: JSONObject) {
        val shooterId = obj.optString("shooterId")
        val victimId = obj.optString("victimId", "")
        val victimName = obj.optString("victimName", "")
        val weapon = WeaponRepository.getById(obj.optString("weaponId"))
        val start = Vec3(obj.optDouble("sx", 0.0).toFloat(), obj.optDouble("sy", 0.0).toFloat(), obj.optDouble("sz", 0.0).toFloat())
        val end = Vec3(obj.optDouble("ex", 0.0).toFloat(), obj.optDouble("ey", 0.0).toFloat(), obj.optDouble("ez", 0.0).toFloat())
        val isHit = obj.optBoolean("isHit", false)
        val isKill = obj.optBoolean("isKill", false)
        val isHeadshot = obj.optBoolean("headshot", false)
        val dmg = obj.optInt("dmg", 0)

        if (isHit && victimId.isNotEmpty()) {
            remotePlayers[victimId]?.hitFlash = 1.0f
        }
        if (shooterId == localPlayerId && isHit) {
            onLocalHitConfirm?.invoke(isKill)
            onLocalHitDetail?.invoke(dmg, isHeadshot, isKill, end)
        }
        if (shooterId != localPlayerId || isHit) {
            pendingLaserEvents.add(
                NetLaserEvent(
                    shooterId = shooterId,
                    victimId = victimId,
                    victimName = victimName,
                    startShared = start,
                    endShared = end,
                    weaponId = weapon.id,
                    r = weapon.primaryR,
                    g = weapon.primaryG,
                    b = weapon.primaryB,
                    width = if (weapon.id == "chronos_rail") 15f else 9f,
                    isHit = isHit,
                    isKill = isKill,
                    isHeadshot = isHeadshot,
                    damageDealt = dmg,
                    hitPosShared = if (isHit) end else null
                )
            )
        }
    }

    fun sendPose(sharedPos: Vec3, sharedForward: Vec3, weaponId: String) {
        if (!isOpen) return
        sendJson(JSONObject().apply {
            put("type", "POSE")
            put("px", sharedPos.x.toDouble())
            put("py", sharedPos.y.toDouble())
            put("pz", sharedPos.z.toDouble())
            put("fx", sharedForward.x.toDouble())
            put("fy", sharedForward.y.toDouble())
            put("fz", sharedForward.z.toDouble())
            put("weaponId", weaponId)
        })
    }

    fun sendFire(originShared: Vec3, dirShared: Vec3, muzzleShared: Vec3, weaponId: String) {
        if (!isOpen) return
        sendJson(JSONObject().apply {
            put("type", "FIRE")
            put("ox", originShared.x.toDouble())
            put("oy", originShared.y.toDouble())
            put("oz", originShared.z.toDouble())
            put("dx", dirShared.x.toDouble())
            put("dy", dirShared.y.toDouble())
            put("dz", dirShared.z.toDouble())
            put("mx", muzzleShared.x.toDouble())
            put("my", muzzleShared.y.toDouble())
            put("mz", muzzleShared.z.toDouble())
            put("weaponId", weaponId)
            put("pingMs", pingMs)
        })
    }

    fun sendCalibrated(value: Boolean) {
        if (!isOpen) return
        sendJson(JSONObject().apply {
            put("type", "CALIBRATED")
            put("value", value)
        })
    }

    fun sendTeamSwitch(team: TeamSide) {
        if (!isOpen) return
        sendJson(JSONObject().apply {
            put("type", "TEAM_SWITCH")
            put("team", team.name)
        })
    }

    fun sendStartMatch() {
        if (!isOpen) return
        sendJson(JSONObject().apply { put("type", "START_MATCH") })
    }

    fun sendRematch() {
        if (!isOpen) return
        sendJson(JSONObject().apply { put("type", "REMATCH") })
    }

    override fun onClose(code: Int, reason: String, remote: Boolean) {
        isConnected = false
        onStatusChanged?.invoke("DISCONNECTED")
        if (!manuallyClosed.get()) {
            onUnexpectedDisconnect?.invoke()
        }
    }

    override fun onError(ex: Exception) {
        lastError = ex.message ?: "Network error"
        onStatusChanged?.invoke("ERROR: $lastError")
    }

    private fun sendJson(obj: JSONObject) {
        try { if (isOpen) send(obj.toString()) } catch (_: Throwable) { }
    }

    fun shutdownCleanly() {
        manuallyClosed.set(true)
        try { pingExec.shutdownNow() } catch (_: Throwable) { }
        try { close() } catch (_: Throwable) { }
    }
}

/**
 * Holds active Host/Client multiplayer session + seamless Auto-Reconnect state.
 */
object MultiplayerSessionHolder {
    @Volatile var hostServer: MultiplayerHostServer? = null
    @Volatile var lanBroadcaster: LanRoomBroadcaster? = null
    @Volatile var client: MultiplayerClient? = null
    @Volatile var isRemoteArenaMode: Boolean = false

    @Volatile var lastWsUrl: String = ""
    @Volatile var lastPlayerName: String = "AGENT"
    @Volatile var lastRoomCode: String = ""
    @Volatile var lastTeam: TeamSide = TeamSide.BLUE
    @Volatile var isReconnecting: Boolean = false

    private val reconnectActive = AtomicBoolean(false)

    fun saveConnectionParams(wsUrl: String, playerName: String, roomCode: String, team: TeamSide) {
        lastWsUrl = wsUrl
        lastPlayerName = playerName
        lastRoomCode = roomCode
        lastTeam = team
    }

    fun triggerAutoReconnect(onNewClient: (MultiplayerClient) -> Unit) {
        if (lastWsUrl.isEmpty() || !reconnectActive.compareAndSet(false, true)) return
        isReconnecting = true
        Thread {
            try {
                for (attempt in 1..6) {
                    Thread.sleep(2200L)
                    if (!reconnectActive.get()) break
                    try {
                        val next = MultiplayerClient(URI(lastWsUrl), lastPlayerName, lastRoomCode, lastTeam)
                        client?.shutdownCleanly()
                        client = next
                        onNewClient(next)
                        next.connectBlocking(3, TimeUnit.SECONDS)
                        if (next.isConnected) {
                            isReconnecting = false
                            reconnectActive.set(false)
                            return@Thread
                        }
                    } catch (_: Throwable) { }
                }
            } finally {
                isReconnecting = false
                reconnectActive.set(false)
            }
        }.apply {
            name = "RW-AutoReconnect"
            isDaemon = true
            start()
        }
    }

    fun stopAll() {
        reconnectActive.set(false)
        isReconnecting = false
        try { client?.shutdownCleanly() } catch (_: Throwable) { }
        try { lanBroadcaster?.stop() } catch (_: Throwable) { }
        try { hostServer?.shutdownCleanly() } catch (_: Throwable) { }
        client = null
        lanBroadcaster = null
        hostServer = null
    }
}
