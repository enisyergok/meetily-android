// Design (colors, note list, note page, recording dock) adapted from Prismical
// https://github.com/amicalhq/prismical - MIT License, see THIRD_PARTY_NOTICES.md
package com.meetily.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Prismical dark theme tokens
private object P {
    val bg = Color(0xFF121215); val popover = Color(0xFF1D1D20); val muted = Color(0xFF26262A)
    val raised = Color(0xFF34343A); val border = Color(0xFF29292C)
    val fg = Color(0xFFE3E4E6); val note = Color(0xFFD8D9DB); val dim = Color(0xFF868688)
    val accent = Color(0xFF969CFF); val rec = Color(0xFFFF6369)
}

private val TR = Locale("tr")

@Composable
private fun IconBtn(icon: ImageVector, label: String, tint: Color = P.dim, bg: Color = Color.Transparent, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Field(value: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = P.fg, fontSize = 14.sp),
        cursorBrush = SolidColor(P.accent), modifier = modifier,
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = P.dim, fontSize = 14.sp); inner() } })
}

private fun dayLabel(ts: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = ts }
    val now = Calendar.getInstance()
    fun same(a: Calendar) = a.get(Calendar.YEAR) == day.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
    if (same(now)) return "Bugün"
    now.add(Calendar.DAY_OF_YEAR, -1)
    if (same(now)) return "Dün"
    return SimpleDateFormat("d MMMM yyyy", TR).format(Date(ts))
}

private data class Event(val title: String, val start: Long)

private fun nextEvents(ctx: Context): List<Event> = runCatching {
    val now = System.currentTimeMillis()
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(uri, now); ContentUris.appendId(uri, now + 24L * 3600 * 1000)
    val out = mutableListOf<Event>()
    ctx.contentResolver.query(uri.build(), arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN), null, null, CalendarContract.Instances.BEGIN + " ASC")?.use {
        while (it.moveToNext() && out.size < 2) out.add(Event(it.getString(0) ?: "Toplantı", it.getLong(1)))
    }
    out
}.getOrDefault(emptyList())

@Composable
private fun Round(icon: ImageVector, label: String, size: Int = 64, tint: Color = P.fg, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(P.popover).border(1.dp, P.border, CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size((size * 2 / 5).dp))
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(72.dp).clip(RoundedCornerShape(28.dp)).background(if (selected) P.raised else Color.Transparent).clickable(onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = if (selected) P.fg else P.dim, modifier = Modifier.size(22.dp))
        Text(label, color = if (selected) P.fg else P.dim, fontSize = 11.sp)
    }
}

@Composable
private fun Pill(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(36.dp)).background(P.popover).border(1.dp, P.border, RoundedCornerShape(36.dp)).padding(5.dp), content = content)
}

