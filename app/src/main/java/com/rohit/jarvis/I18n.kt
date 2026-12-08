package com.rohit.jarvis

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

/** Tiny translation table so the app can be shown in English, Hindi or Marathi. {name} = assistant name. */
object I18n {
    private val en = mapOf(
        "nav_plan" to "Plan", "notes" to "Notes", "lists" to "Lists", "expenses" to "Expenses", "look" to "Look", "edit" to "Edit photo",
        "camera" to "Camera", "gallery" to "Gallery", "ask_photo" to "Ask about the photo (optional)…", "read_aloud" to "Read aloud",
        "persona" to "Personality", "convo" to "Conversation mode (keeps listening after answers)", "ann_calls" to "Announce who is calling",
        "ann_msgs" to "Read new messages aloud", "headset" to "Headset button starts listening", "neural" to "Natural voice (online)",
        "city" to "City (for weather)", "briefing" to "Morning briefing", "app_lock" to "Lock the app (fingerprint / PIN)", "more_perm" to "More permissions",
        "nav_home" to "Home", "nav_chat" to "Chat", "nav_studio" to "Studio", "nav_remind" to "Reminders", "nav_settings" to "Settings",
        "g_morning" to "Good Morning", "g_afternoon" to "Good Afternoon", "g_evening" to "Good Evening", "g_night" to "Good Night",
        "assist" to "How can I assist you today?", "eyebrow" to "YOUR PERSONAL AI, REIMAGINED",
        "core" to "{name} CORE", "always" to "Always here. Always ready.", "tap_activate" to "Tap Activate to wake me up",
        "say_hello" to "Say “Hello {name}” or tap the island", "activate" to "Activate {name}", "talk" to "Talk to {name}", "stop" to "Stop",
        "ask_hint" to "Ask {name} anything, or give a command…",
        "st_off" to "OFFLINE", "st_idle" to "STANDBY", "st_listen" to "LISTENING", "st_think" to "THINKING", "st_speak" to "SPEAKING",
        "device" to "DEVICE STATUS", "battery" to "Battery", "ai_engine" to "AI engine", "wake_word" to "Wake word", "island" to "Island",
        "what_do" to "What would you like to do?", "recent" to "Recent", "setup_left" to "Setup pending", "fix" to "Fix",
        "c_call" to "Call someone", "c_call_s" to "Call Mom", "c_wa" to "WhatsApp message", "c_wa_s" to "Types & sends for you",
        "c_app" to "Open an app", "c_app_s" to "Instagram, YouTube…", "c_rem" to "Reminder", "c_rem_s" to "Remind me at 5 pm…",
        "c_img" to "Create an image", "c_img_s" to "Like ChatGPT", "c_vid" to "Create a video", "c_vid_s" to "Text to video",
        "chat_empty" to "Say “Hello {name}” or type below.", "type_hint" to "Type to {name}…",
        "studio" to "Creative Studio", "studio_sub" to "Generate images and videos with AI", "image" to "Image", "video" to "Video",
        "prompt_hint" to "Describe what you imagine…", "generate" to "Generate", "creating" to "Creating…",
        "video_wait" to "Videos take 1–2 minutes. Please keep the app open.", "save_gallery" to "Save to gallery", "saved" to "Saved ✓",
        "made_with" to "Made with", "remind" to "Reminders", "add_rem" to "Add reminder", "task_q" to "What should I remind you?",
        "time" to "Time", "today" to "Today", "tomorrow" to "Tomorrow", "daily" to "Repeat daily", "cancel" to "Cancel", "save" to "Save",
        "no_rem" to "No reminders yet. Tap “Add reminder”, or say “Remind me at 5 pm to call Mom”.",
        "rem_note" to "{name} will say it out loud, twice, at that time.",
        "settings" to "Settings", "permissions" to "Permissions", "ai_key" to "AI key (only one)", "paste_key" to "Paste your key",
        "voice_lang" to "Voice language (what you speak + replies)", "ui_lang" to "App language (what is shown on screen)",
        "asst_name" to "Assistant name", "name_note" to "Also the wake word. Short, common names work best.",
        "voice" to "Voice", "pitch" to "Pitch", "speed" to "Speed", "test_voice" to "Test voice",
        "island_size" to "Island size", "island_height" to "Island height", "memory" to "Memory",
        "diag" to "Diagnostics (why the app closes)", "copy" to "Copy", "restart" to "Save & restart", "allow" to "Allow", "enable" to "Enable",
    )

