package com.example.unlockcounter

import android.content.Context

/** The app's settings, kept on the phone. */
object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun goal(c: Context) = p(c).getInt("goal", 60)                 // 0 = no goal
    fun resetHour(c: Context) = p(c).getInt("resetHour", 0)        // day starts at this hour
    fun live(c: Context) = p(c).getBoolean("live", true)           // update on every unlock
    fun nudge(c: Context) = p(c).getBoolean("nudge", true)
    fun nudgeThreshold(c: Context) = p(c).getInt("nudgeThreshold", 10) // unlocks per hour
    fun lastNudge(c: Context) = p(c).getLong("lastNudge", 0)

    fun save(c: Context, goal: Int, resetHour: Int, live: Boolean, nudge: Boolean, threshold: Int) =
        p(c).edit()
            .putInt("goal", goal.coerceIn(0, 9999))
            .putInt("resetHour", resetHour.coerceIn(0, 23))
            .putBoolean("live", live)
            .putBoolean("nudge", nudge)
            .putInt("nudgeThreshold", threshold.coerceIn(1, 999))
            .apply()

    fun setLastNudge(c: Context, t: Long) = p(c).edit().putLong("lastNudge", t).apply()
}
