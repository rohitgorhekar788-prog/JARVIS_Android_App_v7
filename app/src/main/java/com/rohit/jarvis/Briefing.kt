package com.rohit.jarvis

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Morning briefing: weather (free Open-Meteo, no key), today's reminders, calendar and to-do list. */
object Briefing {
    const val TASK = "__briefing__"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()

    private fun get(url: String): JSONObject? = try {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) null else JSONObject(r.body?.string() ?: "{}")
        }
    } catch (_: Exception) { null }

    private fun wmo(c: Int) = when (c) {
        0 -> "clear"; 1 -> "mostly clear"; 2 -> "partly cloudy"; 3 -> "cloudy"
        45, 48 -> "foggy"; in 51..57 -> "drizzly"; in 61..67 -> "rainy"; in 71..77 -> "snowy"
        in 80..82 -> "showery"; in 95..99 -> "stormy"; else -> "calm"
    }

    /** Blocking – call from a background thread. */
    fun weather(city: String): String? {
        val g = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + Uri.encode(city)) ?: return null
        val loc = g.optJSONArray("results")?.optJSONObject(0) ?: return null
        val lat = loc.optDouble("latitude"); val lon = loc.optDouble("longitude")
        val f = get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=1") ?: return null
        val cur = f.optJSONObject("current") ?: return null
        val d = f.optJSONObject("daily")
        val temp = Math.round(cur.optDouble("temperature_2m")).toInt()
        val sb = StringBuilder("In $city it's $temp degrees and ${wmo(cur.optInt("weather_code"))}.")
        if (d != null) {
            val hi = d.optJSONArray("temperature_2m_max")?.optDouble(0)
            val lo = d.optJSONArray("temperature_2m_min")?.optDouble(0)
            val rain = d.optJSONArray("precipitation_probability_max")?.optInt(0)
            if (hi != null && lo != null) sb.append(" Today's high is ${Math.round(hi)} and the low is ${Math.round(lo)}.")
            if (rain != null && rain >= 30) sb.append(" There's a $rain percent chance of rain, so take an umbrella.")
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ calendar
    private fun canReadCalendar(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun todayEvents(ctx: Context): List<Pair<String, Long>> {
        if (!canReadCalendar(ctx)) return emptyList()
        val c = Calendar.getInstance()
        val from = c.timeInMillis
        c.set(Calendar.HOUR_OF_DAY, 23); c.set(Calendar.MINUTE, 59)
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, from); ContentUris.appendId(b, c.timeInMillis)
        val out = ArrayList<Pair<String, Long>>()
        try {
            ctx.contentResolver.query(b.build(),
                arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
                null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { cur ->
                while (cur.moveToNext()) out += (cur.getString(0) ?: "Event") to cur.getLong(1)
            }
        } catch (_: Exception) {}
        return out
    }

    fun calendarText(ctx: Context): String {
        if (!canReadCalendar(ctx)) return "I need calendar permission. Open JARVIS settings and allow it."
        val e = todayEvents(ctx)
        if (e.isEmpty()) return "Your calendar is clear for the rest of today."
        val f = SimpleDateFormat("h:mm a", Locale.ENGLISH)
        return "You have ${e.size} event" + (if (e.size > 1) "s" else "") + " today. " +
            e.take(5).joinToString(" ") { "${it.first} at ${f.format(Date(it.second))}." }
    }

    /** Opens the calendar editor pre-filled; you only tap Save. */
    fun addEvent(ctx: Context, title: String, begin: Long): String {
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + 3_600_000L)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return "I opened your calendar with $title. Tap Save to add it."
    }

    // ------------------------------------------------------------------ briefing
    fun build(ctx: Context): String {
        val prefs = Prefs(ctx)
        val now = Date()
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greet = when { h < 12 -> "Good morning"; h < 17 -> "Good afternoon"; else -> "Good evening" }
        val sb = StringBuilder("$greet Rohit! Today is " + SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH).format(now) + ". ")

        weather(prefs.city)?.let { sb.append(it).append(' ') }

        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 23); c.set(Calendar.MINUTE, 59)
        val rem = Reminders.all(ctx).filter { it.task != TASK && it.timeMillis <= c.timeInMillis }
        if (rem.isNotEmpty()) {
            val f = SimpleDateFormat("h:mm a", Locale.ENGLISH)
            sb.append("You have ${rem.size} reminder" + (if (rem.size > 1) "s" else "") + " today: ")
            sb.append(rem.take(4).joinToString(", ") { "${it.task} at ${f.format(Date(it.timeMillis))}" }).append(". ")
        }
        val ev = todayEvents(ctx)
        if (ev.isNotEmpty()) {
            val f = SimpleDateFormat("h:mm a", Locale.ENGLISH)
            sb.append("On your calendar: ").append(ev.take(4).joinToString(", ") { "${it.first} at ${f.format(Date(it.second))}" }).append(". ")
        }
        val todo = Store.lists(ctx)["todo"].orEmpty()
        if (todo.isNotEmpty()) sb.append("You have ${todo.size} item" + (if (todo.size > 1) "s" else "") + " on your to-do list. ")
        sb.append("Have a wonderful day!")
        return sb.toString()
    }

    // ------------------------------------------------------- daily auto-briefing
    fun dailyTime(ctx: Context): Pair<Int, Int>? {
        val r = Reminders.all(ctx).firstOrNull { it.task == TASK } ?: return null
        val c = Calendar.getInstance(); c.timeInMillis = r.timeMillis
        return c.get(Calendar.HOUR_OF_DAY) to c.get(Calendar.MINUTE)
    }

    fun clearDaily(ctx: Context) {
        Reminders.all(ctx).filter { it.task == TASK }.forEach { Reminders.remove(ctx, it.id) }
    }

    fun setDaily(ctx: Context, hour: Int, minute: Int) {
        clearDaily(ctx)
        Reminders.add(ctx, TASK, Reminders.nextAt(hour, minute), true)
    }
}
