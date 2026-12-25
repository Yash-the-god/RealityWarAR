package com.realitywar.ar.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.vision.TrackedRealHuman
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class FloatingDamageText(
    var xPx: Float,
    var yPx: Float,
    var vx: Float,
    var vy: Float,
    val label: String,
    val isHeadshot: Boolean,
    val isKill: Boolean,
    var lifeSec: Float,
    val maxLifeSec: Float
)

data class CleanBloodStreak(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val lengthPx: Float,
    val thicknessPx: Float,
    var lifeSec: Float,
    val maxLifeSec: Float
)

data class ScreenLaserTrace(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val color: Int,
    var lifeSec: Float,
    val maxLifeSec: Float
)

/**
 * Unified 60 FPS Combat Overlay delivering PUBG / Free Fire visual clarity:
 * - Real-human live body tracking HUD (no fake robots covering your friends!)
 * - Solo/Practice 3D target markers (preserved!)
 * - Crisp outlined floating damage & headshot popups
 * - Clean non-blocking directional blood splash at impact point
 * - Dynamic recoil crosshair, hitmarker X, and 2x ADS Scope mode
 */
class CombatVfxOverlayView(context: Context) : View(context) {

    private var trackedHumans: List<TrackedRealHuman> = emptyList()
    private var soloMarkers: List<ProjectedTargetMarker> = emptyList()

    private val damageTexts = ArrayList<FloatingDamageText>(24)
    private val bloodStreaks = ArrayList<CleanBloodStreak>(48)
    private val screenLasers = ArrayList<ScreenLaserTrace>(12)

