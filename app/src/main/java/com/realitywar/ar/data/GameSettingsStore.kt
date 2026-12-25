package com.realitywar.ar.data

import android.content.Context
import com.realitywar.ar.hardware.GraphicsProfile

enum class AimSensitivityMode(val label: String, val multiplier: Float) {
    PRECISION("PRECISION (SMOOTH)", 0.72f),
    BALANCED("BALANCED", 1.0f),
    SNAPPY("SNAPPY (FAST)", 1.32f)
}

object GameSettingsStore {
    private const val PREFS = "rw_settings_v4"

    @Volatile var graphicsProfile: GraphicsProfile = GraphicsProfile.ADAPTIVE
        private set
    @Volatile var aimSensitivity: AimSensitivityMode = AimSensitivityMode.BALANCED
        private set
    @Volatile var sfxEnabled: Boolean = true
        private set
    @Volatile var masterVolume: Float = 0.85f
        private set
    @Volatile var hapticsEnabled: Boolean = true
        private set
    @Volatile var depthOcclusionEnabled: Boolean = true
        private set
    @Volatile var locationTagEnabled: Boolean = false
        private set

    fun load(context: Context) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        graphicsProfile = try {
            GraphicsProfile.valueOf(sp.getString("gfx", GraphicsProfile.ADAPTIVE.name)!!)
        } catch (_: Exception) { GraphicsProfile.ADAPTIVE }
        aimSensitivity = try {
            AimSensitivityMode.valueOf(sp.getString("aim", AimSensitivityMode.BALANCED.name)!!)
        } catch (_: Exception) { AimSensitivityMode.BALANCED }
        sfxEnabled = sp.getBoolean("sfx", true)
        masterVolume = sp.getFloat("vol", 0.85f).coerceIn(0.1f, 1.0f)
        hapticsEnabled = sp.getBoolean("haptics", true)
        depthOcclusionEnabled = sp.getBoolean("depth", true)
        locationTagEnabled = sp.getBoolean("loc", false)
    }

    fun setGraphicsProfile(context: Context, profile: GraphicsProfile) {
        graphicsProfile = profile
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("gfx", profile.name).apply()
    }

    fun setAimSensitivity(context: Context, mode: AimSensitivityMode) {
        aimSensitivity = mode
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("aim", mode.name).apply()
    }

    fun setSfxEnabled(context: Context, enabled: Boolean) {
        sfxEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("sfx", enabled).apply()
    }

    fun setMasterVolume(context: Context, vol: Float) {
        masterVolume = vol.coerceIn(0.1f, 1.0f)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat("vol", masterVolume).apply()
    }

    fun setHapticsEnabled(context: Context, enabled: Boolean) {
        hapticsEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("haptics", enabled).apply()
    }

    fun setDepthOcclusionEnabled(context: Context, enabled: Boolean) {
        depthOcclusionEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("depth", enabled).apply()
    }

    fun setLocationTagEnabled(context: Context, enabled: Boolean) {
        locationTagEnabled = enabled
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("loc", enabled).apply()
    }
}
