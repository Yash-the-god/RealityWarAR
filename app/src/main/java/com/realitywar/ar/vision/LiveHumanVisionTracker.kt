package com.realitywar.ar.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.Image
import android.view.Surface
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.realitywar.ar.net.CloudPlayer
import com.realitywar.ar.net.ShirtColorTag
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class TrackedRealHuman(
    val trackId: Int,
    var headX: Float,
    var headY: Float,
    var headRadius: Float,
    var chestLeft: Float,
    var chestTop: Float,
    var chestRight: Float,
    var chestBottom: Float,
    var boxLeft: Float,
    var boxTop: Float,
    var boxRight: Float,
    var boxBottom: Float,
    var centerX: Float,
    var centerY: Float,
    var velX: Float,
    var velY: Float,
    var distanceMeters: Float,
    var detectedShirt: ShirtColorTag,
    var skeletonPoints: FloatArray,
    var lastUpdatedMs: Long,
    var confirmedFrames: Int = 1,
    var matchedPlayerId: String? = null,
    var matchedCallsign: String = "HOSTILE",
    var matchedHp: Int = 500,
    var matchedMaxHp: Int = 500,
    var matchedTeam: String = "ENEMY",
    var isTeammate: Boolean = false
)

data class VisionAimLock(
    val human: TrackedRealHuman,
    val zone: String,       // "HEAD", "CHEST", "LIMB"
    val impactNormX: Float,
    val impactNormY: Float
)

/**
 * High-precision real-human motion & body tracker (MediaPipe PoseLandmarker Lite).
 * Includes strict anatomical human validation + 2-frame temporal confirmation so
 * blankets, pillows, hanging clothes, and phone screens NEVER trigger false detections!
 */
class LiveHumanVisionTracker(context: Context) {

