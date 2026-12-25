package com.realitywar.ar.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.realitywar.ar.data.PlayerProfileStore

class ProfileStatsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val profile = PlayerProfileStore.loadProfile(this)
        val achievements = PlayerProfileStore.getAchievements(this)
        val history = PlayerProfileStore.loadMatchHistory(this)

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
            text = "AGENT PROFILE, ACHIEVEMENTS & MATCH HISTORY"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val backBtn = makeBtn("BACK", "#1E293B", "#FFFFFF") { finish() }
        topBar.addView(title)
        topBar.addView(backBtn)
        root.addView(topBar)

        val cols = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Left: Callsign + Level/XP + Career Stats
        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
            background = panelBg("#0F172A", "#1E3A5F")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                rightMargin = 16
            }
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
        }

        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 12)
        }
        val callsignInput = EditText(this).apply {
            setText(profile.callsign)
            setTextColor(Color.WHITE)
            setPadding(14, 10, 14, 10)
            background = panelBg("#1E293B", "#334155")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 }
        }
        val saveNameBtn = makeBtn("SAVE NAME", "#00E5FF", "#00141A") {
            PlayerProfileStore.saveCallsign(this, callsignInput.text.toString())
            Toast.makeText(this, "Callsign saved!", Toast.LENGTH_SHORT).show()
        }
        nameRow.addView(callsignInput)
        nameRow.addView(saveNameBtn)

        val levelTv = TextView(this).apply {
            text = "LEVEL ${profile.level}  •  ${profile.rankTitle}"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FACC15"))
        }
        val xpBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = profile.xpForNextLevel
            progress = profile.xpInCurrentLevel
            progressTintList = ColorStateList.valueOf(Color.parseColor("#00F0FF"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 22).apply {
                topMargin = 6
                bottomMargin = 4
            }
        }
        val xpSub = TextView(this).apply {
            text = "XP: ${profile.xpInCurrentLevel} / ${profile.xpForNextLevel}  (TOTAL ${profile.xp} XP)"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 0, 0, 14)
        }

        val statsTv = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0"))
            text = buildString {
                appendLine("=== CAREER COMBAT RECORD ===")
                appendLine("Total Matches   : ${profile.totalMatches}")
                appendLine("Total Kills     : ${profile.totalKills}")
                appendLine("Boss Kills      : ${profile.bossKills}")
                appendLine("Best Solo Wave  : Wave ${profile.bestWave}")
                appendLine("Best Score      : ${profile.bestScore}")
                appendLine("Career Accuracy : ${profile.careerAccuracyPct}%")
                appendLine("Squad Matches   : ${profile.multiplayerMatches}")
            }
        }

        left.addView(nameRow)
        left.addView(levelTv)
        left.addView(xpBar)
        left.addView(xpSub)
        left.addView(statsTv)
        leftScroll.addView(left)

        // Right: Achievements + Recent Match History
        val rightScroll = ScrollView(this).apply {
            isFillViewport = true
            background = panelBg("#0F172A", "#1E3A5F")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
        }

        val achHeader = TextView(this).apply {
            val unlockedCount = achievements.count { it.unlocked }
            text = "ACHIEVEMENTS ($unlockedCount / ${achievements.size})"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#4ADE80"))
            setPadding(0, 0, 0, 8)
        }
        right.addView(achHeader)

        for (a in achievements) {
            right.addView(TextView(this).apply {
                text = if (a.unlocked) "[UNLOCKED] ${a.title} - ${a.description}" else "[LOCKED]   ${a.title} - ${a.description}"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(if (a.unlocked) Color.parseColor("#A7F3D0") else Color.parseColor("#64748B"))
                setPadding(0, 2, 0, 2)
            })
        }

        val histHeader = TextView(this).apply {
            text = "\nRECENT MATCH HISTORY (${history.size})"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            setPadding(0, 8, 0, 6)
        }
        right.addView(histHeader)

        if (history.isEmpty()) {
            right.addView(TextView(this).apply {
                text = "No matches recorded yet. Deploy into Solo, Practice, or Squad Arena!"
                textSize = 11.5f
                setTextColor(Color.parseColor("#94A3B8"))
            })
        } else {
            for (h in history) {
                right.addView(TextView(this).apply {
                    text = "${h.timestamp} | ${h.mode} | K:${h.kills} | SCR:${h.score} | ACC:${h.accuracyPct}% | +${h.xpGained}XP"
                    textSize = 10.5f
                    typeface = Typeface.MONOSPACE
                    setTextColor(Color.parseColor("#CBD5E1"))
                    setPadding(0, 2, 0, 2)
                })
            }
        }

        rightScroll.addView(right)
        cols.addView(leftScroll)
        cols.addView(rightScroll)
        root.addView(cols)
        setContentView(root)
    }

    private fun makeBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(18, 12, 18, 12)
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
