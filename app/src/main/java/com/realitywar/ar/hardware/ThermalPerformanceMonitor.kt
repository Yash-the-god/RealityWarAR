package com.realitywar.ar.hardware

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.realitywar.ar.data.GameSettingsStore

data class PerfTelemetry(
    val fps: Int,
    val frameTimeMs: Float,
    val usedRamMb: Int,
    val thermalLabel: String,
    val effectiveProfile: GraphicsProfile
)

class ThermalPerformanceMonitor(private val context: Context) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private var frameCount = 0
    private var accumSec = 0f
    @Volatile var currentTelemetry = PerfTelemetry(60, 16.6f, 0, "COOL", GraphicsProfile.BALANCED)
        private set

    fun recordFrame(dt: Float) {
        frameCount++
        accumSec += dt
        if (accumSec >= 0.75f) {
            val fps = (frameCount / accumSec).toInt().coerceIn(1, 120)
            val ms = (accumSec / frameCount) * 1000f
            frameCount = 0
            accumSec = 0f

            val mem = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(mem)
            val usedMb = ((mem.totalMem - mem.availMem) / (1024L * 1024L)).toInt()

            val thermalCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                powerManager.currentThermalStatus
            } else {
                0
            }
            val thermalLabel = when {
                thermalCode >= 4 -> "CRITICAL"
                thermalCode == 3 -> "HOT"
                thermalCode == 2 -> "WARM"
                thermalCode == 1 -> "MILD"
                else -> "COOL"
            }

            val configured = GameSettingsStore.graphicsProfile
            val effective = if (configured == GraphicsProfile.ADAPTIVE) {
                when {
                    thermalCode >= 3 || fps < 28 -> GraphicsProfile.LOW
                    thermalCode == 2 || fps < 42 -> GraphicsProfile.BALANCED
                    else -> GraphicsProfile.HIGH
                }
            } else {
                configured
            }

            currentTelemetry = PerfTelemetry(fps, ms, usedMb, thermalLabel, effective)
        }
    }
}