@Composable
fun PrismHome(state: AppState) {
    val ctx = LocalContext.current
    val meetings = remember(state.processing, state.listVersion) { state.store.list() }
    var searching by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val events = remember(allowed) { if (allowed) nextEvents(ctx) else emptyList() }
    val shown = meetings.filter { q.isBlank() || it.title.contains(q, true) || it.transcript.contains(q, true) }
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = if (hour < 12) "Günaydın" else if (hour < 18) "İyi günler" else "İyi akşamlar"
    fun newNote(title: String? = null) {
        vibrate(ctx, 60); state.startRecording(ctx)
        val id = state.selectedId
        if (title != null && id != null) state.store.update(id) { it.title = title }
    }
    Box(Modifier.fillMaxSize().background(P.bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$greet, Enis", color = P.fg, fontSize = 24.sp, modifier = Modifier.weight(1f))
                Round(Icons.Default.People, "Kişiler", 44) { state.screen = "kisiler" }
                Spacer(Modifier.width(10.dp))
                Round(Icons.Default.Settings, "Ayarlar", 44) { state.screen = "settings" }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp, P.border, RoundedCornerShape(20.dp)).padding(14.dp)) {
                if (!allowed) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CalendarToday, null, tint = P.dim)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Takvimi bağla", color = P.fg, fontSize = 15.sp)
                        Text("Notlar toplantı adını alsın", color = P.dim, fontSize = 12.sp)
                    }
                    Text("Bağla", color = P.bg, fontSize = 13.sp, modifier = Modifier.clip(CircleShape).background(P.fg).clickable { ask.launch(Manifest.permission.READ_CALENDAR) }.padding(horizontal = 18.dp, vertical = 9.dp))
                } else if (events.isEmpty()) Text("Önümüzdeki 24 saatte toplantı yok.", color = P.dim, fontSize = 13.sp)
                else events.forEach { e ->
                    Row(Modifier.fillMaxWidth().clickable { newNote(e.title) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(SimpleDateFormat("HH:mm", TR).format(Date(e.start)), color = P.accent, fontSize = 13.sp)
                        Spacer(Modifier.width(12.dp))
                        Text(e.title, color = P.fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.Mic, "Kaydet", tint = P.dim, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (searching) Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.muted).padding(14.dp)) {
                Field(q, "Notlarda ara...", Modifier.weight(1f)) { q = it }
            }
            if (shown.isEmpty()) Column(Modifier.fillMaxSize().padding(bottom = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(88.dp).clip(CircleShape).background(P.popover), contentAlignment = Alignment.Center) { Icon(Icons.Default.Description, null, tint = P.dim, modifier = Modifier.size(36.dp)) }
                Text(if (q.isBlank()) "Henüz not yok" else "Sonuç bulunamadı", color = P.fg, fontSize = 22.sp, modifier = Modifier.padding(top = 20.dp, bottom = 20.dp))
                if (q.isBlank()) Text("+  Yeni not", color = P.bg, fontSize = 17.sp, modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(P.fg).clickable { newNote() }.padding(horizontal = 28.dp, vertical = 18.dp))
            } else LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp), contentPadding = PaddingValues(bottom = 110.dp)) {
                shown.groupBy { dayLabel(it.createdAt) }.forEach { (label, list) ->
                    item(key = label) { Text(label, color = P.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)) }
                    items(list, key = { it.id }) { m ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { state.chat.clear(); state.lastError = null; state.selectedId = m.id; state.screen = "detail" }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(P.popover), contentAlignment = Alignment.Center) { Text("📄", fontSize = 18.sp) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.title, color = P.fg, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(m.summary.ifBlank { m.transcript }.ifBlank { "Döküm yok" }, color = P.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(SimpleDateFormat("HH:mm", TR).format(Date(m.createdAt)), color = P.dim, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Pill {
                NavItem(Icons.Default.Home, "Ana sayfa", !searching) { searching = false; q = "" }
                NavItem(Icons.Default.Search, "Ara", searching) { searching = true }
                NavItem(Icons.Default.AutoAwesome, "Sor", false) { state.screen = "memory" }
            }
            Round(Icons.Default.Add, "Yeni not") { newNote() }
        }
    }
}

@Composable
fun PrismRecording(state: AppState) {
    val svc = state.service
    val rec = svc?.recordingState?.collectAsState()?.value ?: RecordingState.IDLE
    val elapsed = svc?.elapsedMillis?.collectAsState()?.value ?: 0L
    val levels = remember { mutableStateListOf<Float>() }
    var peak by remember { mutableStateOf(0.05f) }
    LaunchedEffect(svc) { svc?.amplitude?.collect { a -> peak = maxOf(peak * 0.995f, a, 0.01f); levels.add((a / peak).coerceIn(0f, 1f)); while (levels.size > 14) levels.removeAt(0) } }
    val m = state.selectedId?.let { state.store.get(it) }
    Column(Modifier.fillMaxSize().background(P.bg).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.AutoMirrored.Filled.ArrowBack, "Geri") { if (!state.processing) state.screen = "home" }
        }
        Spacer(Modifier.height(16.dp))
        Text(m?.title ?: "Yeni not", color = P.fg, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(if (state.processing) "Döküm ve özet hazırlanıyor..." else if (rec == RecordingState.PAUSED) "Kayıt duraklatıldı" else "Kaydediliyor. Döküm, kayıt bitince hazırlanır.", color = P.dim, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        Row(Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(16.dp)).background(P.popover).border(1.dp, P.border, RoundedCornerShape(16.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.processing) {
                Text("İşleniyor...", color = P.fg, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            } else {
                IconBtn(if (rec == RecordingState.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause, "Duraklat", P.fg) { state.pauseResume() }
                Row(Modifier.width(96.dp).height(28.dp), horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    levels.forEach { v -> Box(Modifier.width(3.dp).height((4 + v * 22).dp).clip(CircleShape).background(P.accent)) }
                }
                Text(fmtDur(elapsed), color = P.fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 10.dp))
                IconBtn(Icons.Default.Stop, "Bitir", P.rec, P.rec.copy(alpha = 0.14f)) { state.stopRecording() }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, color = P.fg, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

@Composable
private fun Body(text: String) { Text(text, color = P.note, fontSize = 15.sp, lineHeight = 23.sp) }

@Composable
fun PrismDetail(state: AppState) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val m = remember(state.selectedId, state.processing) { state.store.get(state.selectedId ?: -1) }
    if (m == null) { Box(Modifier.fillMaxSize().background(P.bg), contentAlignment = Alignment.Center) { Text("Not bulunamadı", color = P.dim) }; return }
    var tab by remember { mutableStateOf(0) }
    var q by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableStateOf(0f) }
    DisposableEffect(Unit) { onDispose { runCatching { player?.release() } } }
    LaunchedEffect(playing) { while (playing) { player?.let { pos = it.currentPosition.toFloat(); if (!it.isPlaying) playing = false }; delay(200) } }
    val text = listOf(m.summary, m.transcript).filter { it.isNotBlank() }.joinToString("\n\n")

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Notu sil") },
        text = { Text("\"${m.title}\" ve ses kaydı kalıcı olarak silinsin mi?") },
        confirmButton = { TextButton(onClick = { state.store.delete(m.id); state.listVersion++; state.screen = "home" }) { Text("Sil", color = P.rec) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Vazgeç") } })

    Column(Modifier.fillMaxSize().background(P.bg).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(P.popover), contentAlignment = Alignment.Center) { Text("📄", fontSize = 30.sp) }
            Spacer(Modifier.weight(1f))
            Box {
                Round(Icons.Default.MoreHoriz, "Menü", 44) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Claude'da aç") }, onClick = { menu = false; openInClaude(ctx, m) })
                    DropdownMenuItem(text = { Text("Zihin haritası") }, onClick = { menu = false; state.screen = "map" })
                    DropdownMenuItem(text = { Text("Kopyala") }, onClick = { menu = false; clipboard.setText(AnnotatedString(text)); state.toast = "Panoya kopyalandı" })
                    DropdownMenuItem(text = { Text("Paylaş") }, onClick = {
                        menu = false
                        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                        ctx.startActivity(Intent.createChooser(send, "Paylaş"))
                    })
                    DropdownMenuItem(text = { Text("Sil", color = P.rec) }, onClick = { menu = false; confirm = true })
                }
            }
        }
        Text(m.title, color = P.fg, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
        Text(dayLabel(m.createdAt) + " · " + fmtDur(m.durationMs), color = P.dim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (state.processing) Text(state.procStep + "...", color = P.accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        state.lastError?.let { err ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, P.rec, RoundedCornerShape(14.dp)).padding(12.dp)) {
                Text(err, color = P.fg, fontSize = 13.sp)
                Row {
                    TextButton(onClick = { state.process(m.id) }) { Text("Tekrar dene") }
                    TextButton(onClick = { state.screen = "settings" }) { Text("Ayarlar") }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp)) {
            when (tab) {
                0 -> {
                    if (m.summary.isBlank()) Body("Bu not için özet yok.") else { Heading("Özet"); Body(m.summary) }
                    if (m.topics().isNotEmpty()) { Heading("Konular"); m.topics().forEach { Body("•  $it") } }
                    if (m.decisions().isNotEmpty()) { Heading("Kararlar"); m.decisions().forEach { Body("•  $it") } }
                    if (m.actions().isNotEmpty()) {
                        Heading("Yapılacaklar")
                        m.actions().forEach { a ->
                            Body("☐  " + a.task)
                            Text(listOf(a.assignee, a.deadline, a.priority).filter { it.isNotBlank() }.joinToString(" · "), color = P.dim, fontSize = 12.sp, modifier = Modifier.padding(start = 24.dp, bottom = 6.dp))
                        }
                    }
                }
                1 -> {
                    Field(q, "Dökümde ara...", Modifier.fillMaxWidth().padding(vertical = 8.dp)) { q = it }
                    val lines = m.transcript.split(Regex("\n|(?<=\\.)\\s+")).filter { it.isNotBlank() && (q.isBlank() || it.contains(q, true)) }
                    if (m.transcript.isBlank()) Body("Döküm yok. Ayarlardan Groq anahtarı ekleyip yeni kayıt yapın.")
                    lines.forEach { Box(Modifier.padding(vertical = 4.dp)) { Body(it) } }
                }
                else -> {
                    if (state.chat.isEmpty()) Body("Bu toplantı hakkında soru sorun.")
                    state.chat.forEach { (mine, t) ->
                        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                            Text(t, color = P.fg, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(12.dp)).background(if (mine) P.muted else P.popover).padding(12.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (tab == 2) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(P.popover).border(1.dp, P.border, RoundedCornerShape(14.dp)).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(input, "Soru sorun...", Modifier.weight(1f)) { input = it }
                IconBtn(Icons.AutoMirrored.Filled.Send, "Gönder", P.accent) {
                    val question = input.trim()
                    if (question.isNotEmpty()) {
                        input = ""; state.chat.add(true to question)
                        state.scope.launch {
                            val r = withContext(Dispatchers.IO) { Api.ask(question, m.transcript, state.store.nvidiaModel()) }
                            state.chat.add(false to r.fold(onSuccess = { it }, onFailure = { "Hata: ${it.message}" }))
                        }
                    }
                }
            }
        }
        if (tab == 1) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(P.popover).border(1.dp, P.border, RoundedCornerShape(14.dp)).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Oynat", P.accent) {
                try {
                    val p = player ?: MediaPlayer().apply { setDataSource(m.audioPath); prepare() }.also { player = it }
                    if (playing) p.pause() else p.start()
                    playing = !playing
                } catch (e: Exception) { state.toast = "Ses oynatılamadı" }
            }
            val dur = m.durationMs.coerceAtLeast(1).toFloat()
            Slider(value = pos.coerceIn(0f, dur), onValueChange = { pos = it; player?.seekTo(it.toInt()) }, valueRange = 0f..dur, modifier = Modifier.weight(1f))
            Text(fmtDur(pos.toLong()), color = P.dim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp))
        }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Round(Icons.AutoMirrored.Filled.ArrowBack, "Geri", 56) { if (tab != 0) tab = 0 else state.screen = "home" }
            Pill {
                NavItem(Icons.Default.AutoFixHigh, "Özetle", false) { tab = 0; state.process(m.id) }
                NavItem(Icons.Default.AutoAwesome, "Sor", tab == 2) { tab = 2 }
                NavItem(Icons.Default.GraphicEq, "Döküm", tab == 1) { tab = 1 }
            }
            Round(Icons.Default.Mic, "Yeni kayıt", 56) { vibrate(ctx, 60); state.chat.clear(); state.startRecording(ctx) }
        }
    }
}

@Composable
fun PrismBack(state: AppState) {
    BackHandler(enabled = state.screen != "home" && !state.processing) {
        state.screen = if (state.screen == "map") "detail" else "home"
    }
}

private fun openInClaude(ctx: Context, m: Meeting) {
    val prompt = "Aşağıdaki toplantı dökümünü Türkçe özetle; kararları ve yapılacakları (kim, ne zaman) listele.\n\n" +
        "Toplantı: " + m.title + "\n\n" + m.transcript.ifBlank { m.summary }
    val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, prompt) }
    try { ctx.startActivity(Intent(send).setPackage("com.anthropic.claude")) }
    catch (e: ActivityNotFoundException) { ctx.startActivity(Intent.createChooser(send, "Claude ile paylaş")) }
}
