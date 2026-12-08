package com.rohit.jarvis

import android.content.Context

/** All user settings live here (stored privately on the phone). */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
    private fun get(k: String, d: String) = sp.getString(k, d) ?: d
    private fun put(k: String, v: String) = sp.edit().putString(k, v.trim()).apply()

    /** One key is enough. The provider is detected from the key prefix. */
    var llmKey: String
        get() = get("llmKey", "")
        set(v) = put("llmKey", v)

    /** Optional overrides (leave empty = automatic). */
    var baseUrl: String
        get() = get("baseUrl", "")
        set(v) = put("baseUrl", v)
    var model: String
        get() = get("model", "")
        set(v) = put("model", v)

    val provider: String
        get() = when {
            llmKey.isBlank() -> "none"
            llmKey.startsWith("sk_") -> "Pollinations"
            llmKey.startsWith("gsk_") -> "Groq"
            llmKey.startsWith("AIza") || llmKey.startsWith("AQ.") -> "Gemini"
            else -> "Custom"
        }

    val apiBase: String
        get() {
            val b = baseUrl.trim()
            if (b.startsWith("http://") || b.startsWith("https://")) return b   // ignore anything that is not a real URL
            return when (provider) {
                "Pollinations" -> "https://gen.pollinations.ai/v1"
                "Gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai"
                else -> "https://api.groq.com/openai/v1"
            }
        }

    val apiModel: String
        get() = model.ifBlank {
            when (provider) {
                "Pollinations" -> "openai"
                "Gemini" -> "gemini-2.5-flash"
                else -> "llama-3.1-8b-instant"
            }
        }

    /** en-IN, hi-IN or mr-IN – used for speech recognition and the voice. */
    var lang: String
        get() = get("lang", "en-IN")
        set(v) = put("lang", v)

    var islandY: Int
        get() = sp.getInt("islandY", 10)
        set(v) = sp.edit().putInt("islandY", v).apply()

    var memory: List<String>
        get() = get("memory", "").split("\n").filter { it.isNotBlank() }
        set(v) = sp.edit().putString("memory", v.joinToString("\n")).apply()

    fun addMemory(s: String) { memory = (memory + s.trim()).takeLast(30) }

    /** The assistant's name (also the wake word). */
    var assistantName: String
        get() = get("name", "Jarvis").ifBlank { "Jarvis" }
        set(v) = put("name", v)

    /** App display language: en, hi, mr */
    var uiLang: String
        get() = get("uiLang", "en")
        set(v) = put("uiLang", v)

    var voiceName: String
        get() = get("voiceName", "")
        set(v) = put("voiceName", v)

    var pitch: Float
        get() = sp.getFloat("pitch", 1.0f)
        set(v) = sp.edit().putFloat("pitch", v).apply()

    var rate: Float
        get() = sp.getFloat("rate", 1.05f)
        set(v) = sp.edit().putFloat("rate", v).apply()

    /** Island size in percent (60..170). */
    var islandScale: Int
        get() = sp.getInt("islandScale", 100)
        set(v) = sp.edit().putInt("islandScale", v).apply()

    /** True while the user wants JARVIS running (used to remind them after a reboot). */
    var wantOn: Boolean
        get() = sp.getBoolean("wantOn", false)
        set(v) = sp.edit().putBoolean("wantOn", v).apply()

    var remindersJson: String
        get() = get("reminders", "[]")
        set(v) = sp.edit().putString("reminders", v).apply()

    /** City used for the morning-briefing weather. */
    var city: String
        get() = get("city", "Pune")
        set(v) = put("city", v)

    /** friend, teacher, coach, funny, practice, interview, translator */
    var persona: String
        get() = get("persona", "friend")
        set(v) = put("persona", v)

    /** After an answer, keep listening for a few seconds so you can just keep talking. */
    var conversation: Boolean
        get() = sp.getBoolean("conversation", true)
        set(v) = sp.edit().putBoolean("conversation", v).apply()

    var announceCalls: Boolean
        get() = sp.getBoolean("announceCalls", true)
        set(v) = sp.edit().putBoolean("announceCalls", v).apply()

    var announceMsgs: Boolean
        get() = sp.getBoolean("announceMsgs", false)
        set(v) = sp.edit().putBoolean("announceMsgs", v).apply()

    /** "" = phone voice, otherwise a Pollinations neural voice name (nova, alloy, shimmer…). */
    var neuralVoice: String
        get() = get("neuralVoice", "")
        set(v) = put("neuralVoice", v)

    var appLock: Boolean
        get() = sp.getBoolean("appLock", false)
        set(v) = sp.edit().putBoolean("appLock", v).apply()

    /** Bluetooth headset / earphone button starts listening. */
    var headset: Boolean
        get() = sp.getBoolean("headset", false)
        set(v) = sp.edit().putBoolean("headset", v).apply()

    var notesJson: String
        get() = get("notes", "[]")
        set(v) = sp.edit().putString("notes", v).apply()

    var listsJson: String
        get() = get("lists", "{}")
        set(v) = sp.edit().putString("lists", v).apply()

    var expensesJson: String
        get() = get("expenses", "[]")
        set(v) = sp.edit().putString("expenses", v).apply()

    /** Model that can look at pictures. */
    val visionModel: String
        get() = model.ifBlank {
            when (provider) {
                "Groq" -> "meta-llama/llama-4-scout-17b-16e-instruct"
                else -> apiModel
            }
        }

    /** Island width / height in percent (separate). */
    var islandW: Int
        get() = sp.getInt("islandW", 100)
        set(v) = sp.edit().putInt("islandW", v).apply()

    var islandH: Int
        get() = sp.getInt("islandH", 100)
        set(v) = sp.edit().putInt("islandH", v).apply()

    /** Show the spoken text inside the island (makes it wider). Off = small pill. */
    var islandText: Boolean
        get() = sp.getBoolean("islandText", false)
        set(v) = sp.edit().putBoolean("islandText", v).apply()

    var askedSetup: Boolean
        get() = sp.getBoolean("askedSetup", false)
        set(v) = sp.edit().putBoolean("askedSetup", v).apply()

    /** Space in the middle of the island (where the camera hole is), in dp. */
    var islandGap: Int
        get() = sp.getInt("islandGap", 30)
        set(v) = sp.edit().putInt("islandGap", v).apply()

    // ---- home-screen buddy (3D robot)
    var buddyOn: Boolean
        get() = sp.getBoolean("buddyOn", false)
        set(v) = sp.edit().putBoolean("buddyOn", v).apply()

    var buddySize: Int
        get() = sp.getInt("buddySize", 100)
        set(v) = sp.edit().putInt("buddySize", v).apply()

    /** Where the floor is, in percent of the screen height. */
    var buddyFloor: Int
        get() = sp.getInt("buddyFloor", 84)
        set(v) = sp.edit().putInt("buddyFloor", v).apply()

    var iconX: Float
        get() = sp.getFloat("iconX", -1f)
        set(v) = sp.edit().putFloat("iconX", v).apply()

    var iconY: Float
        get() = sp.getFloat("iconY", -1f)
        set(v) = sp.edit().putFloat("iconY", v).apply()
}
