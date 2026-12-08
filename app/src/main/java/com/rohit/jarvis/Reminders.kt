package com.rohit.jarvis

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class Reminder(val id: Int, val task: String, val timeMillis: Long, val daily: Boolean, val everyMin: Int = 0)

/** Stores reminders and schedules them with AlarmManager (works with the screen off and the app closed). */
object Reminders {
    private const val CH = "jarvis_reminders"

    fun all(ctx: Context): List<Reminder> {
        val arr = try { JSONArray(Prefs(ctx).remindersJson) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Reminder(o.getInt("id"), o.getString("task"), o.getLong("t"), o.optBoolean("daily"), o.optInt("ev", 0))
        }.sortedBy { it.timeMillis }
    }

    private fun save(ctx: Context, list: List<Reminder>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("task", it.task).put("t", it.timeMillis).put("daily", it.daily).put("ev", it.everyMin)) }
        Prefs(ctx).remindersJson = arr.toString()
    }

    /** Next time today (or tomorrow if already past) at hour:minute. */
    fun nextAt(hour: Int, minute: Int, tomorrow: Boolean = false): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (tomorrow) c.add(Calendar.DAY_OF_YEAR, 1)
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun add(ctx: Context, task: String, timeMillis: Long, daily: Boolean, everyMin: Int = 0): Reminder {
        val r = Reminder(((System.nanoTime() / 1000) % 1_000_000_000L).toInt(), task.trim(), timeMillis, daily, everyMin)
        save(ctx, all(ctx) + r)
        schedule(ctx, r)
        return r
    }

    fun remove(ctx: Context, id: Int) {
        cancel(ctx, id)
        save(ctx, all(ctx).filter { it.id != id })
    }

    private fun pending(ctx: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx, id, Intent(ctx, ReminderReceiver::class.java).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun schedule(ctx: Context, r: Reminder) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        // setAlarmClock fires exactly on time, even in Doze, and needs no special permission.
        am.setAlarmClock(AlarmManager.AlarmClockInfo(r.timeMillis, show), pending(ctx, r.id))
    }

    private fun cancel(ctx: Context, id: Int) {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(ctx, id))
    }

    fun rescheduleAll(ctx: Context) {
        val now = System.currentTimeMillis()
        val keep = ArrayList<Reminder>()
        for (r in all(ctx)) {
            var rr = r
            if (r.timeMillis < now) {
                if (r.everyMin > 0) rr = r.copy(timeMillis = nextInterval(r.timeMillis, r.everyMin, now))
                else if (r.daily) rr = r.copy(timeMillis = bumpDaily(r.timeMillis, now))
                else continue
            }
            keep += rr
        }
        save(ctx, keep)
        keep.forEach { schedule(ctx, it) }
    }

    fun bumpDaily(t: Long, now: Long): Long {
        var x = t
        while (x <= now) x += 24L * 3600 * 1000
        return x
    }

    /** For habit reminders ("drink water every 2 hours"): next slot, skipping the night (10 pm – 7 am). */
    fun nextInterval(t: Long, everyMin: Int, now: Long): Long {
        var x = t
        while (x <= now) x += everyMin * 60_000L
        val c = Calendar.getInstance(); c.timeInMillis = x
        val h = c.get(Calendar.HOUR_OF_DAY)
        if (h >= 22 || h < 7) {
            if (h >= 22) c.add(Calendar.DAY_OF_YEAR, 1)
            c.set(Calendar.HOUR_OF_DAY, 7); c.set(Calendar.MINUTE, 30); c.set(Calendar.SECOND, 0)
            x = c.timeInMillis
        }
        return x
    }

    /** Called when a reminder has been spoken. */
    fun fired(ctx: Context, id: Int) {
        val list = all(ctx)
        val r = list.firstOrNull { it.id == id } ?: return
        val now = System.currentTimeMillis()
        val next = when {
            r.everyMin > 0 -> r.copy(timeMillis = nextInterval(r.timeMillis, r.everyMin, now))
            r.daily -> r.copy(timeMillis = bumpDaily(r.timeMillis, now))
            else -> null
        }
        if (next != null) {
            save(ctx, list.map { if (it.id == id) next else it })
            schedule(ctx, next)
        } else save(ctx, list.filter { it.id != id })
    }

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CH, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    fun channelId() = CH
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getIntExtra("id", -1)
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, ReminderService::class.java).putExtra("id", id))
        } catch (_: Exception) {
            // Last resort: at least show the notification
            val r = Reminders.all(ctx).firstOrNull { it.id == id } ?: return
            Reminders.channel(ctx)
            val n = NotificationCompat.Builder(ctx, Reminders.channelId())
                .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("Reminder")
                .setContentText(r.task).setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
            ctx.getSystemService(NotificationManager::class.java).notify(id, n)
            Reminders.fired(ctx, id)
        }
    }
}

/** After a reboot / app update: re-arm reminders and try to bring JARVIS back (or tell the user to tap). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Reminders.rescheduleAll(ctx)
        val prefs = Prefs(ctx)
        if (prefs.wantOn) {
            Watchdog.schedule(ctx)
            Watchdog.check(ctx)
        }
    }
}

/** Speaks the reminder out loud TWICE in a friendly way, then stops. */
class ReminderService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var speaker: Speaker? = null
    private var round = 0
    private var text = ""
    private var id = -1
    private var begun = false
    private var maxRounds = 2

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        id = intent?.getIntExtra("id", -1) ?: -1
        val r = Reminders.all(this).firstOrNull { it.id == id }
        val prefs = Prefs(this)
        val name = prefs.assistantName
        Reminders.channel(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, Reminders.channelId())
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(if (r?.task == Briefing.TASK) "☀ Morning briefing" else "⏰ " + (r?.task ?: "Reminder"))
            .setContentText("Reminder from $name")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(open).setAutoCancel(true).build()
        // Android requires startForeground() right away when started with startForegroundService()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(99, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(99, n)
        } catch (_: Exception) {
            getSystemService(NotificationManager::class.java).notify(id, n)
        }
        if (r == null) { stopSelf(); return START_NOT_STICKY }
        if (begun) return START_NOT_STICKY
        begun = true

        val deva = r.task.any { it.code in 0x0900..0x097F }
        val lang = if (deva) (if (prefs.lang == "mr-IN") "mr-IN" else "hi-IN") else "en-IN"
        val isBriefing = r.task == Briefing.TASK
        text = if (deva) "${r.task}. आत्ता वेळ झाली आहे." else "Hey Rohit! $name here. It's time to ${r.task}."
        maxRounds = if (isBriefing) 1 else 2

        speaker = Speaker(this) {
            main.post {
                round++
                if (round < maxRounds) main.postDelayed({ say() }, 4000) else finish()
            }
        }
        speaker?.configure(prefs.voiceName, prefs.pitch, prefs.rate)
        speaker?.setLanguage(lang)
        speaker?.setMood(Mood.HAPPY)
        if (isBriefing) {
            Thread {
                val t = try { Briefing.build(this) } catch (_: Exception) { "Good morning Rohit! Have a wonderful day." }
                main.post { text = t; say() }
            }.start()
        } else main.postDelayed({ say() }, 600)
        main.postDelayed({ if (begun) finish() }, 120_000)   // safety net
        return START_NOT_STICKY
    }

    private fun say() {
        val s = speaker ?: return
        s.begin(); s.feed(text); s.end()
    }

    private fun finish() {
        if (!begun) return
        begun = false
        Reminders.fired(this, id)
        speaker?.shutdown(); speaker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        speaker?.shutdown()
        super.onDestroy()
    }
}
