package com.realitywar.ar.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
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
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.realitywar.ar.audio.SciFiAudioSynth
import com.realitywar.ar.combat.BlipType
import com.realitywar.ar.combat.CombatEngine
import com.realitywar.ar.combat.CombatHudState
import com.realitywar.ar.combat.FireOutcome
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.MatchConfig
import com.realitywar.ar.combat.RadarBlip
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.Vec3
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.render.BackgroundRenderer
import com.realitywar.ar.render.Combat3DRenderer
import com.realitywar.ar.spatial.SensorFusionSmoother
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sqrt

class ArCombatActivity : AppCompatActivity(), GLSurfaceView.Renderer {

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var hudTopText: TextView
    private lateinit var hudStatusText: TextView
    private lateinit var killFeedText: TextView
    private lateinit var bannerText: TextView
    private lateinit var hpText: TextView
    private lateinit var hpBar: ProgressBar
    private lateinit var ammoText: TextView
    private lateinit var weaponSwitchBtn: Button
    private lateinit var crosshairView: TacticalCrosshairView
    private lateinit var radarView: TacticalRadarView
    private lateinit var damageOverlay: View

    private val backgroundRenderer = BackgroundRenderer()
    private val combatRenderer = Combat3DRenderer()
    private lateinit var combatEngine: CombatEngine
    private lateinit var audioSynth: SciFiAudioSynth
    private lateinit var sensorFusion: SensorFusionSmoother

    private val sessionLock = Any()
    private var arSession: Session? = null
    private var userRequestedInstall = true
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var viewportChanged = false

    private val fireHeld = AtomicBoolean(false)
    private val singleFireQueued = AtomicBoolean(false)
    private val reloadQueued = AtomicBoolean(false)
    private val resetQueued = AtomicBoolean(false)
    private val switchWeaponQueued = AtomicBoolean(false)

    private var lastFrameNs = 0L
    private var fpsCounter = 0
    private var fpsTimerSec = 0f
    private var currentFps = 60
    private var hudUpdateTimer = 0f

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableFullscreen()

        val mode = try {
            GameMode.valueOf(intent.getStringExtra("GAME_MODE") ?: GameMode.SOLO_WAVES.name)
        } catch (_: Exception) { GameMode.SOLO_WAVES }
        val team = try {
            TeamSide.valueOf(intent.getStringExtra("PLAYER_TEAM") ?: TeamSide.BLUE.name)
        } catch (_: Exception) { TeamSide.BLUE }

        val matchConfig = MatchConfig(
            mode = mode,
            playerName = intent.getStringExtra("PLAYER_NAME") ?: "COMMANDER",
            playerTeam = team,
            totalPlayers = intent.getIntExtra("TOTAL_PLAYERS", 6),
            roomCode = intent.getStringExtra("ROOM_CODE") ?: "SOLO"
        )

        combatEngine = CombatEngine(matchConfig)
        audioSynth = SciFiAudioSynth()
        sensorFusion = SensorFusionSmoother(this)

