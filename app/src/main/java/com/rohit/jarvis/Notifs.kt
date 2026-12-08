package com.rohit.jarvis

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Lets JARVIS read your incoming notifications (WhatsApp etc.) and reply to chats by voice. */
class NotifService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) { NotifStore.onPosted(applicationContext, sbn) }
    override fun onListenerConnected() { NotifStore.connected = true }
    override fun onListenerDisconnected() { NotifStore.connected = false }
}

class Incoming(
    val pkg: String, val app: String, val title: String, val text: String, val time: Long,
    val reply: Notification.Action?,
)

object NotifStore {
    private val items = ArrayList<Incoming>()
    @Volatile var connected = false

    fun enabled(ctx: Context): Boolean {
        val v = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
        return v?.contains(ctx.packageName) == true
    }

    private fun isMessaging(pkg: String) =
        pkg.contains("whatsapp") || pkg.contains("telegram") || pkg.contains("messaging") ||
            pkg.contains("mms") || pkg.contains("sms") || pkg.contains("signal") || pkg.contains("instagram")

    fun onPosted(ctx: Context, sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == ctx.packageName || sbn.isOngoing) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() || text.isEmpty()) return
        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        val app = try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (_: Exception) { sbn.packageName }
        synchronized(items) {
            items.removeAll { it.pkg == sbn.packageName && it.title == title && it.text == text }
            items += Incoming(sbn.packageName, app, title, text, sbn.postTime, reply)
            while (items.size > 40) items.removeAt(0)
        }
        if (Prefs(ctx).announceMsgs && isMessaging(sbn.packageName)) {
            JarvisService.announce("New message from $title. ${text.take(120)}")
        }
    }

    fun recent(limit: Int, messagingOnly: Boolean = false): List<Incoming> = synchronized(items) {
        items.filter { !messagingOnly || isMessaging(it.pkg) }.takeLast(limit).reversed()
    }

    /** What JARVIS says when you ask "who messaged me?" */
    fun summary(ctx: Context): String {
        if (!enabled(ctx)) return "I need notification access. Open JARVIS settings and enable it."
        val l = recent(5)
        if (l.isEmpty()) return "You have no new notifications."
        val sb = StringBuilder("You have ${l.size} recent notification" + (if (l.size > 1) "s" else "") + ". ")
        l.forEach { sb.append("${it.title} on ${it.app}: ${it.text.take(90)}. ") }
        return sb.toString()
    }

    /** Sends a quick reply straight from the notification (no need to open WhatsApp). */
    fun reply(ctx: Context, who: String, text: String): String {
        if (!enabled(ctx)) return "I need notification access to reply. Open JARVIS settings and enable it."
        val n = synchronized(items) {
            items.lastOrNull { it.reply != null && (who.isBlank() || it.title.contains(who, ignoreCase = true)) }
        } ?: return if (who.isBlank()) "I couldn't find a recent message to reply to." else "I couldn't find a recent message from $who."
        val act = n.reply ?: return "That chat doesn't support quick reply."
        return try {
            val inputs = act.remoteInputs ?: return "That chat doesn't support quick reply."
            val b = Bundle()
            inputs.forEach { b.putCharSequence(it.resultKey, text) }
            val i = Intent()
            RemoteInput.addResultsToIntent(inputs, i, b)
            act.actionIntent.send(ctx, 0, i)
            "Reply sent to ${n.title}."
        } catch (e: Exception) { "Sorry, the reply failed." }
    }
}
