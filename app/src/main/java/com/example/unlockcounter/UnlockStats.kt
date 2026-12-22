package com.example.unlockcounter

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Everything the widget and app show, worked out from Android's own usage-event log. */
data class Summary(
    val today: Int,
    val yesterdaySoFar: Int,          // unlocks yesterday up to this same time of day
    val yesterdayTotal: Int,
    val last7: List<Int>,             // oldest first, today last
    val dayLabels: List<String>,      // one letter per day, same order
    val weekAvg: Int?,                // average of the previous days that have data
    val busiestHour: Int?,            // 0..23, today
    val busiestHourCount: Int,
    val avgGapMin: Int?,              // average time between unlocks today
    val longestBreakMin: Int?,        // longest time without unlocking today
    val avgSessionSec: Int?,          // average screen time per unlock today
    val firstApps: List<Pair<String, Int>>, // apps opened first after unlocking today
    val lastHourCount: Int,
    val screenTodayMin: Int,          // time apps were open on screen, today
    val screenYesterdaySoFarMin: Int, // yesterday up to this same time of day
    val screenYesterdayMin: Int,
    val screenWeekAvgMin: Int?,       // average of the previous days that have data
)

private class Ev(val time: Long, val eventType: Int, val packageName: String, val className: String)

object UnlockStats {

    private const val ACTIVITY_RESUMED = 1 // == UsageEvents.Event.MOVE_TO_FOREGROUND
    private const val ACTIVITY_PAUSED = 2  // == UsageEvents.Event.MOVE_TO_BACKGROUND
    private const val ACTIVITY_STOPPED = 23

    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }

    /**
     * The Usage access screen, sent only to the phone's own (pre-installed) Settings app,
     * so no other installed app can answer it with a look-alike screen.
     */
    fun usageAccessIntent(context: Context): Intent {
        val i = Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)
        val system = context.packageManager.queryIntentActivities(i, PackageManager.MATCH_SYSTEM_ONLY).firstOrNull()
        system?.activityInfo?.let { i.setClassName(it.packageName, it.name) }
        return i
    }

    /** Start of the "day" [daysAgo] days back, where a day begins at [resetHour]. */
    fun dayStart(now: Long, resetHour: Int, daysAgo: Int): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, resetHour); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis > now) add(Calendar.DAY_OF_YEAR, -1)
        add(Calendar.DAY_OF_YEAR, -daysAgo)
    }.timeInMillis

    fun summary(context: Context): Summary {
        val now = System.currentTimeMillis()
        val reset = Prefs.resetHour(context)
        val starts = (0..7).map { dayStart(now, reset, it) } // starts[0] = today
        val todayStart = starts[0]
        val home = homePackage(context)
        val ignored = setOf(home, "com.android.systemui", context.packageName)

        val unlocks = ArrayList<Long>()
        // Screen time = time some app is open on screen (as Digital Wellbeing counts it),
        // not counting the Home screen or system UI.
        val spans = ArrayList<LongArray>() // every on-screen stretch: [start, end]
        val openActivities = HashMap<String, Long>()
        var activeSince: Long? = null
        fun closeAll(t: Long) {
            activeSince?.let { if (t > it) spans.add(longArrayOf(it, t)) }
            activeSince = null
            openActivities.clear()
        }
        val notScreenTime = setOf(home, "com.android.systemui")
        val firstApps = HashMap<String, Int>()
        var awaitingApp = false

        val usm = context.getSystemService(UsageStatsManager::class.java)
        // Some phones hand events back out of time order (system screen events in a separate
        // batch), so read them all and sort by time before walking through them.
        val list = ArrayList<Ev>()
        val events = usm.queryEvents(starts[7], now)
        val raw = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(raw)
            list.add(Ev(raw.timeStamp, raw.eventType, raw.packageName ?: "", raw.className ?: ""))
        }
        list.sortBy { it.time }
        for (e in list) {
            val t = e.time
            val key = e.packageName + "/" + e.className
            when (e.eventType) {
                UsageEvents.Event.KEYGUARD_HIDDEN -> {
                    unlocks.add(t)
                    awaitingApp = t >= todayStart
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.KEYGUARD_SHOWN,
                UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    closeAll(t)
                    awaitingApp = false
                }
                ACTIVITY_RESUMED -> {
                    if (awaitingApp && e.packageName !in ignored) {
                        firstApps.merge(e.packageName, 1, Int::plus)
                        awaitingApp = false
                    }
                    if (e.packageName !in notScreenTime) {
                        if (openActivities.isEmpty()) activeSince = t
                        openActivities[key] = t
                    }
                }
                ACTIVITY_PAUSED, ACTIVITY_STOPPED -> {
                    if (openActivities.remove(key) != null && openActivities.isEmpty()) {
                        activeSince?.let { if (t > it) spans.add(longArrayOf(it, t)) }
                        activeSince = null
                    }
                }
            }
        }
        activeSince?.let { spans.add(longArrayOf(it, now)) }
        // Minutes of screen time inside [from, to); a stretch over midnight is split.
        fun screenMin(from: Long, to: Long): Int =
            (spans.sumOf { maxOf(0L, minOf(it[1], to) - maxOf(it[0], from)) } / 60000).toInt()
        val screenPerDay = (0..7).map { i -> screenMin(starts[i], if (i == 0) now else starts[i - 1]) }
        val screenPast = screenPerDay.subList(1, 8).filter { it > 0 }

        fun countIn(from: Long, to: Long) = unlocks.count { it in from until to }
        val perDay = (0..7).map { i -> countIn(starts[i], if (i == 0) now else starts[i - 1]) }
        val today = unlocks.filter { it >= todayStart }

        val pastDays = perDay.subList(1, 8).filter { it > 0 }
        val byHour = today.groupingBy { hourOf(it) }.eachCount().maxByOrNull { it.value }
        val gaps = today.zipWithNext { a, b -> b - a } + listOfNotNull(today.lastOrNull()?.let { now - it })
        val letter = SimpleDateFormat("EEEEE", Locale.getDefault())

        return Summary(
            today = today.size,
            yesterdaySoFar = countIn(starts[1], starts[1] + (now - todayStart)),
            yesterdayTotal = perDay[1],
            last7 = (6 downTo 0).map { perDay[it] },
            dayLabels = (6 downTo 0).map { letter.format(starts[it]) },
            weekAvg = if (pastDays.isEmpty()) null else Math.round(pastDays.average()).toInt(),
            busiestHour = byHour?.key,
            busiestHourCount = byHour?.value ?: 0,
            avgGapMin = if (today.size >= 2) ((today.last() - today.first()) / (today.size - 1) / 60000).toInt() else null,
            longestBreakMin = gaps.maxOrNull()?.let { (it / 60000).toInt() },
            avgSessionSec = if (today.isEmpty()) null else screenPerDay[0] * 60 / today.size,
            firstApps = firstApps.entries.sortedByDescending { it.value }.take(3)
                .map { appLabel(context, it.key) to it.value },
            lastHourCount = unlocks.count { it >= now - 3_600_000 },
            screenTodayMin = screenPerDay[0],
            screenYesterdaySoFarMin = screenMin(starts[1], starts[1] + (now - todayStart)),
            screenYesterdayMin = screenPerDay[1],
            screenWeekAvgMin = if (screenPast.isEmpty()) null else Math.round(screenPast.average()).toInt(),
        )
    }

    private fun hourOf(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.HOUR_OF_DAY)

    private fun homePackage(context: Context): String =
        context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName ?: ""

    private fun appLabel(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg.substringAfterLast('.')
    }
}

