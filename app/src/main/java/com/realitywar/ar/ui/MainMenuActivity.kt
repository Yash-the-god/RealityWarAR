package com.realitywar.ar.ui

import android.Manifest
import android.content.Intent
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
import com.realitywar.ar.combat.GameMode
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.hardware.HardwareAudit

class MainMenuActivity : AppCompatActivity() {

    private lateinit var auditTextView: TextView
    private lateinit var weaponBanner: TextView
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#060A14"))
            setPadding(36, 20, 36, 20)
        }

        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply {
                rightMargin = 24
            }
        }

        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "2.0"
        } catch (_: Exception) { "2.0" }

        val title = TextView(this).apply {
            text = "REALITY WAR AR"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            letterSpacing = 0.12f
        }

        val subtitle = TextView(this).apply {
            text = "OPERATION REALITY  |  v$versionName  |  500 HP ARENA"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 4, 0, 12)
        }

        weaponBanner = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FACC15"))
            setPadding(18, 10, 18, 10)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#334155"))
                cornerRadius = 14f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
        }

        val soloBtn = createCyberButton("SOLO WAVE CAMPAIGN (ESCALATING AI)", "#00E5FF", "#00141A") {
            requireCameraThen {
                startActivity(Intent(this, ArCombatActivity::class.java).apply {
                    putExtra("GAME_MODE", GameMode.SOLO_WAVES.name)
                })
            }
        }

        val squadBtn = createCyberButton("MULTIPLAYER SQUAD (TEAM 3v3 & FFA)", "#E11D48", "#FFFFFF") {
            requireCameraThen {
                startActivity(Intent(this, SquadLobbyActivity::class.java))
            }
        }

        val armoryBtn = createCyberButton("EVO LASER ARMORY (4 FUTURISTIC GUNS)", "#1E293B", "#FACC15") {
            startActivity(Intent(this, LoadoutActivity::class.java))
        }

        leftCol.addView(title)
        leftCol.addView(subtitle)
        leftCol.addView(weaponBanner)
        leftCol.addView(soloBtn)
        leftCol.addView(spacer(12))
        leftCol.addView(squadBtn)
        leftCol.addView(spacer(12))
        leftCol.addView(armoryBtn)

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
        }

        val auditScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#1E3A5F"))
                cornerRadius = 20f
            }
        }

        auditTextView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            setTextColor(Color.parseColor("#A5F3FC"))
            setPadding(22, 18, 22, 18)
        }
        auditScroll.addView(auditTextView)

        val refreshBtn = createCyberButton("REFRESH DEVICE AUDIT", "#1E293B", "#00F0FF") {
            runHardwareAudit()
        }

        rightCol.addView(auditScroll)
        rightCol.addView(spacer(10))
        rightCol.addView(refreshBtn)

        root.addView(leftCol)
        root.addView(rightCol)
        setContentView(root)
        runHardwareAudit()
    }

    override fun onResume() {
        super.onResume()
        val w = WeaponRepository.getSelected()
        weaponBanner.text = "ACTIVE GUN: ${w.name} [${w.rangeClass.badge}]  |  DMG ${w.damagePerPellet * w.pelletsPerShot}  |  MAG ${w.magSize}"
    }

    private fun runHardwareAudit() {
        val report = HardwareAudit.inspect(this)
        auditTextView.text = report.toFormattedText()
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
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(22, 16, 22, 16)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 16f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(px: Int): TextView {
        return TextView(this).apply { layoutParams = LinearLayout.LayoutParams(1, px) }
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
