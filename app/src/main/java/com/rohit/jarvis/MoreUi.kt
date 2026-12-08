@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.rohit.jarvis

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Cyan = Color(0xFF35F2FF)
private val Green = Color(0xFF3DFF9A)
private val Amber = Color(0xFFFFB74D)
private val Panel = Color(0xFF0C1423)
private val Line = Color(0xFF1B2740)
private val Muted = Color(0xFF7C8AA5)

private fun safe(ctx: Context, i: Intent) {
    try { ctx.startActivity(i) } catch (_: Exception) {
        try { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) } catch (_: Exception) {}
    }
}

@Composable
private fun Box2(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Cyan, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PermLine(title: String, ok: Boolean, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "✗", color = if (ok) Green else Amber, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        Text(title, modifier = Modifier.weight(1f), fontSize = 14.sp)
        if (!ok) Button(onClick = onClick, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) { Text(action, fontSize = 12.sp) }
    }
}

// ================================================================== PLAN

@Composable
internal fun PlanScreen(act: MainActivity) {
    var sub by remember { mutableIntStateOf(0) }
    val labels = listOf("⏰ " + tr("remind"), "📝 " + tr("notes"), "🛒 " + tr("lists"), "💰 " + tr("expenses"))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.forEachIndexed { i, l -> FilterChip(selected = sub == i, onClick = { sub = i }, label = { Text(l, fontSize = 12.sp) }) }
        }
        Box(Modifier.weight(1f)) {
            when (sub) {
                0 -> RemindScreen()
                1 -> NotesScreen()
                2 -> ListsScreen()
                else -> ExpensesScreen()
            }
        }
    }
}

@Composable
private fun RemindScreen() {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf(Reminders.all(ctx).filter { it.task != Briefing.TASK }) }
    var showAdd by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { list = Reminders.all(ctx).filter { it.task != Briefing.TASK }; delay(4000) } }
    val fmt = remember { SimpleDateFormat("EEE d MMM · h:mm a", Locale.ENGLISH) }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("rem_note"), color = Muted, fontSize = 13.sp)
        Button(onClick = { showAdd = true }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text("＋  " + tr("add_rem"), fontWeight = FontWeight.SemiBold)
        }
        if (list.isEmpty()) Text(tr("no_rem"), color = Muted, fontSize = 14.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list) { r ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("⏰", fontSize = 22.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.task, fontWeight = FontWeight.SemiBold)
                            val tag = when {
                                r.everyMin > 0 -> "  ·  ↻ every " + (if (r.everyMin % 60 == 0) "${r.everyMin / 60}h" else "${r.everyMin}m")
                                r.daily -> "  ·  ⟳ daily"
                                else -> ""
                            }
                            Text(fmt.format(Date(r.timeMillis)) + tag, color = Cyan, fontSize = 12.sp)
                        }
                        TextButton(onClick = { Reminders.remove(ctx, r.id); list = Reminders.all(ctx).filter { it.task != Briefing.TASK } }) { Text("✕", color = Muted) }
                    }
                }
            }
        }
    }

    if (showAdd) {
        val now = Calendar.getInstance()
        val ts = rememberTimePickerState(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false)
        var task by remember { mutableStateOf("") }
        var tomorrow by remember { mutableStateOf(false) }
        var daily by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(tr("add_rem")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(task, { task = it }, label = { Text(tr("task_q")) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    Text(tr("time"), color = Muted, fontSize = 12.sp)
                    TimePicker(state = ts)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !tomorrow, onClick = { tomorrow = false }, label = { Text(tr("today")) })
                        FilterChip(selected = tomorrow, onClick = { tomorrow = true }, label = { Text(tr("tomorrow")) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = daily, onCheckedChange = { daily = it })
                        Text(tr("daily"))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (task.isNotBlank()) {
                        Reminders.add(ctx, task, Reminders.nextAt(ts.hour, ts.minute, tomorrow), daily)
                        list = Reminders.all(ctx).filter { it.task != Briefing.TASK }; showAdd = false
                    }
                }) { Text(tr("save")) }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text(tr("cancel")) } },
        )
    }
}

