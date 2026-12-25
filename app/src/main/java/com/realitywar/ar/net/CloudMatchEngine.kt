package com.realitywar.ar.net

import com.realitywar.ar.combat.MatchMode
import com.realitywar.ar.combat.WeaponRepository
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random

enum class ShirtColorTag(val label: String) {
    AUTO("ANY SHIRT"),
    RED("RED / ORANGE"),
    BLUE("BLUE / CYAN"),
    DARK("BLACK / DARK"),
    LIGHT("WHITE / LIGHT")
}

data class CloudPlayer(
    val id: String,
    var name: String,
    var team: String,
    var weaponId: String,
    var shirtColor: String,
    var hp: Int = 500,
    var maxHp: Int = 500,
    var alive: Boolean = true,
    var kills: Int = 0,
    var headshots: Int = 0,
    var damageDealt: Int = 0,
    var isHost: Boolean = false,
    var lastShotMs: Long = 0L,
    var lastSeenMs: Long = System.currentTimeMillis()
)

data class CloudDamageEvent(
    val seq: Long,
    val attackerId: String,
    val attackerName: String,
    val targetId: String,
    val targetName: String,
    val damage: Int,
    val remainingHp: Int,
    val zone: String,
    val eliminated: Boolean,
    val weaponId: String
)

data class CloudRoomSnapshot(
    val roomCode: String,
    val mode: String,
    val phase: String,
    val winnerText: String,
    val timeLeftSec: Int,
    val roundNumber: Int,
    val players: List<CloudPlayer>
)

interface CloudMatchListener {
    fun onConnectionStatus(status: String, connected: Boolean)
    fun onRoomSnapshot(snapshot: CloudRoomSnapshot)
    fun onDamageEvent(event: CloudDamageEvent)
    fun onKillFeed(message: String)
    fun onMatchStarted(mode: MatchMode)
    fun onMatchOver(winnerText: String, snapshot: CloudRoomSnapshot)
    fun onPingUpdated(pingMs: Int)
}

/**
 * Upgraded Zero-Hotspot 4G/5G Cloud Match Engine:
 * - Persistent deviceId eliminates duplicate ghost players when re-tapping Join.
 * - Auto-triggers onMatchStarted whenever STATE shows ACTIVE (friends NEVER get stuck in lobby!).
 * - Triple-burst START delivery + 320ms active tick for crisp hit/elimination sync.
 */
