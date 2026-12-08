package com.rohit.jarvis

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * Instant, offline command parser (no AI, no delay). Anything it does not understand goes to the AI,
 * which can also trigger the same actions.
 */
object Commands {
    private val I = RegexOption.IGNORE_CASE

    private val wa1 = Regex("^(?:please )?(?:send |text )?(?:a )?(?:whatsapp|whats app|watsapp)(?: message)?(?: to)?\\s+(.+?)\\s+(?:saying|say|that|message|text|:)\\s+(.+)$", I)
    private val wa2 = Regex("^(?:please )?(?:send (?:a )?message to|message|text|tell)\\s+(.+?)\\s+(?:on whatsapp\\s+)?(?:saying|that|:)\\s+(.+)$", I)
    private val callEn = Regex("^(?:please )?(?:call|phone|dial|ring)\\s+(.+)$", I)
    private val callMr = Regex("^(.+?)\\s+(?:la|ko|ला|को)\\s+(?:call|phone|fon|फोन|कॉल)\\s*(?:kar|kara|karo|कर|करा|करो)?$", I)
    private val openRx = Regex("^(?:please )?(?:open|launch|start|उघड|खोल)\\s+(.+)$", I)
    private val alarm = Regex("(?:set (?:an |the )?alarm|wake me up).*?(\\d{1,2})(?:[:. ](\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?", I)
    private val timer = Regex("timer.*?(\\d+)\\s*(second|sec|minute|min|hour)", I)
    private val nav = Regex("^(?:navigate|directions|take me|drive|go)\\s+(?:me )?to\\s+(?!sleep\\b|bed\\b|home\\b|school\\b|work\\b)(.+)$", I)
    private val yt = Regex("^(?:play|search|watch)\\s+(.+?)\\s+on youtube$", I)
    private val remAt = Regex("^remind me (?:at|by) (\\d{1,2})(?:[:. ](\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?\\s*(?:to|about|that)\\s+(.+)$", I)
    private val remAt2 = Regex("^remind me (?:to|about|that)\\s+(.+?)\\s+(?:at|by) (\\d{1,2})(?:[:. ](\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?$", I)
    private val remIn = Regex("^remind me in (\\d+)\\s*(minute|min|hour)s?\\s*(?:to|about|that)\\s+(.+)$", I)
    private val remIn2 = Regex("^remind me (?:to|about|that)\\s+(.+?)\\s+in (\\d+)\\s*(minute|min|hour)s?$", I)
    private val vid = Regex("^(?:please )?(?:generate|create|make)\\s+(?:me )?(?:an? |the )?(?:video|clip|animation)\\s*(?:of|about|showing|with)?\\s*(.+)$", I)
    private val img = Regex("^(?:please )?(?:(?:generate|create|make|draw|imagine|paint)\\s+(?:me )?(?:an? |the )?(?:image|picture|photo|pic|illustration|art)\\s*(?:of|about|showing|with)?\\s*|draw\\s+)(.+)$", I)

