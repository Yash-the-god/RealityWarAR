package com.realitywar.ar.combat

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 0f, -1f)
    }
}

enum class GameMode(val label: String) {
    SOLO_WAVES("SOLO WAVE CAMPAIGN"),
    SQUAD_FFA("SQUAD FREE-FOR-ALL"),
    SQUAD_TEAM_3V3("TEAM BATTLE 3v3"),
    PRACTICE_RANGE("PRACTICE CALIBRATION RANGE")
}

enum class TeamSide { NONE, BLUE, RED }

enum class EnemyArchetype {
    SCOUT,
    STRIKER,
    PHANTOM_DODGER,
    BOSS_DREADNOUGHT,
    SQUAD_AVATAR,
    PRACTICE_TARGET
}

data class MatchConfig(
    val mode: GameMode = GameMode.SOLO_WAVES,
    val playerName: String = "COMMANDER",
    val playerTeam: TeamSide = TeamSide.BLUE,
    val totalPlayers: Int = 6,
    val roomCode: String = "LOCAL"
)

data class CombatUnit(
    val id: Int,
    val callsign: String,
    val archetype: EnemyArchetype,
    val team: TeamSide,
    val isAlly: Boolean,
    var anchorPos: Vec3,
    var pos: Vec3,
    val orbitRadius: Float,
    var orbitSpeed: Float,
    var phase: Float,
    var hp: Int,
    val maxHp: Int,
    val radius: Float,
    val attackDamage: Int,
    val baseFireCooldown: Float,
    var fireTimer: Float,
    var hitFlash: Float = 0f,
    var dodgeCooldown: Float = 0f,
    var strafeOffset: Float = 0f,
    var respawnTimer: Float = 0f,
    var kills: Int = 0,
    var facingYawDeg: Float = 0f,
    var walkCycle: Float = 0f,
    var spawnProtected: Boolean = false
) {
    val isAlive: Boolean get() = hp > 0 && respawnTimer <= 0f
}

data class LaserBeam(
    val start: Vec3,
    val end: Vec3,
    var life: Float,
    val maxLife: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val width: Float
)

data class PlasmaBolt(
    var pos: Vec3,
    val vel: Vec3,
    var life: Float,
    val r: Float,
    val g: Float,
    val b: Float
)

data class ExplosionEffect(
    val pos: Vec3,
    var life: Float,
    val maxLife: Float,
    val isKill: Boolean,
    val r: Float,
    val g: Float,
    val b: Float
)

data class BloodParticle(
    var pos: Vec3,
    var vel: Vec3,
    var life: Float,
    val maxLife: Float,
    val size: Float,
    val r: Float,
    val g: Float,
    val b: Float
)

data class HitPopupEvent(
    val worldPos: Vec3,
    val damage: Int,
    val isHeadshot: Boolean,
    val isKill: Boolean
)

object BloodVfxSpawner {
    fun spawnBurst(
        targetList: MutableList<BloodParticle>,
        origin: Vec3,
        isKill: Boolean,
        isHeadshot: Boolean
    ) {
        val count = when {
            isKill -> 26
            isHeadshot -> 18
            else -> 13
        }
        for (i in 0 until count) {
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            val elev = Random.nextFloat() * 1.4f - 0.35f
            val speed = (if (isKill) 2.8f else 1.85f) * (0.45f + Random.nextFloat() * 0.85f)
            val vx = cos(angle) * speed
            val vy = sin(elev) * speed + (if (isKill) 1.15f else 0.75f)
            val vz = sin(angle) * speed
            val maxLife = if (isKill) 0.55f + Random.nextFloat() * 0.35f else 0.38f + Random.nextFloat() * 0.24f
            val bright = Random.nextFloat() < 0.65f
            val size = (if (isKill) 0.048f else 0.036f) * (0.7f + Random.nextFloat() * 0.8f)

            targetList.add(
                BloodParticle(
                    pos = origin + Vec3(
                        (Random.nextFloat() - 0.5f) * 0.14f,
                        (Random.nextFloat() - 0.5f) * 0.14f,
                        (Random.nextFloat() - 0.5f) * 0.14f
                    ),
                    vel = Vec3(vx, vy, vz),
                    life = maxLife,
                    maxLife = maxLife,
                    size = size,
                    r = if (bright) 0.96f else 0.62f,
                    g = if (bright) 0.04f else 0.01f,
                    b = if (bright) 0.08f else 0.02f
                )
            )
        }
        // Keep mobile particle count strictly capped for guaranteed 60 FPS
        while (targetList.size > 140) {
            targetList.removeAt(0)
        }
    }

    fun updateAll(list: MutableList<BloodParticle>, dt: Float) {
        val it = list.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            if (p.life <= 0f) {
                it.remove()
            } else {
                p.vel = Vec3(p.vel.x * (1f - dt * 1.8f), p.vel.y - 5.8f * dt, p.vel.z * (1f - dt * 1.8f))
                p.pos = p.pos + p.vel * dt
            }
        }
    }
}

