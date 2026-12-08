package com.rohit.jarvis

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Image / video / photo-edit generation. Works with:
 *  - Gemini key (AIza… or AQ.…)  -> Gemini image model (and Veo video if your account has it)
 *  - Pollinations key (sk_…)     -> GPT Image / Flux / Seedance / Veo
 *  - any other key               -> free anonymous Pollinations images (slower, no video)
 */
object Media {
    class Out(val file: File?, val model: String, val error: String)

    private const val POLL = "https://gen.pollinations.ai"
    private const val GEM = "https://generativelanguage.googleapis.com/v1beta"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun friendly(txt: String): String {
        val m = try { JSONObject(txt).optJSONObject("error")?.optString("message").orEmpty() } catch (_: Exception) { "" }
        return (if (m.isNotBlank()) m else txt).replace('\n', ' ').take(160)
    }

    // =========================================================== Pollinations

    private fun pollRequest(url: String, key: String): Request =
        Request.Builder().url(url).apply { if (key.startsWith("sk_")) header("Authorization", "Bearer $key") }.build()

    private fun listPollModels(): List<String> {
        val ids = ArrayList<String>()
        try {
            client.newCall(Request.Builder().url("$POLL/image/models").build()).execute().use { r ->
                if (!r.isSuccessful) return emptyList()
                val t = (r.body?.string() ?: "").trim()
                val arr = if (t.startsWith("[")) JSONArray(t) else (JSONObject(t).optJSONArray("data") ?: JSONArray())
                for (i in 0 until arr.length()) {
                    val v = arr.get(i)
                    if (v is String) ids += v
                    else if (v is JSONObject) {
                        val id = v.optString("id").ifEmpty { v.optString("name") }
                        if (id.isNotEmpty()) ids += id
                    }
                }
            }
        } catch (_: Exception) {}
        return ids
    }

    private val videoKeys = listOf("seedance", "wan", "veo", "grok-video", "video")
    private fun isVideo(id: String) = videoKeys.any { id.contains(it, ignoreCase = true) }

    private fun pollImageModels(ids: List<String>): List<String?> {
        val img = ids.filter { !isVideo(it) }
        val gpt = img.filter { it.contains("gptimage", true) || it.contains("gpt-image", true) }.sortedBy { it.length }
        val flux = img.filter { it.contains("flux", true) }.sortedBy { it.length }
        return (gpt + flux + listOf("gptimage", "flux")).distinct() + listOf<String?>(null)
    }

    private fun pollVideoModels(ids: List<String>): List<String> {
        val vids = ids.filter { isVideo(it) }
            .sortedWith(compareBy({ id -> videoKeys.indexOfFirst { id.contains(it, true) }.let { if (it < 0) 99 else it } }, { it.contains("pro", true) }, { it.length }))
        return (vids + listOf("seedance", "veo")).distinct()
    }