    // ---- v4 additions ---------------------------------------------------------
    private val smsRx = Regex("^(?:please )?(?:send )?(?:an? )?(?:sms|text message)(?: to)?\\s+(.+?)\\s+(?:saying|say|that|:)\\s+(.+)$", I)
    private val replyRx = Regex("^reply(?: to (.+?))?\\s*(?:saying|with|that|:)\\s+(.+)$", I)
    private val habitRx = Regex("^remind me to (.+?) every (?:(\\d+) )?(hour|minute|min)s?$", I)
    private val briefRx = Regex("^(?:good morning|morning briefing|daily briefing|brief me|give me my briefing|what'?s my day|what is my day)\\b", I)
    private val calAddRx = Regex("^(?:add|schedule|create)\\s+(?:an? )?(.+?)\\s+(?:(today|tomorrow)\\s+)?(?:at|@)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?(?:\\s+(?:in|to|on) (?:my )?calendar)?$", I)
    private val calTodayRx = Regex("^(?:what'?s|what is|show|read|check|do i have|any).*\\b(?:calendar|schedule|agenda|meetings?|events?)\\b", I)
    private val readSmsRx = Regex("^(?:read|check|show|any|do i have).*\\b(?:sms|text messages?)\\b", I)
    private val notifRx = Regex("^(?:read|check|show|any|do i have|what are)\\b.*\\b(?:notifications?|whatsapp|new messages?|messages)\\b", I)
    private val whoRx = Regex("^who (?:messaged|texted|whatsapped|sent|pinged)\\b", I)
    private val lockRx = Regex("\\block (?:the |my )?(?:phone|screen)\\b", I)
    private val shotRx = Regex("\\b(?:take|capture)\\b.*\\bscreenshot\\b|^screenshot$", I)
    private val homeRx = Regex("^(?:go (?:to )?)?home(?: screen)?$", I)
    private val backRx = Regex("^(?:go )?back$", I)
    private val recentsRx = Regex("\\brecent apps\\b|\\brecents\\b", I)
    private val panelRx = Regex("^(?:open|pull down) (?:the )?(?:notifications?|notification panel|notification shade)$", I)
    private val qsRx = Regex("\\bquick settings\\b", I)
    private val powerRx = Regex("\\bpower (?:menu|off)\\b|\\b(?:switch off|turn off|shut ?down|restart|reboot)\\b.*\\b(?:phone|mobile|device)\\b", I)
    private val ringerRx = Regex("\\b(silent|vibrate|vibration|normal|ring|sound) mode\\b", I)
    private val ringerRx2 = Regex("^(?:put (?:the |my )?(?:phone|mobile) (?:on|to) |go |set to )(silent|vibrate)$", I)
    private val dndRx = Regex("\\bdo not disturb\\b|\\bdnd\\b", I)
    private val wifiRx = Regex("\\b(?:turn|switch|open|enable|disable)\\b.*\\bwi-?fi\\b", I)
    private val btRx = Regex("\\b(?:turn|switch|open|enable|disable)\\b.*\\bbluetooth\\b", I)
    private val airRx = Regex("\\bairplane mode\\b|\\bflight mode\\b", I)
    private val brightRx = Regex("\\bbrightness\\b", I)
    private val volPctRx = Regex("\\bvolume\\b.*?(\\d{1,3})\\s*(?:%|percent)?", I)
    private val cameraRx = Regex("^(?:take|click|capture|open)\\s+(?:a |the |my )?(selfie|photo|picture|pic)\\b", I)
    private val visionRx = Regex("^(?:what is this|what'?s this|what is that|what do you see|look at this|scan this|identify this|read this)(?: please)?$", I)
    private val clipRx = Regex("\\bclipboard\\b", I)
    private val noteRx = Regex("^(?:take |add |make |write )?(?:a |down a )?note(?: that|:)?[:,]?\\s+(.+)$", I)
    private val readNotesRx = Regex("^(?:read|show|what are)(?: me)?(?: my)? notes$", I)
    private val listAddRx = Regex("^add\\s+(.+?)\\s+to\\s+(?:my |the )?((?:shopping|grocery|groceries|todo|to-do|to do|task|tasks|buy)(?: list)?|[a-z ]+ list)$", I)
    private val listReadRx = Regex("^(?:read|show|what'?s on|what is on)(?: me)?(?: my| the)?\\s*(.*?)\\s*list$", I)
    private val listRemRx = Regex("^(?:remove|delete)\\s+(.+?)\\s+from\\s+(?:my |the )?(.+?)(?: list)?$", I)
    private val listClearRx = Regex("^(?:clear|empty)(?: my| the)?\\s+(.+?) list$", I)
    private val spentRx = Regex("^(?:i )?(?:spent|paid|expense)\\s*(?:of )?(?:rs\\.?|₹|inr)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:rupees|rs|inr)?\\s*(?:on|for|to|at)?\\s*(.*)$", I)
    private val addExpRx = Regex("^add (?:an )?expense (?:of )?(?:rs\\.?|₹)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:rupees|rs)?\\s*(?:for|on)?\\s*(.*)$", I)
    private val howMuchRx = Regex("^how much (?:did i|have i) spen[dt]\\s*(today|this month)?|^(?:total )?expenses?\\s*(today|this month)", I)
    private val personaRx = Regex("(?:switch to|start|enable|go to|use|activate|turn on)\\s+(?:the )?(friend|teacher|coach|funny|english practice|speaking practice|practice|mock interview|interview|translator|translation)(?: mode)?|^(friend|teacher|coach|funny|practice|interview|translator) mode$", I)
    private val pomoRx = Regex("\\bpomodoro\\b|^(?:start|begin) (?:a )?focus(?: session| timer| mode)?$", I)
    private val web = Regex("^(?:google|search(?: for)?|search the web for)\\s+(.+)$", I)

