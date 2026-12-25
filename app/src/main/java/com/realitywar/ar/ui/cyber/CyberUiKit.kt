package com.realitywar.ar.ui.cyber

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.realitywar.ar.combat.WeaponSpec
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

object CyberPalette {
    val BG_VOID = Color.parseColor("#02080E")
    val GLASS_DARK = Color.parseColor("#D404101A")
    val GLASS_PANEL = Color.parseColor("#CC061624")
    val NEON_GREEN = Color.parseColor("#00FF88")
    val NEON_CYAN = Color.parseColor("#00F0FF")
    val NEON_RED = Color.parseColor("#FF2A5F")
    val NEON_GOLD = Color.parseColor("#FACC15")
    val TEXT_PRIMARY = Color.parseColor("#ECFEFF")
    val TEXT_DIM = Color.parseColor("#7DD3FC")
    val TEXT_MUTED = Color.parseColor("#64748B")
}

/**
 * Custom chamfered (cut-corner) futuristic cyber-tactical panel drawable with glowing corner ticks.
 */
class CyberPanelDrawable(
    private val fillColor: Int = CyberPalette.GLASS_PANEL,
    private val borderColor: Int = CyberPalette.NEON_CYAN,
    private val cutSizePx: Float = 24f,
    private val strokePx: Float = 2.5f,
    private val accentCorners: Boolean = true
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        color = borderColor
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx * 1.9f
        color = borderColor
    }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val l = b.left + strokePx
        val t = b.top + strokePx
        val r = b.right - strokePx
        val bt = b.bottom - strokePx
        val c = cutSizePx.coerceAtMost((r - l) * 0.25f).coerceAtMost((bt - t) * 0.4f)

        path.reset()
        path.moveTo(l + c, t)
        path.lineTo(r, t)
        path.lineTo(r, bt - c)
        path.lineTo(r - c, bt)
        path.lineTo(l, bt)
        path.lineTo(l, t + c)
        path.close()

        canvas.drawPath(path, fillPaint)
        borderPaint.alpha = 150
        canvas.drawPath(path, borderPaint)

        if (accentCorners) {
            cornerPaint.alpha = 255
            val len = c * 1.15f
            // Top-left chamfer accent
            canvas.drawLine(l, t + c + len * 0.5f, l, t + c, cornerPaint)
            canvas.drawLine(l, t + c, l + c, t, cornerPaint)
            canvas.drawLine(l + c, t, l + c + len, t, cornerPaint)
            // Bottom-right chamfer accent
            canvas.drawLine(r, bt - c - len * 0.5f, r, bt - c, cornerPaint)
            canvas.drawLine(r, bt - c, r - c, bt, cornerPaint)
            canvas.drawLine(r - c, bt, r - c - len, bt, cornerPaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

/**
 * Animated Cyber-Hacker Matrix Rain + Rotating Tactical Radar Grid background.
 * Runs at a battery-friendly 22 FPS in menus and pauses automatically when hidden.
 */
class CyberMatrixBackgroundView(context: Context) : View(context) {

    private data class RainColumn(
        var x: Float,
        var y: Float,
        var speed: Float,
        var length: Int,
        var isGreen: Boolean
    )

    private val glyphs = "01011001ABCDEF0123456789<>/#$%"
    private val columns = mutableListOf<RainColumn>()
    private var animActive = true
    private var radarAngle = 0f

    private val bgPaint = Paint()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1400F0FF")
        strokeWidth = 1.5f
        style = Paint.Style.STROKE
    }
    private val radarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E00FF88")
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }
    private val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 24f
    }
    private val scanlinePaint = Paint().apply {
        color = Color.parseColor("#18000000")
        strokeWidth = 2f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bgPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(Color.parseColor("#020912"), Color.parseColor("#03141E"), Color.parseColor("#02080E")),
            null,
            Shader.TileMode.CLAMP
        )
        columns.clear()
        val colStep = 44f
        var x = 18f
        while (x < w) {
            columns.add(
                RainColumn(
                    x = x,
                    y = Random.nextFloat() * h,
                    speed = Random.nextFloat() * 7f + 4.5f,
                    length = Random.nextInt(6, 14),
                    isGreen = Random.nextFloat() < 0.62f
                )
            )
            x += colStep
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animActive = true
        postInvalidateDelayed(45)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animActive = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Subtle cyber grid
        val step = 72f
        var gx = 0f
        while (gx < w) {
            canvas.drawLine(gx, 0f, gx, h, gridPaint)
            gx += step
        }
        var gy = 0f
        while (gy < h) {
            canvas.drawLine(0f, gy, w, gy, gridPaint)
            gy += step
        }

        // Animated green/cyan hacker number rain
        for (col in columns) {
            col.y += col.speed
            if (col.y - col.length * 26f > h) {
                col.y = -Random.nextFloat() * 140f
            }
            for (k in 0 until col.length) {
                val py = col.y - k * 26f
                if (py < -20f || py > h + 20f) continue
                val ratio = 1f - (k.toFloat() / col.length)
                val alpha = (ratio * if (k == 0) 165f else 78f).toInt().coerceIn(8, 175)
                rainPaint.color = if (k == 0) {
                    Color.argb(alpha, 200, 255, 235)
                } else if (col.isGreen) {
                    Color.argb(alpha, 0, 255, 136)
                } else {
                    Color.argb(alpha, 0, 224, 255)
                }
                val chIdx = ((col.x.toInt() + k * 7 + (col.y / 28f).toInt()) and 0x7FFFFFFF) % glyphs.length
                canvas.drawText(glyphs[chIdx].toString(), col.x, py, rainPaint)
            }
        }

        // Rotating ambient tactical radar arcs on left-center
        val cx = w * 0.32f
        val cy = h * 0.56f
        val r = minOf(w, h) * 0.36f
        radarAngle = (radarAngle + 1.4f) % 360f
        canvas.drawCircle(cx, cy, r, radarPaint)
        canvas.drawCircle(cx, cy, r * 0.65f, radarPaint)
        val rad = Math.toRadians(radarAngle.toDouble())
        canvas.drawLine(cx, cy, cx + cos(rad).toFloat() * r, cy + sin(rad).toFloat() * r, radarPaint)

        // Subtle CRT scanlines
        var sy = 0f
        while (sy < h) {
            canvas.drawLine(0f, sy, w, sy, scanlinePaint)
            sy += 8f
        }

        if (animActive && visibility == VISIBLE) {
            postInvalidateDelayed(45)
        }
    }
}