enum class BlipType { ENEMY, BOSS, ALLY }

data class RadarBlip(
    val localRight: Float,
    val localForward: Float,
    val type: BlipType
)

data class CombatHudState(
    val mode: GameMode,
    val weapon: WeaponSpec,
    val evoLevel: Int,
    val score: Int,
    val wave: Int,
    val kills: Int,
    val deaths: Int,
    val blueScore: Int,
    val redScore: Int,
    val matchTimeSec: Int,
    val shotsFired: Int,
    val shotsHit: Int,
    val hitStreak: Int,
    val ammo: Int,
    val maxAmmo: Int,
    val isReloading: Boolean,
    val playerHp: Int,
    val maxPlayerHp: Int,
    val playerRespawnSec: Float,
    val targetLocked: Boolean,
    val lockedTargetName: String,
    val activeEnemies: Int,
    val isGameOver: Boolean,
    val bannerText: String,
    val killFeed: String,
    val damageFlash: Float,
    val radarBlips: List<RadarBlip>
)

enum class FireOutcome {
    NO_AMMO, COOLDOWN, MISS, HIT, KILL
}

class CombatEngine(val config: MatchConfig = MatchConfig()) {

    companion object {
        const val MAX_PLAYER_HP = 500
        const val SQUAD_MATCH_DURATION_SEC = 180f
    }

    val units = mutableListOf<CombatUnit>()
    val lasers = mutableListOf<LaserBeam>()
    val bolts = mutableListOf<PlasmaBolt>()
    val explosions = mutableListOf<ExplosionEffect>()
    val bloodParticles = mutableListOf<BloodParticle>()

    private var nextUnitId = 1
    var weapon: WeaponSpec = WeaponRepository.getSelected()
        private set

    var score = 0
        private set
    var wave = 1
        private set
    var kills = 0
        private set
    var bossKills = 0
        private set
    var deaths = 0
        private set
    var blueScore = 0
        private set
    var redScore = 0
        private set
    var shotsFired = 0
        private set
    var shotsHit = 0
        private set
    var hitStreak = 0
        private set

    var ammo = weapon.magSize
        private set
    var isReloading = false
        private set
    private var reloadTimer = 0f
    private var fireCooldown = 0f

    var recoilAmount = 0f
        private set
    var muzzleFlashTimer = 0f
        private set
    var damageFlash = 0f
        private set

    var playerHp = MAX_PLAYER_HP
        private set
    var playerRespawnTimer = 0f
        private set
    var matchTimeRemaining = SQUAD_MATCH_DURATION_SEC
        private set
    var isGameOver = false
        private set

    private var initialized = false
    private var waveDelayTimer = 0f
    private var waveClearAnnounced = false
    private var bannerText = ""
    private var bannerTimer = 0f
    private var killFeed = ""
    private var killFeedTimer = 0f

    var evoLevel = 1
        private set

    var onPlayerDamaged: ((Float) -> Unit)? = null
    var onEvoUpgrade: ((Int) -> Unit)? = null
    var onHitPopup: ((HitPopupEvent) -> Unit)? = null

    fun equipWeapon(spec: WeaponSpec) {
        weapon = spec
        ammo = spec.magSize
        isReloading = false
        reloadTimer = 0f
        fireCooldown = 0.12f
        showBanner("EQUIPPED: ${spec.name} [${spec.rangeClass.badge}]", 1.8f)
    }

    fun resetMatch(playerPos: Vec3, playerForward: Vec3) {
        units.clear()
        lasers.clear()
        bolts.clear()
        explosions.clear()
        bloodParticles.clear()
        weapon = WeaponRepository.getSelected()
        score = 0
        wave = 1
        kills = 0
        bossKills = 0
        deaths = 0
        blueScore = 0
        redScore = 0
        shotsFired = 0
        shotsHit = 0
        hitStreak = 0
        ammo = weapon.magSize
        isReloading = false
        reloadTimer = 0f
        fireCooldown = 0f
        playerHp = MAX_PLAYER_HP
        playerRespawnTimer = 0f
        matchTimeRemaining = SQUAD_MATCH_DURATION_SEC
        isGameOver = false
        evoLevel = 1
        initialized = true
        waveDelayTimer = 0f
        waveClearAnnounced = false

        when (config.mode) {
            GameMode.SOLO_WAVES -> spawnSoloWave(playerPos, playerForward)
            GameMode.SQUAD_FFA -> spawnSquadArena(playerPos, playerForward, isTeamMode = false)
            GameMode.SQUAD_TEAM_3V3 -> spawnSquadArena(playerPos, playerForward, isTeamMode = true)
            GameMode.PRACTICE_RANGE -> spawnPracticeTargets(playerPos, playerForward)
        }
    }