    private val hi = mapOf(
        "nav_plan" to "प्लान", "notes" to "नोट्स", "lists" to "लिस्ट", "expenses" to "खर्च", "look" to "देखो", "edit" to "फोटो एडिट",
        "camera" to "कैमरा", "gallery" to "गैलरी", "ask_photo" to "फोटो के बारे में पूछें (वैकल्पिक)…", "read_aloud" to "बोलकर सुनाओ",
        "persona" to "व्यक्तित्व", "convo" to "बातचीत मोड (जवाब के बाद सुनता रहे)", "ann_calls" to "कौन कॉल कर रहा है बताओ",
        "ann_msgs" to "नए मैसेज बोलकर सुनाओ", "headset" to "हेडसेट बटन से सुनना शुरू", "neural" to "नैचुरल आवाज़ (ऑनलाइन)",
        "city" to "शहर (मौसम के लिए)", "briefing" to "सुबह की ब्रीफिंग", "app_lock" to "ऐप लॉक (फिंगरप्रिंट / पिन)", "more_perm" to "और अनुमतियाँ",
        "nav_home" to "होम", "nav_chat" to "चैट", "nav_studio" to "स्टूडियो", "nav_remind" to "रिमाइंडर", "nav_settings" to "सेटिंग्स",
        "g_morning" to "सुप्रभात", "g_afternoon" to "नमस्कार", "g_evening" to "शुभ संध्या", "g_night" to "शुभ रात्रि",
        "assist" to "आज मैं आपकी कैसे मदद करूँ?", "eyebrow" to "आपका अपना AI, नए अंदाज़ में",
        "core" to "{name} कोर", "always" to "हमेशा यहाँ। हमेशा तैयार।", "tap_activate" to "मुझे जगाने के लिए Activate दबाएँ",
        "say_hello" to "“Hello {name}” बोलें या आइलैंड दबाएँ", "activate" to "{name} चालू करें", "talk" to "{name} से बात करें", "stop" to "रोकें",
        "ask_hint" to "{name} से कुछ भी पूछें या कमांड दें…",
        "st_off" to "बंद", "st_idle" to "स्टैंडबाय", "st_listen" to "सुन रहा हूँ", "st_think" to "सोच रहा हूँ", "st_speak" to "बोल रहा हूँ",
        "device" to "डिवाइस स्थिति", "battery" to "बैटरी", "ai_engine" to "AI इंजन", "wake_word" to "वेक वर्ड", "island" to "आइलैंड",
        "what_do" to "आप क्या करना चाहेंगे?", "recent" to "हाल की बातें", "setup_left" to "सेटअप बाकी है", "fix" to "ठीक करें",
        "c_call" to "किसी को कॉल करें", "c_call_s" to "मम्मी को कॉल करो", "c_wa" to "व्हाट्सऐप संदेश", "c_wa_s" to "टाइप करके भेज देता हूँ",
        "c_app" to "ऐप खोलें", "c_app_s" to "इंस्टाग्राम, यूट्यूब…", "c_rem" to "रिमाइंडर", "c_rem_s" to "शाम 5 बजे याद दिलाओ…",
        "c_img" to "इमेज बनाएँ", "c_img_s" to "ChatGPT की तरह", "c_vid" to "वीडियो बनाएँ", "c_vid_s" to "टेक्स्ट से वीडियो",
        "chat_empty" to "“Hello {name}” बोलें या नीचे लिखें।", "type_hint" to "{name} को लिखें…",
        "studio" to "क्रिएटिव स्टूडियो", "studio_sub" to "AI से इमेज और वीडियो बनाएँ", "image" to "इमेज", "video" to "वीडियो",
        "prompt_hint" to "जो कल्पना है उसे लिखें…", "generate" to "बनाएँ", "creating" to "बन रहा है…",
        "video_wait" to "वीडियो में 1–2 मिनट लगते हैं। ऐप खुला रखें।", "save_gallery" to "गैलरी में सेव करें", "saved" to "सेव हो गया ✓",
        "made_with" to "मॉडल:", "remind" to "रिमाइंडर", "add_rem" to "रिमाइंडर जोड़ें", "task_q" to "क्या याद दिलाऊँ?",
        "time" to "समय", "today" to "आज", "tomorrow" to "कल", "daily" to "रोज़ दोहराएँ", "cancel" to "रद्द करें", "save" to "सेव",
        "no_rem" to "अभी कोई रिमाइंडर नहीं। “रिमाइंडर जोड़ें” दबाएँ या बोलें “शाम 5 बजे मम्मी को कॉल करना याद दिलाओ”।",
        "rem_note" to "{name} उस समय दो बार बोलकर बताएगा।",
        "settings" to "सेटिंग्स", "permissions" to "अनुमतियाँ", "ai_key" to "AI की (सिर्फ एक)", "paste_key" to "अपनी की पेस्ट करें",
        "voice_lang" to "आवाज़ की भाषा (आप क्या बोलते हैं + जवाब)", "ui_lang" to "ऐप की भाषा (स्क्रीन पर क्या दिखे)",
        "asst_name" to "असिस्टेंट का नाम", "name_note" to "यही वेक वर्ड भी है। छोटे, आम नाम सबसे अच्छे चलते हैं।",
        "voice" to "आवाज़", "pitch" to "पिच", "speed" to "गति", "test_voice" to "आवाज़ सुनें",
        "island_size" to "आइलैंड का आकार", "island_height" to "आइलैंड की ऊँचाई", "memory" to "याददाश्त",
        "diag" to "डायग्नोस्टिक्स (ऐप क्यों बंद होता है)", "copy" to "कॉपी", "restart" to "सेव करके रीस्टार्ट", "allow" to "अनुमति दें", "enable" to "चालू करें",
    )

