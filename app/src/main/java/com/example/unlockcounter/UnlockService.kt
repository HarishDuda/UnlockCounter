package com.example.unlockcounter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Keeps running quietly so the widget updates the moment the phone is unlocked
 * (Android only lets apps hear "unlocked" while they are running).
 */
class UnlockService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // Give Android a moment to write the unlock to its log, then recount.
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({ update() }, 1500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.channels(this)
        val n = Notifications.live(this, null)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Notifications.LIVE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notifications.LIVE_ID, n)
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)   // finishes the time-per-unlock figure
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        // Not for other apps. (Android 12 and older ignore the flag, but only the system
        // can send these three broadcasts anyway.)
        registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        update()
    }

    private fun update() {
        if (!UnlockStats.hasAccess(this)) return
        val s = UnlockStats.summary(this)
        UnlockWidget.refreshAll(this, s)
        getSystemService(NotificationManager::class.java).notify(Notifications.LIVE_ID, Notifications.live(this, s))
        Notifications.maybeNudge(this, s)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        unregisterReceiver(receiver)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun sync(context: Context) {
            val i = Intent(context, UnlockService::class.java)
            try {
                if (Prefs.live(context) && UnlockStats.hasAccess(context)) context.startForegroundService(i)
                else context.stopService(i)
            } catch (_: IllegalStateException) {
                // Android may refuse to start it from the background; the app or the next boot starts it.
            }
        }
    }
}

/** Starts live updates again after a restart or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            UnlockService.sync(context)
        }
    }
}

object Notifications {
    const val LIVE_ID = 1
    private const val NUDGE_ID = 2
    private const val LIVE = "live"
    private const val NUDGE = "nudge"

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(LIVE, "Live counting", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown while the widget updates on every unlock"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(NUDGE, "Unlock reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A gentle note when you unlock a lot in one hour"
            }
        )
    }

    private fun openApp(c: Context) = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
    )

    /** What a locked phone shows instead: no counts. */
    private fun lockScreen(c: Context, channel: String, title: String): Notification =
        Notification.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(c.getColor(R.color.widget_accent))
            .setContentTitle(title)
            .build()

    fun live(c: Context, s: Summary?): Notification =
        Notification.Builder(c, LIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(c.getColor(R.color.widget_accent))
            .setContentTitle(if (s == null) "Counting unlocks" else "${s.today} unlocks today")
            .setContentText("Unlock Counter updates your widget live")
            .setContentIntent(openApp(c))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreen(c, LIVE, "Counting unlocks"))
            .setOngoing(true)
            .setShowWhen(false)
            .build()

    fun maybeNudge(c: Context, s: Summary) {
        val now = System.currentTimeMillis()
        if (!Prefs.nudge(c) || s.lastHourCount < Prefs.nudgeThreshold(c)) return
        if (now - Prefs.lastNudge(c) < 3_600_000) return // at most one an hour
        Prefs.setLastNudge(c, now)
        postNudge(c, "${s.lastHourCount} unlocks in the last hour", "Maybe put the phone down for a bit?")
    }

    /** Shows what a reminder looks like, without waiting for one. */
    fun sendTest(c: Context) {
        channels(c)
        postNudge(c, "Test reminder", "This is how Unlock Counter reminders look.")
    }

    private fun postNudge(c: Context, title: String, text: String) {
        val n = Notification.Builder(c, NUDGE)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(c.getColor(R.color.widget_accent))
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(c))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreen(c, NUDGE, "Unlock reminder"))
            .setAutoCancel(true)
            .build()
        c.getSystemService(NotificationManager::class.java).notify(NUDGE_ID, n)
    }
}