    private fun spawnPracticeTargets(playerPos: Vec3, playerForward: Vec3) {
        units.clear()
        val baseYaw = atan2(playerForward.x.toDouble(), -playerForward.z.toDouble()).toFloat()
        val configs = listOf(
            Triple(-0.55f, 2.4f, 0.0f),
            Triple(0.0f, 3.0f, 0.0f),
            Triple(0.55f, 2.4f, 0.0f),
            Triple(-0.35f, 4.0f, 1.35f),
            Triple(0.35f, 4.8f, 1.85f)
        )
        for ((idx, cfg) in configs.withIndex()) {
            val (yawOff, dist, speed) = cfg
            val yaw = baseYaw + yawOff
            val anchor = Vec3(
                playerPos.x + sin(yaw) * dist,
                playerPos.y + (if (idx % 2 == 0) 0.15f else -0.05f),
                playerPos.z - cos(yaw) * dist
            )
            val isMoving = speed > 0f
            units.add(
                CombatUnit(
                    id = nextUnitId++,
                    callsign = if (isMoving) "MOVING-${idx + 1}" else "STATIC-${idx + 1}",
                    archetype = EnemyArchetype.PRACTICE_TARGET,
                    team = TeamSide.RED,
                    isAlly = false,
                    anchorPos = anchor,
                    pos = anchor,
                    orbitRadius = if (isMoving) 0.75f else 0.0f,
                    orbitSpeed = speed,
                    phase = idx * 1.1f,
                    hp = 100,
                    maxHp = 100,
                    radius = if (dist > 4f) 0.34f else 0.30f,
                    attackDamage = 0,
                    baseFireCooldown = 999f,
                    fireTimer = 999f
                )
            )
        }
        showBanner("PRACTICE RANGE - STATIC & MOVING TARGETS READY", 2.8f)
    }

    private fun spawnSoloWave(playerPos: Vec3, playerForward: Vec3) {
        units.clear()
        waveClearAnnounced = false
        val count = (2 + wave).coerceAtMost(8)
        val hasBoss = wave % 3 == 0
        val speedScale = 1.0f + (wave - 1) * 0.22f
        val hpScale = 1.0f + (wave - 1) * 0.30f
        val dmgScale = 1.0f + (wave - 1) * 0.18f

        val baseYaw = atan2(playerForward.x.toDouble(), -playerForward.z.toDouble()).toFloat()

        for (i in 0 until count) {
            val archetype = when {
                hasBoss && i == 0 -> EnemyArchetype.BOSS_DREADNOUGHT
                wave >= 2 && i % 3 == 1 -> EnemyArchetype.PHANTOM_DODGER
                i % 2 == 0 -> EnemyArchetype.STRIKER
                else -> EnemyArchetype.SCOUT
            }

            val spreadArc = if (i < 5) 1.45f else 2.8f
            val t = if (count <= 1) 0f else (i.toFloat() / (count - 1).coerceAtLeast(1)) - 0.5f
            val yaw = baseYaw + t * spreadArc + Random.nextFloat() * 0.25f - 0.125f
            val dist = when (archetype) {
                EnemyArchetype.BOSS_DREADNOUGHT -> 3.4f
                EnemyArchetype.PHANTOM_DODGER -> Random.nextFloat() * 1.2f + 2.2f
                else -> Random.nextFloat() * 1.3f + 1.85f
            }
            val height = Random.nextFloat() * 0.85f - 0.15f

            val anchor = Vec3(
                playerPos.x + sin(yaw) * dist,
                playerPos.y + height,
                playerPos.z - cos(yaw) * dist
            )

            val baseHp = when (archetype) {
                EnemyArchetype.BOSS_DREADNOUGHT -> 320
                EnemyArchetype.STRIKER -> 125
                EnemyArchetype.PHANTOM_DODGER -> 105
                else -> 80
            }
            val finalHp = (baseHp * hpScale).toInt()
            val baseSpeed = when (archetype) {
                EnemyArchetype.BOSS_DREADNOUGHT -> 0.95f
                EnemyArchetype.PHANTOM_DODGER -> 2.15f
                EnemyArchetype.SCOUT -> 1.65f
                else -> 1.25f
            }
            val baseDmg = when (archetype) {
                EnemyArchetype.BOSS_DREADNOUGHT -> 32
                EnemyArchetype.STRIKER -> 20
                EnemyArchetype.PHANTOM_DODGER -> 16
                else -> 12
            }
            val fireCd = when (archetype) {
                EnemyArchetype.BOSS_DREADNOUGHT -> (2.0f / (1f + wave * 0.08f)).coerceAtLeast(1.05f)
                EnemyArchetype.STRIKER -> (2.4f / (1f + wave * 0.08f)).coerceAtLeast(1.2f)
                else -> (2.9f / (1f + wave * 0.08f)).coerceAtLeast(1.35f)
            }

            units.add(
                CombatUnit(
                    id = nextUnitId++,
                    callsign = when (archetype) {
                        EnemyArchetype.BOSS_DREADNOUGHT -> "DREADNOUGHT W$wave"
                        EnemyArchetype.PHANTOM_DODGER -> "PHANTOM-${i + 1}"
                        EnemyArchetype.STRIKER -> "STRIKER-${i + 1}"
                        else -> "SCOUT-${i + 1}"
                    },
                    archetype = archetype,
                    team = TeamSide.RED,
                    isAlly = false,
                    anchorPos = anchor,
                    pos = anchor,
                    orbitRadius = if (archetype == EnemyArchetype.BOSS_DREADNOUGHT) 0.7f else 0.55f + Random.nextFloat() * 0.35f,
                    orbitSpeed = baseSpeed * speedScale,
                    phase = Random.nextFloat() * 6.28f,
                    hp = finalHp,
                    maxHp = finalHp,
                    radius = if (archetype == EnemyArchetype.BOSS_DREADNOUGHT) 0.52f else 0.36f,
                    attackDamage = (baseDmg * dmgScale).toInt(),
                    baseFireCooldown = fireCd,
                    fireTimer = 1.4f + Random.nextFloat() * 1.8f
                )
            )
        }
        showBanner(
            if (hasBoss) "WAVE $wave - BOSS DREADNOUGHT DETECTED!" else "WAVE $wave - $count HOSTILES INBOUND",
            2.6f
        )
    }