        combatEngine.onPlayerDamaged = {
            audioSynth.playDamage()
            vibrate(55L, 215)
        }
        combatEngine.onEvoUpgrade = {
            audioSynth.playEvoLevelUp()
            vibrate(90L, 255)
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

        damageOverlay = View(this).apply {
            setBackgroundColor(Color.parseColor("#88DC2626"))
            alpha = 0f
            isClickable = false
        }
        root.addView(damageOverlay)

        crosshairView = TacticalCrosshairView(this)
        root.addView(crosshairView)

        radarView = TacticalRadarView(this)
        root.addView(
            radarView,
            FrameLayout.LayoutParams(210, 210, Gravity.TOP or Gravity.START).apply {
                leftMargin = 22
                topMargin = 16
            }
        )

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(22, 10, 22, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#88070B14"))
                cornerRadius = 16f
            }
        }
        hudTopText = TextView(this).apply {
            text = "WAVE 1  |  SCORE 0  |  FPS 60"
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#00F0FF"))
        }
        hudStatusText = TextView(this).apply {
            text = "AR 6DoF: INITIALIZING - SCAN AREA SLOWLY"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FACC15"))
        }
        killFeedText = TextView(this).apply {
            text = ""
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#4ADE80"))
        }
        topBar.addView(hudTopText)
        topBar.addView(hudStatusText)
        topBar.addView(killFeedText)
        root.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = 12 }
        )

        val topRight = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val restartBtn = makeHudButton("RE-DEPLOY", "#AA1E293B", "#FACC15") { resetQueued.set(true) }
        val exitBtn = makeHudButton("EXIT", "#BBDC2626", "#FFFFFF") { finish() }
        topRight.addView(restartBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 86).apply { rightMargin = 10 })
        topRight.addView(exitBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 86))
        root.addView(
            topRight,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = 14
                rightMargin = 18
            }
        )

        bannerText = TextView(this).apply {
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(28, 14, 28, 14)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC0F172A"))
                setStroke(2, Color.parseColor("#00F0FF"))
                cornerRadius = 16f
            }
            visibility = View.GONE
        }
        root.addView(
            bannerText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            ).apply { topMargin = 104 }
        )

        val bottomLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 12, 18, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#99070B14"))
                setStroke(2, Color.parseColor("#1E3A5F"))
                cornerRadius = 16f
            }
        }
        hpText = TextView(this).apply {
            text = "SHIELD HP: 500 / 500"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#4ADE80"))
        }
        hpBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = CombatEngine.MAX_PLAYER_HP
            progress = CombatEngine.MAX_PLAYER_HP
            progressTintList = ColorStateList.valueOf(Color.parseColor("#4ADE80"))
            layoutParams = LinearLayout.LayoutParams(320, 20).apply { bottomMargin = 6 }
        }
        ammoText = TextView(this).apply {
            text = "AMMO: 28 / 28  |  EVO I"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 6)
        }
        weaponSwitchBtn = makeHudButton("SWAP EVO GUN", "#1E293B", "#00F0FF") {
            switchWeaponQueued.set(true)
        }
        bottomLeft.addView(hpText)
        bottomLeft.addView(hpBar)
        bottomLeft.addView(ammoText)
        bottomLeft.addView(weaponSwitchBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 80))

        root.addView(
            bottomLeft,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply {
                leftMargin = 20
                bottomMargin = 16
            }
        )

        val bottomRight = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val reloadBtn = makeHudButton("RELOAD", "#CC1E293B", "#00F0FF") { reloadQueued.set(true) }
        val fireBtn = Button(this).apply {
            text = "FIRE"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#DDE11D48"))
                setStroke(4, Color.parseColor("#FDA4AF"))
            }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        fireHeld.set(true)
                        singleFireQueued.set(true)
                        scaleX = 0.92f
                        scaleY = 0.92f
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        fireHeld.set(false)
                        scaleX = 1.0f
                        scaleY = 1.0f
                        true
                    }
                    else -> false
                }
            }
        }
        bottomRight.addView(reloadBtn, LinearLayout.LayoutParams(160, 102).apply { rightMargin = 16 })
        bottomRight.addView(fireBtn, LinearLayout.LayoutParams(182, 182))

        root.addView(
            bottomRight,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                rightMargin = 24
                bottomMargin = 16
            }
        )

        setContentView(root)
    }

    private fun makeHudButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(18, 6, 18, 6)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                setStroke(2, Color.parseColor("#475569"))
                cornerRadius = 14f
            }
            setOnClickListener { onClick() }
        }
    }

    override fun onResume() {
        super.onResume()
        enableFullscreen()
        sensorFusion.start()
        synchronized(sessionLock) {
            if (arSession == null) {
                try {
                    when (ArCoreApk.getInstance().requestInstall(this, userRequestedInstall)) {
                        ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                            userRequestedInstall = false
                            return
                        }
                        ArCoreApk.InstallStatus.INSTALLED -> Unit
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
            } catch (_: CameraNotAvailableException) {
                Toast.makeText(this, "Camera unavailable - please restart.", Toast.LENGTH_LONG).show()
                arSession = null
                finish()
                return
            }
        }
        glSurfaceView.onResume()
    }

    override fun onPause() {
        super.onPause()
        fireHeld.set(false)
        sensorFusion.stop()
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
        backgroundRenderer.invalidateGeometry()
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
                session.setDisplayGeometry(getDisplayRotation(), viewportWidth, viewportHeight)
                viewportChanged = false
            }

            try {
                session.setCameraTextureName(backgroundRenderer.cameraTextureId)
                val frame = session.update()
                val camera = frame.camera

                backgroundRenderer.draw(frame)

                if (camera.trackingState != TrackingState.TRACKING) {
                    hudUpdateTimer += dt
                    if (hudUpdateTimer >= 0.15f) {
                        hudUpdateTimer = 0f
                        val st = camera.trackingState.name
                        runOnUiThread {
                            hudStatusText.text = "AR 6DoF: $st - MOVE PHONE SMOOTHLY TO LOCK ROOM"
                            hudStatusText.setTextColor(Color.parseColor("#FACC15"))
                        }
                    }
                    return
                }

                camera.getViewMatrix(viewMatrix, 0)
                camera.getProjectionMatrix(projMatrix, 0, 0.05f, 80.0f)

                val pose = camera.displayOrientedPose
                val rawOrigin = Vec3(pose.tx(), pose.ty(), pose.tz())
                val zAxis = pose.zAxis
                val xAxis = pose.xAxis
                val yAxis = pose.yAxis

                val rawForward = Vec3(-zAxis[0], -zAxis[1], -zAxis[2]).normalized()
                val right = Vec3(xAxis[0], xAxis[1], xAxis[2]).normalized()
                val up = Vec3(yAxis[0], yAxis[1], yAxis[2]).normalized()

                val (camOrigin, forward) = sensorFusion.smoothPose(rawOrigin, rawForward)
                val muzzlePos = camOrigin + right * 0.16f - up * 0.12f + forward * 0.55f

                if (resetQueued.compareAndSet(true, false)) {
                    sensorFusion.reset()
                    combatEngine.resetMatch(camOrigin, forward)
                }

                if (switchWeaponQueued.compareAndSet(true, false)) {
                    val nextW = WeaponRepository.cycleNext()
                    combatEngine.equipWeapon(nextW)
                    audioSynth.playReload()
                }

                if (reloadQueued.compareAndSet(true, false)) {
                    if (combatEngine.startReload()) {
                        audioSynth.playReload()
                        vibrate(25L, 120)
                    }
                }

                combatEngine.update(dt, camOrigin, forward)

                val shouldFire = singleFireQueued.compareAndSet(true, false) ||
                    (fireHeld.get() && combatEngine.weapon.autoFire)

                if (shouldFire) {
                    when (combatEngine.firePlayerWeapon(camOrigin, forward, muzzlePos, right, up)) {
                        FireOutcome.MISS -> {
                            audioSynth.playWeaponFire(combatEngine.weapon.id)
                            vibrate(16L, 95)
                        }
                        FireOutcome.HIT -> {
                            audioSynth.playWeaponFire(combatEngine.weapon.id)
                            audioSynth.playHit()
                            vibrate(26L, 175)
                            runOnUiThread { crosshairView.triggerHitMarker() }
                        }
                        FireOutcome.KILL -> {
                            audioSynth.playWeaponFire(combatEngine.weapon.id)
                            audioSynth.playExplosion()
                            vibrate(68L, 255)
                            runOnUiThread { crosshairView.triggerHitMarker() }
                        }
                        FireOutcome.NO_AMMO -> audioSynth.playReload()
                        FireOutcome.COOLDOWN -> Unit
                    }
                }

                val lockedTarget = combatEngine.inspectAimTarget(camOrigin, forward)

                combatRenderer.drawScene(
                    viewMatrix = viewMatrix,
                    projMatrix = projMatrix,
                    units = combatEngine.units,
                    lasers = combatEngine.lasers,
                    bolts = combatEngine.bolts,
                    explosions = combatEngine.explosions,
                    weapon = combatEngine.weapon,
                    evoLevel = combatEngine.evoLevel,
                    recoil = combatEngine.recoilAmount,
                    muzzleFlashTimer = combatEngine.muzzleFlashTimer,
                    isReloading = combatEngine.isReloading,
                    dt = dt
                )

                hudUpdateTimer += dt
                if (hudUpdateTimer >= 0.05f) {
                    hudUpdateTimer = 0f
                    val hud = combatEngine.snapshot(camOrigin, forward, lockedTarget)
                    updateHudUi(hud)
                }
            } catch (_: Throwable) { }
        }
    }

    private fun updateHudUi(hud: CombatHudState) {
        val acc = if (hud.shotsFired > 0) (hud.shotsHit * 100 / hud.shotsFired) else 100
        runOnUiThread {
            hudTopText.text = when (hud.mode) {
                GameMode.SOLO_WAVES ->
                    "WAVE ${hud.wave}  |  SCORE ${hud.score}  |  KILLS ${hud.kills}  |  ACC $acc%  |  ${currentFps} FPS"
                GameMode.SQUAD_TEAM_3V3 -> {
                    val m = hud.matchTimeSec / 60
                    val s = hud.matchTimeSec % 60
                    "BLUE ${hud.blueScore} vs ${hud.redScore} RED  |  %d:%02d  |  K:${hud.kills} D:${hud.deaths}  |  ${currentFps} FPS".format(m, s)
                }
                GameMode.SQUAD_FFA -> {
                    val m = hud.matchTimeSec / 60
                    val s = hud.matchTimeSec % 60
                    "FFA  |  KILLS ${hud.kills}  |  SCORE ${hud.score}  |  %d:%02d  |  ${currentFps} FPS".format(m, s)
                }
            }

            if (hud.targetLocked) {
                hudStatusText.text = "LOCKED: ${hud.lockedTargetName}  |  HOSTILES: ${hud.activeEnemies}"
                hudStatusText.setTextColor(Color.parseColor("#FF2A5F"))
            } else {
                hudStatusText.text = "AR 6DoF LOCKED  |  HOSTILES: ${hud.activeEnemies}  |  EVO TIER ${hud.evoLevel}"
                hudStatusText.setTextColor(Color.parseColor("#4ADE80"))
            }

            killFeedText.text = hud.killFeed
            val hpColor = when {
                hud.playerHp <= 120 -> Color.parseColor("#EF4444")
                hud.playerHp <= 260 -> Color.parseColor("#FACC15")
                else -> Color.parseColor("#4ADE80")
            }
            hpBar.progress = hud.playerHp
            hpBar.progressTintList = ColorStateList.valueOf(hpColor)
            hpText.text = if (hud.playerRespawnSec > 0f) {
                "RESPAWNING IN ${"%.1f".format(hud.playerRespawnSec)}s..."
            } else {
                "SHIELD HP: ${hud.playerHp} / ${hud.maxPlayerHp}"
            }
            hpText.setTextColor(hpColor)

            val ammoStr = if (hud.isReloading) "RELOADING..." else "${hud.ammo} / ${hud.maxAmmo}"
            ammoText.text = "${hud.weapon.name}  |  AMMO: $ammoStr"
            weaponSwitchBtn.text = "SWAP GUN [${hud.weapon.rangeClass.badge}]"

            damageOverlay.alpha = (hud.damageFlash * 0.55f).coerceIn(0f, 0.55f)
            crosshairView.updateState(hud.targetLocked, hud.weapon.accentHex)
            radarView.updateBlips(hud.radarBlips)

            if (hud.bannerText.isNotEmpty()) {
                bannerText.text = hud.bannerText
                bannerText.visibility = View.VISIBLE
            } else {
                bannerText.visibility = View.GONE
            }
        }
    }

    private fun getDisplayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_90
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

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

