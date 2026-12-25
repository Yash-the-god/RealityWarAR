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
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.data.PlayerProfileStore
import com.realitywar.ar.net.DiscoveredLanRoom
import com.realitywar.ar.net.LanRoomBroadcaster
import com.realitywar.ar.net.LanRoomScanner
import com.realitywar.ar.net.LobbySnapshot
import com.realitywar.ar.net.MultiplayerClient
import com.realitywar.ar.net.MultiplayerHostServer
import com.realitywar.ar.net.MultiplayerSessionHolder
import com.realitywar.ar.net.NetUtils
import com.realitywar.ar.net.RoomCodeCodec
import com.realitywar.ar.ui.cyber.CyberMatrixBackgroundView
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.ui.cyber.CyberPanelDrawable
import com.realitywar.ar.ui.cyber.CyberWidgets
import java.net.URI

class SquadLobbyActivity : AppCompatActivity() {

    private var selectedMode = GameMode.SQUAD_TEAM_3V3
    private var selectedTeam = TeamSide.BLUE
    private var activeTab = "CREATE" // "CREATE" or "JOIN"
    private var activeRoomCode = ""
    private var discoveredRooms: List<DiscoveredLanRoom> = emptyList()
    private var launchedIntoArena = false

    private lateinit var tabCreateBtn: TextView
    private lateinit var tabJoinBtn: TextView
    private lateinit var createPane: LinearLayout
    private lateinit var joinPane: LinearLayout

    private lateinit var modeTeamBtn: TextView
    private lateinit var modeFfaBtn: TextView
    private lateinit var teamBlueBtn: TextView
    private lateinit var teamRedBtn: TextView

    private lateinit var bigCodeCard: LinearLayout
    private lateinit var bigCodeText: TextView
    private lateinit var hostHintText: TextView

    private lateinit var joinCodeInput: EditText
    private lateinit var nearbyRoomsBox: LinearLayout

    private lateinit var statusLine: TextView
    private lateinit var rosterText: TextView
    private lateinit var startMatchBtn: TextView

