package com.example.unlockcounter

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Today's numbers and the settings, as Material You cards in the wallpaper's colours. */
class MainActivity : Activity() {

    private lateinit var dynamic: LinearLayout
    private lateinit var goal: EditText
    private lateinit var resetHour: EditText
    private lateinit var live: Switch
    private lateinit var nudge: Switch
    private lateinit var threshold: EditText

    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val ink get() = getColor(R.color.widget_ink)
    private val sub get() = getColor(R.color.widget_sub)
    private val accent get() = getColor(R.color.widget_accent)
    private val cardColor get() = getColor(R.color.widget_card)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("test_reminder", false)) Notifications.sendTest(this)

        goal = number(Prefs.goal(this))
        resetHour = number(Prefs.resetHour(this))
        threshold = number(Prefs.nudgeThreshold(this))
        live = switch("Update widget on every unlock", Prefs.live(this))
        nudge = switch("Remind me when I unlock a lot", Prefs.nudge(this))

        dynamic = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(8), px(16), px(24))
            addView(text("Unlock Counter", 28, ink, bold = true).apply { setPadding(px(4), px(16), 0, px(12)) })
            addView(dynamic)
            addView(sectionTitle("Settings"))
            addView(card(
                settingRow("Daily goal", "0 = no goal", goal),
                settingRow("Day starts at", "Hour, 0–23", resetHour),
                live.withTopMargin(8),
                nudge.withTopMargin(8),
                settingRow("Remind after", "Unlocks in 1 hour", threshold),
                pillButton("Save") { save() }.withTopMargin(16),
                text("Send test reminder", 15, accent, bold = true, center = true).apply {
                    setPadding(0, px(12), 0, px(4))
                    setOnClickListener { Notifications.sendTest(this@MainActivity) }
                }.withTopMargin(4),
            ))
            addView(text(
                "Add the widget: long-press your Home screen → Widgets → Unlock Counter. " +
                    "Make it wider for stats, taller for the 7-day chart.", 13, sub
            ).apply { setPadding(px(4), px(16), px(4), 0) })
        }
        val scroll = ScrollView(this).apply { addView(column) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        dynamic.removeAllViews()
        if (!UnlockStats.hasAccess(this)) {
            dynamic.addView(card(
                text("One step to start", 20, ink, bold = true),
                text("Unlock Counter needs Usage access to see when your phone is unlocked and which app " +
                    "you open first. Nothing leaves your phone.", 15, sub).withTopMargin(6),
                pillButton("Allow usage access") {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }.withTopMargin(16),
            ))
            return
        }
        val s = UnlockStats.summary(this)
        showSummary(s)
        UnlockWidget.refreshAll(this, s)
        askForNotifications()
        UnlockService.sync(this)
    }

    private fun showSummary(s: Summary) {
        // Hero: the ring with today's count, the goal and the comparison.
        val ringBox = FrameLayout(this).apply {
            addView(ImageView(this@MainActivity).apply { setImageBitmap(Drawings.ring(this@MainActivity, s, 480, (accent and 0x00FFFFFF) or 0x40000000)) },
                FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            // The number sits at the exact centre of the ring; the label hangs just below it.
            addView(text(s.today.toString(), 48, ink, bold = true).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                fontFeatureSettings = null // tabular digits add side space that pulls the number off centre
            }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
            addView(text("unlocks today", 13, sub).apply {
                gravity = Gravity.CENTER
                translationY = px(38).toFloat()
            }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        }
        val goal = Fmt.goal(this, s)
        dynamic.addView(card(
            ringBox.apply { layoutParams = LinearLayout.LayoutParams(px(180), px(180)).apply { gravity = Gravity.CENTER_HORIZONTAL } },
            text(goal?.first ?: "No daily goal set", 17, goal?.second ?: ink, bold = true, center = true).withTopMargin(14),
            text(Fmt.vsYesterday(s) + " · yesterday ${s.yesterdayTotal}", 14, sub, center = true).withTopMargin(2),
        ))

        // Screen time: today, against yesterday at this time and the week.
        dynamic.addView(card(
            text("Screen time today", 13, sub),
            text(Fmt.minutes(s.screenTodayMin), 28, ink, bold = true).withTopMargin(2),
            text(Fmt.screenVsYesterday(s) + " · yesterday " + Fmt.minutes(s.screenYesterdayMin), 14, sub).withTopMargin(4),
            text("Week average: " + (s.screenWeekAvgMin?.let { Fmt.minutes(it) + " a day" } ?: "–"), 14, sub).withTopMargin(2),
        ).withTopMargin(10))

        // Stat tiles, two per row.
        val tiles = listOf(
            "Week average" to (s.weekAvg?.let { "$it / day" } ?: "–"),
            "Busiest hour" to (s.busiestHour?.let { Fmt.hourRange(this, it) } ?: "–"),
            "Unlock every" to (s.avgGapMin?.let(Fmt::minutes) ?: "–"),
            "Longest break" to (s.longestBreakMin?.let(Fmt::minutes) ?: "–"),
            "Per unlock" to (s.avgSessionSec?.let(Fmt::seconds) ?: "–"),
            "Last hour" to "${s.lastHourCount} unlocks",
        )
        tiles.chunked(2).forEach { pair ->
            dynamic.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                pair.forEachIndexed { i, (label, value) ->
                    addView(card(text(label, 13, sub), text(value, 20, ink, bold = true).withTopMargin(2), pad = 14),
                        LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i == 1) marginStart = px(10) })
                }
            }.withTopMargin(10))
        }

        // 7-day chart.
        dynamic.addView(sectionTitle("Last 7 days"))
        dynamic.addView(card(ImageView(this).apply {
            setImageBitmap(Drawings.chart(this@MainActivity, s))
            scaleType = ImageView.ScaleType.FIT_XY
            contentDescription = "Unlocks over the last 7 days"
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(150))
        }))

        // Apps opened first.
        dynamic.addView(sectionTitle("Opened first after unlocking"))
        val rows = if (s.firstApps.isEmpty()) listOf(text("Nothing yet today", 15, sub))
        else s.firstApps.mapIndexed { i, (name, n) ->
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(badge("${i + 1}"))
                addView(text(name, 16, ink), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(12) })
                addView(text(if (n == 1) "1 time" else "$n times", 14, sub))
            }.withTopMargin(if (i == 0) 0 else 10)
        }
        dynamic.addView(card(*rows.toTypedArray()))
    }

    private fun save() {
        Prefs.save(
            this,
            goal = goal.text.toString().toIntOrNull() ?: 0,
            resetHour = resetHour.text.toString().toIntOrNull() ?: 0,
            live = live.isChecked,
            nudge = nudge.isChecked,
            threshold = threshold.text.toString().toIntOrNull() ?: 10,
        )
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        onResume()
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && (Prefs.live(this) || Prefs.nudge(this)) &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    // ——— small building blocks ———

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = px(radius).toFloat()
    }

    private fun card(vararg children: View, pad: Int = 18) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardColor, 24)
        setPadding(px(pad), px(pad), px(pad), px(pad))
        children.forEach { addView(it) }
    }

    private fun text(t: String, size: Int, color: Int, bold: Boolean = false, center: Boolean = false) =
        TextView(this).apply {
            text = t; textSize = size.toFloat(); setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            if (center) { gravity = Gravity.CENTER_HORIZONTAL; layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) }
            fontFeatureSettings = "tnum"
        }

    private fun sectionTitle(t: String) = text(t, 15, sub, bold = true).apply { setPadding(px(4), px(22), 0, px(8)) }

    private fun badge(t: String) = text(t, 14, getColor(R.color.widget_bg), bold = true).apply {
        gravity = Gravity.CENTER
        background = rounded(accent, 14)
        layoutParams = LinearLayout.LayoutParams(px(28), px(28))
    }

    private fun pillButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 16f
        setTextColor(getColor(R.color.widget_bg))
        background = rounded(accent, 28)
        stateListAnimator = null
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(52))
        setOnClickListener { onClick() }
    }

    private fun number(value: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(value.toString())
        textSize = 18f; setTextColor(ink)
        gravity = Gravity.CENTER
        background = rounded(getColor(R.color.widget_bg), 14)
        backgroundTintList = null
        layoutParams = LinearLayout.LayoutParams(px(76), px(44))
    }

    private fun switch(label: String, on: Boolean) = Switch(this).apply {
        text = label; textSize = 16f; setTextColor(ink); isChecked = on
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(accent, sub))
        trackTintList = ColorStateList(states, intArrayOf((accent and 0x00FFFFFF) or 0x80000000.toInt(), getColor(R.color.widget_bg)))
    }

    private fun settingRow(title: String, hint: String, field: EditText) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 16, ink))
            addView(text(hint, 13, sub))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(field)
    }.withTopMargin(8)

    private fun <T : View> T.withTopMargin(m: Int): T = apply {
        val lp = (layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        lp.topMargin = px(m); layoutParams = lp
    }
}
