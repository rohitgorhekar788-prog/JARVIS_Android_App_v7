package com.rohit.jarvis

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * Keeps JARVIS alive. If your phone's battery manager killed the service while you wanted it ON,
 * this wakes up every ~15 minutes, restarts it (or posts a "tap to wake me" notification).
 */
object Watchdog {
    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 51, Intent(ctx, WatchdogReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun schedule(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + 5 * 60_000L,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES, pending(ctx))
        } catch (_: Exception) {}
    }

    /** One quick check soon (used when the user swipes the app away). */
    fun kick(ctx: Context, delayMs: Long) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.set(AlarmManager.RTC, System.currentTimeMillis() + delayMs, pending(ctx))
        } catch (_: Exception) {}
    }

    fun cancel(ctx: Context) {
        try { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(ctx)) } catch (_: Exception) {}
    }

    /** Called from the alarm, after boot, and after the app is swiped away. */
    fun check(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.wantOn) return
        if (Bus.state.value != JState.OFF) return        // already running in this process
        try {
            JarvisService.start(ctx)
        } catch (_: Throwable) {
            tellWake(ctx)
        }
    }

    fun tellWake(ctx: Context) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("jarvis_wake", "JARVIS wake-up", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, "jarvis_wake")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("${Prefs(ctx).assistantName} was stopped by your phone")
                .setContentText("Tap to wake me up again.")
                .setContentIntent(open).setAutoCancel(true).build()
            nm.notify(78, n)
        } catch (_: Exception) {}
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { Watchdog.check(ctx) }
}
