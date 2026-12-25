package com.realitywar.ar.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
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
    private lateinit var leftHpGauge: VerticalTacticalBarView
    private lateinit var rightAmmoGauge: VerticalTacticalBarView
    private lateinit var topTimerText: TextView
    private lateinit var topSubStatusText: TextView
    private lateinit var killFeedText: TextView
    private lateinit var bannerText: TextView
    private lateinit var weaponSwapBtn: TextView
    private lateinit var aimCircleBtn: TextView
    private lateinit var reloadCircleBtn: TextView
    private lateinit var fireCircleBtn: TextView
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
            liveBannerMsg = "BATTLE LIVE — 500 HP (NO RESPAWN)"
            liveBannerTimer = 2.6f
        }

        combatEngine.onPlayerDamaged = { pan ->
            audioSynth.playDamage(pan)
            vibrate(55L, 215)
            runOnUiThread { vfxOverlay.triggerIncomingDamageFlash() }
        }
        combatEngine.onEvoUpgrade = {
            audioSynth.playEvoLevelUp()
            vibrate(85L, 255)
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

        // 1. Live ARCore Camera + Light Wars 3D Tactical Rifle & Holo Sight Surface
        glSurfaceView = GLSurfaceView(this).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(this@ArCombatActivity)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        root.addView(glSurfaceView)

        // 2. Clean 60 FPS Combat VFX & Real-Human Tracking Overlay
        vfxOverlay = CombatVfxOverlayView(this)
        root.addView(vfxOverlay)

        // 3. LIGHT WARS AR STYLE TOP-LEFT COMPACT PILL (EXIT + TIMER + ALIVE)
        val topLeftBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 16, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#66040A12"))
                setStroke(2, Color.parseColor("#55FFFFFF"))
                cornerRadius = 40f
            }
        }
        val exitPill = TextView(this).apply {
            text = "✕"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#99EF4444"))
            }
            layoutParams = LinearLayout.LayoutParams(54, 54).apply { rightMargin = 12 }
            setOnClickListener {
                saveProgressionOnce()
                if (isLiveMultiplayer) OnlineSquadSession.clear()
                finish()
            }
        }
        topTimerText = TextView(this).apply {
            text = "05:00  |  ALIVE"
            textSize = 13f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        topLeftBar.addView(exitPill)
        topLeftBar.addView(topTimerText)
        root.addView(
            topLeftBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                leftMargin = 22
                topMargin = 14
            }
        )

        // 4. Compact Top-Center Killfeed & Lock Status (Transparent — ZERO screen clutter!)
        val topCenterCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        topSubStatusText = TextView(this).apply {
            text = if (isLiveMultiplayer) "REAL-HUMAN VISION READY" else "AR 6DoF ACTIVE"
            textSize = 11f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#E2E8F0"))
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
        }
        killFeedText = TextView(this).apply {
            text = ""
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(CyberPalette.NEON_GOLD)
            setShadowLayer(5f, 0f, 0f, Color.BLACK)
        }
        topCenterCol.addView(topSubStatusText)
        topCenterCol.addView(killFeedText)
        root.addView(
            topCenterCol,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = 16 }
        )

        // 5. Top-Right Compact Action Pill (SCORES / RE-DEPLOY + Optional Solo Radar)
        val topRightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        val topRightBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val scoresBtn = makeTranslucentPill("SCORES") {
            scoreboardUserToggled = !scoreboardUserToggled
            scoreboardPanel.visibility = if (scoreboardUserToggled) View.VISIBLE else View.GONE
        }
        val redeployBtn = makeTranslucentPill("RESTART") {
            progressionSaved = false
            scoreboardUserToggled = false
            scoreboardPanel.visibility = View.GONE
            resetQueued.set(true)
        }
        if (isLiveMultiplayer || mode == GameMode.SQUAD_TEAM_3V3 || mode == GameMode.SQUAD_FFA) {
            topRightBtns.addView(scoresBtn)
        } else {
            topRightBtns.addView(redeployBtn)
        }
        radarView = TacticalRadarView(this).apply {
            visibility = if (isLiveMultiplayer) View.GONE else View.VISIBLE
        }
        topRightCol.addView(topRightBtns)
        topRightCol.addView(radarView, LinearLayout.LayoutParams(150, 150).apply { topMargin = 8 })
        root.addView(
            topRightCol,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = 14
                rightMargin = 22
            }
        )

        // 6. LIGHT WARS AR LEFT VERTICAL 500 HP GAUGE BAR
        leftHpGauge = VerticalTacticalBarView(this, isHealthBar = true)
        root.addView(
            leftHpGauge,
            FrameLayout.LayoutParams(68, 250, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                leftMargin = 20
            }
        )

        // 7. LIGHT WARS AR RIGHT VERTICAL AMMO GAUGE BAR
        rightAmmoGauge = VerticalTacticalBarView(this, isHealthBar = false)
        root.addView(
            rightAmmoGauge,
            FrameLayout.LayoutParams(68, 250, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                rightMargin = 20
            }
        )

        // 8. Center Compact Event Banner
        bannerText = TextView(this).apply {
            textSize = 13.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(24, 10, 24, 10)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#AA040C16"))
                setStroke(2, CyberPalette.NEON_GREEN)
                cornerRadius = 18f
            }
            visibility = View.GONE
        }
        root.addView(
            bannerText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            ).apply { topMargin = 72 }
        )

        // 9. LIGHT WARS AR BOTTOM-LEFT: CIRCULAR "AIM" (3D HOLO OPTIC ADS) + QUICK GUN SWAP
        val bottomLeftRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        aimCircleBtn = makeCircularControl("AIM", 142, "#5506101C", "#CCFFFFFF") {
            adsEnabled = !adsEnabled
            updateAimButtonVisual()
            vibrate(14L, 95)
        }
        weaponSwapBtn = makeTranslucentPill("SWAP GUN") {
            switchWeaponQueued.set(true)
        }
        bottomLeftRow.addView(aimCircleBtn, LinearLayout.LayoutParams(142, 142).apply { rightMargin = 14 })
        bottomLeftRow.addView(weaponSwapBtn)
        root.addView(
            bottomLeftRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply {
                leftMargin = 24
                bottomMargin = 18
            }
        )

        // 10. LIGHT WARS AR BOTTOM-RIGHT: CIRCULAR "RELOAD" + CIRCULAR "FIRE" (NO GRENADE!)
        val bottomRightRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        reloadCircleBtn = makeCircularControl("↻", 104, "#5506101C", "#AA00F0FF") {
            reloadQueued.set(true)
        }
        reloadCircleBtn.textSize = 24f

        fireCircleBtn = TextView(this).apply {
            text = "FIRE"
            textSize = 18f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#880B1624"))
                setStroke(5, Color.parseColor("#EEFFFFFF"))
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
        bottomRightRow.addView(reloadCircleBtn, LinearLayout.LayoutParams(104, 104).apply { rightMargin = 16 })
        bottomRightRow.addView(fireCircleBtn, LinearLayout.LayoutParams(168, 168))
        root.addView(
            bottomRightRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                rightMargin = 24
                bottomMargin = 18
            }
        )

        // 11. Live Elimination Scoreboard & 1-Tap REMATCH Modal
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
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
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
            // IMMEDIATELY close scoreboard & clear old killfeed on rematch!
            progressionSaved = false
            lastKillFeedMsg = ""
            killFeedText.text = ""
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

        setContentView(root)
    }

    private fun updateAimButtonVisual() {
        aimCircleBtn.setTextColor(if (adsEnabled) Color.parseColor("#02080E") else Color.WHITE)
        aimCircleBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (adsEnabled) Color.parseColor("#DD00F0FF") else Color.parseColor("#5506101C"))
            setStroke(4, if (adsEnabled) Color.WHITE else Color.parseColor("#CCFFFFFF"))
        }
    }

    private fun makeCircularControl(label: String, sizePx: Int, fillHex: String, strokeHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(fillHex))
                setStroke(4, Color.parseColor(strokeHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeTranslucentPill(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(20, 12, 20, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#66040A12"))
                setStroke(2, Color.parseColor("#88FFFFFF"))
                cornerRadius = 32f
            }
            setOnClickListener { onClick() }
        }
    }

    // =========================================================================
    // 4G/5G CLOUD MULTIPLAYER CALLBACKS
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
            if (event.eliminated) {
                audioSynth.playExplosion(0f)
                vibrate(80L, 255)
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
                "ELIMINATED BY ${event.attackerName} (OUT)"
            } else {
                "HIT BY ${event.attackerName} (-${event.damage})"
            }
            liveBannerTimer = if (event.eliminated) 8.0f else 1.4f
            runOnUiThread { vfxOverlay.triggerIncomingDamageFlash() }
        }
    }

    override fun onKillFeed(message: String) {
        lastKillFeedMsg = message
    }

    override fun onMatchStarted(mode: MatchMode) {
        progressionSaved = false
        lastDamageSeq = 0L
        lastKillFeedMsg = ""
        liveAmmo = liveWeapon.magSize
        liveReloading = false
        liveBannerMsg = "NEW ROUND — 500 HP (NO RESPAWN)"
        liveBannerTimer = 2.2f
        runOnUiThread {
            killFeedText.text = ""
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
    // GL RENDER LOOP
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

        val targetAds = if (adsEnabled) 1f else 0f
        adsSmoothFactor += (targetAds - adsSmoothFactor) * (dt * 14f).coerceIn(0f, 1f)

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

                val prevFwd = prevCamForward
                if (prevFwd != null) {
                    val dFwd = rawForward - prevFwd
                    gunSwayX = gunSwayX * 0.80f - dFwd.dot(right) * 0.42f
                    gunSwayY = gunSwayY * 0.80f - dFwd.dot(up) * 0.42f
                }
                prevCamForward = rawForward

                if (isLiveMultiplayer) {
                    stepLiveHumanVisionCombat(dt)
                    return
                }

                if (camera.trackingState != TrackingState.TRACKING) {
                    hudUpdateTimer += dt
                    if (hudUpdateTimer >= 0.15f) {
                        hudUpdateTimer = 0f
                        runOnUiThread {
                            topSubStatusText.text = "MOVE PHONE SLOWLY TO LOCK AR ROOM"
                            vfxOverlay.updateSoloMarkers(emptyList(), false)
                        }
                    }
                    return
                }

                val effProfile = perfMonitor.currentTelemetry.effectiveProfile
                val allowDepth = depthSupportedOnDevice && GameSettingsStore.depthOcclusionEnabled && effProfile != GraphicsProfile.LOW
                depthOcclusion.update(frame, allowDepth, if (effProfile == GraphicsProfile.HIGH) 1 else 2)

                val (camOrigin, forward) = sensorFusion.smoothPose(rawOrigin, rawForward)
                val muzzlePos = camOrigin + right * 0.14f - up * 0.10f + forward * 0.55f
                stepOfflineCombatFrame(dt, camOrigin, forward, right, up, muzzlePos)
            } catch (_: Throwable) { }
        }
    }

    private fun stepLiveHumanVisionCombat(dt: Float) {
        val engine = cloudEngine ?: return
        val tracker = visionTracker

        if (switchWeaponQueued.compareAndSet(true, false)) {
            liveWeapon = WeaponRepository.cycleNext()
            liveAmmo = liveWeapon.magSize
            liveReloading = false
            audioSynth.playReload()
            liveBannerMsg = "${liveWeapon.name} [${liveWeapon.rangeClass.badge}]"
            liveBannerTimer = 1.5f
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

        val aliveEnemies = engine.getAliveEnemies()
        val aliveTeammates = engine.getAliveTeammates()
        val humans = tracker?.getPredictedHumans(aliveEnemies, aliveTeammates) ?: emptyList()
        val aimAssist = if (adsEnabled) 0.028f else 0.020f
        val aimLock = tracker?.evaluateCrosshairTarget(humans, 0.5f, 0.5f, aimAssist)

        val skin = SkinRepository.getActive()
        val laserHex = if (skin.overrideEnergyColor) skin.accentHex else liveWeapon.accentHex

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
                val recoilMult = if (adsEnabled) 0.48f else 1.0f
                liveRecoil = (liveRecoil + liveWeapon.recoilKick * 8f * recoilMult).coerceAtMost(1.0f)
                liveMuzzleTimer = 0.06f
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

        // Draw Light Wars AR 3D Tactical Rifle (smoothly centers 3D Holo Optic in ADS!)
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

        runOnUiThread {
            vfxOverlay.updateLiveHumans(humans, aimLock?.zone)
            vfxOverlay.setWeaponVisualState(laserHex, adsSmoothFactor, liveRecoil, liveAmmo, liveWeapon.magSize, liveReloading)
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
            val canRematch = engine.isHost

            runOnUiThread {
                topTimerText.text = if (engine.matchMode == MatchMode.TEAM_3V3) {
                    val bAlive = snap?.players?.count { it.team == "BLUE" && it.alive } ?: 0
                    val rAlive = snap?.players?.count { it.team == "RED" && it.alive } ?: 0
                    "%02d:%02d  |  B:$bAlive - R:$rAlive  |  ${engine.pingMs}ms".format(m, s)
                } else {
                    "%02d:%02d  |  ALIVE $aliveCount/$totalCount  |  ${engine.pingMs}ms".format(m, s)
                }

                topSubStatusText.text = when {
                    !isAlive -> "ELIMINATED (NO RESPAWN) — SPECTATING"
                    aimLock != null -> "LOCKED [${aimLock.zone}] ${aimLock.human.matchedCallsign}"
                    tracker?.isReady != true -> "STARTING LIVE VISION AI..."
                    else -> "ROOM ${engine.roomCode}  |  K:$myKills  |  ${tel.fps} FPS"
                }
                topSubStatusText.setTextColor(
                    when {
                        !isAlive -> CyberPalette.NEON_RED
                        aimLock != null -> CyberPalette.NEON_GOLD
                        else -> Color.parseColor("#E2E8F0")
                    }
                )

                killFeedText.text = lastKillFeedMsg
                leftHpGauge.updateValue(myHp, 500, if (isAlive) "$myHp" else "OUT")
                rightAmmoGauge.updateValue(liveAmmo, liveWeapon.magSize, "$liveAmmo/${liveWeapon.magSize}")
                weaponSwapBtn.text = liveWeapon.name.substringBefore(" ")
                fireCircleBtn.alpha = if (isAlive && !matchOver) 1.0f else 0.25f

                // Glow red ring on FIRE when locked onto a real friend!
                fireCircleBtn.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (aimLock != null) Color.parseColor("#AAFF1E42") else Color.parseColor("#880B1624"))
                    setStroke(5, if (aimLock != null) CyberPalette.NEON_GOLD else Color.parseColor("#EEFFFFFF"))
                }

                val banner = if (matchOver) engine.winnerText else liveBannerMsg
                bannerText.text = banner
                bannerText.visibility = if (banner.isNotEmpty()) View.VISIBLE else View.GONE

                if (scoreboardUserToggled && snap != null && !matchOver) {
                    scoreboardTitle.text = "// LIVE ELIMINATION ($aliveCount/$totalCount ALIVE)"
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
            vfxOverlay.setWeaponVisualState(reticleHex, adsSmoothFactor, combatEngine.recoilAmount, hud.ammo, hud.maxAmmo, hud.isReloading)

            topTimerText.text = when (hud.mode) {
                GameMode.SOLO_WAVES -> "WAVE ${hud.wave}  |  K:${hud.kills}  |  SCR ${hud.score}"
                GameMode.PRACTICE_RANGE -> "PRACTICE  |  STREAK ${hud.hitStreak}  |  ACC $acc%"
                GameMode.SQUAD_TEAM_3V3 -> "3v3 ELIM  |  LEFT:${hud.activeEnemies}  |  K:${hud.kills}"
                GameMode.SQUAD_FFA -> "FFA ELIM  |  LEFT:${hud.activeEnemies}  |  K:${hud.kills}"
            }
            topSubStatusText.text = if (hud.targetLocked) "LOCKED: ${hud.lockedTargetName}" else "HOSTILES: ${hud.activeEnemies}  |  ${tel.fps} FPS"
            topSubStatusText.setTextColor(if (hud.targetLocked) CyberPalette.NEON_GOLD else Color.parseColor("#E2E8F0"))

            killFeedText.text = hud.killFeed
            leftHpGauge.updateValue(hud.playerHp, hud.maxPlayerHp, "${hud.playerHp}")
            rightAmmoGauge.updateValue(hud.ammo, hud.maxAmmo, "${hud.ammo}/${hud.maxAmmo}")
            weaponSwapBtn.text = hud.weapon.name.substringBefore(" ")
            fireCircleBtn.alpha = if (hud.isGameOver) 0.25f else 1.0f
            radarView.updateBlips(hud.radarBlips)

            bannerText.text = hud.bannerText
            bannerText.visibility = if (hud.bannerText.isNotEmpty()) View.VISIBLE else View.GONE

            if (hud.isGameOver || scoreboardUserToggled) {
                scoreboardTitle.text = if (hud.isGameOver) "// ${hud.bannerText}" else "// SQUAD STATUS"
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

    private fun buildProjectedMarkers(units: List<CombatUnit>, camOrigin: Vec3, right: Vec3, up: Vec3): List<ProjectedTargetMarker> {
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
            val offAngle = atan2((-delta.dot(up)).toDouble(), delta.dot(right).toDouble()).toFloat()
            out.add(ProjectedTargetMarker(u.callsign, u.hp, u.maxHp, dist, sx, sy, boxPx, onScreen, offAngle, u.isAlly, u.archetype == EnemyArchetype.BOSS_DREADNOUGHT))
        }
        return out
    }

    private fun saveProgressionOnce() {
        if (progressionSaved) return
        if (isLiveMultiplayer) {
            val eng = cloudEngine ?: return
            val me = eng.getLocalPlayer()
            val k = me?.kills ?: 0; val dmg = me?.damageDealt ?: 0
            if (k == 0 && liveShotsFired == 0) return
            progressionSaved = true
            val summary = PlayerProfileStore.recordMatchResult(
                this, "4G/5G ${eng.matchMode.label}", liveWeapon.name, k, k * 250 + dmg / 2,
                eng.roundNumber, liveShotsFired, liveShotsHit, true, 0, eng.winnerText.ifBlank { "K:$k" }
            )
            announceRewards(summary)
        } else {
            if (combatEngine.kills == 0 && combatEngine.shotsFired == 0) return
            progressionSaved = true
            val isMp = combatEngine.config.mode == GameMode.SQUAD_FFA || combatEngine.config.mode == GameMode.SQUAD_TEAM_3V3
            val summary = PlayerProfileStore.recordMatchResult(
                this, combatEngine.config.mode.label, combatEngine.weapon.name, combatEngine.kills,
                combatEngine.score, combatEngine.wave, combatEngine.shotsFired, combatEngine.shotsHit,
                isMp, combatEngine.bossKills, "W${combatEngine.wave}"
            )
            announceRewards(summary)
        }
    }

    private fun announceRewards(r: com.realitywar.ar.data.MatchRewardSummary) {
        val msg = buildString {
            append("+${r.xpEarned} XP!")
            if (r.leveledUp) append(" LVL ${r.newLevel}!")
            if (r.newlyUnlockedAchievements.isNotEmpty()) append(" ${r.newlyUnlockedAchievements.first()}")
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

/**
 * Light Wars AR style Vertical Side Gauge Bar (Left = 500 HP, Right = Magazine Ammo).
 */
class VerticalTacticalBarView(
    context: Context,
    private val isHealthBar: Boolean
) : View(context) {
    private var currentVal = if (isHealthBar) 500 else 30
    private var maxVal = if (isHealthBar) 500 else 30
    private var topText = if (isHealthBar) "500" else "30/30"

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66040A12")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AAFFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 21f
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }

    fun updateValue(v: Int, max: Int, label: String) {
        if (currentVal != v || maxVal != max || topText != label) {
            currentVal = v.coerceAtLeast(0)
            maxVal = max.coerceAtLeast(1)
            topText = label
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Value label cleanly above bar
        canvas.drawText(topText, w * 0.5f, 24f, textPaint)

        val barW = 16f
        val left = (w - barW) * 0.5f
        val top = 36f
        val bottom = h - 10f
        val barH = (bottom - top).coerceAtLeast(10f)
        val ratio = (currentVal.toFloat() / maxVal).coerceIn(0f, 1f)

        val trackRect = RectF(left, top, left + barW, bottom)
        canvas.drawRoundRect(trackRect, 8f, 8f, trackPaint)

        fillPaint.color = if (isHealthBar) {
            when {
                ratio > 0.5f -> Color.parseColor("#00FF88")
                ratio > 0.25f -> Color.parseColor("#FACC15")
                else -> Color.parseColor("#FF2A4B")
            }
        } else {
            if (ratio <= 0.25f) Color.parseColor("#FF2A4B") else Color.parseColor("#FFFFFF")
        }

        val fillTop = bottom - barH * ratio
        val fillRect = RectF(left + 2f, fillTop, left + barW - 2f, bottom - 2f)
        canvas.drawRoundRect(fillRect, 6f, 6f, fillPaint)
        canvas.drawRoundRect(trackRect, 8f, 8f, borderPaint)
    }
}

class TacticalRadarView(context: Context) : View(context) {
    private var blips: List<RadarBlip> = emptyList()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8802080E"); style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#AA00FF88"); style = Paint.Style.STROKE; strokeWidth = 2.2f }
    private val fovPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5500F0FF"); style = Paint.Style.STROKE; strokeWidth = 1.8f }
    private val blipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun updateBlips(newBlips: List<RadarBlip>) {
        blips = newBlips
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f; val cy = height / 2f
        val r = (minOf(width, height) / 2f) - 5f

        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)
        canvas.drawCircle(cx, cy, r * 0.5f, fovPaint)
        canvas.drawLine(cx, cy, cx - r * 0.65f, cy - r * 0.72f, fovPaint)
        canvas.drawLine(cx, cy, cx + r * 0.65f, cy - r * 0.72f, fovPaint)

        blipPaint.color = CyberPalette.NEON_GREEN
        canvas.drawCircle(cx, cy, 4.5f, blipPaint)

        val rangeMeters = 9f
        for (b in blips) {
            var nx = (b.localRight / rangeMeters) * (r - 8f)
            var ny = -(b.localForward / rangeMeters) * (r - 8f)
            val distPx = sqrt(nx * nx + ny * ny)
            val maxPx = r - 8f
            if (distPx > maxPx && distPx > 1e-4f) {
                nx = nx / distPx * maxPx
                ny = ny / distPx * maxPx
            }
            blipPaint.color = when (b.type) {
                BlipType.ALLY -> CyberPalette.NEON_CYAN
                BlipType.BOSS -> CyberPalette.NEON_GOLD
                BlipType.ENEMY -> CyberPalette.NEON_RED
            }
            canvas.drawCircle(cx + nx, cy + ny, if (b.type == BlipType.BOSS) 7.5f else 5.5f, blipPaint)
        }
    }
}
