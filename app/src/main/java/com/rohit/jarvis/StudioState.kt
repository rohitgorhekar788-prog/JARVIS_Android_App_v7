package com.rohit.jarvis

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Lives outside the screen, so a video keeps generating while you switch tabs. */
object Studio {
    data class S(val busy: Boolean = false, val file: File? = null, val video: Boolean = false,
                 val model: String = "", val error: String = "")

    val state = MutableStateFlow(S())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun edit(ctx: Context, src: File, prompt: String) {
        if (state.value.busy || prompt.isBlank()) return
        val app = ctx.applicationContext
        state.value = S(busy = true)
        scope.launch {
            val out = Media.edit(app, src, prompt, Prefs(app).llmKey)
            state.value = if (out.file != null) S(file = out.file, video = false, model = out.model) else S(error = out.error)
        }
    }

    fun generate(ctx: Context, prompt: String, kind: String) {
        if (state.value.busy || prompt.isBlank()) return
        val app = ctx.applicationContext
        state.value = S(busy = true)
        scope.launch {
            val key = Prefs(app).llmKey
            val out = if (kind == "video") Media.video(app, prompt, key) else Media.image(app, prompt, key)
            state.value = if (out.file != null) S(file = out.file, video = kind == "video", model = out.model)
            else S(error = out.error)
        }
    }
}