    private fun spawnSquadArena(playerPos: Vec3, playerForward: Vec3, isTeamMode: Boolean) {
        units.clear()
        val botsCount = (config.totalPlayers - 1).coerceIn(1, 5)
        val names = listOf("VORTEX", "KIRA-9", "NOVA", "SPECTRE", "BLAZE", "TITAN")
        val baseYaw = atan2(playerForward.x.toDouble(), -playerForward.z.toDouble()).toFloat()

        val enemyTeam = if (config.playerTeam == TeamSide.BLUE) TeamSide.RED else TeamSide.BLUE
        val allySlots = if (isTeamMode) (config.totalPlayers / 2) - 1 else 0

        for (i in 0 until botsCount) {
            val isAlly = isTeamMode && i < allySlots
            val team = when {
                !isTeamMode -> TeamSide.NONE
                isAlly -> config.playerTeam
                else -> enemyTeam
            }
            val angle = baseYaw + ((i.toFloat() / botsCount) - 0.5f) * 2.2f + Random.nextFloat() * 0.25f
            val dist = Random.nextFloat() * 1.8f + 2.4f
            val anchor = Vec3(
                playerPos.x + sin(angle) * dist,
                playerPos.y - 0.1f,
                playerPos.z - cos(angle) * dist
            )
            units.add(
                CombatUnit(
                    id = nextUnitId++,
                    callsign = names[i % names.size],
                    archetype = EnemyArchetype.SQUAD_AVATAR,
                    team = team,
                    isAlly = isAlly,
                    anchorPos = anchor,
                    pos = anchor,
                    orbitRadius = 0.85f + Random.nextFloat() * 0.45f,
                    orbitSpeed = 1.15f + Random.nextFloat() * 0.55f,
                    phase = Random.nextFloat() * 6.28f,
                    hp = MAX_PLAYER_HP,
                    maxHp = MAX_PLAYER_HP,
                    radius = 0.44f,
                    attackDamage = 22,
                    baseFireCooldown = 1.85f,
                    fireTimer = 1.5f + Random.nextFloat() * 1.5f
                )
            )
        }
        val modeTitle = if (isTeamMode) {
            "TEAM BATTLE 3v3 - ROOM ${config.roomCode}"
        } else {
            "FREE FOR ALL (${config.totalPlayers}P) - ROOM ${config.roomCode}"
        }
        showBanner(modeTitle, 2.8f)
    }

    fun startReload(): Boolean {
        if (isReloading || ammo >= weapon.magSize || isGameOver || playerRespawnTimer > 0f) return false
        isReloading = true
        reloadTimer = if (config.mode == GameMode.PRACTICE_RANGE) weapon.reloadSeconds * 0.5f else weapon.reloadSeconds
        return true
    }

