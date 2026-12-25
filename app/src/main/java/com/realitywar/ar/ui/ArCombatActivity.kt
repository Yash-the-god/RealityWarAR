package com.realitywar.ar.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.realitywar.ar.audio.SciFiAudioSynth
import com.realitywar.ar.combat.CombatEngine
import com.realitywar.ar.combat.CombatHudState
import com.realitywar.ar.combat.FireOutcome
import com.realitywar.ar.combat.Vec3
import com.realitywar.ar.render.BackgroundRenderer
import com.realitywar.ar.render.Combat3DRenderer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class ArCombatActivity : AppCompatActivity(), GLSurfaceView.Renderer {

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var hudTopText: TextView
    private lateinit var hudStatusText: TextView
    private lateinit var hudBottomText: TextView
    private lateinit var crosshairView: TacticalCrosshairView
    private lateinit var gameOverBanner: TextView

    private val backgroundRenderer = BackgroundRenderer()
    private val combatRenderer = Combat3DRenderer()
    private val combatEngine = CombatEngine()
    private lateinit var audioSynth: SciFiAudioSynth

    private val sessionLock = Any()
    private var arSession: Session? = null
    private var userRequestedInstall = true
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var viewportChanged = false

    private val fireRequested = AtomicBoolean(false)
    private val resetWaveRequested = AtomicBoolean(false)

    private var lastFrameNs = 0L
    private var fpsCounter = 0
    private var fpsTimerSec = 0f
    private var currentFps = 60

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        audioSynth = SciFiAudioSynth()
        combatEngine.onEnemyShotPlayer = {
            audioSynth.playDamage()
            vibrate(55L, 210)
        }

        val root = FrameLayout(this)

        glSurfaceView = GLSurfaceView(this).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(this@ArCombatActivity)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        root.addView(glSurfaceView)

        crosshairView = TacticalCrosshairView(this)
        root.addView(crosshairView)

        // Top Tactical HUD
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 16)
            setBackgroundColor(Color.parseColor("#66070B14"))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        hudTopText = TextView(this).apply {
            text = "WAVE 1  |  SCORE 0  |  FPS --"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#00F0FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val exitBtn = Button(this).apply {
            text = "EXIT"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#99EF4444"))
                cornerRadius = 14f
            }
            setOnClickListener { finish() }
        }

        hudStatusText = TextView(this).apply {
            text = "AR TRACKING: INITIALIZING — MOVE PHONE SLOWLY"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FACC15"))
            setPadding(0, 8, 0, 0)
        }

        topRow.addView(hudTopText)
        topRow.addView(exitBtn)
        topBar.addView(topRow)
        topBar.addView(hudStatusText)

        root.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        // Game Over / Restart Banner
        gameOverBanner = TextView(this).apply {
            text = "SYSTEM CRITICAL — TAP RE-DEPLOY TO RESTART"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(32, 24, 32, 24)
            setBackgroundColor(Color.parseColor("#CCDC2626"))
            visibility = View.GONE
        }
        root.addView(
            gameOverBanner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        // Bottom Controls HUD
        val bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 20, 32, 48)
            setBackgroundColor(Color.parseColor("#88070B14"))
        }

        hudBottomText = TextView(this).apply {
            text = "HP: 100/100   |   AMMO: 15/15   |   DRONES: 0"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val reloadBtn = makeHudButton("RELOAD", "#1E293B", "#00F0FF") {
            if (combatEngine.startReload()) {
                audioSynth.playReload()
                vibrate(25L, 120)
            }
        }

        val fireBtn = makeHudButton("FIRE", "#E11D48", "#FFFFFF") {
            fireRequested.set(true)
        }

        val resetBtn = makeHudButton("RE-DEPLOY", "#1E293B", "#FACC15") {
            resetWaveRequested.set(true)
        }

        btnRow.addView(reloadBtn, LinearLayout.LayoutParams(0, 140, 1f).apply { rightMargin = 16 })
        btnRow.addView(fireBtn, LinearLayout.LayoutParams(0, 156, 1.5f).apply { rightMargin = 16 })
        btnRow.addView(resetBtn, LinearLayout.LayoutParams(0, 140, 1f))

        bottomPanel.addView(hudBottomText)
        bottomPanel.addView(btnRow)

        root.addView(
            bottomPanel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        setContentView(root)
    }

    private fun makeHudButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                setStroke(2, Color.parseColor("#475569"))
                cornerRadius = 24f
            }
            setOnClickListener { onClick() }
        }
    }

    override fun onResume() {
        super.onResume()
        synchronized(sessionLock) {
            if (arSession == null) {
                try {
                    when (ArCoreApk.getInstance().requestInstall(this, userRequestedInstall)) {
                        ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                            userRequestedInstall = false
                            return
                        }
                        ArCoreApk.InstallStatus.INSTALLED -> { /* Ready */ }
                    }
                    val session = Session(this)
                    val config = Config(session).apply {
                        focusMode = Config.FocusMode.AUTO
                        updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                        if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                            depthMode = Config.DepthMode.AUTOMATIC
                        }
                    }
                    session.configure(config)
                    arSession = session
                } catch (e: Exception) {
                    Toast.makeText(this, "ARCore Error: ${e.message}", Toast.LENGTH_LONG).show()
                    finish()
                    return
                }
            }
            try {
                arSession?.resume()
            } catch (e: CameraNotAvailableException) {
                Toast.makeText(this, "Camera unavailable — please restart.", Toast.LENGTH_LONG).show()
                arSession = null
                finish()
                return
            }
        }
        glSurfaceView.onResume()
    }

    override fun onPause() {
        super.onPause()
        glSurfaceView.onPause()
        synchronized(sessionLock) {
            arSession?.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        audioSynth.release()
        synchronized(sessionLock) {
            arSession?.close()
            arSession = null
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.03f, 0.05f, 0.1f, 1.0f)
        backgroundRenderer.createOnGlThread()
        combatRenderer.createOnGlThread()
        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportWidth = width
        viewportHeight = height
        viewportChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val nowNs = System.nanoTime()
        val dt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
        lastFrameNs = nowNs

        fpsCounter++
        fpsTimerSec += dt
        if (fpsTimerSec >= 0.5f) {
            currentFps = (fpsCounter / fpsTimerSec).toInt()
            fpsCounter = 0
            fpsTimerSec = 0f
        }

        synchronized(sessionLock) {
            val session = arSession ?: return
            if (viewportChanged) {
                val rotation = getDisplayRotation()
                session.setDisplayGeometry(rotation, viewportWidth, viewportHeight)
                viewportChanged = false
            }

            try {
                session.setCameraTextureName(backgroundRenderer.cameraTextureId)
                val frame = session.update()
                val camera = frame.camera

                backgroundRenderer.draw(frame)

                val tracking = camera.trackingState == TrackingState.TRACKING
                if (!tracking) {
                    runOnUiThread {
                        hudStatusText.text = "AR TRACKING: ${camera.trackingState.name} — SCAN ROOM SLOWLY"
                        hudStatusText.setTextColor(Color.parseColor("#FACC15"))
                    }
                    return
                }

                camera.getViewMatrix(viewMatrix, 0)
                camera.getProjectionMatrix(projMatrix, 0, 0.1f, 60.0f)

                val pose = camera.displayOrientedPose
                val camOrigin = Vec3(pose.tx(), pose.ty(), pose.tz())
                val zAxis = pose.zAxis
                val xAxis = pose.xAxis
                val yAxis = pose.yAxis

                val forward = Vec3(-zAxis[0], -zAxis[1], -zAxis[2]).normalized()
                val right = Vec3(xAxis[0], xAxis[1], xAxis[2]).normalized()
                val up = Vec3(yAxis[0], yAxis[1], yAxis[2]).normalized()
                val muzzlePos = camOrigin + right * 0.13f - up * 0.14f + forward * 0.25f

                if (resetWaveRequested.compareAndSet(true, false)) {
                    combatEngine.resetMatch(camOrigin)
                }

                combatEngine.update(dt, camOrigin)

                if (fireRequested.compareAndSet(true, false)) {
                    when (combatEngine.firePlayerWeapon(camOrigin, forward, muzzlePos)) {
                        FireOutcome.MISS -> {
                            audioSynth.playLaser()
                            vibrate(18L, 100)
                        }
                        FireOutcome.HIT -> {
                            audioSynth.playLaser()
                            audioSynth.playHit()
                            vibrate(30L, 180)
                            runOnUiThread { crosshairView.triggerHitMarker() }
                        }
                        FireOutcome.KILL -> {
                            audioSynth.playLaser()
                            audioSynth.playExplosion()
                            vibrate(70L, 255)
                            runOnUiThread { crosshairView.triggerHitMarker() }
                        }
                        FireOutcome.NO_AMMO -> {
                            audioSynth.playReload()
                        }
                        FireOutcome.COOLDOWN -> { }
                    }
                }

                val targetLocked = combatEngine.isAimingAtAnyDrone(camOrigin, forward)

                combatRenderer.drawScene(
                    viewMatrix = viewMatrix,
                    projMatrix = projMatrix,
                    drones = combatEngine.drones,
                    lasers = combatEngine.lasers,
                    explosions = combatEngine.explosions,
                    dt = dt
                )

                val hud = combatEngine.snapshot(targetLocked)
                updateHudUi(hud)
            } catch (_: Throwable) {
                // Skip corrupted transition frame safely
            }
        }
    }

    private fun updateHudUi(hud: CombatHudState) {
        val acc = if (hud.shotsFired > 0) (hud.shotsHit * 100 / hud.shotsFired) else 100
        runOnUiThread {
            hudTopText.text = "WAVE ${hud.wave}  |  SCORE ${hud.score}  |  ACC $acc%  |  ${currentFps} FPS"
            hudStatusText.text = "AR TRACKING: LOCKED (6DoF)  |  TARGETS: ${hud.activeDrones}"
            hudStatusText.setTextColor(Color.parseColor("#4ADE80"))

            val ammoTxt = if (hud.isReloading) "RELOADING..." else "${hud.ammo}/${hud.maxAmmo}"
            hudBottomText.text = "HP: ${hud.playerHp}/${hud.maxPlayerHp}   |   AMMO: $ammoTxt   |   KILLS: ${hud.kills}"

            crosshairView.setTargetLocked(hud.targetLocked)
            gameOverBanner.visibility = if (hud.isGameOver) View.VISIBLE else View.GONE
        }
    }

    private fun getDisplayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.rotation
        }
    }

    private fun vibrate(ms: Long, amp: Int) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(ms, amp))
        } catch (_: Throwable) { }
    }
}

