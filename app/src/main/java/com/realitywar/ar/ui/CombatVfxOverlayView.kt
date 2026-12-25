package com.realitywar.ar.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.vision.TrackedRealHuman
import kotlin.math.cos
import kotlin.math.hypot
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

data class SkullElimBurst(
    var xPx: Float,
    var yPx: Float,
    var lifeSec: Float,
    val maxLifeSec: Float
)

class CombatVfxOverlayView(context: Context) : View(context) {

    private var trackedHumans: List<TrackedRealHuman> = emptyList()
    private var soloMarkers: List<ProjectedTargetMarker> = emptyList()

    private val damageTexts = ArrayList<FloatingDamageText>(24)
    private val bloodStreaks = ArrayList<CleanBloodStreak>(48)
    private val screenLasers = ArrayList<ScreenLaserTrace>(12)
    private val skullBursts = ArrayList<SkullElimBurst>(6)

    private var lockedZone: String? = null
    private var crosshairAccent: Int = Color.WHITE
    private var recoilSpreadPx: Float = 0f
    private var adsFactor: Float = 0f
    private var currentAmmo: Int = 30
    private var currentMaxAmmo: Int = 30
    private var isReloadingFlag: Boolean = false
    private var hitMarkerLife: Float = 0f
    private var hitMarkerHeadshot: Boolean = false
    private var incomingHitVignette: Float = 0f
    private var lastDrawNs: Long = System.nanoTime()

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
    }
    private val headRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val hpBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B0040A12")
        style = Paint.Style.FILL
    }
    private val hpFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 23f
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    private val dmgStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeWidth = 8f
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
        strokeWidth = 3.6f
        strokeCap = Paint.Cap.ROUND
    }
    private val hitMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val skullFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val skullStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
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

    fun setWeaponVisualState(
        accentHex: String,
        adsSmooth: Float,
        recoilNorm: Float,
        ammo: Int,
        maxAmmo: Int,
        reloading: Boolean
    ) {
        crosshairAccent = try { Color.parseColor(accentHex) } catch (_: Exception) { Color.WHITE }
        adsFactor = adsSmooth.coerceIn(0f, 1f)
        recoilSpreadPx = (recoilNorm * 32f).coerceIn(0f, 36f)
        currentAmmo = ammo
        currentMaxAmmo = maxAmmo.coerceAtLeast(1)
        isReloadingFlag = reloading
        invalidate()
    }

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

        val label = when {
            isKill && isHeadshot -> "★ $damage"
            isKill -> "$damage"
            isHeadshot -> "★ $damage"
            else -> "$damage"
        }
        damageTexts.add(
            FloatingDamageText(
                xPx = px + Random.nextFloat() * 30f - 15f,
                yPx = py - 30f,
                vx = Random.nextFloat() * 42f - 21f,
                vy = if (isKill || isHeadshot) -170f else -135f,
                label = label,
                isHeadshot = isHeadshot,
                isKill = isKill,
                lifeSec = if (isKill) 1.05f else 0.78f,
                maxLifeSec = if (isKill) 1.05f else 0.78f
            )
        )
        while (damageTexts.size > 16) damageTexts.removeAt(0)

        // Clean directional crimson blood spray right at the hit point (ZERO screen blocking!)
        val streakCount = if (isKill) 15 else if (isHeadshot) 11 else 8
        for (i in 0 until streakCount) {
            val angle = Random.nextFloat() * 2f * Math.PI.toFloat()
            val speed = (if (isKill) 380f else 260f) * (0.45f + Random.nextFloat() * 0.75f)
            bloodStreaks.add(
                CleanBloodStreak(
                    x = px,
                    y = py,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed - 40f,
                    lengthPx = Random.nextFloat() * 16f + 8f,
                    thicknessPx = Random.nextFloat() * 3.5f + 2.2f,
                    lifeSec = 0.26f + Random.nextFloat() * 0.14f,
                    maxLifeSec = 0.40f
                )
            )
        }
        while (bloodStreaks.size > 44) bloodStreaks.removeAt(0)

        // Light Wars AR style Holographic Skull Elimination Burst!
        if (isKill) {
            skullBursts.add(SkullElimBurst(px, (py - 85f).coerceAtLeast(110f), 1.35f, 1.35f))
            while (skullBursts.size > 4) skullBursts.removeAt(0)
        }

        if (laserColorHex != null) {
            val lCol = try { Color.parseColor(laserColorHex) } catch (_: Exception) { CyberPalette.NEON_CYAN }
            val startX = if (adsFactor > 0.5f) w * 0.50f else w * 0.67f
            val startY = if (adsFactor > 0.5f) h * 0.58f else h * 0.76f
            screenLasers.add(ScreenLaserTrace(startX, startY, px, py, lCol, 0.10f, 0.10f))
        }

        hitMarkerLife = 0.20f
        hitMarkerHeadshot = isHeadshot || isKill
        invalidate()
    }

    fun triggerMissLaserTrace(laserColorHex: String) {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val lCol = try { Color.parseColor(laserColorHex) } catch (_: Exception) { CyberPalette.NEON_CYAN }
        val startX = if (adsFactor > 0.5f) w * 0.50f else w * 0.67f
        val startY = if (adsFactor > 0.5f) h * 0.58f else h * 0.76f
        screenLasers.add(
            ScreenLaserTrace(
                startX, startY,
                w * 0.5f + Random.nextFloat() * 12f - 6f,
                h * 0.5f + Random.nextFloat() * 12f - 6f,
                lCol, 0.085f, 0.085f
            )
        )
        invalidate()
    }

    fun triggerIncomingDamageFlash() {
        incomingHitVignette = 0.85f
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

        // 1. Live Real-Human Clean Minimal Brackets & 500 HP Bar
        for (human in trackedHumans) {
            drawTrackedHumanHud(canvas, human, w, h)
        }

        // 2. Solo / Practice 3D Target Brackets & Off-Screen Arrows
        for (m in soloMarkers) {
            drawSoloTargetMarker(canvas, m, w, h)
        }

        // 3. Muzzle-to-Target Crisp Laser Traces
        if (screenLasers.isNotEmpty()) {
            needsAnimFrame = true
            val it = screenLasers.iterator()
            while (it.hasNext()) {
                val tr = it.next()
                tr.lifeSec -= dt
                if (tr.lifeSec <= 0f) { it.remove(); continue }
                val a = ((tr.lifeSec / tr.maxLifeSec) * 220f).toInt().coerceIn(0, 255)
                laserPaint.color = Color.argb(a, Color.red(tr.color), Color.green(tr.color), Color.blue(tr.color))
                laserPaint.strokeWidth = 6.5f
                canvas.drawLine(tr.x1, tr.y1, tr.x2, tr.y2, laserPaint)
                laserPaint.color = Color.argb(a, 255, 255, 255)
                laserPaint.strokeWidth = 2.4f
                canvas.drawLine(tr.x1, tr.y1, tr.x2, tr.y2, laserPaint)
            }
        }

        // 4. Clean Non-Blocking Directional Blood Impact Streaks
        if (bloodStreaks.isNotEmpty()) {
            needsAnimFrame = true
            val it = bloodStreaks.iterator()
            while (it.hasNext()) {
                val b = it.next()
                b.lifeSec -= dt
                if (b.lifeSec <= 0f) { it.remove(); continue }
                val ratio = (b.lifeSec / b.maxLifeSec).coerceIn(0f, 1f)
                b.x += b.vx * dt
                b.y += b.vy * dt
                b.vy += 420f * dt
                b.vx *= (1f - dt * 3.5f)
                val spd = hypot(b.vx.toDouble(), b.vy.toDouble()).toFloat().coerceAtLeast(1f)
                val dx = (b.vx / spd) * b.lengthPx
                val dy = (b.vy / spd) * b.lengthPx

                bloodPaint.strokeWidth = b.thicknessPx
                bloodPaint.color = Color.argb((ratio * 215f).toInt().coerceIn(0, 225), 225, 18, 32)
                canvas.drawLine(b.x, b.y, b.x - dx, b.y - dy, bloodPaint)
            }
        }

        // 5. Light Wars AR Holographic Elimination Skull Burst
        if (skullBursts.isNotEmpty()) {
            needsAnimFrame = true
            val it = skullBursts.iterator()
            while (it.hasNext()) {
                val sk = it.next()
                sk.lifeSec -= dt
                if (sk.lifeSec <= 0f) { it.remove(); continue }
                val prog = 1f - (sk.lifeSec / sk.maxLifeSec).coerceIn(0f, 1f)
                drawEliminationSkull(canvas, sk.xPx, sk.yPx - prog * 55f, prog)
            }
        }

        // 6. Clean Reticle + True 3D Optic ADS Overlay (NO black mask!) + LOW AMMO Alert
        drawTacticalReticleAndAlerts(canvas, w, h, dt)
        if (hitMarkerLife > 0f) needsAnimFrame = true

        // 7. Bold Outlined Floating Damage Numbers (Exact Light Wars AR / BGMI Crispness!)
        if (damageTexts.isNotEmpty()) {
            needsAnimFrame = true
            val it = damageTexts.iterator()
            while (it.hasNext()) {
                val d = it.next()
                d.lifeSec -= dt
                if (d.lifeSec <= 0f) { it.remove(); continue }
                d.xPx += d.vx * dt
                d.yPx += d.vy * dt
                d.vy *= (1f - dt * 2.4f)
                val progress = 1f - (d.lifeSec / d.maxLifeSec).coerceIn(0f, 1f)
                val alpha = ((1f - progress * 0.85f) * 255f).toInt().coerceIn(0, 255)
                val popScale = if (progress < 0.14f) 1.38f - progress * 2.4f else 1.0f
                val baseSize = when {
                    d.isKill -> 56f
                    d.isHeadshot -> 50f
                    else -> 44f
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

        // 8. Clean Red Edge Vignette on Incoming Damage
        if (incomingHitVignette > 0.01f) {
            needsAnimFrame = true
            val edgeAlpha = (incomingHitVignette * 160f).toInt().coerceIn(0, 170)
            vignettePaint.shader = RadialGradient(
                w * 0.5f, h * 0.5f, maxOf(w, h) * 0.58f,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(edgeAlpha, 220, 12, 26)),
                floatArrayOf(0f, 0.62f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
            incomingHitVignette = (incomingHitVignette - dt * 2.1f).coerceAtLeast(0f)
        }

        if (needsAnimFrame) postInvalidateOnAnimation()
    }

    private fun drawEliminationSkull(canvas: Canvas, cx: Float, cy: Float, progress: Float) {
        val alpha = ((1f - progress * 0.8f) * 245f).toInt().coerceIn(0, 255)
        val scale = if (progress < 0.18f) 0.65f + progress * 2.4f else 1.08f
        val r = 34f * scale

        // Expanding holographic smoke/shockwave ring
        skullStrokePaint.color = Color.argb((alpha * 0.6f).toInt(), 255, 255, 255)
        canvas.drawCircle(cx, cy, r * (1.2f + progress * 1.4f), skullStrokePaint)

        // Stylized crisp white skull cranium + jaw
        skullFillPaint.color = Color.argb(alpha, 240, 248, 255)
        canvas.drawCircle(cx, cy - r * 0.12f, r * 0.72f, skullFillPaint)
        val jaw = RectF(cx - r * 0.42f, cy + r * 0.20f, cx + r * 0.42f, cy + r * 0.75f)
        canvas.drawRoundRect(jaw, 10f, 10f, skullFillPaint)

        // Dark eye sockets & nose
        skullFillPaint.color = Color.argb(alpha, 15, 23, 35)
        canvas.drawCircle(cx - r * 0.28f, cy - r * 0.06f, r * 0.20f, skullFillPaint)
        canvas.drawCircle(cx + r * 0.28f, cy - r * 0.06f, r * 0.20f, skullFillPaint)
        canvas.drawCircle(cx, cy + r * 0.22f, r * 0.10f, skullFillPaint)

        // Label below skull
        tagPaint.color = Color.argb(alpha, 255, 50, 80)
        canvas.drawText("ELIMINATED", cx, cy + r + 26f, tagPaint)
    }

    private fun drawTrackedHumanHud(canvas: Canvas, human: TrackedRealHuman, w: Float, h: Float) {
        val accent = if (human.isTeammate) CyberPalette.NEON_CYAN else CyberPalette.NEON_RED
        val l = human.boxLeft * w
        val t = human.boxTop * h
        val r = human.boxRight * w
        val b = human.boxBottom * h
        val corner = ((r - l) * 0.18f).coerceIn(16f, 36f)

        // Minimal, crisp tactical brackets so the real friend remains 100% clearly visible
        bracketPaint.color = Color.argb(195, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawLine(l, t, l + corner, t, bracketPaint)
        canvas.drawLine(l, t, l, t + corner, bracketPaint)
        canvas.drawLine(r, t, r - corner, t, bracketPaint)
        canvas.drawLine(r, t, r, t + corner, bracketPaint)
        canvas.drawLine(l, b, l + corner, b, bracketPaint)
        canvas.drawLine(l, b, l, b - corner, bracketPaint)
        canvas.drawLine(r, b, r - corner, b, bracketPaint)
        canvas.drawLine(r, b, r, b - corner, bracketPaint)

        // Subtle head target ring ONLY when not teammate
        if (!human.isTeammate) {
            val hx = human.headX * w
            val hy = human.headY * h
            val hr = (human.headRadius * minOf(w, h)).coerceIn(18f, 64f)
            headRingPaint.color = Color.argb(if (lockedZone == "HEAD") 235 else 115, 250, 204, 21)
            canvas.drawCircle(hx, hy, hr, headRingPaint)
        }

        // Sleek floating 500 HP Bar + Callsign above real friend's head
        val cx = (l + r) * 0.5f
        val barW = (r - l).coerceIn(115f, 190f)
        val barH = 10f
        val bx = cx - barW * 0.5f
        val by = (t - 22f).coerceAtLeast(36f)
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
            "$rolePrefix${human.matchedCallsign}  ${human.matchedHp}HP",
            cx, by - 8f, tagPaint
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
            val corner = (r * 0.34f).coerceIn(14f, 32f)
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
            val barH = 10f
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

    private fun drawTacticalReticleAndAlerts(canvas: Canvas, w: Float, h: Float, dt: Float) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val isHeadLock = lockedZone == "HEAD"
        val isLocked = lockedZone != null

        val color = when {
            isHeadLock -> CyberPalette.NEON_GOLD
            isLocked -> CyberPalette.NEON_RED
            adsFactor > 0.5f -> Color.parseColor("#FF2A4B") // Crisp red-dot inside 3D holographic sight
            else -> crosshairAccent
        }

        // In ADS mode, the 3D gun's own open Holographic Sight frames the center,
        // so we draw a clean red-dot reticle + subtle ticks right inside the glass window!
        if (adsFactor > 0.55f) {
            dotPaint.color = color
            canvas.drawCircle(cx, cy, if (isHeadLock) 6f else 4.5f, dotPaint)
            crosshairPaint.color = Color.argb(175, Color.red(color), Color.green(color), Color.blue(color))
            crosshairPaint.strokeWidth = 2.4f
            val g = 14f + recoilSpreadPx * 0.5f
            canvas.drawLine(cx - g - 12f, cy, cx - g, cy, crosshairPaint)
            canvas.drawLine(cx + g, cy, cx + g + 12f, cy, crosshairPaint)
            canvas.drawLine(cx, cy + g, cx, cy + g + 12f, crosshairPaint)
        } else {
            val gap = (if (isLocked) 13f else 20f) + recoilSpreadPx
            val tick = 20f
            crosshairPaint.color = color
            crosshairPaint.strokeWidth = if (isHeadLock) 4.4f else 3.4f
            canvas.drawLine(cx - gap - tick, cy, cx - gap, cy, crosshairPaint)
            canvas.drawLine(cx + gap, cy, cx + gap + tick, cy, crosshairPaint)
            canvas.drawLine(cx, cy - gap - tick, cx, cy - gap, crosshairPaint)
            canvas.drawLine(cx, cy + gap, cx, cy + gap + tick, crosshairPaint)
            dotPaint.color = color
            canvas.drawCircle(cx, cy, if (isHeadLock) 5f else 3.5f, dotPaint)
        }

        // Light Wars AR Iconic Optic Alert: "LOW AMMO" or "RELOADING" right below sight!
        val lowAmmo = !isReloadingFlag && currentAmmo <= (currentMaxAmmo * 0.25f).toInt().coerceAtLeast(2)
        if (isReloadingFlag) {
            tagPaint.color = CyberPalette.NEON_CYAN
            canvas.drawText("RELOADING...", cx, cy + 78f, tagPaint)
        } else if (lowAmmo) {
            tagPaint.color = Color.WHITE
            canvas.drawText("LOW AMMO", cx, cy + 78f, tagPaint)
        } else if (isHeadLock) {
            tagPaint.color = CyberPalette.NEON_GOLD
            canvas.drawText("HEADSHOT LOCK", cx, cy + 78f, tagPaint)
        }

        // Bold Crisp Light Wars AR / BGMI Hitmarker X
        if (hitMarkerLife > 0f) {
            val a = ((hitMarkerLife / 0.20f) * 255f).toInt().coerceIn(0, 255)
            hitMarkerPaint.color = if (hitMarkerHeadshot) {
                Color.argb(a, 255, 35, 65)
            } else {
                Color.argb(a, 255, 255, 255)
            }
            val d1 = 10f
            val d2 = 30f
            canvas.drawLine(cx - d2, cy - d2, cx - d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy - d2, cx + d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx - d2, cy + d2, cx - d1, cy + d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy + d2, cx + d1, cy + d1, hitMarkerPaint)
            hitMarkerLife = (hitMarkerLife - dt).coerceAtLeast(0f)
        }
    }
}