    private fun pollImage(ctx: Context, prompt: String, key: String): Out {
        val p = Uri.encode(prompt.take(800))
        var err = "no response"
        val models = if (key.startsWith("sk_")) pollImageModels(listPollModels()) else listOf<String?>(null)
        for (m in models) {
            val url = "$POLL/image/$p?width=1024&height=1024&nologo=true&seed=${Random.nextInt(1, 999_999)}" +
                (m?.let { "&model=" + Uri.encode(it) } ?: "")
            try {
                client.newCall(pollRequest(url, key)).execute().use { r ->
                    val ct = r.header("Content-Type") ?: ""
                    if (r.isSuccessful && ct.startsWith("image")) {
                        val f = File(ctx.cacheDir, "gen_${System.currentTimeMillis()}.jpg")
                        r.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                        return Out(f, m ?: "default", "")
                    }
                    err = "Pollinations HTTP ${r.code} " + friendly(r.body?.string() ?: "")
                }
            } catch (e: Exception) { err = e.message ?: "network error" }
        }
        // old anonymous endpoint (free, no key)
        try {
            val url = "https://image.pollinations.ai/prompt/$p?width=1024&height=1024&nologo=true&seed=${Random.nextInt(1, 999_999)}"
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                val ct = r.header("Content-Type") ?: ""
                if (r.isSuccessful && ct.startsWith("image")) {
                    val f = File(ctx.cacheDir, "gen_${System.currentTimeMillis()}.jpg")
                    r.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                    return Out(f, "pollinations-free", "")
                }
            }
        } catch (_: Exception) {}
        return Out(null, "", err)
    }

    private fun pollVideo(ctx: Context, prompt: String, key: String): Out {
        val p = Uri.encode(prompt.take(800))
        var err = "no response"
        for (m in pollVideoModels(listPollModels())) {
            for (path in listOf("image", "video")) {
                val url = "$POLL/$path/$p?model=${Uri.encode(m)}&duration=5&aspectRatio=16:9&seed=${Random.nextInt(1, 999_999)}"
                try {
                    client.newCall(pollRequest(url, key)).execute().use { r ->
                        val ct = r.header("Content-Type") ?: ""
                        if (r.isSuccessful && ct.startsWith("video")) {
                            val f = File(ctx.cacheDir, "gen_${System.currentTimeMillis()}.mp4")
                            r.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                            return Out(f, m, "")
                        }
                        val body = r.body?.string() ?: ""
                        val link = try { JSONObject(body).optString("url") } catch (_: Exception) { "" }
                        if (r.isSuccessful && link.startsWith("http")) {
                            client.newCall(pollRequest(link, key)).execute().use { r2 ->
                                if (r2.isSuccessful) {
                                    val f = File(ctx.cacheDir, "gen_${System.currentTimeMillis()}.mp4")
                                    r2.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                                    return Out(f, m, "")
                                }
                            }
                        }
                        err = "Pollinations HTTP ${r.code} " + friendly(body)
                    }
                } catch (e: Exception) { err = e.message ?: "network error" }
            }
        }
        return Out(null, "", err)
    }

    private fun pollEdit(ctx: Context, jpg: ByteArray, prompt: String, key: String): Out {
        val tmp = File(ctx.cacheDir, "edit_src_${System.currentTimeMillis()}.jpg").apply { writeBytes(jpg) }
        val ids = listPollModels()
        val models = (ids.filter { !isVideo(it) && (it.contains("kontext", true) || it.contains("gptimage", true) || it.contains("gpt-image", true)) }
            .sortedBy { it.length } + listOf("gptimage", "kontext")).distinct()
        var err = "no response"
        for (m in models) {
            try {
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("model", m)
                    .addFormDataPart("prompt", prompt.take(800))
                    .addFormDataPart("image", "photo.jpg", tmp.asRequestBody("image/jpeg".toMediaType()))
                    .build()
                val req = Request.Builder().url("$POLL/v1/images/edits").header("Authorization", "Bearer $key").post(body).build()
                client.newCall(req).execute().use { r ->
                    val txt = r.body?.string() ?: ""
                    if (r.isSuccessful) {
                        val d0 = JSONObject(txt).optJSONArray("data")?.optJSONObject(0)
                        val b64 = d0?.optString("b64_json").orEmpty()
                        val url = d0?.optString("url").orEmpty()
                        val f = File(ctx.cacheDir, "gen_${System.currentTimeMillis()}.jpg")
                        if (b64.isNotEmpty()) { f.writeBytes(Base64.decode(b64, Base64.DEFAULT)); return Out(f, m, "") }
                        if (url.startsWith("http")) {
                            client.newCall(pollRequest(url, key)).execute().use { r2 ->
                                if (r2.isSuccessful) {
                                    r2.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                                    return Out(f, m, "")
                                }
                            }
                        }
                        err = "Empty edit result"
                    } else err = "Pollinations HTTP ${r.code} " + friendly(txt)
                }
            } catch (e: Exception) { err = e.message ?: "network error" }
        }
        return Out(null, "", err)
    }

    // ================================================================= Gemini

    private fun gemReq(url: String, key: String, body: JSONObject?): Request =
        Request.Builder().url(url).header("x-goog-api-key", key).apply {
            if (body != null) post(body.toString().toRequestBody("application/json".toMediaType()))
        }.build()

    private class GModel(val name: String, val methods: String)

    private fun listGemModels(key: String): List<GModel> {
        val out = ArrayList<GModel>()
        try {
            client.newCall(gemReq("$GEM/models?pageSize=200", key, null)).execute().use { r ->
                if (!r.isSuccessful) return emptyList()
                val a = JSONObject(r.body?.string() ?: "{}").optJSONArray("models") ?: return emptyList()
                for (i in 0 until a.length()) {
                    val m = a.getJSONObject(i)
                    out += GModel(m.optString("name"), m.optJSONArray("supportedGenerationMethods")?.toString() ?: "")
                }
            }
        } catch (_: Exception) {}
        return out
    }

    private fun geminiImageModels(key: String): List<String> {
        val found = listGemModels(key)
            .filter { it.name.contains("image", true) && !it.name.contains("imagen", true) && it.methods.contains("generateContent") }
            .map { it.name }
            .sortedBy { if (it.contains("flash", true)) 0 else 1 }
        return (found + listOf("models/gemini-2.5-flash-image")).distinct().take(3)
    }

    /** One generateContent call that should answer with a picture. */
    private fun geminiImageCall(ctx: Context, key: String, model: String, parts: JSONArray): Out {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
        client.newCall(gemReq("$GEM/$model:generateContent", key, body)).execute().use { r ->
            val txt = r.body?.string() ?: ""
            if (!r.isSuccessful) return Out(null, model, "Gemini HTTP ${r.code}: " + friendly(txt))
            val ps = JSONObject(txt).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            var said = ""
            if (ps != null) for (i in 0 until ps.length()) {
                val p = ps.getJSONObject(i)
                val d = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
                val b64 = d?.optString("data").orEmpty()
                if (b64.isNotEmpty()) {
                    val mime = (d?.optString("mimeType") ?: d?.optString("mime_type") ?: "image/png")
                    val f = File(ctx.cacheDir, "gen_${System.currentTimeMillis()}." + if (mime.contains("png")) "png" else "jpg")
                    f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                    return Out(f, model.removePrefix("models/"), "")
                }
                if (p.has("text")) said = p.optString("text")
            }
            return Out(null, model, "Gemini ne image dili nahi. " + said.take(120))
        }
    }

    private fun geminiImage(ctx: Context, key: String, parts: JSONArray): Out {
        var err = "no response"
        for (m in geminiImageModels(key)) {
            val o = try { geminiImageCall(ctx, key, m, parts) } catch (e: Exception) { Out(null, m, e.message ?: "network error") }
            if (o.file != null) return o
            err = o.error
            if (err.contains("429") || err.contains("quota", true)) break   // same account, other models will fail too
        }
        return Out(null, "", err + "  (Gemini image model free key var nasel tar billing lagu shakte)")
    }

    private fun geminiVideo(ctx: Context, key: String, prompt: String): Out {
        val veo = listGemModels(key).filter { it.name.contains("veo", true) }.map { it.name }
            .sortedBy { if (it.contains("fast", true)) 0 else 1 }
        var err = "Veo video model ya key la milat nahi"
        for (m in (veo + listOf("models/veo-3.0-fast-generate-001")).distinct().take(2)) {
            try {
                val body = JSONObject().put("instances", JSONArray().put(JSONObject().put("prompt", prompt.take(800))))
                val op = client.newCall(gemReq("$GEM/$m:predictLongRunning", key, body)).execute().use { r ->
                    val txt = r.body?.string() ?: ""
                    if (!r.isSuccessful) { err = "Gemini HTTP ${r.code}: " + friendly(txt); null } else JSONObject(txt).optString("name")
                } ?: continue
                val end = System.currentTimeMillis() + 6 * 60_000L
                while (System.currentTimeMillis() < end) {
                    Thread.sleep(8000)
                    val j = client.newCall(gemReq("$GEM/$op", key, null)).execute().use { pr -> JSONObject(pr.body?.string() ?: "{}") }
                    if (!j.optBoolean("done")) continue
                    val e = j.optJSONObject("error")
                    if (e != null) { err = e.optString("message").take(160); break }
                    val uri = j.optJSONObject("response")?.optJSONObject("generateVideoResponse")?.optJSONArray("generatedSamples")
                        ?.optJSONObject(0)?.optJSONObject("video")?.optString("uri").orEmpty()
                    if (uri.isEmpty()) { err = "Video blocked or empty"; break }
                    client.newCall(gemReq(uri, key, null)).execute().use { dr ->
                        if (dr.isSuccessful) {
                            val f = File(ctx.cacheDir, "gen_${System.currentTimeMillis()}.mp4")
                            dr.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                            return Out(f, m.removePrefix("models/"), "")
                        }
                        err = "Video download HTTP ${dr.code}"
                    }
                    break
                }
            } catch (e: Exception) { err = e.message ?: "network error" }
        }
        return Out(null, "", err + "  (Veo video paid ahe; free Gemini key var chalat nahi)")
    }

    // ============================================================ public API

    fun image(ctx: Context, prompt: String, key: String): Out {
        var gemErr = ""
        if (Prefs(ctx).provider == "Gemini") {
            val g = geminiImage(ctx, key, JSONArray().put(JSONObject().put("text", prompt.take(800))))
            if (g.file != null) return g
            gemErr = g.error
        }
        val p = pollImage(ctx, prompt, key)
        if (p.file != null) return p
        return Out(null, "", listOf(gemErr, p.error).filter { it.isNotBlank() }.joinToString("  |  "))
    }

    fun video(ctx: Context, prompt: String, key: String): Out {
        if (key.isBlank()) return Out(null, "", "Video sathi AI key (Settings) lagto.")
        return when {
            key.startsWith("sk_") -> pollVideo(ctx, prompt, key)
            Prefs(ctx).provider == "Gemini" -> geminiVideo(ctx, key, prompt)
            else -> Out(null, "", "Video sathi Pollinations (sk_…) kinva Gemini key lagto.")
        }
    }

    /** Edit your own photo with an instruction ("change the background to a beach"). */
    fun edit(ctx: Context, src: File, prompt: String, key: String): Out {
        if (key.isBlank()) return Out(null, "", "Photo edit sathi AI key (Settings) lagto.")
        val jpg = Vision.jpeg(src, 1536) ?: return Out(null, "", "Photo vachta aala nahi.")
        return when {
            key.startsWith("sk_") -> pollEdit(ctx, jpg, prompt, key)
            Prefs(ctx).provider == "Gemini" -> {
                val parts = JSONArray()
                    .put(JSONObject().put("text", prompt.take(800)))
                    .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(jpg, Base64.NO_WRAP))))
                geminiImage(ctx, key, parts)
            }
            else -> Out(null, "", "Photo edit sathi Pollinations (sk_…) kinva Gemini key lagto.")
        }
    }

    // ------------------------------------------------------------------ saving

    fun saveToGallery(ctx: Context, file: File, video: Boolean): Boolean {
        val ext = if (video) "mp4" else if (file.name.endsWith(".png")) "png" else "jpg"
        val name = "JARVIS_${System.currentTimeMillis()}.$ext"
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else if (ext == "png") "image/png" else "image/jpeg")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/JARVIS" else "Pictures/JARVIS")
                }
                val coll = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val uri = ctx.contentResolver.insert(coll, cv) ?: return false
                ctx.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                true
            } else {
                val dir = ctx.getExternalFilesDir(if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES)
                file.copyTo(File(dir, name), overwrite = true)
                true
            }
        } catch (_: Exception) { false }
    }
}
