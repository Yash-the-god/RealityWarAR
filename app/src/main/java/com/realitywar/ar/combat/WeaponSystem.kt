package com.realitywar.ar.combat

import com.realitywar.ar.data.PlayerProfile

enum class MatchMode(val label: String) {
    TEAM_3V3("TEAM BATTLE 3v3"),
    FFA("FREE-FOR-ALL (INDIVIDUAL)")
}

enum class WeaponRangeClass(val badge: String) {
    SHORT("SHORT RANGE"),
    MID("MID RANGE"),
    RAPID("FAST SMG"),
    LONG("LONG RANGE")
}

data class WeaponSkin(
    val id: String,
    val name: String,
    val unlockHint: String,
    val requiredLevel: Int,
    val requiredKills: Int,
    val overrideEnergyColor: Boolean,
    val r: Float,
    val g: Float,
    val b: Float,
    val chassisR: Float,
    val chassisG: Float,
    val chassisB: Float,
    val accentHex: String
) {
    fun isUnlockedFor(profile: PlayerProfile): Boolean {
        return profile.level >= requiredLevel && profile.totalKills >= requiredKills
    }
}

data class WeaponSpec(
    val id: String,
    val name: String,
    val evoTitle: String,
    val rangeClass: WeaponRangeClass,
    val description: String,
    val damagePerPellet: Int,
    val pelletsPerShot: Int,
    val spreadAngleRad: Float,
    val fireRatePerSec: Float,
    val maxRangeMeters: Float,
    val magSize: Int,
    val reloadSeconds: Float,
    val autoFire: Boolean,
    val recoilKick: Float,
    val primaryR: Float,
    val primaryG: Float,
    val primaryB: Float,
    val accentHex: String,
    val barrelLengthScale: Float,
    val barrelWidthScale: Float,
    val dmgStat: Int,
    val rofStat: Int,
    val rangeStat: Int,
    val adsZoomLabel: String = "2X HOLO"
) {
    val fireIntervalSec: Float get() = 1f / fireRatePerSec
    val fireIntervalMs: Long get() = (fireIntervalSec * 1000f).toLong().coerceAtLeast(60L)
    val damage: Int get() = (damagePerPellet * pelletsPerShot).coerceAtMost(185)
    val rangeMeters: Float get() = maxRangeMeters
}

object SkinRepository {
    val skins: List<WeaponSkin> = listOf(
        WeaponSkin(
            id = "default_evo",
            name = "OBSIDIAN FACTORY",
            unlockHint = "Unlocked by default",
            requiredLevel = 1, requiredKills = 0,
            overrideEnergyColor = false,
            r = 0f, g = 0.95f, b = 1f,
            chassisR = 0.08f, chassisG = 0.11f, chassisB = 0.16f,
            accentHex = "#00F0FF"
        ),
        WeaponSkin(
            id = "emerald_matrix",
            name = "EMERALD MATRIX",
            unlockHint = "Unlock: 5 Kills",
            requiredLevel = 1, requiredKills = 5,
            overrideEnergyColor = true,
            r = 0.08f, g = 1.0f, b = 0.45f,
            chassisR = 0.05f, chassisG = 0.14f, chassisB = 0.09f,
            accentHex = "#10B981"
        ),
        WeaponSkin(
            id = "cyber_crimson",
            name = "CRIMSON OVERDRIVE",
            unlockHint = "Unlock: Level 2 & 15 Kills",
            requiredLevel = 2, requiredKills = 15,
            overrideEnergyColor = true,
            r = 1.0f, g = 0.12f, b = 0.30f,
            chassisR = 0.16f, chassisG = 0.05f, chassisB = 0.08f,
            accentHex = "#F43F5E"
        ),
        WeaponSkin(
            id = "void_plasma",
            name = "VOID AMETHYST",
            unlockHint = "Unlock: Level 3 & 35 Kills",
            requiredLevel = 3, requiredKills = 35,
            overrideEnergyColor = true,
            r = 0.72f, g = 0.25f, b = 1.0f,
            chassisR = 0.11f, chassisG = 0.06f, chassisB = 0.18f,
            accentHex = "#A855F7"
        ),
        WeaponSkin(
            id = "quantum_gold",
            name = "QUANTUM ROYAL GOLD",
            unlockHint = "Unlock: Level 5 & 60 Kills",
            requiredLevel = 5, requiredKills = 60,
            overrideEnergyColor = true,
            r = 1.0f, g = 0.85f, b = 0.14f,
            chassisR = 0.22f, chassisG = 0.18f, chassisB = 0.05f,
            accentHex = "#FACC15"
        )
    )

    @Volatile
    var activeSkinId: String = "default_evo"

    fun getActive(): WeaponSkin = skins.find { it.id == activeSkinId } ?: skins.first()
    fun getById(id: String): WeaponSkin = skins.find { it.id == id } ?: skins.first()
}

