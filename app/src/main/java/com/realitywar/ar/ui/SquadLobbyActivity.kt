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
import com.realitywar.ar.net.CloudPlayer
import com.realitywar.ar.net.CloudRoomSnapshot
import com.realitywar.ar.net.OnlineSquadSession
import com.realitywar.ar.net.ShirtColorTag
import com.realitywar.ar.ui.cyber.CyberMatrixBackgroundView
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.ui.cyber.CyberPanelDrawable
import com.realitywar.ar.ui.cyber.CyberWidgets
import java.util.UUID

class SquadLobbyActivity : AppCompatActivity(), CloudMatchListener {

    private var selectedMode = MatchMode.TEAM_3V3
    private var selectedTeam = "BLUE"
    private var selectedShirt = ShirtColorTag.AUTO
    private var activeTab = "CREATE"
    private var launchedArena = false
    private lateinit var persistentDeviceId: String

    private lateinit var nameEdit: EditText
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
    private lateinit var bigCodeHeader: TextView
    private lateinit var bigCodeText: TextView
    private lateinit var shareButtonsRow: LinearLayout
    private lateinit var joinCodeInput: EditText

    private lateinit var statusLine: TextView
    private lateinit var slotsGridContainer: LinearLayout
    private lateinit var startMatchBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val sp = getSharedPreferences("rw_device_identity", Context.MODE_PRIVATE)
        persistentDeviceId = sp.getString("dev_id", null) ?: run {
            val id = "D" + UUID.randomUUID().toString().replace("-", "").take(7)
            sp.edit().putString("dev_id", id).apply()
            id
        }

        val profile = PlayerProfileStore.loadProfile(this)

