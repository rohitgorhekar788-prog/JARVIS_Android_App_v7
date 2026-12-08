package com.rohit.jarvis

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * "Hello Jarvis" detector. 100 % offline, free, NO key. Uses Vosk with a tiny 3-word grammar,
 * so it only listens for the word "jarvis". The 40 MB voice model is downloaded once.
 */
class WakeWord(private val ctx: Context, name: String, private val onWake: () -> Unit) {

    companion object {
        private const val MODEL_NAME = "vosk-model-small-en-us-0.15"
        private const val URL = "https://alphacephei.com/vosk/models/$MODEL_NAME.zip"

        private fun modelDir(ctx: Context) = File(ctx.filesDir, MODEL_NAME)
        fun ready(ctx: Context) = File(ctx.filesDir, "vosk_ready").exists() && File(modelDir(ctx), "am").exists()
    }

    private val wakeName = name.lowercase().filter { it.isLetter() || it == ' ' }.trim().ifEmpty { "jarvis" }
    private val word: Regex = if (wakeName == "jarvis") Regex("jarvis|jar vis|jervis|jarves|jarvi") else Regex(Regex.escape(wakeName))
    private val grammar = "[\"hello $wakeName\", \"hey $wakeName\", \"$wakeName\", \"[unk]\"]"

    private var model: Model? = null
    private var cmdService: SpeechService? = null
    private var service: SpeechService? = null
    @Volatile private var triggered = false
    @Volatile private var running = false
    private val client = OkHttpClient()

    fun start() {
        if (running) return
        running = true
        Thread {
            try {
                if (!ready(ctx)) download()
                if (!running) return@Thread
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                if (model == null) model = Model(modelDir(ctx).absolutePath)
                val rec = Recognizer(model, 16000f, grammar)
                service = SpeechService(rec, 16000f)
                triggered = false
                service?.startListening(listener)
                Bus.voiceModel.value = ""
            } catch (e: Exception) {
                Bus.voiceModel.value = ""
                Bus.error.value = "Wake word error: ${e.message}"
                running = false
            }
        }.start()
    }

    /** Release the microphone so the phone's speech recogniser can use it. */
    fun pause() { try { service?.stop() } catch (_: Exception) {} }

    fun resume() {
        triggered = false
        try { service?.startListening(listener) } catch (_: Exception) {}
    }

    fun release() {
        running = false
        cancelListen()
        try { service?.stop(); service?.shutdown() } catch (_: Exception) {}
        service = null
        try { model?.close() } catch (_: Exception) {}
        model = null
    }

    /**
     * OFFLINE command recognition (English) for when there is no internet.
     * Uses the same Vosk model with a full vocabulary. Calls [onText] once with what you said.
     */
    fun listenOnce(timeoutMs: Int, onText: (String) -> Unit, onFail: () -> Unit) {
        val m = model
        if (m == null) { onFail(); return }
        cancelListen()
        try {
            val svc = SpeechService(Recognizer(m, 16000f), 16000f)
            cmdService = svc
            var done = false
            fun finish(text: String) {
                if (done) return
                done = true
                cancelListen()
                if (text.isBlank()) onFail() else onText(text)
            }
            svc.startListening(object : RecognitionListener {
                override fun onPartialResult(h: String?) {
                    val t = try { JSONObject(h ?: "{}").optString("partial") } catch (_: Exception) { "" }
                    if (t.isNotBlank()) Bus.partial.value = t
                }
                override fun onResult(h: String?) {
                    val t = try { JSONObject(h ?: "{}").optString("text") } catch (_: Exception) { "" }
                    if (t.isNotBlank()) finish(t)
                }
                override fun onFinalResult(h: String?) {
                    val t = try { JSONObject(h ?: "{}").optString("text") } catch (_: Exception) { "" }
                    finish(t)
                }
                override fun onError(e: Exception?) { finish("") }
                override fun onTimeout() { finish("") }
            }, timeoutMs)
        } catch (e: Exception) {
            onFail()
        }
    }

    fun cancelListen() {
        val s = cmdService
        cmdService = null
        try { s?.stop(); s?.shutdown() } catch (_: Exception) {}
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(h: String?) = check(h, "partial")
        override fun onResult(h: String?) = check(h, "text")
        override fun onFinalResult(h: String?) = check(h, "text")
        override fun onError(e: Exception?) { Bus.error.value = "Wake word error: ${e?.message}" }
        override fun onTimeout() {}
    }

    private fun check(json: String?, key: String) {
        if (triggered || json == null) return
        val t = try { JSONObject(json).optString(key) } catch (_: Exception) { "" }
        if (word.containsMatchIn(t)) { triggered = true; onWake() }
    }

    // ------------------------------------------------------------ model download

    private fun download() {
        val zip = File(ctx.cacheDir, "vosk_model.zip")
        Bus.voiceModel.value = "Voice model download hot ahe… 0%"
        client.newCall(Request.Builder().url(URL).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("download HTTP ${r.code}")
            val body = r.body ?: throw IOException("empty download")
            val total = body.contentLength()
            body.byteStream().use { inp ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    var n = 0
                    var last = -1
                    while (inp.read(buf).also { n = it } != -1) {
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = (read * 100 / total).toInt()
                            if (pct != last) { last = pct; Bus.voiceModel.value = "Voice model download hot ahe… $pct%" }
                        }
                    }
                }
            }
        }
        Bus.voiceModel.value = "Voice model unpack hot ahe…"
        unzip(zip, ctx.filesDir)
        zip.delete()
        File(ctx.filesDir, "vosk_ready").writeText("1")
    }

    private fun unzip(zip: File, dest: File) {
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                val out = File(dest, e.name)
                if (!out.canonicalPath.startsWith(dest.canonicalPath)) throw IOException("bad zip entry")
                if (e.isDirectory) out.mkdirs()
                else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zis.copyTo(it) }
                }
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
    }
}
