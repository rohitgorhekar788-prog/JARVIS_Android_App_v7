package com.rohit.jarvis

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import org.json.JSONObject

/** Everything JARVIS can DO on the phone. Each function returns the sentence JARVIS should say. */
object Actions {

    private fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun go(ctx: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    fun run(ctx: Context, j: JSONObject): String = try {
        when (j.optString("type")) {
            "call" -> call(ctx, j.optString("name"))
            "whatsapp" -> whatsapp(ctx, j.optString("name"), j.optString("text"))
            "open_app" -> openApp(ctx, j.optString("name"))
            "flashlight" -> flashlight(ctx, j.optBoolean("on", true))
            "alarm" -> alarm(ctx, j.optInt("hour"), j.optInt("minute"))
            "timer" -> timer(ctx, j.optInt("seconds"))
            "navigate" -> navigate(ctx, j.optString("place"))
            "youtube" -> youtube(ctx, j.optString("query"))
            "search" -> search(ctx, j.optString("query"))
            "reminder" -> reminder(ctx, j.optString("task"), j.optInt("hour", -1), j.optInt("minute", 0), j.optInt("in_minutes", 0))
            "image" -> studio(ctx, j.optString("prompt"), "image")
            "video" -> studio(ctx, j.optString("prompt"), "video")
            else -> More.run(ctx, j.optString("type"), j) ?: "Sorry, I can't do that yet."
        }
    } catch (e: Exception) {
        "Sorry, that failed: ${e.message}"
    }

    // ----------------------------------------------------------------- contacts

    fun findContact(ctx: Context, name: String): Pair<String, String>? {
        val digits = name.filter { it.isDigit() || it == '+' }
        if (digits.length >= 8) return name to digits
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return null
        ctx.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%${name.trim()}%"), null,
        )?.use { c ->
            var best: Pair<String, String>? = null
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                val num = c.getString(1) ?: continue
                val b = best
                if (b == null || n.length < b.first.length) best = n to num   // shortest name = closest match
            }
            return best
        }
        return null
    }

    /** Phone number -> contact name (for "Rahul is calling you"). */
    fun contactName(ctx: Context, number: String?): String? {
        if (number.isNullOrBlank() || !has(ctx, Manifest.permission.READ_CONTACTS)) return null
        return try {
            val uri = Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(uri, arrayOf(android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) { null }
    }

    private fun noContact(ctx: Context, name: String) =
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) "I need the contacts permission. Open JARVIS settings and allow it."
        else "I couldn't find $name in your contacts."

    // -------------------------------------------------------------------- calls

    private fun call(ctx: Context, name: String): String {
        val c = findContact(ctx, name) ?: return noContact(ctx, name)
        val uri = Uri.parse("tel:" + Uri.encode(c.second))
        if (has(ctx, Manifest.permission.CALL_PHONE)) go(ctx, Intent(Intent.ACTION_CALL, uri))
        else go(ctx, Intent(Intent.ACTION_DIAL, uri))
        return "Calling ${c.first}."
    }

    // ----------------------------------------------------------------- whatsapp

    private fun installed(ctx: Context, pkg: String) =
        try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    private fun whatsapp(ctx: Context, name: String, text: String): String {
        val c = findContact(ctx, name) ?: return noContact(ctx, name)
        val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { installed(ctx, it) }
            ?: return "WhatsApp is not installed."
        var num = c.second.filter { it.isDigit() }
        if (num.length == 10) num = "91$num" else if (num.startsWith("0")) num = "91" + num.trimStart('0')
        val url = "https://wa.me/$num" + if (text.isNotBlank()) "?text=" + Uri.encode(text) else ""
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg)
        if (text.isNotBlank()) WaAccessibilityService.arm()
        go(ctx, i)
        return when {
            text.isBlank() -> "Opening WhatsApp chat with ${c.first}."
            WaAccessibilityService.isEnabled(ctx) -> "Sending your WhatsApp message to ${c.first}."
            else -> "I opened the chat for ${c.first}. Turn on JARVIS accessibility so I can press send for you."
        }
    }

    // --------------------------------------------------------------------- apps

    private fun openApp(ctx: Context, name: String): String {
        val q = name.lowercase().filter { it.isLetterOrDigit() }
        if (q.isEmpty()) return "Which app?"
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val hit = apps
            .filter { it.loadLabel(pm).toString().lowercase().filter { ch -> ch.isLetterOrDigit() }.contains(q) }
            .minByOrNull { it.loadLabel(pm).length }
            ?: return "I couldn't find an app called $name."
        val launch = pm.getLaunchIntentForPackage(hit.activityInfo.packageName) ?: return "I can't open that app."
        go(ctx, launch)
        return "Opening ${hit.loadLabel(pm)}."
    }

    // ----------------------------------------------------------------- hardware

    private fun flashlight(ctx: Context, on: Boolean): String {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "No flashlight found."
        cm.setTorchMode(id, on)
        return if (on) "Flashlight on." else "Flashlight off."
    }

    fun battery(ctx: Context): String {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return "Battery is at ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} percent."
    }

    // -------------------------------------------------------------- alarm/timer

    private fun alarm(ctx: Context, h: Int, m: Int): String {
        go(ctx, Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        return "Alarm set for %d:%02d.".format(h, m)
    }

    private fun timer(ctx: Context, sec: Int): String {
        go(ctx, Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, sec).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        return if (sec >= 60) "Timer set for ${sec / 60} minutes." else "Timer set for $sec seconds."
    }

    // -------------------------------------------------------- reminders + studio

    private fun reminder(ctx: Context, task: String, hour: Int, minute: Int, inMin: Int): String {
        if (task.isBlank()) return "What should I remind you about?"
        val t = when {
            inMin > 0 -> System.currentTimeMillis() + inMin * 60_000L
            hour in 0..23 -> Reminders.nextAt(hour, minute)
            else -> return "At what time should I remind you?"
        }
        Reminders.add(ctx, task, t, false)
        val label = java.text.SimpleDateFormat("h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(t))
        return "Okay! I'll remind you to $task at $label."
    }

    private fun studio(ctx: Context, prompt: String, kind: String): String {
        if (prompt.isBlank()) return "What should I create?"
        go(ctx, Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("tab", 2).putExtra("studio_prompt", prompt).putExtra("studio_kind", kind).putExtra("studio_go", true))
        return if (kind == "video") "Creating your video. It takes a minute or two." else "Creating your image now."
    }

    // ---------------------------------------------------------------- web / maps

    private fun navigate(ctx: Context, place: String): String {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place)))
        i.setPackage("com.google.android.apps.maps")
        try { go(ctx, i) } catch (_: Exception) {
            go(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))))
        }
        return "Navigating to $place."
    }

    private fun youtube(ctx: Context, q: String): String {
        go(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))))
        return "Searching YouTube for $q."
    }

    private fun search(ctx: Context, q: String): String {
        go(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
        return "Searching for $q."
    }
}
