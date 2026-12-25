package com.realitywar.ar.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MatchHistoryEntry(
    val timestamp: String,
    val mode: String,
    val weaponName: String,
    val kills: Int,
    val score: Int,
    val waveOrResult: String,
    val accuracyPct: Int,
    val xpGained: Int
)

data class AchievementDef(
    val id: String,
    val title: String,
    val description: String,
    val unlocked: Boolean
)

data class PlayerProfile(
    val callsign: String,
    val xp: Int,
    val level: Int,
    val rankTitle: String,
    val xpInCurrentLevel: Int,
    val xpForNextLevel: Int,
    val totalKills: Int,
    val totalMatches: Int,
    val bestWave: Int,
    val bestScore: Int,
    val totalShotsFired: Int,
    val totalShotsHit: Int,
    val multiplayerMatches: Int,
    val bossKills: Int,
    val selectedSkinId: String
) {
    val careerAccuracyPct: Int
        get() = if (totalShotsFired > 0) (totalShotsHit * 100 / totalShotsFired) else 0
}

data class MatchRewardSummary(
    val xpEarned: Int,
    val leveledUp: Boolean,
    val newLevel: Int,
    val newlyUnlockedAchievements: List<String>
)

object PlayerProfileStore {
    private const val PREFS = "rw_profile_v4"

    fun loadProfile(context: Context): PlayerProfile {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val xp = sp.getInt("xp", 0)
        val level = computeLevel(xp)
        val levelStartXp = xpThresholdForLevel(level)
        val nextLevelXp = xpThresholdForLevel(level + 1)

        return PlayerProfile(
            callsign = sp.getString("callsign", "YASH-PRO") ?: "YASH-PRO",
            xp = xp,
            level = level,
            rankTitle = rankForLevel(level),
            xpInCurrentLevel = (xp - levelStartXp).coerceAtLeast(0),
            xpForNextLevel = (nextLevelXp - levelStartXp).coerceAtLeast(100),
            totalKills = sp.getInt("kills", 0),
            totalMatches = sp.getInt("matches", 0),
            bestWave = sp.getInt("best_wave", 1),
            bestScore = sp.getInt("best_score", 0),
            totalShotsFired = sp.getInt("shots_fired", 0),
            totalShotsHit = sp.getInt("shots_hit", 0),
            multiplayerMatches = sp.getInt("mp_matches", 0),
            bossKills = sp.getInt("boss_kills", 0),
            selectedSkinId = sp.getString("skin_id", "default_evo") ?: "default_evo"
        )
    }

    fun saveCallsign(context: Context, name: String) {
        val clean = name.trim().uppercase().take(14).ifBlank { "AGENT" }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("callsign", clean).apply()
    }

    fun saveSelectedSkin(context: Context, skinId: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("skin_id", skinId).apply()
    }

    fun getSelectedSkinId(context: Context): String {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("skin_id", "default_evo") ?: "default_evo"
    }

    fun recordMatchResult(
        context: Context,
        modeLabel: String,
        weaponName: String,
        kills: Int,
        score: Int,
        wave: Int,
        shotsFired: Int,
        shotsHit: Int,
        isMultiplayer: Boolean,
        bossKillsInMatch: Int,
        resultSummary: String
    ): MatchRewardSummary {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val beforeProfile = loadProfile(context)
        val beforeUnlocked = getAchievements(context).filter { it.unlocked }.map { it.id }.toSet()

        val acc = if (shotsFired > 0) (shotsHit * 100 / shotsFired) else 0
        val xpGained = (kills * 35) + (wave * 25) + (score / 12) + (if (isMultiplayer) 60 else 25) + (bossKillsInMatch * 100)

        val newXp = beforeProfile.xp + xpGained
        val newLevel = computeLevel(newXp)
        val newKills = beforeProfile.totalKills + kills
        val newMatches = beforeProfile.totalMatches + 1
        val newBestWave = maxOf(beforeProfile.bestWave, wave)
        val newBestScore = maxOf(beforeProfile.bestScore, score)
        val newFired = beforeProfile.totalShotsFired + shotsFired
        val newHit = beforeProfile.totalShotsHit + shotsHit
        val newMp = beforeProfile.multiplayerMatches + (if (isMultiplayer) 1 else 0)
        val newBoss = beforeProfile.bossKills + bossKillsInMatch

        val history = loadHistoryJson(sp)
        val ts = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date())
        val entry = JSONObject().apply {
            put("ts", ts)
            put("mode", modeLabel)
            put("weapon", weaponName)
            put("kills", kills)
            put("score", score)
            put("res", resultSummary)
            put("acc", acc)
            put("xp", xpGained)
        }
        val updatedArr = JSONArray().apply {
            put(entry)
            for (i in 0 until minOf(history.length(), 19)) {
                put(history.getJSONObject(i))
            }
        }

