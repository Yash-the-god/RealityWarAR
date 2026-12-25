package com.realitywar.ar.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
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
import com.realitywar.ar.ui.cyber.CyberMatrixBackgroundView
import com.realitywar.ar.ui.cyber.CyberPalette
import com.realitywar.ar.ui.cyber.CyberPanelDrawable
import com.realitywar.ar.ui.cyber.CyberWidgets
import com.realitywar.ar.ui.cyber.EvoWeaponHoloPreviewView

class MainMenuActivity : AppCompatActivity() {

    private lateinit var agentTagView: TextView
    private lateinit var xpBar: ProgressBar
    private lateinit var weaponTitleView: TextView
    private lateinit var weaponSpecsView: TextView
    private lateinit var holoPreview: EvoWeaponHoloPreviewView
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

        val rootFrame = FrameLayout(this)
        rootFrame.addView(CyberMatrixBackgroundView(this))

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(34, 18, 34, 18)
        }

        // === TOP CYBER COMMAND BAR ===
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20, 10, 20, 10)
            background = CyberPanelDrawable(
                fillColor = CyberPalette.GLASS_DARK,
                borderColor = CyberPalette.NEON_GREEN,
                cutSizePx = 16f,
                strokePx = 2f
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
        }

        val brandBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
        }
        brandBox.addView(TextView(this).apply {
            text = "REALITY WAR // AR"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(CyberPalette.NEON_GREEN)
            letterSpacing = 0.14f
        })
        agentTagView = TextView(this).apply {
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.NEON_CYAN)
        }
        xpBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(CyberPalette.NEON_GREEN)
            layoutParams = LinearLayout.LayoutParams(280, 10).apply { topMargin = 4 }
        }
        brandBox.addView(agentTagView)
        brandBox.addView(xpBar)

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        navRow.addView(
            CyberWidgets.createChipButton(this, "ARMORY", CyberPalette.NEON_GOLD) {
                startActivity(Intent(this, LoadoutActivity::class.java))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 10 }
        )
        navRow.addView(
            CyberWidgets.createChipButton(this, "PROFILE", CyberPalette.NEON_GREEN) {
                startActivity(Intent(this, ProfileStatsActivity::class.java))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = 10 }
        )
        navRow.addView(
            CyberWidgets.createChipButton(this, "SETTINGS", CyberPalette.NEON_CYAN) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        )

        topBar.addView(brandBox)
        topBar.addView(navRow)
        mainCol.addView(topBar)

        // === BODY: LEFT HOLOGRAPHIC WEAPON BAY  |  RIGHT PLAY MODES ===
        val bodyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Left: Interactive Holo Evo Weapon Preview
        val holoBay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
            background = CyberPanelDrawable(
                fillColor = CyberPalette.GLASS_PANEL,
                borderColor = CyberPalette.NEON_CYAN,
                cutSizePx = 26f,
                strokePx = 2.5f
            )
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.05f).apply {
                rightMargin = 20
            }
        }

        val bayTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weaponTitleView = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val cycleBtn = CyberWidgets.createChipButton(this, "NEXT GUN >", CyberPalette.NEON_GOLD) {
            WeaponRepository.cycleNext()
            refreshMenuState()
        }
        bayTop.addView(weaponTitleView)
        bayTop.addView(cycleBtn)

        holoPreview = EvoWeaponHoloPreviewView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnClickListener { startActivity(Intent(this@MainMenuActivity, LoadoutActivity::class.java)) }
        }

        weaponSpecsView = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(CyberPalette.TEXT_DIM)
            gravity = Gravity.CENTER
            setPadding(0, 6, 0, 0)
        }

        holoBay.addView(bayTop)
        holoBay.addView(holoPreview)
        holoBay.addView(weaponSpecsView)

        // Right: Clean 3-Card Mode Deploy Stack
        val modesCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.05f)
        }

        val soloCard = CyberWidgets.createActionCard(
            context = this,
            tag = "MODE 01  |  500 HP",
            title = "SOLO ROBOT WAVES",
            subtitle = "Escalating Armored AI Robots + Boss Dreadnoughts",
            accentColor = CyberPalette.NEON_GREEN
        ) {
            requireCameraThen {
                val p = PlayerProfileStore.loadProfile(this)
                startActivity(Intent(this, ArCombatActivity::class.java).apply {
                    putExtra("GAME_MODE", GameMode.SOLO_WAVES.name)
                    putExtra("PLAYER_NAME", p.callsign)
                })
            }
        }

        val mpCard = CyberWidgets.createActionCard(
            context = this,
            tag = "MODE 02  |  4G/5G ONLINE (NO HOTSPOT)  |  NO RESPAWN",
            title = "MULTIPLAYER SQUAD (TEAM 3v3 & FFA)",
            subtitle = "Live Real-Human Motion Tracking  •  5-Digit Code  •  500 HP",
            accentColor = CyberPalette.NEON_CYAN
        ) {
            requireCameraThen {
                startActivity(Intent(this, SquadLobbyActivity::class.java))
            }
        }

        val practiceCard = CyberWidgets.createActionCard(
            context = this,
            tag = "MODE 03  |  AIM CALIBRATION",
            title = "PRACTICE RANGE",
            subtitle = "Static & Moving Holographic Targets + Hit Streak Test",
            accentColor = CyberPalette.NEON_GOLD
        ) {
            requireCameraThen {
                val p = PlayerProfileStore.loadProfile(this)
                startActivity(Intent(this, ArCombatActivity::class.java).apply {
                    putExtra("GAME_MODE", GameMode.PRACTICE_RANGE.name)
                    putExtra("PLAYER_NAME", p.callsign)
                })
            }
        }

        modesCol.addView(soloCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = 12 })
        modesCol.addView(mpCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = 12 })
        modesCol.addView(practiceCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        bodyRow.addView(holoBay)
        bodyRow.addView(modesCol)
        mainCol.addView(bodyRow)

        rootFrame.addView(mainCol)
        setContentView(rootFrame)
        refreshMenuState()
    }

    override fun onResume() {
        super.onResume()
        GameSettingsStore.load(this)
        refreshMenuState()
    }

    private fun refreshMenuState() {
        val p = PlayerProfileStore.loadProfile(this)
        SkinRepository.activeSkinId = p.selectedSkinId
        val w = WeaponRepository.getSelected()
        val s = SkinRepository.getActive()

        agentTagView.text = "AGENT ${p.callsign}  •  LVL ${p.level} ${p.rankTitle}  •  KILLS: ${p.totalKills}"
        xpBar.max = p.xpForNextLevel
        xpBar.progress = p.xpInCurrentLevel

        weaponTitleView.text = "${w.name}  [${w.rangeClass.badge}]"
        holoPreview.setWeapon(w, if (s.overrideEnergyColor) s.accentHex else w.accentHex)
        weaponSpecsView.text = "SKIN: ${s.name}  |  DMG ${w.damagePerPellet * w.pelletsPerShot}  |  MAG ${w.magSize}  |  TAP GUN TO CUSTOMIZE"
    }

    private fun requireCameraThen(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            pendingAction = action
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
