package com.tiagoventura.superbeatmaker.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiagoventura.superbeatmaker.*
import com.tiagoventura.superbeatmaker.net.Hit
import com.tiagoventura.superbeatmaker.net.Net
import com.tiagoventura.superbeatmaker.net.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(vm: Studio) {
    val keyboard = LocalSoftwareKeyboardController.current
    var library by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.importFile(u) }
    val back = { if (vm.folder != null && !library) vm.closeFolder() else { vm.stream.stop(); vm.screen = Screen.STUDIO } }
    BackHandler { back() }
    val go = { keyboard?.hide(); library = false; vm.search() }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.background(Ink.panel).padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.back, tr("Voltar", "Back")) { back() }
                OutlinedTextField(vm.query, { vm.query = it }, Modifier.weight(1f).semantics { contentDescription = tr("Texto a pesquisar", "Search text") }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(if (vm.source == Source.LINK) tr("Colar endereço", "Paste address") else tr("Música, artista ou vídeo", "Song, artist or video"), color = Ink.dim, maxLines = 1) },
                    trailingIcon = { if (vm.query.isNotEmpty()) IconBtn(Ic.close, tr("Limpar", "Clear"), tint = Ink.dim) { vm.query = "" } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go() }))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Ink.accent).clickable { go() }.semantics { contentDescription = tr("Iniciar pesquisa", "Start search") }, Alignment.Center) { Icon(Ic.search, null, tint = Ink.onAccent) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
                Source.entries.forEach { s -> Chip(s.label, !library && vm.source == s) { library = false; vm.pick(s) } }
                Chip(tr("Transferidos", "Downloaded") + if (vm.media.isEmpty()) "" else " ${vm.media.size}", library) { library = true }
                Chip(tr("Ficheiro do telemóvel", "File from phone")) { picker.launch(arrayOf("audio/*", "video/*")) }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Transferências que não estão visíveis na lista atual.
            val shown = if (library) emptySet() else vm.hits.map { it.key }.toSet()
            items(vm.downloads.values.filter { it.key !in shown }, key = { "d" + it.key }) { d -> Card { Column(Modifier.weight(1f)) { Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium); Progress(vm, d) } } }
            if (library) {
                if (vm.media.isEmpty()) item { Note(tr("O que transferires fica aqui, para poderes voltar a cortar.", "What you download stays here, ready to be cut again.")) }
                items(vm.media, key = { it.id }) { m ->
                    var sure by remember { mutableStateOf(false) }
                    Card({ vm.openTrim(m) }) {
                        Column(Modifier.weight(1f)) {
                            Text(m.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(listOf(m.author, clock(m.seconds.toInt()), "${m.bytes / 1_000_000} MB").filter { it.isNotBlank() }.joinToString("  ·  "), color = Ink.dim, fontSize = 13.sp)
                        }
                        if (sure) Chip(tr("Apagar?", "Delete?"), true) { vm.deleteMedia(m) } else IconBtn(Ic.delete, tr("Apagar", "Delete"), tint = Ink.dim) { sure = true }
                    }
                }
            } else {
                vm.folder?.let { f -> item { Text(f.title, fontWeight = FontWeight.Bold, fontSize = 17.sp) } }
                vm.searching?.let { s -> item { Row(Modifier.fillMaxWidth().padding(vertical = 28.dp), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp); Text(s, color = Ink.dim) } } }
                vm.searchError?.let { e -> item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Note(e); MainButton(tr("Tentar outra vez", "Try again"), solid = false) { val f = vm.folder; if (f != null) vm.openFolder(f) else go() } } } }
                if (vm.searching == null && vm.searchError == null && vm.hits.isEmpty()) item { Note(if (vm.searched) tr("Nada encontrado. Experimenta outras palavras ou outra fonte.", "Nothing found. Try other words or another source.") else vm.source.hint) }
                items(vm.hits, key = { it.key }) { h -> HitRow(vm, h) }
                if (vm.hits.isNotEmpty() && vm.folder == null) item { Note(vm.source.hint) }
            }
        }
        ListenBar(vm)
    }
}

@Composable private fun Note(t: String) = Text(t, Modifier.padding(8.dp), color = Ink.dim, fontSize = 14.sp)
@Composable private fun Card(click: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink.panel).then(if (click != null) Modifier.clickable(onClick = click) else Modifier).padding(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content)

