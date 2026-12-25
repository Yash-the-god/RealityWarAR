package com.realitywar.ar.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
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
import kotlin.random.Random

class SquadLobbyActivity : AppCompatActivity() {

    private var selectedMode = GameMode.SQUAD_TEAM_3V3
    private var selectedTeam = TeamSide.BLUE
    private var activeTab = "CREATE"
    private var remoteArenaMode = false
    private var cloudOnlineMode = false
    private var activeRoomCode = ""
    private var discoveredRooms: List<DiscoveredLanRoom> = emptyList()
    private var launchedIntoArena = false

    private lateinit var tabCreateBtn: TextView
    private lateinit var tabJoinBtn: TextView
    private lateinit var createPane: LinearLayout
    private lateinit var joinPane: LinearLayout

    private lateinit var modeTeamBtn: TextView
    private lateinit var modeFfaBtn: TextView
    private lateinit var netLanBtn: TextView
    private lateinit var netCloudBtn: TextView
    private lateinit var spatialSameBtn: TextView
    private lateinit var spatialRemoteBtn: TextView
    private lateinit var cloudUrlInput: EditText
    private lateinit var hotspotGuardBox: LinearLayout

    private lateinit var teamBlueBtn: TextView
    private lateinit var teamRedBtn: TextView

    private lateinit var bigCodeCard: LinearLayout
    private lateinit var bigCodeText: TextView

    private lateinit var joinCodeInput: EditText
    private lateinit var nearbyRoomsBox: LinearLayout

    private lateinit var statusLine: TextView
    private lateinit var rosterText: TextView
    private lateinit var startMatchBtn: TextView

