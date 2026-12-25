package com.realitywar.ar.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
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
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.net.DiscoveredLanRoom
import com.realitywar.ar.net.LanRoomBroadcaster
import com.realitywar.ar.net.LanRoomScanner
import com.realitywar.ar.net.LobbySnapshot
import com.realitywar.ar.net.MultiplayerClient
import com.realitywar.ar.net.MultiplayerSessionHolder
import com.realitywar.ar.net.NetUtils
import java.net.URI
import kotlin.random.Random

class SquadLobbyActivity : AppCompatActivity() {

    private var selectedMode = GameMode.SQUAD_TEAM_3V3
    private var selectedTeam = TeamSide.BLUE
    private var remoteArenaMode = false
    private var botCount = 6

    private lateinit var teamModeBtn: Button
    private lateinit var ffaModeBtn: Button
    private lateinit var sameRoomBtn: Button
    private lateinit var remoteArenaBtn: Button
    private lateinit var blueBtn: Button
    private lateinit var redBtn: Button
    private lateinit var nameInput: EditText
    private lateinit var roomInput: EditText
    private lateinit var serverAddrInput: EditText
    private lateinit var statusText: TextView
    private lateinit var rosterText: TextView
    private lateinit var startLiveBtn: Button
    private lateinit var discoveredBox: LinearLayout