    /** Returns the sentence to speak, or null if this is not a phone command. */
    fun tryHandle(ctx: Context, raw: String): String? {
        val t = normalize(raw.trim().trimEnd('.', '!', '?'))
        tryMore(ctx, t)?.let { return it }

        wa1.find(t)?.let { return act(ctx, "whatsapp", "name" to it.groupValues[1], "text" to it.groupValues[2]) }
        wa2.find(t)?.let { return act(ctx, "whatsapp", "name" to it.groupValues[1], "text" to it.groupValues[2]) }
        remAt.find(t)?.let { m -> return remind(ctx, m.groupValues[4], m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        remAt2.find(t)?.let { m -> return remind(ctx, m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4]) }
        remIn.find(t)?.let { m -> return remindIn(ctx, m.groupValues[3], m.groupValues[1], m.groupValues[2]) }
        remIn2.find(t)?.let { m -> return remindIn(ctx, m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        vid.find(t)?.let { return act(ctx, "video", "prompt" to it.groupValues[1]) }
        img.find(t)?.let { return act(ctx, "image", "prompt" to it.groupValues[1]) }
        alarm.find(t)?.let { m ->
            var h = m.groupValues[1].toInt()
            val min = m.groupValues[2].ifEmpty { "0" }.toInt()
            val ap = m.groupValues[3].lowercase()
            if (ap.startsWith("p") && h < 12) h += 12
            if (ap.startsWith("a") && h == 12) h = 0
            return act(ctx, "alarm", "hour" to h, "minute" to min)
        }
        timer.find(t)?.let { m ->
            val n = m.groupValues[1].toInt()
            val unit = m.groupValues[2].lowercase()
            val sec = when { unit.startsWith("h") -> n * 3600; unit.startsWith("m") -> n * 60; else -> n }
            return act(ctx, "timer", "seconds" to sec)
        }
        yt.find(t)?.let { return act(ctx, "youtube", "query" to it.groupValues[1]) }
        nav.find(t)?.let { return act(ctx, "navigate", "place" to it.groupValues[1]) }
        callEn.find(t)?.let { return act(ctx, "call", "name" to it.groupValues[1]) }
        callMr.find(t)?.let { return act(ctx, "call", "name" to it.groupValues[1]) }

        val low = t.lowercase()
        if (low.contains("flashlight") || low.contains("torch") || low.contains("टॉर्च")) {
            val off = low.contains("off") || low.contains("band") || low.contains("बंद")
            return act(ctx, "flashlight", "on" to !off)
        }
        if (low.contains("battery")) return Actions.battery(ctx)
        openRx.find(t)?.let { return act(ctx, "open_app", "name" to it.groupValues[1]) }
        web.find(t)?.let { return act(ctx, "search", "query" to it.groupValues[1]) }
        return null
    }


    private fun tryMore(ctx: Context, t: String): String? {
        val low = t.lowercase(Locale.ROOT)

        smsRx.find(t)?.let { return act(ctx, "sms", "name" to it.groupValues[1], "text" to it.groupValues[2]) }
        replyRx.find(t)?.let { return act(ctx, "reply", "name" to it.groupValues[1], "text" to it.groupValues[2]) }
        habitRx.find(t)?.let { m ->
            val n = m.groupValues[2].ifEmpty { "1" }.toInt()
            val mins = if (m.groupValues[3].lowercase().startsWith("h")) n * 60 else n
            return act(ctx, "habit", "task" to m.groupValues[1], "every_min" to mins)
        }
        if (pomoRx.containsMatchIn(t)) return act(ctx, "pomodoro")
        if (briefRx.containsMatchIn(t)) return act(ctx, "briefing")
        calAddRx.find(t)?.let { m ->
            var h = m.groupValues[3].toInt()
            val ap = m.groupValues[5].lowercase()
            if (ap.startsWith("p") && h < 12) h += 12
            if (ap.startsWith("a") && h == 12) h = 0
            return act(ctx, "calendar_add", "title" to m.groupValues[1], "hour" to h,
                "minute" to m.groupValues[4].ifEmpty { "0" }.toInt(), "tomorrow" to (m.groupValues[2].lowercase() == "tomorrow"))
        }
        if (calTodayRx.containsMatchIn(t)) return act(ctx, "calendar_today")

        if (readSmsRx.containsMatchIn(t)) return act(ctx, "read_sms")
        if (panelRx.containsMatchIn(t)) return act(ctx, "notifications_panel")
        if (notifRx.containsMatchIn(t) || whoRx.containsMatchIn(t)) return act(ctx, "read_notifications")

        if (lockRx.containsMatchIn(t)) return act(ctx, "lock")
        if (shotRx.containsMatchIn(t)) return act(ctx, "screenshot")
        if (homeRx.containsMatchIn(t)) return act(ctx, "home")
        if (backRx.containsMatchIn(t)) return act(ctx, "back")
        if (recentsRx.containsMatchIn(t)) return act(ctx, "recents")
        if (qsRx.containsMatchIn(t)) return act(ctx, "quick_settings")
        if (powerRx.containsMatchIn(t)) return act(ctx, "power_menu")

        ringerRx.find(t)?.let { m ->
            val w = m.groupValues[1].lowercase()
            val mode = if (low.contains("off")) "normal" else if (w.startsWith("silent")) "silent" else if (w.startsWith("vib")) "vibrate" else "normal"
            return act(ctx, "ringer", "mode" to mode)
        }
        ringerRx2.find(t)?.let { return act(ctx, "ringer", "mode" to it.groupValues[1].lowercase().let { w -> if (w.startsWith("vib")) "vibrate" else "silent" }) }
        if (dndRx.containsMatchIn(t)) return act(ctx, "dnd", "on" to !low.contains("off"))
        if (airRx.containsMatchIn(t)) return act(ctx, "airplane")
        if (wifiRx.containsMatchIn(t)) return act(ctx, "wifi")
        if (btRx.containsMatchIn(t)) return act(ctx, "bluetooth")

        if (brightRx.containsMatchIn(t)) {
            val n = Regex("(\\d{1,3})").find(t)?.groupValues?.get(1)?.toInt()
            val level = n ?: if (low.contains("max") || low.contains("full")) 100 else if (low.contains("low") || low.contains("min") || low.contains("dim")) 10 else 60
            return act(ctx, "brightness", "level" to level)
        }
        if (low.contains("volume") || low == "mute" || low == "louder" || low == "quieter") {
            volPctRx.find(t)?.let { return act(ctx, "volume", "cmd" to "set", "level" to it.groupValues[1].toInt()) }
            val cmd = when {
                low.contains("max") || low.contains("full") -> "max"
                low.contains("mute") -> "mute"
                low.contains("down") || low.contains("lower") || low.contains("decrease") || low.contains("reduce") || low == "quieter" -> "down"
                else -> "up"
            }
            return act(ctx, "volume", "cmd" to cmd)
        }
        if (Regex("^(?:pause|stop)(?: the)?(?: music| song| video| playback)?$", I).matches(t)) return act(ctx, "media", "cmd" to "pause")
        if (Regex("^(?:resume|play|continue)(?: the)?(?: music| song| playback)?$", I).matches(t)) return act(ctx, "media", "cmd" to "play")
        if (Regex("^(?:next|skip)(?: song| track)?$", I).matches(t)) return act(ctx, "media", "cmd" to "next")
        if (Regex("^(?:previous|last)(?: song| track)$", I).matches(t)) return act(ctx, "media", "cmd" to "previous")

        cameraRx.find(t)?.let { return act(ctx, "camera", "selfie" to (it.groupValues[1].lowercase() == "selfie")) }
        visionRx.find(t)?.let { _ ->
            val q = if (low.startsWith("read")) "Read all the text in this image aloud." else ""
            return act(ctx, "look", "question" to q)
        }
        if (clipRx.containsMatchIn(t)) return act(ctx, "clipboard")

        if (readNotesRx.matches(t)) return act(ctx, "read_notes")
        noteRx.find(t)?.let { return act(ctx, "note", "text" to it.groupValues[1]) }
        listAddRx.find(t)?.let { return act(ctx, "list_add", "item" to it.groupValues[1], "list" to it.groupValues[2]) }
        listClearRx.find(t)?.let { return act(ctx, "list_clear", "list" to it.groupValues[1]) }
        listRemRx.find(t)?.let { m ->
            if (Regex("list|shopping|grocery|todo|to-do|task", I).containsMatchIn(m.groupValues[2] + " " + t))
                return act(ctx, "list_remove", "item" to m.groupValues[1], "list" to m.groupValues[2])
        }
        listReadRx.find(t)?.let { return act(ctx, "list_read", "list" to it.groupValues[1]) }

        howMuchRx.find(t)?.let { m ->
            val period = (m.groupValues[1] + m.groupValues[2]).lowercase()
            return act(ctx, "spent", "period" to if (period.contains("month")) "month" else "today")
        }
        spentRx.find(t)?.let { return act(ctx, "expense", "amount" to it.groupValues[1].toDouble(), "what" to it.groupValues[2]) }
        addExpRx.find(t)?.let { return act(ctx, "expense", "amount" to it.groupValues[1].toDouble(), "what" to it.groupValues[2]) }

        personaRx.find(t)?.let { m ->
            val w = (m.groupValues[1] + m.groupValues[2]).lowercase()
            val id = when {
                w.contains("practice") -> "practice"
                w.contains("interview") -> "interview"
                w.contains("transl") -> "translator"
                else -> w.trim()
            }
            return act(ctx, "persona", "mode" to id)
        }
        return null
    }

    private fun remind(ctx: Context, task: String, hh: String, mm: String, ap: String): String {
        var h = hh.toInt()
        val a = ap.lowercase()
        if (a.startsWith("p") && h < 12) h += 12
        if (a.startsWith("a") && h == 12) h = 0
        return act(ctx, "reminder", "task" to task, "hour" to h, "minute" to mm.ifEmpty { "0" }.toInt())
    }

    private fun remindIn(ctx: Context, task: String, n: String, unit: String): String {
        val mins = if (unit.lowercase().startsWith("h")) n.toInt() * 60 else n.toInt()
        return act(ctx, "reminder", "task" to task, "in_minutes" to mins)
    }


    // ---- Hinglish / Marathi / Hindi -> English, so "camera open kar" or "व्हाट्सअप ओपन कर" work offline and instantly
    private val appAlias = mapOf(
        "व्हाट्सअप" to "whatsapp", "व्हॉट्सअप" to "whatsapp", "व्हाट्सएप" to "whatsapp", "व्हाट्सऐप" to "whatsapp", "वॉट्सऐप" to "whatsapp",
        "व्हॉट्सअ\u200dॅप" to "whatsapp", "व्हाट्स अप" to "whatsapp",
        "यूट्यूब" to "youtube", "युट्युब" to "youtube", "यूट्यूब" to "youtube",
        "कॅमेरा" to "camera", "कैमरा" to "camera", "कॅमेरा" to "camera",
        "इन्स्टाग्राम" to "instagram", "इंस्टाग्राम" to "instagram", "क्रोम" to "chrome",
        "सेटिंग्ज" to "settings", "सेटिंग्स" to "settings", "सेटिंग" to "settings",
        "गॅलरी" to "gallery", "गैलरी" to "gallery", "कॅल्क्युलेटर" to "calculator", "कैलकुलेटर" to "calculator",
        "गुगल" to "google", "गूगल" to "google", "मॅप्स" to "maps", "मैप्स" to "maps", "फेसबुक" to "facebook",
        "टेलिग्राम" to "telegram", "फोन" to "phone", "मेसेज" to "messages", "टॉर्च" to "torch", "टोर्च" to "torch",
    )
    private val openLatin = Regex("^(.+?)\\s+open\\s+(?:kar|kara|karo|do)$", I)
    private val openFront = Regex("^open\\s+(?:kar|kara|karo)\\s+(.+)$", I)
    private val openDeva = Regex("^(.+?)\\s+(?:ओपन|उघड|उघडा|खोल|खोलो)(?:\\s*(?:कर|करा|करो|दो))?$", I)
    private val callHing = Regex("^(.+?)\\s+(?:(?:la|ko|ला|को)\\s+)?(?:call|phone|कॉल|फोन)\\s*(?:kar|kara|karo|laga|lav|कर|करा|करो|लगाओ|लाव)$", I)

    fun normalize(raw: String): String {
        var t = raw
        for ((k, v) in appAlias) if (t.contains(k)) t = t.replace(k, v)
        t = t.trim()
        val low = t.lowercase(Locale.ROOT)
        if ((low.contains("torch") || low.contains("flashlight")) &&
            (low.contains("chalu") || low.contains("चालू") || low.contains("band") || low.contains("बंद") || low.contains(" on") || low.contains(" off") || low.contains("lav") || low.contains("लाव")) &&
            !low.startsWith("turn ") && !low.startsWith("switch ")) {
            val off = low.contains("band") || low.contains("बंद") || low.contains("off")
            return if (off) "turn off flashlight" else "turn on flashlight"
        }
        openFront.find(t)?.let { return "open " + it.groupValues[1] }
        openLatin.find(t)?.let { return "open " + it.groupValues[1] }
        openDeva.find(t)?.let { return "open " + it.groupValues[1] }
        callHing.find(t)?.let { return "call " + it.groupValues[1] }
        return t
    }

    /** Test hook: when set, commands are reported here instead of being executed. */
    @JvmField var sink: ((String, Map<String, Any>) -> String)? = null

    private fun act(ctx: Context, type: String, vararg kv: Pair<String, Any>): String {
        val hook = sink
        if (hook != null) return hook(type, kv.toMap())
        val j = JSONObject().put("type", type)
        kv.forEach { j.put(it.first, it.second) }
        return Actions.run(ctx, j)
    }
}
