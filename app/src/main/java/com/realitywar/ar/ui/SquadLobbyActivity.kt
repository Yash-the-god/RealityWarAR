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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.WeaponRepository
import kotlin.random.Random

class SquadLobbyActivity : AppCompatActivity() {

    private var selectedMode = GameMode.SQUAD_TEAM_3V3
    private var selectedTeam = TeamSide.BLUE
    private var playerCount = 6

    private lateinit var teamModeBtn: Button
    private lateinit var ffaModeBtn: Button
    private lateinit var blueBtn: Button
    private lateinit var redBtn: Button
    private lateinit var countLabel: TextView
    private lateinit var weaponLabel: TextView
    private lateinit var rosterText: TextView
    private lateinit var nameInput: EditText
    private lateinit var roomInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060A14"))
            setPadding(32, 18, 32, 18)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 12)
        }
        val title = TextView(this).apply {
            text = "SQUAD MULTIPLAYER COMMAND (2-6P | 500 HP)"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val backBtn = makeBtn("BACK", "#1E293B", "#FFFFFF") { finish() }
        topBar.addView(title)
        topBar.addView(backBtn)
        root.addView(topBar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            background = panelBg("#0F172A", "#1E3A5F")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply {
                rightMargin = 18
            }
        }

        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 18, 22, 18)
        }

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        teamModeBtn = makeBtn("TEAM BATTLE (3v3)", "#00E5FF", "#00141A") {
            selectedMode = GameMode.SQUAD_TEAM_3V3
            refreshUi()
        }
        ffaModeBtn = makeBtn("FREE FOR ALL (INDIVIDUAL)", "#1E293B", "#CBD5E1") {
            selectedMode = GameMode.SQUAD_FFA
            refreshUi()
        }
        modeRow.addView(teamModeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 10 })
        modeRow.addView(ffaModeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 12)
        }
        nameInput = EditText(this).apply {
            setText("YASH-PRO")
            hint = "CALLSIGN"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(16, 10, 16, 10)
            background = panelBg("#1E293B", "#334155")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f).apply { rightMargin = 10 }
        }
        roomInput = EditText(this).apply {
            setText(Random.nextInt(1000, 9999).toString())
            hint = "ROOM CODE"
            setTextColor(Color.parseColor("#FACC15"))
            setHintTextColor(Color.GRAY)
            setPadding(16, 10, 16, 10)
            background = panelBg("#1E293B", "#334155")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f)
        }
        inputRow.addView(nameInput)
        inputRow.addView(roomInput)

        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 4, 0, 10)
        }
        val minusBtn = makeBtn(" - ", "#1E293B", "#00F0FF") {
            playerCount = (playerCount - 1).coerceAtLeast(2)
            refreshUi()
        }
        countLabel = TextView(this).apply {
            textSize = 13.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val plusBtn = makeBtn(" + ", "#1E293B", "#00F0FF") {
            playerCount = (playerCount + 1).coerceAtMost(6)
            refreshUi()
        }
        sizeRow.addView(minusBtn)
        sizeRow.addView(countLabel)
        sizeRow.addView(plusBtn)

        val teamRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        blueBtn = makeBtn("JOIN ALPHA BLUE", "#2563EB", "#FFFFFF") {
            selectedTeam = TeamSide.BLUE
            refreshUi()
        }
        redBtn = makeBtn("JOIN OMEGA RED", "#1E293B", "#FCA5A5") {
            selectedTeam = TeamSide.RED
            refreshUi()
        }
        teamRow.addView(blueBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 10 })
        teamRow.addView(redBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        left.addView(modeRow)
        left.addView(inputRow)
        left.addView(sizeRow)
        left.addView(teamRow)
        leftScroll.addView(left)

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 18, 22, 18)
            background = panelBg("#0F172A", "#1E3A5F")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
        }

        weaponLabel = TextView(this).apply {
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#00F0FF"))
            setPadding(0, 0, 0, 8)
        }

        rosterText = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#CBD5E1"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val armoryBtn = makeBtn("CHANGE GUN", "#1E293B", "#FACC15") {
            startActivity(Intent(this, LoadoutActivity::class.java))
        }
        val launchBtn = makeBtn("DEPLOY TO ARENA", "#10B981", "#00141A") {
            val intent = Intent(this, ArCombatActivity::class.java).apply {
                putExtra("GAME_MODE", selectedMode.name)
                putExtra("PLAYER_NAME", nameInput.text.toString().ifBlank { "AGENT" }.uppercase())
                putExtra("PLAYER_TEAM", selectedTeam.name)
                putExtra("TOTAL_PLAYERS", playerCount)
                putExtra("ROOM_CODE", roomInput.text.toString().ifBlank { "1001" })
            }
            startActivity(intent)
        }
        actionRow.addView(armoryBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f).apply { rightMargin = 10 })
        actionRow.addView(launchBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f))

        right.addView(weaponLabel)
        right.addView(rosterText)
        right.addView(actionRow)

        body.addView(leftScroll)
        body.addView(right)
        root.addView(body)
        setContentView(root)
        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        val isTeam = selectedMode == GameMode.SQUAD_TEAM_3V3
        teamModeBtn.background = panelBg(if (isTeam) "#00E5FF" else "#1E293B", "#00F0FF")
        teamModeBtn.setTextColor(Color.parseColor(if (isTeam) "#00141A" else "#CBD5E1"))
        ffaModeBtn.background = panelBg(if (!isTeam) "#00E5FF" else "#1E293B", "#00F0FF")
        ffaModeBtn.setTextColor(Color.parseColor(if (!isTeam) "#00141A" else "#CBD5E1"))

        blueBtn.isEnabled = isTeam
        redBtn.isEnabled = isTeam
        blueBtn.alpha = if (isTeam) 1f else 0.35f
        redBtn.alpha = if (isTeam) 1f else 0.35f
        blueBtn.background = panelBg(if (selectedTeam == TeamSide.BLUE) "#2563EB" else "#1E293B", "#60A5FA")
        redBtn.background = panelBg(if (selectedTeam == TeamSide.RED) "#DC2626" else "#1E293B", "#F87171")

        countLabel.text = "COMBATANTS: $playerCount PLAYERS"
        val w = WeaponRepository.getSelected()
        weaponLabel.text = "EQUIPPED: ${w.name} [${w.rangeClass.badge}]"

        rosterText.text = buildString {
            appendLine("=== MATCH BRIEFING ===")
            appendLine("Mode     : ${selectedMode.label}")
            appendLine("Health   : 500 HP (3s Auto-Respawn)")
            appendLine("Duration : 3:00 Tactical Arena")
            if (isTeam) {
                val perTeam = playerCount / 2
                appendLine("Teams    : ALPHA BLUE ($perTeam) vs OMEGA RED (${playerCount - perTeam})")
                appendLine("Your Side: ${selectedTeam.name}")
            } else {
                appendLine("Rules    : Individual FFA ($playerCount Combatants)")
            }
            appendLine("")
            appendLine("NOTE: 3D Squad Bots active now.")
            appendLine("Build #2 adds real Wi-Fi LAN + Cloud Multi-Phone Sync!")
        }
    }

    private fun makeBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(18, 14, 18, 14)
            background = panelBg(bgHex, "#475569")
            setOnClickListener { onClick() }
        }
    }

    private fun panelBg(bgHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            setStroke(2, Color.parseColor(strokeHex))
            cornerRadius = 16f
        }
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