    fun update(dt: Float, playerPos: Vec3, playerForward: Vec3, playerRight: Vec3) {
        if (!initialized) {
            resetMatch(playerPos, playerForward)
            return
        }

        if (recoilAmount > 0f) recoilAmount = (recoilAmount - dt * 5.2f).coerceAtLeast(0f)
        if (muzzleFlashTimer > 0f) muzzleFlashTimer = (muzzleFlashTimer - dt).coerceAtLeast(0f)
        if (damageFlash > 0f) damageFlash = (damageFlash - dt * 2.4f).coerceAtLeast(0f)
        if (bannerTimer > 0f) { bannerTimer -= dt; if (bannerTimer <= 0f) bannerText = "" }
        if (killFeedTimer > 0f) { killFeedTimer -= dt; if (killFeedTimer <= 0f) killFeed = "" }

        BloodVfxSpawner.updateAll(bloodParticles, dt)

        if (isGameOver) return

        if (config.mode == GameMode.SQUAD_FFA || config.mode == GameMode.SQUAD_TEAM_3V3) {
            matchTimeRemaining = (matchTimeRemaining - dt).coerceAtLeast(0f)
            if (matchTimeRemaining <= 0f) {
                isGameOver = true
                val result = when {
                    config.mode == GameMode.SQUAD_TEAM_3V3 && blueScore > redScore -> "ALPHA BLUE VICTORY ($blueScore - $redScore)"
                    config.mode == GameMode.SQUAD_TEAM_3V3 && redScore > blueScore -> "OMEGA RED VICTORY ($redScore - $blueScore)"
                    config.mode == GameMode.SQUAD_TEAM_3V3 -> "TEAM DRAW ($blueScore - $redScore)"
                    else -> "MATCH COMPLETE - KILLS: $kills | SCORE: $score"
                }
                showBanner(result, 12f)
                return
            }
        }

        if (playerRespawnTimer > 0f) {
            playerRespawnTimer = (playerRespawnTimer - dt).coerceAtLeast(0f)
            if (playerRespawnTimer <= 0f) {
                playerHp = MAX_PLAYER_HP
                ammo = weapon.magSize
                isReloading = false
                showBanner("RE-DEPLOYED - 500 HP ONLINE", 1.8f)
            }
        }

        if (fireCooldown > 0f) fireCooldown = (fireCooldown - dt).coerceAtLeast(0f)

        if (isReloading) {
            reloadTimer -= dt
            if (reloadTimer <= 0f) {
                ammo = weapon.magSize
                isReloading = false
            }
        }

        if (config.mode == GameMode.SOLO_WAVES && units.none { it.isAlive }) {
            if (!waveClearAnnounced) {
                waveClearAnnounced = true
                showBanner("WAVE $wave CLEARED! +100 SHIELD REGEN", 2.0f)
            }
            waveDelayTimer += dt
            if (waveDelayTimer >= 2.0f) {
                waveDelayTimer = 0f
                wave++
                playerHp = (playerHp + 100).coerceAtMost(MAX_PLAYER_HP)
                spawnSoloWave(playerPos, playerForward)
            }
        }

        for (u in units) {
            if (!u.isAlive) {
                if (config.mode != GameMode.SOLO_WAVES) {
                    u.respawnTimer -= dt
                    if (u.respawnTimer <= 0f) {
                        u.hp = u.maxHp
                        if (config.mode != GameMode.PRACTICE_RANGE) {
                            val ang = Random.nextFloat() * 2f * PI.toFloat()
                            val dist = Random.nextFloat() * 2f + 2.6f
                            u.anchorPos = Vec3(playerPos.x + sin(ang) * dist, playerPos.y - 0.1f, playerPos.z - cos(ang) * dist)
                        }
                        u.pos = u.anchorPos
                    }
                }
                continue
            }

            val oldPos = u.pos
            u.phase += dt * u.orbitSpeed
            if (u.dodgeCooldown > 0f) u.dodgeCooldown = (u.dodgeCooldown - dt).coerceAtLeast(0f)
            if (u.hitFlash > 0f) u.hitFlash = (u.hitFlash - dt * 4.5f).coerceAtLeast(0f)

            val bobY = when (u.archetype) {
                EnemyArchetype.SQUAD_AVATAR -> sin(u.phase * 2.4f) * 0.04f
                EnemyArchetype.PRACTICE_TARGET -> if (u.orbitRadius > 0f) sin(u.phase * 1.4f) * 0.16f else 0f
                else -> sin(u.phase * 1.8f) * 0.22f
            }

            u.pos = Vec3(
                u.anchorPos.x + cos(u.phase) * u.orbitRadius + u.strafeOffset,
                u.anchorPos.y + bobY,
                u.anchorPos.z + sin(u.phase) * u.orbitRadius
            )

            // Face player & animate running legs
            val toPlayerX = playerPos.x - u.pos.x
            val toPlayerZ = playerPos.z - u.pos.z
            u.facingYawDeg = Math.toDegrees(atan2(toPlayerX.toDouble(), toPlayerZ.toDouble())).toFloat()
            val movedDist = (u.pos - oldPos).length()
            u.walkCycle += movedDist * 7.5f

            if (config.mode != GameMode.PRACTICE_RANGE) {
                u.fireTimer -= dt
                if (u.fireTimer <= 0f) {
                    u.fireTimer = u.baseFireCooldown * (0.75f + Random.nextFloat() * 0.55f)
                    handleUnitAttack(u, playerPos, playerRight)
                }
            }
        }

        val laserIt = lasers.iterator()
        while (laserIt.hasNext()) { val l = laserIt.next(); l.life -= dt; if (l.life <= 0f) laserIt.remove() }
        val boltIt = bolts.iterator()
        while (boltIt.hasNext()) { val b = boltIt.next(); b.pos = b.pos + b.vel * dt; b.life -= dt; if (b.life <= 0f) boltIt.remove() }
        val expIt = explosions.iterator()
        while (expIt.hasNext()) { val e = expIt.next(); e.life -= dt; if (e.life <= 0f) expIt.remove() }
    }