    private var lanScanner: LanRoomScanner? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val rootFrame = FrameLayout(this)
        rootFrame.addView(CyberMatrixBackgroundView(this))

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 14, 28, 14)
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 8, 18, 8)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_CYAN, 14f, 2f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 12
            }
        }
        topBar.addView(TextView(this).apply {
            text = "SQUAD MULTIPLAYER  //  2-6 PLAYERS  //  500 HP"
            textSize = 15.5f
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
                MultiplayerSessionHolder.stopAll()
                finish()
            }
        )
        mainCol.addView(topBar)

        // Two-Column Body
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // === LEFT PANEL: CLEAN CREATE ROOM vs JOIN ROOM TABS ===
        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_CYAN, 20f, 2.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.1f).apply {
                rightMargin = 16
            }
        }
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
        }

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 14
            }
        }
        tabCreateBtn = CyberWidgets.createChipButton(this, "1. CREATE ROOM (HOST)", CyberPalette.NEON_GREEN, filled = true) {
            activeTab = "CREATE"
            refreshUi()
        }
        tabJoinBtn = CyberWidgets.createChipButton(this, "2. JOIN ROOM (CODE)", CyberPalette.NEON_CYAN, filled = false) {
            activeTab = "JOIN"
            refreshUi()
        }
        tabRow.addView(tabCreateBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        tabRow.addView(tabJoinBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        leftCol.addView(tabRow)

        // --- CREATE ROOM PANE ---
        createPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            }
        }
        modeTeamBtn = CyberWidgets.createChipButton(this, "TEAM BATTLE (3v3)", CyberPalette.NEON_CYAN, filled = true) {
            selectedMode = GameMode.SQUAD_TEAM_3V3
            refreshUi()
        }
        modeFfaBtn = CyberWidgets.createChipButton(this, "FREE FOR ALL (INDIVIDUAL)", CyberPalette.NEON_CYAN, filled = false) {
            selectedMode = GameMode.SQUAD_FFA
            refreshUi()
        }
        modeRow.addView(modeTeamBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        modeRow.addView(modeFfaBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        createPane.addView(modeRow)

        val createNowBtn = CyberWidgets.createChipButton(this, "GENERATE ROOM CODE & HOST", CyberPalette.NEON_GREEN, filled = true) {
            hostNewRoom()
        }
        createPane.addView(createNowBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 12
        })

        // Giant Shareable Room Code Card (Visible once hosting)
        bigCodeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(16, 14, 16, 14)
            background = CyberPanelDrawable(Color.parseColor("#CC042014"), CyberPalette.NEON_GREEN, 16f, 2.5f)
            visibility = View.GONE
        }
        bigCodeCard.addView(TextView(this).apply {
            text = "SHARE THIS ROOM CODE WITH FRIENDS:"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
        })
        bigCodeText = TextView(this).apply {
            text = "------"
            textSize = 30f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GOLD)
            letterSpacing = 0.25f
            setPadding(0, 4, 0, 8)
        }
        val shareRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val copyBtn = CyberWidgets.createChipButton(this, "COPY CODE", CyberPalette.NEON_CYAN) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("RealityWarRoom", activeRoomCode))
            Toast.makeText(this, "Room Code $activeRoomCode copied!", Toast.LENGTH_SHORT).show()
        }
        val shareBtn = CyberWidgets.createChipButton(this, "SHARE WHATSAPP", CyberPalette.NEON_GREEN) {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Join my Reality War AR Squad!\nMode: ${selectedMode.label}\nRoom Code: $activeRoomCode\n(Connect to same Wi-Fi/Hotspot & enter this code in JOIN ROOM)"
                )
            }
            startActivity(Intent.createChooser(shareIntent, "Share Room Code"))
        }
        shareRow.addView(copyBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        shareRow.addView(shareBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bigCodeCard.addView(bigCodeText)
        bigCodeCard.addView(shareRow)
        createPane.addView(bigCodeCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 10
        })

        hostHintText = TextView(this).apply {
            text = "TIP: Turn ON Mobile Hotspot (or same Wi-Fi) -> Tap GENERATE ROOM CODE -> Share code with 1-5 friends!"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_DIM)
        }
        createPane.addView(hostHintText)
        leftCol.addView(createPane)

        // --- JOIN ROOM PANE ---
        joinPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        joinPane.addView(TextView(this).apply {
            text = "ENTER HOST'S ROOM CODE:"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_CYAN)
            setPadding(0, 0, 0, 6)
        })
        val joinInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 12
            }
        }
        joinCodeInput = EditText(this).apply {
            hint = "e.g. H4K9M2"
            textSize = 20f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GOLD)
            setHintTextColor(CyberPalette.TEXT_MUTED)
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setPadding(16, 12, 16, 12)
            background = CyberPanelDrawable(Color.parseColor("#CC04101C"), CyberPalette.NEON_GOLD, 12f, 2f, false)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f).apply { rightMargin = 8 }
        }
        val joinNowBtn = CyberWidgets.createChipButton(this, "JOIN ROOM", CyberPalette.NEON_GREEN, filled = true) {
            joinByRoomCode(joinCodeInput.text.toString())
        }
        joinInputRow.addView(joinCodeInput)
        joinInputRow.addView(joinNowBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f))
        joinPane.addView(joinInputRow)

        joinPane.addView(TextView(this).apply {
            text = "OR TAP A NEARBY AUTO-DETECTED ROOM:"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_DIM)
            setPadding(0, 2, 0, 6)
        })
        nearbyRoomsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        joinPane.addView(nearbyRoomsBox)
        leftCol.addView(joinPane)

        // Divider + Offline Bots Quick Launch
        leftCol.addView(TextView(this).apply {
            text = "\nNO FRIENDS AROUND RIGHT NOW?"
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_MUTED)
            setPadding(0, 4, 0, 6)
        })
        val botsBtn = CyberWidgets.createChipButton(this, "PLAY WITH 5 AI SQUAD BOTS (OFFLINE 3v3 / FFA)", CyberPalette.TEXT_DIM) {
            MultiplayerSessionHolder.stopAll()
            val p = PlayerProfileStore.loadProfile(this)
            startActivity(Intent(this, ArCombatActivity::class.java).apply {
                putExtra("IS_LIVE_MULTIPLAYER", false)
                putExtra("GAME_MODE", selectedMode.name)
                putExtra("PLAYER_NAME", p.callsign)
                putExtra("PLAYER_TEAM", selectedTeam.name)
                putExtra("TOTAL_PLAYERS", 6)
                putExtra("ROOM_CODE", "BOTS")
            })
        }
        leftCol.addView(botsBtn)
        leftScroll.addView(leftCol)

        // === RIGHT PANEL: LIVE SQUAD ROSTER + TEAM PICKER + START ===
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_GREEN, 20f, 2.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
        }

        statusLine = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
            setPadding(0, 0, 0, 8)
        }

        // Team Switch Row (visible for Team 3v3)
        val teamRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            }
        }
        teamBlueBtn = CyberWidgets.createChipButton(this, "TEAM ALPHA BLUE", CyberPalette.NEON_CYAN, filled = true) {
            selectedTeam = TeamSide.BLUE
            MultiplayerSessionHolder.client?.sendTeamSwitch(TeamSide.BLUE)
            refreshUi()
        }
        teamRedBtn = CyberWidgets.createChipButton(this, "TEAM OMEGA RED", CyberPalette.NEON_RED, filled = false) {
            selectedTeam = TeamSide.RED
            MultiplayerSessionHolder.client?.sendTeamSwitch(TeamSide.RED)
            refreshUi()
        }
        teamRow.addView(teamBlueBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        teamRow.addView(teamRedBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val rosterScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        rosterText = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_PRIMARY)
            text = "// WAITING FOR ROOM...\n\n• Host taps 'GENERATE ROOM CODE'\n• Friends enter that code in 'JOIN ROOM'\n• Supports 2 to 6 real phones (Team 3v3 or FFA)"
        }
        rosterScroll.addView(rosterText)

        startMatchBtn = CyberWidgets.createChipButton(this, "CREATE OR JOIN A ROOM TO START", CyberPalette.TEXT_MUTED) {
            val server = MultiplayerSessionHolder.hostServer
            val client = MultiplayerSessionHolder.client
            if (server != null) {
                server.startHostMatch()
            } else if (client != null && client.isHost) {
                client.sendStartMatch()
            }
        }
        startMatchBtn.isEnabled = false

        rightCol.addView(statusLine)
        rightCol.addView(teamRow)
        rightCol.addView(rosterScroll)
        rightCol.addView(startMatchBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10
        })

        body.addView(leftScroll)
        body.addView(rightCol)
        mainCol.addView(body)
        rootFrame.addView(mainCol)
        setContentView(rootFrame)

        refreshUi()
        startLanDiscovery()
    }

    private fun hostNewRoom() {
        MultiplayerSessionHolder.stopAll()
        MultiplayerSessionHolder.isRemoteArenaMode = false

        val lanIp = NetUtils.getLocalIpv4Address()
        if (lanIp == "127.0.0.1") {
            Toast.makeText(
                this,
                "Please turn ON Mobile Hotspot or connect to Wi-Fi first so friends can join!",
                Toast.LENGTH_LONG
            ).show()
        }

        val code = RoomCodeCodec.encodeLanIpToRoomCode(lanIp)
        activeRoomCode = code

        try {
            val profile = PlayerProfileStore.loadProfile(this)
            val server = MultiplayerHostServer(code, selectedMode, NetUtils.DEFAULT_WS_PORT)
            server.start()
            MultiplayerSessionHolder.hostServer = server

            val broadcaster = LanRoomBroadcaster()
            broadcaster.start(
                roomCodeProvider = { code },
                hostNameProvider = { profile.callsign },
                modeProvider = { selectedMode },
                playerCountProvider = { server.playerCount().coerceAtLeast(1) }
            )
            MultiplayerSessionHolder.lanBroadcaster = broadcaster

            bigCodeText.text = code
            bigCodeCard.visibility = View.VISIBLE
            statusLine.text = if (lanIp == "127.0.0.1") {
                "LOCAL TEST HOST [$code] - TURN ON HOTSPOT FOR FRIENDS"
            } else {
                "HOST ONLINE  |  CODE: $code  |  LAN READY"
            }
            statusLine.setTextColor(CyberPalette.NEON_GREEN)

            // Connect host phone to its own embedded server after socket binds
            Thread {
                Thread.sleep(380L)
                runOnUiThread { connectClient("ws://127.0.0.1:${NetUtils.DEFAULT_WS_PORT}", code) }
            }.start()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start room: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun joinByRoomCode(rawInput: String) {
        val clean = rawInput.trim().uppercase().replace("-", "").replace(" ", "")
        if (clean.isEmpty()) {
            Toast.makeText(this, "Enter the Host's Room Code first!", Toast.LENGTH_SHORT).show()
            return
        }

        // Allow direct wss:// cloud URL if someone pastes a Render.com link
        if (rawInput.trim().startsWith("ws://") || rawInput.trim().startsWith("wss://")) {
            connectClient(rawInput.trim(), "CLOUD")
            return
        }

        // 1. Check if UDP auto-discovery already saw this exact room code
        val discovered = discoveredRooms.find { it.roomCode.equals(clean, ignoreCase = true) }
        if (discovered != null) {
            connectClient("ws://${discovered.hostIp}:${discovered.port}", discovered.roomCode)
            return
        }

        // 2. Decode Host LAN IP directly from the 6-character Room Code!
        val decodedIp = RoomCodeCodec.decodeRoomCodeToLanIp(clean)
        if (decodedIp != null) {
            connectClient("ws://$decodedIp:${NetUtils.DEFAULT_WS_PORT}", clean)
        } else {
            Toast.makeText(this, "Invalid Room Code! Ask Host to tap 'GENERATE ROOM CODE'.", Toast.LENGTH_LONG).show()
        }
    }

    private fun connectClient(wsUrl: String, code: String) {
        try {
            MultiplayerSessionHolder.client?.shutdownCleanly()
            val profile = PlayerProfileStore.loadProfile(this)
            val client = MultiplayerClient(URI(wsUrl), profile.callsign, code, selectedTeam)

            client.onStatusChanged = { st ->
                runOnUiThread {
                    statusLine.text = "NET: $st  |  ROOM [$code]"
                    statusLine.setTextColor(if (st == "CONNECTED") CyberPalette.NEON_GREEN else CyberPalette.NEON_RED)
                }
            }
            client.onLobbyUpdated = { snap ->
                runOnUiThread { renderLobbySnapshot(snap) }
            }
            client.onMatchStarted = { mode ->
                runOnUiThread { launchLiveArena(mode, code) }
            }

            MultiplayerSessionHolder.client = client
            client.connect()
            statusLine.text = "CONNECTING TO ROOM [$code]..."
            statusLine.setTextColor(CyberPalette.NEON_GOLD)
        } catch (e: Exception) {
            Toast.makeText(this, "Join failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun renderLobbySnapshot(snap: LobbySnapshot) {
        val client = MultiplayerSessionHolder.client
        val isHosting = MultiplayerSessionHolder.hostServer != null
        statusLine.text = if (isHosting) {
            "HOSTING ROOM [${snap.roomCode}]  |  ${snap.players.size}/6 AGENTS READY"
        } else {
            "JOINED ROOM [${snap.roomCode}]  |  ${snap.players.size}/6  |  ${client?.pingMs ?: 0}ms"
        }
        statusLine.setTextColor(CyberPalette.NEON_GREEN)

        rosterText.text = buildString {
            appendLine("// ROOM CODE: ${snap.roomCode}  (${snap.mode.label})")
            appendLine("-----------------------------------------")
            for ((idx, p) in snap.players.withIndex()) {
                val hostTag = if (p.id == snap.hostId) " [HOST]" else ""
                val teamTag = if (snap.mode == GameMode.SQUAD_TEAM_3V3) " [${p.team.name}]" else " [FFA]"
                appendLine("0${idx + 1}. ${p.name}$teamTag$hostTag  -  500 HP")
            }
            appendLine("-----------------------------------------")
            appendLine("READY: Point at shared floor spot & tap")
            appendLine("CALIBRATE AR once inside the Arena!")
        }

        val canStart = isHosting || (client?.isHost == true)
        if (canStart) {
            startMatchBtn.isEnabled = true
            startMatchBtn.text = "DEPLOY SQUAD TO ARENA (${snap.players.size}P)"
            startMatchBtn.setTextColor(Color.parseColor("#02080E"))
            startMatchBtn.background = CyberPanelDrawable(CyberPalette.NEON_GREEN, CyberPalette.NEON_GREEN, 14f, 2f, false)
        } else {
            startMatchBtn.isEnabled = false
            startMatchBtn.text = "LOCKED IN - WAITING FOR HOST TO START..."
            startMatchBtn.setTextColor(CyberPalette.NEON_CYAN)
            startMatchBtn.background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_CYAN, 14f, 2f, false)
        }
    }

    private fun startLanDiscovery() {
        lanScanner?.stop()
        lanScanner = LanRoomScanner { rooms ->
            discoveredRooms = rooms
            runOnUiThread { renderNearbyRooms(rooms) }
        }.also { it.start() }
    }

    private fun renderNearbyRooms(rooms: List<DiscoveredLanRoom>) {
        nearbyRoomsBox.removeAllViews()
        if (rooms.isEmpty()) {
            nearbyRoomsBox.addView(TextView(this).apply {
                text = "Scanning Wi-Fi/Hotspot... (Or type Host's 6-char code above!)"
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setTextColor(CyberPalette.TEXT_MUTED)
            })
            return
        }
        for (r in rooms) {
            val btn = CyberWidgets.createChipButton(
                this,
                "JOIN [${r.roomCode}] ${r.hostName} • ${r.mode.label} (${r.playerCount}/6)",
                CyberPalette.NEON_GREEN
            ) {
                joinCodeInput.setText(r.roomCode)
                connectClient("ws://${r.hostIp}:${r.port}", r.roomCode)
            }
            nearbyRoomsBox.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 6
            })
        }
    }

    private fun launchLiveArena(mode: GameMode, code: String) {
        if (launchedIntoArena) return
        launchedIntoArena = true
        lanScanner?.stop()
        val p = PlayerProfileStore.loadProfile(this)
        startActivity(Intent(this, ArCombatActivity::class.java).apply {
            putExtra("IS_LIVE_MULTIPLAYER", true)
            putExtra("GAME_MODE", mode.name)
            putExtra("PLAYER_NAME", p.callsign)
            putExtra("PLAYER_TEAM", (MultiplayerSessionHolder.client?.localTeam ?: selectedTeam).name)
            putExtra("ROOM_CODE", code)
        })
    }

    private fun refreshUi() {
        val isCreate = activeTab == "CREATE"
        createPane.visibility = if (isCreate) View.VISIBLE else View.GONE
        joinPane.visibility = if (!isCreate) View.VISIBLE else View.GONE

        styleTab(tabCreateBtn, isCreate, CyberPalette.NEON_GREEN)
        styleTab(tabJoinBtn, !isCreate, CyberPalette.NEON_CYAN)

        val isTeam = selectedMode == GameMode.SQUAD_TEAM_3V3
        styleTab(modeTeamBtn, isTeam, CyberPalette.NEON_CYAN)
        styleTab(modeFfaBtn, !isTeam, CyberPalette.NEON_CYAN)

        teamBlueBtn.isEnabled = isTeam
        teamRedBtn.isEnabled = isTeam
        teamBlueBtn.alpha = if (isTeam) 1f else 0.3f
        teamRedBtn.alpha = if (isTeam) 1f else 0.3f
        styleTab(teamBlueBtn, selectedTeam == TeamSide.BLUE, CyberPalette.NEON_CYAN)
        styleTab(teamRedBtn, selectedTeam == TeamSide.RED, CyberPalette.NEON_RED)

        if (MultiplayerSessionHolder.client == null && MultiplayerSessionHolder.hostServer == null) {
            val lanOk = NetUtils.hasLanWifiOrHotspot()
            statusLine.text = if (lanOk) {
                "WIFI / HOTSPOT READY  //  SELECT CREATE OR JOIN"
            } else {
                "CONNECT WIFI OR TURN ON HOTSPOT TO PLAY WITH FRIENDS"
            }
            statusLine.setTextColor(if (lanOk) CyberPalette.NEON_GREEN else CyberPalette.NEON_GOLD)
        }
    }

    private fun styleTab(tv: TextView, active: Boolean, color: Int) {
        tv.setTextColor(if (active) Color.parseColor("#02080E") else color)
        tv.background = CyberPanelDrawable(
            fillColor = if (active) color else Color.parseColor("#CC071522"),
            borderColor = color,
            cutSizePx = 12f,
            strokePx = 2f,
            accentCorners = false
        )
    }

    override fun onResume() {
        super.onResume()
        launchedIntoArena = false
        refreshUi()
    }

    override fun onDestroy() {
        super.onDestroy()
        lanScanner?.stop()
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