object WeaponRepository {
    val weapons: List<WeaponSpec> = listOf(
        WeaponSpec(
            id = "aether_x9",
            name = "AETHER-X9 PULSE",
            evoTitle = "EVO CYBER-ASSAULT",
            rangeClass = WeaponRangeClass.MID,
            description = "Precision full-auto laser rifle with crisp recoil control and evolving twin magnetic rails.",
            damagePerPellet = 48,
            pelletsPerShot = 1,
            spreadAngleRad = 0.006f,
            fireRatePerSec = 6.8f,
            maxRangeMeters = 42f,
            magSize = 30,
            reloadSeconds = 1.2f,
            autoFire = true,
            recoilKick = 0.042f,
            primaryR = 0.0f,
            primaryG = 0.95f,
            primaryB = 1.0f,
            accentHex = "#00F0FF",
            barrelLengthScale = 1.05f,
            barrelWidthScale = 1.0f,
            dmgStat = 70,
            rofStat = 76,
            rangeStat = 78,
            adsZoomLabel = "2X RED-DOT"
        ),
        WeaponSpec(
            id = "nova_scatter",
            name = "NOVA-SCATTER MK4",
            evoTitle = "EVO INFERNO CANNON",
            rangeClass = WeaponRangeClass.SHORT,
            description = "Devastating short-range 5-beam plasma shotgun. Shreds close targets in 2-3 blasts.",
            damagePerPellet = 34,
            pelletsPerShot = 5,
            spreadAngleRad = 0.080f,
            fireRatePerSec = 1.6f,
            maxRangeMeters = 18f,
            magSize = 8,
            reloadSeconds = 1.45f,
            autoFire = false,
            recoilKick = 0.105f,
            primaryR = 1.0f,
            primaryG = 0.34f,
            primaryB = 0.08f,
            accentHex = "#FF5722",
            barrelLengthScale = 0.82f,
            barrelWidthScale = 1.45f,
            dmgStat = 96,
            rofStat = 34,
            rangeStat = 38,
            adsZoomLabel = "1.5X CHOKE"
        ),
        WeaponSpec(
            id = "hyperion_v7",
            name = "HYPERION-V7 VOLT",
            evoTitle = "EVO PHANTOM SHREDDER",
            rangeClass = WeaponRangeClass.RAPID,
            description = "Ultra-fast submachine laser built for tracking sprinting and dodging enemies.",
            damagePerPellet = 28,
            pelletsPerShot = 1,
            spreadAngleRad = 0.018f,
            fireRatePerSec = 11.8f,
            maxRangeMeters = 28f,
            magSize = 44,
            reloadSeconds = 1.0f,
            autoFire = true,
            recoilKick = 0.028f,
            primaryR = 0.85f,
            primaryG = 0.18f,
            primaryB = 1.0f,
            accentHex = "#D946EF",
            barrelLengthScale = 0.74f,
            barrelWidthScale = 0.92f,
            dmgStat = 56,
            rofStat = 98,
            rangeStat = 60,
            adsZoomLabel = "1.5X REFLEX"
        ),
        WeaponSpec(
            id = "chronos_rail",
            name = "CHRONOS RAIL-01",
            evoTitle = "EVO SOLAR RAILGUN",
            rangeClass = WeaponRangeClass.LONG,
            description = "Long-range solar rail sniper. 175 base damage — brutal 288 damage on live headshots!",
            damagePerPellet = 175,
            pelletsPerShot = 1,
            spreadAngleRad = 0.001f,
            fireRatePerSec = 1.0f,
            maxRangeMeters = 80f,
            magSize = 6,
            reloadSeconds = 1.65f,
            autoFire = false,
            recoilKick = 0.125f,
            primaryR = 1.0f,
            primaryG = 0.84f,
            primaryB = 0.12f,
            accentHex = "#FACC15",
            barrelLengthScale = 1.48f,
            barrelWidthScale = 0.85f,
            dmgStat = 100,
            rofStat = 24,
            rangeStat = 100,
            adsZoomLabel = "4X SNIPER"
        )
    )

    val all: List<WeaponSpec> get() = weapons

    @Volatile
    var selectedWeaponId: String = weapons.first().id

    fun getSelected(): WeaponSpec = weapons.find { it.id == selectedWeaponId } ?: weapons.first()
    fun getById(id: String): WeaponSpec = weapons.find { it.id == id } ?: weapons.first()
    fun byId(id: String): WeaponSpec = getById(id)

    fun cycleNext(): WeaponSpec {
        val idx = weapons.indexOfFirst { it.id == selectedWeaponId }.coerceAtLeast(0)
        val next = weapons[(idx + 1) % weapons.size]
        selectedWeaponId = next.id
        return next
    }
}
