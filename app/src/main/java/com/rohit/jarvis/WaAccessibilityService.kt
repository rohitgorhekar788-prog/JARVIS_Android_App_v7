package com.rohit.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Scoped to WhatsApp ONLY (see res/xml/wa_accessibility.xml).
 * When JARVIS opens a chat with a pre-filled message it presses the green Send button for you.
 */
class WaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile private var armedUntil = 0L

        fun arm() { armedUntil = System.currentTimeMillis() + 15_000 }

        fun isEnabled(ctx: Context): Boolean {
            val v = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            return v?.contains(ctx.packageName + "/" + WaAccessibilityService::class.java.name) == true
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (System.currentTimeMillis() > armedUntil) return
        val root = rootInActiveWindow ?: return
        val btn = findSend(root) ?: return
        if (btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            armedUntil = 0
            Bus.add(Msg(false, "✓ WhatsApp message sent."))
        }
    }

    private fun findSend(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (id in listOf("com.whatsapp:id/send", "com.whatsapp.w4b:id/send")) {
            root.findAccessibilityNodeInfosByViewId(id).firstOrNull()?.let { return it }
        }
        return root.findAccessibilityNodeInfosByText("Send").firstOrNull { it.isClickable }
    }

    override fun onInterrupt() {}
}