    private val mr = mapOf(
        "nav_plan" to "प्लॅन", "notes" to "नोट्स", "lists" to "याद्या", "expenses" to "खर्च", "look" to "बघ", "edit" to "फोटो एडिट",
        "camera" to "कॅमेरा", "gallery" to "गॅलरी", "ask_photo" to "फोटोबद्दल विचारा (ऐच्छिक)…", "read_aloud" to "वाचून दाखव",
        "persona" to "व्यक्तिमत्त्व", "convo" to "संवाद मोड (उत्तरानंतर ऐकत राहतो)", "ann_calls" to "कोण कॉल करतंय ते सांग",
        "ann_msgs" to "नवे मेसेज वाचून दाखव", "headset" to "हेडसेट बटणाने ऐकणं सुरू", "neural" to "नैसर्गिक आवाज (ऑनलाइन)",
        "city" to "शहर (हवामानासाठी)", "briefing" to "सकाळची ब्रीफिंग", "app_lock" to "अ‍ॅप लॉक (फिंगरप्रिंट / पिन)", "more_perm" to "आणखी परवानग्या",
        "nav_home" to "होम", "nav_chat" to "चॅट", "nav_studio" to "स्टुडिओ", "nav_remind" to "रिमाइंडर", "nav_settings" to "सेटिंग्ज",
        "g_morning" to "सुप्रभात", "g_afternoon" to "नमस्कार", "g_evening" to "शुभ संध्याकाळ", "g_night" to "शुभ रात्री",
        "assist" to "आज मी तुम्हाला कशी मदत करू?", "eyebrow" to "तुमचा स्वतःचा AI, नव्या रूपात",
        "core" to "{name} कोअर", "always" to "नेहमी इथेच. नेहमी तयार.", "tap_activate" to "मला जागं करायला Activate दाबा",
        "say_hello" to "“Hello {name}” म्हणा किंवा आयलंड दाबा", "activate" to "{name} सुरू करा", "talk" to "{name} शी बोला", "stop" to "थांबवा",
        "ask_hint" to "{name} ला काहीही विचारा किंवा कमांड द्या…",
        "st_off" to "बंद", "st_idle" to "स्टँडबाय", "st_listen" to "ऐकतोय", "st_think" to "विचार करतोय", "st_speak" to "बोलतोय",
        "device" to "डिव्हाइस स्थिती", "battery" to "बॅटरी", "ai_engine" to "AI इंजिन", "wake_word" to "वेक वर्ड", "island" to "आयलंड",
        "what_do" to "तुम्हाला काय करायचं आहे?", "recent" to "अलीकडचं", "setup_left" to "सेटअप बाकी आहे", "fix" to "ठीक करा",
        "c_call" to "कुणाला कॉल करा", "c_call_s" to "आईला कॉल कर", "c_wa" to "व्हॉट्सअ‍ॅप मेसेज", "c_wa_s" to "टाइप करून पाठवतो",
        "c_app" to "अ‍ॅप उघडा", "c_app_s" to "इन्स्टाग्राम, यूट्यूब…", "c_rem" to "रिमाइंडर", "c_rem_s" to "संध्याकाळी 5 ला आठवण कर…",
        "c_img" to "इमेज बनवा", "c_img_s" to "ChatGPT सारखी", "c_vid" to "व्हिडिओ बनवा", "c_vid_s" to "टेक्स्ट वरून व्हिडिओ",
        "chat_empty" to "“Hello {name}” म्हणा किंवा खाली लिहा.", "type_hint" to "{name} ला लिहा…",
        "studio" to "क्रिएटिव्ह स्टुडिओ", "studio_sub" to "AI ने इमेज आणि व्हिडिओ बनवा", "image" to "इमेज", "video" to "व्हिडिओ",
        "prompt_hint" to "तुमच्या मनातलं लिहा…", "generate" to "बनवा", "creating" to "बनतंय…",
        "video_wait" to "व्हिडिओला 1–2 मिनिटं लागतात. अ‍ॅप उघडं ठेवा.", "save_gallery" to "गॅलरीत सेव्ह करा", "saved" to "सेव्ह झालं ✓",
        "made_with" to "मॉडेल:", "remind" to "रिमाइंडर", "add_rem" to "रिमाइंडर जोडा", "task_q" to "काय आठवण करून देऊ?",
        "time" to "वेळ", "today" to "आज", "tomorrow" to "उद्या", "daily" to "रोज पुन्हा करा", "cancel" to "रद्द", "save" to "सेव्ह",
        "no_rem" to "अजून रिमाइंडर नाही. “रिमाइंडर जोडा” दाबा किंवा म्हणा “संध्याकाळी 5 ला आईला कॉल करायची आठवण कर”.",
        "rem_note" to "{name} त्या वेळी दोन वेळा बोलून सांगेल.",
        "settings" to "सेटिंग्ज", "permissions" to "परवानग्या", "ai_key" to "AI की (फक्त एक)", "paste_key" to "तुमची की पेस्ट करा",
        "voice_lang" to "आवाजाची भाषा (तुम्ही काय बोलता + उत्तरं)", "ui_lang" to "अ‍ॅपची भाषा (स्क्रीनवर काय दिसेल)",
        "asst_name" to "असिस्टंटचं नाव", "name_note" to "हाच वेक वर्ड पण आहे. छोटी, सोपी नावं सर्वात चांगली चालतात.",
        "voice" to "आवाज", "pitch" to "पिच", "speed" to "वेग", "test_voice" to "आवाज ऐका",
        "island_size" to "आयलंडचा आकार", "island_height" to "आयलंडची उंची", "memory" to "स्मरणशक्ती",
        "diag" to "डायग्नोस्टिक्स (अ‍ॅप का बंद होतं)", "copy" to "कॉपी", "restart" to "सेव्ह करून रीस्टार्ट", "allow" to "परवानगी द्या", "enable" to "सुरू करा",
    )

    fun t(key: String, lang: String, name: String): String {
        val table = when (lang) { "hi" -> hi; "mr" -> mr; else -> en }
        return (table[key] ?: en[key] ?: key).replace("{name}", name)
    }
}

/** Reads the current app language + assistant name, so the screen updates the moment they change. */
@Composable
fun tr(key: String): String {
    val lang by Bus.uiLang.collectAsState()
    val name by Bus.name.collectAsState()
    return I18n.t(key, lang, name)
}
