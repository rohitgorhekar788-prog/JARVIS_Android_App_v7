package com.rohit.jarvis

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Speaks the reply sentence-by-sentence WHILE the AI is still writing it.
 * Uses the phone's built-in voice (free, no network). Every spoken word pings the cartoon's mouth.
 */
class Speaker(ctx: Context, private val onIdle: () -> Unit) : TextToSpeech.OnInitListener {
    private val app = ctx.applicationContext
    private val tts = TextToSpeech(ctx.applicationContext, this)
    private var neuralVoice = ""
    private var neuralKey = ""
    @Volatile private var neuralBroken = false
    private val fetchPool = Executors.newFixedThreadPool(2)
    private val playExec = Executors.newSingleThreadExecutor()
    @Volatile private var ready = false
    private var langTag = "en-IN"
    private var voiceName = ""
    private var basePitch = 1f
    private var baseRate = 1.05f
    private var moodPitch = 1f
    private var moodRate = 1f
    private var moodStyle = ""
    private val early = ArrayList<String>()   // sentences requested before the engine was ready
    private val buf = StringBuilder()
    private var pending = 0
    private var finishedInput = true
    private var firstChunk = true
    private var gen = 0
    private var counter = 0

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            Bus.error.value = "Phone madhe voice (Text-to-speech) engine nahi. Play Store → “Speech Services by Google” install kara."
            return
        }
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        applyProsody()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = finish(id)
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = finish(id)
            override fun onStop(id: String?, interrupted: Boolean) = finish(id)
            override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) { Bus.word() }
        })
        applyLanguage()
        ready = true
        val queued = synchronized(this) { val c = ArrayList(early); early.clear(); c }
        queued.forEach { speakNow(it) }
    }

    private fun applyLanguage() {
        for (tag in listOf(langTag, "en-IN", "en-US")) {
            val r = tts.setLanguage(Locale.forLanguageTag(tag))
            if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) break
        }
        // The voice you picked in Settings always wins - except an English-only voice cannot read Hindi/Marathi text.
        if (voiceName.isNotBlank()) {
            try {
                val v = tts.voices?.firstOrNull { it.name == voiceName }
                if (v != null) {
                    val want = Locale.forLanguageTag(langTag).language
                    val indicText = want == "hi" || want == "mr"
                    if (!(indicText && v.locale.language == "en")) tts.setVoice(v)
                }
            } catch (_: Exception) {}
        }
    }

    private fun applyProsody() {
        tts.setPitch((basePitch * moodPitch).coerceIn(0.5f, 1.8f))
        tts.setSpeechRate((baseRate * moodRate).coerceIn(0.5f, 2.0f))
    }

    /** Voice, pitch and speed chosen in Settings. */
    fun configure(voice: String, pitch: Float, rate: Float) {
        voiceName = voice; basePitch = pitch; baseRate = rate
        if (ready) { applyLanguage(); applyProsody() }
    }

    /** Turn the natural online voice on ("" = off). It needs a Pollinations key. */
    fun configureNeural(voice: String, key: String) {
        neuralVoice = voice; neuralKey = key; neuralBroken = false
    }

    /** The voice itself sounds emotional: happy = brighter/faster, sad = softer/slower. */
    fun setMood(m: Mood) {
        when (m) {
            Mood.HAPPY -> { moodPitch = 1.16f; moodRate = 1.10f; moodStyle = "Say in a cheerful, warm, smiling voice" }
            Mood.SURPRISED -> { moodPitch = 1.26f; moodRate = 1.18f; moodStyle = "Say with excitement and wonder" }
            Mood.SAD -> { moodPitch = 0.82f; moodRate = 0.84f; moodStyle = "Say softly, slowly and sympathetically, a little sad" }
            Mood.CURIOUS -> { moodPitch = 1.10f; moodRate = 1.0f; moodStyle = "Say with curious, playful interest" }
            Mood.NEUTRAL -> { moodPitch = 1f; moodRate = 1f; moodStyle = "Say in a friendly, natural, conversational voice" }
        }
        if (ready) applyProsody()
    }

    /** Small tweaks per sentence: questions rise, exclamations are brighter, "..." slows down, laughs speed up. */
    private fun sentenceTweak(t: String): Pair<Float, Float> {
        val l = t.lowercase(Locale.ROOT)
        var p = 1f; var r = 1f
        if (t.trimEnd().endsWith("?")) { p *= 1.09f }
        if (t.contains("!")) { p *= 1.07f; r *= 1.05f }
        if (t.contains("...") || t.contains("\u2026")) { p *= 0.96f; r *= 0.90f }
        if (l.contains("haha") || l.contains("hehe")) { p *= 1.10f; r *= 1.10f }
        if (l.contains("sorry") || l.contains("aw,") || l.contains("oh no")) { p *= 0.93f; r *= 0.92f }
        return p to r
    }

    private fun finish(id: String?) {
        val g = id?.substringBefore(':')?.toIntOrNull() ?: return
        val idle = synchronized(this) {
            if (g != gen) return
            pending--
            finishedInput && pending <= 0 && early.isEmpty()
        }
        if (idle) onIdle()
    }

    fun setLanguage(tag: String) {
        langTag = tag
        if (ready) applyLanguage()
    }

    fun begin() = synchronized(this) {
        buf.setLength(0); finishedInput = false; firstChunk = true
    }

    fun feed(delta: String) {
        val sentences = ArrayList<String>()
        synchronized(this) {
            buf.append(delta)
            while (true) {
                val i = findBreak()
                if (i < 0) break
                sentences += buf.substring(0, i + 1)
                buf.delete(0, i + 1)
            }
        }
        sentences.forEach { say(it) }
    }

    fun end() {
        val rest: String
        synchronized(this) {
            rest = buf.toString()
            buf.setLength(0)
            finishedInput = true
        }
        say(rest)
        val idle = synchronized(this) { pending <= 0 && early.isEmpty() }
        if (idle) onIdle()
    }

    fun stop() {
        synchronized(this) { gen++; pending = 0; buf.setLength(0); early.clear(); finishedInput = true }
        if (ready) tts.stop()
    }

    fun shutdown() {
        try { tts.stop(); tts.shutdown() } catch (_: Exception) {}
        synchronized(this) { gen++ }
        fetchPool.shutdownNow(); playExec.shutdownNow()
    }

    private fun findBreak(): Int {
        for (i in 0 until buf.length) {
            val c = buf[i]
            val strong = c == '.' || c == '!' || c == '?' || c == '\u0964' || c == '\n'
            val soft = firstChunk && (c == ',' || c == ';' || c == ':') && i >= 18
            if (!strong && !soft) continue
            if (c == '.' && i + 1 < buf.length && buf[i + 1].isDigit()) continue
            return i
        }
        return -1
    }

    private fun say(raw: String) {
        val clean = raw
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[`*_#>|\\[\\]{}]"), "")
            .trim()
        if (clean.isBlank()) return
        synchronized(this) { firstChunk = false }
        if (!ready) { synchronized(this) { early += clean }; return }
        speakNow(clean)
    }

    private fun speakNow(clean: String) {
        val id: String
        val g: Int
        synchronized(this) { pending++; g = gen; id = "$g:${counter++}" }
        if (neuralVoice.isNotBlank() && neuralKey.isNotBlank() && !neuralBroken) speakNeural(clean, id, g)
        else {
            val (tp, tr) = sentenceTweak(clean)
            try {
                tts.setPitch((basePitch * moodPitch * tp).coerceIn(0.5f, 2.0f))
                tts.setSpeechRate((baseRate * moodRate * tr).coerceIn(0.5f, 2.2f))
            } catch (_: Exception) {}
            tts.speak(clean, TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    /** Sentences are downloaded in parallel (next one is ready while this one plays) and played in order. */
    private fun speakNeural(clean: String, id: String, g: Int) {
        try {
            val fut: Future<java.io.File?> = fetchPool.submit<java.io.File?> { NeuralVoice.fetch(app, clean, neuralVoice, neuralKey, moodStyle) }
            playExec.execute {
                val file = try { fut.get() } catch (_: Exception) { null }
                val stale = synchronized(this) { g != gen }
                if (stale) { file?.delete(); return@execute }
                if (file == null) {
                    neuralBroken = true                       // network/credit problem: use the phone voice from now on
                    tts.speak(clean, TextToSpeech.QUEUE_ADD, null, id)
                    return@execute
                }
                NeuralVoice.play(file, { Bus.word() }, { synchronized(this) { g != gen } })
                finish(id)
            }
        } catch (_: Exception) {
            tts.speak(clean, TextToSpeech.QUEUE_ADD, null, id)
        }
    }
}

/** Used by Settings to list the phone's voices and let you test one. */
class VoiceLab(ctx: Context, private val onReady: (List<android.speech.tts.Voice>) -> Unit) : TextToSpeech.OnInitListener {
    private val app = ctx.applicationContext
    private val tts = TextToSpeech(ctx.applicationContext, this)
    private var neuralVoice = ""
    private var neuralKey = ""
    @Volatile private var neuralBroken = false
    private val fetchPool = Executors.newFixedThreadPool(2)
    private val playExec = Executors.newSingleThreadExecutor()
    private var ok = false

    override fun onInit(status: Int) {
        ok = status == TextToSpeech.SUCCESS
        if (ok) onReady(try { tts.voices?.toList() ?: emptyList() } catch (_: Exception) { emptyList() })
    }

    fun test(text: String, voiceName: String, pitch: Float, rate: Float) {
        if (!ok) return
        try {
            tts.voices?.firstOrNull { it.name == voiceName }?.let { tts.setVoice(it) }
            tts.setPitch(pitch); tts.setSpeechRate(rate)
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "voicelab")
        } catch (_: Exception) {}
    }

    fun shutdown() { try { tts.stop(); tts.shutdown() } catch (_: Exception) {} }
}
