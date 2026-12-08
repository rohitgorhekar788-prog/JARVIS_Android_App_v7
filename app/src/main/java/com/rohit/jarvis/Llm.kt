package com.rohit.jarvis

import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Streams a reply token-by-token from any OpenAI-compatible API (Groq, Gemini, OpenRouter…).
 * Streaming is what makes JARVIS start talking after ~0.3 s instead of waiting for the full answer.
 */
class Llm(private val prefs: Prefs) {
    companion object {
        private const val GEM = "https://generativelanguage.googleapis.com/v1beta"

        /** Pulls just the message out of {"error":{"message":…}} or [{"error":{…}}]. */
        fun errorText(raw: String): String {
            val t = raw.trim()
            val msg = try {
                val o = if (t.startsWith("[")) JSONArray(t).optJSONObject(0) else JSONObject(t)
                o?.optJSONObject("error")?.optString("message").orEmpty()
            } catch (_: Exception) { "" }
            return (if (msg.isNotBlank()) msg else t).replace('\n', ' ').replace(Regex("\\s+"), " ").take(140)
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile private var current: Call? = null

    fun cancel() { current?.cancel(); gemCalls.forEach { it.cancel() } }

    fun stream(
        history: List<Pair<String, String>>,
        system: String,
        onDelta: (String) -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (prefs.provider == "Gemini" && !prefs.baseUrl.trim().startsWith("http")) {
            streamGemini(history, system, onDelta, onDone, onError)
            return
        }
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
        val body = JSONObject()
            .put("model", prefs.apiModel)
            .put("stream", true)
            .put("max_tokens", 350)
            .put("temperature", 0.6)
            .put("messages", msgs)

        val req = try {
            Request.Builder()
                .url(prefs.apiBase.trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer ${prefs.llmKey}")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
        } catch (e: Exception) {
            onError("API address chukicha ahe. Settings → AI key → Advanced madhe “API base URL” rikama theva.")
            return
        }

        val call = client.newCall(req)
        current = call
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) onError(e.message ?: "No internet")
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    if (!r.isSuccessful) {
                        val detail = try { errorText(r.body?.string() ?: "") } catch (_: Exception) { "" }
                        onError(when (r.code) {
                            401, 403 -> "AI key chukicha ahe (${prefs.provider}). Settings madhe sahi key paste kara."
                            402 -> "AI balance/limit sampla ahe (${prefs.provider})."
                            404 -> "Model kinva address milala nahi. Settings → AI key → Advanced madhe Model sudhara (Gemini: gemini-2.5-flash)."
                            429 -> "Khup requests zalya, 10 second thamba."
                            else -> "HTTP ${r.code} $detail"
                        })
                        return
                    }
                    try {
                        val src = r.body!!.source()
                        while (!src.exhausted()) {
                            val line = src.readUtf8Line() ?: break
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data == "[DONE]") break
                            val delta = JSONObject(data)
                                .optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                            if (delta != null && !delta.isNull("content")) {
                                val piece = delta.optString("content")
                                if (piece.isNotEmpty()) onDelta(piece)
                            }
                        }
                        onDone()
                    } catch (e: IOException) {
                        if (!call.isCanceled()) onError(e.message ?: "Connection lost")
                    } catch (e: Exception) {
                        onError(e.message ?: "Bad response")
                    }
                }
            }
        })
    }

    /** One normal (non-streaming) request. Used for pictures ("what is this?"). */
    fun once(model: String, messages: JSONArray, onOk: (String) -> Unit, onError: (String) -> Unit) {
        val body = JSONObject().put("model", model).put("max_tokens", 600).put("temperature", 0.5).put("messages", messages)
        val req = try {
            Request.Builder()
                .url(prefs.apiBase.trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer ${prefs.llmKey}")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
        } catch (e: Exception) { onError("API address chukicha ahe."); return }
        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { onError(e.message ?: "No internet") }
            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    val txt = r.body?.string().orEmpty()
                    if (!r.isSuccessful) { onError("HTTP ${r.code} " + txt.take(140)); return }
                    try {
                        val out = JSONObject(txt).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
                        if (out.isBlank()) onError("Empty answer") else onOk(out.trim())
                    } catch (e: Exception) { onError("Bad response") }
                }
            }
        })
    }

    // ============================================================ Gemini (native API)

    private val gemClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    @Volatile private var gemCalls: List<Call> = emptyList()

    /** Fastest model first. If it is busy (503) or slow, the next one is tried automatically. */
    private fun geminiModels(): List<String> {
        val m = prefs.model.trim().removePrefix("models/")
        val custom = if (m.isNotBlank() && !m.contains(' ') && m.length < 60 && !m.startsWith("AQ.") && !m.startsWith("AIza")) listOf(m) else emptyList()
        return (custom + listOf("gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-flash-latest", "gemini-2.0-flash")).distinct()
    }

    /** Opens the secure connection in advance so the first answer comes faster. */
    fun warmUp() {
        if (prefs.provider != "Gemini" || prefs.llmKey.isBlank()) return
        Thread {
            try {
                gemClient.newCall(Request.Builder().url("$GEM/models?pageSize=1").header("x-goog-api-key", prefs.llmKey).build()).execute().close()
            } catch (_: Exception) {}
        }.start()
    }

    private fun geminiContents(history: List<Pair<String, String>>): JSONArray {
        val contents = JSONArray()
        var last = ""
        for ((role, text) in history) {
            val r = if (role == "assistant") "model" else "user"
            if (r == last && contents.length() > 0) {
                val prev = contents.getJSONObject(contents.length() - 1).getJSONArray("parts").getJSONObject(0)
                prev.put("text", prev.optString("text") + "\n" + text)
            } else {
                contents.put(JSONObject().put("role", r).put("parts", JSONArray().put(JSONObject().put("text", text))))
            }
            last = r
        }
        return contents
    }

    /**
     * Streams an answer from Gemini. Several models are raced: if the first has not produced a word in 2.5 s
     * (busy / slow) the next model is started too; the first one that talks wins, the others are cancelled.
     */
    private fun streamGemini(
        history: List<Pair<String, String>>, system: String,
        onDelta: (String) -> Unit, onDone: () -> Unit, onError: (String) -> Unit,
    ) {
        val models = geminiModels()
        val lock = Any()
        val calls = ArrayList<Call>()
        var winner = -1
        var started = 0
        var failed = 0
        var finished = false
        var lastErr = ""

        fun giveUp(msg: String) {
            val report = synchronized(lock) { if (finished) false else { finished = true; true } }
            if (report) onError(msg)
        }

        lateinit var startNext: () -> Boolean

        fun failTry(msg: String) {
            val shouldReport: Boolean
            val next: Boolean
            synchronized(lock) {
                failed++
                lastErr = msg
                shouldReport = winner < 0 && !finished && failed >= started && started >= models.size
                next = winner < 0 && !finished && started < models.size
            }
            if (next) startNext() else if (shouldReport) giveUp(lastErr)
        }

        fun attempt(i: Int, noThinking: Boolean) {
            val gen = JSONObject().put("maxOutputTokens", 320).put("temperature", 0.8)
            if (noThinking) gen.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", geminiContents(history))
                .put("generationConfig", gen)
            val req = try {
                Request.Builder()
                    .url("$GEM/models/${models[i]}:streamGenerateContent?alt=sse")
                    .header("x-goog-api-key", prefs.llmKey)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            } catch (e: Exception) { giveUp("Gemini address chukicha ahe."); return }
            val call = gemClient.newCall(req)
            synchronized(lock) { calls.add(call); gemCalls = ArrayList(calls) }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (call.isCanceled()) return
                    failTry(if (e.message == "timeout") "Internet/AI khup slow ahe (timeout)" else (e.message ?: "No internet"))
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { r ->
                        if (!r.isSuccessful) {
                            val msg = errorText(try { r.body?.string() ?: "" } catch (_: Exception) { "" })
                            if (r.code == 400 && noThinking && msg.contains("thinking", true)) { attempt(i, false); return }
                            if (r.code == 401 || r.code == 403) { giveUp("Gemini key chukicha kinva band ahe: $msg"); return }
                            failTry(if (r.code == 503 || r.code == 429) "Gemini busy (${r.code}): $msg" else "Gemini ${r.code}: $msg")
                            return
                        }
                        try {
                            val src = r.body!!.source()
                            var any = false
                            while (!src.exhausted()) {
                                val line = src.readUtf8Line() ?: break
                                if (!line.startsWith("data:")) continue
                                val j = JSONObject(line.removePrefix("data:").trim())
                                val block = j.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                                if (block.isNotEmpty()) { giveUp("Gemini ne he block kele ($block)"); return }
                                val parts = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                                if (parts != null) for (k in 0 until parts.length()) {
                                    val p = parts.getJSONObject(k)
                                    if (p.optBoolean("thought", false)) continue
                                    val t = p.optString("text")
                                    if (t.isEmpty()) continue
                                    val mine = synchronized(lock) {
                                        if (winner < 0 && !finished) {
                                            winner = i
                                            for (c in calls) if (c !== call) c.cancel()      // the others lose
                                        }
                                        winner == i
                                    }
                                    if (!mine) return
                                    any = true
                                    onDelta(t)
                                }
                            }
                            val isWinner = synchronized(lock) { winner == i }
                            if (isWinner) { synchronized(lock) { finished = true }; if (any) onDone() else onError("Gemini ne uttar dila nahi. Parat prayatn kara.") }
                            else if (!call.isCanceled()) failTry("Gemini ne uttar dila nahi")
                        } catch (e: IOException) {
                            if (call.isCanceled()) return
                            val isWinner = synchronized(lock) { winner == i }
                            if (isWinner) giveUp(if (e.message == "timeout") "Internet/AI khup slow ahe (timeout)" else (e.message ?: "Connection lost"))
                            else failTry(e.message ?: "Connection lost")
                        } catch (e: Exception) {
                            giveUp(e.message ?: "Bad response")
                        }
                    }
                }
            })
        }

        startNext = {
            val i: Int
            synchronized(lock) { i = if (started < models.size && !finished && winner < 0) started++ else -1 }
            if (i >= 0) attempt(i, true)
            i >= 0
        }

        startNext()
        // hedge: if nobody has said a word after 2.5 s, race the next model as well
        Thread {
            try {
                for (n in 1 until models.size) {
                    Thread.sleep(2500)
                    val stop = synchronized(lock) { winner >= 0 || finished }
                    if (stop) return@Thread
                    startNext()
                }
            } catch (_: Exception) {}
        }.start()
    }

    /** "What is this?" with a photo, using Gemini directly. */
    fun geminiVision(question: String, base64Jpeg: String, onOk: (String) -> Unit, onError: (String) -> Unit) {
        val models = geminiModels()
        fun attempt(i: Int) {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", question))
                .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", base64Jpeg))))))
                .put("generationConfig", JSONObject().put("maxOutputTokens", 1024))
            val req = try {
                Request.Builder().url("$GEM/models/${models[i]}:generateContent")
                    .header("x-goog-api-key", prefs.llmKey)
                    .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            } catch (e: Exception) { onError("Gemini address chukicha ahe."); return }
            client.newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { onError(e.message ?: "No internet") }
                override fun onResponse(call: Call, response: Response) {
                    response.use { r ->
                        val txt = r.body?.string().orEmpty()
                        if (!r.isSuccessful) {
                            if ((r.code == 404 || r.code == 400 || r.code == 503 || r.code == 429 || r.code == 500) && i + 1 < models.size) attempt(i + 1) else onError("Gemini ${r.code}: ${errorText(txt)}")
                            return
                        }
                        try {
                            val ps = JSONObject(txt).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                            val sb = StringBuilder()
                            for (k in 0 until ps.length()) { val p = ps.getJSONObject(k); if (!p.optBoolean("thought", false)) sb.append(p.optString("text")) }
                            if (sb.isBlank()) onError("Empty answer") else onOk(sb.toString().trim())
                        } catch (e: Exception) { onError("Bad response") }
                    }
                }
            })
        }
        attempt(0)
    }
}
