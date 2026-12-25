package com.realitywar.ar.combat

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

data class DroneEntity(
    val id: Int,
    val anchorPos: Vec3,
    var pos: Vec3,
    val orbitRadius: Float,
    val orbitSpeed: Float,
    var phase: Float,
    var hp: Int,
    val maxHp: Int,
    val radius: Float,
    var hitFlash: Float = 0f,
    var fireTimer: Float = 2.5f,
    val isBoss: Boolean = false
)

data class LaserBeam(
    val start: Vec3,
    val end: Vec3,
    var life: Float,
    val maxLife: Float,
    val isEnemy: Boolean
)

data class ExplosionEffect(
    val pos: Vec3,
    var life: Float,
    val maxLife: Float,
    val isKill: Boolean
)

data class CombatHudState(
    val score: Int,
    val wave: Int,
    val kills: Int,
    val shotsFired: Int,
    val shotsHit: Int,
    val ammo: Int,
    val maxAmmo: Int,
    val isReloading: Boolean,
    val playerHp: Int,
    val maxPlayerHp: Int,
    val targetLocked: Boolean,
    val activeDrones: Int,
    val isGameOver: Boolean
)

enum class FireOutcome {
    NO_AMMO, COOLDOWN, MISS, HIT, KILL
}

class CombatEngine {
    val drones = mutableListOf<DroneEntity>()
    val lasers = mutableListOf<LaserBeam>()
    val explosions = mutableListOf<ExplosionEffect>()

    private var nextDroneId = 1
    var score = 0
        private set
    var wave = 1
        private set
    var kills = 0
        private set
    var shotsFired = 0
        private set
    var shotsHit = 0
        private set

    val maxAmmo = 15
    var ammo = maxAmmo
        private set
    var isReloading = false
        private set
    private var reloadTimer = 0f
    private var fireCooldown = 0f

    val maxPlayerHp = 100
    var playerHp = maxPlayerHp
        private set
    var isGameOver = false
        private set

    var waveSpawned = false
        private set
    private var waveDelayTimer = 0f

    var onEnemyShotPlayer: (() -> Unit)? = null

    fun resetMatch(playerPos: Vec3) {
        drones.clear()
        lasers.clear()
        explosions.clear()
        score = 0
        wave = 1
        kills = 0
        shotsFired = 0
        shotsHit = 0
        ammo = maxAmmo
        isReloading = false
        reloadTimer = 0f
        fireCooldown = 0f
        playerHp = maxPlayerHp
        isGameOver = false
        waveSpawned = false
        spawnWave(playerPos)
    }

    fun spawnWave(playerPos: Vec3) {
        drones.clear()
        val count = (2 + wave).coerceAtMost(7)
        val hasBoss = wave % 3 == 0

        for (i in 0 until count) {
            val isBoss = hasBoss && i == 0
            val angle = ((i.toFloat() / count.coerceAtLeast(1)) * 2.0f * Math.PI.toFloat()) + Random.nextFloat() * 0.4f
            val dist = if (isBoss) 3.4f else Random.nextFloat() * 1.8f + 2.0f
            val heightOffset = Random.nextFloat() * 0.9f - 0.15f

            val anchor = Vec3(
                playerPos.x + sin(angle) * dist,
                playerPos.y + heightOffset,
                playerPos.z - cos(angle) * dist
            )
            val hp = if (isBoss) 120 + wave * 15 else 40 + wave * 10
            drones.add(
                DroneEntity(
                    id = nextDroneId++,
                    anchorPos = anchor,
                    pos = anchor,
                    orbitRadius = if (isBoss) 0.55f else Random.nextFloat() * 0.45f + 0.25f,
                    orbitSpeed = if (isBoss) 1.0f else Random.nextFloat() * 1.2f + 1.0f,
                    phase = Random.nextFloat() * 6.28f,
                    hp = hp,
                    maxHp = hp,
                    radius = if (isBoss) 0.34f else 0.24f,
                    fireTimer = Random.nextFloat() * 2.5f + 2.0f,
                    isBoss = isBoss
                )
            )
        }
        waveSpawned = true
    }

    fun startReload(): Boolean {
        if (isReloading || ammo == maxAmmo || isGameOver) return false
        isReloading = true
        reloadTimer = 1.2f
        return true
    }