class TacticalCrosshairView(context: Context) : View(context) {
    private var targetLocked = false
    private var hitMarkerAlpha = 0

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val hitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FACC15")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    fun setTargetLocked(locked: Boolean) {
        if (targetLocked != locked) {
            targetLocked = locked
            invalidate()
        }
    }

    fun triggerHitMarker() {
        hitMarkerAlpha = 255
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val color = if (targetLocked) Color.parseColor("#FF2A5F") else Color.parseColor("#00F0FF")
        val radius = if (targetLocked) 42f else 54f

        ringPaint.color = color
        dotPaint.color = color

        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, 5f, dotPaint)

        canvas.drawLine(cx - radius - 18f, cy, cx - radius + 8f, cy, ringPaint)
        canvas.drawLine(cx + radius - 8f, cy, cx + radius + 18f, cy, ringPaint)
        canvas.drawLine(cx, cy - radius - 18f, cx, cy - radius + 8f, ringPaint)
        canvas.drawLine(cx, cy + radius - 8f, cx, cy + radius + 18f, ringPaint)

        if (hitMarkerAlpha > 0) {
            hitPaint.alpha = hitMarkerAlpha
            val d = 24f
            canvas.drawLine(cx - d, cy - d, cx - 8f, cy - 8f, hitPaint)
            canvas.drawLine(cx + d, cy - d, cx + 8f, cy - 8f, hitPaint)
            canvas.drawLine(cx - d, cy + d, cx - 8f, cy + 8f, hitPaint)
            canvas.drawLine(cx + d, cy + d, cx + 8f, cy + 8f, hitPaint)
            hitMarkerAlpha = (hitMarkerAlpha - 25).coerceAtLeast(0)
            postInvalidateDelayed(16)
        }
    }
}
