package com.realitywar.ar.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.MatchMode
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.data.PlayerProfileStore
import com.realitywar.ar.net.CloudDamageEvent
import com.realitywar.ar.net.CloudMatchEngine
import com.realitywar.ar.net.CloudMatchListener
import com.realitywar.ar.net.CloudRoomSnapshot
import com.realitywar.ar.net.OnlineSquadSession
import com.realitywar.ar.net.ShirtColorTag
import com.realitywar.ar.ui.cyber.CyberMatrixBackgroundView
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.ui.cyber.CyberPanelDrawable
import com.realitywar.ar.ui.cyber.CyberWidgets

class SquadLobbyActivity : AppCompatActivity(), CloudMatchListener {

    private var selectedMode = MatchMode.TEAM_3V3
    private var selectedTeam = "BLUE"
    private var selectedShirt = ShirtColorTag.AUTO
    private var activeTab = "CREATE"
    private var launchedArena = false

    private lateinit var tabCreateBtn: TextView
    private lateinit var tabJoinBtn: TextView
    private lateinit var createPane: LinearLayout
    private lateinit var joinPane: LinearLayout

    private lateinit var modeTeamBtn: TextView
    private lateinit var modeFfaBtn: TextView
    private lateinit var teamBlueBtn: TextView
    private lateinit var teamRedBtn: TextView
    private lateinit var shirtCycleBtn: TextView

    private lateinit var bigCodeCard: LinearLayout
    private lateinit var bigCodeText: TextView
    private lateinit var joinCodeInput: EditText