    fun update(dt: Float, playerPos: Vec3) {
        if (isGameOver) return

        if (fireCooldown > 0f) fireCooldown = (fireCooldown - dt).coerceAtLeast(0f)

        if (isReloading) {
            reloadTimer -= dt
            if (reloadTimer <= 0f) {
                ammo = maxAmmo
                isReloading = false
            }
        }

        if (!waveSpawned) {
            spawnWave(playerPos)
        } else if (drones.isEmpty()) {
            waveDelayTimer += dt
            if (waveDelayTimer >= 1.6f) {
                waveDelayTimer = 0f
                wave++
                playerHp = (playerHp + 20).coerceAtMost(maxPlayerHp)
                spawnWave(playerPos)
            }
        }

        for (d in drones) {
            d.phase += dt * d.orbitSpeed
            val bobY = sin(d.phase * 1.7f) * 0.16f
            d.pos = Vec3(
                d.anchorPos.x + cos(d.phase) * d.orbitRadius,
                d.anchorPos.y + bobY,
                d.anchorPos.z + sin(d.phase) * d.orbitRadius
            )
            if (d.hitFlash > 0f) d.hitFlash = (d.hitFlash - dt * 4f).coerceAtLeast(0f)

            d.fireTimer -= dt
            if (d.fireTimer <= 0f) {
                d.fireTimer = (3.6f - wave * 0.15f).coerceAtLeast(1.8f) + Random.nextFloat() * 1.2f
                val targetEnd = playerPos + Vec3(0f, -0.15f, 0f)
                lasers.add(LaserBeam(d.pos, targetEnd, 0.22f, 0.22f, isEnemy = true))
                val dmg = if (d.isBoss) 12 else 6
                playerHp = (playerHp - dmg).coerceAtLeast(0)
                onEnemyShotPlayer?.invoke()
                if (playerHp <= 0) {
                    isGameOver = true
                }
            }
        }

        val laserIt = lasers.iterator()
        while (laserIt.hasNext()) {
            val l = laserIt.next()
            l.life -= dt
            if (l.life <= 0f) laserIt.remove()
        }

        val expIt = explosions.iterator()
        while (expIt.hasNext()) {
            val e = expIt.next()
            e.life -= dt
            if (e.life <= 0f) expIt.remove()
        }
    }

    fun isAimingAtAnyDrone(rayOrigin: Vec3, rayDir: Vec3): Boolean {
        return findClosestHit(rayOrigin, rayDir) != null
    }

    fun firePlayerWeapon(rayOrigin: Vec3, rayDir: Vec3, muzzlePos: Vec3): FireOutcome {
        if (isGameOver) return FireOutcome.COOLDOWN
        if (isReloading) return FireOutcome.NO_AMMO
        if (fireCooldown > 0f) return FireOutcome.COOLDOWN
        if (ammo <= 0) {
            startReload()
            return FireOutcome.NO_AMMO
        }

        ammo--
        shotsFired++
        fireCooldown = 0.16f

        val hit = findClosestHit(rayOrigin, rayDir)
        if (hit == null) {
            val missEnd = rayOrigin + rayDir * 22f
            lasers.add(LaserBeam(muzzlePos, missEnd, 0.12f, 0.12f, isEnemy = false))
            if (ammo == 0) startReload()
            return FireOutcome.MISS
        }

        val (drone, hitDist) = hit
        val hitPoint = rayOrigin + rayDir * hitDist
        lasers.add(LaserBeam(muzzlePos, hitPoint, 0.14f, 0.14f, isEnemy = false))

        shotsHit++
        drone.hp -= 25
        drone.hitFlash = 1.0f

        if (drone.hp <= 0) {
            drones.remove(drone)
            kills++
            score += if (drone.isBoss) 300 else 100
            explosions.add(ExplosionEffect(drone.pos, 0.45f, 0.45f, isKill = true))
            if (ammo == 0) startReload()
            return FireOutcome.KILL
        } else {
            score += 15
            explosions.add(ExplosionEffect(hitPoint, 0.22f, 0.22f, isKill = false))
            if (ammo == 0) startReload()
            return FireOutcome.HIT
        }
    }

    private fun findClosestHit(rayOrigin: Vec3, rayDir: Vec3): Pair<DroneEntity, Float>? {
        val dir = rayDir.normalized()
        var bestDrone: DroneEntity? = null
        var bestT = Float.MAX_VALUE

        for (d in drones) {
            val hitRadius = d.radius * 1.25f
            val oc = rayOrigin - d.pos
            val b = oc.dot(dir)
            val c = oc.dot(oc) - hitRadius * hitRadius
            val disc = b * b - c
            if (disc >= 0f) {
                val t = -b - sqrt(disc)
                if (t > 0.15f && t < 35f && t < bestT) {
                    bestT = t
                    bestDrone = d
                }
            }
        }
        return bestDrone?.let { it to bestT }
    }

    fun snapshot(targetLocked: Boolean): CombatHudState {
        return CombatHudState(
            score = score,
            wave = wave,
            kills = kills,
            shotsFired = shotsFired,
            shotsHit = shotsHit,
            ammo = ammo,
            maxAmmo = maxAmmo,
            isReloading = isReloading,
            playerHp = playerHp,
            maxPlayerHp = maxPlayerHp,
            targetLocked = targetLocked,
            activeDrones = drones.size,
            isGameOver = isGameOver
        )
    }
}
