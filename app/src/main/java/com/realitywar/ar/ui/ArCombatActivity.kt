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
import android.opengl.Matrix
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
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.ui.cyber.CyberPanelDrawable
import com.realitywar.ar.ui.cyber.CyberWidgets
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class ProjectedTargetMarker(
    val callsign: String,
    val hp: Int,
    val maxHp: Int,
    val distMeters: Float,
    val screenX: Float,
    val screenY: Float,
    val boxRadiusPx: Float,
    val onScreen: Boolean,
    val offScreenAngleRad: Float,
    val isAlly: Boolean,
    val isBoss: Boolean
)

class ArCombatActivity : AppCompatActivity(), GLSurfaceView.Renderer {

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var targetOverlayView: TargetHudOverlayView
    private lateinit var hudTopText: TextView
    private lateinit var hudStatusText: TextView
    private lateinit var killFeedText: TextView
    private lateinit var bannerText: TextView
    private lateinit var hpText: TextView
    private lateinit var hpBar: ProgressBar
    private lateinit var ammoText: TextView
    private lateinit var weaponSwitchBtn: TextView
    private lateinit var calibrateBtn: TextView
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
    private val vpMatrix = FloatArray(16)
    private val tmpWorldPt = FloatArray(4)
    private val tmpClipPt = FloatArray(4)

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
            liveBannerMsg = "AIM AT SHARED FLOOR POINT & TAP 'CALIBRATE AR'!"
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

