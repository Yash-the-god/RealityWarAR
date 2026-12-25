package com.realitywar.ar.combat

import com.realitywar.ar.data.PlayerProfile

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
    val rangeStat: Int
) {
    val fireIntervalSec: Float get() = 1f / fireRatePerSec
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
            description = "Balanced alien plasma assault rifle. High precision auto-fire with evolving twin magnetic rails.",
            damagePerPellet = 42,
            pelletsPerShot = 1,
            spreadAngleRad = 0.008f,
            fireRatePerSec = 6.8f,
            maxRangeMeters = 40f,
            magSize = 28,
            reloadSeconds = 1.25f,
            autoFire = true,
            recoilKick = 0.045f,
            primaryR = 0.0f,
            primaryG = 0.95f,
            primaryB = 1.0f,
            accentHex = "#00F0FF",
            barrelLengthScale = 1.05f,
            barrelWidthScale = 1.0f,
            dmgStat = 68,
            rofStat = 75,
            rangeStat = 76
        ),
        WeaponSpec(
            id = "nova_scatter",
            name = "NOVA-SCATTER MK4",
            evoTitle = "EVO INFERNO CANNON",
            rangeClass = WeaponRangeClass.SHORT,
            description = "Brutal short-range 5-beam plasma shotgun. Annihilates close drones and enemy avatars in 1-2 blasts.",
            damagePerPellet = 34,
            pelletsPerShot = 5,
            spreadAngleRad = 0.085f,
            fireRatePerSec = 1.55f,
            maxRangeMeters = 16f,
            magSize = 8,
            reloadSeconds = 1.55f,
            autoFire = false,
            recoilKick = 0.11f,
            primaryR = 1.0f,
            primaryG = 0.34f,
            primaryB = 0.08f,
            accentHex = "#FF5722",
            barrelLengthScale = 0.82f,
            barrelWidthScale = 1.45f,
            dmgStat = 96,
            rofStat = 32,
            rangeStat = 35
        ),
        WeaponSpec(
            id = "hyperion_v7",
            name = "HYPERION-V7 VOLT",
            evoTitle = "EVO PHANTOM SHREDDER",
            rangeClass = WeaponRangeClass.RAPID,
            description = "Hyper-velocity submachine laser. Extreme fire rate melts shields and tracks fast Phantom Dodgers.",
            damagePerPellet = 23,
            pelletsPerShot = 1,
            spreadAngleRad = 0.022f,
            fireRatePerSec = 12.2f,
            maxRangeMeters = 26f,
            magSize = 44,
            reloadSeconds = 1.05f,
            autoFire = true,
            recoilKick = 0.032f,
            primaryR = 0.85f,
            primaryG = 0.18f,
            primaryB = 1.0f,
            accentHex = "#D946EF",
            barrelLengthScale = 0.74f,
            barrelWidthScale = 0.92f,
            dmgStat = 52,
            rofStat = 98,
            rangeStat = 58
        ),
        WeaponSpec(
            id = "chronos_rail",
            name = "CHRONOS RAIL-01",
            evoTitle = "EVO SOLAR RAILGUN",
            rangeClass = WeaponRangeClass.LONG,
            description = "Long-range hyper-rail sniper. Fires a blinding solar-gold beam capable of devastating boss cores.",
            damagePerPellet = 165,
            pelletsPerShot = 1,
            spreadAngleRad = 0.001f,
            fireRatePerSec = 0.95f,
            maxRangeMeters = 75f,
            magSize = 6,
            reloadSeconds = 1.75f,
            autoFire = false,
            recoilKick = 0.13f,
            primaryR = 1.0f,
            primaryG = 0.84f,
            primaryB = 0.12f,
            accentHex = "#FACC15",
            barrelLengthScale = 1.48f,
            barrelWidthScale = 0.85f,
            dmgStat = 100,
            rofStat = 22,
            rangeStat = 100
        )
    )

    @Volatile
    var selectedWeaponId: String = weapons.first().id

    fun getSelected(): WeaponSpec = weapons.find { it.id == selectedWeaponId } ?: weapons.first()

    fun getById(id: String): WeaponSpec = weapons.find { it.id == id } ?: weapons.first()

    fun cycleNext(): WeaponSpec {
        val idx = weapons.indexOfFirst { it.id == selectedWeaponId }.coerceAtLeast(0)
        val next = weapons[(idx + 1) % weapons.size]
        selectedWeaponId = next.id
        return next
    }
}
