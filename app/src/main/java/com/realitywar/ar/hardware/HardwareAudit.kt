package com.realitywar.ar.hardware

import android.app.ActivityManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import com.google.ar.core.ArCoreApk

enum class GraphicsProfile {
    LOW, BALANCED, HIGH, ADAPTIVE
}

data class HardwareReport(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val apiLevel: Int,
    val cpuAbis: String,
    val totalRamGb: Float,
    val availRamGb: Float,
    val glEsVersion: String,
    val hasGyroscope: Boolean,
    val hasAccelerometer: Boolean,
    val hasMagnetometer: Boolean,
    val hasRotationVector: Boolean,
    val arCoreStatus: String,
    val arCoreSupported: Boolean,
    val recommendedProfile: GraphicsProfile
) {
    fun toFormattedText(): String {
        return buildString {
            appendLine("=== DEVICE INTELLIGENCE AUDIT ===")
            appendLine("Device      : $manufacturer $model")
            appendLine("Android OS  : Android $androidVersion (API $apiLevel)")
            appendLine("CPU Arch    : $cpuAbis")
            appendLine("RAM         : ${"%.1f".format(availRamGb)} GB free / ${"%.1f".format(totalRamGb)} GB total")
            appendLine("OpenGL ES   : $glEsVersion")
            appendLine("ARCore      : $arCoreStatus")
            appendLine("Gyroscope   : ${if (hasGyroscope) "YES" else "NO"}")
            appendLine("Accel       : ${if (hasAccelerometer) "YES" else "NO"}")
            appendLine("Magnetometer: ${if (hasMagnetometer) "YES" else "NO"}")
            appendLine("Rot. Vector : ${if (hasRotationVector) "YES" else "NO"}")
            appendLine("Profile     : $recommendedProfile")
        }
    }
}

object HardwareAudit {
    fun inspect(context: Context): HardwareReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalRamGb = memInfo.totalMem / (1024f * 1024f * 1024f)
        val availRamGb = memInfo.availMem / (1024f * 1024f * 1024f)
        val glEsVersion = am.deviceConfigurationInfo.glEsVersion ?: "Unknown"

        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val hasGyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasAccel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val hasMag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        val hasRotVec = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

        val availability = try {
            ArCoreApk.getInstance().checkAvailability(context)
        } catch (e: Throwable) {
            ArCoreApk.Availability.UNKNOWN_ERROR
        }

        val profile = when {
            totalRamGb >= 7.0f && hasGyro -> GraphicsProfile.HIGH
            totalRamGb >= 4.0f -> GraphicsProfile.BALANCED
            else -> GraphicsProfile.LOW
        }

        return HardwareReport(
            manufacturer = Build.MANUFACTURER.uppercase(),
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            cpuAbis = Build.SUPPORTED_ABIS.joinToString(", "),
            totalRamGb = totalRamGb,
            availRamGb = availRamGb,
            glEsVersion = glEsVersion,
            hasGyroscope = hasGyro,
            hasAccelerometer = hasAccel,
            hasMagnetometer = hasMag,
            hasRotationVector = hasRotVec,
            arCoreStatus = availability.name,
            arCoreSupported = availability.isSupported,
            recommendedProfile = profile
        )
    }
}