    private var lanScanner: LanRoomScanner? = null
    private var launchedIntoArena = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060A14"))
            setPadding(28, 14, 28, 14)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 10)
        }
        val title = TextView(this).apply {
            text = "SQUAD MULTIPLAYER (2-6 PHONES LIVE LAN / CLOUD | 500 HP)"
            textSize = 16.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val armoryBtn = makeBtn("GUNS", "#1E293B", "#FACC15") {
            startActivity(Intent(this, LoadoutActivity::class.java))
        }
        val backBtn = makeBtn("BACK", "#1E293B", "#FFFFFF") {
            MultiplayerSessionHolder.stopAll()
            finish()
        }
        topBar.addView(title)
        topBar.addView(armoryBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 8 })
        topBar.addView(backBtn)
        root.addView(topBar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // LEFT: Mode, Name, Room, Host/Join LAN or Cloud
        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            background = panelBg("#0F172A", "#1E3A5F")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply {
                rightMargin = 14
            }
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
        }

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        teamModeBtn = makeBtn("TEAM 3v3", "#00E5FF", "#00141A") {
            selectedMode = GameMode.SQUAD_TEAM_3V3
            refreshStaticUi()
        }
        ffaModeBtn = makeBtn("FFA (INDIVIDUAL)", "#1E293B", "#CBD5E1") {
            selectedMode = GameMode.SQUAD_FFA
            refreshStaticUi()
        }
        modeRow.addView(teamModeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        modeRow.addView(ffaModeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val spatialRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 8)
        }
        sameRoomBtn = makeBtn("SAME-ROOM AR SYNC", "#10B981", "#00141A") {
            remoteArenaMode = false
            MultiplayerSessionHolder.isRemoteArenaMode = false
            refreshStaticUi()
        }
        remoteArenaBtn = makeBtn("REMOTE ONLINE ARENA", "#1E293B", "#CBD5E1") {
            remoteArenaMode = true
            MultiplayerSessionHolder.isRemoteArenaMode = true
            refreshStaticUi()
        }
        spatialRow.addView(sameRoomBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        spatialRow.addView(remoteArenaBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val idRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 2, 0, 8)
        }
        nameInput = EditText(this).apply {
            setText("YASH")
            hint = "NAME"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(14, 8, 14, 8)
            background = panelBg("#1E293B", "#334155")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f).apply { rightMargin = 8 }
        }
        roomInput = EditText(this).apply {
            setText(Random.nextInt(1000, 9999).toString())
            hint = "CODE"
            setTextColor(Color.parseColor("#FACC15"))
            setHintTextColor(Color.GRAY)
            setPadding(14, 8, 14, 8)
            background = panelBg("#1E293B", "#334155")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f)
        }
        idRow.addView(nameInput)
        idRow.addView(roomInput)

        serverAddrInput = EditText(this).apply {
            setText(NetUtils.getLocalIpv4Address())
            hint = "HOST IP (e.g. 192.168.43.1) OR wss://cloud-url"
            textSize = 12f
            setTextColor(Color.parseColor("#A5F3FC"))
            setHintTextColor(Color.GRAY)
            setPadding(14, 8, 14, 8)
            background = panelBg("#1E293B", "#334155")
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 8
            }
        }

        val teamRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 10)
        }
        blueBtn = makeBtn("ALPHA BLUE", "#2563EB", "#FFFFFF") {
            selectedTeam = TeamSide.BLUE
            MultiplayerSessionHolder.client?.sendTeamSwitch(TeamSide.BLUE)
            refreshStaticUi()
        }
        redBtn = makeBtn("OMEGA RED", "#1E293B", "#FCA5A5") {
            selectedTeam = TeamSide.RED
            MultiplayerSessionHolder.client?.sendTeamSwitch(TeamSide.RED)
            refreshStaticUi()
        }
        teamRow.addView(blueBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        teamRow.addView(redBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val netBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val hostBtn = makeBtn("HOST LAN ROOM", "#00E5FF", "#00141A") { startHostRoom() }
        val joinBtn = makeBtn("JOIN IP / CLOUD", "#F59E0B", "#00141A") { joinManualRoom() }
        netBtnRow.addView(hostBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        netBtnRow.addView(joinBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val botsBtn = makeBtn("PLAY OFFLINE SQUAD BOTS (6P)", "#334155", "#FFFFFF") {
            MultiplayerSessionHolder.stopAll()
            startActivity(Intent(this, ArCombatActivity::class.java).apply {
                putExtra("IS_LIVE_MULTIPLAYER", false)
                putExtra("GAME_MODE", selectedMode.name)
                putExtra("PLAYER_NAME", nameInput.text.toString().ifBlank { "AGENT" }.uppercase())
                putExtra("PLAYER_TEAM", selectedTeam.name)
                putExtra("TOTAL_PLAYERS", botCount)
                putExtra("ROOM_CODE", roomInput.text.toString().ifBlank { "BOTS" })
            })
        }

        left.addView(modeRow)
        left.addView(spatialRow)
        left.addView(idRow)
        left.addView(serverAddrInput)
        left.addView(teamRow)
        left.addView(netBtnRow)
        left.addView(TextView(this).apply { layoutParams = LinearLayout.LayoutParams(1, 8) })
        left.addView(botsBtn)
        leftScroll.addView(left)

        // RIGHT: Auto-Discovered LAN Rooms + Live Connected Roster + Launch
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
            background = panelBg("#0F172A", "#1E3A5F")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.05f)
        }

        statusText = TextView(this).apply {
            text = "STATUS: READY (MY IP: ${NetUtils.getLocalIpv4Address()})"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#4ADE80"))
            setPadding(0, 0, 0, 6)
        }

        val scanLabel = TextView(this).apply {
            text = "NEARBY WIFI / HOTSPOT ROOMS (TAP TO JOIN):"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
        }

        discoveredBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 4, 0, 8)
        }

        val rosterScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        rosterText = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#E2E8F0"))
            text = "1. Ek phone par Hotspot/Wi-Fi on karo -> HOST LAN ROOM dabao.\n" +
                "2. Dost usi Wi-Fi se connect hokar upar dikhne wale Room par tap karein!\n" +
                "3. Same room me khelne ke liye arena me CALIBRATE AR dabana."
        }
        rosterScroll.addView(rosterText)

        startLiveBtn = makeBtn("WAITING FOR HOST / ROOM...", "#475569", "#CBD5E1") {
            val client = MultiplayerSessionHolder.client
            val server = MultiplayerSessionHolder.hostServer
            if (server != null) {
                server.startHostMatch()
            } else if (client != null && client.isHost) {
                client.sendStartMatch()
            }
        }
        startLiveBtn.isEnabled = false

        right.addView(statusText)
        right.addView(scanLabel)
        right.addView(discoveredBox)
        right.addView(rosterScroll)
        right.addView(startLiveBtn)

        body.addView(leftScroll)
        body.addView(right)
        root.addView(body)
        setContentView(root)

        refreshStaticUi()
        startLanDiscovery()
    }

    private fun startLanDiscovery() {
        lanScanner?.stop()
        lanScanner = LanRoomScanner { rooms ->
            runOnUiThread { renderDiscoveredRooms(rooms) }
        }.also { it.start() }
    }

    private fun renderDiscoveredRooms(rooms: List<DiscoveredLanRoom>) {
        discoveredBox.removeAllViews()
        if (rooms.isEmpty()) {
            discoveredBox.addView(TextView(this).apply {
                text = "Scanning Wi-Fi/Hotspot... (No nearby host yet)"
                textSize = 11f
                setTextColor(Color.parseColor("#64748B"))
            })
            return
        }
        for (r in rooms) {
            val btn = makeBtn(
                "JOIN [${r.roomCode}] ${r.hostName} | ${r.mode.label} (${r.playerCount}/6) @ ${r.hostIp}",
                "#172554",
                "#00F0FF"
            ) {
                roomInput.setText(r.roomCode)
                serverAddrInput.setText(r.hostIp)
                connectToWs("ws://${r.hostIp}:${r.port}", r.roomCode)
            }
            discoveredBox.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 6
            })
        }
    }

    private fun startHostRoom() {
        MultiplayerSessionHolder.stopAll()
        MultiplayerSessionHolder.isRemoteArenaMode = remoteArenaMode
        val code = roomInput.text.toString().ifBlank { Random.nextInt(1000, 9999).toString() }
        roomInput.setText(code)
        val myIp = NetUtils.getLocalIpv4Address()
        serverAddrInput.setText(myIp)

        try {
            val server = com.realitywar.ar.net.MultiplayerHostServer(code, selectedMode, NetUtils.DEFAULT_WS_PORT)
            server.start()
            MultiplayerSessionHolder.hostServer = server

            val broadcaster = LanRoomBroadcaster()
            broadcaster.start(
                roomCodeProvider = { code },
                hostNameProvider = { nameInput.text.toString().ifBlank { "HOST" }.uppercase() },
                modeProvider = { selectedMode },
                playerCountProvider = { server.playerCount().coerceAtLeast(1) }
            )
            MultiplayerSessionHolder.lanBroadcaster = broadcaster

            statusText.text = "HOSTING ROOM [$code] @ $myIp:${NetUtils.DEFAULT_WS_PORT}"
            statusText.setTextColor(Color.parseColor("#00F0FF"))

            // Host also connects to its own local authoritative server as a player
            Thread {
                Thread.sleep(350L)
                runOnUiThread { connectToWs("ws://127.0.0.1:${NetUtils.DEFAULT_WS_PORT}", code) }
            }.start()
        } catch (e: Exception) {
            Toast.makeText(this, "Host failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun joinManualRoom() {
        MultiplayerSessionHolder.stopAll()
        MultiplayerSessionHolder.isRemoteArenaMode = remoteArenaMode
        val raw = serverAddrInput.text.toString().trim()
        val code = roomInput.text.toString().trim()
        if (raw.isEmpty()) {
            Toast.makeText(this, "Enter Host IP or Cloud wss:// URL", Toast.LENGTH_SHORT).show()
            return
        }
        val url = when {
            raw.startsWith("ws://") || raw.startsWith("wss://") -> raw
            raw.contains(":") -> "ws://$raw"
            else -> "ws://$raw:${NetUtils.DEFAULT_WS_PORT}"
        }
        connectToWs(url, code)
    }

    private fun connectToWs(wsUrl: String, code: String) {
        try {
            MultiplayerSessionHolder.client?.shutdownCleanly()
            val playerName = nameInput.text.toString().ifBlank { "AGENT" }.uppercase()
            val client = MultiplayerClient(URI(wsUrl), playerName, code, selectedTeam)

            client.onStatusChanged = { st ->
                runOnUiThread {
                    statusText.text = "NET: $st  |  ROOM [$code]"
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
            statusText.text = "CONNECTING TO $wsUrl..."
            statusText.setTextColor(Color.parseColor("#FACC15"))
        } catch (e: Exception) {
            Toast.makeText(this, "Invalid server address: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun renderLobbySnapshot(snap: LobbySnapshot) {
        val client = MultiplayerSessionHolder.client
        val myIp = NetUtils.getLocalIpv4Address()
        statusText.text = if (MultiplayerSessionHolder.hostServer != null) {
            "HOSTING [$myIp] ROOM ${snap.roomCode}  |  ${snap.players.size}/6 CONNECTED"
        } else {
            "JOINED ROOM ${snap.roomCode}  |  ${snap.players.size}/6  |  PING ${client?.pingMs ?: 0}ms"
        }
        statusText.setTextColor(Color.parseColor("#4ADE80"))

        rosterText.text = buildString {
            appendLine("=== LIVE SQUAD ROSTER (${snap.mode.label}) ===")
            for ((idx, p) in snap.players.withIndex()) {
                val hostTag = if (p.id == snap.hostId) " [HOST]" else ""
                val teamTag = if (snap.mode == GameMode.SQUAD_TEAM_3V3) " (${p.team.name})" else ""
                appendLine("${idx + 1}. ${p.name}$teamTag$hostTag  -  500 HP")
            }
            appendLine("")
            appendLine("Spatial: ${if (remoteArenaMode) "REMOTE ONLINE ARENA" else "SAME-ROOM AR SYNC"}")
            appendLine("Weapon : ${WeaponRepository.getSelected().name}")
        }

        val canStart = MultiplayerSessionHolder.hostServer != null || (client?.isHost == true)
        if (canStart) {
            startLiveBtn.isEnabled = true
            startLiveBtn.text = "START LIVE AR MATCH (${snap.players.size} PLAYERS)"
            startLiveBtn.background = panelBg("#10B981", "#34D399")
            startLiveBtn.setTextColor(Color.parseColor("#00141A"))
        } else {
            startLiveBtn.isEnabled = false
            startLiveBtn.text = "CONNECTED - WAITING FOR HOST TO START..."
            startLiveBtn.background = panelBg("#334155", "#64748B")
            startLiveBtn.setTextColor(Color.WHITE)
        }
    }

    private fun launchLiveArena(mode: GameMode, code: String) {
        if (launchedIntoArena) return
        launchedIntoArena = true
        lanScanner?.stop()
        val intent = Intent(this, ArCombatActivity::class.java).apply {
            putExtra("IS_LIVE_MULTIPLAYER", true)
            putExtra("GAME_MODE", mode.name)
            putExtra("PLAYER_NAME", nameInput.text.toString().ifBlank { "AGENT" }.uppercase())
            putExtra("PLAYER_TEAM", (MultiplayerSessionHolder.client?.localTeam ?: selectedTeam).name)
            putExtra("ROOM_CODE", code)
        }
        startActivity(intent)
    }

    override fun onResume() {
        super.onResume()
        launchedIntoArena = false
        refreshStaticUi()
    }

    override fun onDestroy() {
        super.onDestroy()
        lanScanner?.stop()
    }

    private fun refreshStaticUi() {
        val isTeam = selectedMode == GameMode.SQUAD_TEAM_3V3
        teamModeBtn.background = panelBg(if (isTeam) "#00E5FF" else "#1E293B", "#00F0FF")
        teamModeBtn.setTextColor(Color.parseColor(if (isTeam) "#00141A" else "#CBD5E1"))
        ffaModeBtn.background = panelBg(if (!isTeam) "#00E5FF" else "#1E293B", "#00F0FF")
        ffaModeBtn.setTextColor(Color.parseColor(if (!isTeam) "#00141A" else "#CBD5E1"))

        sameRoomBtn.background = panelBg(if (!remoteArenaMode) "#10B981" else "#1E293B", "#10B981")
        sameRoomBtn.setTextColor(Color.parseColor(if (!remoteArenaMode) "#00141A" else "#CBD5E1"))
        remoteArenaBtn.background = panelBg(if (remoteArenaMode) "#10B981" else "#1E293B", "#10B981")
        remoteArenaBtn.setTextColor(Color.parseColor(if (remoteArenaMode) "#00141A" else "#CBD5E1"))

        blueBtn.isEnabled = isTeam
        redBtn.isEnabled = isTeam
        blueBtn.alpha = if (isTeam) 1f else 0.35f
        redBtn.alpha = if (isTeam) 1f else 0.35f
        blueBtn.background = panelBg(if (selectedTeam == TeamSide.BLUE) "#2563EB" else "#1E293B", "#60A5FA")
        redBtn.background = panelBg(if (selectedTeam == TeamSide.RED) "#DC2626" else "#1E293B", "#F87171")
    }

    private fun makeBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(16, 12, 16, 12)
            background = panelBg(bgHex, "#475569")
            setOnClickListener { onClick() }
        }
    }

    private fun panelBg(bgHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            setStroke(2, Color.parseColor(strokeHex))
            cornerRadius = 14f
        }
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