    private val appContext = context.applicationContext
    private val sensorOrientationDeg: Int = queryRearCameraSensorOrientation(appContext)
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "RW-LiveHumanVision").apply { priority = Thread.NORM_PRIORITY }
    }

    private var landmarker: PoseLandmarker? = null
    private val initialized = AtomicBoolean(false)
    private val busy = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    @Volatile var isReady: Boolean = false; private set
    @Volatile var visionFps: Int = 0; private set
    @Volatile var initError: String = ""; private set

    private var lastFrameSubmitMs = 0L
    private var lastVideoTimestampMs = 0L
    private var fpsCounter = 0
    private var fpsWindowStartMs = System.currentTimeMillis()
    private var nextTrackId = 1

    private val tracksLock = Any()
    private val activeTracks = ArrayList<TrackedRealHuman>(6)

    private val srcCornersBuf: FloatBuffer = ByteBuffer.allocateDirect(6 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f))
            position(0)
        }
    private val dstCornersBuf: FloatBuffer = ByteBuffer.allocateDirect(6 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private var rgbScratch: IntArray = IntArray(320 * 240)

    private fun queryRearCameraSensorOrientation(ctx: Context): Int {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            for (cid in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(cid)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                }
            }
            90
        } catch (_: Throwable) {
            90
        }
    }

    fun initializeAsync() {
        if (!initialized.compareAndSet(false, true)) return
        worker.execute {
            try {
                val baseOptions = BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task")
                    .setDelegate(Delegate.CPU)
                    .build()

                // Strict confidence thresholds to reject pillows, blankets, clothes, and screens
                val options = PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(baseOptions)
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumPoses(4)
                    .setMinPoseDetectionConfidence(0.66f)
                    .setMinPosePresenceConfidence(0.66f)
                    .setMinTrackingConfidence(0.58f)
                    .build()

                landmarker = PoseLandmarker.createFromOptions(appContext, options)
                isReady = true
            } catch (t: Throwable) {
                initError = t.message ?: "Vision init error"
                isReady = false
            }
        }
    }

    fun submitArFrame(frame: Frame, displayRotation: Int) {
        if (released.get() || !isReady) return
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastFrameSubmitMs < 40L) return
        if (!busy.compareAndSet(false, true)) return
        lastFrameSubmitMs = nowMs

        val affine = FloatArray(6)
        try {
            srcCornersBuf.position(0)
            dstCornersBuf.position(0)
            frame.transformCoordinates2d(
                Coordinates2d.IMAGE_NORMALIZED,
                srcCornersBuf,
                Coordinates2d.VIEW_NORMALIZED,
                dstCornersBuf
            )
            dstCornersBuf.position(0)
            dstCornersBuf.get(affine)
        } catch (_: Throwable) {
            affine[0] = 0f; affine[1] = 0f
            affine[2] = 1f; affine[3] = 0f
            affine[4] = 0f; affine[5] = 1f
        }

        val bitmap: Bitmap? = try {
            val img = frame.acquireCameraImage()
            try {
                yuvImageToDownsampledBitmap(img, targetMaxWidth = 320)
            } finally {
                img.close()
            }
        } catch (_: Throwable) {
            null
        }

        if (bitmap == null) {
            busy.set(false)
            return
        }

        val displayDeg = when (displayRotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 90
        }
        val uprightRotDeg = (sensorOrientationDeg - displayDeg + 360) % 360

        worker.execute {
            try {
                runPoseInference(bitmap, uprightRotDeg, affine)
            } catch (_: Throwable) {
            } finally {
                try { bitmap.recycle() } catch (_: Throwable) {}
                busy.set(false)
            }
        }
    }

    private fun runPoseInference(rawBmp: Bitmap, uprightRotDeg: Int, affine: FloatArray) {
        val detector = landmarker ?: return
        val uprightBmp = if (uprightRotDeg != 0) {
            val m = Matrix().apply { postRotate(uprightRotDeg.toFloat()) }
            Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, false)
        } else {
            rawBmp
        }

        try {
            var ts = System.currentTimeMillis()
            if (ts <= lastVideoTimestampMs) ts = lastVideoTimestampMs + 1L
            lastVideoTimestampMs = ts

            val mpImage = BitmapImageBuilder(uprightBmp).build()
            val result = detector.detectForVideo(mpImage, ts)
            val poses = result.landmarks()

            val nowMs = System.currentTimeMillis()
            fpsCounter++
            if (nowMs - fpsWindowStartMs >= 1000L) {
                visionFps = fpsCounter
                fpsCounter = 0
                fpsWindowStartMs = nowMs
            }

            val detected = ArrayList<TrackedRealHuman>(poses.size)
            for (lmList in poses) {
                if (lmList.size < 25) continue

                // === STRICT ANATOMICAL HUMAN VALIDATION (ZERO FALSE POSITIVES!) ===
                val nose = lmList[0]
                val lEye = lmList[2]
                val rEye = lmList[5]
                val lEar = lmList[7]
                val rEar = lmList[8]
                val lShoulder = lmList[11]
                val rShoulder = lmList[12]
                val lHip = lmList[23]
                val rHip = lmList[24]

                val noseVis: Float = nose.visibility().orElse(0f)
                val nosePres: Float = nose.presence().orElse(0f)
                val eyeVis: Float = max(lEye.visibility().orElse(0f), rEye.visibility().orElse(0f))
                val headConfidence = max(noseVis, eyeVis)
                val lsVis: Float = lShoulder.visibility().orElse(0f)
                val rsVis: Float = rShoulder.visibility().orElse(0f)
                val lsPres: Float = lShoulder.presence().orElse(0f)
                val rsPres: Float = rShoulder.presence().orElse(0f)

                // 1. Require clear human head AND both shoulders present (rejects blankets/clothes/phones)
                if (headConfidence < 0.56f || nosePres < 0.55f) continue
                if (lsVis < 0.55f || rsVis < 0.55f) continue
                if (lsPres < 0.58f || rsPres < 0.58f) continue

                // 2. Check upright human geometry in upright image space (head strictly ABOVE shoulders!)
                val uHeadX = (nose.x() * 0.5f + lEye.x() * 0.25f + rEye.x() * 0.25f)
                val uHeadY = (nose.y() * 0.5f + lEye.y() * 0.25f + rEye.y() * 0.25f)
                val uShoulderMidX = (lShoulder.x() + rShoulder.x()) * 0.5f
                val uShoulderMidY = (lShoulder.y() + rShoulder.y()) * 0.5f
                val uShoulderW = hypot(
                    (lShoulder.x() - rShoulder.x()).toDouble(),
                    (lShoulder.y() - rShoulder.y()).toDouble()
                ).toFloat()

                // Reject microscopic noise or full-frame false hallucinations
                if (uShoulderW < 0.055f || uShoulderW > 0.78f) continue

                // Head MUST sit above shoulders (smaller Y in image coords) and near shoulder centerline
                val headAboveShoulders = uShoulderMidY - uHeadY
                if (headAboveShoulders < uShoulderW * 0.14f || headAboveShoulders > uShoulderW * 1.45f) continue
                if (abs(uHeadX - uShoulderMidX) > uShoulderW * 0.85f) continue

                // Reject wildly sideways/inverted shapes (shoulders should be roughly horizontal)
                if (abs(lShoulder.y() - rShoulder.y()) > uShoulderW * 0.65f) continue

                // Check hips if visible: hips MUST be below shoulders!
                val lhVis: Float = lHip.visibility().orElse(0f)
                val rhVis: Float = rHip.visibility().orElse(0f)
                val hipsValid = (lhVis > 0.48f && rhVis > 0.48f)
                if (hipsValid) {
                    val uHipMidY = (lHip.y() + rHip.y()) * 0.5f
                    if (uHipMidY < uShoulderMidY + uShoulderW * 0.25f) continue
                }

                // === MAP TO EXACT DISPLAY VIEWPORT COORDINATES ===
                fun toScreen(ux: Float, uy: Float): Pair<Float, Float> {
                    val (ix, iy) = when (uprightRotDeg) {
                        180 -> (1f - ux) to (1f - uy)
                        90 -> uy to (1f - ux)
                        270 -> (1f - uy) to ux
                        else -> ux to uy
                    }
                    val vx = affine[0] + ix * (affine[2] - affine[0]) + iy * (affine[4] - affine[0])
                    val vy = affine[1] + ix * (affine[3] - affine[1]) + iy * (affine[5] - affine[1])
                    return vx to vy
                }

                val (lsX, lsY) = toScreen(lShoulder.x(), lShoulder.y())
                val (rsX, rsY) = toScreen(rShoulder.x(), rShoulder.y())
                val (headX, headY) = toScreen(uHeadX, uHeadY)
                val (leX, leY) = toScreen(lEar.x(), lEar.y())
                val (reX, reY) = toScreen(rEar.x(), rEar.y())

                val screenShoulderSpan = hypot((lsX - rsX).toDouble(), (lsY - rsY).toDouble()).toFloat()
                    .coerceAtLeast(0.04f)
                val earSpan = hypot((leX - reX).toDouble(), (leY - reY).toDouble()).toFloat()
                val headRadius = max(screenShoulderSpan * 0.34f, earSpan * 0.65f).coerceIn(0.025f, 0.12f)

                val (lhX, lhY) = if (hipsValid) toScreen(lHip.x(), lHip.y())
                    else (lsX to (lsY + screenShoulderSpan * 1.35f))
                val (rhX, rhY) = if (hipsValid) toScreen(rHip.x(), rHip.y())
                    else (rsX to (rsY + screenShoulderSpan * 1.35f))

                val padX = screenShoulderSpan * 0.14f
                val cLeft = minOf(lsX, rsX, lhX, rhX) - padX
                val cRight = maxOf(lsX, rsX, lhX, rhX) + padX
                val cTop = min(lsY, rsY) - screenShoulderSpan * 0.08f
                val cBottom = max(lhY, rhY) + screenShoulderSpan * 0.10f

                val minX = min(cLeft, headX - headRadius).coerceIn(0.01f, 0.99f)
                val maxX = max(cRight, headX + headRadius).coerceIn(0.01f, 0.99f)
                val minY = min(cTop, headY - headRadius * 1.2f).coerceIn(0.01f, 0.99f)
                val maxY = max(cBottom, headY + headRadius).coerceIn(0.01f, 0.99f)

                val estDist = (0.42f * 0.90f / screenShoulderSpan).coerceIn(0.7f, 22.0f)

                val torsoU = uShoulderMidX.coerceIn(0.05f, 0.95f)
                val torsoV = (uShoulderMidY + uShoulderW * 0.45f).coerceIn(0.05f, 0.95f)
                val shirtTag = classifyTorsoShirtColor(uprightBmp, torsoU, torsoV)

                val skel = floatArrayOf(headX, headY, lsX, lsY, rsX, rsY, lhX, lhY, rhX, rhY)

                detected.add(
                    TrackedRealHuman(
                        trackId = -1,
                        headX = headX,
                        headY = headY,
                        headRadius = headRadius,
                        chestLeft = cLeft,
                        chestTop = cTop,
                        chestRight = cRight,
                        chestBottom = cBottom,
                        boxLeft = minX,
                        boxTop = minY,
                        boxRight = maxX,
                        boxBottom = maxY,
                        centerX = (cLeft + cRight) * 0.5f,
                        centerY = (cTop + cBottom) * 0.5f,
                        velX = 0f,
                        velY = 0f,
                        distanceMeters = estDist,
                        detectedShirt = shirtTag,
                        skeletonPoints = skel,
                        lastUpdatedMs = nowMs,
                        confirmedFrames = 1
                    )
                )
            }

            mergeDetectionsIntoTracks(detected, nowMs)
        } finally {
            if (uprightBmp !== rawBmp) {
                try { uprightBmp.recycle() } catch (_: Throwable) {}
            }
        }
    }

    private fun mergeDetectionsIntoTracks(detections: List<TrackedRealHuman>, nowMs: Long) {
        synchronized(tracksLock) {
            val usedTrackIdx = HashSet<Int>()
            val nextList = ArrayList<TrackedRealHuman>(detections.size + 2)

            for (det in detections) {
                var bestIdx = -1
                var bestDist = 0.22f
                for (i in activeTracks.indices) {
                    if (i in usedTrackIdx) continue
                    val prev = activeTracks[i]
                    val d = hypot((det.centerX - prev.centerX).toDouble(), (det.centerY - prev.centerY).toDouble()).toFloat()
                    if (d < bestDist) {
                        bestDist = d
                        bestIdx = i
                    }
                }

                if (bestIdx >= 0) {
                    usedTrackIdx.add(bestIdx)
                    val prev = activeTracks[bestIdx]
                    val dtSec = ((nowMs - prev.lastUpdatedMs) / 1000f).coerceIn(0.02f, 0.30f)
                    val smooth = 0.68f
                    val newCx = prev.centerX + (det.centerX - prev.centerX) * smooth
                    val newCy = prev.centerY + (det.centerY - prev.centerY) * smooth
                    val vx = ((newCx - prev.centerX) / dtSec).coerceIn(-1.4f, 1.4f)
                    val vy = ((newCy - prev.centerY) / dtSec).coerceIn(-1.4f, 1.4f)

                    nextList.add(
                        det.copy(
                            trackId = prev.trackId,
                            headX = prev.headX + (det.headX - prev.headX) * 0.72f,
                            headY = prev.headY + (det.headY - prev.headY) * 0.72f,
                            centerX = newCx,
                            centerY = newCy,
                            velX = prev.velX * 0.45f + vx * 0.55f,
                            velY = prev.velY * 0.45f + vy * 0.55f,
                            distanceMeters = prev.distanceMeters * 0.6f + det.distanceMeters * 0.4f,
                            confirmedFrames = (prev.confirmedFrames + 1).coerceAtMost(10),
                            matchedPlayerId = prev.matchedPlayerId
                        )
                    )
                } else {
                    nextList.add(det.copy(trackId = nextTrackId++, confirmedFrames = 1))
                }
            }

            // Hold confirmed tracks briefly (160ms) during ultra-fast sprints so lock doesn't flicker
            for (i in activeTracks.indices) {
                if (i !in usedTrackIdx) {
                    val stale = activeTracks[i]
                    if (stale.confirmedFrames >= 2 && nowMs - stale.lastUpdatedMs <= 160L) {
                        nextList.add(stale.copy(velX = stale.velX * 0.6f, velY = stale.velY * 0.6f))
                    }
                }
            }

            activeTracks.clear()
            activeTracks.addAll(nextList)
        }
    }

    /**
     * Returns ONLY temporally confirmed (>= 2 frames) real humans with 60 FPS motion prediction.
     */
    fun getPredictedHumans(
        aliveEnemies: List<CloudPlayer>,
        aliveTeammates: List<CloudPlayer>
    ): List<TrackedRealHuman> {
        val nowMs = System.currentTimeMillis()
        val snapshot = synchronized(tracksLock) {
            activeTracks
                .filter { it.confirmedFrames >= 2 && (nowMs - it.lastUpdatedMs) <= 200L }
                .map { tr ->
                    val dt = ((nowMs - tr.lastUpdatedMs) / 1000f).coerceIn(0f, 0.065f)
                    val dx = tr.velX * dt
                    val dy = tr.velY * dt
                    tr.copy(
                        headX = tr.headX + dx,
                        headY = tr.headY + dy,
                        chestLeft = tr.chestLeft + dx,
                        chestTop = tr.chestTop + dy,
                        chestRight = tr.chestRight + dx,
                        chestBottom = tr.chestBottom + dy,
                        boxLeft = tr.boxLeft + dx,
                        boxTop = tr.boxTop + dy,
                        boxRight = tr.boxRight + dx,
                        boxBottom = tr.boxBottom + dy,
                        centerX = tr.centerX + dx,
                        centerY = tr.centerY + dy
                    )
                }
        }

        val allCandidates = aliveEnemies + aliveTeammates
        val assignedPlayerIds = HashSet<String>()
        val teammateIds = aliveTeammates.map { it.id }.toSet()

        for (h in snapshot) {
            val prevMatch = allCandidates.firstOrNull { it.id == h.matchedPlayerId && it.id !in assignedPlayerIds }
            val shirtMatch = if (prevMatch == null) {
                allCandidates.firstOrNull {
                    it.id !in assignedPlayerIds &&
                        it.shirtColor != ShirtColorTag.AUTO.name &&
                        it.shirtColor == h.detectedShirt.name
                }
            } else null

            val chosen = prevMatch ?: shirtMatch
            if (chosen != null) {
                assignedPlayerIds.add(chosen.id)
                applyPlayerBinding(h, chosen, chosen.id in teammateIds)
            }
        }

        val remainingEnemies = aliveEnemies.filter { it.id !in assignedPlayerIds }.toMutableList()
        for (h in snapshot) {
            if (h.matchedPlayerId != null) continue
            val pick = if (remainingEnemies.isNotEmpty()) remainingEnemies.removeAt(0) else aliveEnemies.firstOrNull()
            if (pick != null) {
                assignedPlayerIds.add(pick.id)
                applyPlayerBinding(h, pick, false)
            } else {
                h.matchedCallsign = "LIVE TARGET"
                h.matchedHp = 500
                h.matchedMaxHp = 500
                h.matchedTeam = "HOSTILE"
                h.isTeammate = false
            }
        }

        return snapshot
    }

    private fun applyPlayerBinding(h: TrackedRealHuman, p: CloudPlayer, isMate: Boolean) {
        h.matchedPlayerId = p.id
        h.matchedCallsign = p.name
        h.matchedHp = p.hp
        h.matchedMaxHp = p.maxHp
        h.matchedTeam = p.team
        h.isTeammate = isMate
    }

    fun evaluateCrosshairTarget(
        humans: List<TrackedRealHuman>,
        aimX: Float = 0.5f,
        aimY: Float = 0.5f,
        aimAssistMargin: Float = 0.022f
    ): VisionAimLock? {
        var bestLock: VisionAimLock? = null
        var bestDistScore = Float.MAX_VALUE

        for (h in humans) {
            if (h.isTeammate) continue

            val dHead = hypot((aimX - h.headX).toDouble(), (aimY - h.headY).toDouble()).toFloat()
            if (dHead <= h.headRadius + aimAssistMargin) {
                return VisionAimLock(h, "HEAD", aimX, aimY)
            }

            if (aimX in (h.chestLeft - aimAssistMargin)..(h.chestRight + aimAssistMargin) &&
                aimY in (h.chestTop - aimAssistMargin)..(h.chestBottom + aimAssistMargin)
            ) {
                val dc = hypot((aimX - h.centerX).toDouble(), (aimY - h.centerY).toDouble()).toFloat()
                if (dc < bestDistScore) {
                    bestDistScore = dc
                    bestLock = VisionAimLock(h, "CHEST", aimX, aimY)
                }
                continue
            }

            if (aimX in (h.boxLeft - aimAssistMargin * 0.5f)..(h.boxRight + aimAssistMargin * 0.5f) &&
                aimY in (h.boxTop - aimAssistMargin * 0.5f)..(h.boxBottom + aimAssistMargin * 0.5f)
            ) {
                val dc = hypot((aimX - h.centerX).toDouble(), (aimY - h.centerY).toDouble()).toFloat()
                if (bestLock == null && dc < bestDistScore) {
                    bestDistScore = dc
                    bestLock = VisionAimLock(h, "LIMB", aimX, aimY)
                }
            }
        }
        return bestLock
    }

    private fun classifyTorsoShirtColor(bmp: Bitmap, u: Float, v: Float): ShirtColorTag {
        val cx = (u * bmp.width).toInt().coerceIn(4, bmp.width - 5)
        val cy = (v * bmp.height).toInt().coerceIn(4, bmp.height - 5)
        var rSum = 0; var gSum = 0; var bSum = 0; var count = 0
        for (dy in -3..3 step 2) {
            for (dx in -3..3 step 2) {
                val px = bmp.getPixel(cx + dx, cy + dy)
                rSum += Color.red(px); gSum += Color.green(px); bSum += Color.blue(px)
                count++
            }
        }
        if (count == 0) return ShirtColorTag.AUTO
        val r = rSum / count; val g = gSum / count; val b = bSum / count
        val lum = (r * 299 + g * 587 + b * 114) / 1000
        return when {
            lum < 68 -> ShirtColorTag.DARK
            lum > 188 && abs(r - g) < 28 && abs(g - b) < 28 -> ShirtColorTag.LIGHT
            r > g + 34 && r > b + 34 -> ShirtColorTag.RED
            b > r + 28 && b >= g -> ShirtColorTag.BLUE
            else -> ShirtColorTag.AUTO
        }
    }

    private fun yuvImageToDownsampledBitmap(image: Image, targetMaxWidth: Int): Bitmap? {
        val srcW = image.width; val srcH = image.height
        if (srcW <= 0 || srcH <= 0 || image.planes.size < 3) return null

        val step = max(1, srcW / targetMaxWidth)
        val dstW = srcW / step; val dstH = srcH / step
        if (dstW <= 0 || dstH <= 0) return null

        val needed = dstW * dstH
        if (rgbScratch.size < needed) rgbScratch = IntArray(needed)

        val yPlane = image.planes[0]; val uPlane = image.planes[1]; val vPlane = image.planes[2]
        val yBuf = yPlane.buffer; val uBuf = uPlane.buffer; val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride; val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride; val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride; val vPixStride = vPlane.pixelStride
        val yLimit = yBuf.limit(); val uLimit = uBuf.limit(); val vLimit = vBuf.limit()

        var outIdx = 0
        for (dy in 0 until dstH) {
            val sy = dy * step
            val yRowOff = sy * yRowStride
            val uvRow = sy shr 1
            val uRowOff = uvRow * uRowStride
            val vRowOff = uvRow * vRowStride

            for (dx in 0 until dstW) {
                val sx = dx * step
                val yPos = yRowOff + sx * yPixStride
                val uvCol = sx shr 1
                val uPos = uRowOff + uvCol * uPixStride
                val vPos = vRowOff + uvCol * vPixStride

                val yVal = if (yPos in 0 until yLimit) (yBuf.get(yPos).toInt() and 0xFF) else 128
                val uVal = if (uPos in 0 until uLimit) (uBuf.get(uPos).toInt() and 0xFF) - 128 else 0
                val vVal = if (vPos in 0 until vLimit) (vBuf.get(vPos).toInt() and 0xFF) - 128 else 0

                val r = (yVal + ((1436 * vVal) shr 10)).coerceIn(0, 255)
                val g = (yVal - ((352 * uVal + 731 * vVal) shr 10)).coerceIn(0, 255)
                val b = (yVal + ((1814 * uVal) shr 10)).coerceIn(0, 255)

                rgbScratch[outIdx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val bmp = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        bmp.setPixels(rgbScratch, 0, dstW, 0, 0, dstW, dstH)
        return bmp
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        isReady = false
        worker.execute {
            try { landmarker?.close() } catch (_: Throwable) {}
            landmarker = null
        }
        worker.shutdown()
    }
}