    private var lanScanner: LanRoomScanner? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val sp = getSharedPreferences("rw_mp_v6", Context.MODE_PRIVATE)
        val savedCloudUrl = sp.getString("cloud_url", "") ?: ""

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
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_CYAN, 14f, 2f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            }
        }
        topBar.addView(TextView(this).apply {
            text = "SQUAD COMMAND  //  2-6 PLAYERS  //  30Hz LAG-COMP"
            textSize = 14.5f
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

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // === LEFT PANEL ===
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

        // Row 1: CREATE vs JOIN Tabs
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        tabCreateBtn = CyberWidgets.createChipButton(this, "1. CREATE ROOM", CyberPalette.NEON_GREEN, true) { activeTab = "CREATE"; refreshUi() }
        tabJoinBtn = CyberWidgets.createChipButton(this, "2. JOIN ROOM", CyberPalette.NEON_CYAN, false) { activeTab = "JOIN"; refreshUi() }
        tabRow.addView(tabCreateBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        tabRow.addView(tabJoinBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        leftCol.addView(tabRow)

        // Row 2: Network Mode (WIFI/HOTSPOT LAN vs 4G/5G CLOUD)
        val netRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        netLanBtn = CyberWidgets.createChipButton(this, "HOTSPOT / WIFI (₹0)", CyberPalette.NEON_GREEN, true) {
            cloudOnlineMode = false
            refreshUi()
        }
        netCloudBtn = CyberWidgets.createChipButton(this, "4G/5G ONLINE SERVER", CyberPalette.NEON_GOLD, false) {
            cloudOnlineMode = true
            remoteArenaMode = true
            MultiplayerSessionHolder.isRemoteArenaMode = true
            refreshUi()
        }
        netRow.addView(netLanBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        netRow.addView(netCloudBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        leftCol.addView(netRow)

        // Row 3: Spatial Mode (SAME-ROOM 2-POINT AR vs REMOTE ARENA)
        val spatialRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        spatialSameBtn = CyberWidgets.createChipButton(this, "SAME-ROOM (2-PT AR)", CyberPalette.NEON_CYAN, true) {
            remoteArenaMode = false
            MultiplayerSessionHolder.isRemoteArenaMode = false
            refreshUi()
        }
        spatialRemoteBtn = CyberWidgets.createChipButton(this, "REMOTE HOMES ARENA", CyberPalette.NEON_CYAN, false) {
            remoteArenaMode = true
            MultiplayerSessionHolder.isRemoteArenaMode = true
            refreshUi()
        }
        spatialRow.addView(spatialSameBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        spatialRow.addView(spatialRemoteBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        leftCol.addView(spatialRow)

        // Optional Cloud URL Field (shown only when 4G/5G Online is selected)
        cloudUrlInput = EditText(this).apply {
            setText(savedCloudUrl)
            hint = "Paste Render.com wss://your-app.onrender.com"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GOLD)
            setHintTextColor(CyberPalette.TEXT_MUTED)
            setPadding(14, 8, 14, 8)
            background = CyberPanelDrawable(Color.parseColor("#CC04101C"), CyberPalette.NEON_GOLD, 10f, 1.8f, false)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        leftCol.addView(cloudUrlInput)

        // Smart Hotspot Guard Warning Box
        hotspotGuardBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
            background = CyberPanelDrawable(Color.parseColor("#CC2A0A10"), CyberPalette.NEON_RED, 10f, 2f, false)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        hotspotGuardBox.addView(TextView(this).apply {
            text = "WIFI/HOTSPOT OFF! Turn ON Hotspot for friends:"
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        hotspotGuardBox.addView(CyberWidgets.createChipButton(this, "OPEN SETTINGS", CyberPalette.NEON_RED, true) {
            try { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Throwable) { }
        })
        leftCol.addView(hotspotGuardBox)

        // --- CREATE PANE ---
        createPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        modeTeamBtn = CyberWidgets.createChipButton(this, "TEAM BATTLE (3v3)", CyberPalette.NEON_CYAN, true) { selectedMode = GameMode.SQUAD_TEAM_3V3; refreshUi() }
        modeFfaBtn = CyberWidgets.createChipButton(this, "FREE FOR ALL (FFA)", CyberPalette.NEON_CYAN, false) { selectedMode = GameMode.SQUAD_FFA; refreshUi() }
        modeRow.addView(modeTeamBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        modeRow.addView(modeFfaBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        createPane.addView(modeRow)

        val createBtn = CyberWidgets.createChipButton(this, "GENERATE ROOM CODE & HOST", CyberPalette.NEON_GREEN, true) {
            hostNewRoom()
        }
        createPane.addView(createBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 })

        bigCodeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(14, 10, 14, 10)
            background = CyberPanelDrawable(Color.parseColor("#CC042014"), CyberPalette.NEON_GREEN, 14f, 2.2f)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        bigCodeCard.addView(TextView(this).apply {
            text = "SHARE THIS ROOM CODE WITH FRIENDS:"
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GREEN)
        })
        bigCodeText = TextView(this).apply {
            text = "------"
            textSize = 28f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GOLD)
            letterSpacing = 0.24f
            setPadding(0, 2, 0, 6)
        }
        val shareRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        shareRow.addView(CyberWidgets.createChipButton(this, "COPY CODE", CyberPalette.NEON_CYAN) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("RealityWarRoom", activeRoomCode))
            Toast.makeText(this, "Code $activeRoomCode copied!", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        shareRow.addView(CyberWidgets.createChipButton(this, "SHARE WHATSAPP", CyberPalette.NEON_GREEN) {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Join my Reality War AR Squad!\nMode: ${selectedMode.label}\nRoom Code: $activeRoomCode"
                )
            }
            startActivity(Intent.createChooser(shareIntent, "Share Room Code"))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bigCodeCard.addView(bigCodeText)
        bigCodeCard.addView(shareRow)
        createPane.addView(bigCodeCard)
        leftCol.addView(createPane)

        // --- JOIN PANE ---
        joinPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val joinInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
        }
        joinCodeInput = EditText(this).apply {
            hint = "ENTER CODE"
            textSize = 19f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GOLD)
            setHintTextColor(CyberPalette.TEXT_MUTED)
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setPadding(12, 10, 12, 10)
            background = CyberPanelDrawable(Color.parseColor("#CC04101C"), CyberPalette.NEON_GOLD, 12f, 2f, false)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f).apply { rightMargin = 8 }
        }
        joinInputRow.addView(joinCodeInput)
        joinInputRow.addView(CyberWidgets.createChipButton(this, "JOIN ROOM", CyberPalette.NEON_GREEN, true) {
            joinByRoomCode(joinCodeInput.text.toString())
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f))
        joinPane.addView(joinInputRow)

        joinPane.addView(TextView(this).apply {
            text = "NEARBY AUTO-DETECTED WIFI/HOTSPOT ROOMS:"
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_DIM)
            setPadding(0, 0, 0, 5)
        })
        nearbyRoomsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        joinPane.addView(nearbyRoomsBox)
        leftCol.addView(joinPane)

        // Offline Squad Bots Fallback
        val botsBtn = CyberWidgets.createChipButton(this, "PLAY OFFLINE SQUAD BOTS (6P)", CyberPalette.TEXT_DIM) {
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
        leftCol.addView(botsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 })
        leftScroll.addView(leftCol)

        // === RIGHT PANEL: LIVE ROSTER + TEAM PICKER + START ===
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_GREEN, 20f, 2.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
        }

        statusLine = TextView(this).apply {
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
            selectedTeam = TeamSide.BLUE
            MultiplayerSessionHolder.client?.sendTeamSwitch(TeamSide.BLUE)
            refreshUi()
        }
        teamRedBtn = CyberWidgets.createChipButton(this, "OMEGA RED", CyberPalette.NEON_RED, false) {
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
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_PRIMARY)
            text = "// READY FOR SQUAD DEPLOYMENT\n\n• 2-Point AR Sync fixes 180° flip\n• Server-side Lag Compensation\n• Headshots (1.5x) & Blood VFX\n• Auto-Reconnect + 1-Tap Rematch"
        }
        rosterScroll.addView(rosterText)

        startMatchBtn = CyberWidgets.createChipButton(this, "CREATE OR JOIN A ROOM TO START", CyberPalette.TEXT_MUTED) {
            val server = MultiplayerSessionHolder.hostServer
            val client = MultiplayerSessionHolder.client
            if (server != null) server.startHostMatch()
            else if (client != null && client.isHost) client.sendStartMatch()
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
        startLanDiscovery()
    }

    private fun hostNewRoom() {
        MultiplayerSessionHolder.stopAll()
        MultiplayerSessionHolder.isRemoteArenaMode = remoteArenaMode

        if (cloudOnlineMode) {
            val url = normalizeCloudUrl(cloudUrlInput.text.toString())
            if (url == null) {
                Toast.makeText(this, "Paste your Render.com wss:// server URL first!", Toast.LENGTH_LONG).show()
                return
            }
            getSharedPreferences("rw_mp_v6", Context.MODE_PRIVATE).edit().putString("cloud_url", url).apply()
            val code = "C" + Random.nextInt(10000, 99999).toString()
            activeRoomCode = code
            bigCodeText.text = code
            bigCodeCard.visibility = View.VISIBLE
            connectClient(url, code)
            return
        }

        val lanIp = NetUtils.getLocalIpv4Address()
        if (lanIp == "127.0.0.1") {
            hotspotGuardBox.visibility = View.VISIBLE
            Toast.makeText(this, "Turn ON Mobile Hotspot or Wi-Fi first so friends can connect!", Toast.LENGTH_LONG).show()
            return
        }
        hotspotGuardBox.visibility = View.GONE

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
            statusLine.text = "HOST ONLINE [$code] @ $lanIp"
            statusLine.setTextColor(CyberPalette.NEON_GREEN)

            Thread {
                Thread.sleep(360L)
                runOnUiThread { connectClient("ws://127.0.0.1:${NetUtils.DEFAULT_WS_PORT}", code) }
            }.start()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start room: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun joinByRoomCode(rawInput: String) {
        val clean = rawInput.trim().uppercase().replace("-", "").replace(" ", "")
        if (clean.isEmpty()) {
            Toast.makeText(this, "Enter Host's Room Code first!", Toast.LENGTH_SHORT).show()
            return
        }
        MultiplayerSessionHolder.isRemoteArenaMode = remoteArenaMode

        if (cloudOnlineMode) {
            val url = normalizeCloudUrl(cloudUrlInput.text.toString())
            if (url == null) {
                Toast.makeText(this, "Enter the Cloud Server wss:// URL first!", Toast.LENGTH_LONG).show()
                return
            }
            getSharedPreferences("rw_mp_v6", Context.MODE_PRIVATE).edit().putString("cloud_url", url).apply()
            connectClient(url, clean)
            return
        }

        if (rawInput.trim().startsWith("ws://") || rawInput.trim().startsWith("wss://")) {
            connectClient(rawInput.trim(), "CLOUD")
            return
        }

        val discovered = discoveredRooms.find { it.roomCode.equals(clean, ignoreCase = true) }
        if (discovered != null) {
            connectClient("ws://${discovered.hostIp}:${discovered.port}", discovered.roomCode)
            return
        }

        val decodedIp = RoomCodeCodec.decodeRoomCodeToLanIp(clean)
        if (decodedIp != null) {
            connectClient("ws://$decodedIp:${NetUtils.DEFAULT_WS_PORT}", clean)
        } else {
            Toast.makeText(this, "Invalid Room Code! Check code or switch to 4G/5G Online mode.", Toast.LENGTH_LONG).show()
        }
    }

    private fun normalizeCloudUrl(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        return when {
            s.startsWith("wss://") || s.startsWith("ws://") -> s
            s.startsWith("https://") -> "wss://" + s.removePrefix("https://")
            s.startsWith("http://") -> "ws://" + s.removePrefix("http://")
            else -> "wss://$s"
        }
    }

    private fun connectClient(wsUrl: String, code: String) {
        try {
            MultiplayerSessionHolder.client?.shutdownCleanly()
            val profile = PlayerProfileStore.loadProfile(this)
            MultiplayerSessionHolder.saveConnectionParams(wsUrl, profile.callsign, code, selectedTeam)

            val client = MultiplayerClient(URI(wsUrl), profile.callsign, code, selectedTeam)
            client.onStatusChanged = { st ->
                runOnUiThread {
                    statusLine.text = "NET: $st | ROOM [$code]"
                    statusLine.setTextColor(if (st == "CONNECTED") CyberPalette.NEON_GREEN else CyberPalette.NEON_RED)
                }
            }
            client.onLobbyUpdated = { snap -> runOnUiThread { renderLobbySnapshot(snap) } }
            client.onMatchStarted = { mode -> runOnUiThread { launchLiveArena(mode, code) } }

            MultiplayerSessionHolder.client = client
            client.connect()
            statusLine.text = "CONNECTING TO ROOM [$code]..."
            statusLine.setTextColor(CyberPalette.NEON_GOLD)
        } catch (e: Exception) {
            Toast.makeText(this, "Connection failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun renderLobbySnapshot(snap: LobbySnapshot) {
        val client = MultiplayerSessionHolder.client
        val isHosting = MultiplayerSessionHolder.hostServer != null
        statusLine.text = if (isHosting) {
            "HOSTING [${snap.roomCode}] | ${snap.players.size}/6 READY"
        } else {
            "JOINED [${snap.roomCode}] | ${snap.players.size}/6 | ${client?.pingMs ?: 0}ms"
        }
        statusLine.setTextColor(CyberPalette.NEON_GREEN)

        rosterText.text = buildString {
            appendLine("// ROOM: ${snap.roomCode} (${snap.mode.label})")
            appendLine("---------------------------------------")
            for ((idx, p) in snap.players.withIndex()) {
                val hostTag = if (p.id == snap.hostId) " [HOST]" else ""
                val teamTag = if (snap.mode == GameMode.SQUAD_TEAM_3V3) " [${p.team.name}]" else " [FFA]"
                appendLine("0${idx + 1}. ${p.name}$teamTag$hostTag - 500 HP")
            }
            appendLine("---------------------------------------")
            appendLine(if (remoteArenaMode) "AR MODE: REMOTE CIRCLE ARENA" else "AR MODE: SAME-ROOM 2-POINT SYNC")
        }

        val canStart = isHosting || (client?.isHost == true)
        if (canStart) {
            startMatchBtn.isEnabled = true
            startMatchBtn.text = "DEPLOY SQUAD (${snap.players.size}P)"
            startMatchBtn.setTextColor(Color.parseColor("#02080E"))
            startMatchBtn.background = CyberPanelDrawable(CyberPalette.NEON_GREEN, CyberPalette.NEON_GREEN, 14f, 2f, false)
        } else {
            startMatchBtn.isEnabled = false
            startMatchBtn.text = "WAITING FOR HOST TO START..."
            startMatchBtn.setTextColor(CyberPalette.NEON_CYAN)
            startMatchBtn.background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_CYAN, 14f, 2f, false)
        }
    }

    private fun startLanDiscovery() {
        lanScanner?.stop()
        lanScanner = LanRoomScanner(this) { rooms ->
            discoveredRooms = rooms
            runOnUiThread { renderNearbyRooms(rooms) }
        }.also { it.start() }
    }

    private fun renderNearbyRooms(rooms: List<DiscoveredLanRoom>) {
        nearbyRoomsBox.removeAllViews()
        if (rooms.isEmpty()) {
            nearbyRoomsBox.addView(TextView(this).apply {
                text = "Scanning Wi-Fi/Hotspot... (Or type Host's code above!)"
                textSize = 10f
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
            nearbyRoomsBox.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 6 })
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

        styleTab(netLanBtn, !cloudOnlineMode, CyberPalette.NEON_GREEN)
        styleTab(netCloudBtn, cloudOnlineMode, CyberPalette.NEON_GOLD)
        cloudUrlInput.visibility = if (cloudOnlineMode) View.VISIBLE else View.GONE

        styleTab(spatialSameBtn, !remoteArenaMode, CyberPalette.NEON_CYAN)
        styleTab(spatialRemoteBtn, remoteArenaMode, CyberPalette.NEON_CYAN)

        val isTeam = selectedMode == GameMode.SQUAD_TEAM_3V3
        styleTab(modeTeamBtn, isTeam, CyberPalette.NEON_CYAN)
        styleTab(modeFfaBtn, !isTeam, CyberPalette.NEON_CYAN)

        teamBlueBtn.isEnabled = isTeam
        teamRedBtn.isEnabled = isTeam
        teamBlueBtn.alpha = if (isTeam) 1f else 0.3f
        teamRedBtn.alpha = if (isTeam) 1f else 0.3f
        styleTab(teamBlueBtn, selectedTeam == TeamSide.BLUE, CyberPalette.NEON_CYAN)
        styleTab(teamRedBtn, selectedTeam == TeamSide.RED, CyberPalette.NEON_RED)

        val lanOk = NetUtils.hasLanWifiOrHotspot()
        hotspotGuardBox.visibility = if (!cloudOnlineMode && !lanOk) View.VISIBLE else View.GONE
        if (MultiplayerSessionHolder.client == null && MultiplayerSessionHolder.hostServer == null) {
            statusLine.text = when {
                cloudOnlineMode -> "4G/5G CLOUD MODE // PASTE SERVER URL & CODE"
                lanOk -> "WIFI / HOTSPOT READY (${NetUtils.getLocalIpv4Address()})"
                else -> "TURN ON HOTSPOT OR WIFI FOR LAN SQUAD"
            }
            statusLine.setTextColor(if (lanOk || cloudOnlineMode) CyberPalette.NEON_GREEN else CyberPalette.NEON_GOLD)
        }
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
