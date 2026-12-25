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
import com.realitywar.ar.combat.FireOutcome
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.MatchConfig
import com.realitywar.ar.combat.MatchMode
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
import com.realitywar.ar.net.CloudDamageEvent
import com.realitywar.ar.net.CloudMatchEngine
import com.realitywar.ar.net.CloudMatchListener
import com.realitywar.ar.net.CloudRoomSnapshot
import com.realitywar.ar.net.OnlineSquadSession
import com.realitywar.ar.render.BackgroundRenderer
import com.realitywar.ar.render.Combat3DRenderer
import com.realitywar.ar.render.DepthOcclusionHelper
import com.realitywar.ar.spatial.SensorFusionSmoother
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.ui.cyber.CyberPanelDrawable
import com.realitywar.ar.ui.cyber.CyberWidgets
import com.realitywar.ar.vision.LiveHumanVisionTracker
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2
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

class ArCombatActivity : AppCompatActivity(), GLSurfaceView.Renderer, CloudMatchListener {

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var vfxOverlay: CombatVfxOverlayView
    private lateinit var hudTopText: TextView
    private lateinit var hudStatusText: TextView
    private lateinit var killFeedText: TextView
    private lateinit var bannerText: TextView
    private lateinit var hpText: TextView
    private lateinit var hpBar: ProgressBar
    private lateinit var ammoText: TextView
    private lateinit var weaponSwitchBtn: TextView
    private lateinit var scopeBtn: TextView
    private lateinit var fireBtn: TextView
    private lateinit var scoreboardPanel: LinearLayout
    private lateinit var scoreboardTitle: TextView
    private lateinit var scoreboardBody: TextView
    private lateinit var rematchBtn: TextView
    private lateinit var radarView: TacticalRadarView

    private val backgroundRenderer = BackgroundRenderer()
    private val depthOcclusion = DepthOcclusionHelper()
    private val combatRenderer = Combat3DRenderer()
    private lateinit var combatEngine: CombatEngine
    private lateinit var audioSynth: SciFiAudioSynth
    private lateinit var sensorFusion: SensorFusionSmoother
    private lateinit var perfMonitor: ThermalPerformanceMonitor
    private var visionTracker: LiveHumanVisionTracker? = null

    private var isLiveMultiplayer = false
    private var cloudEngine: CloudMatchEngine? = null
    @Volatile private var latestCloudSnap: CloudRoomSnapshot? = null
    @Volatile private var lastKillFeedMsg: String = ""
    @Volatile private var lastDamageSeq: Long = 0L

    private var liveWeapon: WeaponSpec = WeaponRepository.getSelected()
    private var liveAmmo: Int = liveWeapon.magSize
    private var liveReloading: Boolean = false
    private var liveReloadTimer: Float = 0f
    private var liveFireCooldown: Float = 0f
    private var liveRecoil: Float = 0f
    private var liveMuzzleTimer: Float = 0f
    private var liveEvoLevel: Int = 1
    private var liveBannerMsg: String = ""
    private var liveBannerTimer: Float = 0f
    private var liveShotsFired: Int = 0
    private var liveShotsHit: Int = 0
    private var liveHeadshots: Int = 0
    @Volatile private var lastShotImpactX: Float = 0.5f
    @Volatile private var lastShotImpactY: Float = 0.5f

    private var adsEnabled: Boolean = false
    private var adsSmoothFactor: Float = 0f
    private var prevCamForward: Vec3? = null
    private var gunSwayX: Float = 0f
    private var gunSwayY: Float = 0f

    private var depthSupportedOnDevice: Boolean = false
    private var progressionSaved: Boolean = false
    private var scoreboardUserToggled: Boolean = false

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
            OnlineSquadSession.engine != null
        cloudEngine = if (isLiveMultiplayer) OnlineSquadSession.engine else null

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

        if (isLiveMultiplayer) {
            visionTracker = LiveHumanVisionTracker(this).apply { initializeAsync() }
            cloudEngine?.listener = this
            liveBannerMsg = "LIVE HUMAN TRACKING ACTIVE — 500 HP (NO RESPAWN!)"
            liveBannerTimer = 3.5f
        }

        combatEngine.onPlayerDamaged = { pan ->
            audioSynth.playDamage(pan)
            vibrate(55L, 215)
            runOnUiThread { vfxOverlay.triggerIncomingDamageFlash() }
        }
        combatEngine.onEvoUpgrade = {
            audioSynth.playEvoLevelUp()
            vibrate(90L, 255)
        }
        combatEngine.onHitPopup = { ev ->
            val (nx, ny) = projectWorldPointToNorm(ev.worldPos)
            val skin = SkinRepository.getActive()
            val hex = if (skin.overrideEnergyColor) skin.accentHex else combatEngine.weapon.accentHex
            runOnUiThread {
                vfxOverlay.triggerHitVfx(nx, ny, ev.damage, ev.isHeadshot, ev.isKill, hex)
            }
        }

