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
import com.realitywar.ar.hardware.HardwareAudit

class MainMenuActivity : AppCompatActivity() {

    private lateinit var auditTextView: TextView

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startActivity(Intent(this, ArCombatActivity::class.java))
            } else {
                Toast.makeText(this, "Camera permission is required for AR Combat!", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#070B14"))
            isFillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 84, 48, 64)
        }

        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }

        val title = TextView(this).apply {
            text = "REALITY WAR AR"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            letterSpacing = 0.12f
        }

        val subtitle = TextView(this).apply {
            text = "OPERATION REALITY  |  v$versionName"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 8, 0, 48)
        }

        val soloBtn = createCyberButton("LAUNCH SOLO AR COMBAT", "#00E5FF", "#00141A") {
            launchArCombat()
        }

        val squadBtn = createCyberButton("SQUAD MULTIPLAYER (2-6P) — PHASE 3", "#334155", "#CBD5E1") {
            Toast.makeText(
                this,
                "Phase 3 unlocks 2-6P Room Code Lobby, FFA & 3v3 Team Battle!",
                Toast.LENGTH_SHORT
            ).show()
        }

        val refreshAuditBtn = createCyberButton("REFRESH HARDWARE AUDIT", "#1E293B", "#00F0FF") {
            runHardwareAudit()
        }

        auditTextView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextColor(Color.parseColor("#A5F3FC"))
            setPadding(32, 32, 32, 32)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#1E3A5F"))
                cornerRadius = 20f
            }
        }

        container.addView(title)
        container.addView(subtitle)
        container.addView(soloBtn)
        container.addView(spacer(24))
        container.addView(squadBtn)
        container.addView(spacer(24))
        container.addView(refreshAuditBtn)
        container.addView(spacer(36))
        container.addView(
            auditTextView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(container)
        setContentView(root)
        runHardwareAudit()
    }

    private fun runHardwareAudit() {
        val report = HardwareAudit.inspect(this)
        auditTextView.text = report.toFormattedText()
    }

    private fun launchArCombat() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, ArCombatActivity::class.java))
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun createCyberButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(36, 36, 36, 36)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 22f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(px: Int): TextView {
        return TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, px)
        }
    }
}
