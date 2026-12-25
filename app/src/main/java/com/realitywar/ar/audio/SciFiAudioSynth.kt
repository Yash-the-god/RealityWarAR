package com.realitywar.ar.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SciFiAudioSynth {
    private val sampleRate = 22050
    private val executor = Executors.newFixedThreadPool(3)

    private val laserPcm: ShortArray = synthFrequencySweep(1400.0, 220.0, 0.14, 0.55)
    private val hitPcm: ShortArray = synthPing(1850.0, 0.08, 0.65)
    private val explosionPcm: ShortArray = synthExplosion(0.32, 0.75)
    private val reloadPcm: ShortArray = synthReload(0.28, 0.50)
    private val damagePcm: ShortArray = synthFrequencySweep(320.0, 95.0, 0.22, 0.70)

    fun playLaser() = playBuffer(laserPcm)
    fun playHit() = playBuffer(hitPcm)
    fun playExplosion() = playBuffer(explosionPcm)
    fun playReload() = playBuffer(reloadPcm)
    fun playDamage() = playBuffer(damagePcm)

    private fun playBuffer(samples: ShortArray) {
        executor.execute {
            try {
                val byteCount = samples.size * 2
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
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(byteCount)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                val durationMs = (samples.size * 1000L / sampleRate) + 40L
                Thread.sleep(durationMs)
                track.stop()
                track.release()
            } catch (_: Throwable) {
                // Ignore audio contention on rapid fire
            }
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
            val env = exp(-t * 4.2)
            val s = (sin(phase) * 0.75 + sin(phase * 2.0) * 0.25) * env * vol
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun synthPing(freq: Double, sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val env = exp(-t * 9.0)
            val s = sin(2.0 * PI * freq * i / sampleRate) * env * vol
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun synthExplosion(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        var lp = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val noise = Random.nextDouble(-1.0, 1.0)
            lp = lp * 0.82 + noise * 0.18
            val sub = sin(2.0 * PI * (90.0 * (1.0 - t * 0.5)) * i / sampleRate)
            val env = exp(-t * 5.0)
            val s = (lp * 0.7 + sub * 0.3) * env * vol
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun synthReload(sec: Double, vol: Double): ShortArray {
        val count = (sampleRate * sec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = if (t < 0.45) 520.0 else 980.0
            val localT = if (t < 0.45) t / 0.45 else (t - 0.45) / 0.55
            val env = exp(-localT * 6.0)
            val s = sin(2.0 * PI * freq * i / sampleRate) * env * vol
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun release() {
        executor.shutdownNow()
    }
}