class TacticalCrosshairView(context: Context) : View(context) {
    private var targetLocked = false
    private var accentColor = Color.parseColor("#00F0FF")
    private var hitMarkerAlpha = 0

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FACC15")
        style = Paint.Style.STROKE
        strokeWidth = 5.5f
    }

    fun updateState(locked: Boolean, accentHex: String) {
        val nextColor = try { Color.parseColor(accentHex) } catch (_: Exception) { Color.CYAN }
        if (targetLocked != locked || accentColor != nextColor) {
            targetLocked = locked
            accentColor = nextColor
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
        val color = if (targetLocked) Color.parseColor("#FF2A5F") else accentColor
        val radius = if (targetLocked) 34f else 44f

        ringPaint.color = color
        dotPaint.color = color

        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, 4.5f, dotPaint)

        canvas.drawLine(cx - radius - 16f, cy, cx - radius + 6f, cy, ringPaint)
        canvas.drawLine(cx + radius - 6f, cy, cx + radius + 16f, cy, ringPaint)
        canvas.drawLine(cx, cy - radius - 16f, cx, cy - radius + 6f, ringPaint)
        canvas.drawLine(cx, cy + radius - 6f, cx, cy + radius + 16f, ringPaint)

        if (hitMarkerAlpha > 0) {
            hitPaint.alpha = hitMarkerAlpha
            val d = 22f
            canvas.drawLine(cx - d, cy - d, cx - 7f, cy - 7f, hitPaint)
            canvas.drawLine(cx + d, cy - d, cx + 7f, cy - 7f, hitPaint)
            canvas.drawLine(cx - d, cy + d, cx - 7f, cy + 7f, hitPaint)
            canvas.drawLine(cx + d, cy + d, cx + 7f, cy + 7f, hitPaint)
            hitMarkerAlpha = (hitMarkerAlpha - 28).coerceAtLeast(0)
            postInvalidateDelayed(16)
        }
    }
}

