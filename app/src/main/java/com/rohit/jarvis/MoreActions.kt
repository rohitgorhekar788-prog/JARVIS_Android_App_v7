package com.rohit.jarvis

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.telephony.SmsManager
import org.json.JSONObject
import java.util.Calendar

/** Conversation styles. The text is added to the AI's instructions. */
object Personas {
    val all = listOf(
        "friend" to "Friend", "teacher" to "Teacher", "coach" to "Coach", "funny" to "Funny",
        "practice" to "English practice", "interview" to "Interview", "translator" to "Translator",
    )

    fun label(id: String) = all.firstOrNull { it.first == id }?.second ?: "Friend"

    fun prompt(id: String): String = when (id) {
        "teacher" -> "STYLE: Act as a patient teacher. Explain step by step with simple examples, then check understanding with one quick question."
        "coach" -> "STYLE: Act as a motivating life and fitness coach: encouraging, practical, short action steps, celebrate progress."
        "funny" -> "STYLE: Be witty and funny: light jokes and playful teasing, but still genuinely helpful."
        "practice" -> "STYLE: ENGLISH SPEAKING PRACTICE. Chat naturally in simple, clear English. After each user message, if there were grammar or word mistakes, " +
            "give the corrected sentence in one short line starting with 'Better way to say it:', then continue with a friendly follow-up question. " +
            "After about five exchanges give a score out of 10 with one tip."
        "interview" -> "STYLE: MOCK INTERVIEW for a software engineer role. You are the interviewer. Ask exactly ONE question at a time " +
            "(mix of technical, problem-solving and HR). After the user answers, give very short feedback (one strength, one improvement) and a score out of 10, then ask the next question."
        "translator" -> "STYLE: TRANSLATOR. Translate everything the user says: English -> Marathi, Marathi or Hindi -> English, unless they name another target language. " +
            "Output only the translation, nothing else."
        else -> "STYLE: Be a warm, playful best friend."
    }
}