/**
 * Interactive glowing holographic blueprint preview of the equipped futuristic Evo Laser Gun.
 */
class EvoWeaponHoloPreviewView(context: Context) : View(context) {
    private var weapon: WeaponSpec? = null
    private var accentColor: Int = CyberPalette.NEON_CYAN
    private var pulsePhase = 0f

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#112233")
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2400FF88")
        strokeWidth = 1.8f
        style = Paint.Style.STROKE
    }

    fun setWeapon(spec: WeaponSpec, customAccentHex: String? = null) {
        weapon = spec
        accentColor = try {
            Color.parseColor(customAccentHex ?: spec.accentHex)
        } catch (_: Exception) {
            CyberPalette.NEON_CYAN
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        pulsePhase += 0.08f
        val spec = weapon ?: return
        val cx = w * 0.50f
        val cy = h * 0.50f
        val scale = minOf(w / 420f, h / 180f).coerceIn(0.6f, 2.2f)
        val len = spec.barrelLengthScale
        val wid = spec.barrelWidthScale

        // Rotating background holo-rings
        val ringR = minOf(w, h) * 0.36f
        canvas.drawCircle(cx, cy, ringR, gridPaint)
        canvas.drawCircle(cx, cy, ringR * 0.68f, gridPaint)

        // Draw futuristic twin-rail laser silhouette
        val rx = cx - 95f * scale
        val ry = cy - 22f * scale
        val chassis = RectF(rx, ry, rx + 125f * scale, ry + 48f * scale * wid.coerceAtMost(1.25f))
        val upperRail = RectF(rx + 85f * scale, ry - 6f * scale, rx + (185f * len) * scale, ry + 12f * scale)
        val lowerRail = RectF(rx + 85f * scale, ry + 26f * scale, rx + (168f * len) * scale, ry + 42f * scale)
        val stock = RectF(rx - 44f * scale, ry + 10f * scale, rx + 6f * scale, ry + 48f * scale)
        val grip = RectF(rx + 18f * scale, ry + 42f * scale, rx + 46f * scale, ry + 86f * scale)
        val optic = RectF(rx + 42f * scale, ry - 26f * scale, rx + 96f * scale, ry - 4f * scale)

        linePaint.color = accentColor
        glowPaint.color = accentColor

        canvas.drawRoundRect(stock, 6f, 6f, bodyPaint)
        canvas.drawRoundRect(grip, 6f, 6f, bodyPaint)
        canvas.drawRoundRect(chassis, 8f, 8f, bodyPaint)
        canvas.drawRoundRect(upperRail, 5f, 5f, bodyPaint)
        canvas.drawRoundRect(lowerRail, 5f, 5f, bodyPaint)
        canvas.drawRoundRect(optic, 5f, 5f, bodyPaint)

        // Glowing plasma conduit core between rails
        val pulseAlpha = (165 + (sin(pulsePhase) * 75).toInt()).coerceIn(90, 255)
        glowPaint.alpha = pulseAlpha
        canvas.drawRect(
            rx + 78f * scale,
            ry + 14f * scale,
            rx + (176f * len) * scale,
            ry + 24f * scale,
            glowPaint
        )

        // Spinning diamond energy crystal in receiver
        val coreX = rx + 62f * scale
        val coreY = ry + 22f * scale
        val cr = 13f * scale
        val corePath = Path().apply {
            moveTo(coreX, coreY - cr)
            lineTo(coreX + cr, coreY)
            lineTo(coreX, coreY + cr)
            lineTo(coreX - cr, coreY)
            close()
        }
        canvas.drawPath(corePath, glowPaint)

        // Crisp neon outlines
        linePaint.alpha = 230
        canvas.drawRoundRect(chassis, 8f, 8f, linePaint)
        canvas.drawRoundRect(upperRail, 5f, 5f, linePaint)
        canvas.drawRoundRect(lowerRail, 5f, 5f, linePaint)
        canvas.drawRoundRect(optic, 5f, 5f, linePaint)

        // Muzzle laser preview beam
        linePaint.alpha = (110 + (sin(pulsePhase * 1.6f) * 80).toInt()).coerceIn(50, 220)
        canvas.drawLine(rx + (185f * len) * scale, ry + 19f * scale, w - 16f, ry + 19f * scale, linePaint)

        if (visibility == VISIBLE) {
            postInvalidateDelayed(60)
        }
    }
}