class TacticalRadarView(context: Context) : View(context) {
    private var blips: List<RadarBlip> = emptyList()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#99070B14")
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8800F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val fovPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4400F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val blipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun updateBlips(newBlips: List<RadarBlip>) {
        blips = newBlips
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = (minOf(width, height) / 2f) - 6f

        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)
        canvas.drawCircle(cx, cy, r * 0.5f, fovPaint)

        canvas.drawLine(cx, cy, cx - r * 0.65f, cy - r * 0.72f, fovPaint)
        canvas.drawLine(cx, cy, cx + r * 0.65f, cy - r * 0.72f, fovPaint)

        blipPaint.color = Color.parseColor("#00F0FF")
        canvas.drawCircle(cx, cy, 5f, blipPaint)

        val rangeMeters = 10f
        for (b in blips) {
            var nx = (b.localRight / rangeMeters) * (r - 10f)
            var ny = -(b.localForward / rangeMeters) * (r - 10f)
            val distPx = sqrt(nx * nx + ny * ny)
            val maxPx = r - 10f
            if (distPx > maxPx && distPx > 1e-4f) {
                nx = nx / distPx * maxPx
                ny = ny / distPx * maxPx
            }
            blipPaint.color = when (b.type) {
                BlipType.ALLY -> Color.parseColor("#3B82F6")
                BlipType.BOSS -> Color.parseColor("#FACC15")
                BlipType.ENEMY -> Color.parseColor("#FF2A5F")
            }
            val dotR = if (b.type == BlipType.BOSS) 8f else 5.5f
            canvas.drawCircle(cx + nx, cy + ny, dotR, blipPaint)
        }
    }
}