/** The long tail of things JARVIS can do: SMS, notes, lists, expenses, calendar, phone controls, camera … */
object More {
    private fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun go(ctx: Context, i: Intent) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i) }

    private fun openApp(ctx: Context, extras: Intent.() -> Unit) {
        go(ctx, Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).apply(extras))
    }

    /** Returns the sentence to speak, or null if [type] is unknown. */
    fun run(ctx: Context, type: String, j: JSONObject): String? = when (type) {
        // ---- phone control
        "lock" -> Controls.lock()
        "screenshot" -> Controls.screenshot()
        "home" -> Controls.home()
        "back" -> Controls.back()
        "recents" -> Controls.recents()
        "notifications_panel" -> Controls.notifications()
        "quick_settings" -> Controls.quickSettings()
        "power_menu" -> Controls.powerMenu()
        "ringer" -> Controls.ringer(ctx, j.optString("mode"))
        "dnd" -> Controls.dnd(ctx, j.optBoolean("on", true))
        "brightness" -> Controls.brightness(ctx, j.optInt("level", 50))
        "wifi" -> Controls.wifi(ctx)
        "bluetooth" -> Controls.bluetooth(ctx)
        "airplane" -> Controls.airplane(ctx)
        "volume" -> Controls.volume(ctx, j.optString("cmd"), j.optInt("level", 50))
        "media" -> Controls.media(ctx, j.optString("cmd"))
        "camera" -> camera(ctx, j.optBoolean("selfie", false))
        // ---- messages
        "sms" -> sms(ctx, j.optString("name"), j.optString("text"))
        "read_sms" -> readSms(ctx)
        "read_notifications" -> NotifStore.summary(ctx)
        "reply" -> NotifStore.reply(ctx, j.optString("name"), j.optString("text"))
        // ---- day planning
        "briefing" -> briefing(ctx)
        "calendar_today" -> Briefing.calendarText(ctx)
        "calendar_add" -> {
            val c = Calendar.getInstance()
            c.set(Calendar.HOUR_OF_DAY, j.optInt("hour", 9)); c.set(Calendar.MINUTE, j.optInt("minute", 0)); c.set(Calendar.SECOND, 0)
            if (j.optBoolean("tomorrow", false)) c.add(Calendar.DAY_OF_YEAR, 1)
            else if (c.timeInMillis < System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
            Briefing.addEvent(ctx, j.optString("title", "Event"), c.timeInMillis)
        }
        "pomodoro" -> pomodoro(ctx)
        "habit" -> habit(ctx, j.optString("task"), j.optInt("every_min", 60))
        // ---- notes, lists, money
        "note" -> { Store.addNote(ctx, j.optString("text")); "Noted." }
        "read_notes" -> notes(ctx)
        "list_add" -> {
            val l = Store.listName(j.optString("list")); Store.addToList(ctx, l, j.optString("item"))
            "Added ${j.optString("item")} to your $l list."
        }
        "list_read" -> readList(ctx, Store.listName(j.optString("list")))
        "list_remove" -> {
            val l = Store.listName(j.optString("list"))
            if (Store.removeFromList(ctx, l, j.optString("item"))) "Removed ${j.optString("item")} from your $l list."
            else "I couldn't find ${j.optString("item")} on your $l list."
        }
        "list_clear" -> { Store.clearList(ctx, Store.listName(j.optString("list"))); "Cleared your ${Store.listName(j.optString("list"))} list." }
        "expense" -> {
            Store.addExpense(ctx, j.optDouble("amount", 0.0), j.optString("what"))
            "Saved. ${Store.money(j.optDouble("amount", 0.0))} rupees for ${j.optString("what").ifBlank { "misc" }}."
        }
        "spent" -> {
            val month = j.optString("period") == "month"
            "You spent ${Store.money(Store.spent(ctx, month))} rupees " + if (month) "this month." else "today."
        }
        // ---- AI helpers that need the screen
        "clipboard" -> { openApp(ctx) { putExtra("tab", 1).putExtra("clipboard", true) }; "Okay, reading your clipboard." }
        "look" -> {
            openApp(ctx) { putExtra("tab", 2).putExtra("studio_prompt", j.optString("question")).putExtra("studio_kind", "vision").putExtra("studio_go", true) }
            "Okay, show me. Point the camera at it."
        }
        "persona" -> {
            val id = j.optString("mode", "friend")
            Prefs(ctx).persona = id
            "Okay! ${Personas.label(id)} mode is on."
        }
        else -> null
    }

    // ---------------------------------------------------------------- bits

    private fun camera(ctx: Context, selfie: Boolean): String {
        val i = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        if (selfie) { i.putExtra("android.intent.extras.CAMERA_FACING", 1); i.putExtra("android.intent.extra.USE_FRONT_CAMERA", true) }
        go(ctx, i)
        return "Opening the camera. Say cheese!"
    }

    private fun briefing(ctx: Context): String {
        Thread {
            val t = try { Briefing.build(ctx) } catch (_: Exception) { "Sorry, I couldn't prepare your briefing." }
            JarvisService.say(ctx, t)
        }.start()
        return "Sure! One moment."
    }

    private fun pomodoro(ctx: Context): String {
        val now = System.currentTimeMillis()
        Reminders.add(ctx, "take a five minute break. Your focus session is complete", now + 25 * 60_000L, false)
        Reminders.add(ctx, "get back to focus. Your break is over", now + 30 * 60_000L, false)
        return "Pomodoro started. Twenty five minutes of focus. You've got this!"
    }

    private fun habit(ctx: Context, task: String, every: Int): String {
        if (task.isBlank()) return "What should I remind you about?"
        val e = every.coerceAtLeast(5)
        val now = System.currentTimeMillis()
        Reminders.add(ctx, task, Reminders.nextInterval(now, e, now), false, e)
        val label = if (e % 60 == 0) "${e / 60} hour" + (if (e / 60 > 1) "s" else "") else "$e minutes"
        return "Okay! I'll remind you to $task every $label, between 7 in the morning and 10 at night."
    }

    private fun sms(ctx: Context, name: String, text: String): String {
        if (!has(ctx, Manifest.permission.SEND_SMS)) return "I need SMS permission. Open JARVIS settings and allow it."
        val c = Actions.findContact(ctx, name) ?: return "I couldn't find $name in your contacts."
        return try {
            val sm = @Suppress("DEPRECATION") SmsManager.getDefault()
            val parts = sm.divideMessage(text)
            sm.sendMultipartTextMessage(c.second, null, parts, null, null)
            "SMS sent to ${c.first}."
        } catch (e: Exception) { "Sorry, the SMS failed." }
    }

    private fun readSms(ctx: Context): String {
        if (!has(ctx, Manifest.permission.READ_SMS)) return "I need SMS permission. Open JARVIS settings and allow it."
        val out = ArrayList<String>()
        try {
            ctx.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body"), null, null, "date DESC")?.use { c ->
                while (c.moveToNext() && out.size < 3) {
                    val addr = c.getString(0) ?: "Unknown"
                    out += "${Actions.contactName(ctx, addr) ?: addr}: ${(c.getString(1) ?: "").take(100)}"
                }
            }
        } catch (_: Exception) {}
        return if (out.isEmpty()) "You have no recent text messages." else "Your latest messages. " + out.joinToString(". ") + "."
    }

    private fun notes(ctx: Context): String {
        val n = Store.notes(ctx)
        if (n.isEmpty()) return "You have no notes yet."
        return "You have ${n.size} note" + (if (n.size > 1) "s" else "") + ". " + n.take(4).joinToString(". ") { it.text } + "."
    }

    private fun readList(ctx: Context, list: String): String {
        val l = Store.lists(ctx)[list].orEmpty()
        return if (l.isEmpty()) "Your $list list is empty." else "Your $list list has ${l.size} item" + (if (l.size > 1) "s" else "") + ": " + l.joinToString(", ") + "."
    }
}