/** Short, human formats shared by the widget and the app. */
object Fmt {
    fun minutes(m: Int): String = when {
        m < 1 -> "<1 min"
        m < 60 -> "$m min"
        m % 60 == 0 -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }

    /** Compact form for tiles: 45m, 7h 2m. */
    fun shortMin(m: Int?): String = when {
        m == null -> "–"
        m < 1 -> "<1m"
        m < 60 -> "${m}m"
        m % 60 == 0 -> "${m / 60}h"
        else -> "${m / 60}h ${m % 60}m"
    }

    fun shortSec(s: Int?): String = when {
        s == null -> "–"
        s < 60 -> "${s}s"
        else -> shortMin(s / 60)
    }

    fun screenVsYesterday(s: Summary): String {
        val d = s.screenTodayMin - s.screenYesterdaySoFarMin
        return when {
            d > 0 -> "▲ ${minutes(d)} vs this time yesterday"
            d < 0 -> "▼ ${minutes(-d)} vs this time yesterday"
            else -> "Same as this time yesterday"
        }
    }

    /** Signed difference to this time yesterday: ▲ 8, ▼ 3, ±0. */
    fun delta(s: Summary): String {
        val d = s.today - s.yesterdaySoFar
        return if (d > 0) "▲ $d" else if (d < 0) "▼ ${-d}" else "±0"
    }

    /** Line under the count inside the ring. */
    fun ringSub(context: Context, s: Summary): String {
        val goal = Prefs.goal(context)
        if (goal <= 0) return "unlocks"
        val left = goal - s.today
        return if (left > 0) "$left left" else if (left == 0) "at goal" else "${-left} over"
    }

    fun seconds(s: Int): String = if (s < 60) "$s sec" else minutes(s / 60)

    /** Start of an hour, compact: 11 AM or 11:00. */
    fun hourStart(context: Context, h: Int): String =
        if (android.text.format.DateFormat.is24HourFormat(context)) "%02d:00".format(h)
        else "${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) "AM" else "PM"}"

    fun hourRange(context: Context, h: Int): String =
        if (android.text.format.DateFormat.is24HourFormat(context)) "%02d–%02d".format(h, (h + 1) % 24)
        else {
            fun h12(x: Int) = if (x % 12 == 0) 12 else x % 12
            val end = (h + 1) % 24
            val sameHalf = (h < 12) == (end < 12) && end != 0
            if (sameHalf) "${h12(h)}–${h12(end)} ${if (h < 12) "AM" else "PM"}"
            else "${h12(h)} ${if (h < 12) "AM" else "PM"}–${h12(end)} ${if (end < 12) "AM" else "PM"}"
        }

    fun vsYesterday(s: Summary): String {
        val d = s.today - s.yesterdaySoFar
        return when {
            d > 0 -> "▲ $d vs this time yesterday"
            d < 0 -> "▼ ${-d} vs this time yesterday"
            else -> "Same as this time yesterday"
        }
    }

    /** Goal line and its color: null color = normal ink. */
    fun goal(context: Context, s: Summary): Pair<String, Int?>? {
        val goal = Prefs.goal(context)
        if (goal <= 0) return null
        val left = goal - s.today
        return when {
            left < 0 -> "${-left} over goal of $goal" to context.getColor(R.color.widget_over)
            left == 0 -> "Goal of $goal reached" to context.getColor(R.color.widget_over)
            s.today >= goal * 0.8 -> "$left left of $goal" to context.getColor(R.color.widget_warn)
            else -> "$left left of $goal" to null
        }
    }
}
