package com.realitywar.ar.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.realitywar.ar.data.GameSettingsStore
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Punchy Tactical Sci-Fi Audio Engine:
 * Replaces cartoon whistles with realistic layered gunfire transients (crack + sub-bass punch + bolt tail),
 * crisp CoD/BGMI hitmarker ticks, deep elimination bass boom, and mechanical reload click-clack.
 */
class SciFiAudioSynth {
    private val sampleRate = 22050
    private val executor = Executors.newFixedThreadPool(4)

    private val riflePcm = synthTacticalRifle(0.14, 0.85, basePunchHz = 155.0, crackVol = 0.72)
    private val shotgunPcm = synthHeavyShotgun(0.28, 0.92)
    private val smgPcm = synthTacticalRifle(0.085, 0.72, basePunchHz = 210.0, crackVol = 0.65)
    private val railPcm = synthRailSniper(0.34, 0.95)

    private val hitPcm = synthTacticalHitTick(0.055, 0.85)
    private val explosionPcm = synthEliminationBoom(0.40, 0.90)
    private val reloadPcm = synthMechanicalReload(0.34, 0.68)
    private val damagePcm = synthDamageThud(0.20, 0.85)
    private val levelUpPcm = synthChime(0.32, 0.62)

    fun playWeaponFire(weaponId: String, pan: Float = 0.12f) {
        val buf = when (weaponId) {
            "nova_scatter" -> shotgunPcm
            "hyperion_v7" -> smgPcm
            "chronos_rail" -> railPcm
            else -> riflePcm
        }
        playStereoSpatial(buf, pan)
    }

    fun playHit(pan: Float = 0f) = playStereoSpatial(hitPcm, pan)
    fun playExplosion(pan: Float = 0f) = playStereoSpatial(explosionPcm, pan)
    fun playReload() = playStereoSpatial(reloadPcm, 0.1f)
    fun playDamage(pan: Float = 0f) = playStereoSpatial(damagePcm, pan)
    fun playEvoLevelUp() = playStereoSpatial(levelUpPcm, 0f)

    private fun playStereoSpatial(monoSamples: ShortArray, panRaw: Float) {
        if (!GameSettingsStore.sfxEnabled) return
        val vol = GameSettingsStore.masterVolume
        val pan = panRaw.coerceIn(-1f, 1f)
        val leftGain = ((1f - pan) * 0.5f).coerceIn(0.20f, 1f) * vol
        val rightGain = ((1f + pan) * 0.5f).coerceIn(0.20f, 1f) * vol

        executor.execute {
            try {
                val stereo = ShortArray(monoSamples.size * 2)
                for (i in monoSamples.indices) {
                    val m = monoSamples[i].toFloat()
                    stereo[i * 2] = (m * leftGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    stereo[i * 2 + 1] = (m * rightGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(stereo.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(stereo, 0, stereo.size)
                track.play()
                Thread.sleep((monoSamples.size * 1000L / sampleRate) + 30L)
                track.stop()
                track.release()
            } catch (_: Throwable) { }
        }
    }

    private fun synthTacticalRifle(sec: Double, vol: Double, basePunchHz: Double, crackVol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var lp = 0.0
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val noise = Random.nextDouble(-1.0, 1.0)
            lp = lp * 0.62 + noise * 0.38
            val snap = if (t < 0.14) noise * exp(-t * 28.0) * crackVol else 0.0
            val freq = basePunchHz * (1.0 - t * 0.65)
            phase += 2.0 * PI * freq / sampleRate
            val punch = sin(phase) * exp(-t * 11.0) * 0.85
            val body = lp * exp(-t * 8.5) * 0.65
            val s = tanh((snap + punch + body) * 1.4) * vol
            out[i] = clampPcm(s)
        }
        return out
    }

    private fun synthHeavyShotgun(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var lp = 0.0
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val noise = Random.nextDouble(-1.0, 1.0)
            lp = lp * 0.78 + noise * 0.22
            val crack = if (t < 0.10) noise * exp(-t * 20.0) * 0.9 else 0.0
            phase += 2.0 * PI * (115.0 * (1.0 - t * 0.6)) / sampleRate
            val sub = sin(phase) * exp(-t * 6.5) * 0.95
            val blast = lp * exp(-t * 5.0) * 0.85
            out[i] = clampPcm(tanh((crack + sub + blast) * 1.6) * vol)
        }
        return out
    }

    private fun synthRailSniper(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var lp = 0.0
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val noise = Random.nextDouble(-1.0, 1.0)
            lp = lp * 0.70 + noise * 0.30
            val crack = noise * exp(-t * 18.0) * 0.95
            phase += 2.0 * PI * (92.0 * (1.0 - t * 0.45)) / sampleRate
            val thunder = sin(phase) * exp(-t * 4.2) * 0.85
            val tail = lp * exp(-t * 4.5) * 0.72
            out[i] = clampPcm(tanh((crack + thunder + tail) * 1.65) * vol)
        }
        return out
    }

    // Crisp BGMI / Call of Duty tactile hitmarker click-tick
    private fun synthTacticalHitTick(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val click = (sin(2.0 * PI * 2400.0 * i / sampleRate) * 0.55 +
                sin(2.0 * PI * 3600.0 * i / sampleRate) * 0.35 +
                Random.nextDouble(-0.4, 0.4)) * exp(-t * 22.0)
            out[i] = clampPcm(click * vol)
        }
        return out
    }

    private fun synthEliminationBoom(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var lp = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            lp = lp * 0.84 + Random.nextDouble(-1.0, 1.0) * 0.16
            val sub = sin(2.0 * PI * (78.0 * (1.0 - t * 0.4)) * i / sampleRate)
            val confirmPing = if (t < 0.25) sin(2.0 * PI * 1420.0 * i / sampleRate) * exp(-t * 14.0) * 0.35 else 0.0
            out[i] = clampPcm(tanh((lp * 0.6 + sub * 0.55) * exp(-t * 4.4) + confirmPing) * vol)
        }
        return out
    }

    private fun synthMechanicalReload(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val magOut = if (t in 0.02..0.16) Random.nextDouble(-1.0, 1.0) * exp(-(t - 0.02) * 32.0) * 0.7 else 0.0
            val magIn = if (t in 0.42..0.60) (sin(2.0 * PI * 420.0 * i / sampleRate) * 0.5 + Random.nextDouble(-0.6, 0.6)) * exp(-(t - 0.42) * 26.0) else 0.0
            val boltRack = if (t in 0.72..0.95) (sin(2.0 * PI * 980.0 * i / sampleRate) * 0.45 + Random.nextDouble(-0.7, 0.7)) * exp(-(t - 0.72) * 24.0) else 0.0
            out[i] = clampPcm((magOut + magIn + boltRack) * vol)
        }
        return out
    }

    private fun synthDamageThud(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val thud = sin(2.0 * PI * (120.0 * (1.0 - t * 0.6)) * i / sampleRate) * exp(-t * 9.0)
            out[i] = clampPcm(thud * vol)
        }
        return out
    }

    private fun synthChime(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = when { t < 0.33 -> 660.0; t < 0.66 -> 880.0; else -> 1320.0 }
            out[i] = clampPcm(sin(2.0 * PI * freq * i / sampleRate) * exp(-t * 3.5) * vol)
        }
        return out
    }

    private fun clampPcm(s: Double): Short {
        return (s * Short.MAX_VALUE).toInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
    }

    fun release() {
        executor.shutdownNow()
    }
}
