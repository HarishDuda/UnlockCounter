package com.example.unlockcounter

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.SizeF
import android.widget.RemoteViews

class UnlockWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refreshAll(context)
        UnlockService.sync(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        refreshAll(context) // resized: pick the layout that fits (older Android)
    }

    companion object {
        private enum class Kind(val layout: Int) {
            SMALL(R.layout.widget_small), WIDE(R.layout.widget_wide), LARGE(R.layout.widget_large)
        }

        private val tileIds = listOf(
            R.id.t1l to R.id.t1v, R.id.t2l to R.id.t2v, R.id.t3l to R.id.t3v,
            R.id.t4l to R.id.t4v, R.id.t5l to R.id.t5v, R.id.t6l to R.id.t6v,
        )

        fun refreshAll(context: Context, given: Summary? = null) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, UnlockWidget::class.java))
            if (ids.isEmpty()) return
            val s = given ?: if (UnlockStats.hasAccess(context)) UnlockStats.summary(context) else null
            for (id in ids) {
                val views = if (Build.VERSION.SDK_INT >= 31) {
                    // Android 12+: the launcher picks the biggest layout that fits, live while resizing.
                    RemoteViews(mapOf(
                        SizeF(100f, 100f) to build(context, s, Kind.SMALL),
                        SizeF(250f, 100f) to build(context, s, Kind.WIDE),
                        SizeF(250f, 300f) to build(context, s, Kind.LARGE),
                    ))
                } else {
                    val o = manager.getAppWidgetOptions(id)
                    val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                    build(context, s, when {
                        w >= 250 && h >= 300 -> Kind.LARGE
                        w >= 250 -> Kind.WIDE
                        else -> Kind.SMALL
                    })
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun build(c: Context, s: Summary?, kind: Kind): RemoteViews {
            val v = RemoteViews(c.packageName, kind.layout)
            val ink = c.getColor(R.color.widget_ink)

            if (s == null) {
                v.setTextViewText(R.id.count, "–")
                v.setTextViewText(R.id.ring_sub, "Tap to set up")
                if (kind == Kind.LARGE) v.setTextViewText(R.id.goal, "Allow usage access")
                v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(
                    c, 1, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), PendingIntent.FLAG_IMMUTABLE))
                return v
            }

            val (_, ringColor) = Drawings.ringState(c, s)
            val overGoal = Prefs.goal(c) > 0 && ringColor != c.getColor(R.color.widget_accent)
            v.setImageViewBitmap(R.id.ring, Drawings.ring(c, s, 360))
            v.setTextViewText(R.id.count, s.today.toString())

            val tiles: List<Pair<String, String>> = when (kind) {
                Kind.SMALL -> emptyList()
                Kind.WIDE -> listOf(
                    "vs yesterday" to Fmt.delta(s),
                    "Week avg" to (s.weekAvg?.toString() ?: "–"),
                    "Busiest hour" to (s.busiestHour?.let { Fmt.hourStart(c, it) } ?: "–"),
                    "Screen time" to Fmt.shortMin(s.screenTodayMin),
                )
                Kind.LARGE -> listOf(
                    "Yesterday" to s.yesterdayTotal.toString(),
                    "Week avg" to (s.weekAvg?.toString() ?: "–"),
                    "Busiest hour" to (s.busiestHour?.let { Fmt.hourStart(c, it) } ?: "–"),
                    "Screen time" to Fmt.shortMin(s.screenTodayMin),
                    "Longest break" to Fmt.shortMin(s.longestBreakMin),
                    "Per unlock" to Fmt.shortSec(s.avgSessionSec),
                )
            }
            tiles.forEachIndexed { i, (label, value) ->
                v.setTextViewText(tileIds[i].first, label)
                v.setTextViewText(tileIds[i].second, value)
            }

            if (kind == Kind.LARGE) {
                val goal = Fmt.goal(c, s)
                v.setTextViewText(R.id.goal, goal?.first ?: "Yesterday: ${s.yesterdayTotal}")
                v.setTextColor(R.id.goal, goal?.second ?: ink)
                v.setTextViewText(R.id.ring_sub, Fmt.vsYesterday(s))
                v.setImageViewBitmap(R.id.chart, Drawings.chart(c, s))
                v.setTextViewText(R.id.apps,
                    if (s.firstApps.isEmpty()) "Opened first: –"
                    else "Opened first: " + s.firstApps.joinToString(" · ") { it.first })
            } else {
                v.setTextViewText(R.id.ring_sub, Fmt.ringSub(c, s))
                v.setTextColor(R.id.ring_sub, if (overGoal) ringColor else c.getColor(R.color.widget_sub))
            }

            v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(
                c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            return v
        }
    }
}
