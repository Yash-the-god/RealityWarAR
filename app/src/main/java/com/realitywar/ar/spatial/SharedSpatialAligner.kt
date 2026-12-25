package com.realitywar.ar.spatial

import com.realitywar.ar.combat.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class CalibrationStep {
    UNALIGNED,
    WAITING_FOR_POINT_B,
    LOCKED_2POINT,
    LOCKED_1POINT
}

/**
 * Transforms local ARCore 6DoF coordinates into a Shared Multiplayer World Space.
 *
 * 2-POINT CALIBRATION (RECOMMENDED FOR SAME-ROOM FRIENDS):
 * Step 1: Every player aims at Physical Point A (e.g. bottle/shoe/floor corner) & taps CALIBRATE PT-A.
 * Step 2: Every player aims at Physical Point B (1-2m away, e.g. chair/wall mark) & taps CALIBRATE PT-B.
 * Because gravity (+Y) is identical on all ARCore phones and vector (B - A) defines +X in the
 * horizontal plane, players standing at ANY angle (even facing each other 180 deg opposite!)
 * obtain mathematically identical shared world coordinates with zero magnetometer drift.
 *
 * REMOTE ARENA MODE (4G/5G ONLINE FROM DIFFERENT HOMES):
 * Places each player slot (0..5) evenly around a 3.4m shared tactical circle facing inward.
 */
class SharedSpatialAligner {
    @Volatile var calibrationStep: CalibrationStep = CalibrationStep.UNALIGNED
        private set

    val isCalibrated: Boolean
        get() = calibrationStep == CalibrationStep.LOCKED_2POINT || calibrationStep == CalibrationStep.LOCKED_1POINT

    @Volatile var remoteArenaMode: Boolean = false

    @Volatile var localOrigin: Vec3 = Vec3(0f, 0f, 0f)
        private set

    @Volatile var pointALocal: Vec3? = null
        private set

    @Volatile var pointBLocal: Vec3? = null
        private set

    // Orthonormal horizontal basis: basisRight (+X shared), Up (+Y shared), basisForward (-Z shared)
    private var basisForward: Vec3 = Vec3(0f, 0f, -1f)
    private var basisRight: Vec3 = Vec3(1f, 0f, 0f)
    private var slotOffsetShared: Vec3 = Vec3(0f, 0f, 0f)
    private var autoInitialized = false

    fun configureRemoteSlot(slotIndex: Int) {
        val angle = (slotIndex % 6) * (2f * PI.toFloat() / 6f)
        val radius = 3.4f
        slotOffsetShared = Vec3(sin(angle) * radius, 0f, -cos(angle) * radius)
    }

    fun resetCalibration() {
        calibrationStep = CalibrationStep.UNALIGNED
        pointALocal = null
        pointBLocal = null
    }

    /**
     * Step 1 of 2-Point Calibration: Lock shared world origin at Physical Point A.
     */
    fun setCalibrationPointA(ptA: Vec3, fallbackCameraForward: Vec3) {
        pointALocal = ptA
        pointBLocal = null
        localOrigin = ptA
        setBasisFromForward(fallbackCameraForward)
        calibrationStep = CalibrationStep.WAITING_FOR_POINT_B
        autoInitialized = true
    }

    /**
     * Step 2 of 2-Point Calibration: Lock horizontal +X axis from Point A -> Point B.
     * Returns false if Point B is too close (< 0.35m) to Point A.
     */
    fun setCalibrationPointB(ptB: Vec3): Boolean {
        val ptA = pointALocal ?: return false
        val dx = ptB.x - ptA.x
        val dz = ptB.z - ptA.z
        val horizDist = sqrt(dx * dx + dz * dz)
        if (horizDist < 0.35f) return false

        val rx = dx / horizDist
        val rz = dz / horizDist
        // Right (+X) = (rx, 0, rz). Since Right = Forward x Up(0,1,0) = (-fz, 0, fx),
        // we have fx = rz and fz = -rx, ensuring a right-handed orthonormal basis!
        basisRight = Vec3(rx, 0f, rz)
        basisForward = Vec3(rz, 0f, -rx)
        localOrigin = ptA
        pointBLocal = Vec3(ptB.x, ptA.y, ptB.z)
        calibrationStep = CalibrationStep.LOCKED_2POINT
        autoInitialized = true
        return true
    }

    /**
     * Quick 1-Point Calibration (use only if standing side-by-side facing the same way).
     */
    fun calibrateFromCamera(originPoint: Vec3, cameraForward: Vec3) {
        localOrigin = originPoint
        pointALocal = originPoint
        pointBLocal = null
        setBasisFromForward(cameraForward)
        calibrationStep = CalibrationStep.LOCKED_1POINT
        autoInitialized = true
    }

    fun autoInitializeIfNeeded(cameraOrigin: Vec3, cameraForward: Vec3) {
        if (!autoInitialized) {
            localOrigin = cameraOrigin
            setBasisFromForward(cameraForward)
            autoInitialized = true
        }
    }

    private fun setBasisFromForward(cameraForward: Vec3) {
        val flatLen = sqrt(cameraForward.x * cameraForward.x + cameraForward.z * cameraForward.z)
            .coerceAtLeast(1e-5f)
        val fx = cameraForward.x / flatLen
        val fz = cameraForward.z / flatLen
        basisForward = Vec3(fx, 0f, fz)
        basisRight = Vec3(-fz, 0f, fx)
    }

    fun localPointToShared(localPos: Vec3): Vec3 {
        val d = localPos - localOrigin
        val xs = d.x * basisRight.x + d.z * basisRight.z
        val ys = d.y
        val zs = -(d.x * basisForward.x + d.z * basisForward.z)
        return if (remoteArenaMode) {
            Vec3(xs + slotOffsetShared.x, ys, zs + slotOffsetShared.z)
        } else {
            Vec3(xs, ys, zs)
        }
    }

    fun sharedPointToLocal(sharedPos: Vec3): Vec3 {
        val adj = if (remoteArenaMode) sharedPos - slotOffsetShared else sharedPos
        return Vec3(
            localOrigin.x + basisRight.x * adj.x - basisForward.x * adj.z,
            localOrigin.y + adj.y,
            localOrigin.z + basisRight.z * adj.x - basisForward.z * adj.z
        )
    }

    fun localDirToShared(localDir: Vec3): Vec3 {
        val d = localDir.normalized()
        val xs = d.x * basisRight.x + d.z * basisRight.z
        val ys = d.y
        val zs = -(d.x * basisForward.x + d.z * basisForward.z)
        return Vec3(xs, ys, zs).normalized()
    }

    fun sharedDirToLocal(sharedDir: Vec3): Vec3 {
        val d = sharedDir.normalized()
        return Vec3(
            basisRight.x * d.x - basisForward.x * d.z,
            d.y,
            basisRight.z * d.x - basisForward.z * d.z
        ).normalized()
    }
}