@Composable private fun Progress(vm: Studio, d: Dl) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(d.status + if (d.progress > 0) "  ${(d.progress * 100).toInt()}%" else "", color = Ink.dim, fontSize = 13.sp)
            if (d.progress > 0) LinearProgressIndicator({ d.progress }, Modifier.fillMaxWidth().padding(top = 4.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        IconBtn(Ic.close, tr("Cancelar", "Cancel"), tint = Ink.dim) { vm.cancelDownload(d.key) }
    }
}

@Composable private fun HitRow(vm: Studio, h: Hit) {
    val d = vm.downloads[h.key]; val have = vm.media.any { it.key == h.key }; val on = vm.stream.hit?.key == h.key
    // Tocar no resultado ouve-o; só a seta transfere.
    Card({ if (h.folder != null) vm.openFolder(h) else vm.stream.play(h) }) {
        Box(Modifier.semantics(true) { if (h.folder == null) contentDescription = tr("Ouvir ${h.title}", "Listen to ${h.title}") }, Alignment.Center) {
            Thumb(h.thumb)
            if (h.folder == null) Box(Modifier.size(34.dp).clip(CircleShape).background(if (on) Ink.accent else Ink.bg.copy(alpha = .78f)), Alignment.Center) {
                if (on && vm.stream.status != null) CircularProgressIndicator(Modifier.size(20.dp), color = Ink.onAccent, strokeWidth = 2.5.dp)
                else Icon(if (on && vm.stream.playing) Ic.pause else Ic.play, null, Modifier.size(20.dp), tint = if (on) Ink.onAccent else Ink.text)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(h.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 19.sp)
            val err = vm.failed[h.key]
            if (d != null) Progress(vm, d)
            else if (err != null) Text(tr("Falhou: ", "Failed: ") + err, color = Color(0xFFFFD84D), fontSize = 13.sp, lineHeight = 17.sp)
            else Text(listOf(h.author, if (h.seconds > 0) clock(h.seconds) else "", h.license.orEmpty()).filter { it.isNotBlank() }.joinToString("  ·  "), color = Ink.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (d == null) { if (h.folder != null) IconBtn(Ic.folder, tr("Abrir", "Open"), tint = Ink.accent) { vm.openFolder(h) } else IconBtn(if (have) Ic.cut else Ic.download, if (have) tr("Cortar", "Cut") else tr("Transferir", "Download"), tint = Ink.accent) { vm.download(h) } }
    }
}

/** Leitor da escuta: barra de tempo com cursor para saltar, antes de decidir transferir. */
@Composable private fun ListenBar(vm: Studio) {
    val s = vm.stream; val h = s.hit ?: return
    var pos by remember(h.key) { mutableIntStateOf(0) }
    var drag by remember(h.key) { mutableStateOf<Float?>(null) }
    // Depois de saltar, o leitor demora a responder: mantém o cursor onde o dedo o deixou.
    var hold by remember(h.key) { mutableLongStateOf(0L) }
    LaunchedEffect(h.key, s.playing) { while (true) { if (System.currentTimeMillis() > hold && s.status == null) pos = s.position; if (!s.playing) break; delay(150) } }
    val shown = drag?.toInt() ?: pos; val open = s.status == null && s.error == null
    Column(Modifier.fillMaxWidth().background(Ink.raised).padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(Ink.accent).clickable { if (s.error != null) s.play(h) else s.toggle() }.semantics { contentDescription = if (s.playing) tr("Pausar escuta", "Pause listening") else tr("Continuar escuta", "Resume listening") }, Alignment.Center) {
                if (s.status != null) CircularProgressIndicator(Modifier.size(24.dp), color = Ink.onAccent, strokeWidth = 3.dp) else Icon(if (s.playing) Ic.pause else Ic.play, null, Modifier.size(26.dp), tint = Ink.onAccent)
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(h.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(s.error ?: s.status ?: h.author.ifBlank { tr("A ouvir sem transferir", "Listening without downloading") }, maxLines = if (s.error != null) 3 else 1, overflow = TextOverflow.Ellipsis, color = if (s.error != null) Color(0xFFFFD84D) else Ink.dim, fontSize = 13.sp, lineHeight = 17.sp)
            }
            if (h.key !in vm.downloads) IconBtn(if (vm.media.any { it.key == h.key }) Ic.cut else Ic.download, tr("Transferir o que estou a ouvir", "Download what I am hearing"), tint = Ink.accent) { vm.download(h) }
            IconBtn(Ic.close, tr("Fechar leitor", "Close player"), tint = Ink.dim) { s.stop() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(clock(shown / 1000), Modifier.widthIn(min = 46.dp).semantics { contentDescription = "t=" + shown / 1000 }, fontSize = 13.sp, textAlign = TextAlign.Center, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
            WaveBar(s.wave, s.waveReady, if (s.duration > 0) shown.toFloat() / s.duration else 0f, open && s.duration > 0, Modifier.weight(1f).height(56.dp),
                { drag = it * s.duration }, { f -> val ms = (f * s.duration).toInt(); pos = ms; hold = System.currentTimeMillis() + 700; s.seek(ms); drag = null })
            Text(if (s.duration > 0) clock(s.duration / 1000) else "–:––", Modifier.widthIn(min = 46.dp), color = Ink.dim, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

/** Barra de tempo desenhada com a onda da música. Toca ou arrasta para saltar. */
@Composable private fun WaveBar(wave: FloatArray, ready: Int, at: Float, enabled: Boolean, modifier: Modifier, move: (Float) -> Unit, end: (Float) -> Unit) {
    val go by rememberUpdatedState(move); val drop by rememberUpdatedState(end)
    val label = tr("Posição na música", "Position in the song")
    Canvas(modifier.semantics {
        contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(at.coerceIn(0f, 1f), 0f..1f)
        if (enabled) setProgress { drop(it.coerceIn(0f, 1f)); true }
    }.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val pad = 6.dp.toPx()
        awaitEachGesture {
            fun f(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
            val d = awaitFirstDown(); d.consume(); var last = f(d.position.x); go(last)
            while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; last = f(c.position.x); c.consume(); if (!c.pressed) break; go(last) }
            drop(last)
        }
    }) {
        val pad = 6.dp.toPx(); val w = size.width - 2 * pad; val mid = size.height / 2; val dx = 4.dp.toPx(); val n = (w / dx).toInt().coerceAtLeast(1)
        // Músicas gravadas baixinho também enchem a barra.
        val gain = 1f / (wave.maxOrNull() ?: 1f).coerceAtLeast(.15f); val x = pad + w * at.coerceIn(0f, 1f)
        for (i in 0 until n) {
            var v = 0f
            if (wave.isNotEmpty()) { val a = i * wave.size / n; for (k in a until maxOf(a + 1, (i + 1) * wave.size / n)) if (k < ready) v = maxOf(v, wave[k]) }
            val h = maxOf(1.5.dp.toPx(), v * gain * (size.height / 2 - 3.dp.toPx())); val px = pad + (i + .5f) * dx
            drawLine(if (px <= x) Ink.accent else Ink.dim.copy(alpha = if (enabled) .6f else .3f), Offset(px, mid - h), Offset(px, mid + h), 2.6.dp.toPx(), StrokeCap.Round)
        }
        if (enabled) { drawLine(Ink.text, Offset(x, 2.dp.toPx()), Offset(x, size.height - 2.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round); drawCircle(Ink.text, 6.dp.toPx(), Offset(x, mid)) }
    }
}

private val thumbs = LruCache<String, ImageBitmap>(80)
@Composable private fun Thumb(url: String?) {
    val img by produceState(url?.let { thumbs.get(it) }, url) {
        if (value == null && url != null) value = withContext(Dispatchers.IO) { runCatching {
            val c = Net.open(url); val b = try { c.inputStream.readBytes() } finally { c.disconnect() }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
            BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = (o.outWidth / 240).coerceAtLeast(1) })?.asImageBitmap()?.also { thumbs.put(url, it) }
        }.getOrNull() }
    }
    Box(Modifier.size(84.dp, 54.dp).clip(RoundedCornerShape(8.dp)).background(Ink.raised), Alignment.Center) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Ic.wave, null, tint = Ink.line)
    }
}
