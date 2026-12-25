package com.realitywar.ar.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.realitywar.ar.data.GameSettingsStore
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SciFiAudioSynth {
    private val sampleRate = 22050
    private val executor = Executors.newFixedThreadPool(4)

    private val pulsePcm = synthFrequencySweep(1480.0, 240.0, 0.12, 0.55)
    private val shotgunPcm = synthHeavyBlast(0.24, 0.80)
    private val smgPcm = synthFrequencySweep(2100.0, 620.0, 0.07, 0.45)
    private val railPcm = synthRailCrack(0.30, 0.85)

    private val hitPcm = synthPing(1950.0, 0.07, 0.65)
    private val explosionPcm = synthExplosion(0.36, 0.78)
    private val reloadPcm = synthReload(0.26, 0.50)
    private val damagePcm = synthFrequencySweep(310.0, 85.0, 0.22, 0.72)
    private val levelUpPcm = synthChime(0.35, 0.60)

    fun playWeaponFire(weaponId: String, pan: Float = 0.15f) {
        val buf = when (weaponId) {
            "nova_scatter" -> shotgunPcm
            "hyperion_v7" -> smgPcm
            "chronos_rail" -> railPcm
            else -> pulsePcm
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
        val leftGain = ((1f - pan) * 0.5f).coerceIn(0.15f, 1f) * vol
        val rightGain = ((1f + pan) * 0.5f).coerceIn(0.15f, 1f) * vol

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
                Thread.sleep((monoSamples.size * 1000L / sampleRate) + 35L)
                track.stop()
                track.release()
            } catch (_: Throwable) { }
        }
    }

    private fun synthFrequencySweep(fStart: Double, fEnd: Double, sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = fStart * Math.pow(fEnd / fStart, t)
            phase += 2.0 * PI * freq / sampleRate
            val env = exp(-t * 4.5)
            out[i] = clampPcm((sin(phase) * 0.72 + sin(phase * 2.0) * 0.28) * env * vol)
        }
        return out
    }

    private fun synthHeavyBlast(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var lp = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            lp = lp * 0.75 + Random.nextDouble(-1.0, 1.0) * 0.25
            val punch = sin(2.0 * PI * (180.0 * (1.0 - t * 0.75)) * i / sampleRate)
            out[i] = clampPcm((lp * 0.55 + punch * 0.45) * exp(-t * 5.2) * vol)
        }
        return out
    }

    private fun synthRailCrack(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            phase += 2.0 * PI * (2800.0 * Math.pow(0.05, t)) / sampleRate
            val crack = if (t < 0.08) Random.nextDouble(-1.0, 1.0) * 0.6 else 0.0
            val sub = sin(2.0 * PI * 95.0 * i / sampleRate) * 0.45
            out[i] = clampPcm((sin(phase) * 0.55 + crack + sub) * exp(-t * 3.8) * vol)
        }
        return out
    }

    private fun synthPing(freq: Double, sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            out[i] = clampPcm(sin(2.0 * PI * freq * i / sampleRate) * exp(-t * 9.5) * vol)
        }
        return out
    }

    private fun synthExplosion(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var lp = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            lp = lp * 0.84 + Random.nextDouble(-1.0, 1.0) * 0.16
            val sub = sin(2.0 * PI * (82.0 * (1.0 - t * 0.5)) * i / sampleRate)
            out[i] = clampPcm((lp * 0.65 + sub * 0.35) * exp(-t * 4.6) * vol)
        }
        return out
    }

    private fun synthReload(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = if (t < 0.45) 540.0 else 1040.0
            val lt = if (t < 0.45) t / 0.45 else (t - 0.45) / 0.55
            out[i] = clampPcm(sin(2.0 * PI * freq * i / sampleRate) * exp(-lt * 6.0) * vol)
        }
        return out
    }

    private fun synthChime(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = when {
                t < 0.33 -> 660.0
                t < 0.66 -> 880.0
                else -> 1320.0
            }
            out[i] = clampPcm(sin(2.0 * PI * freq * i / sampleRate) * exp(-t * 3.0) * vol)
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