        val root = FrameLayout(this)

        // 1. Live ARCore Camera + 3D Evo Laser Rifle Surface
        glSurfaceView = GLSurfaceView(this).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(this@ArCombatActivity)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        root.addView(glSurfaceView)

        // 2. Unified 60 FPS Live-Vision + PUBG/FF Floating Damage + Clean Blood Spray + Crosshair + ADS Scope Overlay
        vfxOverlay = CombatVfxOverlayView(this)
        root.addView(vfxOverlay)

        // 3. Top-Left 360° Tactical Radar (Solo / Practice / Offline Bots)
        radarView = TacticalRadarView(this).apply {
            visibility = if (isLiveMultiplayer) View.GONE else View.VISIBLE
        }
        root.addView(
            radarView,
            FrameLayout.LayoutParams(184, 184, Gravity.TOP or Gravity.START).apply {
                leftMargin = 18
                topMargin = 12
            }
        )

        // 4. Top-Center Visor Telemetry Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(22, 8, 22, 8)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_GREEN, 14f, 2f)
        }
        hudTopText = TextView(this).apply {
            text = "INITIALIZING AR VISOR..."
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
        }
        hudStatusText = TextView(this).apply {
            text = if (isLiveMultiplayer) "LOADING LIVE HUMAN MOTION AI..." else "AR 6DoF: SCANNING..."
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

        // 5. Top-Right Controls (Scoreboard / Re-Deploy / Exit)
        val topRight = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val scoresBtn = CyberWidgets.createChipButton(this, "SCORES", CyberPalette.NEON_CYAN) {
            scoreboardUserToggled = !scoreboardUserToggled
            scoreboardPanel.visibility = if (scoreboardUserToggled) View.VISIBLE else View.GONE
        }
        val restartBtn = CyberWidgets.createChipButton(this, "RE-DEPLOY", CyberPalette.NEON_GOLD) {
            progressionSaved = false
            scoreboardUserToggled = false
            scoreboardPanel.visibility = View.GONE
            resetQueued.set(true)
        }
        val exitBtn = CyberWidgets.createChipButton(this, "EXIT", CyberPalette.NEON_RED) {
            saveProgressionOnce()
            if (isLiveMultiplayer) OnlineSquadSession.clear()
            finish()
        }
        if (isLiveMultiplayer || mode == GameMode.SQUAD_TEAM_3V3 || mode == GameMode.SQUAD_FFA) {
            topRight.addView(scoresBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 8 })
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

        // 6. Center Event Banner
        bannerText = TextView(this).apply {
            textSize = 13f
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
            ).apply { topMargin = 94 }
        )

        // 7. Live 6-Player Elimination Scoreboard & 1-Tap REMATCH Overlay
        scoreboardPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 20, 28, 20)
            background = CyberPanelDrawable(Color.parseColor("#EC040D18"), CyberPalette.NEON_CYAN, 20f, 3f)
            visibility = View.GONE
        }
        scoreboardTitle = TextView(this).apply {
            text = "// ELIMINATION SCOREBOARD"
            textSize = 16f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GREEN)
            setPadding(0, 0, 0, 10)
        }
        scoreboardBody = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_PRIMARY)
            setPadding(0, 0, 0, 14)
        }
        val sbBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rematchBtn = CyberWidgets.createChipButton(this, "PLAY AGAIN (REMATCH)", CyberPalette.NEON_GREEN, filled = true) {
            progressionSaved = false
            scoreboardUserToggled = false
            scoreboardPanel.visibility = View.GONE
            if (isLiveMultiplayer) {
                cloudEngine?.triggerRematchAsHost()
            } else {
                resetQueued.set(true)
            }
        }
        val sbCloseBtn = CyberWidgets.createChipButton(this, "CLOSE", CyberPalette.NEON_CYAN) {
            scoreboardUserToggled = false
            scoreboardPanel.visibility = View.GONE
        }
        sbBtnRow.addView(rematchBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 12 })
        sbBtnRow.addView(sbCloseBtn)
        scoreboardPanel.addView(scoreboardTitle)
        scoreboardPanel.addView(scoreboardBody)
        scoreboardPanel.addView(sbBtnRow)
        root.addView(
            scoreboardPanel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        // 8. Bottom-Left: 500 HP Bar + Ammo + Quick Gun Swap
        val bottomLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 10, 18, 10)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_CYAN, 16f, 2f)
        }
        hpText = TextView(this).apply {
            text = "HP: 500 / 500"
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
            text = "${liveWeapon.name} | ${liveWeapon.magSize}/${liveWeapon.magSize}"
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

        // 9. Bottom-Right: PUBG/FF Ergonomic Cluster (ADS SCOPE + RELOAD + HOLD-TO-FIRE)
        val bottomRightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        scopeBtn = CyberWidgets.createChipButton(this, "SCOPE [${liveWeapon.adsZoomLabel}]", CyberPalette.NEON_GOLD) {
            adsEnabled = !adsEnabled
            scopeBtn.setTextColor(if (adsEnabled) Color.parseColor("#02080E") else CyberPalette.NEON_GOLD)
            scopeBtn.background = CyberPanelDrawable(
                fillColor = if (adsEnabled) CyberPalette.NEON_GOLD else Color.parseColor("#CC071522"),
                borderColor = CyberPalette.NEON_GOLD,
                cutSizePx = 12f,
                strokePx = 2f,
                accentCorners = false
            )
            vibrate(14L, 90)
        }

        val triggerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val reloadBtn = CyberWidgets.createChipButton(this, "RELOAD", CyberPalette.NEON_CYAN) {
            reloadQueued.set(true)
        }
        fireBtn = TextView(this).apply {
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
        triggerRow.addView(reloadBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 14 })
        triggerRow.addView(fireBtn, LinearLayout.LayoutParams(172, 172))

        bottomRightCol.addView(scopeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 })
        bottomRightCol.addView(triggerRow)

        root.addView(
            bottomRightCol,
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

    // =========================================================================
    // CLOUD 4G/5G MULTIPLAYER CALLBACKS (NO RESPAWN ELIMINATION!)
    // =========================================================================

    override fun onConnectionStatus(status: String, connected: Boolean) {
        if (!connected) {
            liveBannerMsg = status
            liveBannerTimer = 2.5f
        }
    }

    override fun onRoomSnapshot(snapshot: CloudRoomSnapshot) {
        latestCloudSnap = snapshot
    }

    override fun onDamageEvent(event: CloudDamageEvent) {
        if (event.seq <= lastDamageSeq) return
        lastDamageSeq = event.seq

        val engine = cloudEngine ?: return
        val skin = SkinRepository.getActive()
        val laserHex = if (skin.overrideEnergyColor) skin.accentHex else liveWeapon.accentHex

        if (event.attackerId == engine.localPlayerId) {
            liveShotsHit++
            val isHead = event.zone == "HEAD"
            if (isHead) liveHeadshots++
            if (event.eliminated) {
                audioSynth.playExplosion(0f)
                vibrate(80L, 255)
                liveBannerMsg = "ELIMINATED ${event.targetName}!"
                liveBannerTimer = 2.2f
            } else {
                audioSynth.playHit(0f)
                vibrate(if (isHead) 36L else 22L, if (isHead) 220 else 160)
            }
            runOnUiThread {
                vfxOverlay.triggerHitVfx(
                    normX = lastShotImpactX,
                    normY = lastShotImpactY,
                    damage = event.damage,
                    isHeadshot = isHead,
                    isKill = event.eliminated,
                    laserColorHex = laserHex
                )
            }
        } else if (event.targetId == engine.localPlayerId) {
            audioSynth.playDamage(0f)
            vibrate(65L, 235)
            liveBannerMsg = if (event.eliminated) {
                "YOU WERE ELIMINATED BY ${event.attackerName} (NO RESPAWN)"
            } else {
                "HIT BY ${event.attackerName} (-${event.damage} HP)"
            }
            liveBannerTimer = if (event.eliminated) 8.0f else 1.5f
            runOnUiThread {
                vfxOverlay.triggerIncomingDamageFlash()
            }
        }
    }

    override fun onKillFeed(message: String) {
        lastKillFeedMsg = message
    }

    override fun onMatchStarted(mode: MatchMode) {
        progressionSaved = false
        lastDamageSeq = 0L
        liveAmmo = liveWeapon.magSize
        liveReloading = false
        liveBannerMsg = "NEW ROUND STARTED — 500 HP (1 LIFE!)"
        liveBannerTimer = 2.5f
        runOnUiThread {
            scoreboardUserToggled = false
            scoreboardPanel.visibility = View.GONE
        }
    }

    override fun onMatchOver(winnerText: String, snapshot: CloudRoomSnapshot) {
        latestCloudSnap = snapshot
        saveProgressionOnce()
        runOnUiThread {
            scoreboardTitle.text = "// $winnerText"
            scoreboardBody.text = buildCloudScoreboardText(snapshot)
            rematchBtn.visibility = if (cloudEngine?.isHost == true) View.VISIBLE else View.GONE
            scoreboardPanel.visibility = View.VISIBLE
        }
    }

    override fun onPingUpdated(pingMs: Int) = Unit

    // =========================================================================
    // GL RENDER LOOP (60 FPS ARCORE + LIVE HUMAN VISION / SOLO WAVES)
    // =========================================================================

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

        // Smooth ADS transition
        val targetAds = if (adsEnabled) 1f else 0f
        adsSmoothFactor += (targetAds - adsSmoothFactor) * (dt * 12f).coerceIn(0f, 1f)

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

                // Submit live camera frames to MediaPipe Real-Human Motion Tracker in Multiplayer!
                // Works immediately even before ARCore finishes mapping the floor!
                if (isLiveMultiplayer) {
                    visionTracker?.submitArFrame(frame, getDisplayRotation())
                }

                camera.getViewMatrix(viewMatrix, 0)
                camera.getProjectionMatrix(projMatrix, 0, 0.05f, 80.0f)
                Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

                val pose = camera.displayOrientedPose
                val rawOrigin = Vec3(pose.tx(), pose.ty(), pose.tz())
                val zAxis = pose.zAxis; val xAxis = pose.xAxis; val yAxis = pose.yAxis
                val rawForward = Vec3(-zAxis[0], -zAxis[1], -zAxis[2]).normalized()
                val right = Vec3(xAxis[0], xAxis[1], xAxis[2]).normalized()
                val up = Vec3(yAxis[0], yAxis[1], yAxis[2]).normalized()

                // Compute smooth PUBG/FF weapon gyro sway from camera rotation delta
                val prevFwd = prevCamForward
                if (prevFwd != null) {
                    val dFwd = rawForward - prevFwd
                    gunSwayX = gunSwayX * 0.80f - dFwd.dot(right) * 0.45f
                    gunSwayY = gunSwayY * 0.80f - dFwd.dot(up) * 0.45f
                }
                prevCamForward = rawForward

                if (isLiveMultiplayer) {
                    stepLiveHumanVisionCombat(dt)
                    return
                }

                // Solo / Practice / Offline Bots require ARCore 6DoF world tracking
                if (camera.trackingState != TrackingState.TRACKING) {
                    hudUpdateTimer += dt
                    if (hudUpdateTimer >= 0.15f) {
                        hudUpdateTimer = 0f
                        val st = camera.trackingState.name
                        runOnUiThread {
                            hudStatusText.text = "AR 6DoF: $st — MOVE PHONE SLOWLY TO LOCK SPACE"
                            hudStatusText.setTextColor(CyberPalette.NEON_GOLD)
                            vfxOverlay.updateSoloMarkers(emptyList(), false)
                        }
                    }
                    return
                }

                val effProfile = perfMonitor.currentTelemetry.effectiveProfile
                val allowDepth = depthSupportedOnDevice && GameSettingsStore.depthOcclusionEnabled && effProfile != GraphicsProfile.LOW
                depthOcclusion.update(frame, allowDepth, if (effProfile == GraphicsProfile.HIGH) 1 else 2)

                val (camOrigin, forward) = sensorFusion.smoothPose(rawOrigin, rawForward)
                val muzzlePos = camOrigin + right * 0.16f - up * 0.12f + forward * 0.55f
                stepOfflineCombatFrame(dt, camOrigin, forward, right, up, muzzlePos)
            } catch (_: Throwable) { }
        }
    }

    /**
     * LIVE REAL-HUMAN MOTION VISION ARENA (4G/5G, ZERO HOTSPOT, NO FAKE ROBOTS, NO RESPAWN!)
     */
    private fun stepLiveHumanVisionCombat(dt: Float) {
        val engine = cloudEngine ?: return
        val tracker = visionTracker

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

        if (liveRecoil > 0f) liveRecoil = (liveRecoil - dt * 5.8f).coerceAtLeast(0f)
        if (liveMuzzleTimer > 0f) liveMuzzleTimer = (liveMuzzleTimer - dt).coerceAtLeast(0f)
        if (liveFireCooldown > 0f) liveFireCooldown = (liveFireCooldown - dt).coerceAtLeast(0f)
        if (liveBannerTimer > 0f) { liveBannerTimer -= dt; if (liveBannerTimer <= 0f) liveBannerMsg = "" }
        if (liveReloading) {
            liveReloadTimer -= dt
            if (liveReloadTimer <= 0f) { liveAmmo = liveWeapon.magSize; liveReloading = false }
        }

        val me = engine.getLocalPlayer()
        val isAlive = me?.alive ?: true
        val myHp = me?.hp ?: 500
        val myKills = me?.kills ?: 0
        val matchOver = engine.phase == "OVER"
        liveEvoLevel = when { myKills >= 4 -> 3; myKills >= 2 -> 2; else -> 1 }

        // Get 60 FPS motion-predicted real humans tracked live by MediaPipe
        val aliveEnemies = engine.getAliveEnemies()
        val aliveTeammates = engine.getAliveTeammates()
        val humans = tracker?.getPredictedHumans(aliveEnemies, aliveTeammates) ?: emptyList()
        val aimAssist = if (adsEnabled) 0.030f else 0.022f
        val aimLock = tracker?.evaluateCrosshairTarget(humans, 0.5f, 0.5f, aimAssist)

        val skin = SkinRepository.getActive()
        val laserHex = if (skin.overrideEnergyColor) skin.accentHex else liveWeapon.accentHex

        // Handle Firing (Blocked if Eliminated or Match Over — Strict No Respawn!)
        val shouldFire = singleFireQueued.compareAndSet(true, false) || (fireHeld.get() && liveWeapon.autoFire)
        if (shouldFire && isAlive && !matchOver && !liveReloading && liveFireCooldown <= 0f) {
            if (liveAmmo <= 0) {
                liveReloading = true
                liveReloadTimer = liveWeapon.reloadSeconds
                audioSynth.playReload()
            } else {
                liveAmmo--
                liveShotsFired++
                liveFireCooldown = liveWeapon.fireIntervalSec
                val recoilMult = if (adsEnabled) 0.50f else 1.0f
                liveRecoil = (liveRecoil + liveWeapon.recoilKick * 8f * recoilMult).coerceAtMost(1.0f)
                liveMuzzleTimer = 0.065f
                audioSynth.playWeaponFire(liveWeapon.id)
                vibrate(18L, 110)

                if (aimLock != null) {
                    lastShotImpactX = aimLock.impactNormX
                    lastShotImpactY = aimLock.impactNormY
                    val targetId = aimLock.human.matchedPlayerId
                    if (targetId != null) {
                        engine.sendVisionHitClaim(
                            targetId = targetId,
                            zone = aimLock.zone,
                            weaponId = liveWeapon.id,
                            distanceMeters = aimLock.human.distanceMeters
                        )
                    } else {
                        // Practice hit feedback if testing solo inside a 1-player room
                        val simDmg = if (aimLock.zone == "HEAD") (liveWeapon.damage * 1.65f).toInt() else liveWeapon.damage
                        audioSynth.playHit(0f)
                        runOnUiThread {
                            vfxOverlay.triggerHitVfx(aimLock.impactNormX, aimLock.impactNormY, simDmg, aimLock.zone == "HEAD", false, laserHex)
                        }
                    }
                } else {
                    runOnUiThread { vfxOverlay.triggerMissLaserTrace(laserHex) }
                }

                if (liveAmmo == 0) {
                    liveReloading = true
                    liveReloadTimer = liveWeapon.reloadSeconds
                }
            }
        }

        // Render ONLY the 3D First-Person Evo Laser Rifle (NO fake robots covering real friends!)
        combatRenderer.drawScene(
            viewMatrix = viewMatrix,
            projMatrix = projMatrix,
            units = emptyList(),
            lasers = emptyList(),
            bolts = emptyList(),
            explosions = emptyList(),
            weapon = liveWeapon,
            evoLevel = liveEvoLevel,
            recoil = liveRecoil,
            muzzleFlashTimer = liveMuzzleTimer,
            isReloading = liveReloading,
            dt = dt,
            skin = skin,
            adsFactor = adsSmoothFactor,
            swayX = gunSwayX,
            swayY = gunSwayY
        )

        // Update 60 FPS Live-Human Tracking Overlay & 25Hz HUD Text
        runOnUiThread {
            vfxOverlay.updateLiveHumans(humans, aimLock?.zone)
            vfxOverlay.setWeaponVisualState(laserHex, adsEnabled, liveRecoil)
        }

        hudUpdateTimer += dt
        if (hudUpdateTimer >= 0.06f) {
            hudUpdateTimer = 0f
            val snap = latestCloudSnap
            val tel = perfMonitor.currentTelemetry
            val tSec = snap?.timeLeftSec ?: 300
            val m = tSec / 60; val s = tSec % 60
            val aliveCount = snap?.players?.count { it.alive } ?: 1
            val totalCount = snap?.players?.size ?: 1
            val vFps = tracker?.visionFps ?: 0
            val visionReady = tracker?.isReady == true
            val canRematch = engine.isHost

            runOnUiThread {
                hudTopText.text = if (engine.matchMode == MatchMode.TEAM_3V3) {
                    val bAlive = snap?.players?.count { it.team == "BLUE" && it.alive } ?: 0
                    val rAlive = snap?.players?.count { it.team == "RED" && it.alive } ?: 0
                    "BLUE $bAlive ALIVE vs $rAlive RED | %d:%02d | K:$myKills | ${engine.pingMs}ms | ${tel.fps}FPS".format(m, s)
                } else {
                    "ALIVE: $aliveCount/$totalCount | %d:%02d | K:$myKills | ${engine.pingMs}ms | ${tel.fps}FPS".format(m, s)
                }

                when {
                    !isAlive -> {
                        hudStatusText.text = "ELIMINATED (NO RESPAWN) — SPECTATING REMAINING PLAYERS ($aliveCount ALIVE)"
                        hudStatusText.setTextColor(CyberPalette.NEON_RED)
                    }
                    aimLock != null -> {
                        hudStatusText.text = "LOCKED [${aimLock.zone}]: ${aimLock.human.matchedCallsign} (${aimLock.human.matchedHp} HP)"
                        hudStatusText.setTextColor(if (aimLock.zone == "HEAD") CyberPalette.NEON_GOLD else CyberPalette.NEON_RED)
                    }
                    !visionReady -> {
                        hudStatusText.text = "INITIALIZING LIVE MOTION AI... ${tracker?.initError ?: ""}"
                        hudStatusText.setTextColor(CyberPalette.NEON_GOLD)
                    }
                    else -> {
                        hudStatusText.text = "LIVE VISION: ${humans.size} HUMAN(S) | ${vFps}Hz TRACK | ROOM ${engine.roomCode}"
                        hudStatusText.setTextColor(CyberPalette.NEON_GREEN)
                    }
                }

                killFeedText.text = lastKillFeedMsg
                val hpColor = when {
                    !isAlive -> CyberPalette.NEON_RED
                    myHp <= 130 -> CyberPalette.NEON_RED
                    myHp <= 270 -> CyberPalette.NEON_GOLD
                    else -> CyberPalette.NEON_GREEN
                }
                hpBar.progress = myHp
                hpBar.progressTintList = ColorStateList.valueOf(hpColor)
                hpText.text = if (!isAlive) "ELIMINATED — 0 / 500 HP (OUT)" else "HP: $myHp / 500"
                hpText.setTextColor(hpColor)

                ammoText.text = "${liveWeapon.name} | ${if (liveReloading) "RELOADING..." else "$liveAmmo/${liveWeapon.magSize}"}"
                weaponSwitchBtn.text = "SWAP GUN [${liveWeapon.rangeClass.badge}]"
                scopeBtn.text = "SCOPE [${liveWeapon.adsZoomLabel}]"
                fireBtn.alpha = if (isAlive && !matchOver) 1.0f else 0.30f

                val banner = if (matchOver) engine.winnerText else liveBannerMsg
                bannerText.text = banner
                bannerText.visibility = if (banner.isNotEmpty()) View.VISIBLE else View.GONE

                if (scoreboardUserToggled && snap != null && !matchOver) {
                    scoreboardTitle.text = "// LIVE ELIMINATION STATUS ($aliveCount/$totalCount ALIVE)"
                    scoreboardBody.text = buildCloudScoreboardText(snap)
                    rematchBtn.visibility = View.GONE
                    scoreboardPanel.visibility = View.VISIBLE
                } else if (matchOver && snap != null) {
                    scoreboardTitle.text = "// ${engine.winnerText}"
                    scoreboardBody.text = buildCloudScoreboardText(snap)
                    rematchBtn.visibility = if (canRematch) View.VISIBLE else View.GONE
                    scoreboardPanel.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun buildCloudScoreboardText(snap: CloudRoomSnapshot): String {
        return buildString {
            appendLine("AGENT        TEAM  STATUS   HP    KILLS  DMG")
            appendLine("----------------------------------------------")
            for (p in snap.players) {
                val n = p.name.take(11).padEnd(12)
                val tm = p.team.take(4).padEnd(5)
                val st = if (p.alive) "ALIVE   " else "OUT [X] "
                val hp = p.hp.toString().padEnd(5)
                val k = p.kills.toString().padEnd(6)
                appendLine("$n $tm $st $hp $k ${p.damageDealt}")
            }
        }
    }

    /**
     * SOLO WAVE CAMPAIGN, PRACTICE RANGE & OFFLINE ELIMINATION BOTS
     */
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
            when (combatEngine.firePlayerWeapon(camOrigin, forward, muzzlePos, right, up, adsEnabled)) {
                FireOutcome.MISS -> { audioSynth.playWeaponFire(combatEngine.weapon.id); vibrate(16L, 95) }
                FireOutcome.HIT -> { audioSynth.playWeaponFire(combatEngine.weapon.id); audioSynth.playHit(); vibrate(26L, 175) }
                FireOutcome.KILL -> { audioSynth.playWeaponFire(combatEngine.weapon.id); audioSynth.playExplosion(); vibrate(68L, 255) }
                FireOutcome.NO_AMMO -> audioSynth.playReload()
                FireOutcome.COOLDOWN -> Unit
            }
        }

        val lockedTarget = combatEngine.inspectAimTarget(camOrigin, forward)
        val skin = SkinRepository.getActive()
        val reticleHex = if (skin.overrideEnergyColor) skin.accentHex else combatEngine.weapon.accentHex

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
            skin = skin,
            adsFactor = adsSmoothFactor,
            swayX = gunSwayX,
            swayY = gunSwayY
        )

        hudUpdateTimer += dt
        if (hudUpdateTimer >= 0.04f) {
            hudUpdateTimer = 0f
            val markers = buildProjectedMarkers(combatEngine.units, camOrigin, right, up)
            val hud = combatEngine.snapshot(camOrigin, forward, lockedTarget)
            updateOfflineHudUi(hud, markers, reticleHex)
        }
    }

    private fun updateOfflineHudUi(hud: CombatHudState, markers: List<ProjectedTargetMarker>, reticleHex: String) {
        val acc = if (hud.shotsFired > 0) (hud.shotsHit * 100 / hud.shotsFired) else 100
        val tel = perfMonitor.currentTelemetry

        runOnUiThread {
            vfxOverlay.updateSoloMarkers(markers, hud.targetLocked)
            vfxOverlay.setWeaponVisualState(reticleHex, adsEnabled, combatEngine.recoilAmount)

            hudTopText.text = when (hud.mode) {
                GameMode.SOLO_WAVES -> "WAVE ${hud.wave} | SCR ${hud.score} | K:${hud.kills} | ACC $acc% | ${tel.fps}FPS"
                GameMode.PRACTICE_RANGE -> "PRACTICE | HITS:${hud.shotsHit} | STREAK:${hud.hitStreak} | ACC:$acc% | ${tel.fps}FPS"
                GameMode.SQUAD_TEAM_3V3 -> "3v3 ELIM | ENEMIES LEFT:${hud.activeEnemies} | K:${hud.kills} | ${tel.fps}FPS"
                GameMode.SQUAD_FFA -> "FFA ELIM | ENEMIES LEFT:${hud.activeEnemies} | K:${hud.kills} | ${tel.fps}FPS"
            }
            hudStatusText.text = if (hud.targetLocked) "TARGET LOCK: ${hud.lockedTargetName}" else "6DoF LOCKED | HOSTILES:${hud.activeEnemies} | EVO TIER ${hud.evoLevel}"
            hudStatusText.setTextColor(if (hud.targetLocked) CyberPalette.NEON_RED else CyberPalette.NEON_CYAN)
            killFeedText.text = hud.killFeed

            val hpColor = when { hud.playerHp <= 120 -> CyberPalette.NEON_RED; hud.playerHp <= 260 -> CyberPalette.NEON_GOLD; else -> CyberPalette.NEON_GREEN }
            hpBar.progress = hud.playerHp
            hpBar.progressTintList = ColorStateList.valueOf(hpColor)
            hpText.text = if (hud.playerHp <= 0) "ELIMINATED — 0 / 500 HP" else "HP: ${hud.playerHp} / ${hud.maxPlayerHp}"
            hpText.setTextColor(hpColor)

            ammoText.text = "${hud.weapon.name} | ${if (hud.isReloading) "RELOADING..." else "${hud.ammo}/${hud.maxAmmo}"}"
            weaponSwitchBtn.text = "SWAP GUN [${hud.weapon.rangeClass.badge}]"
            scopeBtn.text = "SCOPE [${hud.weapon.adsZoomLabel}]"
            fireBtn.alpha = if (hud.isGameOver) 0.30f else 1.0f
            radarView.updateBlips(hud.radarBlips)

            bannerText.text = hud.bannerText
            bannerText.visibility = if (hud.bannerText.isNotEmpty()) View.VISIBLE else View.GONE

            if (hud.isGameOver || scoreboardUserToggled) {
                scoreboardTitle.text = if (hud.isGameOver) "// ${hud.bannerText}" else "// SQUAD ELIMINATION STATUS"
                scoreboardBody.text = buildString {
                    appendLine("YOU (${combatEngine.config.playerName}) — HP:${hud.playerHp}  K:${hud.kills}  SCR:${hud.score}  ACC:$acc%")
                    appendLine("----------------------------------------------")
                    for (u in combatEngine.units) {
                        val st = if (u.isAlive) "ALIVE" else "OUT  "
                        appendLine("${u.callsign.padEnd(13)} [$st]  HP:${u.hp}/${u.maxHp}  K:${u.kills}")
                    }
                }
                rematchBtn.visibility = if (hud.isGameOver) View.VISIBLE else View.GONE
                scoreboardPanel.visibility = View.VISIBLE
            }
        }
    }

    private fun projectWorldPointToNorm(worldPos: Vec3): Pair<Float, Float> {
        tmpWorldPt[0] = worldPos.x; tmpWorldPt[1] = worldPos.y; tmpWorldPt[2] = worldPos.z; tmpWorldPt[3] = 1f
        Matrix.multiplyMV(tmpClipPt, 0, vpMatrix, 0, tmpWorldPt, 0)
        val w = tmpClipPt[3]
        if (w <= 0.05f) return 0.5f to 0.5f
        val nx = ((tmpClipPt[0] / w) * 0.5f + 0.5f).coerceIn(0.1f, 0.9f)
        val ny = (1f - ((tmpClipPt[1] / w) * 0.5f + 0.5f)).coerceIn(0.1f, 0.9f)
        return nx to ny
    }

    private fun buildProjectedMarkers(
        units: List<CombatUnit>,
        camOrigin: Vec3,
        right: Vec3,
        up: Vec3
    ): List<ProjectedTargetMarker> {
        val out = ArrayList<ProjectedTargetMarker>(units.size)
        for (u in units) {
            if (!u.isAlive) continue
            val delta = u.pos - camOrigin
            val dist = delta.length().coerceAtLeast(0.2f)

            tmpWorldPt[0] = u.pos.x; tmpWorldPt[1] = u.pos.y; tmpWorldPt[2] = u.pos.z; tmpWorldPt[3] = 1f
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
                    callsign = u.callsign, hp = u.hp, maxHp = u.maxHp, distMeters = dist,
                    screenX = sx, screenY = sy, boxRadiusPx = boxPx, onScreen = onScreen,
                    offScreenAngleRad = offAngle, isAlly = u.isAlly,
                    isBoss = u.archetype == EnemyArchetype.BOSS_DREADNOUGHT
                )
            )
        }
        return out
    }

    private fun saveProgressionOnce() {
        if (progressionSaved) return
        if (isLiveMultiplayer) {
            val eng = cloudEngine ?: return
            val me = eng.getLocalPlayer()
            val k = me?.kills ?: 0
            val dmg = me?.damageDealt ?: 0
            if (k == 0 && liveShotsFired == 0) return
            progressionSaved = true
            val summary = PlayerProfileStore.recordMatchResult(
                context = this,
                modeLabel = "4G/5G ${eng.matchMode.label}",
                weaponName = liveWeapon.name,
                kills = k,
                score = k * 250 + dmg / 2,
                wave = eng.roundNumber,
                shotsFired = liveShotsFired,
                shotsHit = liveShotsHit,
                isMultiplayer = true,
                bossKillsInMatch = 0,
                resultSummary = eng.winnerText.ifBlank { "K:$k" }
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
                        ArCoreApk.InstallStatus.INSTALL_REQUESTED -> { userRequestedInstall = false; return }
                        ArCoreApk.InstallStatus.INSTALLED -> Unit
                    }
                    val session = Session(this)
                    depthSupportedOnDevice = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                    val config = Config(session).apply {
                        focusMode = Config.FocusMode.AUTO
                        updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                        lightEstimationMode = Config.LightEstimationMode.AMBIENT_INTENSITY
                        if (!isLiveMultiplayer && depthSupportedOnDevice && GameSettingsStore.depthOcclusionEnabled) {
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
        visionTracker?.release()
        audioSynth.release()
        synchronized(sessionLock) { arSession?.close(); arSession = null }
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
        val cx = width / 2f; val cy = height / 2f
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