    private var lockedZone: String? = null // null, "HEAD", "CHEST", "LIMB"
    private var crosshairAccent: Int = CyberPalette.NEON_GREEN
    private var recoilSpreadPx: Float = 0f
    private var adsActive: Boolean = false
    private var hitMarkerLife: Float = 0f
    private var hitMarkerHeadshot: Boolean = false
    private var incomingHitVignette: Float = 0f
    private var lastDrawNs: Long = System.nanoTime()

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val headRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.8f
    }
    private val skelDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val hpBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B8040A12")
        style = Paint.Style.FILL
    }
    private val hpFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 24f
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    private val dmgStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeWidth = 7f
        color = Color.BLACK
    }
    private val dmgFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }
    private val bloodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val laserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.8f
        strokeCap = Paint.Cap.ROUND
    }
    private val hitMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val scopeMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B802070D")
        style = Paint.Style.FILL
    }
    private val scopeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = CyberPalette.NEON_CYAN
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun updateLiveHumans(humans: List<TrackedRealHuman>, aimLockZone: String?) {
        trackedHumans = humans
        soloMarkers = emptyList()
        lockedZone = aimLockZone
        invalidate()
    }

    fun updateSoloMarkers(markers: List<ProjectedTargetMarker>, isLocked: Boolean) {
        soloMarkers = markers
        trackedHumans = emptyList()
        lockedZone = if (isLocked) "CHEST" else null
        invalidate()
    }

    fun setWeaponVisualState(accentHex: String, adsEnabled: Boolean, recoilNorm: Float) {
        crosshairAccent = try { Color.parseColor(accentHex) } catch (_: Exception) { CyberPalette.NEON_GREEN }
        adsActive = adsEnabled
        recoilSpreadPx = (recoilNorm * 34f).coerceIn(0f, 38f)
        invalidate()
    }

    /**
     * Spawns crisp PUBG/FF damage number + clean non-blocking directional blood spray right at (normX, normY).
     */
    fun triggerHitVfx(
        normX: Float,
        normY: Float,
        damage: Int,
        isHeadshot: Boolean,
        isKill: Boolean,
        laserColorHex: String? = null
    ) {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val px = normX.coerceIn(0.08f, 0.92f) * w
        val py = normY.coerceIn(0.08f, 0.92f) * h

        // 1. Crisp PUBG/FF Floating Damage Number
        val label = when {
            isKill && isHeadshot -> "★ HEADSHOT KILL -$damage"
            isKill -> "ELIMINATED -$damage"
            isHeadshot -> "★ HEADSHOT -$damage"
            else -> "-$damage"
        }
        damageTexts.add(
            FloatingDamageText(
                xPx = px + Random.nextFloat() * 34f - 17f,
                yPx = py - 24f,
                vx = Random.nextFloat() * 44f - 22f,
                vy = if (isKill || isHeadshot) -155f else -125f,
                label = label,
                isHeadshot = isHeadshot,
                isKill = isKill,
                lifeSec = if (isKill) 1.15f else 0.85f,
                maxLifeSec = if (isKill) 1.15f else 0.85f
            )
        )
        while (damageTexts.size > 16) damageTexts.removeAt(0)

        // 2. Clean, fine directional blood spray streaks right at hit point (NO giant screen-blocking blobs!)
        val streakCount = if (isKill) 14 else if (isHeadshot) 11 else 8
        for (i in 0 until streakCount) {
            val angle = Random.nextFloat() * 2f * Math.PI.toFloat()
            val speed = (if (isKill) 380f else 270f) * (0.45f + Random.nextFloat() * 0.75f)
            bloodStreaks.add(
                CleanBloodStreak(
                    x = px,
                    y = py,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed - 40f,
                    lengthPx = Random.nextFloat() * 16f + 8f,
                    thicknessPx = Random.nextFloat() * 3.5f + 2.2f,
                    lifeSec = 0.28f + Random.nextFloat() * 0.14f,
                    maxLifeSec = 0.42f
                )
            )
        }
        while (bloodStreaks.size > 44) bloodStreaks.removeAt(0)

        // 3. Optional muzzle-to-impact crisp laser trace in live-vision mode
        if (laserColorHex != null) {
            val lCol = try { Color.parseColor(laserColorHex) } catch (_: Exception) { CyberPalette.NEON_CYAN }
            screenLasers.add(
                ScreenLaserTrace(
                    x1 = w * 0.72f,
                    y1 = h * 0.82f,
                    x2 = px,
                    y2 = py,
                    color = lCol,
                    lifeSec = 0.11f,
                    maxLifeSec = 0.11f
                )
            )
        }

        hitMarkerLife = 0.19f
        hitMarkerHeadshot = isHeadshot || isKill
        invalidate()
    }

    fun triggerMissLaserTrace(laserColorHex: String) {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val lCol = try { Color.parseColor(laserColorHex) } catch (_: Exception) { CyberPalette.NEON_CYAN }
        screenLasers.add(
            ScreenLaserTrace(
                x1 = w * 0.72f,
                y1 = h * 0.82f,
                x2 = w * 0.5f + Random.nextFloat() * 14f - 7f,
                y2 = h * 0.5f + Random.nextFloat() * 14f - 7f,
                color = lCol,
                lifeSec = 0.09f,
                maxLifeSec = 0.09f
            )
        )
        invalidate()
    }

    fun triggerIncomingDamageFlash() {
        incomingHitVignette = 0.82f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val nowNs = System.nanoTime()
        val dt = ((nowNs - lastDrawNs) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
        lastDrawNs = nowNs

        var needsAnimFrame = false

        // 1. Draw Live Real-Human Body Tracking Brackets & Floating 500 HP Bars
        for (human in trackedHumans) {
            drawTrackedHumanHud(canvas, human, w, h)
        }

        // 2. Draw Solo/Practice 3D Target Brackets & Off-Screen Arrows
        for (m in soloMarkers) {
            drawSoloTargetMarker(canvas, m, w, h)
        }

        // 3. Draw Crisp Laser Traces (Live Vision Mode)
        if (screenLasers.isNotEmpty()) {
            needsAnimFrame = true
            val it = screenLasers.iterator()
            while (it.hasNext()) {
                val tr = it.next()
                tr.lifeSec -= dt
                if (tr.lifeSec <= 0f) {
                    it.remove()
                    continue
                }
                val a = ((tr.lifeSec / tr.maxLifeSec) * 235f).toInt().coerceIn(0, 255)
                laserPaint.color = Color.argb(a, Color.red(tr.color), Color.green(tr.color), Color.blue(tr.color))
                laserPaint.strokeWidth = 7f
                canvas.drawLine(tr.x1, tr.y1, tr.x2, tr.y2, laserPaint)
                laserPaint.color = Color.argb(a, 255, 255, 255)
                laserPaint.strokeWidth = 2.6f
                canvas.drawLine(tr.x1, tr.y1, tr.x2, tr.y2, laserPaint)
            }
        }

        // 4. Draw Clean Non-Blocking Directional Blood Impact Streaks
        if (bloodStreaks.isNotEmpty()) {
            needsAnimFrame = true
            val it = bloodStreaks.iterator()
            while (it.hasNext()) {
                val b = it.next()
                b.lifeSec -= dt
                if (b.lifeSec <= 0f) {
                    it.remove()
                    continue
                }
                val ratio = (b.lifeSec / b.maxLifeSec).coerceIn(0f, 1f)
                b.x += b.vx * dt
                b.y += b.vy * dt
                b.vy += 420f * dt // light gravity drop
                b.vx *= (1f - dt * 3.5f)
                val spd = kotlin.math.hypot(b.vx.toDouble(), b.vy.toDouble()).toFloat().coerceAtLeast(1f)
                val dx = (b.vx / spd) * b.lengthPx
                val dy = (b.vy / spd) * b.lengthPx

                bloodPaint.strokeWidth = b.thicknessPx
                bloodPaint.color = Color.argb((ratio * 210f).toInt().coerceIn(0, 220), 220, 16, 30)
                canvas.drawLine(b.x, b.y, b.x - dx, b.y - dy, bloodPaint)
            }
        }

        // 5. Draw 2x ADS Tactical Scope Overlay (when aiming down sights)
        if (adsActive) {
            drawAdsScopeOverlay(canvas, w, h)
        }

        // 6. Draw Dynamic PUBG/FF Crosshair + Hitmarker X
        drawDynamicCrosshair(canvas, w, h, dt)
        if (hitMarkerLife > 0f) needsAnimFrame = true

        // 7. Draw Crisp Floating Damage & Headshot Numbers
        if (damageTexts.isNotEmpty()) {
            needsAnimFrame = true
            val it = damageTexts.iterator()
            while (it.hasNext()) {
                val d = it.next()
                d.lifeSec -= dt
                if (d.lifeSec <= 0f) {
                    it.remove()
                    continue
                }
                d.xPx += d.vx * dt
                d.yPx += d.vy * dt
                d.vy *= (1f - dt * 2.2f)
                val progress = 1f - (d.lifeSec / d.maxLifeSec).coerceIn(0f, 1f)
                val alpha = ((1f - progress * 0.85f) * 255f).toInt().coerceIn(0, 255)
                val popScale = if (progress < 0.14f) 1.35f - progress * 2.2f else 1.0f
                val baseSize = when {
                    d.isKill -> 40f
                    d.isHeadshot -> 36f
                    else -> 31f
                } * popScale

                val fillColor = when {
                    d.isKill -> Color.parseColor("#FF2A4B")
                    d.isHeadshot -> Color.parseColor("#FFD700")
                    else -> Color.WHITE
                }

                dmgStrokePaint.textSize = baseSize
                dmgStrokePaint.alpha = alpha
                dmgFillPaint.textSize = baseSize
                dmgFillPaint.color = Color.argb(alpha, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor))

                canvas.drawText(d.label, d.xPx, d.yPx, dmgStrokePaint)
                canvas.drawText(d.label, d.xPx, d.yPx, dmgFillPaint)
            }
        }

        // 8. Clean Translucent Red Edge Vignette on Incoming Damage (NEVER covers center screen!)
        if (incomingHitVignette > 0.01f) {
            needsAnimFrame = true
            val edgeAlpha = (incomingHitVignette * 155f).toInt().coerceIn(0, 165)
            vignettePaint.shader = RadialGradient(
                w * 0.5f, h * 0.5f, maxOf(w, h) * 0.58f,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(edgeAlpha, 215, 10, 25)),
                floatArrayOf(0f, 0.62f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
            incomingHitVignette = (incomingHitVignette - dt * 2.1f).coerceAtLeast(0f)
        }

        if (needsAnimFrame) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawTrackedHumanHud(canvas: Canvas, human: TrackedRealHuman, w: Float, h: Float) {
        val accent = if (human.isTeammate) CyberPalette.NEON_CYAN else CyberPalette.NEON_RED
        val l = human.boxLeft * w
        val t = human.boxTop * h
        val r = human.boxRight * w
        val b = human.boxBottom * h
        val corner = ((r - l) * 0.22f).coerceIn(18f, 44f)

        // Sleek corner brackets framing the live moving human
        bracketPaint.color = accent
        canvas.drawLine(l, t, l + corner, t, bracketPaint)
        canvas.drawLine(l, t, l, t + corner, bracketPaint)
        canvas.drawLine(r, t, r - corner, t, bracketPaint)
        canvas.drawLine(r, t, r, t + corner, bracketPaint)
        canvas.drawLine(l, b, l + corner, b, bracketPaint)
        canvas.drawLine(l, b, l, b - corner, bracketPaint)
        canvas.drawLine(r, b, r - corner, b, bracketPaint)
        canvas.drawLine(r, b, r, b - corner, bracketPaint)

        // Headshot lock circle (gold/red) moving live with friend's head!
        val hx = human.headX * w
        val hy = human.headY * h
        val hr = (human.headRadius * minOf(w, h)).coerceIn(22f, 88f)
        headRingPaint.color = if (human.isTeammate) CyberPalette.NEON_CYAN else CyberPalette.NEON_GOLD
        canvas.drawCircle(hx, hy, hr, headRingPaint)

        // Subtle tactical joint lock dots (shoulders + hips)
        skelDotPaint.color = accent
        var i = 2
        while (i + 1 < human.skeletonPoints.size) {
            canvas.drawCircle(human.skeletonPoints[i] * w, human.skeletonPoints[i + 1] * h, 5f, skelDotPaint)
            i += 2
        }

        // Floating 500 HP Bar + Callsign + Distance above head
        val cx = (l + r) * 0.5f
        val barW = (r - l).coerceIn(120f, 210f)
        val barH = 12f
        val bx = cx - barW * 0.5f
        val by = (t - 24f).coerceAtLeast(36f)
        val hpRatio = (human.matchedHp.toFloat() / human.matchedMaxHp.coerceAtLeast(1)).coerceIn(0f, 1f)

        canvas.drawRect(bx, by, bx + barW, by + barH, hpBgPaint)
        hpFillPaint.color = when {
            human.isTeammate -> CyberPalette.NEON_CYAN
            hpRatio > 0.5f -> CyberPalette.NEON_GREEN
            hpRatio > 0.25f -> CyberPalette.NEON_GOLD
            else -> CyberPalette.NEON_RED
        }
        canvas.drawRect(bx, by, bx + barW * hpRatio, by + barH, hpFillPaint)

        tagPaint.color = accent
        val rolePrefix = if (human.isTeammate) "[ALLY] " else ""
        canvas.drawText(
            "$rolePrefix${human.matchedCallsign}  ${human.matchedHp}HP  ${"%.1f".format(human.distanceMeters)}m",
            cx, by - 9f, tagPaint
        )
    }

    private fun drawSoloTargetMarker(canvas: Canvas, m: ProjectedTargetMarker, w: Float, h: Float) {
        val accent = when {
            m.isAlly -> CyberPalette.NEON_CYAN
            m.isBoss -> CyberPalette.NEON_GOLD
            else -> CyberPalette.NEON_RED
        }
        if (m.onScreen) {
            val r = m.boxRadiusPx
            val corner = (r * 0.36f).coerceIn(14f, 34f)
            val l = m.screenX - r; val t = m.screenY - r; val ri = m.screenX + r; val b = m.screenY + r

            bracketPaint.color = accent
            canvas.drawLine(l, t, l + corner, t, bracketPaint)
            canvas.drawLine(l, t, l, t + corner, bracketPaint)
            canvas.drawLine(ri, t, ri - corner, t, bracketPaint)
            canvas.drawLine(ri, t, ri, t + corner, bracketPaint)
            canvas.drawLine(l, b, l + corner, b, bracketPaint)
            canvas.drawLine(l, b, l, b - corner, bracketPaint)
            canvas.drawLine(ri, b, ri - corner, b, bracketPaint)
            canvas.drawLine(ri, b, ri, b - corner, bracketPaint)

            val barW = (r * 1.8f).coerceIn(92f, 175f)
            val barH = 11f
            val bx = m.screenX - barW * 0.5f; val by = t - 20f
            val hpRatio = (m.hp.toFloat() / m.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
            canvas.drawRect(bx, by, bx + barW, by + barH, hpBgPaint)
            hpFillPaint.color = if (m.isAlly) CyberPalette.NEON_CYAN else if (hpRatio > 0.45f) CyberPalette.NEON_GREEN else CyberPalette.NEON_RED
            canvas.drawRect(bx, by, bx + barW * hpRatio, by + barH, hpFillPaint)

            tagPaint.color = accent
            canvas.drawText("${m.callsign}  ${"%.1f".format(m.distMeters)}m", m.screenX, by - 8f, tagPaint)
        } else {
            val cx = w * 0.5f; val cy = h * 0.5f
            val ax = cx + cos(m.offScreenAngleRad) * (w * 0.43f)
            val ay = cy + sin(m.offScreenAngleRad) * (h * 0.39f)
            arrowPaint.color = accent
            canvas.drawCircle(ax, ay, if (m.isBoss) 15f else 10f, arrowPaint)
            tagPaint.color = accent
            canvas.drawText("${"%.0f".format(m.distMeters)}m", ax, ay - 18f, tagPaint)
        }
    }

    private fun drawAdsScopeOverlay(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val scopeR = minOf(w, h) * 0.38f

        val path = Path().apply {
            addRect(0f, 0f, w, h, Path.Direction.CW)
            addCircle(cx, cy, scopeR, Path.Direction.CCW)
        }
        canvas.drawPath(path, scopeMaskPaint)
        canvas.drawCircle(cx, cy, scopeR, scopeRingPaint)

        // Tactical mil-dot rangefinder ticks
        crosshairPaint.color = Color.argb(175, 0, 240, 255)
        crosshairPaint.strokeWidth = 2f
        canvas.drawLine(cx - scopeR, cy, cx - 22f, cy, crosshairPaint)
        canvas.drawLine(cx + 22f, cy, cx + scopeR, cy, crosshairPaint)
        canvas.drawLine(cx, cy - scopeR, cx, cy - 22f, crosshairPaint)
        canvas.drawLine(cx, cy + 22f, cx, cy + scopeR, crosshairPaint)
    }

    private fun drawDynamicCrosshair(canvas: Canvas, w: Float, h: Float, dt: Float) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val isHeadLock = lockedZone == "HEAD"
        val isLocked = lockedZone != null

        val color = when {
            isHeadLock -> CyberPalette.NEON_GOLD
            isLocked -> CyberPalette.NEON_RED
            else -> crosshairAccent
        }

        val gap = (if (adsActive) 10f else if (isLocked) 14f else 20f) + recoilSpreadPx
        val tick = if (adsActive) 18f else 22f

        crosshairPaint.color = color
        crosshairPaint.strokeWidth = if (isHeadLock) 4.5f else 3.6f

        canvas.drawLine(cx - gap - tick, cy, cx - gap, cy, crosshairPaint)
        canvas.drawLine(cx + gap, cy, cx + gap + tick, cy, crosshairPaint)
        canvas.drawLine(cx, cy - gap - tick, cx, cy - gap, crosshairPaint)
        canvas.drawLine(cx, cy + gap, cx, cy + gap + tick, crosshairPaint)

        // Center precision dot
        skelDotPaint.color = color
        canvas.drawCircle(cx, cy, if (isHeadLock) 5.5f else 4f, skelDotPaint)

        if (isHeadLock) {
            tagPaint.color = CyberPalette.NEON_GOLD
            canvas.drawText("HEAD LOCK", cx, cy + gap + tick + 28f, tagPaint)
        }

        // PUBG/FF Crisp Hitmarker X
        if (hitMarkerLife > 0f) {
            val a = ((hitMarkerLife / 0.19f) * 255f).toInt().coerceIn(0, 255)
            hitMarkerPaint.color = if (hitMarkerHeadshot) {
                Color.argb(a, 255, 35, 65)
            } else {
                Color.argb(a, 255, 255, 255)
            }
            val d1 = 9f
            val d2 = 26f
            canvas.drawLine(cx - d2, cy - d2, cx - d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy - d2, cx + d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx - d2, cy + d2, cx - d1, cy + d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy + d2, cx + d1, cy + d1, hitMarkerPaint)
            hitMarkerLife = (hitMarkerLife - dt).coerceAtLeast(0f)
        }
    }
}
