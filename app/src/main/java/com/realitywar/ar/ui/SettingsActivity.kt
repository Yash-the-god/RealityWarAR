package com.realitywar.ar.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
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
import com.realitywar.ar.data.AimSensitivityMode
import com.realitywar.ar.data.GameSettingsStore
import com.realitywar.ar.hardware.GraphicsProfile
import com.realitywar.ar.hardware.LocationDiscoveryHelper

class SettingsActivity : AppCompatActivity() {

    private lateinit var gfxStatus: TextView
    private lateinit var aimStatus: TextView
    private lateinit var audioStatus: TextView
    private lateinit var depthStatus: TextView
    private lateinit var locStatus: TextView

    private val locationPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            GameSettingsStore.setLocationTagEnabled(this, granted)
            refreshUi()
            if (!granted) {
                Toast.makeText(this, "Location kept private (OFF).", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()
        GameSettingsStore.load(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060A14"))
            setPadding(30, 16, 30, 16)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 12)
        }
        val title = TextView(this).apply {
            text = "SYSTEM SETTINGS, GRAPHICS PROFILES & PRIVACY"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val backBtn = makeBtn("BACK", "#1E293B", "#FFFFFF") { finish() }
        topBar.addView(title)
        topBar.addView(backBtn)
        root.addView(topBar)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
            background = panelBg("#0F172A", "#1E3A5F")
        }

        // 1. Graphics Profile
        gfxStatus = label("")
        val gfxRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in GraphicsProfile.values()) {
            gfxRow.addView(makeBtn(p.name, "#1E293B", "#00F0FF") {
                GameSettingsStore.setGraphicsProfile(this, p)
                refreshUi()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        }

        // 2. Aim Sensitivity
        aimStatus = label("")
        val aimRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in AimSensitivityMode.values()) {
            aimRow.addView(makeBtn(m.label, "#1E293B", "#FACC15") {
                GameSettingsStore.setAimSensitivity(this, m)
                refreshUi()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        }

        // 3. Audio & Haptics
        audioStatus = label("")
        val audioRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        audioRow.addView(makeBtn("TOGGLE SFX", "#1E293B", "#4ADE80") {
            GameSettingsStore.setSfxEnabled(this, !GameSettingsStore.sfxEnabled)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 })
        audioRow.addView(makeBtn("VOL -", "#1E293B", "#FFFFFF") {
            GameSettingsStore.setMasterVolume(this, GameSettingsStore.masterVolume - 0.15f)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f).apply { rightMargin = 8 })
        audioRow.addView(makeBtn("VOL +", "#1E293B", "#FFFFFF") {
            GameSettingsStore.setMasterVolume(this, GameSettingsStore.masterVolume + 0.15f)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f).apply { rightMargin = 8 })
        audioRow.addView(makeBtn("TOGGLE HAPTICS", "#1E293B", "#00F0FF") {
            GameSettingsStore.setHapticsEnabled(this, !GameSettingsStore.hapticsEnabled)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        // 4. ARCore Depth Occlusion
        depthStatus = label("")
        val depthBtn = makeBtn("TOGGLE ARCORE REAL-WORLD DEPTH OCCLUSION", "#1E293B", "#00F0FF") {
            GameSettingsStore.setDepthOcclusionEnabled(this, !GameSettingsStore.depthOcclusionEnabled)
            refreshUi()
        }

        // 5. Optional Coarse Location Privacy Toggle
        locStatus = label("")
        val locBtn = makeBtn("TOGGLE OPTIONAL COARSE LOCATION DISCOVERY (PRIVACY SAFE)", "#1E293B", "#FACC15") {
            if (GameSettingsStore.locationTagEnabled) {
                GameSettingsStore.setLocationTagEnabled(this, false)
                refreshUi()
            } else {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    GameSettingsStore.setLocationTagEnabled(this, true)
                    refreshUi()
                } else {
                    locationPermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
            }
        }

        content.addView(gfxStatus)
        content.addView(gfxRow)
        content.addView(aimStatus)
        content.addView(aimRow)
        content.addView(audioStatus)
        content.addView(audioRow)
        content.addView(depthStatus)
        content.addView(depthBtn)
        content.addView(locStatus)
        content.addView(locBtn)

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
        refreshUi()
    }

    private fun refreshUi() {
        gfxStatus.text = "GRAPHICS & THERMAL PROFILE: ${GameSettingsStore.graphicsProfile.name}"
        aimStatus.text = "\nAIM SMOOTHING SENSITIVITY: ${GameSettingsStore.aimSensitivity.label}"
        val volPct = (GameSettingsStore.masterVolume * 100).toInt()
        audioStatus.text = "\nSPATIAL 3D AUDIO: ${if (GameSettingsStore.sfxEnabled) "ON ($volPct%)" else "MUTED"}  |  HAPTICS: ${if (GameSettingsStore.hapticsEnabled) "ON" else "OFF"}"
        depthStatus.text = "\nARCORE DEPTH OCCLUSION (WALLS HIDE DRONES): ${if (GameSettingsStore.depthOcclusionEnabled) "ENABLED (AUTO-FALLBACK)" else "DISABLED"}"
        locStatus.text = "\nNEARBY LOCATION INTELLIGENCE: ${LocationDiscoveryHelper.getCoarseZoneTag(this)}"
    }

    private fun label(txt: String): TextView = TextView(this).apply {
        text = txt
        textSize = 12f
        typeface = Typeface.MONOSPACE
        setTextColor(Color.parseColor("#E2E8F0"))
        setPadding(0, 6, 0, 6)
    }

    private fun makeBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(14, 12, 14, 12)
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
