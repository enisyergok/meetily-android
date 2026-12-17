// Design (colors, note list, note page, recording dock) adapted from Prismical
// https://github.com/amicalhq/prismical - MIT License, see THIRD_PARTY_NOTICES.md
package com.meetily.android

import android.content.Intent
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

@Composable
fun PrismHome(state: AppState) {
    val ctx = LocalContext.current
    val meetings = remember(state.processing, state.listVersion) { state.store.list() }
    var q by remember { mutableStateOf("") }
    val shown = meetings.filter { q.isBlank() || it.title.contains(q, true) || it.transcript.contains(q, true) }
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = if (hour < 12) "Günaydın" else if (hour < 18) "İyi günler" else "İyi akşamlar"
    Box(Modifier.fillMaxSize().background(P.bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("👋 $greet", color = P.fg, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconBtn(Icons.Default.Psychology, "Hafıza") { state.screen = "memory" }
                IconBtn(Icons.Default.People, "Kişiler") { state.screen = "kisiler" }
                IconBtn(Icons.Default.Settings, "Ayarlar") { state.screen = "settings" }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(P.muted).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = P.dim, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Field(q, "Notlarda ara...", Modifier.weight(1f)) { q = it }
            }
            LazyColumn(Modifier.fillMaxSize().padding(top = 12.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
                if (shown.isEmpty()) item {
                    Text(if (q.isBlank()) "Henüz not yok. Kayda başlamak için mikrofona dokunun." else "Sonuç bulunamadı.",
                        color = P.dim, fontSize = 14.sp, modifier = Modifier.padding(top = 48.dp))
                }
                shown.groupBy { dayLabel(it.createdAt) }.forEach { (label, list) ->
                    item(key = label) { Text(label, color = P.dim, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)) }
                    items(list, key = { it.id }) { m ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { state.chat.clear(); state.selectedId = m.id; state.screen = "detail" }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("📝", fontSize = 16.sp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.title, color = P.fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(m.summary.ifBlank { m.transcript }.ifBlank { "Döküm yok" }, color = P.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(SimpleDateFormat("HH:mm", TR).format(Date(m.createdAt)), color = P.dim, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp).clip(RoundedCornerShape(14.dp)).background(P.popover).border(1.dp, P.border, RoundedCornerShape(14.dp))
            .clickable { vibrate(ctx, 60); state.startRecording(ctx) }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Mic, null, tint = P.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Yeni kayıt", color = P.fg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.AutoMirrored.Filled.ArrowBack, "Geri") { state.screen = "home" }
            Spacer(Modifier.weight(1f))
            IconBtn(Icons.Default.AccountTree, "Zihin haritası") { state.screen = "map" }
            IconBtn(Icons.Default.ContentCopy, "Kopyala") { clipboard.setText(AnnotatedString(text)); state.toast = "Panoya kopyalandı" }
            IconBtn(Icons.Default.Share, "Paylaş") {
                val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                ctx.startActivity(Intent.createChooser(i, "Paylaş"))
            }
            IconBtn(Icons.Default.Delete, "Sil") { confirm = true }
        }
        Text(m.title, color = P.fg, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
        Text(dayLabel(m.createdAt) + " · " + fmtDur(m.durationMs), color = P.dim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(10.dp)).background(P.muted).padding(3.dp)) {
            listOf("Not", "Döküm", "Sor").forEachIndexed { i, name ->
                Text(name, color = if (tab == i) P.fg else P.dim, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (tab == i) P.raised else Color.Transparent).clickable { tab = i }.padding(horizontal = 18.dp, vertical = 7.dp))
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
}

@Composable
fun PrismBack(state: AppState) {
    BackHandler(enabled = state.screen != "home" && !state.processing) {
        state.screen = if (state.screen == "map") "detail" else "home"
    }
}
