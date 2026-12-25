package com.realitywar.ar.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.realitywar.ar.combat.SkinRepository
import com.realitywar.ar.combat.WeaponRepository
import com.realitywar.ar.combat.WeaponSpec
import com.realitywar.ar.data.PlayerProfile
import com.realitywar.ar.data.PlayerProfileStore

class LoadoutActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var skinRow: LinearLayout
    private lateinit var detailTitle: TextView
    private lateinit var detailSubtitle: TextView
    private lateinit var detailDesc: TextView
    private lateinit var dmgBar: ProgressBar
    private lateinit var rofBar: ProgressBar
    private lateinit var rangeBar: ProgressBar
    private lateinit var specsLine: TextView
    private lateinit var equipBtn: Button

    private var previewWeapon: WeaponSpec = WeaponRepository.getSelected()
    private lateinit var profile: PlayerProfile

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullscreen()
        profile = PlayerProfileStore.loadProfile(this)
        SkinRepository.activeSkinId = profile.selectedSkinId

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060A14"))
            setPadding(32, 16, 32, 16)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 12)
        }

        val title = TextView(this).apply {
            text = "EVO LASER ARMORY & UNLOCKABLE SKINS (LVL ${profile.level})"
            textSize = 18f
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
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f).apply {
                rightMargin = 18
            }
        }
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        leftScroll.addView(listContainer)

        val rightScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.3f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#1E3A5F"))
                cornerRadius = 20f
            }
        }

        val rightCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
        }

        detailTitle = TextView(this).apply {
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        detailSubtitle = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, 3, 0, 8)
        }
        detailDesc = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, 0, 0, 10)
        }

        rightCard.addView(detailTitle)
        rightCard.addView(detailSubtitle)
        rightCard.addView(detailDesc)

        dmgBar = createStatRow(rightCard, "DAMAGE")
        rofBar = createStatRow(rightCard, "FIRE RATE")
        rangeBar = createStatRow(rightCard, "RANGE")

        specsLine = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 8, 0, 10)
        }
        rightCard.addView(specsLine)

        val skinHeader = TextView(this).apply {
            text = "EVO PLASMA SKINS (CHANGES 3D GUN + LASER COLOR):"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FACC15"))
            setPadding(0, 4, 0, 6)
        }
        rightCard.addView(skinHeader)

        val skinScroll = HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 12
            }
        }
        skinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        skinScroll.addView(skinRow)
        rightCard.addView(skinScroll)

        equipBtn = makeBtn("EQUIP EVO WEAPON", "#00E5FF", "#00141A") {
            WeaponRepository.selectedWeaponId = previewWeapon.id
            renderWeaponList()
            renderDetail()
        }
        rightCard.addView(equipBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        rightScroll.addView(rightCard)

        columns.addView(leftScroll)
        columns.addView(rightScroll)
        root.addView(columns)

        setContentView(root)
        renderWeaponList()
        renderSkins()
        renderDetail()
    }

    private fun createStatRow(parent: LinearLayout, label: String): ProgressBar {
        val lbl = TextView(this).apply {
            text = label
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 18).apply {
                bottomMargin = 6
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
                setPadding(20, 14, 20, 14)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (isSelected) "#172554" else "#0F172A"))
                    setStroke(if (isSelected) 4 else 2, Color.parseColor(w.accentHex))
                    cornerRadius = 15f
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 10 }
                setOnClickListener {
                    previewWeapon = w
                    renderWeaponList()
                    renderDetail()
                }
            }
            card.addView(TextView(this).apply {
                text = if (isEquipped) "${w.name}  [EQUIPPED]" else w.name
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(w.accentHex))
            })
            card.addView(TextView(this).apply {
                text = "${w.rangeClass.badge} | DMG ${w.damagePerPellet * w.pelletsPerShot} | MAG ${w.magSize}"
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#CBD5E1"))
            })
            listContainer.addView(card)
        }
    }

    private fun renderSkins() {
        skinRow.removeAllViews()
        for (s in SkinRepository.skins) {
            val unlocked = s.isUnlockedFor(profile)
            val active = s.id == SkinRepository.activeSkinId
            val btn = Button(this).apply {
                text = if (active) "${s.name}\n[ACTIVE]" else if (unlocked) "${s.name}\n[READY]" else "${s.name}\n[LOCKED]"
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (unlocked) Color.parseColor(s.accentHex) else Color.parseColor("#64748B"))
                setPadding(16, 10, 16, 10)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (active) "#172554" else "#1E293B"))
                    setStroke(if (active) 4 else 2, Color.parseColor(if (unlocked) s.accentHex else "#334155"))
                    cornerRadius = 12f
                }
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = 10
                }
                setOnClickListener {
                    if (unlocked) {
                        SkinRepository.activeSkinId = s.id
                        PlayerProfileStore.saveSelectedSkin(this@LoadoutActivity, s.id)
                        renderSkins()
                    } else {
                        Toast.makeText(this@LoadoutActivity, s.unlockHint, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            skinRow.addView(btn)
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
        specsLine.text = "MAG: ${w.magSize} | RELOAD: ${w.reloadSeconds}s | MODE: $fireMode | RANGE: ${w.maxRangeMeters.toInt()}m"

        equipBtn.text = if (isEquipped) "EQUIPPED - READY FOR AR COMBAT" else "EQUIP ${w.name}"
        equipBtn.background = GradientDrawable().apply {
            setColor(if (isEquipped) Color.parseColor("#10B981") else accent)
            cornerRadius = 14f
        }
    }

    private fun makeBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            setPadding(22, 12, 22, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 14f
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
