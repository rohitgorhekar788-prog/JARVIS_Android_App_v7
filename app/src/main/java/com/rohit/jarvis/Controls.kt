package com.rohit.jarvis

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/** "JARVIS Phone Control": lets JARVIS press Home/Back, lock the screen, take a screenshot, open the power menu. It reads nothing. */
class ControlService : AccessibilityService() {
    companion object {
        @Volatile var instance: ControlService? = null
        fun isEnabled(ctx: Context): Boolean {
            val v = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            return v?.contains(ctx.packageName + "/" + ControlService::class.java.name) == true ||
                v?.contains(ctx.packageName + "/.ControlService") == true
        }
    }
    override fun onServiceConnected() { instance = this; Buddy.attach(this) }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; Buddy.detach(); return super.onUnbind(intent) }

    /** Only used to know which app is in front, so the home-screen buddy shows ONLY on the home screen. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            Buddy.onForeground(event.packageName?.toString())
        }
    }
    override fun onInterrupt() {}
}

object Controls {
    private fun go(ctx: Context, i: Intent) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i) }

    private fun global(action: Int, ok: String): String {
        val s = ControlService.instance
            ?: return "Please turn on “JARVIS Phone Control” in Accessibility settings first."
        return if (s.performGlobalAction(action)) ok else "Sorry, I couldn't do that."
    }

    fun lock(): String =
        if (Build.VERSION.SDK_INT < 28) "Locking needs Android 9 or newer."
        else global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "Locking the phone.")

    fun screenshot(): String =
        if (Build.VERSION.SDK_INT < 28) "Screenshots need Android 9 or newer."
        else global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "Screenshot taken.")

    fun home() = global(AccessibilityService.GLOBAL_ACTION_HOME, "Going home.")
    fun back() = global(AccessibilityService.GLOBAL_ACTION_BACK, "Going back.")
    fun recents() = global(AccessibilityService.GLOBAL_ACTION_RECENTS, "Here are your recent apps.")
    fun notifications() = global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Opening notifications.")
    fun quickSettings() = global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Opening quick settings.")
    fun powerMenu() = global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG, "I opened the power menu. Tap Power off to switch the phone off.")

    // ------------------------------------------------------------------ sound
    fun ringer(ctx: Context, mode: String): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return try {
            when (mode) {
                "silent" -> { am.ringerMode = AudioManager.RINGER_MODE_SILENT; "Silent mode on." }
                "vibrate" -> { am.ringerMode = AudioManager.RINGER_MODE_VIBRATE; "Vibrate mode on." }
                else -> { am.ringerMode = AudioManager.RINGER_MODE_NORMAL; "Sound is back on." }
            }
        } catch (e: SecurityException) {
            go(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            "Please allow Do Not Disturb access for JARVIS, then ask again."
        }
    }

    fun dnd(ctx: Context, on: Boolean): String {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            go(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return "Please allow Do Not Disturb access for JARVIS, then ask again."
        }
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        return if (on) "Do not disturb is on." else "Do not disturb is off."
    }

    fun volume(ctx: Context, cmd: String, pct: Int): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        when (cmd) {
            "up" -> { repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }; return "Volume up." }
            "down" -> { repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }; return "Volume down." }
            "max" -> { am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI); return "Volume at maximum." }
            "mute" -> { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI); return "Muted." }
        }
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * pct.coerceIn(0, 100) / 100), AudioManager.FLAG_SHOW_UI)
        return "Volume set to $pct percent."
    }

    fun media(ctx: Context, cmd: String): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val (code, say) = when (cmd) {
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE to "Paused."
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY to "Playing."
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT to "Next track."
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS to "Previous track."
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "Okay."
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return say
    }

    // -------------------------------------------------------------- brightness
    fun brightness(ctx: Context, pct: Int): String {
        if (!Settings.System.canWrite(ctx)) {
            go(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            return "Please allow JARVIS to change system settings, then ask again."
        }
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (pct.coerceIn(1, 100) * 255 / 100))
        return "Brightness set to $pct percent."
    }

    // ----------------------------------------- Wi-Fi / Bluetooth (Android only allows panels)
    fun wifi(ctx: Context): String {
        go(ctx, Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS))
        return "Here are the Wi-Fi controls. Android needs you to tap the switch."
    }

    fun bluetooth(ctx: Context): String {
        go(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        return "Here are the Bluetooth settings. Android needs you to tap the switch."
    }

    fun airplane(ctx: Context): String {
        go(ctx, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
        return "Here is airplane mode."
    }
}
