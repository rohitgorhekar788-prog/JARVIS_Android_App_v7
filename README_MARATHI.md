# JARVIS v5.1

## v5.1 madhe fix
- **Reply yet navhta (timeout / 503)**: Gemini ata 4 models war race karto. Pahila fast model (flash-lite), 2.5 sec madhe uttar nasel tar dusra pan suru; je adhi bolel te jinkte. Busy (503) asel tari reply yeto.
- **Instant, manusasarkhe**: thinking band, uttar chhote (1 vakya), connection adhich ughadto, ani aaple bolun jhalyavar 1 sec madhe uttar nasel tar "Hmm / Okay" mhanto.
- **Hinglish/Marathi commands**: "camera open kar", "व्हाट्सअप ओपन कर", "torch chalu kar", "rahul call kar" ata AI shivay lagech chalatat.
- **Buddy + icon**: "Set icon spot" madhla bug fix (drag karun 1 sec dhara -> save). Ata to icon var chadhto, basto, lataktoy, nachto, icon la mithi martoy, dar thokto, ani **khali parat chadhun yeto** (kinva udi martoy). Roj ~18 sec madhe icon sobat kahi tari karto.

# JARVIS v5

## v5 madhe navin
- **Gemini chat fix** (HTTP 400 "unexpected model name format"): Gemini key sathi ata Google cha swatacha API vaprto. `AQ.` ani `AIza` donhi chalatat.
- **Dynamic Island** ata iPhone sarkha chhota black pill: left la chhota face, madhe camera gap, right la waves. Purn width ghet nahi. Settings -> Island: Width, Height, Middle gap, Top.
- **"Someone is calling" false alarm** fix: ata fakt khara call vajat asel tevha ch bolto.
- **Expressive voice**: Settings -> Natural voice madhe ✨ voices (Gemini) jyat emotion khar madhe vajte (khush, dukhi, excited). Phone voice madhe pitch/speed jast badalto.
- **3D robot buddy** (Settings -> Home-screen buddy):
  - Fakt HOME screen var disto. Konta pan dusra app (YouTube, Free Fire...) ughadla ki lagech gayab.
  - Rondom kahi karto: chalto, dhavto, nachto, radto, hasto, jhopto, knock-knock karto, glass dhakalto (man trapped), peek karto, icon var chadhto...
  - Ekach action parat parat yet nahi (last 5 chya action nahi).
  - Tyala pakadun odha, feka: padto, bounce hoto, chakkar yetat.
  - Tap = hat hallavto + JARVIS ekto. Dhara 1 sec = hasto.
  - "Set icon spot": tyala JARVIS icon var nya ani 1 sec dhara; mag to kadhi kadhi to icon var chadhto, basto, khali udi marto.
  - Size ani floor height slider.
  - Fakt "JARVIS Phone Control" Accessibility ON asava (te kahi vachat nahi, fakt konta app samor ahe te kalto).

# JARVIS v4.2

## v4.2 madhe fix
- **Crash fix**: "API base URL" box madhe key pada zala tar app crash hoyacha. Ata te ignore hota ani lal warning yete.
- **Gemini keys (AIza... ani navin AQ....)** ata olkhle jatat: chat, image, photo edit, "He kay ahe?" sagla Gemini var chalto.
- **Image/Video**: Gemini key = Gemini image model; video = Veo (paid, free key var nahi chalnar, error spasht dakhavto). Pollinations (sk_) key = GPT Image / Flux / Seedance.
- **Voice**: Settings madhe nivadlela voice ata nehmi vaprla jato. Emotion jast jaanvto (khush/dukhi/prashna/!/haha pramane pitch ani speed badalto).

# JARVIS v4.1 – sagla ek thikani

## v4.1 madhe navin
- **Island chhota**: Width ani Height vegle slider (Settings -> Island). Default chhota pill; text dakhvaycha asel tar switch ON kara.
- **Crash-guard**: bug madhe app ata band hot nahi; error Settings -> Diagnostics madhe distat.
- **JARVIS chaluch rahto**: swipe/kill nantar swata parat suru hoto (watchdog), app ughadla ki auto ON, pahilyanda Activate var battery/overlay vicharto.
- Mic permission nasel tari typing/chat chalte (service band padat nahi).


## Navin features (kasa vaprayacha)
**Phone control (voice)**
- "Who messaged me?" / "Read my notifications" -> WhatsApp-sakat notifications vachto  *(Settings: Notification access ON)*
- "Reply to Rahul saying I'm coming" -> notification madhun reply pathavto
- Call yenar tevha "Rahul is calling you" boltoy *(Phone permission)*
- "Send SMS to Rahul saying ..." · "Read my SMS"
- "Pause / Next song / Volume up / Volume 50 percent / Mute"
- "Take a photo / selfie" · "Lock the phone" · "Take a screenshot" · "Go home / Go back" · "Power menu"  *(Phone control Accessibility ON)*
- "Silent mode" · "Do not disturb on" · "Brightness 50" · "Turn on Wi-Fi / Bluetooth" (panel ughdto, switch tumhi daba)

**Roj chya jivanat**
- "Good morning" -> weather + reminders + calendar + to-do bolto. Settings -> Morning briefing -> roj auto time set kara
- "What's on my calendar" · "Add meeting with Rahul tomorrow at 4 pm"
- "Note: buy milk" · "Add milk to shopping list" · "Read my shopping list"
- "I spent 200 on lunch" · "How much did I spend this month"
- "Remind me to drink water every 2 hours" · "Start pomodoro"
- Plan tab: Reminders, Notes, Lists, Expenses

**Shikne**
- Chat tab var personality nivda: Friend / Teacher / Coach / Funny / **English practice** / **Interview** / Translator
- "Word of the day" · "Quiz me" · "Switch to interview mode"

**Navin AI**
- Studio -> **Look**: camera kinva gallery photo -> "He kay ahe?" (kinva voice: "What is this?")
- Studio -> **Edit photo**: photo + instruction ("background beach kar")
- "Summarize my clipboard" · kuthlya pan app madhun **Share -> JARVIS** (text kinva photo)

**Bolnyacha anubhav**
- **Conversation mode**: uttar nantar JARVIS swata ekto, parat "Hello Jarvis" mhanaych nahi
- To bolat astana "Jarvis" mhantla ki thambto
- Settings -> Natural voice: ChatGPT sarkhi human voice (online, credit lagto)
- Battery 20/10/5% var swata sangto · Settings: new message aloud, headset button

**Convenience**
- Home-screen **widget** ("Talk to JARVIS") · Quick Settings **tile** · App lock (fingerprint/PIN)

## Update kasa karaycha
VS Code madhe junya files var he sagle files paste kara -> Commit -> Sync -> GitHub Actions madhun APK.

## Important
- Ha code compile karun pahilela nahi (Android SDK ithe nahi). Non-UI files real Android API sobat tapaslya, UI files fakt syntax var. Build error aala tar tyacha text paatva.
- Image/video/edit/natural voice/vision Pollinations key (`sk_…`) vaprtat. Credit sampla tar error dakhavto.
- Notification access, Phone control, DND, brightness sathi Settings madhe special permission dyavi lagte. Switch grey asel: App info -> ⋮ -> Allow restricted settings.
- WhatsApp var typing sathi junach "WhatsApp Helper" accessibility; baki phone control sathi navin "JARVIS Phone Control" (te kahi vachat nahi).