    private lateinit var statusLine: TextView
    private lateinit var rosterText: TextView
    private lateinit var startMatchBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val rootFrame = FrameLayout(this)
        rootFrame.addView(CyberMatrixBackgroundView(this))

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 12, 26, 12)
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 8, 16, 8)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_GREEN, 14f, 2f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 }
        }
        topBar.addView(TextView(this).apply {
            text = "4G/5G ONLINE SQUAD  //  NO HOTSPOT  //  500 HP ELIMINATION"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GREEN)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(
            CyberWidgets.createChipButton(this, "ARMORY", CyberPalette.NEON_GOLD) {
                startActivity(Intent(this, LoadoutActivity::class.java))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 8 }
        )
        topBar.addView(
            CyberWidgets.createChipButton(this, "BACK", CyberPalette.NEON_RED) {
                OnlineSquadSession.clear()
                finish()
            }
        )
        mainCol.addView(topBar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // === LEFT PANEL: CREATE OR JOIN 4G/5G ROOM ===
        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_CYAN, 20f, 2.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply {
                rightMargin = 14
            }
        }
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
        }

        // Tabs: CREATE ROOM vs JOIN ROOM
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
        }
        tabCreateBtn = CyberWidgets.createChipButton(this, "1. CREATE 4G/5G ROOM", CyberPalette.NEON_GREEN, true) {
            activeTab = "CREATE"; refreshUi()
        }
        tabJoinBtn = CyberWidgets.createChipButton(this, "2. JOIN BY CODE", CyberPalette.NEON_CYAN, false) {
            activeTab = "JOIN"; refreshUi()
        }
        tabRow.addView(tabCreateBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        tabRow.addView(tabJoinBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        leftCol.addView(tabRow)

        // Shirt Color Tag (Helps live camera vision match multiple friends accurately!)
        shirtCycleBtn = CyberWidgets.createChipButton(this, "MY SHIRT TAG: ANY SHIRT (TAP TO SET)", CyberPalette.NEON_GOLD) {
            val vals = ShirtColorTag.values()
            selectedShirt = vals[(selectedShirt.ordinal + 1) % vals.size]
            syncLocalProfileToRoom()
            refreshUi()
        }
        leftCol.addView(shirtCycleBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 })

        // --- CREATE ROOM PANE ---
        createPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
        }
        modeTeamBtn = CyberWidgets.createChipButton(this, "TEAM BATTLE (3v3)", CyberPalette.NEON_CYAN, true) {
            selectedMode = MatchMode.TEAM_3V3; refreshUi()
        }
        modeFfaBtn = CyberWidgets.createChipButton(this, "FREE FOR ALL (INDIVIDUAL)", CyberPalette.NEON_CYAN, false) {
            selectedMode = MatchMode.FFA; refreshUi()
        }
        modeRow.addView(modeTeamBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        modeRow.addView(modeFfaBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        createPane.addView(modeRow)

        val createNowBtn = CyberWidgets.createChipButton(this, "CREATE ONLINE ROOM (NO HOTSPOT!)", CyberPalette.NEON_GREEN, true) {
            startCloudHostRoom()
        }
        createPane.addView(createNowBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 })

        // Giant Shareable 5-Digit Room Code Card
        bigCodeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(14, 12, 14, 12)
            background = CyberPanelDrawable(Color.parseColor("#CC042014"), CyberPalette.NEON_GREEN, 14f, 2.5f)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        bigCodeCard.addView(TextView(this).apply {
            text = "SHARE THIS 4G/5G ROOM CODE WITH FRIENDS:"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
        })
        bigCodeText = TextView(this).apply {
            text = "-----"
            textSize = 32f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GOLD)
            letterSpacing = 0.28f
            setPadding(0, 4, 0, 8)
        }
        val shareRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        shareRow.addView(CyberWidgets.createChipButton(this, "COPY CODE", CyberPalette.NEON_CYAN) {
            val code = OnlineSquadSession.engine?.roomCode ?: return@createChipButton
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("RealityWarCode", code))
            Toast.makeText(this, "Room Code $code copied!", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        shareRow.addView(CyberWidgets.createChipButton(this, "SHARE WHATSAPP", CyberPalette.NEON_GREEN) {
            val code = OnlineSquadSession.engine?.roomCode ?: return@createChipButton
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Join my Reality War AR Live Battle!\nMode: ${selectedMode.label}\nRoom Code: $code\n(Works directly on 4G/5G — No Hotspot needed!)"
                )
            }
            startActivity(Intent.createChooser(shareIntent, "Share Room Code"))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bigCodeCard.addView(bigCodeText)
        bigCodeCard.addView(shareRow)
        createPane.addView(bigCodeCard)
        leftCol.addView(createPane)

        // --- JOIN ROOM PANE ---
        joinPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        joinPane.addView(TextView(this).apply {
            text = "ENTER HOST'S 5-DIGIT ROOM CODE (WORKS ON 4G/5G):"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_CYAN)
            setPadding(0, 0, 0, 8)
        })
        val joinRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
        }
        joinCodeInput = EditText(this).apply {
            hint = "e.g. 48291"
            textSize = 22f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GOLD)
            setHintTextColor(CyberPalette.TEXT_MUTED)
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setPadding(12, 12, 12, 12)
            background = CyberPanelDrawable(Color.parseColor("#CC04101C"), CyberPalette.NEON_GOLD, 12f, 2f, false)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f).apply { rightMargin = 8 }
        }
        joinRow.addView(joinCodeInput)
        joinRow.addView(CyberWidgets.createChipButton(this, "JOIN ONLINE", CyberPalette.NEON_GREEN, true) {
            joinCloudRoom(joinCodeInput.text.toString())
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f))
        joinPane.addView(joinRow)
        joinPane.addView(TextView(this).apply {
            text = "• No Hotspot required — works on Jio/Airtel/Vi 4G/5G & Wi-Fi\n• Real-Human Live Vision Tracking (No fake robots on friends!)\n• 500 HP, 1 Life — Strict No-Respawn Elimination!"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_DIM)
        })
        leftCol.addView(joinPane)

        // Offline Elimination Bots quick fallback
        val botsBtn = CyberWidgets.createChipButton(this, "PLAY OFFLINE ELIMINATION BOTS (6P)", CyberPalette.TEXT_DIM) {
            OnlineSquadSession.clear()
            val p = PlayerProfileStore.loadProfile(this)
            val gm = if (selectedMode == MatchMode.TEAM_3V3) GameMode.SQUAD_TEAM_3V3 else GameMode.SQUAD_FFA
            startActivity(Intent(this, ArCombatActivity::class.java).apply {
                putExtra("IS_LIVE_MULTIPLAYER", false)
                putExtra("GAME_MODE", gm.name)
                putExtra("PLAYER_NAME", p.callsign)
                putExtra("PLAYER_TEAM", if (selectedTeam == "RED") TeamSide.RED.name else TeamSide.BLUE.name)
                putExtra("TOTAL_PLAYERS", 6)
                putExtra("ROOM_CODE", "BOTS")
            })
        }
        leftCol.addView(botsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 12 })
        leftScroll.addView(leftCol)

        // === RIGHT PANEL: LIVE SQUAD ROSTER + TEAM SELECT + DEPLOY ===
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_GREEN, 20f, 2.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.98f)
        }

        statusLine = TextView(this).apply {
            text = "4G/5G CLOUD READY // CREATE OR JOIN ROOM"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
            setPadding(0, 0, 0, 8)
        }

        val teamRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        teamBlueBtn = CyberWidgets.createChipButton(this, "ALPHA BLUE", CyberPalette.NEON_CYAN, true) {
            selectedTeam = "BLUE"
            syncLocalProfileToRoom()
            refreshUi()
        }
        teamRedBtn = CyberWidgets.createChipButton(this, "OMEGA RED", CyberPalette.NEON_RED, false) {
            selectedTeam = "RED"
            syncLocalProfileToRoom()
            refreshUi()
        }
        teamRow.addView(teamBlueBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        teamRow.addView(teamRedBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val rosterScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        rosterText = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_PRIMARY)
            text = "// LIVE REAL-HUMAN AR COMBAT\n\n" +
                "1. Host taps CREATE ONLINE ROOM (uses 4G/5G)\n" +
                "2. Share 5-digit Room Code on WhatsApp\n" +
                "3. Friends tap JOIN BY CODE -> Ready!\n" +
                "4. Point camera at live friends & fire!\n" +
                "   • 500 HP • 1 LIFE • NO RESPAWN!"
        }
        rosterScroll.addView(rosterText)

        startMatchBtn = CyberWidgets.createChipButton(this, "CREATE OR JOIN A ROOM FIRST", CyberPalette.TEXT_MUTED) {
            val eng = OnlineSquadSession.engine ?: return@createChipButton
            if (eng.isHost) eng.startMatchAsHost()
        }
        startMatchBtn.isEnabled = false

        rightCol.addView(statusLine)
        rightCol.addView(teamRow)
        rightCol.addView(rosterScroll)
        rightCol.addView(startMatchBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 })

        body.addView(leftScroll)
        body.addView(rightCol)
        mainCol.addView(body)
        rootFrame.addView(mainCol)
        setContentView(rootFrame)

        refreshUi()
    }

    private fun startCloudHostRoom() {
        OnlineSquadSession.clear()
        val profile = PlayerProfileStore.loadProfile(this)
        val engine = CloudMatchEngine(
            localName = profile.callsign,
            localWeaponId = WeaponRepository.selectedWeaponId,
            localTeam = selectedTeam,
            localShirtColor = selectedShirt
        )
        engine.listener = this
        OnlineSquadSession.engine = engine
        engine.createOnlineRoom(selectedMode)

        bigCodeText.text = engine.roomCode
        bigCodeCard.visibility = View.VISIBLE
        statusLine.text = "OPENING 4G/5G CLOUD ROOM [${engine.roomCode}]..."
        statusLine.setTextColor(CyberPalette.NEON_GOLD)
    }

    private fun joinCloudRoom(rawCode: String) {
        val code = rawCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (code.length < 4) {
            Toast.makeText(this, "Enter Host's 5-digit Room Code!", Toast.LENGTH_SHORT).show()
            return
        }
        OnlineSquadSession.clear()
        val profile = PlayerProfileStore.loadProfile(this)
        val engine = CloudMatchEngine(
            localName = profile.callsign,
            localWeaponId = WeaponRepository.selectedWeaponId,
            localTeam = selectedTeam,
            localShirtColor = selectedShirt
        )
        engine.listener = this
        OnlineSquadSession.engine = engine
        engine.joinOnlineRoom(code)

        statusLine.text = "JOINING 4G/5G ROOM [$code]..."
        statusLine.setTextColor(CyberPalette.NEON_GOLD)
    }

    private fun syncLocalProfileToRoom() {
        val eng = OnlineSquadSession.engine ?: return
        val profile = PlayerProfileStore.loadProfile(this)
        eng.updateLocalLobbyChoices(profile.callsign, selectedTeam, WeaponRepository.selectedWeaponId, selectedShirt)
    }

    override fun onConnectionStatus(status: String, connected: Boolean) {
        runOnUiThread {
            val code = OnlineSquadSession.engine?.roomCode ?: ""
            statusLine.text = if (code.isNotEmpty()) "$status  |  CODE: $code" else status
            statusLine.setTextColor(if (connected) CyberPalette.NEON_GREEN else CyberPalette.NEON_GOLD)
            if (connected && OnlineSquadSession.engine?.isHost == true) {
                bigCodeText.text = code
                bigCodeCard.visibility = View.VISIBLE
            }
        }
    }

    override fun onRoomSnapshot(snapshot: CloudRoomSnapshot) {
        runOnUiThread {
            val eng = OnlineSquadSession.engine ?: return@runOnUiThread
            selectedMode = try { MatchMode.valueOf(snapshot.mode) } catch (_: Exception) { MatchMode.TEAM_3V3 }
            if (eng.isHost) {
                bigCodeText.text = snapshot.roomCode
                bigCodeCard.visibility = View.VISIBLE
            }
            rosterText.text = buildString {
                appendLine("// ROOM [${snapshot.roomCode}] • ${selectedMode.label}")
                appendLine("// RULES: 500 HP • 1 LIFE • STRICT NO-RESPAWN")
                appendLine("--------------------------------------------")
                for ((idx, p) in snapshot.players.withIndex()) {
                    val hostTag = if (p.isHost) " [HOST]" else ""
                    val teamTag = if (selectedMode == MatchMode.TEAM_3V3) "[${p.team}]" else "[FFA]"
                    val wName = WeaponRepository.byId(p.weaponId).name.take(10)
                    appendLine("0${idx + 1}. ${p.name.padEnd(10)} $teamTag $wName$hostTag")
                }
                appendLine("--------------------------------------------")
                appendLine("PLAYERS CONNECTED: ${snapshot.players.size} / 6")
            }

            if (eng.isHost) {
                startMatchBtn.isEnabled = true
                startMatchBtn.text = "START LIVE AR BATTLE (${snapshot.players.size}P)"
                startMatchBtn.setTextColor(Color.parseColor("#02080E"))
                startMatchBtn.background = CyberPanelDrawable(CyberPalette.NEON_GREEN, CyberPalette.NEON_GREEN, 14f, 2f, false)
            } else {
                startMatchBtn.isEnabled = false
                startMatchBtn.text = "CONNECTED — WAITING FOR HOST TO START..."
                startMatchBtn.setTextColor(CyberPalette.NEON_CYAN)
                startMatchBtn.background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_CYAN, 14f, 2f, false)
            }
            refreshUi()
        }
    }

    override fun onDamageEvent(event: CloudDamageEvent) = Unit

    override fun onKillFeed(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    override fun onMatchStarted(mode: MatchMode) {
        runOnUiThread {
            if (launchedArena) return@runOnUiThread
            launchedArena = true
            val eng = OnlineSquadSession.engine ?: return@runOnUiThread
            val p = PlayerProfileStore.loadProfile(this)
            val gm = if (mode == MatchMode.TEAM_3V3) GameMode.SQUAD_TEAM_3V3 else GameMode.SQUAD_FFA
            startActivity(Intent(this, ArCombatActivity::class.java).apply {
                putExtra("IS_LIVE_MULTIPLAYER", true)
                putExtra("GAME_MODE", gm.name)
                putExtra("PLAYER_NAME", p.callsign)
                putExtra("PLAYER_TEAM", selectedTeam)
                putExtra("ROOM_CODE", eng.roomCode)
            })
        }
    }

    override fun onMatchOver(winnerText: String, snapshot: CloudRoomSnapshot) = Unit

    override fun onPingUpdated(pingMs: Int) {
        runOnUiThread {
            val code = OnlineSquadSession.engine?.roomCode ?: ""
            statusLine.text = "4G/5G LIVE  |  ROOM [$code]  |  PING ${pingMs}ms"
        }
    }

    private fun refreshUi() {
        val isCreate = activeTab == "CREATE"
        createPane.visibility = if (isCreate) View.VISIBLE else View.GONE
        joinPane.visibility = if (!isCreate) View.VISIBLE else View.GONE
        styleTab(tabCreateBtn, isCreate, CyberPalette.NEON_GREEN)
        styleTab(tabJoinBtn, !isCreate, CyberPalette.NEON_CYAN)

        val isTeam = selectedMode == MatchMode.TEAM_3V3
        styleTab(modeTeamBtn, isTeam, CyberPalette.NEON_CYAN)
        styleTab(modeFfaBtn, !isTeam, CyberPalette.NEON_CYAN)

        teamBlueBtn.isEnabled = isTeam
        teamRedBtn.isEnabled = isTeam
        teamBlueBtn.alpha = if (isTeam) 1f else 0.3f
        teamRedBtn.alpha = if (isTeam) 1f else 0.3f
        styleTab(teamBlueBtn, selectedTeam == "BLUE", CyberPalette.NEON_CYAN)
        styleTab(teamRedBtn, selectedTeam == "RED", CyberPalette.NEON_RED)

        shirtCycleBtn.text = "MY SHIRT TAG: ${selectedShirt.label}  (TAP TO CHANGE)"
    }

    private fun styleTab(tv: TextView, active: Boolean, color: Int) {
        tv.setTextColor(if (active) Color.parseColor("#02080E") else color)
        tv.background = CyberPanelDrawable(
            fillColor = if (active) color else Color.parseColor("#CC071522"),
            borderColor = color,
            cutSizePx = 11f,
            strokePx = 2f,
            accentCorners = false
        )
    }

    override fun onResume() {
        super.onResume()
        launchedArena = false
        OnlineSquadSession.engine?.listener = this
        syncLocalProfileToRoom()
        refreshUi()
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
