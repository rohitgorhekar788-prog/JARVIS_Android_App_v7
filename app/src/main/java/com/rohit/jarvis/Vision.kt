package com.rohit.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** "What is this?" – JARVIS looks at a photo and explains it. Lives outside the screen so it keeps working. */
object Vision {
    data class S(val busy: Boolean = false, val image: File? = null, val text: String = "", val error: String = "")

    val state = MutableStateFlow(S())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Shrinks a photo to a sensible size and returns it as JPEG bytes. */
    fun jpeg(file: File, max: Int = 1280): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > max * 2 || bounds.outHeight / sample > max * 2) sample *= 2
        var bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val big = maxOf(bmp.width, bmp.height)
        if (big > max) {
            val k = max.toFloat() / big
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        return out.toByteArray()
    }

    fun look(ctx: Context, file: File, question: String, speakResult: Boolean) {
        if (state.value.busy) return
        val app = ctx.applicationContext
        state.value = S(busy = true, image = file)
        scope.launch {
            val prefs = Prefs(app)
            val bytes = jpeg(file)
            if (bytes == null) { state.value = S(image = file, error = "Photo vachta aala nahi."); return@launch }
            if (prefs.llmKey.isBlank()) { state.value = S(image = file, error = "AI key (Settings) lagto."); return@launch }
            val q = question.ifBlank { "What is this? Explain it simply in two or three short sentences." }
            val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            val content = JSONArray()
                .put(JSONObject().put("type", "text").put("text", q + " Answer for a voice assistant: short, plain sentences, no markdown. Reply in the language of the question."))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", dataUrl)))
            val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", content))
            val llm = Llm(prefs)
            val ok: (String) -> Unit = { t ->
                state.value = S(image = file, text = t)
                if (speakResult) JarvisService.say(app, t)
            }
            val bad: (String) -> Unit = { e -> state.value = S(image = file, error = e) }
            if (prefs.provider == "Gemini" && !prefs.baseUrl.trim().startsWith("http")) {
                llm.geminiVision(q + " Answer for a voice assistant: short, plain sentences, no markdown. Reply in the language of the question.",
                    Base64.encodeToString(bytes, Base64.NO_WRAP), ok, bad)
            } else {
                llm.once(prefs.visionModel, msgs, ok, bad)
            }
        }
    }
}