        sp.edit()
            .putInt("xp", newXp)
            .putInt("kills", newKills)
            .putInt("matches", newMatches)
            .putInt("best_wave", newBestWave)
            .putInt("best_score", newBestScore)
            .putInt("shots_fired", newFired)
            .putInt("shots_hit", newHit)
            .putInt("mp_matches", newMp)
            .putInt("boss_kills", newBoss)
            .putString("history_json", updatedArr.toString())
            .apply()

        val afterAchievements = getAchievements(context)
        val newlyUnlocked = afterAchievements.filter { it.unlocked && it.id !in beforeUnlocked }.map { it.title }

        return MatchRewardSummary(
            xpEarned = xpGained,
            leveledUp = newLevel > beforeProfile.level,
            newLevel = newLevel,
            newlyUnlockedAchievements = newlyUnlocked
        )
    }

    fun loadMatchHistory(context: Context): List<MatchHistoryEntry> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = loadHistoryJson(sp)
        val list = ArrayList<MatchHistoryEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                MatchHistoryEntry(
                    timestamp = o.optString("ts", ""),
                    mode = o.optString("mode", "ARENA"),
                    weaponName = o.optString("weapon", "EVO GUN"),
                    kills = o.optInt("kills", 0),
                    score = o.optInt("score", 0),
                    waveOrResult = o.optString("res", ""),
                    accuracyPct = o.optInt("acc", 0),
                    xpGained = o.optInt("xp", 0)
                )
            )
        }
        return list
    }

    fun getAchievements(context: Context): List<AchievementDef> {
        val p = loadProfile(context)
        return listOf(
            AchievementDef("first_blood", "FIRST BLOOD", "Eliminate your first AR target", p.totalKills >= 1),
            AchievementDef("evo_hunter", "DRONE HUNTER", "Reach 25 total eliminations", p.totalKills >= 25),
            AchievementDef("centurion", "CENTURION AGENT", "Reach 100 total eliminations", p.totalKills >= 100),
            AchievementDef("wave_survivor", "WAVE 4 SURVIVOR", "Reach Wave 4 in Solo Campaign", p.bestWave >= 4),
            AchievementDef("boss_slayer", "DREADNOUGHT SLAYER", "Destroy a Boss Dreadnought", p.bossKills >= 1),
            AchievementDef("sharpshooter", "LASER SHARPSHOOTER", "Maintain 60%+ career accuracy (20+ shots)", p.totalShotsFired >= 20 && p.careerAccuracyPct >= 60),
            AchievementDef("squad_commander", "SQUAD DEPLOYER", "Complete a Squad Multiplayer match", p.multiplayerMatches >= 1),
            AchievementDef("overlord", "REALITY VETERAN", "Reach Agent Level 5", p.level >= 5)
        )
    }

    private fun loadHistoryJson(sp: android.content.SharedPreferences): JSONArray {
        return try {
            JSONArray(sp.getString("history_json", "[]") ?: "[]")
        } catch (_: Exception) { JSONArray() }
    }

    private fun xpThresholdForLevel(level: Int): Int {
        if (level <= 1) return 0
        val n = level - 1
        return n * 250 + (n * n * 65)
    }

    private fun computeLevel(xp: Int): Int {
        var lvl = 1
        while (lvl < 50 && xp >= xpThresholdForLevel(lvl + 1)) {
            lvl++
        }
        return lvl
    }

    private fun rankForLevel(level: Int): String = when {
        level >= 15 -> "REALITY OVERLORD"
        level >= 10 -> "QUANTUM COMMANDER"
        level >= 6 -> "CYBER VANGUARD"
        level >= 3 -> "TACTICAL STRIKER"
        else -> "AR OPERATIVE"
    }
}