    private fun handleUnitAttack(attacker: CombatUnit, playerPos: Vec3, playerRight: Vec3) {
        if (attacker.isAlly) {
            val enemy = units.firstOrNull { it.isAlive && !it.isAlly } ?: return
            lasers.add(LaserBeam(attacker.pos, enemy.pos, 0.16f, 0.16f, 0.15f, 0.7f, 1.0f, 7f))
            enemy.hp -= attacker.attackDamage
            enemy.hitFlash = 0.8f
            BloodVfxSpawner.spawnBurst(bloodParticles, enemy.pos, enemy.hp <= 0, false)
            if (enemy.hp <= 0) handleBotKilledTarget(attacker, enemy)
            return
        }

        if ((config.mode == GameMode.SQUAD_FFA || config.mode == GameMode.SQUAD_TEAM_3V3) && Random.nextFloat() < 0.42f) {
            val otherTarget = units.firstOrNull {
                it.isAlive && it.id != attacker.id && (config.mode == GameMode.SQUAD_FFA || it.team != attacker.team)
            }
            if (otherTarget != null) {
                lasers.add(LaserBeam(attacker.pos, otherTarget.pos, 0.16f, 0.16f, 1.0f, 0.25f, 0.2f, 7f))
                otherTarget.hp -= attacker.attackDamage
                otherTarget.hitFlash = 0.8f
                BloodVfxSpawner.spawnBurst(bloodParticles, otherTarget.pos, otherTarget.hp <= 0, false)
                if (otherTarget.hp <= 0) handleBotKilledTarget(attacker, otherTarget)
                return
            }
        }

        if (playerRespawnTimer > 0f) return

        val targetPt = playerPos + Vec3(0f, -0.14f, 0f)
        val dir = (targetPt - attacker.pos).normalized()
        val toAttacker = (attacker.pos - playerPos).normalized()
        val stereoPan = toAttacker.dot(playerRight).coerceIn(-1f, 1f)

        val rCol = 1.0f
        val gCol = if (attacker.archetype == EnemyArchetype.BOSS_DREADNOUGHT) 0.55f else 0.15f
        val bCol = if (attacker.archetype == EnemyArchetype.BOSS_DREADNOUGHT) 0.05f else 0.28f

        lasers.add(LaserBeam(attacker.pos, targetPt, 0.20f, 0.20f, rCol, gCol, bCol, 9f))
        bolts.add(PlasmaBolt(attacker.pos, dir * 10f, 0.45f, rCol, gCol, bCol))

        playerHp = (playerHp - attacker.attackDamage).coerceAtLeast(0)
        damageFlash = 1.0f
        onPlayerDamaged?.invoke(stereoPan)

        if (playerHp <= 0) {
            deaths++
            if (config.mode == GameMode.SOLO_WAVES) {
                isGameOver = true
                showBanner("AGENT DOWN - WAVE $wave | SCORE $score", 12f)
            } else {
                if (config.mode == GameMode.SQUAD_TEAM_3V3) {
                    if (config.playerTeam == TeamSide.BLUE) redScore++ else blueScore++
                }
                playerRespawnTimer = 3.0f
                postKillFeed("${attacker.callsign} ELIMINATED ${config.playerName}")
            }
        }
    }

    private fun handleBotKilledTarget(killer: CombatUnit, victim: CombatUnit) {
        killer.kills++
        victim.respawnTimer = 3.0f
        explosions.add(ExplosionEffect(victim.pos, 0.45f, 0.45f, true, 1f, 0.15f, 0.15f))
        if (config.mode == GameMode.SQUAD_TEAM_3V3) {
            if (killer.team == TeamSide.BLUE) blueScore++ else redScore++
        }
        postKillFeed("${killer.callsign} ELIMINATED ${victim.callsign}")
    }

