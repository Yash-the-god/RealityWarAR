package com.realitywar.ar.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.SkinRepository
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.data.GameSettingsStore
import com.realitywar.ar.data.PlayerProfileStore
import com.realitywar.ar.hardware.HardwareAudit
import com.realitywar.ar.hardware.LocationDiscoveryHelper

class MainMenuActivity : AppCompatActivity() {

    private lateinit var auditTextView: TextView
    private lateinit var agentBanner: TextView
    private var pendingAction: (() -> Unit)? = null

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                pendingAction?.invoke()
            } else {
                Toast.makeText(this, "Camera permission is required for AR Combat!", Toast.LENGTH_LONG).show()
            }
            pendingAction = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()
        GameSettingsStore.load(this)
        SkinRepository.activeSkinId = PlayerProfileStore.getSelectedSkinId(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#060A14"))
            setPadding(30, 16, 30, 16)
        }

        // Left Scrollable Command Column
        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.2f).apply {
                rightMargin = 20
            }
        }
        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "4.0"
        } catch (_: Exception) { "4.0" }

        val title = TextView(this).apply {
            text = "REALITY WAR AR"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            letterSpacing = 0.12f
        }

        val subtitle = TextView(this).apply {
            text = "OPERATION REALITY  |  v$versionName  |  500 HP ARENA"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 2, 0, 10)
        }

        agentBanner = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FACC15"))
            setPadding(16, 10, 16, 10)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#334155"))
                cornerRadius = 14f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 }
        }

        val soloBtn = createCyberButton("SOLO WAVE CAMPAIGN (ESCALATING AI)", "#00E5FF", "#00141A") {
            requireCameraThen {
                val p = PlayerProfileStore.loadProfile(this)
                startActivity(Intent(this, ArCombatActivity::class.java).apply {
                    putExtra("GAME_MODE", GameMode.SOLO_WAVES.name)
                    putExtra("PLAYER_NAME", p.callsign)
                })
            }
        }

        val squadBtn = createCyberButton("MULTIPLAYER SQUAD (2-6P TEAM 3v3 & FFA)", "#E11D48", "#FFFFFF") {
            requireCameraThen {
                startActivity(Intent(this, SquadLobbyActivity::class.java))
            }
        }

        val practiceBtn = createCyberButton("PRACTICE & AIM CALIBRATION RANGE", "#10B981", "#00141A") {
            requireCameraThen {
                val p = PlayerProfileStore.loadProfile(this)
                startActivity(Intent(this, ArCombatActivity::class.java).apply {
                    putExtra("GAME_MODE", GameMode.PRACTICE_RANGE.name)
                    putExtra("PLAYER_NAME", p.callsign)
                })
            }
        }

        val utilRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val armoryBtn = createCyberButton("EVO ARMORY", "#1E293B", "#FACC15") {
            startActivity(Intent(this, LoadoutActivity::class.java))
        }
        val profileBtn = createCyberButton("PROFILE & XP", "#1E293B", "#4ADE80") {
            startActivity(Intent(this, ProfileStatsActivity::class.java))
        }
        val settingsBtn = createCyberButton("SETTINGS", "#1E293B", "#00F0FF") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        utilRow.addView(armoryBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        utilRow.addView(profileBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        utilRow.addView(settingsBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        leftCol.addView(title)
        leftCol.addView(subtitle)
        leftCol.addView(agentBanner)
        leftCol.addView(soloBtn)
        leftCol.addView(spacer(8))
        leftCol.addView(squadBtn)
        leftCol.addView(spacer(8))
        leftCol.addView(practiceBtn)
        leftCol.addView(spacer(10))
        leftCol.addView(utilRow)
        leftScroll.addView(leftCol)

        // Right Column: Hardware Intelligence Audit
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.90f)
        }

        val auditScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#1E3A5F"))
                cornerRadius = 18f
            }
        }

        auditTextView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(Color.parseColor("#A5F3FC"))
            setPadding(18, 14, 18, 14)
        }
        auditScroll.addView(auditTextView)

        val refreshBtn = createCyberButton("REFRESH HARDWARE AUDIT", "#1E293B", "#00F0FF") {
            runHardwareAudit()
        }

        rightCol.addView(auditScroll)
        rightCol.addView(spacer(8))
        rightCol.addView(refreshBtn)

        root.addView(leftScroll)
        root.addView(rightCol)
        setContentView(root)
        runHardwareAudit()
    }

    override fun onResume() {
        super.onResume()
        GameSettingsStore.load(this)
        val p = PlayerProfileStore.loadProfile(this)
        SkinRepository.activeSkinId = p.selectedSkinId
        val w = WeaponRepository.getSelected()
        val s = SkinRepository.getActive()
        agentBanner.text = "${p.callsign} [LVL ${p.level} ${p.rankTitle}]  |  KILLS: ${p.totalKills}\n" +
            "GUN: ${w.name} (${s.name})  |  GFX: ${GameSettingsStore.graphicsProfile.name}"
        runHardwareAudit()
    }

    private fun runHardwareAudit() {
        val report = HardwareAudit.inspect(this)
        val loc = LocationDiscoveryHelper.getCoarseZoneTag(this)
        auditTextView.text = report.toFormattedText() + "\n$loc\nDepth Occl  : ${if (GameSettingsStore.depthOcclusionEnabled) "ON" else "OFF"}"
    }

    private fun requireCameraThen(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            pendingAction = action
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun createCyberButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(16, 13, 16, 13)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 14f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(px: Int): TextView = TextView(this).apply { layoutParams = LinearLayout.LayoutParams(1, px) }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
