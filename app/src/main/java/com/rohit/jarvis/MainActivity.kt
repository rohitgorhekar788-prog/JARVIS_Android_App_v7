package com.rohit.jarvis

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.Voice
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Cyan = Color(0xFF35F2FF)
private val Violet = Color(0xFFB57CFF)
private val Green = Color(0xFF3DFF9A)
private val Amber = Color(0xFFFFB74D)
private val Bg = Color(0xFF050912)
private val Panel = Color(0xFF0C1423)
private val Line = Color(0xFF1B2740)
private val Muted = Color(0xFF7C8AA5)

internal data class TabReq(val tab: Int, val nonce: Long)
internal data class StudioReq(val prompt: String, val kind: String, val go: Boolean)

class MainActivity : ComponentActivity() {
    val resumeTick = mutableIntStateOf(0)
    internal val tabRequest = mutableStateOf<Any?>(null)
    internal val studioRequest = mutableStateOf<Any?>(null)
    internal val quickListen = mutableStateOf(false)
    internal val shareAsk = mutableStateOf<String?>(null)
    internal val sharedImage = mutableStateOf<java.io.File?>(null)
    internal val clipboardAsk = mutableStateOf(false)
    internal val locked = mutableStateOf(false)
    private var stoppedAt = 0L
    private var firstStart = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        locked.value = Prefs(this).appLock
        handleIntent(intent)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Cyan, onPrimary = Color.Black, secondary = Violet,
                    background = Bg, onBackground = Color.White,
                    surface = Panel, onSurface = Color.White, surfaceVariant = Color(0xFF16213A),
                ),
            ) {
                if (locked.value) LockScreen(this) else JarvisApp(this)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // lock again if you were away for more than 30 seconds
        if (!firstStart && Prefs(this).appLock && System.currentTimeMillis() - stoppedAt > 30_000) locked.value = true
        firstStart = false
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val t = i.getIntExtra("tab", -1)
        if (t >= 0) tabRequest.value = TabReq(t, System.nanoTime())
        val p = i.getStringExtra("studio_prompt")
        if (p != null) studioRequest.value = StudioReq(p, i.getStringExtra("studio_kind") ?: "image", i.getBooleanExtra("studio_go", false))
        if (i.getBooleanExtra("quick_listen", false)) quickListen.value = true
        if (i.getBooleanExtra("clipboard", false)) clipboardAsk.value = true

        if (i.action == Intent.ACTION_SEND) {
            val type = i.type ?: ""
            if (type.startsWith("text/")) {
                val txt = i.getStringExtra(Intent.EXTRA_TEXT)
                if (!txt.isNullOrBlank()) shareAsk.value = "Explain or summarize this briefly:\n" + txt.take(4000)
            } else if (type.startsWith("image/")) {
                @Suppress("DEPRECATION")
                val uri = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) {
                    try {
                        val f = java.io.File(cacheDir, "shared_${System.currentTimeMillis()}.jpg")
                        contentResolver.openInputStream(uri)?.use { inp -> f.outputStream().use { out -> inp.copyTo(out) } }
                        sharedImage.value = f
                        tabRequest.value = TabReq(2, System.nanoTime())
                    } catch (_: Exception) {}
                }
            }
        }
        i.removeExtra("tab"); i.removeExtra("studio_prompt"); i.removeExtra("quick_listen"); i.removeExtra("clipboard")
    }

    /** Android only lets an app read the clipboard while it is in front, so we do it when the window gets focus. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && clipboardAsk.value) {
            clipboardAsk.value = false
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val txt = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
                if (txt.isBlank()) Bus.error.value = "Clipboard rikama ahe."
                else shareAsk.value = "Summarize this text in a few simple sentences:\n" + txt.take(4000)
            } catch (_: Exception) {}
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

@Composable
private fun LockScreen(act: MainActivity) {
    val name by Bus.name.collectAsState()
    LaunchedEffect(Unit) { AppLock.authenticate(act, { act.locked.value = false }, {}) }
    Column(Modifier.fillMaxSize().background(Bg), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("🔒", fontSize = 56.sp)
        Spacer(Modifier.height(10.dp))
        Text("$name is locked", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(16.dp))
        Button(onClick = { AppLock.authenticate(act, { act.locked.value = false }, {}) }, shape = RoundedCornerShape(50)) { Text("Unlock") }
    }
}

// ------------------------------------------------------------------ helpers

private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

private fun appDetails(ctx: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

private fun safeStart(ctx: Context, i: Intent) {
    try { ctx.startActivity(i) } catch (_: Exception) {
        try { ctx.startActivity(appDetails(ctx)) } catch (_: Exception) {}
    }
}

internal class Perms(
    val mic: Boolean, val notif: Boolean, val contacts: Boolean, val call: Boolean,
    val overlay: Boolean, val battery: Boolean, val a11y: Boolean,
    val sms: Boolean, val calendar: Boolean, val phone: Boolean,
    val notifAccess: Boolean, val control: Boolean, val dnd: Boolean, val write: Boolean,
)

internal fun readPerms(ctx: Context) = Perms(
    mic = granted(ctx, Manifest.permission.RECORD_AUDIO),
    notif = Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS),
    contacts = granted(ctx, Manifest.permission.READ_CONTACTS),
    call = granted(ctx, Manifest.permission.CALL_PHONE),
    overlay = Settings.canDrawOverlays(ctx),
    battery = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName),
    a11y = WaAccessibilityService.isEnabled(ctx),
    sms = granted(ctx, Manifest.permission.SEND_SMS) && granted(ctx, Manifest.permission.READ_SMS),
    calendar = granted(ctx, Manifest.permission.READ_CALENDAR),
    phone = granted(ctx, Manifest.permission.READ_PHONE_STATE),
    notifAccess = NotifStore.enabled(ctx),
    control = ControlService.isEnabled(ctx),
    dnd = (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).isNotificationPolicyAccessGranted,
    write = Settings.System.canWrite(ctx),
)

private fun allRuntimePerms(): Array<String> {
    val l = arrayListOf(
        Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.SEND_SMS,
        Manifest.permission.READ_SMS, Manifest.permission.READ_CALENDAR,
    )
    if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
    return l.toTypedArray()
}

// ---------------------------------------------------------------------- app

@Composable
fun JarvisApp(act: MainActivity) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var pendingText by remember { mutableStateOf<String?>(null) }
    var pendingStart by remember { mutableStateOf(false) }

    val tabReq = act.tabRequest.value
    LaunchedEffect(tabReq) {
        if (tabReq is TabReq) { tab = tabReq.tab; act.tabRequest.value = null }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        act.resumeTick.intValue++
        if (res[Manifest.permission.RECORD_AUDIO] == true) {
            val t = pendingText
            if (t != null) JarvisService.ask(ctx, t) else if (pendingStart) JarvisService.start(ctx)
        }
        pendingText = null; pendingStart = false
    }
    val requestAll: () -> Unit = { launcher.launch(allRuntimePerms()) }

    val runWithMic: (String?, Boolean) -> Unit = { text, startOnly ->
        if (granted(ctx, Manifest.permission.RECORD_AUDIO)) {
            if (text != null) JarvisService.ask(ctx, text) else if (startOnly) JarvisService.start(ctx) else JarvisService.listen(ctx)
            // first time: ask for the two settings that keep JARVIS alive (one at a time)
            val pf = Prefs(ctx)
            if (startOnly && !pf.askedSetup) {
                pf.askedSetup = true
                val p = readPerms(ctx)
                if (!p.overlay) safeStart(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                else if (!p.battery) safeStart(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            }
        } else { pendingText = text; pendingStart = startOnly; requestAll() }
    }

    // JARVIS was ON before (and was killed / the app was closed): switch it on again when you open the app
    LaunchedEffect(Unit) {
        if (Prefs(ctx).wantOn && Bus.state.value == JState.OFF && granted(ctx, Manifest.permission.RECORD_AUDIO)) {
            try { JarvisService.start(ctx) } catch (_: Throwable) {}
        }
    }

    // widget / quick tile / headset: "talk now"
    val quick = act.quickListen.value
    LaunchedEffect(quick) {
        if (quick) {
            act.quickListen.value = false
            runWithMic(null, false)
            if (granted(ctx, Manifest.permission.RECORD_AUDIO)) act.finish()
        }
    }
    // text shared to JARVIS, or "summarize my clipboard"
    val shareAsk = act.shareAsk.value
    LaunchedEffect(shareAsk) {
        if (shareAsk != null) { act.shareAsk.value = null; tab = 1; runWithMic(shareAsk, false) }
    }

    val labels = listOf("⌂" to tr("nav_home"), "✦" to tr("nav_chat"), "🎨" to tr("nav_studio"), "🗓" to tr("nav_plan"), "⚙" to tr("nav_settings"))
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                labels.forEachIndexed { i, (ic, label) ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Text(ic, fontSize = 18.sp) }, label = { Text(label, fontSize = 10.sp, maxLines = 1) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen(act, runWithMic, goSettings = { tab = 4 }, goTab = { tab = it })
                1 -> ChatScreen(runWithMic)
                2 -> StudioScreen(act)
                3 -> PlanScreen(act)
                else -> SettingsScreen(act, requestAll)
            }
        }
    }
}

// --------------------------------------------------------------------- home

@Composable
private fun HomeScreen(act: MainActivity, runWithMic: (String?, Boolean) -> Unit, goSettings: () -> Unit, goTab: (Int) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val state by Bus.state.collectAsState()
    val mood by Bus.mood.collectAsState()
    val partial by Bus.partial.collectAsState()
    val error by Bus.error.collectAsState()
    val voiceModel by Bus.voiceModel.collectAsState()
    val log by Bus.log.collectAsState()
    val name by Bus.name.collectAsState()
    val tick = act.resumeTick.intValue
    val ps = remember(tick) { readPerms(ctx) }
    var input by remember { mutableStateOf("") }
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(15_000) } }

    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = tr(when (hour) { in 5..11 -> "g_morning"; in 12..16 -> "g_afternoon"; in 17..20 -> "g_evening"; else -> "g_night" })
    val statusLabel = tr(when (state) {
        JState.OFF -> "st_off"; JState.IDLE -> "st_idle"; JState.LISTENING -> "st_listen"
        JState.THINKING -> "st_think"; JState.SPEAKING -> "st_speak"
    })
    val statusColor = when (state) {
        JState.OFF -> Muted; JState.LISTENING -> Green; JState.THINKING -> Violet; else -> Cyan
    }

    val missing = buildList {
        if (!ps.mic) add("Microphone")
        if (!ps.overlay) add("Island")
        if (!ps.battery) add("Background")
        if (prefs.llmKey.isBlank()) add("AI key")
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$name AI", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("  ›  Command center", color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF0F2A3A)).border(1.dp, Cyan.copy(alpha = .5f), CircleShape),
                contentAlignment = Alignment.Center) { Text("RG", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(14.dp))

        if (missing.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1708)),
                border = BorderStroke(1.dp, Amber.copy(alpha = .5f)), shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("setup_left"), color = Amber, fontWeight = FontWeight.SemiBold)
                        Text(missing.joinToString(" · "), color = Color(0xFFE9D3A8), fontSize = 12.sp)
                    }
                    Button(onClick = goSettings, shape = RoundedCornerShape(50)) { Text(tr("fix")) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Text(tr("eyebrow"), color = Green, fontSize = 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Row { Text(greet, fontSize = 32.sp, fontWeight = FontWeight.Bold); Text(".", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Cyan) }
                Text(tr("assist"), color = Muted, fontSize = 14.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(SimpleDateFormat("EEE, MMM d", Locale.ENGLISH).format(now), color = Muted, fontSize = 11.sp)
                Text(SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(now), fontFamily = FontFamily.Monospace, fontSize = 18.sp)
            }
        }
        Spacer(Modifier.height(16.dp))

        Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line),
            shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("core"), color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    Box(Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, statusColor.copy(alpha = .6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text("● $statusLabel", color = statusColor, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
                Avatar(state, mood, 250.dp)
                Text(
                    when {
                        state == JState.LISTENING && partial.isNotBlank() -> "“$partial”"
                        state == JState.OFF -> tr("tap_activate")
                        else -> tr("always")
                    },
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (voiceModel.isNotBlank()) Text(voiceModel, color = Amber, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                else if (state != JState.OFF) Text(tr("say_hello"), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF8A80), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state == JState.OFF) {
                        Button(onClick = { runWithMic(null, true) }, shape = RoundedCornerShape(14.dp)) {
                            Text("⏻  " + tr("activate"), fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(onClick = { runWithMic(null, false) }, shape = RoundedCornerShape(14.dp)) {
                            Text("🎙  " + tr("talk"), fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(onClick = { JarvisService.stop(ctx) }, shape = RoundedCornerShape(14.dp)) { Text(tr("stop")) }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        ChatInput(input, { input = it }, tr("ask_hint")) {
            val t = input.trim(); if (t.isNotEmpty()) { input = ""; runWithMic(t, false) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = { runWithMic("good morning", false) }, label = { Text("☀  " + tr("briefing"), fontSize = 12.sp) })
            AssistChip(onClick = { runWithMic("what is this", false) }, label = { Text("👁  " + tr("look"), fontSize = 12.sp) })
            AssistChip(onClick = { runWithMic("summarize my clipboard", false) }, label = { Text("📋  Clipboard", fontSize = 12.sp) })
            AssistChip(onClick = { runWithMic("who messaged me", false) }, label = { Text("💬  " + tr("nav_chat"), fontSize = 12.sp) })
        }
        Spacer(Modifier.height(10.dp))

        val battery = (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line),
            shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("device"), color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                StatusLine(tr("battery"), "$battery%", Cyan)
                StatusLine(tr("ai_engine"), if (prefs.llmKey.isBlank()) "—" else "${prefs.provider} ✓", if (prefs.llmKey.isBlank()) Amber else Green)
                StatusLine(tr("wake_word"), if (voiceModel.isNotBlank()) "…" else if (WakeWord.ready(ctx)) "✓ offline" else "—", if (WakeWord.ready(ctx)) Green else Amber)
                StatusLine(tr("island"), if (ps.overlay) "✓" else "—", if (ps.overlay) Green else Amber)
            }
        }
        Spacer(Modifier.height(18.dp))

        Text(tr("what_do"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        val cards = listOf(
            Triple("📞", tr("c_call"), tr("c_call_s")) to "Call ",
            Triple("💬", tr("c_wa"), tr("c_wa_s")) to "Send a WhatsApp message to ",
            Triple("📱", tr("c_app"), tr("c_app_s")) to "Open ",
            Triple("⏰", tr("c_rem"), tr("c_rem_s")) to "Remind me at 5 pm to ",
            Triple("🖼", tr("c_img"), tr("c_img_s")) to "Create an image of ",
            Triple("🎬", tr("c_vid"), tr("c_vid_s")) to "Create a video of ",
        )
        cards.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (t, prefill) ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f).clickable { input = prefill }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(t.first, fontSize = 22.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(t.second, fontWeight = FontWeight.SemiBold)
                            Text(t.third, color = Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        val recent = log.filter { it.fromUser }.takeLast(3).reversed()
        if (recent.isNotEmpty()) {
            Text(tr("recent"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            recent.forEach { Text("💬  ${it.text}", color = Muted, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(vertical = 6.dp)) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StatusLine(k: String, v: String, c: Color) {
    Row(Modifier.fillMaxWidth()) {
        Text(k, color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(v, color = c, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChatInput(value: String, onChange: (String) -> Unit, hint: String, onSend: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value, onValueChange = onChange, modifier = Modifier.weight(1f),
            placeholder = { Text(hint, color = Muted, fontSize = 13.sp) },
            singleLine = true, shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
        )
        Spacer(Modifier.width(8.dp))
        Button(onClick = onSend, shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)) { Text("➤") }
    }
}

// --------------------------------------------------------------------- chat

@Composable
private fun ChatScreen(runWithMic: (String?, Boolean) -> Unit) {
    val state by Bus.state.collectAsState()
    val mood by Bus.mood.collectAsState()
    val log by Bus.log.collectAsState()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(log.size, log.lastOrNull()?.text) { if (log.isNotEmpty()) listState.animateScrollToItem(log.size - 1) }
    val examples = listOf(
        "Call Rahul", "Send a WhatsApp message to Rahul saying I will be late", "Remind me at 6 pm to drink water",
        "Remind me in 10 minutes to check the oven", "Create an image of a robot painting a sunset", "Create a video of waves on a beach",
        "Set an alarm for 6:30 am", "Open Instagram", "Navigate to Pune station", "Turn on flashlight",
    )

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(state, mood, 110.dp)
        PersonaChips()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (log.isEmpty()) {
                item { Text(tr("chat_empty"), color = Muted, modifier = Modifier.padding(vertical = 8.dp)) }
                items(examples) { ex ->
                    Text("“$ex”", color = Cyan, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth().clickable { runWithMic(ex, false) }.padding(vertical = 6.dp))
                }
            }
            items(log) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
                    Box(Modifier.widthIn(max = 310.dp).clip(RoundedCornerShape(18.dp))
                        .background(if (m.fromUser) Color(0xFF12324A) else Panel)
                        .border(1.dp, Line, RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Text(m.text.ifEmpty { "…" }, fontSize = 15.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        ChatInput(input, { input = it }, tr("type_hint")) {
            val t = input.trim(); if (t.isNotEmpty()) { input = ""; runWithMic(t, false) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ----------------------------------------------------------------- settings

@Composable
private fun SettingsScreen(act: MainActivity, requestAll: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val ps = remember(act.resumeTick.intValue) { readPerms(ctx) }
    val voiceModel by Bus.voiceModel.collectAsState()
    var llmKey by remember { mutableStateOf(prefs.llmKey) }
    var model by remember { mutableStateOf(prefs.model) }
    var baseUrl by remember { mutableStateOf(prefs.baseUrl) }
    var lang by remember { mutableStateOf(prefs.lang) }
    var uiLang by remember { mutableStateOf(prefs.uiLang) }
    var asstName by remember { mutableStateOf(prefs.assistantName) }
    var islandY by remember { mutableIntStateOf(prefs.islandY) }
    var islandW by remember { mutableIntStateOf(prefs.islandW) }
    var islandH by remember { mutableIntStateOf(prefs.islandH) }
    var islandText by remember { mutableStateOf(prefs.islandText) }
    var islandGap by remember { mutableIntStateOf(prefs.islandGap) }
    var pitch by remember { mutableFloatStateOf(prefs.pitch) }
    var rate by remember { mutableFloatStateOf(prefs.rate) }
    var voiceName by remember { mutableStateOf(prefs.voiceName) }
    var memory by remember { mutableStateOf(prefs.memory) }
    var advanced by remember { mutableStateOf(false) }
    var diag by remember { mutableStateOf("") }

    // phone voices
    var voices by remember { mutableStateOf<List<Voice>>(emptyList()) }
    val lab = remember {
        VoiceLab(ctx) { list ->
            Handler(Looper.getMainLooper()).post {
                voices = list.filter { it.locale.language in setOf("en", "hi", "mr") }
                    .sortedWith(compareBy({ it.locale.language }, { it.isNetworkConnectionRequired }, { it.name }))
            }
        }
    }
    DisposableEffect(Unit) { onDispose { lab.shutdown() } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(tr("settings"), fontSize = 26.sp, fontWeight = FontWeight.Bold)

        SectionCard(tr("permissions")) {
            PermRow("Microphone", ps.mic, tr("allow")) { requestAll() }
            PermRow("Contacts & phone calls", ps.contacts && ps.call, tr("allow")) { requestAll() }
            PermRow("Notifications (reminders)", ps.notif, tr("allow")) { requestAll() }
            PermRow("Island over other apps", ps.overlay, tr("enable")) {
                safeStart(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
            PermRow("Run in background", ps.battery, tr("allow")) {
                safeStart(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            }
            PermRow("WhatsApp auto-send (Accessibility)", ps.a11y, tr("enable")) {
                safeStart(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            HorizontalDivider(color = Line)
            Text("Switch grey ahe, “Restricted setting” mhantay, kinva dialog yet nahi?", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("1) “App info” daba  2) var kone che ⋮ daba  3) “Allow restricted settings”  4) parat ithe Enable daba. " +
                "Microphone/Contacts dialog nahi aala tar App info → Permissions madhe manually Allow kara.",
                color = Muted, fontSize = 12.sp)
            OutlinedButton(onClick = { safeStart(ctx, appDetails(ctx)) }, shape = RoundedCornerShape(12.dp)) { Text("App info") }
        }

        SectionCard(tr("asst_name")) {
            OutlinedTextField(asstName, {
                asstName = it
                if (it.isNotBlank()) { prefs.assistantName = it; Bus.name.value = it.trim() }
            }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(tr("name_note"), color = Muted, fontSize = 11.sp)
            Text(tr("ui_lang"), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("en" to "English", "hi" to "हिन्दी", "mr" to "मराठी").forEach { (code, label) ->
                    FilterChip(selected = uiLang == code, onClick = { uiLang = code; prefs.uiLang = code; Bus.uiLang.value = code }, label = { Text(label) })
                }
            }
        }

        SectionCard(tr("ai_key")) {
            OutlinedTextField(
                value = llmKey, onValueChange = { llmKey = it; prefs.llmKey = it }, label = { Text(tr("paste_key")) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
            )
            Text(
                when {
                    llmKey.isBlank() -> "Key nasel tar AI uttar / image / video nahi (phone commands kam kartil)."
                    prefs.provider == "Pollinations" -> "✓ Pollinations key (sk_…): chat + image + video."
                    prefs.provider == "Groq" -> "✓ Groq key (gsk_…): chat. Image/video sathi Pollinations key lagto."
                    prefs.provider == "Gemini" -> "✓ Gemini key (AIza…): chat. Image/video sathi Pollinations key lagto."
                    else -> "Custom key – Advanced madhe base URL ani model tak."
                },
                color = if (llmKey.isBlank()) Amber else Green, fontSize = 12.sp)
            Text("Key GitHub var / screenshot madhe share karu naka.", color = Muted, fontSize = 11.sp)
            Text(if (advanced) "▾ Advanced" else "▸ Advanced", color = Cyan, fontSize = 13.sp,
                modifier = Modifier.clickable { advanced = !advanced }.padding(vertical = 4.dp))
            if (advanced) {
                OutlinedTextField(model, { model = it; prefs.model = it }, label = { Text("Model (blank = auto)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(baseUrl, {
                    baseUrl = it
                    // only save something that is really a web address (a pasted key here used to crash the app)
                    if (it.isBlank() || it.trim().startsWith("http://") || it.trim().startsWith("https://")) prefs.baseUrl = it
                }, label = { Text("API base URL (blank = auto)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = baseUrl.isNotBlank() && !baseUrl.trim().startsWith("http"))
                if (baseUrl.isNotBlank() && !baseUrl.trim().startsWith("http"))
                    Text("Ithe key nako! He rikama sodha (kinva https://… address).", color = Color(0xFFFF8A80), fontSize = 12.sp)
            }
        }

        SectionCard(tr("voice")) {
            Text(tr("voice_lang"), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("en-IN" to "English", "hi-IN" to "हिन्दी", "mr-IN" to "मराठी").forEach { (code, label) ->
                    FilterChip(selected = lang == code, onClick = { lang = code; prefs.lang = code }, label = { Text(label) })
                }
            }
            Text("${tr("pitch")}: ${"%.2f".format(pitch)}", fontSize = 13.sp)
            Slider(value = pitch, onValueChange = { pitch = it }, onValueChangeFinished = { prefs.pitch = pitch; JarvisService.refresh(ctx) }, valueRange = 0.6f..1.5f)
            Text("${tr("speed")}: ${"%.2f".format(rate)}", fontSize = 13.sp)
            Slider(value = rate, onValueChange = { rate = it }, onValueChangeFinished = { prefs.rate = rate; JarvisService.refresh(ctx) }, valueRange = 0.6f..1.6f)
            Button(onClick = { lab.test("Hi Rohit! It's me. How do I sound today?", voiceName, pitch, rate) }, shape = RoundedCornerShape(12.dp)) {
                Text("🔊  " + tr("test_voice"))
            }
            Text("Voice list (phone chya voices; ☁ = internet lagto):", color = Muted, fontSize = 12.sp)
            val shown = listOf<Voice?>(null) + voices.take(24)
            shown.forEachIndexed { idx, v ->
                val id = v?.name ?: ""
                val label = if (v == null) "Auto (default)" else "Voice $idx · " + v.locale.displayName + " · " + v.name.takeLast(14) + if (v.isNetworkConnectionRequired) " ☁" else ""
                Row(Modifier.fillMaxWidth().clickable {
                    voiceName = id; prefs.voiceName = id; JarvisService.refresh(ctx)
                    lab.test("Hello! This is my new voice.", id, pitch, rate)
                }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (voiceName == id) "◉" else "○", color = if (voiceName == id) Cyan else Muted, modifier = Modifier.width(26.dp))
                    Text(label, fontSize = 13.sp)
                }
            }
            if (voices.isEmpty()) Text("Voices load hot ahet… nasel tar phone madhe “Speech Services by Google” install kara.", color = Muted, fontSize = 11.sp)
            Text("Wake word “Hello ${prefs.assistantName}”: " + if (voiceModel.isNotBlank()) voiceModel else if (WakeWord.ready(ctx)) "ready ✓ (offline)" else "model download hoil (40 MB, pahilyanda)",
                color = Muted, fontSize = 12.sp)
        }

        ExtraSettings(ps, requestAll)

        SectionCard(tr("island")) {
            Text("Width: $islandW%", fontSize = 13.sp)
            Slider(value = islandW.toFloat(), onValueChange = { islandW = it.toInt() },
                onValueChangeFinished = { prefs.islandW = islandW; JarvisService.refresh(ctx) }, valueRange = 40f..200f)
            Text("Height: $islandH%", fontSize = 13.sp)
            Slider(value = islandH.toFloat(), onValueChange = { islandH = it.toInt() },
                onValueChangeFinished = { prefs.islandH = islandH; JarvisService.refresh(ctx) }, valueRange = 50f..200f)
            Text("Middle gap (camera hole): $islandGap dp", fontSize = 13.sp)
            Slider(value = islandGap.toFloat(), onValueChange = { islandGap = it.toInt() },
                onValueChangeFinished = { prefs.islandGap = islandGap; JarvisService.refresh(ctx) }, valueRange = 0f..90f)
            Text("${tr("island_height")} (top): $islandY dp", fontSize = 13.sp)
            Slider(value = islandY.toFloat(), onValueChange = { islandY = it.toInt() },
                onValueChangeFinished = { prefs.islandY = islandY; JarvisService.refresh(ctx) }, valueRange = 0f..80f)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Show text inside the island (makes it wider)", fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(checked = islandText, onCheckedChange = { islandText = it; prefs.islandText = it; JarvisService.refresh(ctx) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    islandW = 100; islandH = 100; islandY = 10; islandText = false; islandGap = 30
                    prefs.islandW = 100; prefs.islandH = 100; prefs.islandY = 10; prefs.islandText = false; prefs.islandGap = 30
                    JarvisService.refresh(ctx)
                }, shape = RoundedCornerShape(12.dp)) { Text("Reset size") }
            }
            Text("Island dista tevha ch size badalto (JARVIS ON asel tar). Long-press: Talk, Chat, Studio, Remind, Torch, Settings, App, Off.", color = Muted, fontSize = 11.sp)
        }

        SectionCard(tr("memory")) {
            if (memory.isEmpty()) Text("—", color = Muted, fontSize = 13.sp)
            memory.forEach { Text("• $it", fontSize = 14.sp) }
            if (memory.isNotEmpty()) OutlinedButton(onClick = { prefs.memory = emptyList(); memory = emptyList() }) { Text("Clear") }
        }

        SectionCard(tr("diag")) {
            Text("App ka band hota? Ithe uttar disel (crash ki phone ne maarla).", color = Muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { diag = Diagnostics.report(ctx) }, shape = RoundedCornerShape(12.dp)) { Text("Check") }
                if (diag.isNotEmpty()) OutlinedButton(onClick = {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("jarvis", diag))
                }, shape = RoundedCornerShape(12.dp)) { Text(tr("copy")) }
            }
            if (diag.isNotEmpty()) Text(diag, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFCFD8E8))
            Text("Battery: Settings → Apps → JARVIS → Battery → “Unrestricted/No restriction” + Autostart ON. " +
                "Recent apps madhun JARVIS la lock (🔒) kara.", color = Muted, fontSize = 11.sp)
        }

        Button(
            onClick = {
                JarvisService.stop(ctx)
                Handler(Looper.getMainLooper()).postDelayed({
                    if (granted(ctx, Manifest.permission.RECORD_AUDIO)) JarvisService.start(ctx)
                }, 700)
            },
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(50),
        ) { Text(tr("restart")) }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Cyan, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun PermRow(title: String, ok: Boolean, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "✗", color = if (ok) Green else Amber, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        Text(title, modifier = Modifier.weight(1f), fontSize = 14.sp)
        if (!ok) Button(onClick = onClick, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) { Text(action, fontSize = 12.sp) }
    }
}
