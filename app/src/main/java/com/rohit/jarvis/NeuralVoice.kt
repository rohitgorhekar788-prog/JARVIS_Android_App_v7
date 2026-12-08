package com.rohit.jarvis

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Natural "ChatGPT-like" voices from Pollinations (online, uses your key's credit). Falls back to the phone voice. */
object NeuralVoice {
    val voices = listOf("nova", "alloy", "shimmer", "echo", "fable", "onyx", "coral", "sage")
    /** Gemini voices (they really act the emotion). Stored as "gemini:<name>". */
    val geminiVoices = listOf("Kore", "Puck", "Zephyr", "Leda", "Aoede", "Sulafat", "Achird", "Fenrir")
    @Volatile private var ttsModel: String? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    /** Blocking. Returns an audio file or null if anything fails. [style] is how to say it (emotion). */
    fun fetch(ctx: Context, text: String, voice: String, key: String, style: String = ""): File? {
        if (voice.startsWith("gemini:")) return fetchGemini(ctx, text, voice.removePrefix("gemini:"), key, style)
        return try {
            val url = "https://gen.pollinations.ai/audio/" + Uri.encode(text.take(450)) + "?voice=" + Uri.encode(voice)
            client.newCall(Request.Builder().url(url).header("Authorization", "Bearer $key").build()).execute().use { r ->
                val ct = r.header("Content-Type") ?: ""
                if (!r.isSuccessful || !ct.startsWith("audio")) return null
                val f = File(ctx.cacheDir, "nv_${System.nanoTime()}.mp3")
                r.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                f
            }
        } catch (_: Exception) { null }
    }


    // -------------------------------------------------------------- Gemini TTS

    private const val GEM = "https://generativelanguage.googleapis.com/v1beta"

    private fun findTtsModel(key: String): String {
        ttsModel?.let { return it }
        var pick = "models/gemini-2.5-flash-preview-tts"
        try {
            client.newCall(Request.Builder().url("$GEM/models?pageSize=200").header("x-goog-api-key", key).build()).execute().use { r ->
                if (r.isSuccessful) {
                    val a = JSONObject(r.body?.string() ?: "{}").optJSONArray("models") ?: JSONArray()
                    val names = (0 until a.length()).map { a.getJSONObject(it) }
                        .filter { it.optString("name").contains("tts", true) && (it.optJSONArray("supportedGenerationMethods")?.toString() ?: "").contains("generateContent") }
                        .map { it.optString("name") }
                    pick = names.firstOrNull { it.contains("flash", true) } ?: names.firstOrNull() ?: pick
                }
            }
        } catch (_: Exception) {}
        ttsModel = pick
        return pick
    }

    private fun fetchGemini(ctx: Context, text: String, voice: String, key: String, style: String): File? {
        return try {
            val said = if (style.isNotBlank()) "$style: $text" else text
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", said.take(600))))))
                .put("generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
            val req = Request.Builder().url("$GEM/${findTtsModel(key)}:generateContent")
                .header("x-goog-api-key", key)
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                val parts = JSONObject(r.body?.string() ?: "{}").optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: return null
                for (i in 0 until parts.length()) {
                    val d = parts.getJSONObject(i).let { it.optJSONObject("inlineData") ?: it.optJSONObject("inline_data") } ?: continue
                    val b64 = d.optString("data")
                    if (b64.isEmpty()) continue
                    val mime = d.optString("mimeType").ifEmpty { d.optString("mime_type") }
                    val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24000
                    val pcm = Base64.decode(b64, Base64.DEFAULT)
                    val f = File(ctx.cacheDir, "nv_${System.nanoTime()}.wav")
                    f.writeBytes(wav(pcm, rate))
                    return f
                }
                null
            }
        } catch (_: Exception) { null }
    }

    /** Wraps raw 16-bit mono PCM in a WAV header so MediaPlayer can play it. */
    private fun wav(pcm: ByteArray, rate: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun le32(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun le16(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray()); le32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(rate); le32(rate * 2); le16(2); le16(16)
        out.write("data".toByteArray()); le32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    /** Blocking playback. [tick] is called ~8x/second while talking (cartoon lip-sync). */
    fun play(file: File, tick: () -> Unit, cancelled: () -> Boolean) {
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(file.path)
            mp.prepare()
            val done = CountDownLatch(1)
            mp.setOnCompletionListener { done.countDown() }
            mp.setOnErrorListener { _, _, _ -> done.countDown(); true }
            mp.start()
            while (!done.await(120, TimeUnit.MILLISECONDS)) {
                if (cancelled()) break
                tick()
            }
        } catch (_: Exception) {
        } finally {
            try { mp.release() } catch (_: Exception) {}
            file.delete()
        }
    }
}
