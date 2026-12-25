package com.realitywar.ar.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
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
import com.realitywar.ar.hardware.HardwareAudit
import com.realitywar.ar.hardware.LocationDiscoveryHelper
import com.realitywar.ar.ui.cyber.CyberMatrixBackgroundView
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.ui.cyber.CyberPanelDrawable
import com.realitywar.ar.ui.cyber.CyberWidgets

class SettingsActivity : AppCompatActivity() {

    private lateinit var gfxStatus: TextView
    private lateinit var aimStatus: TextView
    private lateinit var audioStatus: TextView
    private lateinit var depthStatus: TextView
    private lateinit var locStatus: TextView
    private lateinit var hardwareAuditView: TextView

    private val locationPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            GameSettingsStore.setLocationTagEnabled(this, granted)
            refreshUi()
            if (!granted) Toast.makeText(this, "Location kept private (OFF).", Toast.LENGTH_SHORT).show()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()
        GameSettingsStore.load(this)

        val rootFrame = FrameLayout(this)
        rootFrame.addView(CyberMatrixBackgroundView(this))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 14, 28, 14)
        }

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
            text = "SYSTEM SETTINGS  //  GRAPHICS  //  HARDWARE DIAGNOSTICS"
            textSize = 15.5f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(CyberPalette.NEON_GREEN)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(CyberWidgets.createChipButton(this, "BACK", CyberPalette.NEON_RED) { finish() })
        root.addView(topBar)

        val cols = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Left: Interactive Settings
        val leftScroll = ScrollView(this).apply {
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_CYAN, 18f, 2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.2f).apply { rightMargin = 14 }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
        }

        gfxStatus = label("")
        val gfxRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in GraphicsProfile.values()) {
            gfxRow.addView(CyberWidgets.createChipButton(this, p.name, CyberPalette.NEON_CYAN) {
                GameSettingsStore.setGraphicsProfile(this, p)
                refreshUi()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 })
        }

        aimStatus = label("")
        val aimRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in AimSensitivityMode.values()) {
            aimRow.addView(CyberWidgets.createChipButton(this, m.label, CyberPalette.NEON_GOLD) {
                GameSettingsStore.setAimSensitivity(this, m)
                refreshUi()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 })
        }

        audioStatus = label("")
        val audioRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        audioRow.addView(CyberWidgets.createChipButton(this, "SFX ON/OFF", CyberPalette.NEON_GREEN) {
            GameSettingsStore.setSfxEnabled(this, !GameSettingsStore.sfxEnabled)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 })
        audioRow.addView(CyberWidgets.createChipButton(this, "VOL -", CyberPalette.TEXT_PRIMARY) {
            GameSettingsStore.setMasterVolume(this, GameSettingsStore.masterVolume - 0.15f)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f).apply { rightMargin = 6 })
        audioRow.addView(CyberWidgets.createChipButton(this, "VOL +", CyberPalette.TEXT_PRIMARY) {
            GameSettingsStore.setMasterVolume(this, GameSettingsStore.masterVolume + 0.15f)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f).apply { rightMargin = 6 })
        audioRow.addView(CyberWidgets.createChipButton(this, "HAPTICS", CyberPalette.NEON_CYAN) {
            GameSettingsStore.setHapticsEnabled(this, !GameSettingsStore.hapticsEnabled)
            refreshUi()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f))

        depthStatus = label("")
        val depthBtn = CyberWidgets.createChipButton(this, "TOGGLE EXPERIMENTAL DEPTH X-RAY OCCLUSION", CyberPalette.NEON_CYAN) {
            GameSettingsStore.setDepthOcclusionEnabled(this, !GameSettingsStore.depthOcclusionEnabled)
            refreshUi()
        }

        locStatus = label("")
        val locBtn = CyberWidgets.createChipButton(this, "TOGGLE COARSE LOCATION TAG (PRIVACY SAFE)", CyberPalette.NEON_GOLD) {
            if (GameSettingsStore.locationTagEnabled) {
                GameSettingsStore.setLocationTagEnabled(this, false)
                refreshUi()
            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                GameSettingsStore.setLocationTagEnabled(this, true)
                refreshUi()
            } else {
                locationPermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }

        content.addView(gfxStatus); content.addView(gfxRow)
        content.addView(aimStatus); content.addView(aimRow)
        content.addView(audioStatus); content.addView(audioRow)
        content.addView(depthStatus); content.addView(depthBtn)
        content.addView(locStatus); content.addView(locBtn)
        leftScroll.addView(content)

        // Right: Live Device Hardware Audit Panel (Moved neatly out of Main Menu)
        val rightScroll = ScrollView(this).apply {
            background = CyberPanelDrawable(CyberPalette.GLASS_PANEL, CyberPalette.NEON_GREEN, 18f, 2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f)
        }
        hardwareAuditView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(CyberPalette.NEON_GREEN)
            setPadding(18, 14, 18, 14)
        }
        rightScroll.addView(hardwareAuditView)

        cols.addView(leftScroll)
        cols.addView(rightScroll)
        root.addView(cols)
        rootFrame.addView(root)
        setContentView(rootFrame)
        refreshUi()
    }

    private fun refreshUi() {
        gfxStatus.text = "GRAPHICS PROFILE: ${GameSettingsStore.graphicsProfile.name}"
        aimStatus.text = "\nAIM SENSITIVITY: ${GameSettingsStore.aimSensitivity.label}"
        val volPct = (GameSettingsStore.masterVolume * 100).toInt()
        audioStatus.text = "\n3D SPATIAL AUDIO: ${if (GameSettingsStore.sfxEnabled) "ON ($volPct%)" else "MUTED"} | HAPTICS: ${if (GameSettingsStore.hapticsEnabled) "ON" else "OFF"}"
        depthStatus.text = "\nDEPTH OCCLUSION: ${if (GameSettingsStore.depthOcclusionEnabled) "ON (X-RAY BEHIND WALLS)" else "OFF (MAX ROBOT VISIBILITY)"}"
        locStatus.text = "\nLOCATION: ${LocationDiscoveryHelper.getCoarseZoneTag(this)}"
        hardwareAuditView.text = HardwareAudit.inspect(this).toFormattedText()
    }

    private fun label(txt: String) = TextView(this).apply {
        text = txt
        textSize = 11f
        typeface = Typeface.MONOSPACE
        setTextColor(CyberPalette.TEXT_PRIMARY)
        setPadding(0, 4, 0, 5)
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
