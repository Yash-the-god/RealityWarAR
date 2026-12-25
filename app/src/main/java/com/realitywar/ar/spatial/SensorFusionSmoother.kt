package com.realitywar.ar.spatial

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.realitywar.ar.combat.Vec3
import com.realitywar.ar.data.GameSettingsStore
import kotlin.math.abs

class SensorFusionSmoother(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    @Volatile
    private var angularSpeedRad = 0f

    private var smoothedOrigin: Vec3? = null
    private var smoothedForward: Vec3? = null

    fun start() {
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    fun reset() {
        smoothedOrigin = null
        smoothedForward = null
    }

    fun smoothPose(rawOrigin: Vec3, rawForward: Vec3): Pair<Vec3, Vec3> {
        val prevOrigin = smoothedOrigin
        val prevFwd = smoothedForward
        if (prevOrigin == null || prevFwd == null) {
            smoothedOrigin = rawOrigin
            smoothedForward = rawForward.normalized()
            return rawOrigin to rawForward.normalized()
        }

        val mult = GameSettingsStore.aimSensitivity.multiplier
        val speed = angularSpeedRad
        val baseAlpha = when {
            speed > 1.8f -> 0.92f
            speed > 0.45f -> 0.78f
            else -> 0.56f
        }
        val alpha = (baseAlpha * mult).coerceIn(0.35f, 0.98f)

        val nextOrigin = Vec3(
            prevOrigin.x + (rawOrigin.x - prevOrigin.x) * 0.85f,
            prevOrigin.y + (rawOrigin.y - prevOrigin.y) * 0.85f,
            prevOrigin.z + (rawOrigin.z - prevOrigin.z) * 0.85f
        )
        val nextFwd = Vec3(
            prevFwd.x + (rawForward.x - prevFwd.x) * alpha,
            prevFwd.y + (rawForward.y - prevFwd.y) * alpha,
            prevFwd.z + (rawForward.z - prevFwd.z) * alpha
        ).normalized()

        smoothedOrigin = nextOrigin
        smoothedForward = nextFwd
        return nextOrigin to nextFwd
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            angularSpeedRad = abs(event.values[0]) + abs(event.values[1]) + abs(event.values[2])
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