        // 2D Projected Tactical Target Brackets + Floating HP Bars + Off-Screen Arrows!
        targetOverlayView = TargetHudOverlayView(this)
        root.addView(targetOverlayView)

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
            FrameLayout.LayoutParams(192, 192, Gravity.TOP or Gravity.START).apply {
                leftMargin = 20
                topMargin = 14
            }
        )

        // Top Center Cyber Visor Telemetry Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 8, 24, 8)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_GREEN, 14f, 2f)
        }
        hudTopText = TextView(this).apply {
            text = "INITIALIZING AR VISOR..."
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
        }
        hudStatusText = TextView(this).apply {
            text = "AR 6DoF: SCANNING ROOM..."
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_CYAN)
        }
        killFeedText = TextView(this).apply {
            text = ""
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(CyberPalette.NEON_GOLD)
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
        calibrateBtn = CyberWidgets.createChipButton(this, "CALIBRATE AR", CyberPalette.NEON_GREEN, filled = true) {
            calibrateQueued.set(true)
        }
        val restartBtn = CyberWidgets.createChipButton(this, "RE-DEPLOY", CyberPalette.NEON_GOLD) {
            progressionSaved = false
            resetQueued.set(true)
        }
        val exitBtn = CyberWidgets.createChipButton(this, "EXIT", CyberPalette.NEON_RED) {
            saveProgressionOnce()
            if (isLiveMultiplayer) MultiplayerSessionHolder.stopAll()
            finish()
        }
        if (isLiveMultiplayer) {
            topRight.addView(calibrateBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 8 })
        } else {
            topRight.addView(restartBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 8 })
        }
        topRight.addView(exitBtn)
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
            textSize = 13.5f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(CyberPalette.NEON_GREEN)
            setPadding(24, 10, 24, 10)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_GREEN, 14f, 2.5f)
            visibility = View.GONE
        }
        root.addView(
            bannerText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            ).apply { topMargin = 96 }
        )

        // Bottom-Left: Sleek Cyber Shield + Ammo + Quick Gun Swap
        val bottomLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 10, 18, 10)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_CYAN, 16f, 2f)
        }
        hpText = TextView(this).apply {
            text = "SHIELD HP: 500 / 500"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
        }
        hpBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = CombatEngine.MAX_PLAYER_HP
            progress = CombatEngine.MAX_PLAYER_HP
            progressTintList = ColorStateList.valueOf(CyberPalette.NEON_GREEN)
            layoutParams = LinearLayout.LayoutParams(300, 16).apply { bottomMargin = 6 }
        }
        ammoText = TextView(this).apply {
            text = "AMMO: ${liveWeapon.magSize} / ${liveWeapon.magSize}"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 6)
        }
        weaponSwitchBtn = CyberWidgets.createChipButton(this, "SWAP EVO GUN", CyberPalette.NEON_CYAN) {
            switchWeaponQueued.set(true)
        }
        bottomLeft.addView(hpText)
        bottomLeft.addView(hpBar)
        bottomLeft.addView(ammoText)
        bottomLeft.addView(weaponSwitchBtn)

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

        // Bottom-Right: Cyber Reload + Glowing Circular Laser Trigger
        val bottomRight = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val reloadBtn = CyberWidgets.createChipButton(this, "RELOAD", CyberPalette.NEON_CYAN) { reloadQueued.set(true) }
        val fireBtn = TextView(this).apply {
            text = "FIRE"
            textSize = 17f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CCFF1E56"))
                setStroke(5, CyberPalette.NEON_CYAN)
            }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        fireHeld.set(true)
                        singleFireQueued.set(true)
                        scaleX = 0.90f
                        scaleY = 0.90f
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
        bottomRight.addView(reloadBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 14 })
        bottomRight.addView(fireBtn, LinearLayout.LayoutParams(172, 172))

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

    private fun buildProjectedMarkers(
        units: List<CombatUnit>,
        camOrigin: Vec3,
        forward: Vec3,
        right: Vec3,
        up: Vec3
    ): List<ProjectedTargetMarker> {
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        val out = ArrayList<ProjectedTargetMarker>(units.size)

        for (u in units) {
            if (!u.isAlive) continue
            val delta = u.pos - camOrigin
            val dist = delta.length().coerceAtLeast(0.2f)

            tmpWorldPt[0] = u.pos.x
            tmpWorldPt[1] = u.pos.y
            tmpWorldPt[2] = u.pos.z
            tmpWorldPt[3] = 1f
            Matrix.multiplyMV(tmpClipPt, 0, vpMatrix, 0, tmpWorldPt, 0)

            val w = tmpClipPt[3]
            val inFront = w > 0.08f
            val ndcX = if (inFront) tmpClipPt[0] / w else 0f
            val ndcY = if (inFront) tmpClipPt[1] / w else 0f

            val onScreen = inFront && ndcX in -0.96f..0.96f && ndcY in -0.94f..0.94f
            val sx = (ndcX * 0.5f + 0.5f) * viewportWidth
            val sy = (1f - (ndcY * 0.5f + 0.5f)) * viewportHeight
            val boxPx = ((u.radius * 1.65f / dist) * viewportHeight * 0.65f).coerceIn(36f, 155f)

            val relRight = delta.dot(right)
            val relUp = delta.dot(up)
            val offAngle = atan2((-relUp).toDouble(), relRight.toDouble()).toFloat()

            out.add(
                ProjectedTargetMarker(
                    callsign = u.callsign,
                    hp = u.hp,
                    maxHp = u.maxHp,
                    distMeters = dist,
                    screenX = sx,
                    screenY = sy,
                    boxRadiusPx = boxPx,
                    onScreen = onScreen,
                    offScreenAngleRad = offAngle,
                    isAlly = u.isAlly,
                    isBoss = u.archetype == EnemyArchetype.BOSS_DREADNOUGHT
                )
            )
        }
        return out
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
            if (r.newlyUnlockedAchievements.isNotEmpty()) append("  UNLOCKED: ${r.newlyUnlockedAchievements.first()}")
        }
        runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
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
        synchronized(sessionLock) { arSession?.pause() }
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
        GLES20.glClearColor(0.02f, 0.04f, 0.08f, 1.0f)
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
                            hudStatusText.text = "AR 6DoF: $st - MOVE PHONE SLOWLY TO LOCK SPACE"
                            hudStatusText.setTextColor(CyberPalette.NEON_GOLD)
                            targetOverlayView.updateMarkers(emptyList())
                        }
                    }
                    return
                }

                val effProfile = perfMonitor.currentTelemetry.effectiveProfile
                val allowDepth = depthSupportedOnDevice &&
                    GameSettingsStore.depthOcclusionEnabled &&
                    effProfile != GraphicsProfile.LOW
                depthOcclusion.update(frame, allowDepth, if (effProfile == GraphicsProfile.HIGH) 1 else 2)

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
                    stepLiveMultiplayerFrame(frame, dt, camOrigin, forward, right, up, muzzlePos)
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
        right: Vec3,
        up: Vec3,
        muzzlePos: Vec3
    ) {
        val client = liveClient ?: return
        spatialAligner.autoInitializeIfNeeded(camOrigin, forward)

        if (calibrateQueued.compareAndSet(true, false)) {
            val hitOrigin = try {
                val hit = frame.hitTest(viewportWidth / 2f, viewportHeight / 2f).firstOrNull()
                if (hit != null) Vec3(hit.hitPose.tx(), hit.hitPose.ty(), hit.hitPose.tz())
                else camOrigin + Vec3(forward.x, 0f, forward.z).normalized() * 1.8f
            } catch (_: Throwable) {
                camOrigin + Vec3(forward.x, 0f, forward.z).normalized() * 1.8f
            }
            spatialAligner.calibrateFromCamera(hitOrigin, forward)
            client.sendCalibrated(true)
            audioSynth.playEvoLevelUp()
            vibrate(45L, 200)
            liveBannerMsg = "SHARED AR ORIGIN LOCKED! SQUAD ALIGNED"
            liveBannerTimer = 2.4f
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
        if (liveBannerTimer > 0f) { liveBannerTimer -= dt; if (liveBannerTimer <= 0f) liveBannerMsg = "" }
        if (liveReloading) { liveReloadTimer -= dt; if (liveReloadTimer <= 0f) { liveAmmo = liveWeapon.magSize; liveReloading = false } }

        val myState = client.remotePlayers[client.localPlayerId]
        val myKills = myState?.kills ?: 0
        liveEvoLevel = when { myKills >= 6 -> 3; myKills >= 3 -> 2; else -> 1 }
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

        val shouldFire = singleFireQueued.compareAndSet(true, false) || (fireHeld.get() && liveWeapon.autoFire)
        val localAlive = myState?.isAlive ?: true
        if (shouldFire && localAlive && !liveReloading && liveFireCooldown <= 0f) {
            if (liveAmmo <= 0) {
                liveReloading = true; liveReloadTimer = liveWeapon.reloadSeconds; audioSynth.playReload()
            } else {
                liveAmmo--
                liveShotsFired++
                liveFireCooldown = liveWeapon.fireIntervalSec
                liveRecoil = (liveRecoil + liveWeapon.recoilKick * 8f).coerceAtMost(1.0f)
                liveMuzzleTimer = 0.065f
                audioSynth.playWeaponFire(liveWeapon.id)
                vibrate(18L, 110)

                liveLasers.add(LaserBeam(muzzlePos, camOrigin + forward * liveWeapon.maxRangeMeters.coerceAtMost(28f), 0.13f, 0.13f, lr, lg, lb, if (liveWeapon.id == "chronos_rail") 14f else 9f))
                client.sendFire(
                    spatialAligner.localPointToShared(camOrigin),
                    spatialAligner.localDirToShared(forward),
                    spatialAligner.localPointToShared(muzzlePos),
                    liveWeapon.id
                )
                if (liveAmmo == 0) { liveReloading = true; liveReloadTimer = liveWeapon.reloadSeconds }
            }
        }

        while (true) {
            val ev = client.pendingLaserEvents.poll() ?: break
            liveLasers.add(LaserBeam(spatialAligner.sharedPointToLocal(ev.startShared), spatialAligner.sharedPointToLocal(ev.endShared), 0.16f, 0.16f, ev.r, ev.g, ev.b, ev.width))
            if (ev.isHit && ev.hitPosShared != null) {
                val hitLocal = spatialAligner.sharedPointToLocal(ev.hitPosShared)
                liveExplosions.add(ExplosionEffect(hitLocal, if (ev.isKill) 0.50f else 0.22f, if (ev.isKill) 0.50f else 0.22f, ev.isKill, ev.r, ev.g, ev.b))
            }
        }

        liveRenderUnits.clear()
        var lockedTargetName = ""
        val lobby = client.latestLobby
        val mode = lobby?.mode ?: GameMode.SQUAD_TEAM_3V3
        val blips = ArrayList<RadarBlip>()
        val flatLen = sqrt(forward.x * forward.x + forward.z * forward.z).coerceAtLeast(1e-5f)
        val fx = forward.x / flatLen; val fz = forward.z / flatLen; val rx = -fz; val rz = fx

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
                CombatUnit(unitIdx++, p.name, EnemyArchetype.SQUAD_AVATAR, p.team, isAlly, localPos, localPos, 0f, 0f, 0f, p.hp, p.maxHp, 0.44f, 0, 1f, 1f, p.hitFlash)
            )
            val dx = localPos.x - camOrigin.x; val dz = localPos.z - camOrigin.z
            blips.add(RadarBlip(dx * rx + dz * rz, dx * fx + dz * fz, if (isAlly) BlipType.ALLY else BlipType.ENEMY))

            if (!isAlly && lockedTargetName.isEmpty()) {
                val oc = camOrigin - localPos
                val b = oc.dot(forward); val c = oc.dot(oc) - 0.52f * 0.52f
                val disc = b * b - c
                if (disc >= 0f && (-b - sqrt(disc)) in 0.15f..liveWeapon.maxRangeMeters) {
                    lockedTargetName = "${p.name} (${p.hp} HP)"
                }
            }
        }

        val lIt = liveLasers.iterator(); while (lIt.hasNext()) { val l = lIt.next(); l.life -= dt; if (l.life <= 0f) lIt.remove() }
        val eIt = liveExplosions.iterator(); while (eIt.hasNext()) { val e = eIt.next(); e.life -= dt; if (e.life <= 0f) eIt.remove() }

        combatRenderer.drawScene(
            viewMatrix, projMatrix, liveRenderUnits, liveLasers, emptyList(), liveExplosions,
            liveWeapon, liveEvoLevel, liveRecoil, liveMuzzleTimer, liveReloading, dt,
            if (spatialAligner.isCalibrated && !spatialAligner.remoteArenaMode) spatialAligner.localOrigin else null,
            currentLightIntensity, depthOcclusion, skin
        )

        hudUpdateTimer += dt
        if (hudUpdateTimer >= 0.04f) {
            hudUpdateTimer = 0f
            val markers = buildProjectedMarkers(liveRenderUnits, camOrigin, forward, right, up)
            val tel = perfMonitor.currentTelemetry
            val myHp = myState?.hp ?: 500
            val myRespawn = myState?.respawnSec ?: 0f
            val myDeaths = myState?.deaths ?: 0
            val timeSec = lobby?.timeRemainingSec ?: 180
            val m = timeSec / 60; val s = timeSec % 60
            val banner = if (client.matchEndSummary.isNotEmpty()) client.matchEndSummary else liveBannerMsg
            val calStatus = if (spatialAligner.isCalibrated) "ALIGNED" else "TAP CALIBRATE"
            val reticleHex = if (skin.overrideEnergyColor) skin.accentHex else liveWeapon.accentHex

            runOnUiThread {
                targetOverlayView.updateMarkers(markers)
                hudTopText.text = if (mode == GameMode.SQUAD_TEAM_3V3) {
                    "BLUE ${lobby?.blueScore ?: 0} vs ${lobby?.redScore ?: 0} RED | %d:%02d | K:$myKills D:$myDeaths | ${client.pingMs}ms | ${tel.fps}FPS".format(m, s)
                } else {
                    "LIVE FFA | K:$myKills D:$myDeaths | %d:%02d | ${client.pingMs}ms | ${tel.fps}FPS".format(m, s)
                }
                hudStatusText.text = if (lockedTargetName.isNotEmpty()) "TARGET LOCK: $lockedTargetName" else "PLAYERS:${client.remotePlayers.size}/6 | AR:$calStatus | EVO $liveEvoLevel"
                hudStatusText.setTextColor(if (lockedTargetName.isNotEmpty()) CyberPalette.NEON_RED else CyberPalette.NEON_CYAN)
                killFeedText.text = client.lastFeedMsg
                val hpColor = when { myHp <= 120 -> CyberPalette.NEON_RED; myHp <= 260 -> CyberPalette.NEON_GOLD; else -> CyberPalette.NEON_GREEN }
                hpBar.progress = myHp; hpBar.progressTintList = ColorStateList.valueOf(hpColor)
                hpText.text = if (myRespawn > 0f) "RESPAWNING ${"%.1f".format(myRespawn)}s..." else "SHIELD HP: $myHp / 500"
                hpText.setTextColor(hpColor)
                ammoText.text = "${liveWeapon.name} | ${if (liveReloading) "RELOADING..." else "$liveAmmo/${liveWeapon.magSize}"}"
                weaponSwitchBtn.text = "SWAP GUN [${liveWeapon.rangeClass.badge}]"
                damageOverlay.alpha = (liveDamageFlash * 0.55f).coerceIn(0f, 0.55f)
                crosshairView.updateState(lockedTargetName.isNotEmpty(), reticleHex)
                radarView.updateBlips(blips)
                bannerText.text = banner
                bannerText.visibility = if (banner.isNotEmpty()) View.VISIBLE else View.GONE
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
            combatEngine.equipWeapon(WeaponRepository.cycleNext())
            audioSynth.playReload()
        }
        if (reloadQueued.compareAndSet(true, false)) {
            if (combatEngine.startReload()) { audioSynth.playReload(); vibrate(25L, 120) }
        }

        combatEngine.update(dt, camOrigin, forward, right)
        if (combatEngine.isGameOver) saveProgressionOnce()

        val shouldFire = singleFireQueued.compareAndSet(true, false) || (fireHeld.get() && combatEngine.weapon.autoFire)
        if (shouldFire) {
            when (combatEngine.firePlayerWeapon(camOrigin, forward, muzzlePos, right, up)) {
                FireOutcome.MISS -> { audioSynth.playWeaponFire(combatEngine.weapon.id); vibrate(16L, 95) }
                FireOutcome.HIT -> { audioSynth.playWeaponFire(combatEngine.weapon.id); audioSynth.playHit(); vibrate(26L, 175); runOnUiThread { crosshairView.triggerHitMarker() } }
                FireOutcome.KILL -> { audioSynth.playWeaponFire(combatEngine.weapon.id); audioSynth.playExplosion(); vibrate(68L, 255); runOnUiThread { crosshairView.triggerHitMarker() } }
                FireOutcome.NO_AMMO -> audioSynth.playReload()
                FireOutcome.COOLDOWN -> Unit
            }
        }

        val lockedTarget = combatEngine.inspectAimTarget(camOrigin, forward)
        val skin = SkinRepository.getActive()

        combatRenderer.drawScene(
            viewMatrix, projMatrix, combatEngine.units, combatEngine.lasers, combatEngine.bolts, combatEngine.explosions,
            combatEngine.weapon, combatEngine.evoLevel, combatEngine.recoilAmount, combatEngine.muzzleFlashTimer,
            combatEngine.isReloading, dt, null, currentLightIntensity, depthOcclusion, skin
        )

        hudUpdateTimer += dt
        if (hudUpdateTimer >= 0.04f) {
            hudUpdateTimer = 0f
            val markers = buildProjectedMarkers(combatEngine.units, camOrigin, forward, right, up)
            val hud = combatEngine.snapshot(camOrigin, forward, lockedTarget)
            updateOfflineHudUi(hud, markers, skin.overrideEnergyColor, skin.accentHex)
        }
    }

    private fun updateOfflineHudUi(
        hud: CombatHudState,
        markers: List<ProjectedTargetMarker>,
        overrideColor: Boolean,
        skinHex: String
    ) {
        val acc = if (hud.shotsFired > 0) (hud.shotsHit * 100 / hud.shotsFired) else 100
        val tel = perfMonitor.currentTelemetry
        val reticleHex = if (overrideColor) skinHex else hud.weapon.accentHex

        runOnUiThread {
            targetOverlayView.updateMarkers(markers)
            hudTopText.text = when (hud.mode) {
                GameMode.SOLO_WAVES -> "WAVE ${hud.wave} | SCR ${hud.score} | K:${hud.kills} | ACC $acc% | ${tel.fps}FPS"
                GameMode.PRACTICE_RANGE -> "PRACTICE | HITS:${hud.shotsHit} | STREAK:${hud.hitStreak} | ACC:$acc% | ${tel.fps}FPS"
                GameMode.SQUAD_TEAM_3V3 -> "BLUE ${hud.blueScore} vs ${hud.redScore} RED | %d:%02d | K:${hud.kills} | ${tel.fps}FPS".format(hud.matchTimeSec / 60, hud.matchTimeSec % 60)
                GameMode.SQUAD_FFA -> "FFA | K:${hud.kills} | SCR ${hud.score} | %d:%02d | ${tel.fps}FPS".format(hud.matchTimeSec / 60, hud.matchTimeSec % 60)
            }
            hudStatusText.text = if (hud.targetLocked) "TARGET LOCK: ${hud.lockedTargetName}" else "6DoF LOCKED | HOSTILES:${hud.activeEnemies} | EVO TIER ${hud.evoLevel}"
            hudStatusText.setTextColor(if (hud.targetLocked) CyberPalette.NEON_RED else CyberPalette.NEON_CYAN)
            killFeedText.text = hud.killFeed

            val hpColor = when { hud.playerHp <= 120 -> CyberPalette.NEON_RED; hud.playerHp <= 260 -> CyberPalette.NEON_GOLD; else -> CyberPalette.NEON_GREEN }
            hpBar.progress = hud.playerHp; hpBar.progressTintList = ColorStateList.valueOf(hpColor)
            hpText.text = if (hud.playerRespawnSec > 0f) "RESPAWNING ${"%.1f".format(hud.playerRespawnSec)}s..." else "SHIELD HP: ${hud.playerHp} / ${hud.maxPlayerHp}"
            hpText.setTextColor(hpColor)

            ammoText.text = "${hud.weapon.name} | ${if (hud.isReloading) "RELOADING..." else "${hud.ammo}/${hud.maxAmmo}"}"
            weaponSwitchBtn.text = "SWAP GUN [${hud.weapon.rangeClass.badge}]"
            damageOverlay.alpha = (hud.damageFlash * 0.55f).coerceIn(0f, 0.55f)
            crosshairView.updateState(hud.targetLocked, reticleHex)
            radarView.updateBlips(hud.radarBlips)
            bannerText.text = hud.bannerText
            bannerText.visibility = if (hud.bannerText.isNotEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun getDisplayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display?.rotation ?: Surface.ROTATION_90
        else @Suppress("DEPRECATION") windowManager.defaultDisplay.rotation
    }

    private fun vibrate(ms: Long, amp: Int) {
        if (!GameSettingsStore.hapticsEnabled) return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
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

/**
 * Draws crisp Cyber-Hacker 2D targeting brackets, floating HP bars, distance tags,
 * and off-screen edge arrows so EVERY robot/player is 100% impossible to miss!
 */
class TargetHudOverlayView(context: Context) : View(context) {
    private var markers: List<ProjectedTargetMarker> = emptyList()

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val hpBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B002080E")
        style = Paint.Style.FILL
    }
    private val hpFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun updateMarkers(newMarkers: List<ProjectedTargetMarker>) {
        markers = newMarkers
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        for (m in markers) {
            val accent = when {
                m.isAlly -> CyberPalette.NEON_CYAN
                m.isBoss -> CyberPalette.NEON_GOLD
                else -> CyberPalette.NEON_RED
            }

            if (m.onScreen) {
                val r = m.boxRadiusPx
                val corner = (r * 0.36f).coerceIn(14f, 34f)
                val l = m.screenX - r
                val t = m.screenY - r
                val ri = m.screenX + r
                val b = m.screenY + r

                bracketPaint.color = accent
                // 4 Cyber Targeting Corner Brackets
                canvas.drawLine(l, t, l + corner, t, bracketPaint)
                canvas.drawLine(l, t, l, t + corner, bracketPaint)
                canvas.drawLine(ri, t, ri - corner, t, bracketPaint)
                canvas.drawLine(ri, t, ri, t + corner, bracketPaint)
                canvas.drawLine(l, b, l + corner, b, bracketPaint)
                canvas.drawLine(l, b, l, b - corner, bracketPaint)
                canvas.drawLine(ri, b, ri - corner, b, bracketPaint)
                canvas.drawLine(ri, b, ri, b - corner, bracketPaint)

                // Floating HP Bar above target
                val barW = (r * 1.8f).coerceIn(88f, 170f)
                val barH = 11f
                val bx = m.screenX - barW / 2f
                val by = t - 20f
                val hpRatio = (m.hp.toFloat() / m.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
                canvas.drawRect(bx, by, bx + barW, by + barH, hpBgPaint)
                hpFillPaint.color = if (m.isAlly) CyberPalette.NEON_CYAN else if (hpRatio > 0.45f) CyberPalette.NEON_GREEN else CyberPalette.NEON_RED
                canvas.drawRect(bx, by, bx + barW * hpRatio, by + barH, hpFillPaint)

                // Callsign + Distance tag
                textPaint.color = accent
                canvas.drawText("${m.callsign}  ${"%.1f".format(m.distMeters)}m", m.screenX, by - 8f, textPaint)
            } else {
                // Off-screen edge directional arrow
                val cx = w / 2f
                val cy = h / 2f
                val edgeRx = w * 0.43f
                val edgeRy = h * 0.39f
                val ax = cx + cos(m.offScreenAngleRad) * edgeRx
                val ay = cy + sin(m.offScreenAngleRad) * edgeRy

                arrowPaint.color = accent
                canvas.drawCircle(ax, ay, if (m.isBoss) 16f else 11f, arrowPaint)
                textPaint.color = accent
                canvas.drawText("${"%.0f".format(m.distMeters)}m", ax, ay - 18f, textPaint)
            }
        }
    }
}

class TacticalCrosshairView(context: Context) : View(context) {
    private var targetLocked = false
    private var accentColor = CyberPalette.NEON_GREEN
    private var hitMarkerAlpha = 0

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.5f }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CyberPalette.NEON_GOLD; style = Paint.Style.STROKE; strokeWidth = 6f }

    fun updateState(locked: Boolean, accentHex: String) {
        val nextColor = try { Color.parseColor(accentHex) } catch (_: Exception) { CyberPalette.NEON_GREEN }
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
        val color = if (targetLocked) CyberPalette.NEON_RED else accentColor
        val radius = if (targetLocked) 32f else 44f

        ringPaint.color = color
        dotPaint.color = color

        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, 4.5f, dotPaint)

        canvas.drawLine(cx - radius - 18f, cy, cx - radius + 6f, cy, ringPaint)
        canvas.drawLine(cx + radius - 6f, cy, cx + radius + 18f, cy, ringPaint)
        canvas.drawLine(cx, cy - radius - 18f, cx, cy - radius + 6f, ringPaint)
        canvas.drawLine(cx, cy + radius - 6f, cx, cy + radius + 18f, ringPaint)

        if (hitMarkerAlpha > 0) {
            hitPaint.alpha = hitMarkerAlpha
            val d = 24f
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

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B002080E"); style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#AA00FF88"); style = Paint.Style.STROKE; strokeWidth = 2.5f }
    private val fovPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5500F0FF"); style = Paint.Style.STROKE; strokeWidth = 2f }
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

        blipPaint.color = CyberPalette.NEON_GREEN
        canvas.drawCircle(cx, cy, 5f, blipPaint)

        val rangeMeters = 9f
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
                BlipType.ALLY -> CyberPalette.NEON_CYAN
                BlipType.BOSS -> CyberPalette.NEON_GOLD
                BlipType.ENEMY -> CyberPalette.NEON_RED
            }
            canvas.drawCircle(cx + nx, cy + ny, if (b.type == BlipType.BOSS) 8.5f else 6f, blipPaint)
        }
    }
}