@Composable
private fun NotesScreen() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val notes = remember(tick) { Store.notes(ctx) }
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Note…", color = Muted) },
                singleLine = true, shape = RoundedCornerShape(24.dp))
            Spacer(Modifier.width(8.dp))
            Button(onClick = { if (input.isNotBlank()) { Store.addNote(ctx, input); input = ""; tick++ } }, shape = RoundedCornerShape(50)) { Text("＋") }
        }
        if (notes.isEmpty()) Text("Say “Note: buy milk”.", color = Muted, fontSize = 13.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(notes) { n ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(n.text, fontSize = 15.sp)
                            Text(Store.fmt(n.time), color = Muted, fontSize = 11.sp)
                        }
                        TextButton(onClick = { Store.deleteNote(ctx, n.id); tick++ }) { Text("✕", color = Muted) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListsScreen() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val lists = remember(tick) { Store.lists(ctx) }
    var current by remember { mutableStateOf("shopping") }
    var input by remember { mutableStateOf("") }
    val names = (listOf("shopping", "todo") + lists.keys).distinct()
    val items = lists[current].orEmpty()
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEach { n -> FilterChip(selected = current == n, onClick = { current = n }, label = { Text(n) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Add to $current…", color = Muted) },
                singleLine = true, shape = RoundedCornerShape(24.dp))
            Spacer(Modifier.width(8.dp))
            Button(onClick = { if (input.isNotBlank()) { Store.addToList(ctx, current, input); input = ""; tick++ } }, shape = RoundedCornerShape(50)) { Text("＋") }
        }
        if (items.isEmpty()) Text("Say “Add milk to my shopping list”.", color = Muted, fontSize = 13.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(items) { i, it ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), verticalAlignment = Alignment.CenterVertically) {
                    Text("•  $it", modifier = Modifier.weight(1f), fontSize = 15.sp)
                    TextButton(onClick = { Store.removeIndex(ctx, current, i); tick++ }) { Text("✓", color = Green) }
                }
            }
        }
        if (items.isNotEmpty()) OutlinedButton(onClick = { Store.clearList(ctx, current); tick++ }, shape = RoundedCornerShape(12.dp)) { Text("Clear $current") }
    }
}

@Composable
private fun ExpensesScreen() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val all = remember(tick) { Store.expenses(ctx) }
    val today = remember(tick) { Store.spent(ctx, false) }
    val month = remember(tick) { Store.spent(ctx, true) }
    var amount by remember { mutableStateOf("") }
    var what by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Today", color = Muted, fontSize = 12.sp); Text("₹" + Store.money(today), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Cyan) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("This month", color = Muted, fontSize = 12.sp); Text("₹" + Store.money(month), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Cyan) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.width(110.dp), placeholder = { Text("₹", color = Muted) },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(24.dp))
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(what, { what = it }, Modifier.weight(1f), placeholder = { Text("for…", color = Muted) }, singleLine = true, shape = RoundedCornerShape(24.dp))
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val a = amount.toDoubleOrNull()
                if (a != null && a > 0) { Store.addExpense(ctx, a, what); amount = ""; what = ""; tick++ }
            }, shape = RoundedCornerShape(50)) { Text("＋") }
        }
        if (all.isEmpty()) Text("Say “I spent 200 on lunch”, or “How much did I spend this month?”", color = Muted, fontSize = 13.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(all) { e ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(e.what, fontSize = 15.sp); Text(Store.fmt(e.time), color = Muted, fontSize = 11.sp) }
                        Text("₹" + Store.money(e.amount), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { Store.deleteExpense(ctx, e.id); tick++ }) { Text("✕", color = Muted) }
                    }
                }
            }
        }
    }
}

// ================================================================= STUDIO

