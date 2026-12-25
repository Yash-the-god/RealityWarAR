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
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.realitywar.ar.audio.SciFiAudioSynth
import com.realitywar.ar.combat.BlipType
import com.realitywar.ar.combat.CombatEngine
import com.realitywar.ar.combat.CombatHudState
import com.realitywar.ar.combat.CombatUnit
import com.realitywar.ar.combat.EnemyArchetype
import com.realitywar.ar.combat.ExplosionEffect
import com.realitywar.ar.combat.FireOutcome
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.LaserBeam
import com.realitywar.ar.combat.MatchConfig
import com.realitywar.ar.combat.RadarBlip
import com.realitywar.ar.combat.SkinRepository
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.Vec3
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.combat.WeaponSpec
import com.realitywar.ar.data.GameSettingsStore
import com.realitywar.ar.data.PlayerProfileStore
import com.realitywar.ar.hardware.GraphicsProfile
import com.realitywar.ar.hardware.ThermalPerformanceMonitor
import com.realitywar.ar.net.MultiplayerClient
import com.realitywar.ar.net.MultiplayerSessionHolder
import com.realitywar.ar.render.BackgroundRenderer
import com.realitywar.ar.render.Combat3DRenderer
import com.realitywar.ar.render.DepthOcclusionHelper
import com.realitywar.ar.spatial.SensorFusionSmoother
import com.realitywar.ar.spatial.SharedSpatialAligner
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
    private lateinit var calibrateBtn: Button
    private lateinit var crosshairView: TacticalCrosshairView
    private lateinit var radarView: TacticalRadarView
    private lateinit var damageOverlay: View

    private val backgroundRenderer = BackgroundRenderer()
    private val depthOcclusion = DepthOcclusionHelper()
    private val combatRenderer = Combat3DRenderer()
    private lateinit var combatEngine: CombatEngine
    private lateinit var audioSynth: SciFiAudioSynth
    private lateinit var sensorFusion: SensorFusionSmoother
    private lateinit var perfMonitor: ThermalPerformanceMonitor
    private val spatialAligner = SharedSpatialAligner()

    private var isLiveMultiplayer = false
    private var liveClient: MultiplayerClient? = null
    private var liveWeapon: WeaponSpec = WeaponRepository.getSelected()
    private var liveAmmo: Int = liveWeapon.magSize
    private var liveReloading: Boolean = false
    private var liveReloadTimer: Float = 0f
    private var liveFireCooldown: Float = 0f
    private var liveRecoil: Float = 0f
    private var liveMuzzleTimer: Float = 0f
    private var liveDamageFlash: Float = 0f
    private var liveEvoLevel: Int = 1
    private var liveBannerMsg: String = ""
    private var liveBannerTimer: Float = 0f
    private var liveShotsFired: Int = 0
    private var liveShotsHit: Int = 0
    private var poseSendTimer: Float = 0f
    private var depthSupportedOnDevice: Boolean = false
    private var progressionSaved: Boolean = false

    private val liveLasers = mutableListOf<LaserBeam>()
    private val liveExplosions = mutableListOf<ExplosionEffect>()
    private val liveRenderUnits = mutableListOf<CombatUnit>()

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
    private val calibrateQueued = AtomicBoolean(false)

    private var lastFrameNs = 0L
    private var hudUpdateTimer = 0f
    private var currentLightIntensity = 1.0f

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableFullscreen()
        GameSettingsStore.load(this)
        SkinRepository.activeSkinId = PlayerProfileStore.getSelectedSkinId(this)

        isLiveMultiplayer = intent.getBooleanExtra("IS_LIVE_MULTIPLAYER", false) &&
            MultiplayerSessionHolder.client != null
        liveClient = if (isLiveMultiplayer) MultiplayerSessionHolder.client else null
        spatialAligner.remoteArenaMode = MultiplayerSessionHolder.isRemoteArenaMode

        val mode = try {
            GameMode.valueOf(intent.getStringExtra("GAME_MODE") ?: GameMode.SOLO_WAVES.name)
        } catch (_: Exception) { GameMode.SOLO_WAVES }
        val team = try {
            TeamSide.valueOf(intent.getStringExtra("PLAYER_TEAM") ?: TeamSide.BLUE.name)
        } catch (_: Exception) { TeamSide.BLUE }
        val savedName = PlayerProfileStore.loadProfile(this).callsign

        val matchConfig = MatchConfig(
            mode = mode,
            playerName = intent.getStringExtra("PLAYER_NAME") ?: savedName,
            playerTeam = team,
            totalPlayers = intent.getIntExtra("TOTAL_PLAYERS", 6),
            roomCode = intent.getStringExtra("ROOM_CODE") ?: "SOLO"
        )

        combatEngine = CombatEngine(matchConfig)
        audioSynth = SciFiAudioSynth()
        sensorFusion = SensorFusionSmoother(this)
        perfMonitor = ThermalPerformanceMonitor(this)

        liveWeapon = WeaponRepository.getSelected()
        liveAmmo = liveWeapon.magSize

        combatEngine.onPlayerDamaged = { pan ->
            audioSynth.playDamage(pan)
            vibrate(55L, 215)
        }
        combatEngine.onEvoUpgrade = {
            audioSynth.playEvoLevelUp()
            vibrate(90L, 255)
        }

        if (isLiveMultiplayer) {
            liveClient?.let { client ->
                spatialAligner.configureRemoteSlot(client.localSlotIndex)
                client.onLocalDamaged = { _, _, _ ->
                    liveDamageFlash = 1.0f
                    audioSynth.playDamage(0f)
                    vibrate(60L, 220)
                }
                client.onLocalHitConfirm = { isKill ->
                    liveShotsHit++
                    if (isKill) {
                        audioSynth.playExplosion(0f)
                        vibrate(75L, 255)
                    } else {
                        audioSynth.playHit(0f)
                        vibrate(25L, 170)
                    }
                    runOnUiThread { crosshairView.triggerHitMarker() }
                }
            }
            liveBannerMsg = if (spatialAligner.remoteArenaMode) {
                "REMOTE LIVE PVP ACTIVE - 500 HP"
            } else {
                "POINT AT SHARED ROOM MARKER & TAP 'CALIBRATE AR'!"
            }
            liveBannerTimer = 4.5f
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
            FrameLayout.LayoutParams(200, 200, Gravity.TOP or Gravity.START).apply {
                leftMargin = 20
                topMargin = 14
            }
        )

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(20, 8, 20, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#88070B14"))
                cornerRadius = 16f
            }
        }
        hudTopText = TextView(this).apply {
            text = "INITIALIZING ARENA..."
            textSize = 12f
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
            textSize = 10.5f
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
            ).apply { topMargin = 10 }
        )

        val topRight = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        calibrateBtn = makeHudButton("CALIBRATE AR", "#CC10B981", "#00141A") {
            calibrateQueued.set(true)
        }
        val restartBtn = makeHudButton("RE-DEPLOY", "#AA1E293B", "#FACC15") {
            progressionSaved = false
            resetQueued.set(true)
        }
        val exitBtn = makeHudButton("EXIT", "#BBDC2626", "#FFFFFF") {
            saveProgressionOnce()
            if (isLiveMultiplayer) MultiplayerSessionHolder.stopAll()
            finish()
        }
        if (isLiveMultiplayer) {
            topRight.addView(calibrateBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 82).apply { rightMargin = 8 })
        } else {
            topRight.addView(restartBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 82).apply { rightMargin = 8 })
        }
        topRight.addView(exitBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 82))
        root.addView(
            topRight,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = 12
                rightMargin = 16
            }
        )

        bannerText = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(24, 12, 24, 12)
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
            ).apply { topMargin = 102 }
        )

        val bottomLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 10, 16, 10)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#99070B14"))
                setStroke(2, Color.parseColor("#1E3A5F"))
                cornerRadius = 16f
            }
        }
        hpText = TextView(this).apply {
            text = "SHIELD HP: 500 / 500"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#4ADE80"))
        }
        hpBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = CombatEngine.MAX_PLAYER_HP
            progress = CombatEngine.MAX_PLAYER_HP
            progressTintList = ColorStateList.valueOf(Color.parseColor("#4ADE80"))
            layoutParams = LinearLayout.LayoutParams(310, 18).apply { bottomMargin = 6 }
        }
        ammoText = TextView(this).apply {
            text = "AMMO: ${liveWeapon.magSize} / ${liveWeapon.magSize}"
            textSize = 11f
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
        bottomLeft.addView(weaponSwitchBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 76))

        root.addView(
            bottomLeft,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply {
                leftMargin = 18
                bottomMargin = 14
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
        bottomRight.addView(reloadBtn, LinearLayout.LayoutParams(156, 98).apply { rightMargin = 14 })
        bottomRight.addView(fireBtn, LinearLayout.LayoutParams(178, 178))

        root.addView(
            bottomRight,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                rightMargin = 22
                bottomMargin = 14
            }
        )

        setContentView(root)
    }

    private fun saveProgressionOnce() {
        if (progressionSaved) return
        if (isLiveMultiplayer) {
            val client = liveClient ?: return
            val me = client.remotePlayers[client.localPlayerId]
            val k = me?.kills ?: 0
            val sc = me?.score ?: 0
            if (k == 0 && liveShotsFired == 0) return
            progressionSaved = true
            val summary = PlayerProfileStore.recordMatchResult(
                context = this,
                modeLabel = "LIVE ${client.latestLobby?.mode?.label ?: "SQUAD"}",
                weaponName = liveWeapon.name,
                kills = k,
                score = sc,
                wave = 1,
                shotsFired = liveShotsFired,
                shotsHit = liveShotsHit,
                isMultiplayer = true,
                bossKillsInMatch = 0,
                resultSummary = client.matchEndSummary.ifBlank { "K:$k" }
            )
            announceRewards(summary)
        } else {
            if (combatEngine.kills == 0 && combatEngine.shotsFired == 0) return
            progressionSaved = true
            val isMp = combatEngine.config.mode == GameMode.SQUAD_FFA || combatEngine.config.mode == GameMode.SQUAD_TEAM_3V3
            val summary = PlayerProfileStore.recordMatchResult(
                context = this,
                modeLabel = combatEngine.config.mode.label,
                weaponName = combatEngine.weapon.name,
                kills = combatEngine.kills,
                score = combatEngine.score,
                wave = combatEngine.wave,
                shotsFired = combatEngine.shotsFired,
                shotsHit = combatEngine.shotsHit,
                isMultiplayer = isMp,
                bossKillsInMatch = combatEngine.bossKills,
                resultSummary = "W${combatEngine.wave}"
            )
            announceRewards(summary)
        }
    }

    private fun announceRewards(r: com.realitywar.ar.data.MatchRewardSummary) {
        val msg = buildString {
            append("+${r.xpEarned} XP EARNED!")
            if (r.leveledUp) append("  LEVEL UP -> LVL ${r.newLevel}!")
            if (r.newlyUnlockedAchievements.isNotEmpty()) {
                append("  ACHIEVEMENT: ${r.newlyUnlockedAchievements.first()}")
            }
        }
        runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
    }

    private fun makeHudButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(16, 6, 16, 6)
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
                    depthSupportedOnDevice = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                    val config = Config(session).apply {
                        focusMode = Config.FocusMode.AUTO
                        updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                        lightEstimationMode = Config.LightEstimationMode.AMBIENT_INTENSITY
                        if (depthSupportedOnDevice && GameSettingsStore.depthOcclusionEnabled) {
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
        saveProgressionOnce()
        audioSynth.release()
        synchronized(sessionLock) {
            arSession?.close()
            arSession = null
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.03f, 0.05f, 0.1f, 1.0f)
        backgroundRenderer.createOnGlThread()
        depthOcclusion.createOnGlThread()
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
        perfMonitor.recordFrame(dt)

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

                // Environmental Light Adaptation
                try {
                    val est = frame.lightEstimate
                    if (est.state == com.google.ar.core.LightEstimate.State.VALID) {
                        currentLightIntensity = (0.55f + est.pixelIntensity * 1.15f).coerceIn(0.60f, 1.32f)
                    }
                } catch (_: Throwable) { }

                // Adaptive ARCore Depth Occlusion update
                val effProfile = perfMonitor.currentTelemetry.effectiveProfile
                val allowDepth = depthSupportedOnDevice &&
                    GameSettingsStore.depthOcclusionEnabled &&
                    effProfile != GraphicsProfile.LOW
                val throttle = if (effProfile == GraphicsProfile.HIGH) 1 else 2
                depthOcclusion.update(frame, allowDepth, throttle)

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

                if (isLiveMultiplayer) {
                    stepLiveMultiplayerFrame(frame, dt, camOrigin, forward, muzzlePos)
                } else {
                    stepOfflineCombatFrame(dt, camOrigin, forward, right, up, muzzlePos)
                }
            } catch (_: Throwable) { }
        }
    }

    private fun stepLiveMultiplayerFrame(
        frame: Frame,
        dt: Float,
        camOrigin: Vec3,
        forward: Vec3,
        muzzlePos: Vec3
    ) {
        val client = liveClient ?: return
        spatialAligner.autoInitializeIfNeeded(camOrigin, forward)

        if (calibrateQueued.compareAndSet(true, false)) {
            val hitOrigin = try {
                val hits = frame.hitTest(viewportWidth / 2f, viewportHeight / 2f)
                val hit = hits.firstOrNull()
                if (hit != null) {
                    val hp = hit.hitPose
                    Vec3(hp.tx(), hp.ty(), hp.tz())
                } else {
                    camOrigin + Vec3(forward.x, 0f, forward.z).normalized() * 1.8f
                }
            } catch (_: Throwable) {
                camOrigin + Vec3(forward.x, 0f, forward.z).normalized() * 1.8f
            }
            spatialAligner.calibrateFromCamera(hitOrigin, forward)
            client.sendCalibrated(true)
            audioSynth.playEvoLevelUp()
            vibrate(45L, 200)
            liveBannerMsg = "SHARED AR ORIGIN LOCKED! ALL PLAYERS ALIGNED"
            liveBannerTimer = 2.5f
        }

        if (switchWeaponQueued.compareAndSet(true, false)) {
            liveWeapon = WeaponRepository.cycleNext()
            liveAmmo = liveWeapon.magSize
            liveReloading = false
            audioSynth.playReload()
            liveBannerMsg = "EQUIPPED: ${liveWeapon.name} [${liveWeapon.rangeClass.badge}]"
            liveBannerTimer = 1.6f
        }

        if (reloadQueued.compareAndSet(true, false)) {
            if (!liveReloading && liveAmmo < liveWeapon.magSize) {
                liveReloading = true
                liveReloadTimer = liveWeapon.reloadSeconds
                audioSynth.playReload()
                vibrate(25L, 120)
            }
        }

        if (liveRecoil > 0f) liveRecoil = (liveRecoil - dt * 5.2f).coerceAtLeast(0f)
        if (liveMuzzleTimer > 0f) liveMuzzleTimer = (liveMuzzleTimer - dt).coerceAtLeast(0f)
        if (liveDamageFlash > 0f) liveDamageFlash = (liveDamageFlash - dt * 2.4f).coerceAtLeast(0f)
        if (liveFireCooldown > 0f) liveFireCooldown = (liveFireCooldown - dt).coerceAtLeast(0f)
        if (liveBannerTimer > 0f) {
            liveBannerTimer -= dt
            if (liveBannerTimer <= 0f) liveBannerMsg = ""
        }
        if (liveReloading) {
            liveReloadTimer -= dt
            if (liveReloadTimer <= 0f) {
                liveAmmo = liveWeapon.magSize
                liveReloading = false
            }
        }

        val myState = client.remotePlayers[client.localPlayerId]
        val myKills = myState?.kills ?: 0
        liveEvoLevel = when {
            myKills >= 6 -> 3
            myKills >= 3 -> 2
            else -> 1
        }
        if (client.matchEndSummary.isNotEmpty()) saveProgressionOnce()

        poseSendTimer += dt
        if (poseSendTimer >= 0.05f) {
            poseSendTimer = 0f
            client.sendPose(
                spatialAligner.localPointToShared(camOrigin),
                spatialAligner.localDirToShared(forward),
                liveWeapon.id
            )
        }

        val skin = SkinRepository.getActive()
        val lr = if (skin.overrideEnergyColor) skin.r else liveWeapon.primaryR
        val lg = if (skin.overrideEnergyColor) skin.g else liveWeapon.primaryG
        val lb = if (skin.overrideEnergyColor) skin.b else liveWeapon.primaryB

        val shouldFire = singleFireQueued.compareAndSet(true, false) ||
            (fireHeld.get() && liveWeapon.autoFire)

        val localAlive = myState?.isAlive ?: true
        if (shouldFire && localAlive && !liveReloading && liveFireCooldown <= 0f) {
            if (liveAmmo <= 0) {
                liveReloading = true
                liveReloadTimer = liveWeapon.reloadSeconds
                audioSynth.playReload()
            } else {
                liveAmmo--
                liveShotsFired++
                liveFireCooldown = liveWeapon.fireIntervalSec
                liveRecoil = (liveRecoil + liveWeapon.recoilKick * 8f).coerceAtMost(1.0f)
                liveMuzzleTimer = 0.065f
                audioSynth.playWeaponFire(liveWeapon.id)
                vibrate(18L, 110)

                val beamEnd = camOrigin + forward * liveWeapon.maxRangeMeters.coerceAtMost(28f)
                liveLasers.add(
                    LaserBeam(muzzlePos, beamEnd, 0.13f, 0.13f, lr, lg, lb, if (liveWeapon.id == "chronos_rail") 14f else 9f)
                )

                client.sendFire(
                    originShared = spatialAligner.localPointToShared(camOrigin),
                    dirShared = spatialAligner.localDirToShared(forward),
                    muzzleShared = spatialAligner.localPointToShared(muzzlePos),
                    weaponId = liveWeapon.id
                )
                if (liveAmmo == 0) {
                    liveReloading = true
                    liveReloadTimer = liveWeapon.reloadSeconds
                }
            }
        }

        while (true) {
            val ev = client.pendingLaserEvents.poll() ?: break
            val localStart = spatialAligner.sharedPointToLocal(ev.startShared)
            val localEnd = spatialAligner.sharedPointToLocal(ev.endShared)
            liveLasers.add(LaserBeam(localStart, localEnd, 0.16f, 0.16f, ev.r, ev.g, ev.b, ev.width))
            if (ev.isHit && ev.hitPosShared != null) {
                val hitLocal = spatialAligner.sharedPointToLocal(ev.hitPosShared)
                liveExplosions.add(
                    ExplosionEffect(hitLocal, if (ev.isKill) 0.50f else 0.22f, if (ev.isKill) 0.50f else 0.22f, ev.isKill, ev.r, ev.g, ev.b)
                )
            }
        }

        liveRenderUnits.clear()
        var lockedTargetName = ""
        val lobby = client.latestLobby
        val mode = lobby?.mode ?: GameMode.SQUAD_TEAM_3V3
        val blips = ArrayList<RadarBlip>()
        val flatLen = sqrt(forward.x * forward.x + forward.z * forward.z).coerceAtLeast(1e-5f)
        val fx = forward.x / flatLen
        val fz = forward.z / flatLen
        val rx = -fz
        val rz = fx

        var unitIdx = 1
        for (p in client.remotePlayers.values) {
            if (p.id == client.localPlayerId) continue
            val lerpAlpha = (dt * 14f).coerceIn(0f, 1f)
            p.renderSharedPos = Vec3(
                p.renderSharedPos.x + (p.targetSharedPos.x - p.renderSharedPos.x) * lerpAlpha,
                p.renderSharedPos.y + (p.targetSharedPos.y - p.renderSharedPos.y) * lerpAlpha,
                p.renderSharedPos.z + (p.targetSharedPos.z - p.renderSharedPos.z) * lerpAlpha
            )
            if (p.hitFlash > 0f) p.hitFlash = (p.hitFlash - dt * 4f).coerceAtLeast(0f)
            if (!p.isAlive) continue

            val localPos = spatialAligner.sharedPointToLocal(p.renderSharedPos)
            val isAlly = mode == GameMode.SQUAD_TEAM_3V3 && p.team == client.localTeam
            liveRenderUnits.add(
                CombatUnit(
                    id = unitIdx++,
                    callsign = p.name,
                    archetype = EnemyArchetype.SQUAD_AVATAR,
                    team = p.team,
                    isAlly = isAlly,
                    anchorPos = localPos,
                    pos = localPos,
                    orbitRadius = 0f,
                    orbitSpeed = 0f,
                    phase = 0f,
                    hp = p.hp,
                    maxHp = p.maxHp,
                    radius = 0.42f,
                    attackDamage = 0,
                    baseFireCooldown = 1f,
                    fireTimer = 1f,
                    hitFlash = p.hitFlash
                )
            )

            val dx = localPos.x - camOrigin.x
            val dz = localPos.z - camOrigin.z
            blips.add(RadarBlip(dx * rx + dz * rz, dx * fx + dz * fz, if (isAlly) BlipType.ALLY else BlipType.ENEMY))

            if (!isAlly && lockedTargetName.isEmpty()) {
                val oc = camOrigin - localPos
                val b = oc.dot(forward)
                val c = oc.dot(oc) - 0.52f * 0.52f
                val disc = b * b - c
                if (disc >= 0f && (-b - sqrt(disc)) in 0.15f..liveWeapon.maxRangeMeters) {
                    lockedTargetName = "${p.name} (${p.hp} HP)"
                }
            }
        }

        val lIt = liveLasers.iterator()
        while (lIt.hasNext()) { val l = lIt.next(); l.life -= dt; if (l.life <= 0f) lIt.remove() }
        val eIt = liveExplosions.iterator()
        while (eIt.hasNext()) { val e = eIt.next(); e.life -= dt; if (e.life <= 0f) eIt.remove() }

        combatRenderer.drawScene(
            viewMatrix = viewMatrix,
            projMatrix = projMatrix,
            units = liveRenderUnits,
            lasers = liveLasers,
            bolts = emptyList(),
            explosions = liveExplosions,
            weapon = liveWeapon,
            evoLevel = liveEvoLevel,
            recoil = liveRecoil,
            muzzleFlashTimer = liveMuzzleTimer,
            isReloading = liveReloading,
            dt = dt,
            sharedOriginBeacon = if (spatialAligner.isCalibrated && !spatialAligner.remoteArenaMode) spatialAligner.localOrigin else null,
            lightIntensity = currentLightIntensity,
            depthOcclusion = depthOcclusion,
            skin = skin
        )

        hudUpdateTimer += dt
        if (hudUpdateTimer >= 0.05f) {
            hudUpdateTimer = 0f
            val tel = perfMonitor.currentTelemetry
            val myHp = myState?.hp ?: 500
            val myRespawn = myState?.respawnSec ?: 0f
            val myDeaths = myState?.deaths ?: 0
            val timeSec = lobby?.timeRemainingSec ?: 180
            val m = timeSec / 60
            val s = timeSec % 60
            val banner = if (client.matchEndSummary.isNotEmpty()) client.matchEndSummary else liveBannerMsg
            val calStatus = if (spatialAligner.remoteArenaMode) "REMOTE" else if (spatialAligner.isCalibrated) "ALIGNED" else "UNALIGNED"
            val reticleHex = if (skin.overrideEnergyColor) skin.accentHex else liveWeapon.accentHex

            runOnUiThread {
                hudTopText.text = if (mode == GameMode.SQUAD_TEAM_3V3) {
                    "BLUE ${lobby?.blueScore ?: 0} vs ${lobby?.redScore ?: 0} RED | %d:%02d | K:$myKills D:$myDeaths | ${client.pingMs}ms | ${tel.fps}FPS ${tel.thermalLabel}".format(m, s)
                } else {
                    "LIVE FFA | K:$myKills D:$myDeaths | %d:%02d | ${client.pingMs}ms | ${tel.fps}FPS ${tel.thermalLabel}".format(m, s)
                }

                if (lockedTargetName.isNotEmpty()) {
                    hudStatusText.text = "LOCKED: $lockedTargetName | AR:$calStatus | OCCL:${if (depthOcclusion.hasValidDepth) "ON" else "OFF"}"
                    hudStatusText.setTextColor(Color.parseColor("#FF2A5F"))
                } else {
                    hudStatusText.text = "PLAYERS:${client.remotePlayers.size}/6 | AR:$calStatus | EVO $liveEvoLevel | ${tel.effectiveProfile.name}"
                    hudStatusText.setTextColor(if (spatialAligner.isCalibrated || spatialAligner.remoteArenaMode) Color.parseColor("#4ADE80") else Color.parseColor("#FACC15"))
                }

                killFeedText.text = client.lastFeedMsg
                val hpColor = when {
                    myHp <= 120 -> Color.parseColor("#EF4444")
                    myHp <= 260 -> Color.parseColor("#FACC15")
                    else -> Color.parseColor("#4ADE80")
                }
                hpBar.progress = myHp
                hpBar.progressTintList = ColorStateList.valueOf(hpColor)
                hpText.text = if (myRespawn > 0f) "RESPAWNING IN ${"%.1f".format(myRespawn)}s..." else "SHIELD HP: $myHp / 500"
                hpText.setTextColor(hpColor)

                val ammoStr = if (liveReloading) "RELOADING..." else "$liveAmmo / ${liveWeapon.magSize}"
                ammoText.text = "${liveWeapon.name}  |  AMMO: $ammoStr"
                weaponSwitchBtn.text = "SWAP GUN [${liveWeapon.rangeClass.badge}]"
                damageOverlay.alpha = (liveDamageFlash * 0.55f).coerceIn(0f, 0.55f)
                crosshairView.updateState(lockedTargetName.isNotEmpty(), reticleHex)
                radarView.updateBlips(blips)

                if (banner.isNotEmpty()) {
                    bannerText.text = banner
                    bannerText.visibility = View.VISIBLE
                } else {
                    bannerText.visibility = View.GONE
                }
            }
        }
    }

    private fun stepOfflineCombatFrame(
        dt: Float,
        camOrigin: Vec3,
        forward: Vec3,
        right: Vec3,
        up: Vec3,
        muzzlePos: Vec3
    ) {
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

        combatEngine.update(dt, camOrigin, forward, right)
        if (combatEngine.isGameOver) saveProgressionOnce()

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
        val skin = SkinRepository.getActive()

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
            dt = dt,
            lightIntensity = currentLightIntensity,
            depthOcclusion = depthOcclusion,
            skin = skin
        )

        hudUpdateTimer += dt
        if (hudUpdateTimer >= 0.05f) {
            hudUpdateTimer = 0f
            val hud = combatEngine.snapshot(camOrigin, forward, lockedTarget)
            updateOfflineHudUi(hud, skin.overrideEnergyColor, skin.accentHex)
        }
    }

    private fun updateOfflineHudUi(hud: CombatHudState, overrideColor: Boolean, skinHex: String) {
        val acc = if (hud.shotsFired > 0) (hud.shotsHit * 100 / hud.shotsFired) else 100
        val tel = perfMonitor.currentTelemetry
        val reticleHex = if (overrideColor) skinHex else hud.weapon.accentHex

        runOnUiThread {
            hudTopText.text = when (hud.mode) {
                GameMode.SOLO_WAVES ->
                    "WAVE ${hud.wave} | SCR ${hud.score} | K:${hud.kills} | ACC $acc% | ${tel.fps}FPS ${tel.thermalLabel}"
                GameMode.PRACTICE_RANGE ->
                    "PRACTICE | HITS:${hud.shotsHit} | STREAK:${hud.hitStreak} | ACC:$acc% | ${tel.fps}FPS"
                GameMode.SQUAD_TEAM_3V3 -> {
                    val m = hud.matchTimeSec / 60
                    val s = hud.matchTimeSec % 60
                    "BLUE ${hud.blueScore} vs ${hud.redScore} RED | %d:%02d | K:${hud.kills} | ${tel.fps}FPS".format(m, s)
                }
                GameMode.SQUAD_FFA -> {
                    val m = hud.matchTimeSec / 60
                    val s = hud.matchTimeSec % 60
                    "FFA | K:${hud.kills} | SCR ${hud.score} | %d:%02d | ${tel.fps}FPS".format(m, s)
                }
            }

            if (hud.targetLocked) {
                hudStatusText.text = "LOCKED: ${hud.lockedTargetName} | OCCL:${if (depthOcclusion.hasValidDepth) "ON" else "OFF"}"
                hudStatusText.setTextColor(Color.parseColor("#FF2A5F"))
            } else {
                hudStatusText.text = "6DoF LOCKED | TARGETS:${hud.activeEnemies} | EVO ${hud.evoLevel} | ${tel.effectiveProfile.name}"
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
            crosshairView.updateState(hud.targetLocked, reticleHex)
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
        if (!GameSettingsStore.hapticsEnabled) return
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
