package com.rohit.jarvis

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
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Foreground service = the assistant stays alive with the app closed.
 *
 *  "Hello <name>" (Vosk, offline) -> beep + island + wave (instant)
 *   -> speech recognition (online = Google, offline = Vosk English)
 *   -> offline command parser (call / WhatsApp / reminders / apps / image / video …)
 *   -> otherwise streaming AI -> emotional voice, sentence by sentence
 */
class JarvisService : Service() {

    companion object {
        private const val ACTION_START = "jarvis.start"
        private const val ACTION_STOP = "jarvis.stop"
        private const val ACTION_ASK = "jarvis.ask"
        private const val ACTION_LISTEN = "jarvis.listen"
        private const val ACTION_REFRESH = "jarvis.refresh"
        private const val ACTION_SAY = "jarvis.say"
        @Volatile private var instance: JarvisService? = null
        private const val EXTRA_TEXT = "text"
        private const val CHANNEL = "jarvis_channel"
        private const val NOTIF_ID = 7

        fun start(ctx: Context) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, JarvisService::class.java).setAction(ACTION_START))

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, JarvisService::class.java).setAction(ACTION_STOP))
        }

        fun listen(ctx: Context) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, JarvisService::class.java).setAction(ACTION_LISTEN))

        fun ask(ctx: Context, text: String) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, JarvisService::class.java).setAction(ACTION_ASK).putExtra(EXTRA_TEXT, text))

        /** Speak any text out loud (briefing, photo description …). */
        fun say(ctx: Context, text: String) {
            val s = instance
            if (s != null) s.main.post { s.sayNow(text, true) }
            else ContextCompat.startForegroundService(ctx,
                Intent(ctx, JarvisService::class.java).setAction(ACTION_SAY).putExtra(EXTRA_TEXT, text))
        }

        /** Proactive announcements (incoming message, low battery). Only when JARVIS is idle. */
        fun announce(text: String) {
            val s = instance ?: return
            s.main.post { if (s.state == JState.IDLE) s.sayNow(text, false) }
        }

        /** Re-draw the island (after size/height change) – does nothing if JARVIS is off. */
        fun refresh(ctx: Context) {
            if (Bus.state.value == JState.OFF) return
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, JarvisService::class.java).setAction(ACTION_REFRESH))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var llm: Llm
    private lateinit var speaker: Speaker
    private var island: Island? = null
    private var wake: WakeWord? = null
    private var recognizer: SpeechRecognizer? = null
    private var preferOffline = true
    private var started = false
    private var torchOn = false
    private var followUp = false          // keep listening after an AI answer (conversation mode)
    private var autoListen = false
    private var phoneListener: PhoneStateListener? = null
    private var ringAnnounced = false
    private var battReceiver: BroadcastReceiver? = null
    private var lastBatt = 101
    private var session: MediaSession? = null
    private var state = JState.OFF
    @Volatile private var turn = 0
    private val history = ArrayList<Pair<String, String>>()

    private val name get() = prefs.assistantName

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        llm = Llm(prefs)
        speaker = Speaker(this) { main.post { if (state == JState.SPEAKING) { setState(JState.IDLE); maybeFollowUp() } } }
        island = Island(this, prefs, onTap = { onIslandTap() }, onQuick = { quick(it) })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (intent?.action == ACTION_STOP) {
                prefs.wantOn = false
                Watchdog.cancel(this)
                shutdown(); stopSelf(); return START_NOT_STICKY
            }
            ensureStarted()
            when (intent?.action) {
                ACTION_ASK -> handleCommand(intent.getStringExtra(EXTRA_TEXT).orEmpty())
                ACTION_LISTEN -> main.post { beginListening() }
                ACTION_REFRESH -> { island?.refresh(); applyVoice() }
                ACTION_SAY -> sayNow(intent.getStringExtra(EXTRA_TEXT).orEmpty(), true)
            }
        } catch (t: Throwable) {
            CrashLog.add("service start", t)
            Bus.error.value = "Error: ${t.javaClass.simpleName}: ${t.message}"
        }
        return START_STICKY
    }

    /** User swiped the app away: stay alive, and ask the watchdog to double-check in a few seconds. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (prefs.wantOn) Watchdog.kick(this, 4000)
        super.onTaskRemoved(rootIntent)
    }

    // ---------------------------------------------------------------- startup

    private fun ensureStarted() {
        if (started) return
        started = true
        createChannel()
        val n = buildNotification()
        val hasMic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!goForeground(n, hasMic)) {
            started = false
            Bus.error.value = "Android ne JARVIS la chalu hou dila nahi. App ek vela ughda ani Activate daba."
            Watchdog.tellWake(this)
            stopSelf()
            return
        }
        prefs.wantOn = true
        Bus.name.value = name
        island?.show()
        Bus.error.value = ""
        applyVoice()
        setState(JState.IDLE)
        Bus.wave()
        speaker.setLanguage("en-IN")
        speaker.setMood(Mood.HAPPY)
        speaker.begin(); speaker.feed("$name online. Say hello $name anytime."); speaker.end()
        setState(JState.SPEAKING, "$name online")

        if (hasMic) {
            wake = WakeWord(this, name) { main.post { if (state != JState.LISTENING) beginListening() } }
            wake?.start()
        } else {
            Bus.error.value = "Microphone permission nahi: “Hello $name” kam karnar nahi. Settings madhe Allow kara. Typing chalte."
        }
        Watchdog.schedule(this)
        llm.warmUp()
        startPhoneWatch()
        startBatteryWatch()
        startHeadset()
    }

    private fun applyVoice() {
        speaker.configure(prefs.voiceName, prefs.pitch, prefs.rate)
        val chosen = prefs.neuralVoice
        val ok = (chosen.startsWith("gemini:") && prefs.provider == "Gemini") || (!chosen.startsWith("gemini:") && prefs.provider == "Pollinations")
        val nv = if (ok && online()) chosen else ""
        speaker.configureNeural(nv, prefs.llmKey)
    }

    // ---------------------------------------------------- watchers (calls, battery, headset)

    @Volatile private var callState = TelephonyManager.CALL_STATE_IDLE
    private var lastRingAt = 0L

    private fun startPhoneWatch() {
        if (!prefs.announceCalls || checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val l = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    callState = state
                    if (state == TelephonyManager.CALL_STATE_RINGING) {
                        if (!phoneNumber.isNullOrBlank()) main.post { announceCaller(phoneNumber) }
                        // number not known yet: wait a moment, and only speak if the phone is STILL ringing
                        else main.postDelayed({ if (callState == TelephonyManager.CALL_STATE_RINGING) announceCaller(null) }, 1500)
                    } else main.post { ringAnnounced = false }
                }
            }
            phoneListener = l
            tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
        } catch (_: Exception) {}
    }

    private fun announceCaller(number: String?) {
        val now = System.currentTimeMillis()
        // never announce unless a real call is ringing right now; at most once per ring / 30 seconds
        if (callState != TelephonyManager.CALL_STATE_RINGING || ringAnnounced || now - lastRingAt < 30_000) return
        ringAnnounced = true
        lastRingAt = now
        val who = Actions.contactName(this, number)
        val msg = when {
            who != null -> "$who is calling you."
            !number.isNullOrBlank() -> "An unknown number is calling you."
            else -> "Someone is calling you."
        }
        sayNow(msg, false)
    }

    private fun startBatteryWatch() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level < 0 || scale <= 0) return
                val pct = level * 100 / scale
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                if (charging) {
                    if (pct >= 100 && lastBatt != 100) { lastBatt = 100; announce("Battery is full. You can unplug the charger.") }
                    else if (pct in 31..99) lastBatt = 101
                    return
                }
                val t = listOf(20, 10, 5).firstOrNull { pct <= it && lastBatt > it } ?: return
                lastBatt = t
                announce("Heads up Rohit, your battery is at $pct percent. Time to charge!")
            }
        }
        try { registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED)); battReceiver = r } catch (_: Exception) {}
    }

    /** Earphone / Bluetooth headset button starts listening (optional, Settings). */
    private fun startHeadset() {
        if (!prefs.headset) return
        try {
            val s = MediaSession(this, "jarvis")
            s.setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    @Suppress("DEPRECATION")
                    val ke = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                    if (ke != null && ke.action == KeyEvent.ACTION_DOWN &&
                        (ke.keyCode == KeyEvent.KEYCODE_HEADSETHOOK || ke.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || ke.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY)) {
                        main.post { if (state != JState.LISTENING) beginListening() }
                        return true
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            })
            s.setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE)
                .setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            s.isActive = true
            session = s
        } catch (_: Exception) {}
    }

    private fun maybeFollowUp() {
        if (!followUp) return
        followUp = false
        if (prefs.conversation && online()) {
            main.postDelayed({ if (state == JState.IDLE) beginListening(true) }, 400)
        }
    }

    /** Speak text that did not come from a command. [log] adds it to the chat. */
    private fun sayNow(text: String, log: Boolean) {
        if (text.isBlank()) return
        val m = moodFor(text)
        speaker.setLanguage(langFor(text))
        speaker.setMood(m)
        speaker.begin(); speaker.feed(text); speaker.end()
        if (log) Bus.add(Msg(false, text))
        Bus.mood.value = m
        setState(JState.SPEAKING, text.take(90))
    }

    /**
     * Starts the foreground notification. Tries the microphone type first; if Android refuses
     * (no mic permission, or started from the background) it falls back so the app is NOT killed.
     */
    private fun goForeground(n: Notification, hasMic: Boolean): Boolean {
        val types = ArrayList<Int>()
        if (Build.VERSION.SDK_INT >= 29) {
            if (hasMic) types += ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (Build.VERSION.SDK_INT >= 34) types += ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else types += 0
        } else types += -1
        for (t in types) {
            try {
                if (t == -1) startForeground(NOTIF_ID, n) else startForeground(NOTIF_ID, n, t)
                return true
            } catch (e: Throwable) { CrashLog.add("startForeground type=$t", e) }
        }
        return false
    }

    /** Android sometimes refuses to restart the mic service from the background – tell the user clearly. */
    private fun tellRestartNeeded() {
        try {
            createChannel()
            val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("$name was stopped by your phone")
                .setContentText("Tap to wake me up again.")
                .setContentIntent(open).setAutoCancel(true).build()
            getSystemService(NotificationManager::class.java).notify(8, n)
        } catch (_: Exception) {}
    }

    private fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val n = cm.activeNetwork ?: return false
        val c = cm.getNetworkCapabilities(n) ?: return false
        return c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    // -------------------------------------------------------------- listening

    private fun beginListening(auto: Boolean = false) {
        interrupt()
        llm.warmUp()
        autoListen = auto
        if (!auto) { Bus.wave(); Bus.mood.value = Mood.SURPRISED; beep() }
        setState(JState.LISTENING, "Listening…")
        wake?.pause()
        if (online()) startRecognizer() else startOfflineListen()
    }

    /** No internet: recognise English commands on the phone itself (Vosk). Phone commands still work. */
    private fun startOfflineListen() {
        val w = wake
        if (w == null || !WakeWord.ready(this)) {
            Bus.error.value = "Offline ahe ani voice model nahi. Pahilyanda internet var model download hoto."
            wake?.resume(); setState(JState.IDLE); return
        }
        island?.setText("Offline listening…")
        w.listenOnce(9000,
            onText = { t -> main.post { Bus.partial.value = ""; Bus.mood.value = Mood.NEUTRAL; w.resume(); handleCommand(t, true) } },
            onFail = { main.post { Bus.partial.value = ""; Bus.mood.value = Mood.NEUTRAL; w.resume(); setState(JState.IDLE) } })
    }

    private fun startRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            startOfflineListen(); return
        }
        val sr = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        sr.setRecognitionListener(listener)
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
        }
        sr.startListening(i)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, b: Bundle?) {}

        override fun onPartialResults(b: Bundle?) {
            val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
            Bus.partial.value = t
            island?.setText(t)
        }

        override fun onResults(b: Bundle?) {
            val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            wake?.resume()
            Bus.partial.value = ""
            Bus.mood.value = Mood.NEUTRAL
            if (t.isBlank()) setState(JState.IDLE) else handleCommand(t, true)
        }

        override fun onError(error: Int) {
            if ((error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) && preferOffline) {
                preferOffline = false
                startRecognizer(); return
            }
            // 1 = network timeout, 2 = network, 4 = server, 11 = server disconnected -> go offline
            if ((error == 1 || error == 2 || error == 4 || error == 11) && WakeWord.ready(this@JarvisService)) {
                startOfflineListen(); return
            }
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                recognizer?.destroy(); recognizer = null
            }
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                Bus.error.value = "Microphone permission nahi."
            }
            Bus.partial.value = ""
            Bus.mood.value = Mood.NEUTRAL
            autoListen = false
            wake?.resume()
            setState(JState.IDLE)
        }
    }

    // ------------------------------------------------------------- answering

    private fun handleCommand(raw: String, voice: Boolean = false) {
        val text = raw.trim()
        if (text.isEmpty()) return
        autoListen = false
        Bus.add(Msg(true, text))
        applyVoice()
        speaker.setMood(Mood.NEUTRAL)
        val low = text.lowercase(Locale.ROOT).trim(' ', '.', '!', '?')

        if (low in setOf("stop", "cancel", "quiet", "be quiet", "ok stop", "shut up", "थांब", "बस", "रुको")) {
            interrupt(); setState(JState.IDLE); return
        }
        // 1) instant offline commands (call, WhatsApp, reminders, apps, image, video …)
        val cmd: String? = try { Commands.tryHandle(this, text) } catch (e: Exception) { "Sorry, that failed." }
        if (cmd != null) { reply(cmd); return }
        // 1b) "switch off" / "go to sleep" -> the whole assistant turns off (flashlight etc. were handled above)
        if (isSwitchOff(low)) { goToSleep(); return }
        // 2) tiny local answers
        val local = localAnswer(low, text)
        if (local != null) { reply(local); return }

        if (!online()) {
            reply("I'm offline right now, but I can still do phone commands: calls, WhatsApp, reminders, alarms and opening apps.")
            return
        }
        if (prefs.llmKey.isBlank()) {
            reply("Please paste your AI key in Settings first."); return
        }

        setState(JState.THINKING, "Thinking…")
        val llmText = when {
            low.contains("word of the day") ->
                "Give me one useful English word of the day: the word, its meaning in simple words, a Marathi translation, and one example sentence."
            low.startsWith("quiz me") || low == "quiz" ->
                "Quiz me: ask me ONE fun English or general knowledge question and wait for my answer. Then tell me if I was right."
            else -> text
        }
        history += "user" to llmText
        while (history.size > 12) history.removeAt(0)

        val my = ++turn
        speaker.setLanguage(langFor(text))
        speaker.begin()
        Bus.startAssistant()
        val full = StringBuilder()
        val head = StringBuilder()
        var mode = 0          // 0 = undecided, 1 = normal text, 2 = ACTION line
        var tagDone = false
        var gotTag = false
        val gotAny = java.util.concurrent.atomic.AtomicBoolean(false)

        fun emit(d: String) {
            gotAny.set(true)
            full.append(d)
            speaker.feed(d)
            val shown = full.toString()
            main.post {
                if (my == turn) {
                    if (state == JState.THINKING) setState(JState.SPEAKING)
                    if (!gotTag && Bus.mood.value == Mood.NEUTRAL) Bus.mood.value = moodFor(shown)
                    Bus.setAssistant(shown)
                    island?.setText(shown.takeLast(90))
                }
            }
        }

        fun applyTag(tag: String) {
            val m = when (tag) {
                "happy" -> Mood.HAPPY
                "sad" -> Mood.SAD
                "curious" -> Mood.CURIOUS
                "excited", "surprised" -> Mood.SURPRISED
                else -> Mood.NEUTRAL
            }
            gotTag = true
            speaker.setMood(m)
            main.post { if (my == turn) Bus.mood.value = m }
        }

        llm.stream(
            history.toList(), systemPrompt(),
            onDelta = { d ->
                if (my == turn) {
                    if (mode == 0) {
                        head.append(d)
                        var h = head.toString()
                        if (!tagDone) {
                            if (h.startsWith("[")) {
                                val close = h.indexOf(']')
                                if (close >= 0) {
                                    applyTag(h.substring(1, close).trim().lowercase(Locale.ROOT))
                                    h = h.substring(close + 1).trimStart()
                                    head.setLength(0); head.append(h)
                                    tagDone = true
                                } else if (h.length > 16) tagDone = true
                            } else tagDone = true
                        }
                        if (tagDone) {
                            if (h.startsWith("ACTION")) mode = 2
                            else if (h.length >= 6 || !"ACTION".startsWith(h)) { mode = 1; emit(h) }
                        }
                    } else if (mode == 1) emit(d)
                    else head.append(d)
                }
            },
            onDone = {
                if (my == turn) {
                    if (mode == 2) {
                        main.post { if (my == turn) runAiAction(head.toString()) }
                    } else {
                        if (mode == 0 && head.isNotEmpty()) emit(head.toString())
                        followUp = true
                        speaker.end()
                        main.post { history += "assistant" to full.toString() }
                    }
                }
            },
            onError = { e ->
                main.post {
                    if (my == turn) {
                        speaker.stop()
                        Bus.setAssistant("⚠ $e")
                        Bus.error.value = e
                        Bus.mood.value = Mood.SAD
                        setState(JState.IDLE)
                    }
                }
            },
        )

        // talking to a person: if the answer needs more than ~1 s, say a quick "hmm" so it never feels dead
        if (voice) main.postDelayed({
            if (my == turn && !gotAny.get()) speaker.feed(listOf("Hmm. ", "Okay. ", "Let me think. ", "Umm. ").random())
        }, 1100)
    }

    /** The AI replied with: ACTION {json} \n confirmation sentence */
    private fun runAiAction(text: String) {
        val firstLine = text.lineSequence().first().removePrefix("ACTION").trim()
        val result = try {
            Actions.run(this, JSONObject(firstLine))
        } catch (e: Exception) { "Sorry, I couldn't understand that action." }
        history += "assistant" to text
        Bus.setAssistant(result)
        speaker.stop()
        speaker.setMood(moodFor(result))
        speaker.begin(); speaker.feed(result); speaker.end()
        Bus.mood.value = moodFor(result)
        setState(JState.SPEAKING, result)
    }

    private fun isSwitchOff(low: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        val cmds = listOf("switch off", "turn off", "shut down", "shutdown", "power off", "go to sleep", "sleep now",
            "band kar", "बंद कर", "बंद करा", "बंद हो जा")
        val t = low.removePrefix("hey ").removePrefix("please ").removePrefix("$n ").trim()
        return cmds.any { c -> t == c || t == "$c $n" || t == "$c yourself" || t == "$c now" }
    }

    private fun goToSleep() {
        reply("Okay, switching off. Tap the notification or open the app when you need me. Bye for now!")
        Bus.mood.value = Mood.HAPPY
        main.postDelayed({
            prefs.wantOn = false
            shutdown()
            stopSelf()
        }, 4500)
    }

    private fun localAnswer(low: String, original: String): String? {
        val now = Date()
        return when {
            low.startsWith("remember ") -> {
                prefs.addMemory(original.substring(9).removePrefix("that ").trim())
                "Okay, I'll remember that."
            }
            low == "forget everything" || low == "clear memory" -> { prefs.memory = emptyList(); "Memory cleared." }
            low.contains("what time") || low.contains("time is it") || low.contains("वाजले") ->
                "It's " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(now) + "."
            low.contains("today's date") || low.contains("what date") || low.contains("what day") ->
                "Today is " + SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH).format(now) + "."
            low.contains("your name") || low.contains("who are you") -> "I'm $name, your friend and assistant."
            else -> null
        }
    }

    private fun reply(text: String) {
        val m = moodFor(text)
        speaker.setLanguage("en-IN")
        speaker.setMood(m)
        speaker.begin(); speaker.feed(text); speaker.end()
        Bus.add(Msg(false, text))
        Bus.mood.value = m
        setState(JState.SPEAKING, text)
    }

    private fun moodFor(t: String): Mood {
        val l = t.lowercase(Locale.ROOT)
        return when {
            l.contains("sorry") || l.contains("can't") || l.contains("couldn't") || l.contains("failed") ||
                l.contains("offline") || l.contains("unfortunately") -> Mood.SAD
            l.contains("wow") || l.contains("amazing") || l.contains("whoa") -> Mood.SURPRISED
            l.contains("great") || l.contains("haha") || l.contains("sure") || l.contains("done") || l.contains("opening") ||
                l.contains("calling") || l.contains("sending") || l.contains("okay") || l.contains("!") -> Mood.HAPPY
            l.contains("?") -> Mood.CURIOUS
            else -> Mood.NEUTRAL
        }
    }

    private fun systemPrompt(): String {
        val mem = prefs.memory
        return "You are $name, Rohit's warm, playful best friend who lives in his phone (a friendly cartoon robot). " +
            "Talk exactly like a real friend in a casual chat: natural, quick, relaxed, a bit of humour. " +
            "KEEP IT SHORT: usually ONE short sentence (under 15 words); two only if needed; longer only if he asks for detail. " +
            "Show real emotion (excited, sympathetic, curious, laughing 'haha'). Use his name Rohit only now and then. " +
            "It is a VOICE chat: no markdown, lists, emojis or code. " +
            "Reply in his language (English, Hindi or Marathi; match Roman-script Hinglish/Marathi in kind).\n" +
            "Start every normal reply with ONE mood tag: [happy] [excited] [sad] [curious] [calm] (never spoken).\n" +
            "To DO something on the phone, reply with ONE first line: ACTION {json} (no mood tag), then a newline and a short friendly confirmation. " +
            "JSON types: call(name) whatsapp(name,text) sms(name,text) open_app(name) flashlight(on) alarm(hour,minute) timer(seconds) " +
            "reminder(task,hour,minute | task,in_minutes) image(prompt) video(prompt) navigate(place) youtube(query) search(query) " +
            "note(text) list_add(list,item) expense(amount,what) calendar_add(title,hour,minute,tomorrow) media(cmd=pause|play|next|previous) " +
            "volume(cmd=up|down|max|mute|set,level) lock screenshot briefing read_notifications reply(name,text). " +
            "Example: ACTION {\"type\":\"open_app\",\"name\":\"camera\"}\n" +
            "Now: " + SimpleDateFormat("EEEE d MMM, h:mm a", Locale.ENGLISH).format(Date()) + ".\n" +
            Personas.prompt(prefs.persona) +
            if (mem.isNotEmpty()) "\nRemember: " + mem.joinToString("; ") else ""
    }

    private fun langFor(text: String): String {
        val deva = text.any { it.code in 0x0900..0x097F }
        return when {
            deva && (prefs.lang == "hi-IN" || prefs.lang == "mr-IN") -> prefs.lang
            deva -> "hi-IN"
            else -> "en-IN"
        }
    }

    private fun interrupt() {
        turn++
        llm.cancel()
        speaker.stop()
        wake?.cancelListen()
        try { recognizer?.cancel() } catch (_: Exception) {}
    }

    // -------------------------------------------------------------------- ui

    private fun onIslandTap() {
        when (state) {
            JState.IDLE, JState.OFF -> beginListening()
            JState.LISTENING -> try { recognizer?.stopListening() } catch (_: Exception) {}
            else -> { interrupt(); wake?.resume(); setState(JState.IDLE) }
        }
    }

    /** Buttons on the island's quick-actions panel. */
    private fun quick(id: String) {
        when (id) {
            "talk" -> beginListening()
            "app" -> openApp(0)
            "chat" -> openApp(1)
            "studio" -> openApp(2)
            "remind" -> openApp(3)
            "settings" -> openApp(4)
            "torch" -> {
                torchOn = !torchOn
                reply(Actions.run(this, JSONObject().put("type", "flashlight").put("on", torchOn)))
            }
            "off" -> { prefs.wantOn = false; shutdown(); stopSelf() }
        }
    }

    private fun setState(s: JState, label: String = "") {
        state = s
        Bus.state.value = s
        if (s == JState.IDLE) Bus.mood.value = Mood.NEUTRAL
        island?.update(s, label)
    }

    private fun openApp(tab: Int) {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("tab", tab))
    }

    private fun beep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 110)
            main.postDelayed({ tg.release() }, 400)
        } catch (_: Exception) {}
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "JARVIS is listening", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, JarvisService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("$name is active")
            .setContentText("Say “Hello $name” or tap the island")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
    }

    private fun shutdown() {
        started = false
        interrupt()
        wake?.release(); wake = null
        try { phoneListener?.let { (getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).listen(it, PhoneStateListener.LISTEN_NONE) } } catch (_: Exception) {}
        phoneListener = null
        try { battReceiver?.let { unregisterReceiver(it) } } catch (_: Exception) {}
        battReceiver = null
        try { session?.isActive = false; session?.release() } catch (_: Exception) {}
        session = null
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        island?.hide()
        speaker.shutdown()
        state = JState.OFF
        Bus.state.value = JState.OFF
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        if (started) shutdown()
        instance = null
        super.onDestroy()
    }
}
