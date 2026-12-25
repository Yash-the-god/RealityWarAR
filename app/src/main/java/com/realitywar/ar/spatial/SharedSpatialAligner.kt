package com.realitywar.ar.spatial

import com.realitywar.ar.combat.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Transforms local ARCore 6DoF coordinates into a Shared Multiplayer World Space.
 *
 * SAME-ROOM MODE:
 * All players point at the same physical reference point (floor/table/marker) and tap
 * CALIBRATE AR. Because ARCore aligns +Y with gravity on every phone, locking the
 * origin O and horizontal forward basis (f, r) creates a shared rigid-body coordinate
 * system with zero cloud fees and zero magnetometer drift.
 *
 * REMOTE ARENA MODE:
 * For friends playing online from separate rooms, each player slot (0..5) is placed
 * around a 3.2m shared tactical circle so avatars face each other cleanly.
 */
class SharedSpatialAligner {
    @Volatile
    var isCalibrated: Boolean = false
        private set

    @Volatile
    var remoteArenaMode: Boolean = false

    @Volatile
    var localOrigin: Vec3 = Vec3(0f, 0f, 0f)
        private set

    private var basisForward: Vec3 = Vec3(0f, 0f, -1f)
    private var basisRight: Vec3 = Vec3(1f, 0f, 0f)
    private var slotOffsetShared: Vec3 = Vec3(0f, 0f, 0f)

    fun configureRemoteSlot(slotIndex: Int) {
        val angle = (slotIndex % 6) * (2f * PI.toFloat() / 6f)
        val radius = 3.2f
        slotOffsetShared = Vec3(sin(angle) * radius, 0f, -cos(angle) * radius)
    }

    fun calibrateFromCamera(originPoint: Vec3, cameraForward: Vec3) {
        val flatLen = sqrt(cameraForward.x * cameraForward.x + cameraForward.z * cameraForward.z)
            .coerceAtLeast(1e-5f)
        val fx = cameraForward.x / flatLen
        val fz = cameraForward.z / flatLen

        localOrigin = originPoint
        basisForward = Vec3(fx, 0f, fz)
        // Right = Forward x Up(0,1,0) = (-fz, 0, fx)
        basisRight = Vec3(-fz, 0f, fx)
        isCalibrated = true
    }

    fun autoInitializeIfNeeded(cameraOrigin: Vec3, cameraForward: Vec3) {
        if (!isCalibrated) {
            calibrateFromCamera(cameraOrigin, cameraForward)
            isCalibrated = false // Still show "TAP CALIBRATE" prompt until explicit user lock
        }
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
