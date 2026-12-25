package com.realitywar.ar.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.combat.WeaponSpec

class LoadoutActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var detailTitle: TextView
    private lateinit var detailSubtitle: TextView
    private lateinit var detailDesc: TextView
    private lateinit var dmgBar: ProgressBar
    private lateinit var rofBar: ProgressBar
    private lateinit var rangeBar: ProgressBar
    private lateinit var specsLine: TextView
    private lateinit var equipBtn: Button

    private var previewWeapon: WeaponSpec = WeaponRepository.getSelected()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060A14"))
            setPadding(36, 18, 36, 18)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 14)
        }

        val title = TextView(this).apply {
            text = "EVO LASER ARMORY - SELECT YOUR WEAPON"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00F0FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val backBtn = makeBtn("BACK", "#1E293B", "#FFFFFF") { finish() }
        header.addView(title)
        header.addView(backBtn)
        root.addView(header)

        val columns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val leftScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                rightMargin = 20
            }
        }
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        leftScroll.addView(listContainer)

        val rightScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.25f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#1E3A5F"))
                cornerRadius = 22f
            }
        }

        val rightCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 22, 28, 22)
        }

        detailTitle = TextView(this).apply {
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        detailSubtitle = TextView(this).apply {
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setPadding(0, 4, 0, 10)
        }
        detailDesc = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, 0, 0, 14)
        }

        rightCard.addView(detailTitle)
        rightCard.addView(detailSubtitle)
        rightCard.addView(detailDesc)

        dmgBar = createStatRow(rightCard, "DAMAGE")
        rofBar = createStatRow(rightCard, "FIRE RATE")
        rangeBar = createStatRow(rightCard, "RANGE")

        specsLine = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 10, 0, 14)
        }

        equipBtn = makeBtn("EQUIP EVO WEAPON", "#00E5FF", "#00141A") {
            WeaponRepository.selectedWeaponId = previewWeapon.id
            renderWeaponList()
            renderDetail()
        }

        rightCard.addView(specsLine)
        rightCard.addView(equipBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        rightScroll.addView(rightCard)

        columns.addView(leftScroll)
        columns.addView(rightScroll)
        root.addView(columns)

        setContentView(root)
        renderWeaponList()
        renderDetail()
    }

    private fun createStatRow(parent: LinearLayout, label: String): ProgressBar {
        val lbl = TextView(this).apply {
            text = label
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 22).apply {
                bottomMargin = 8
            }
        }
        parent.addView(lbl)
        parent.addView(bar)
        return bar
    }

    private fun renderWeaponList() {
        listContainer.removeAllViews()
        for (w in WeaponRepository.weapons) {
            val isEquipped = w.id == WeaponRepository.selectedWeaponId
            val isSelected = w.id == previewWeapon.id
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(22, 16, 22, 16)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (isSelected) "#172554" else "#0F172A"))
                    setStroke(if (isSelected) 4 else 2, Color.parseColor(w.accentHex))
                    cornerRadius = 16f
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 12 }
                setOnClickListener {
                    previewWeapon = w
                    renderWeaponList()
                    renderDetail()
                }
            }

            val nameTv = TextView(this).apply {
                text = if (isEquipped) "${w.name}  [EQUIPPED]" else w.name
                textSize = 14.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(w.accentHex))
            }
            val metaTv = TextView(this).apply {
                text = "${w.rangeClass.badge}  |  DMG ${w.damagePerPellet * w.pelletsPerShot}  |  MAG ${w.magSize}"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#CBD5E1"))
            }
            card.addView(nameTv)
            card.addView(metaTv)
            listContainer.addView(card)
        }
    }

    private fun renderDetail() {
        val w = previewWeapon
        val isEquipped = w.id == WeaponRepository.selectedWeaponId
        val accent = Color.parseColor(w.accentHex)
        detailTitle.text = w.name
        detailSubtitle.text = "${w.evoTitle}  |  ${w.rangeClass.badge}  |  EVO TIER I-III"
        detailSubtitle.setTextColor(accent)
        detailDesc.text = w.description
        dmgBar.progress = w.dmgStat
        rofBar.progress = w.rofStat
        rangeBar.progress = w.rangeStat
        dmgBar.progressTintList = ColorStateList.valueOf(accent)
        rofBar.progressTintList = ColorStateList.valueOf(accent)
        rangeBar.progressTintList = ColorStateList.valueOf(accent)

        val fireMode = if (w.autoFire) "FULL-AUTO" else "SEMI-AUTO"
        specsLine.text = "MAG: ${w.magSize}  |  RELOAD: ${w.reloadSeconds}s  |  MODE: $fireMode  |  MAX RANGE: ${w.maxRangeMeters.toInt()}m"

        equipBtn.text = if (isEquipped) "EQUIPPED - READY FOR AR COMBAT" else "EQUIP ${w.name}"
        equipBtn.background = GradientDrawable().apply {
            setColor(if (isEquipped) Color.parseColor("#10B981") else accent)
            cornerRadius = 16f
        }
    }

    private fun makeBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(24, 14, 24, 14)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 16f
            }
            setOnClickListener { onClick() }
        }
    }

    private fun enableFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