    fun inspectAimTarget(rayOrigin: Vec3, rayDir: Vec3): CombatUnit? {
        val hit = findClosestEnemyHit(rayOrigin, rayDir, weapon.maxRangeMeters)
        val unit = hit?.first
        if (unit != null && unit.archetype == EnemyArchetype.PHANTOM_DODGER && unit.dodgeCooldown <= 0f) {
            unit.strafeOffset += if (Random.nextBoolean()) 0.55f else -0.55f
            unit.strafeOffset = unit.strafeOffset.coerceIn(-1.1f, 1.1f)
            unit.dodgeCooldown = 1.6f
        }
        return unit
    }

    fun firePlayerWeapon(rayOrigin: Vec3, rayDir: Vec3, muzzlePos: Vec3, camRight: Vec3, camUp: Vec3): FireOutcome {
        if (isGameOver || playerRespawnTimer > 0f) return FireOutcome.COOLDOWN
        if (isReloading) return FireOutcome.NO_AMMO
        if (fireCooldown > 0f) return FireOutcome.COOLDOWN
        if (ammo <= 0) {
            startReload()
            return FireOutcome.NO_AMMO
        }

        ammo--
        shotsFired++
        fireCooldown = weapon.fireIntervalSec
        recoilAmount = (recoilAmount + weapon.recoilKick * 8f).coerceAtMost(1.0f)
        muzzleFlashTimer = 0.065f

        val skin = SkinRepository.getActive()
        val lr = if (skin.overrideEnergyColor) skin.r else weapon.primaryR
        val lg = if (skin.overrideEnergyColor) skin.g else weapon.primaryG
        val lb = if (skin.overrideEnergyColor) skin.b else weapon.primaryB

        val evoMultiplier = 1.0f + (evoLevel - 1) * 0.12f
        val beamWidth = when {
            weapon.id == "chronos_rail" -> 15f
            evoLevel >= 3 -> 12f
            else -> 9f
        }

        var bestOutcome = FireOutcome.MISS
        var hitAny = false

        for (p in 0 until weapon.pelletsPerShot) {
            val spreadX = (Random.nextFloat() * 2f - 1f) * weapon.spreadAngleRad
            val spreadY = (Random.nextFloat() * 2f - 1f) * weapon.spreadAngleRad
            val pelletDir = (rayDir + camRight * spreadX + camUp * spreadY).normalized()

            val hit = findClosestEnemyHit(rayOrigin, pelletDir, weapon.maxRangeMeters)
            if (hit == null) {
                val missEnd = rayOrigin + pelletDir * weapon.maxRangeMeters.coerceAtMost(35f)
                lasers.add(LaserBeam(muzzlePos, missEnd, 0.13f, 0.13f, lr, lg, lb, beamWidth))
            } else {
                hitAny = true
                val (unit, dist, isHeadshot) = hit
                val hitPoint = rayOrigin + pelletDir * dist
                lasers.add(LaserBeam(muzzlePos, hitPoint, 0.15f, 0.15f, lr, lg, lb, beamWidth))

                val hsMult = if (isHeadshot) 1.5f else 1.0f
                val dmg = (weapon.damagePerPellet * evoMultiplier * hsMult).toInt()
                unit.hp -= dmg
                unit.hitFlash = 1.0f

                val isKill = unit.hp <= 0
                // Spawn rich 3D crimson blood splatter burst right at impact point!
                BloodVfxSpawner.spawnBurst(bloodParticles, hitPoint, isKill, isHeadshot)
                onHitPopup?.invoke(HitPopupEvent(hitPoint, dmg, isHeadshot, isKill))

                if (isKill) {
                    kills++
                    if (unit.archetype == EnemyArchetype.BOSS_DREADNOUGHT) bossKills++
                    val pts = when (unit.archetype) {
                        EnemyArchetype.BOSS_DREADNOUGHT -> 500
                        EnemyArchetype.PHANTOM_DODGER -> 180
                        EnemyArchetype.SQUAD_AVATAR -> 200
                        EnemyArchetype.PRACTICE_TARGET -> 100
                        else -> 120
                    } + (if (isHeadshot) 50 else 0)
                    score += pts
                    when (config.mode) {
                        GameMode.SOLO_WAVES -> units.remove(unit)
                        GameMode.PRACTICE_RANGE -> unit.respawnTimer = 1.1f
                        else -> {
                            unit.respawnTimer = 3.0f
                            if (config.mode == GameMode.SQUAD_TEAM_3V3) {
                                if (config.playerTeam == TeamSide.BLUE) blueScore++ else redScore++
                            }
                        }
                    }
                    explosions.add(ExplosionEffect(unit.pos, 0.50f, 0.50f, true, 0.95f, 0.12f, 0.16f))
                    val hsTag = if (isHeadshot) " [HEADSHOT]" else ""
                    postKillFeed("${config.playerName}$hsTag ELIMINATED ${unit.callsign} (+$pts)")
                    checkEvoUpgrade()
                    bestOutcome = FireOutcome.KILL
                } else {
                    score += if (isHeadshot) 25 else 15
                    explosions.add(ExplosionEffect(hitPoint, 0.20f, 0.20f, false, 0.96f, 0.12f, 0.18f))
                    if (bestOutcome != FireOutcome.KILL) bestOutcome = FireOutcome.HIT
                }
            }
        }

        if (hitAny) {
            shotsHit++
            hitStreak++
        } else {
            hitStreak = 0
        }
        if (ammo == 0) startReload()
        return bestOutcome
    }