        val rootFrame = FrameLayout(this)
        rootFrame.addView(CyberMatrixBackgroundView(this))

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 10, 24, 10)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(14, 6, 14, 6)
            background = CyberPanelDrawable(CyberPalette.GLASS_DARK, CyberPalette.NEON_GREEN, 14f, 2f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 }
        }

        topBar.addView(TextView(this).apply {
            text = "v8.1 SQUAD // "
            textSize = 13.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GREEN)
        })

        nameEdit = EditText(this).apply {
            setText(profile.callsign)
            hint = "YOUR NAME"
            textSize = 13.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GOLD)
            setHintTextColor(CyberPalette.TEXT_MUTED)
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setPadding(12, 6, 12, 6)
            background = CyberPanelDrawable(Color.parseColor("#CC04101C"), CyberPalette.NEON_GOLD, 8f, 1.8f, false)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 }
        }
        topBar.addView(nameEdit)

        topBar.addView(
            CyberWidgets.createChipButton(this, "SAVE NAME", CyberPalette.NEON_CYAN) {
                val nm = currentCallsign()
                PlayerProfileStore.saveCallsign(this, nm)
                syncLocalProfileToRoom()
                Toast.makeText(this, "Name saved: $nm", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 8 }
        )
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

        // === LEFT PANEL ===
        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_CYAN, 20f, 2.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.02f).apply {
                rightMargin = 14
            }
        }
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
        }

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        tabCreateBtn = CyberWidgets.createChipButton(this, "1. CREATE ROOM", CyberPalette.NEON_GREEN, true) {
            activeTab = "CREATE"; refreshUi()
        }
        tabJoinBtn = CyberWidgets.createChipButton(this, "2. JOIN CODE", CyberPalette.NEON_CYAN, false) {
            activeTab = "JOIN"; refreshUi()
        }
        tabRow.addView(tabCreateBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        tabRow.addView(tabJoinBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        leftCol.addView(tabRow)

        shirtCycleBtn = CyberWidgets.createChipButton(this, "SHIRT TAG: ANY SHIRT", CyberPalette.NEON_GOLD) {
            val vals = ShirtColorTag.values()
            selectedShirt = vals[(selectedShirt.ordinal + 1) % vals.size]
            syncLocalProfileToRoom()
            refreshUi()
        }
        leftCol.addView(shirtCycleBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 })

        // --- CREATE PANE ---
        createPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        modeTeamBtn = CyberWidgets.createChipButton(this, "TEAM 3v3", CyberPalette.NEON_CYAN, true) {
            selectedMode = MatchMode.TEAM_3V3; refreshUi()
        }
        modeFfaBtn = CyberWidgets.createChipButton(this, "FREE FOR ALL", CyberPalette.NEON_CYAN, false) {
            selectedMode = MatchMode.FFA; refreshUi()
        }
        modeRow.addView(modeTeamBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        modeRow.addView(modeFfaBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        createPane.addView(modeRow)

        val createNowBtn = CyberWidgets.createChipButton(this, "CREATE 4G/5G ROOM (NO HOTSPOT)", CyberPalette.NEON_GREEN, true) {
            startCloudHostRoom()
        }
        createPane.addView(createNowBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 })

        bigCodeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(12, 10, 12, 10)
            background = CyberPanelDrawable(Color.parseColor("#CC042014"), CyberPalette.NEON_GREEN, 14f, 2.4f)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 6 }
        }
        bigCodeHeader = TextView(this).apply {
            text = "CONNECTING TO 4G/5G SERVER..."
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_GOLD)
        }
        bigCodeText = TextView(this).apply {
            text = "WAIT..."
            textSize = 30f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GOLD)
            letterSpacing = 0.25f
            setPadding(0, 2, 0, 6)
        }
        shareButtonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        shareButtonsRow.addView(CyberWidgets.createChipButton(this, "COPY", CyberPalette.NEON_CYAN) {
            val code = OnlineSquadSession.engine?.roomCode ?: return@createChipButton
            if (code.isBlank()) return@createChipButton
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("RealityWarCode", code))
            Toast.makeText(this, "Room Code $code copied!", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        shareButtonsRow.addView(CyberWidgets.createChipButton(this, "WHATSAPP", CyberPalette.NEON_GREEN) {
            val code = OnlineSquadSession.engine?.roomCode ?: return@createChipButton
            if (code.isBlank()) return@createChipButton
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "Join my Reality War AR (v8.1) Match!\nMode: ${selectedMode.label}\nRoom Code: $code\n(Works on 4G/5G — No Hotspot!)")
            }
            startActivity(Intent.createChooser(shareIntent, "Share Room Code"))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bigCodeCard.addView(bigCodeHeader)
        bigCodeCard.addView(bigCodeText)
        bigCodeCard.addView(shareButtonsRow)
        createPane.addView(bigCodeCard)
        leftCol.addView(createPane)

        // --- JOIN PANE ---
        joinPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val joinRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        joinCodeInput = EditText(this).apply {
            hint = "e.g. E4829"
            textSize = 20f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GOLD)
            setHintTextColor(CyberPalette.TEXT_MUTED)
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setPadding(10, 10, 10, 10)
            background = CyberPanelDrawable(Color.parseColor("#CC04101C"), CyberPalette.NEON_GOLD, 12f, 2f, false)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f).apply { rightMargin = 8 }
        }
        joinRow.addView(joinCodeInput)
        joinRow.addView(CyberWidgets.createChipButton(this, "JOIN LIVE", CyberPalette.NEON_GREEN, true) {
            joinCloudRoom(joinCodeInput.text.toString())
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f))
        joinPane.addView(joinRow)
        joinPane.addView(TextView(this).apply {
            text = "• Enter exact code from Host (e.g. E4829 or H4829)\n• Both phones must have 4G/5G internet & v8.1!\n• Auto-Retry Join + 1.1.1.1 DNS-over-HTTPS built-in"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_DIM)
        })
        leftCol.addView(joinPane)

        val botsBtn = CyberWidgets.createChipButton(this, "PLAY OFFLINE ELIMINATION BOTS (6P)", CyberPalette.TEXT_DIM) {
            OnlineSquadSession.clear()
            val nm = currentCallsign()
            PlayerProfileStore.saveCallsign(this, nm)
            val gm = if (selectedMode == MatchMode.TEAM_3V3) GameMode.SQUAD_TEAM_3V3 else GameMode.SQUAD_FFA
            startActivity(Intent(this, ArCombatActivity::class.java).apply {
                putExtra("IS_LIVE_MULTIPLAYER", false)
                putExtra("GAME_MODE", gm.name)
                putExtra("PLAYER_NAME", nm)
                putExtra("PLAYER_TEAM", if (selectedTeam == "RED") TeamSide.RED.name else TeamSide.BLUE.name)
                putExtra("TOTAL_PLAYERS", 6)
                putExtra("ROOM_CODE", "BOTS")
            })
        }
        leftCol.addView(botsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 10 })
        leftScroll.addView(leftCol)

        // === RIGHT PANEL: 6-SLOT PLAYER CARDS ===
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_GREEN, 20f, 2.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
        }

        statusLine = TextView(this).apply {
            text = "v8.1 READY // CREATE OR JOIN 4G/5G ROOM"
            textSize = 11f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GREEN)
            setPadding(0, 0, 0, 6)
        }

        val teamRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
        }
        teamBlueBtn = CyberWidgets.createChipButton(this, "TEAM ALPHA BLUE", CyberPalette.NEON_CYAN, true) {
            selectedTeam = "BLUE"
            syncLocalProfileToRoom()
            refreshUi()
        }
        teamRedBtn = CyberWidgets.createChipButton(this, "TEAM OMEGA RED", CyberPalette.NEON_RED, false) {
            selectedTeam = "RED"
            syncLocalProfileToRoom()
            refreshUi()
        }
        teamRow.addView(teamBlueBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        teamRow.addView(teamRedBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        slotsGridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        startMatchBtn = CyberWidgets.createChipButton(this, "CREATE OR JOIN A ROOM FIRST", CyberPalette.TEXT_MUTED) {
            val eng = OnlineSquadSession.engine ?: return@createChipButton
            if (eng.isHost && eng.isRoomLive) eng.startMatchAsHost()
        }
        startMatchBtn.isEnabled = false

        rightCol.addView(statusLine)
        rightCol.addView(teamRow)
        rightCol.addView(slotsGridContainer)
        rightCol.addView(startMatchBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 })

        body.addView(leftScroll)
        body.addView(rightCol)
        mainCol.addView(body)
        rootFrame.addView(mainCol)
        setContentView(rootFrame)

        renderPlayerSlotCards(emptyList())
        refreshUi()
    }

    private fun currentCallsign(): String {
        val raw = nameEdit.text.toString().trim().uppercase().replace(Regex("[^A-Z0-9_-]"), "").take(12)
        return raw.ifBlank { "AGENT" }
    }

    private fun renderPlayerSlotCards(players: List<CloudPlayer>) {
        slotsGridContainer.removeAllViews()
        for (row in 0 until 2) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    if (row == 0) bottomMargin = 8
                }
            }
            for (col in 0 until 3) {
                val slotIdx = row * 3 + col
                val p = players.getOrNull(slotIdx)
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(8, 8, 8, 8)
                    val borderCol = when {
                        p == null -> Color.parseColor("#334155")
                        p.team == "BLUE" -> CyberPalette.NEON_CYAN
                        p.team == "RED" -> CyberPalette.NEON_RED
                        else -> CyberPalette.NEON_GREEN
                    }
                    val fillCol = if (p != null) Color.parseColor("#CC091D2C") else Color.parseColor("#66040D16")
                    background = CyberPanelDrawable(fillCol, borderCol, 12f, 2f, accentCorners = p != null)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (col < 2) rightMargin = 8
                    }
                }
                if (p != null) {
                    val roleTag = if (p.isHost) "HOST" else if (selectedMode == MatchMode.TEAM_3V3) p.team else "READY"
                    val wShort = WeaponRepository.byId(p.weaponId).name.substringBefore(" ")
                    card.addView(TextView(this).apply {
                        text = "0${slotIdx + 1}  [$roleTag]"
                        textSize = 9.5f
                        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                        setTextColor(if (p.isHost) CyberPalette.NEON_GOLD else CyberPalette.NEON_GREEN)
                    })
                    card.addView(TextView(this).apply {
                        text = p.name
                        textSize = 13f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        setPadding(0, 3, 0, 3)
                    })
                    card.addView(TextView(this).apply {
                        text = "$wShort • 500HP"
                        textSize = 9.5f
                        typeface = Typeface.MONOSPACE
                        setTextColor(CyberPalette.TEXT_DIM)
                    })
                } else {
                    card.addView(TextView(this).apply {
                        text = "+ SLOT 0${slotIdx + 1}"
                        textSize = 11f
                        typeface = Typeface.MONOSPACE
                        setTextColor(CyberPalette.TEXT_MUTED)
                    })
                    card.addView(TextView(this).apply {
                        text = "OPEN"
                        textSize = 9.5f
                        typeface = Typeface.MONOSPACE
                        setTextColor(Color.parseColor("#475569"))
                    })
                }
                rowLayout.addView(card)
            }
            slotsGridContainer.addView(rowLayout)
        }
    }

    private fun startCloudHostRoom() {
        val nm = currentCallsign()
        PlayerProfileStore.saveCallsign(this, nm)
        OnlineSquadSession.clear()

        val engine = CloudMatchEngine(
            localName = nm,
            localWeaponId = WeaponRepository.selectedWeaponId,
            localTeam = selectedTeam,
            localShirtColor = selectedShirt,
            persistentDeviceId = persistentDeviceId,
            appContext = applicationContext
        )
        engine.listener = this
        OnlineSquadSession.engine = engine
        engine.createOnlineRoom(selectedMode)

        // Never show a fake code before server confirms LIVE!
        bigCodeHeader.text = "CONNECTING TO 4G/5G CLOUD..."
        bigCodeHeader.setTextColor(CyberPalette.NEON_GOLD)
        bigCodeText.text = "..."
        shareButtonsRow.visibility = View.GONE
        bigCodeCard.visibility = View.VISIBLE
        statusLine.text = "CONNECTING TO 4G/5G CLOUD SERVER..."
        statusLine.setTextColor(CyberPalette.NEON_GOLD)
    }

    private fun joinCloudRoom(rawCode: String) {
        val code = rawCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (code.length < 4) {
            Toast.makeText(this, "Enter Host's Room Code (e.g. E4829)!", Toast.LENGTH_SHORT).show()
            return
        }
        val nm = currentCallsign()
        PlayerProfileStore.saveCallsign(this, nm)
        OnlineSquadSession.clear()

        val engine = CloudMatchEngine(
            localName = nm,
            localWeaponId = WeaponRepository.selectedWeaponId,
            localTeam = selectedTeam,
            localShirtColor = selectedShirt,
            persistentDeviceId = persistentDeviceId,
            appContext = applicationContext
        )
        engine.listener = this
        OnlineSquadSession.engine = engine
        engine.joinOnlineRoom(code)

        statusLine.text = "CONNECTING & JOINING [${engine.roomCode}]..."
        statusLine.setTextColor(CyberPalette.NEON_GOLD)
    }

    private fun syncLocalProfileToRoom() {
        val eng = OnlineSquadSession.engine ?: return
        eng.updateLocalLobbyChoices(currentCallsign(), selectedTeam, WeaponRepository.selectedWeaponId, selectedShirt)
    }

    override fun onConnectionStatus(status: String, connected: Boolean) {
        runOnUiThread {
            val eng = OnlineSquadSession.engine
            statusLine.text = status
            statusLine.setTextColor(
                when {
                    status.contains("NO INTERNET", true) -> CyberPalette.NEON_RED
                    connected -> CyberPalette.NEON_GREEN
                    else -> CyberPalette.NEON_GOLD
                }
            )
            if (eng != null && eng.isHost && eng.isRoomLive && eng.roomCode.isNotEmpty()) {
                bigCodeHeader.text = "ROOM LIVE! SHARE THIS EXACT CODE:"
                bigCodeHeader.setTextColor(CyberPalette.NEON_GREEN)
                bigCodeText.text = eng.roomCode
                shareButtonsRow.visibility = View.VISIBLE
                bigCodeCard.visibility = View.VISIBLE
            }
        }
    }

    override fun onRoomSnapshot(snapshot: CloudRoomSnapshot) {
        runOnUiThread {
            val eng = OnlineSquadSession.engine ?: return@runOnUiThread
            selectedMode = try { MatchMode.valueOf(snapshot.mode) } catch (_: Exception) { MatchMode.TEAM_3V3 }
            if (eng.isHost && snapshot.roomCode.isNotEmpty()) {
                bigCodeHeader.text = "ROOM LIVE! SHARE THIS EXACT CODE:"
                bigCodeHeader.setTextColor(CyberPalette.NEON_GREEN)
                bigCodeText.text = snapshot.roomCode
                shareButtonsRow.visibility = View.VISIBLE
                bigCodeCard.visibility = View.VISIBLE
            } else if (!eng.isHost) {
                statusLine.text = "JOINED ROOM [${snapshot.roomCode}] (${snapshot.players.size}/6) • PING ${eng.pingMs}ms"
                statusLine.setTextColor(CyberPalette.NEON_GREEN)
            }
            renderPlayerSlotCards(snapshot.players)

            if (eng.isHost) {
                startMatchBtn.isEnabled = true
                startMatchBtn.text = "START LIVE AR BATTLE (${snapshot.players.size} / 6)"
                startMatchBtn.setTextColor(Color.parseColor("#02080E"))
                startMatchBtn.background = CyberPanelDrawable(CyberPalette.NEON_GREEN, CyberPalette.NEON_GREEN, 14f, 2f, false)
            } else {
                startMatchBtn.isEnabled = false
                startMatchBtn.text = "JOINED! WAITING FOR HOST TO START..."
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
            val gm = if (mode == MatchMode.TEAM_3V3) GameMode.SQUAD_TEAM_3V3 else GameMode.SQUAD_FFA
            startActivity(Intent(this, ArCombatActivity::class.java).apply {
                putExtra("IS_LIVE_MULTIPLAYER", true)
                putExtra("GAME_MODE", gm.name)
                putExtra("PLAYER_NAME", currentCallsign())
                putExtra("PLAYER_TEAM", selectedTeam)
                putExtra("ROOM_CODE", eng.roomCode)
            })
        }
    }

    override fun onMatchOver(winnerText: String, snapshot: CloudRoomSnapshot) = Unit

    override fun onPingUpdated(pingMs: Int) {
        runOnUiThread {
            val code = OnlineSquadSession.engine?.roomCode ?: ""
            statusLine.text = "JOINED [$code] • 4G/5G LIVE • PING ${pingMs}ms"
            statusLine.setTextColor(CyberPalette.NEON_GREEN)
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

        shirtCycleBtn.text = "SHIRT TAG: ${selectedShirt.label} (TAP TO CHANGE)"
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