@Composable
internal fun StudioScreen(act: MainActivity) {
    val ctx = LocalContext.current
    val s by Studio.state.collectAsState()
    val v by Vision.state.collectAsState()
    val prefs = remember { Prefs(ctx) }
    var kind by remember { mutableStateOf("image") }
    var prompt by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<File?>(null) }
    var saved by remember { mutableStateOf(false) }
    var camTarget by remember { mutableStateOf<File?>(null) }

    val takePic = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = camTarget
        if (ok && f != null) { photo = f; if (kind == "look") Vision.look(ctx, f, prompt, true) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val f = File(ctx.cacheDir, "pick_${System.currentTimeMillis()}.jpg")
            try {
                ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                photo = f
                if (kind == "look") Vision.look(ctx, f, prompt, true)
            } catch (_: Exception) {}
        }
    }
    fun openCamera() {
        val f = File(ctx.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
        camTarget = f
        try { takePic.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)) } catch (_: Exception) {}
    }

    // voice command ("create an image of …", "what is this?") arrives here
    val req = act.studioRequest.value
    LaunchedEffect(req) {
        if (req is StudioReq) {
            act.studioRequest.value = null
            prompt = req.prompt
            if (req.kind == "vision") { kind = "look"; if (req.go) openCamera() }
            else { kind = req.kind; if (req.go) Studio.generate(ctx, req.prompt, req.kind) }
        }
    }
    // a photo shared to JARVIS from the gallery / any app
    val shared = act.sharedImage.value
    LaunchedEffect(shared) {
        if (shared != null) { act.sharedImage.value = null; kind = "look"; photo = shared; Vision.look(ctx, shared, "", true) }
    }
    LaunchedEffect(s.file) { saved = false }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("studio"), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(tr("studio_sub"), color = Muted, fontSize = 13.sp)

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = kind == "image", onClick = { kind = "image" }, label = { Text("🖼  " + tr("image")) })
            FilterChip(selected = kind == "video", onClick = { kind = "video" }, label = { Text("🎬  " + tr("video")) })
            FilterChip(selected = kind == "look", onClick = { kind = "look" }, label = { Text("👁  " + tr("look")) })
            FilterChip(selected = kind == "edit", onClick = { kind = "edit" }, label = { Text("✎  " + tr("edit")) })
        }

        if (kind == "look" || kind == "edit") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { openCamera() }, shape = RoundedCornerShape(14.dp)) { Text("📷  " + tr("camera")) }
                OutlinedButton(onClick = { pick.launch("image/*") }, shape = RoundedCornerShape(14.dp)) { Text("🖼  " + tr("gallery")) }
            }
            val bmp = remember(photo) { photo?.let { f -> BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() } }
            if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit)
        }

        OutlinedTextField(
            value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(), minLines = if (kind == "look") 1 else 3,
            placeholder = { Text(if (kind == "look") tr("ask_photo") else tr("prompt_hint"), color = Muted) }, shape = RoundedCornerShape(18.dp),
        )
        if (kind == "image" || kind == "video") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("photorealistic" to "Photo", "anime style" to "Anime", "3D render" to "3D", "cinematic lighting" to "Cinematic").forEach { (add, label) ->
                    AssistChip(onClick = { prompt = (prompt.trim() + ", " + add).trimStart(',', ' ') }, label = { Text(label, fontSize = 12.sp) })
                }
            }
        }

        val canGo = when (kind) {
            "look" -> photo != null && !v.busy
            "edit" -> photo != null && prompt.isNotBlank() && !s.busy
            else -> prompt.isNotBlank() && !s.busy
        }
        val busy = if (kind == "look") v.busy else s.busy
        Button(
            onClick = {
                val f = photo
                when (kind) {
                    "look" -> if (f != null) Vision.look(ctx, f, prompt, true)
                    "edit" -> if (f != null) Studio.edit(ctx, f, prompt.trim())
                    else -> Studio.generate(ctx, prompt.trim(), kind)
                }
            },
            enabled = canGo, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.Black)
                Spacer(Modifier.width(10.dp)); Text(tr("creating"))
            } else Text(if (kind == "look") "👁  " + tr("look") else "✨  " + tr("generate"), fontWeight = FontWeight.SemiBold)
        }
        if (s.busy && kind == "video") Text(tr("video_wait"), color = Amber, fontSize = 12.sp)
        if (prefs.llmKey.isBlank()) Text("AI key: Settings madhe paste kara.", color = Amber, fontSize = 12.sp)

        // ---- what JARVIS saw
        if (kind == "look") {
            if (v.error.isNotBlank()) Text("⚠ " + v.error, color = Color(0xFFFF8A80), fontSize = 12.sp)
            if (v.text.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(v.text, fontSize = 15.sp)
                        OutlinedButton(onClick = { JarvisService.say(ctx, v.text) }, shape = RoundedCornerShape(12.dp)) { Text("🔊  " + tr("read_aloud")) }
                    }
                }
            }
        }

        // ---- generated image / video / edited photo
        if (kind != "look") {
            if (s.error.isNotBlank()) Text("⚠ " + s.error, color = Color(0xFFFF8A80), fontSize = 12.sp)
            val f = s.file
            if (f != null) {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Line), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!s.video) {
                            val bmp = remember(f) { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }
                            if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit)
                        } else {
                            key(f) {
                                AndroidView(
                                    factory = { c ->
                                        VideoView(c).apply {
                                            setMediaController(MediaController(c).also { it.setAnchorView(this) })
                                            setVideoURI(Uri.fromFile(f))
                                            setOnPreparedListener { mp -> mp.isLooping = true; start() }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp)),
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("made_with") + " " + s.model, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Button(onClick = { saved = Media.saveToGallery(ctx, f, s.video) }, shape = RoundedCornerShape(12.dp)) {
                                Text(if (saved) tr("saved") else tr("save_gallery"), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ================================================================== CHAT

@Composable
internal fun PersonaChips() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var cur by remember { mutableStateOf(prefs.persona) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Personas.all.forEach { (id, label) ->
            FilterChip(selected = cur == id, onClick = { cur = id; prefs.persona = id }, label = { Text(label, fontSize = 12.sp) })
        }
    }
}

// ============================================================ MORE SETTINGS

@Composable
internal fun ExtraSettings(ps: Perms, requestAll: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var conversation by remember { mutableStateOf(prefs.conversation) }
    var annCalls by remember { mutableStateOf(prefs.announceCalls) }
    var annMsgs by remember { mutableStateOf(prefs.announceMsgs) }
    var headset by remember { mutableStateOf(prefs.headset) }
    var lock by remember { mutableStateOf(prefs.appLock) }
    var neural by remember { mutableStateOf(prefs.neuralVoice) }
    var city by remember { mutableStateOf(prefs.city) }
    var briefTime by remember { mutableStateOf(Briefing.dailyTime(ctx)) }
    var showTime by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box2(tr("more_perm")) {
            PermLine("Calendar · SMS · Call announce", ps.calendar && ps.sms && ps.phone, tr("allow")) { requestAll() }
            PermLine("Notification access (read & reply)", ps.notifAccess, tr("enable")) { safe(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            PermLine("Phone control (lock, screenshot, home)", ps.control, tr("enable")) { safe(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            PermLine("Do Not Disturb / silent mode", ps.dnd, tr("allow")) { safe(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            PermLine("Change brightness", ps.write, tr("allow")) { safe(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
            Text("Greyed-out switch? App info → ⋮ → “Allow restricted settings”.", color = Muted, fontSize = 11.sp)
        }

        Box2(tr("persona")) {
            PersonaChips()
            SwitchRow(tr("convo"), conversation) { conversation = it; prefs.conversation = it }
            SwitchRow(tr("ann_calls"), annCalls) { annCalls = it; prefs.announceCalls = it }
            SwitchRow(tr("ann_msgs"), annMsgs) { annMsgs = it; prefs.announceMsgs = it }
            SwitchRow(tr("headset"), headset) { headset = it; prefs.headset = it }
            Text("Call / headset changes: tap “Save & restart” below.", color = Muted, fontSize = 11.sp)
        }

        Box2(tr("neural")) {
            Text("✨ = expressive voices (Gemini key) that really act the emotion. Others = Pollinations key. They use your quota/credit and fall back to the phone voice if the limit is reached.", color = Muted, fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = neural.isEmpty(), onClick = { neural = ""; prefs.neuralVoice = ""; JarvisService.refresh(ctx) }, label = { Text("Off") })
                NeuralVoice.geminiVoices.forEach { g ->
                    val id = "gemini:$g"
                    FilterChip(selected = neural == id, onClick = {
                        neural = id; prefs.neuralVoice = id; JarvisService.refresh(ctx)
                        JarvisService.say(ctx, "Hi Rohit! This is my expressive voice. How do I sound?")
                    }, label = { Text("✨ $g") })
                }
                NeuralVoice.voices.forEach { n ->
                    FilterChip(selected = neural == n, onClick = {
                        neural = n; prefs.neuralVoice = n; JarvisService.refresh(ctx)
                        JarvisService.say(ctx, "Hi Rohit! This is my natural voice. How do I sound?")
                    }, label = { Text(n) })
                }
            }
        }

        Box2(tr("briefing")) {
            OutlinedTextField(city, { city = it; prefs.city = it }, label = { Text(tr("city")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val bt = briefTime
            Text(if (bt == null) "Daily briefing: Off" else "Daily briefing at %02d:%02d".format(bt.first, bt.second), fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showTime = true }, shape = RoundedCornerShape(12.dp)) { Text("Set time") }
                if (bt != null) OutlinedButton(onClick = { Briefing.clearDaily(ctx); briefTime = null }, shape = RoundedCornerShape(12.dp)) { Text("Turn off") }
                OutlinedButton(onClick = { JarvisService.say(ctx, "One moment…"); Thread { JarvisService.say(ctx, try { Briefing.build(ctx) } catch (_: Exception) { "Sorry, no briefing right now." }) }.start() },
                    shape = RoundedCornerShape(12.dp)) { Text("Test now") }
            }
        }

        Box2("🤖 Home-screen buddy") {
            var bOn by remember { mutableStateOf(prefs.buddyOn) }
            var bSize by remember { mutableIntStateOf(prefs.buddySize) }
            var bFloor by remember { mutableIntStateOf(prefs.buddyFloor) }
            Text("A little 3D robot that lives only on your HOME screen. It disappears when you open any other app. " +
                "It walks, climbs, dances, knocks on the glass like a man trapped inside your phone, and you can grab it, drag it and throw it.",
                color = Muted, fontSize = 12.sp)
            if (!ps.control) {
                Text("⚠ First turn on “JARVIS Phone Control” in Accessibility (see More permissions above). It is needed only to know when you are on the home screen.",
                    color = Amber, fontSize = 12.sp)
            }
            SwitchRow("Show the buddy on the home screen", bOn) { bOn = it; prefs.buddyOn = it; Buddy.settingsChanged() }
            Text("Size: $bSize%", fontSize = 13.sp)
            Slider(value = bSize.toFloat(), onValueChange = { bSize = it.toInt() },
                onValueChangeFinished = { prefs.buddySize = bSize; Buddy.settingsChanged() }, valueRange = 40f..220f)
            Text("Floor height (where he walks): $bFloor% of the screen", fontSize = 13.sp)
            Slider(value = bFloor.toFloat(), onValueChange = { bFloor = it.toInt() },
                onValueChangeFinished = { prefs.buddyFloor = bFloor; Buddy.settingsChanged() }, valueRange = 50f..97f)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Buddy.preview() }, shape = RoundedCornerShape(12.dp)) { Text("Show now") }
                OutlinedButton(onClick = { Buddy.startCalibration() }, shape = RoundedCornerShape(12.dp)) { Text("📍 Set icon spot") }
                OutlinedButton(onClick = { Buddy.bringHome() }, shape = RoundedCornerShape(12.dp)) { Text("Call buddy") }
            }
            var spot by remember { mutableStateOf(prefs.iconX > 0f) }
            LaunchedEffect(Unit) { while (true) { spot = prefs.iconX > 0f; delay(1500) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (spot) "📍 Icon spot: saved ✓" else "📍 Icon spot: not set", color = if (spot) Green else Amber, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (spot) TextButton(onClick = { Buddy.clearIconSpot(); spot = false }) { Text("Clear") }
            }
            Text("Set icon spot: tap it, go to the home screen, drag the robot onto the JARVIS icon and HOLD him still for 1 second (he says “Icon spot saved ✓”). " +
                "Then he will sometimes climb up that icon and sit on it. Tap him = he waves and listens. Hold him = he laughs.",
                color = Muted, fontSize = 11.sp)
        }

        Box2("Security") {
            SwitchRow(tr("app_lock"), lock) { lock = it; prefs.appLock = it }
        }
    }

    if (showTime) {
        val now = Calendar.getInstance()
        val ts = rememberTimePickerState(7, 30, false)
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text(tr("briefing")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state = ts) } },
            confirmButton = {
                TextButton(onClick = { Briefing.setDaily(ctx, ts.hour, ts.minute); briefTime = ts.hour to ts.minute; showTime = false }) { Text(tr("save")) }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text(tr("cancel")) } },
        )
    }
}