class CloudMatchEngine(
    private val localName: String,
    private val localWeaponId: String,
    private val localTeam: String,
    private val localShirtColor: ShirtColorTag,
    persistentDeviceId: String? = null
) {
    val localPlayerId: String = persistentDeviceId?.takeIf { it.isNotBlank() }
        ?: ("P" + UUID.randomUUID().toString().replace("-", "").take(7))

    @Volatile var isHost: Boolean = false; private set
    @Volatile var roomCode: String = ""; private set
    @Volatile var matchMode: MatchMode = MatchMode.TEAM_3V3; private set
    @Volatile var phase: String = "LOBBY"; private set
    @Volatile var winnerText: String = ""; private set
    @Volatile var roundNumber: Int = 1; private set
    @Volatile var matchDurationSec: Int = 300; private set
    @Volatile var pingMs: Int = 0; private set

    private var matchStartMs: Long = 0L
    private var eventSeq: Long = 0L
    private var lastLaunchedRound: Int = -1

    private val players = ConcurrentHashMap<String, CloudPlayer>()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var hostTickFuture: ScheduledFuture<*>? = null
    private var clientHbFuture: ScheduledFuture<*>? = null

    @Volatile var listener: CloudMatchListener? = null

    private val relay = CloudMqttRelayClient(
        clientId = "rw8_${localPlayerId}_${Random.nextInt(100, 999)}",
        onConnected = { brokerCode -> handleRelayConnected(brokerCode) },
        onMessage = { topic, payload -> handleMqttMessage(topic, payload) },
        onStatusChanged = { status, ok -> listener?.onConnectionStatus(status, ok) }
    )

    private fun hostTopic(code: String) = "rw8/${normalizeCode(code)}/h"
    private fun broadcastTopic(code: String) = "rw8/${normalizeCode(code)}/b"

    private fun normalizeCode(raw: String): String {
        return raw.uppercase().replace(Regex("[^A-Z0-9]"), "")
    }

    fun getPlayersSnapshot(): List<CloudPlayer> {
        return players.values.sortedWith(
            compareByDescending<CloudPlayer> { it.alive }
                .thenByDescending { it.kills }
                .thenByDescending { it.damageDealt }
                .thenBy { it.name }
        )
    }

    fun getLocalPlayer(): CloudPlayer? = players[localPlayerId]

    fun getAliveEnemies(): List<CloudPlayer> {
        val me = players[localPlayerId]
        return players.values.filter { p ->
            p.id != localPlayerId && p.alive && (
                matchMode != MatchMode.TEAM_3V3 || me == null || p.team != me.team
            )
        }.sortedBy { it.id }
    }

    fun getAliveTeammates(): List<CloudPlayer> {
        val me = players[localPlayerId] ?: return emptyList()
        if (matchMode != MatchMode.TEAM_3V3) return emptyList()
        return players.values.filter { it.id != localPlayerId && it.alive && it.team == me.team }
    }

    fun createOnlineRoom(mode: MatchMode) {
        isHost = true
        matchMode = mode
        phase = "LOBBY"
        winnerText = ""
        roundNumber = 1
        lastLaunchedRound = -1
        players.clear()

        roomCode = Random.nextInt(10000, 99999).toString()

        val assignedTeam = if (mode == MatchMode.TEAM_3V3) localTeam else "FFA"
        players[localPlayerId] = CloudPlayer(
            id = localPlayerId,
            name = localName.ifBlank { "HOST" },
            team = assignedTeam,
            weaponId = localWeaponId,
            shirtColor = localShirtColor.name,
            hp = 500,
            maxHp = 500,
            alive = true,
            isHost = true
        )

        relay.connect(forceBrokerCode = null)
    }

    fun joinOnlineRoom(inputCode: String) {
        isHost = false
        val cleaned = normalizeCode(inputCode)
        roomCode = cleaned
        phase = "LOBBY"
        winnerText = ""
        lastLaunchedRound = -1
        players.clear()

        val brokerCode: Char = if (cleaned.isNotEmpty() && cleaned[0] in listOf('E', 'H', 'M')) {
            cleaned[0]
        } else {
            'E'
        }
        relay.connect(forceBrokerCode = brokerCode)
    }

    private fun handleRelayConnected(brokerCode: Char) {
        if (isHost) {
            if (brokerCode != 'E' && !roomCode.startsWith(brokerCode)) {
                roomCode = "$brokerCode$roomCode"
            }
            relay.subscribe(hostTopic(roomCode))
            relay.subscribe(broadcastTopic(roomCode))
            startHostTickLoop()
            broadcastRoomState()
        } else {
            relay.subscribe(broadcastTopic(roomCode))
            sendJoinPacket()
            // Re-send JOIN once after 700ms so lobby snapshot arrives immediately
            scheduler.schedule({ if (!isHost && relay.isConnected()) sendJoinPacket() }, 700, TimeUnit.MILLISECONDS)
            startClientHeartbeatLoop()
        }
    }

    fun updateLocalLobbyChoices(name: String, team: String, weaponId: String, shirt: ShirtColorTag) {
        val safeTeam = if (matchMode == MatchMode.TEAM_3V3) team else "FFA"
        if (isHost) {
            players[localPlayerId]?.apply {
                this.name = name.ifBlank { "HOST" }
                this.team = safeTeam
                this.weaponId = weaponId
                this.shirtColor = shirt.name
            }
            broadcastRoomState()
        } else {
            val json = JSONObject()
                .put("t", "JOIN")
                .put("id", localPlayerId)
                .put("n", name.ifBlank { "AGENT" })
                .put("tm", safeTeam)
                .put("w", weaponId)
                .put("sc", shirt.name)
            relay.publish(hostTopic(roomCode), json.toString())
        }
    }

    fun startMatchAsHost() {
        if (!isHost) return
        phase = "ACTIVE"
        winnerText = ""
        matchStartMs = System.currentTimeMillis()
        lastLaunchedRound = roundNumber
        for (p in players.values) {
            p.hp = 500
            p.maxHp = 500
            p.alive = true
            p.kills = 0
            p.headshots = 0
            p.damageDealt = 0
            p.lastShotMs = 0L
        }
        val startPkt = JSONObject()
            .put("t", "START")
            .put("m", matchMode.name)
            .put("r", roundNumber)
            .toString()

        // Triple-burst START so zero clients ever miss match launch on 4G/5G!
        relay.publish(broadcastTopic(roomCode), startPkt)
        broadcastRoomState()
        scheduler.schedule({ if (phase == "ACTIVE") { relay.publish(broadcastTopic(roomCode), startPkt); broadcastRoomState() } }, 250, TimeUnit.MILLISECONDS)
        scheduler.schedule({ if (phase == "ACTIVE") { relay.publish(broadcastTopic(roomCode), startPkt); broadcastRoomState() } }, 600, TimeUnit.MILLISECONDS)

        listener?.onMatchStarted(matchMode)
    }

    fun triggerRematchAsHost() {
        if (!isHost) return
        roundNumber++
        startMatchAsHost()
    }

    fun sendVisionHitClaim(targetId: String, zone: String, weaponId: String, distanceMeters: Float) {
        if (phase != "ACTIVE") return
        val me = players[localPlayerId]
        if (me != null && !me.alive) return

        if (isHost) {
            processAuthoritativeHit(localPlayerId, targetId, zone, weaponId, distanceMeters)
        } else {
            val json = JSONObject()
                .put("t", "HIT")
                .put("a", localPlayerId)
                .put("tg", targetId)
                .put("z", zone)
                .put("w", weaponId)
                .put("d", distanceMeters.toDouble())
            relay.publish(hostTopic(roomCode), json.toString())
        }
    }

    private fun sendJoinPacket() {
        val json = JSONObject()
            .put("t", "JOIN")
            .put("id", localPlayerId)
            .put("n", localName.ifBlank { "AGENT" })
            .put("tm", localTeam)
            .put("w", localWeaponId)
            .put("sc", localShirtColor.name)
        relay.publish(hostTopic(roomCode), json.toString())
    }

    private fun startClientHeartbeatLoop() {
        clientHbFuture?.cancel(true)
        clientHbFuture = scheduler.scheduleAtFixedRate({
            if (!isHost && relay.isConnected()) {
                val hb = JSONObject()
                    .put("t", "PING")
                    .put("id", localPlayerId)
                    .put("ts", System.currentTimeMillis())
                relay.publish(hostTopic(roomCode), hb.toString())
            }
        }, 900, 1500, TimeUnit.MILLISECONDS)
    }

    private fun startHostTickLoop() {
        hostTickFuture?.cancel(true)
        hostTickFuture = scheduler.scheduleAtFixedRate({
            if (!isHost || !relay.isConnected()) return@scheduleAtFixedRate
            val now = System.currentTimeMillis()

            if (phase == "LOBBY") {
                val it = players.entries.iterator()
                while (it.hasNext()) {
                    val e = it.next()
                    if (!e.value.isHost && now - e.value.lastSeenMs > 12_000L) {
                        it.remove()
                    }
                }
            }

            if (phase == "ACTIVE") {
                val elapsedSec = ((now - matchStartMs) / 1000L).toInt()
                if (elapsedSec >= matchDurationSec) {
                    concludeMatchByTimer()
                }
            }

            broadcastRoomState()
        }, 300, 350, TimeUnit.MILLISECONDS)
    }

    private fun handleMqttMessage(topic: String, payload: String) {
        try {
            val json = JSONObject(payload)
            val type = json.optString("t")
            if (isHost && topic == hostTopic(roomCode)) {
                handleHostInbound(type, json)
            } else if (topic == broadcastTopic(roomCode)) {
                handleBroadcastInbound(type, json)
            }
        } catch (_: Exception) {}
    }

    private fun handleHostInbound(type: String, json: JSONObject) {
        val now = System.currentTimeMillis()
        when (type) {
            "JOIN" -> {
                val pid = json.optString("id")
                if (pid.isBlank() || (players.size >= 6 && !players.containsKey(pid))) return
                val name = json.optString("n", "AGENT").take(14)
                val reqTeam = json.optString("tm", "RED")
                val team = if (matchMode == MatchMode.TEAM_3V3) {
                    if (reqTeam == "BLUE" || reqTeam == "RED") reqTeam else autoBalanceTeam()
                } else "FFA"
                val wId = json.optString("w", WeaponRepository.all[0].id)
                val shirt = json.optString("sc", ShirtColorTag.AUTO.name)

                val existing = players[pid]
                if (existing != null) {
                    existing.name = name
                    existing.team = team
                    existing.weaponId = wId
                    existing.shirtColor = shirt
                    existing.lastSeenMs = now
                } else {
                    players[pid] = CloudPlayer(
                        id = pid,
                        name = name,
                        team = team,
                        weaponId = wId,
                        shirtColor = shirt,
                        hp = 500,
                        maxHp = 500,
                        alive = true,
                        isHost = false,
                        lastSeenMs = now
                    )
                    broadcastFeed("$name JOINED ($team)")
                }
                broadcastRoomState()
            }
            "PING" -> {
                val pid = json.optString("id")
                players[pid]?.lastSeenMs = now
                val pong = JSONObject()
                    .put("t", "PONG")
                    .put("id", pid)
                    .put("ts", json.optLong("ts"))
                relay.publish(broadcastTopic(roomCode), pong.toString())
            }
            "HIT" -> {
                val attackerId = json.optString("a")
                val targetId = json.optString("tg")
                val zone = json.optString("z", "CHEST")
                val weaponId = json.optString("w", WeaponRepository.all[0].id)
                val dist = json.optDouble("d", 4.0).toFloat()
                players[attackerId]?.lastSeenMs = now
                processAuthoritativeHit(attackerId, targetId, zone, weaponId, dist)
            }
        }
    }

    private fun autoBalanceTeam(): String {
        val blueCount = players.values.count { it.team == "BLUE" }
        val redCount = players.values.count { it.team == "RED" }
        return if (blueCount <= redCount) "BLUE" else "RED"
    }

    private fun processAuthoritativeHit(
        attackerId: String,
        targetId: String,
        zone: String,
        weaponId: String,
        distanceMeters: Float
    ) {
        if (phase != "ACTIVE") return
        val attacker = players[attackerId] ?: return
        val target = players[targetId] ?: return
        if (!attacker.alive || !target.alive) return
        if (attacker.id == target.id) return
        if (matchMode == MatchMode.TEAM_3V3 && attacker.team == target.team) return

        val now = System.currentTimeMillis()
        val weapon = WeaponRepository.byId(weaponId)
        val minInterval = (weapon.fireIntervalMs * 0.65f).toLong().coerceAtLeast(65L)
        if (now - attacker.lastShotMs < minInterval) return
        attacker.lastShotMs = now

        val zoneMult = when (zone) {
            "HEAD" -> 1.65f
            "LIMB" -> 0.78f
            else -> 1.0f
        }
        val distFalloff = if (distanceMeters > weapon.rangeMeters) 0.72f else 1.0f
        val damage = (weapon.damage * zoneMult * distFalloff).toInt().coerceAtLeast(8)

        target.hp = (target.hp - damage).coerceAtLeast(0)
        attacker.damageDealt += damage
        if (zone == "HEAD") attacker.headshots += 1

        var eliminated = false
        if (target.hp <= 0) {
            target.hp = 0
            target.alive = false
            attacker.kills += 1
            eliminated = true
        }

        val seq = ++eventSeq
        val dmgJson = JSONObject()
            .put("t", "DMG")
            .put("seq", seq)
            .put("a", attacker.id)
            .put("an", attacker.name)
            .put("tg", target.id)
            .put("tn", target.name)
            .put("d", damage)
            .put("hp", target.hp)
            .put("z", zone)
            .put("el", eliminated)
            .put("w", weapon.id)
        relay.publish(broadcastTopic(roomCode), dmgJson.toString())

        if (eliminated) {
            val tag = if (zone == "HEAD") " [HEADSHOT]" else ""
            broadcastFeed("${attacker.name} ELIMINATED ${target.name}$tag!")
            checkEliminationVictory()
        }
        broadcastRoomState()
    }

    private fun checkEliminationVictory() {
        if (phase != "ACTIVE" || players.size < 2) return
        if (matchMode == MatchMode.TEAM_3V3) {
            val blueAlive = players.values.count { it.team == "BLUE" && it.alive }
            val redAlive = players.values.count { it.team == "RED" && it.alive }
            val blueTotal = players.values.count { it.team == "BLUE" }
            val redTotal = players.values.count { it.team == "RED" }
            if (blueTotal > 0 && blueAlive == 0 && redTotal > 0) finishMatch("OMEGA RED VICTORY!")
            else if (redTotal > 0 && redAlive == 0 && blueTotal > 0) finishMatch("ALPHA BLUE VICTORY!")
        } else {
            val survivors = players.values.filter { it.alive }
            if (survivors.size <= 1) {
                val champ = survivors.firstOrNull()?.name ?: "DRAW"
                finishMatch("BOOYAH! $champ WINS!")
            }
        }
    }

    private fun concludeMatchByTimer() {
        if (phase != "ACTIVE") return
        if (matchMode == MatchMode.TEAM_3V3) {
            val blueAlive = players.values.count { it.team == "BLUE" && it.alive }
            val redAlive = players.values.count { it.team == "RED" && it.alive }
            finishMatch(when {
                blueAlive > redAlive -> "TIME UP — ALPHA BLUE WINS!"
                redAlive > blueAlive -> "TIME UP — OMEGA RED WINS!"
                else -> "TIME UP — DRAW!"
            })
        } else {
            val top = getPlayersSnapshot().firstOrNull()
            finishMatch("TIME UP — ${top?.name ?: "DRAW"} WINS!")
        }
    }

    private fun finishMatch(winText: String) {
        phase = "OVER"
        winnerText = winText
        val over = JSONObject().put("t", "OVER").put("win", winText)
        relay.publish(broadcastTopic(roomCode), over.toString())
        broadcastRoomState()
    }

    private fun broadcastFeed(msg: String) {
        relay.publish(broadcastTopic(roomCode), JSONObject().put("t", "FEED").put("m", msg).toString())
    }

    private fun broadcastRoomState() {
        val arr = JSONArray()
        for (p in players.values) {
            arr.put(
                JSONObject()
                    .put("id", p.id).put("n", p.name).put("tm", p.team)
                    .put("w", p.weaponId).put("sc", p.shirtColor).put("hp", p.hp)
                    .put("al", p.alive).put("k", p.kills).put("hs", p.headshots)
                    .put("dm", p.damageDealt).put("h", p.isHost)
            )
        }
        val timeLeft = if (phase == "ACTIVE") {
            (matchDurationSec - ((System.currentTimeMillis() - matchStartMs) / 1000L).toInt()).coerceAtLeast(0)
        } else matchDurationSec

        val stateJson = JSONObject()
            .put("t", "STATE").put("rc", roomCode).put("m", matchMode.name)
            .put("ph", phase).put("win", winnerText).put("tl", timeLeft)
            .put("r", roundNumber).put("pl", arr)
        relay.publish(broadcastTopic(roomCode), stateJson.toString())
    }

    private fun handleBroadcastInbound(type: String, json: JSONObject) {
        when (type) {
            "PONG" -> {
                if (json.optString("id") == localPlayerId) {
                    val sent = json.optLong("ts", 0L)
                    if (sent > 0L) {
                        pingMs = ((System.currentTimeMillis() - sent) / 2L).toInt().coerceIn(5, 999)
                        listener?.onPingUpdated(pingMs)
                    }
                }
            }
            "FEED" -> listener?.onKillFeed(json.optString("m"))
            "START" -> {
                val m = try { MatchMode.valueOf(json.optString("m")) } catch (_: Exception) { MatchMode.TEAM_3V3 }
                val r = json.optInt("r", 1)
                matchMode = m
                phase = "ACTIVE"
                winnerText = ""
                roundNumber = r
                if (!isHost && lastLaunchedRound != r) {
                    lastLaunchedRound = r
                    listener?.onMatchStarted(m)
                }
            }
            "DMG" -> {
                val ev = CloudDamageEvent(
                    seq = json.optLong("seq"),
                    attackerId = json.optString("a"),
                    attackerName = json.optString("an"),
                    targetId = json.optString("tg"),
                    targetName = json.optString("tn"),
                    damage = json.optInt("d"),
                    remainingHp = json.optInt("hp"),
                    zone = json.optString("z", "CHEST"),
                    eliminated = json.optBoolean("el", false),
                    weaponId = json.optString("w", WeaponRepository.all[0].id)
                )
                listener?.onDamageEvent(ev)
            }
            "STATE" -> {
                val mStr = json.optString("m", MatchMode.TEAM_3V3.name)
                matchMode = try { MatchMode.valueOf(mStr) } catch (_: Exception) { MatchMode.TEAM_3V3 }
                val prevPhase = phase
                phase = json.optString("ph", "LOBBY")
                winnerText = json.optString("win", "")
                val r = json.optInt("r", 1)
                roundNumber = r
                val timeLeft = json.optInt("tl", matchDurationSec)

                if (!isHost) {
                    val arr = json.optJSONArray("pl") ?: JSONArray()
                    val seenIds = HashSet<String>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val pid = o.getString("id")
                        seenIds.add(pid)
                        players[pid] = CloudPlayer(
                            id = pid,
                            name = o.optString("n", "AGENT"),
                            team = o.optString("tm", "FFA"),
                            weaponId = o.optString("w", WeaponRepository.all[0].id),
                            shirtColor = o.optString("sc", ShirtColorTag.AUTO.name),
                            hp = o.optInt("hp", 500),
                            maxHp = 500,
                            alive = o.optBoolean("al", true),
                            kills = o.optInt("k", 0),
                            headshots = o.optInt("hs", 0),
                            damageDealt = o.optInt("dm", 0),
                            isHost = o.optBoolean("h", false)
                        )
                    }
                    players.keys.retainAll(seenIds)

                    // CRITICAL FIX: If client missed the START packet or joined mid-start,
                    // automatically launch into AR Arena as soon as STATE reports ACTIVE!
                    if (phase == "ACTIVE" && lastLaunchedRound != r) {
                        lastLaunchedRound = r
                        listener?.onMatchStarted(matchMode)
                    }
                }

                val snap = CloudRoomSnapshot(
                    roomCode = json.optString("rc", roomCode),
                    mode = matchMode.name,
                    phase = phase,
                    winnerText = winnerText,
                    timeLeftSec = timeLeft,
                    roundNumber = roundNumber,
                    players = getPlayersSnapshot()
                )
                listener?.onRoomSnapshot(snap)

                if (prevPhase != "OVER" && phase == "OVER") {
                    listener?.onMatchOver(winnerText, snap)
                }
            }
            "OVER" -> {
                phase = "OVER"
                winnerText = json.optString("win", "MATCH COMPLETE")
                val snap = CloudRoomSnapshot(
                    roomCode = roomCode,
                    mode = matchMode.name,
                    phase = phase,
                    winnerText = winnerText,
                    timeLeftSec = 0,
                    roundNumber = roundNumber,
                    players = getPlayersSnapshot()
                )
                listener?.onMatchOver(winnerText, snap)
            }
        }
    }

    fun shutdown() {
        hostTickFuture?.cancel(true)
        clientHbFuture?.cancel(true)
        relay.disconnect()
        players.clear()
    }
}

object OnlineSquadSession {
    @Volatile var engine: CloudMatchEngine? = null

    fun clear() {
        engine?.shutdown()
        engine = null
    }
}
