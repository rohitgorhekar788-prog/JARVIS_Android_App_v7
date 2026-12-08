package com.rohit.jarvis

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class JState { OFF, IDLE, LISTENING, THINKING, SPEAKING }
enum class Mood { NEUTRAL, HAPPY, SAD, CURIOUS, SURPRISED }

data class Msg(val fromUser: Boolean, val text: String)

/** Tiny shared state so the service, the island and the app screens stay in sync. */
object Bus {
    val state = MutableStateFlow(JState.OFF)
    val mood = MutableStateFlow(Mood.NEUTRAL)
    val partial = MutableStateFlow("")
    val error = MutableStateFlow("")
    val voiceModel = MutableStateFlow("")      // "" = wake-word model ready, otherwise a progress text
    val log = MutableStateFlow<List<Msg>>(emptyList())
    val waveTick = MutableStateFlow(0)         // +1 => the cartoon waves hello
    val wordTick = MutableStateFlow(0)         // +1 per spoken word => lip-sync
    val uiLang = MutableStateFlow("en")        // app display language
    val name = MutableStateFlow("Jarvis")      // assistant name

    fun wave() = waveTick.update { it + 1 }
    fun word() = wordTick.update { it + 1 }

    fun add(m: Msg) = log.update { (it + m).takeLast(80) }
    fun startAssistant() = add(Msg(false, ""))
    fun setAssistant(text: String) = log.update { old ->
        if (old.isNotEmpty() && !old.last().fromUser) old.dropLast(1) + Msg(false, text)
        else old + Msg(false, text)
    }
}