/**
 * Factory for clean, readable, game-grade chamfered cyber action cards & buttons.
 */
object CyberWidgets {
    fun createActionCard(
        context: Context,
        tag: String,
        title: String,
        subtitle: String,
        accentColor: Int,
        fillHex: String = "#D6061626",
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(28, 18, 24, 18)
            background = CyberPanelDrawable(
                fillColor = Color.parseColor(fillHex),
                borderColor = accentColor,
                cutSizePx = 22f,
                strokePx = 3f
            )
            isClickable = true
            isFocusable = true

            addView(TextView(context).apply {
                text = "// $tag"
                textSize = 10f
                typeface = Typeface.MONOSPACE
                setTextColor(accentColor)
                letterSpacing = 0.14f
            })
            addView(TextView(context).apply {
                text = title
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                letterSpacing = 0.05f
            })
            addView(TextView(context).apply {
                text = subtitle
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#94A3B8"))
            })

            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.alpha = 0.78f; v.scaleX = 0.985f; v.scaleY = 0.985f }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f }
                }
                false
            }
            setOnClickListener { onClick() }
        }
    }

    fun createChipButton(
        context: Context,
        label: String,
        accentColor: Int,
        filled: Boolean = false,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(if (filled) Color.parseColor("#02080E") else accentColor)
            setPadding(22, 13, 22, 13)
            background = CyberPanelDrawable(
                fillColor = if (filled) accentColor else Color.parseColor("#CC071522"),
                borderColor = accentColor,
                cutSizePx = 14f,
                strokePx = 2.2f,
                accentCorners = false
            )
            isClickable = true
            isFocusable = true
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.alpha = 0.75f }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.alpha = 1f }
                }
                false
            }
            setOnClickListener { onClick() }
        }
    }
}