    private fun checkEvoUpgrade() {
        val nextTier = when {
            kills >= 6 -> 3
            kills >= 3 -> 2
            else -> 1
        }
        if (nextTier > evoLevel) {
            evoLevel = nextTier
            showBanner("${weapon.name} EVOLVED TO EVO TIER $evoLevel!", 2.5f)
            onEvoUpgrade?.invoke(evoLevel)
        }
    }

    private fun findClosestEnemyHit(rayOrigin: Vec3, rayDir: Vec3, maxRange: Float): Triple<CombatUnit, Float, Boolean>? {
        val dir = rayDir.normalized()
        var bestUnit: CombatUnit? = null
        var bestT = maxRange
        var bestHead = false

        for (u in units) {
            if (!u.isAlive || u.isAlly) continue
            // 1. Head / Core Critical Hitbox
            val headCenter = Vec3(u.pos.x, u.pos.y + u.radius * 0.78f, u.pos.z)
            val headR = u.radius * 0.52f
            val hT = raySphere(rayOrigin, dir, headCenter, headR, bestT)
            if (hT != null) {
                bestT = hT
                bestUnit = u
                bestHead = true
            }
            // 2. Main Body Hitbox
            val bodyR = u.radius * 1.32f
            val bT = raySphere(rayOrigin, dir, u.pos, bodyR, bestT)
            if (bT != null) {
                bestT = bT
                bestUnit = u
                bestHead = false
            }
        }
        return bestUnit?.let { Triple(it, bestT, bestHead) }
    }

    private fun raySphere(origin: Vec3, dir: Vec3, center: Vec3, radius: Float, maxT: Float): Float? {
        val oc = origin - center
        val b = oc.dot(dir)
        val c = oc.dot(oc) - radius * radius
        val disc = b * b - c
        if (disc < 0f) return null
        val sq = sqrt(disc)
        val t1 = -b - sq
        if (t1 in 0.12f..maxT) return t1
        val t2 = -b + sq
        if (t1 < 0.12f && t2 > 0.12f) return 0.18f
        return null
    }

    private fun showBanner(msg: String, durationSec: Float) {
        bannerText = msg
        bannerTimer = durationSec
    }

    private fun postKillFeed(msg: String) {
        killFeed = msg
        killFeedTimer = 3.2f
    }

    fun snapshot(playerPos: Vec3, playerForward: Vec3, lockedUnit: CombatUnit?): CombatHudState {
        val flatLen = sqrt(playerForward.x * playerForward.x + playerForward.z * playerForward.z).coerceAtLeast(1e-5f)
        val fx = playerForward.x / flatLen
        val fz = playerForward.z / flatLen
        val rx = -fz
        val rz = fx

        val blips = ArrayList<RadarBlip>(units.size)
        var activeEnemies = 0
        for (u in units) {
            if (!u.isAlive) continue
            if (!u.isAlly) activeEnemies++
            val dx = u.pos.x - playerPos.x
            val dz = u.pos.z - playerPos.z
            val localR = dx * rx + dz * rz
            val localF = dx * fx + dz * fz
            val type = when {
                u.isAlly -> BlipType.ALLY
                u.archetype == EnemyArchetype.BOSS_DREADNOUGHT -> BlipType.BOSS
                else -> BlipType.ENEMY
            }
            blips.add(RadarBlip(localR, localF, type))
        }

        return CombatHudState(
            mode = config.mode,
            weapon = weapon,
            evoLevel = evoLevel,
            score = score,
            wave = wave,
            kills = kills,
            deaths = deaths,
            blueScore = blueScore,
            redScore = redScore,
            matchTimeSec = matchTimeRemaining.toInt(),
            shotsFired = shotsFired,
            shotsHit = shotsHit,
            hitStreak = hitStreak,
            ammo = ammo,
            maxAmmo = weapon.magSize,
            isReloading = isReloading,
            playerHp = playerHp,
            maxPlayerHp = MAX_PLAYER_HP,
            playerRespawnSec = playerRespawnTimer,
            targetLocked = lockedUnit != null,
            lockedTargetName = lockedUnit?.let { "${it.callsign} (${it.hp} HP)" } ?: "",
            activeEnemies = activeEnemies,
            isGameOver = isGameOver,
            bannerText = bannerText,
            killFeed = killFeed,
            damageFlash = damageFlash,
            radarBlips = blips
        )
    }
}
