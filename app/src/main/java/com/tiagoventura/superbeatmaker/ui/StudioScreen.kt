package com.tiagoventura.superbeatmaker.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiagoventura.superbeatmaker.*
import com.tiagoventura.superbeatmaker.core.*
import com.tiagoventura.superbeatmaker.net.Updater
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Dlg { PROJECTS, SAVE, TEMPO, EXPORT, HELP, ABOUT }

@Composable
fun StudioScreen(vm: Studio) {
    val density = LocalDensity.current
    val st = remember { TimelineState(density.density) }
    var dlg by remember { mutableStateOf<Dlg?>(null) }
    var track by remember { mutableStateOf<Int?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 640.dp; val maxH = maxHeight; val short = maxH < 480.dp
        Column(Modifier.fillMaxSize()) {
            if (wide) Row(Modifier.fillMaxWidth().background(Ink.panel).padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                TransportBar(vm) { dlg = Dlg.TEMPO }; Spacer(Modifier.weight(1f)); ProjectBar(vm, false) { dlg = it }
            } else {
                Row(Modifier.fillMaxWidth().background(Ink.panel).padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { ProjectBar(vm, true) { dlg = it } }
                Row(Modifier.fillMaxWidth().background(Ink.panel).padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { TransportBar(vm) { dlg = Dlg.TEMPO } }
            }
            Timeline(vm, st, { track = it }, Modifier.weight(1f).fillMaxWidth())
            val sel = vm.project.clips.firstOrNull { it.id == vm.selected }
            // Na horizontal há pouca altura: as ações do bloco ocupam o lugar das categorias.
            val bar: (@Composable () -> Unit)? = if (sel != null) ({ ClipBar(vm, sel) }) else vm.region?.let { r -> { RegionBar(vm, r) } }
            if (!short) bar?.invoke()
            Palette(vm, st, if (maxH < 420.dp) 1 else if (short) 2 else 3, bar.takeIf { short })
        }
        vm.drag?.let { d ->
            Box(Modifier.offset { IntOffset((d.pos.x - 22.dp.toPx()).roundToInt(), (d.pos.y - 62.dp.toPx()).roundToInt()) }.clip(RoundedCornerShape(8.dp)).background(Color(d.tile.cat.color)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(d.tile.name, color = Ink.onAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
    when (dlg) {
        Dlg.PROJECTS -> ProjectsDialog(vm, { dlg = Dlg.SAVE }) { dlg = null }
        Dlg.SAVE -> SaveDialog(vm) { dlg = null }
        Dlg.TEMPO -> TempoDialog(vm) { dlg = null }
        Dlg.EXPORT -> ExportDialog(vm) { dlg = null }
        Dlg.HELP -> HelpDialog { dlg = null }
        Dlg.ABOUT -> AboutDialog(vm, { dlg = Dlg.HELP }) { dlg = null }
        null -> if (vm.firstRun) HelpDialog { vm.seenHelp() }
    }
    track?.let { i -> TrackDialog(vm, i) { track = null } }
    ExportStatus(vm)
    MicDialog(vm)
}

@Composable private fun RowScope.ProjectBar(vm: Studio, fill: Boolean, open: (Dlg) -> Unit) {
    IconBtn(Ic.menu, tr("Projetos", "Projects")) { open(Dlg.PROJECTS) }
    Text(vm.project.name.ifBlank { tr("Sem nome", "Untitled") }, (if (fill) Modifier.weight(1f) else Modifier.widthIn(max = 130.dp)).padding(horizontal = 4.dp), fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    IconBtn(Ic.undo, tr("Anular", "Undo"), enabled = vm.canUndo) { vm.undo() }
    IconBtn(Ic.redo, tr("Refazer", "Redo"), enabled = vm.canRedo) { vm.redo() }
    Spacer(Modifier.width(4.dp))
    Chip(tr("Exportar", "Export")) { open(Dlg.EXPORT) }
    Spacer(Modifier.width(6.dp))
    // Pisca a vermelho quando há uma versão nova. Não usa animações, para funcionar mesmo com elas desligadas no telemóvel.
    val fresh = Updater.release != null; var lit by remember { mutableStateOf(true) }
    LaunchedEffect(fresh) { lit = true; while (fresh) { delay(650); lit = !lit } }
    Box(Modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).drawBehind { drawRect(if (fresh && lit) Color(0xFFE5233B) else Ink.raised) }.clickable { open(Dlg.ABOUT) }
        .semantics(true) { contentDescription = if (fresh) tr("Acerca: há uma atualização", "About: update available") else tr("Acerca", "About") }.padding(horizontal = 11.dp), Alignment.Center) {
        Text(tr("Acerca", "About"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable private fun TransportBar(vm: Studio, tempo: () -> Unit) {
    IconBtn(Ic.start, tr("Voltar ao início", "Back to start")) { vm.toStart() }
    Box(Modifier.padding(horizontal = 4.dp).size(width = 60.dp, height = 44.dp).clip(RoundedCornerShape(12.dp)).background(if (vm.playing) Ink.ok else Ink.accent).clickable { vm.toggle() }.semantics { contentDescription = if (vm.playing) tr("Pausa", "Pause") else tr("Tocar", "Play") }, Alignment.Center) {
        Icon(if (vm.playing) Ic.pause else Ic.play, null, Modifier.size(28.dp), tint = Ink.onAccent)
    }
    IconBtn(Ic.end, tr("Ir para o fim", "Go to end")) { vm.toEnd() }
    IconBtn(Ic.loop, tr("Repetir", "Loop"), on = vm.looping) { vm.toggleLoop() }
    var time by remember { mutableStateOf("0:00.0") }
    LaunchedEffect(vm.playing, vm.cursor, vm.jumps) { do { time = formatTime(vm.player.heard / SR.toDouble()); withFrameNanos { } } while (vm.playing) }
    Text(vm.scrub?.let { formatTime(it * framesPerStep(vm.project.bpm) / SR) } ?: time, Modifier.width(66.dp).padding(start = 6.dp).semantics { contentDescription = tr("Tempo do cursor", "Playhead time") }, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
    // Duas linhas, para os botões caberem em ecrãs estreitos.
    Column(Modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).background(Ink.raised).clickable(onClick = tempo).semantics(true) { contentDescription = tr("Tempo e tom", "Tempo and key") }.padding(horizontal = 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("${vm.project.bpm} BPM", fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1); Text(keyName(vm.project.key), color = Ink.dim, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
    }
}
private val notes = listOf("Mi", "Fá", "Fá♯", "Sol", "Sol♯", "Lá", "Si♭", "Si", "Dó", "Dó♯", "Ré", "Mi♭")
private val notesEn = listOf("E", "F", "F♯", "G", "G♯", "A", "B♭", "B", "C", "C♯", "D", "E♭")
fun keyName(k: Int) = tr(notes[k + 5] + " m", notesEn[k + 5] + "m")

@Composable private fun ClipBar(vm: Studio, c: Clip) {
    Row(Modifier.fillMaxWidth().background(Ink.raised).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Ic.copy, tr("Duplicar", "Duplicate")) { vm.duplicate(c.id) }
        IconBtn(Ic.cut, tr("Dividir no cursor", "Split at playhead")) { vm.splitAtCursor(c.id) }
        IconBtn(Ic.delete, tr("Apagar", "Delete")) { vm.delete(c.id) }
        var tone by remember(c.id) { mutableStateOf(false) }
        IconBtn(Ic.tune, tr("Tom e duração", "Pitch and length"), on = c.pitch != 0f || c.stretch != 1f) { tone = true }
        if (tone) ToneDialog(vm, c) { tone = false }
        Icon(Ic.volume, null, Modifier.padding(start = 6.dp).size(18.dp), tint = Ink.dim)
        Slider(c.gain, { g -> vm.live(Edit.update(vm.project, c.id) { it.copy(gain = g) }) }, Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = tr("Volume do bloco", "Block volume") }, valueRange = 0f..1.5f, onValueChangeFinished = { vm.liveEnd() })
        IconBtn(Ic.close, tr("Fechar", "Close")) { vm.selected = null }
    }
}

@Composable private fun RegionBar(vm: Studio, r: IntRange) {
    Row(Modifier.fillMaxWidth().background(Ink.raised).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Ic.loop, tr("Repetir seleção", "Loop selection"), on = vm.looping) { vm.toggleLoop() }
        IconBtn(Ic.copy, tr("Duplicar seleção", "Duplicate selection")) { vm.repeatRegion() }
        IconBtn(Ic.delete, tr("Apagar seleção", "Delete selection")) { vm.deleteRegion() }
        val n = r.last + 1 - r.first
        Text(tr("Seleção: ", "Selection: ") + length(n) + "  ·  " + "%.1f s".format(n * framesPerStep(vm.project.bpm) / SR), Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconBtn(Ic.close, tr("Fechar seleção", "Close selection")) { vm.selectRegion(null) }
    }
}

@Composable private fun Palette(vm: Studio, st: TimelineState, rows: Int, bar: (@Composable () -> Unit)?) {
    var info by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().background(Ink.panel).padding(top = if (bar != null) 0.dp else 6.dp)) {
        if (bar != null) bar() else Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Ink.text).clickable { vm.quiet(); vm.screen = Screen.SEARCH }.semantics(true) { contentDescription = tr("Pesquisar músicas e vídeos", "Search music and videos") }.height(40.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Icon(Ic.search, null, Modifier.size(20.dp), tint = Ink.onAccent); Text(tr("Pesquisar", "Search"), color = Ink.onAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE5233B)).clickable { vm.mic.open() }.semantics { contentDescription = tr("Gravar voz", "Record voice") }, Alignment.Center) { Icon(Ic.mic, null, Modifier.size(22.dp), tint = Color.White) }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                (listOf(Cat.MINE) + Cat.entries.filter { it != Cat.MINE }).forEach { c -> Chip(tr(c.pt, c.en), vm.category == c, color = Color(c.color)) { vm.category = c } }
            }
        }
        val tiles = vm.tiles(vm.category)
        val h = (46 * rows + 6 * (rows - 1) + 16).dp
        if (tiles.isEmpty()) Box(Modifier.fillMaxWidth().height(h).padding(horizontal = 24.dp), Alignment.Center) {
            Text(tr("Ainda não tens samples teus. Grava a tua voz no botão do microfone, ou toca em Pesquisar para recortares um trecho de uma música ou vídeo.", "You have no samples yet. Record your voice with the microphone button, or tap Search to cut a section from a song or video."), color = Ink.dim, fontSize = 14.sp)
        } else key(vm.category) {
            LazyHorizontalGrid(GridCells.Fixed(rows), Modifier.fillMaxWidth().height(h), contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tiles, key = { it.id }) { t -> TileView(vm, st, t) { info = t.id } }
            }
        }
    }
    info?.let { id -> vm.mineInfo(id)?.let { MineDialog(vm, it) { info = null } } }
}

@Composable private fun TileView(vm: Studio, st: TimelineState, t: Tile, more: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    var at by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val on = vm.previewing == t.id
    val color = Color(t.cat.color)
    val tile by rememberUpdatedState(t)
    Row(
        Modifier.width(if (t.cat == Cat.MINE) 178.dp else 142.dp).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(if (on) Ink.text else color).onGloballyPositioned { at = it }
            .semantics(true) { contentDescription = tr("Som ${t.name}", "Sound ${t.name}"); onClick { vm.preview(tile); true } }
            .pointerInput(t.id) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Toque: ouvir. Arrastar para cima ou manter premido: pegar no som. Deslizar na horizontal: percorrer a lista.
                    var tap = false; var lift = false
                    val r = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) { tap = !c.isConsumed; break }
                            if (c.isConsumed) break
                            val d = c.position - down.position
                            if (-d.y > slop && -d.y > abs(d.x) * .8f) { lift = true; c.consume(); break }
                            if (abs(d.x) > slop) break
                        }
                        true
                    }
                    if (r == null) lift = true
                    if (tap) { vm.preview(tile); return@awaitEachGesture }
                    if (!lift) return@awaitEachGesture
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    fun root(p: Offset) = (at?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero) + p
                    vm.drag = Drag(tile, root(down.position))
                    var ok = false
                    try {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            vm.drag = Drag(tile, root(c.position)); c.consume()
                            if (!c.pressed) { ok = true; break }
                        }
                        if (ok) vm.drag?.let { d -> st.target(d)?.let { (tk, s) -> vm.drop(d.tile, tk, s) } }
                    } finally { vm.drag = null }
                }
            }.padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(t.name, color = Ink.onAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (on) tr("a tocar", "playing") else length(t.steps), color = Ink.onAccent.copy(alpha = .75f), fontSize = 11.5.sp, lineHeight = 13.sp)
        }
        if (t.cat == Cat.MINE) Text("⋮", Modifier.fillMaxHeight().clickable(onClick = more).semantics { contentDescription = tr("Opções de ${t.name}", "Options for ${t.name}") }.padding(horizontal = 14.dp).wrapContentHeight(), color = Ink.onAccent, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}
fun length(steps: Int) = when {
    steps % 16 == 0 -> (steps / 16).let { if (it == 1) tr("1 compasso", "1 bar") else tr("$it compassos", "$it bars") }
    steps < 4 -> tr("curto", "short")
    else -> (steps / 4f).roundToInt().let { if (it == 1) tr("1 tempo", "1 beat") else tr("$it tempos", "$it beats") }
}

// ---- Diálogos
/** Janela com conteúdo que desliza. O [footer] fica sempre visível, mesmo quando o conteúdo não cabe no ecrã. */
@Composable fun Sheet(title: String, close: () -> Unit, footer: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = androidx.compose.ui.window.Dialog(close) {
    CompositionLocalProvider(LocalContentColor provides Ink.text) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.panel)) {
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp)) { Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold); content() }
            if (footer != null) Box(Modifier.fillMaxWidth().background(Ink.raised).padding(12.dp)) { footer() }
        }
    }
}

@Composable private fun ProjectsDialog(vm: Studio, save: () -> Unit, close: () -> Unit) = Sheet(tr("Projetos", "Projects"), close) {
    var sure by remember { mutableStateOf<String?>(null) }
    // O projeto aberto só existe no telemóvel como rascunho: avisar antes de o substituir.
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun go(f: () -> Unit) { if (vm.project.clips.isNotEmpty() && vm.canUndo) pending = f else { f(); close() } }
    pending?.let { f ->
        Text(tr("As alterações por guardar no projeto aberto vão perder-se.", "Unsaved changes to the open project will be lost."), color = Ink.dim)
        MainButton(tr("Guardar primeiro", "Save first"), Modifier.fillMaxWidth()) { save() }
        MainButton(tr("Continuar sem guardar", "Continue without saving"), Modifier.fillMaxWidth(), solid = false) { f(); close() }
        return@Sheet
    }
    MainButton(tr("Guardar projeto", "Save project"), Modifier.fillMaxWidth()) { save() }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MainButton(tr("Novo", "New"), Modifier.weight(1f), Ic.add, false) { go { vm.newProject() } }
        MainButton("Demo", Modifier.weight(1f), Ic.wave, false) { go { vm.openDemo() } }
    }
    vm.saved.forEach { n ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Ink.raised).clickable { go { vm.load(n) } }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(n, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sure == n) Chip(tr("Apagar?", "Delete?"), true) { vm.deleteProject(n); sure = null } else IconBtn(Ic.delete, tr("Apagar $n", "Delete $n"), tint = Ink.dim) { sure = n }
        }
    }
}

@Composable private fun SaveDialog(vm: Studio, close: () -> Unit) = Sheet(tr("Guardar projeto", "Save project"), close) {
    var name by remember { mutableStateOf(vm.project.name) }
    val clash = name.isNotBlank() && name.trim() != vm.project.name && vm.exists(name.trim())
    OutlinedTextField(name, { name = it.take(50) }, Modifier.fillMaxWidth(), label = { Text(tr("Nome", "Name")) }, singleLine = true)
    if (clash) Text(tr("Já existe um projeto com este nome. Vai ser substituído.", "A project with this name exists. It will be replaced."), color = Color(0xFFFFD84D), fontSize = 14.sp)
    MainButton(if (clash) tr("Substituir", "Replace") else tr("Guardar", "Save"), Modifier.fillMaxWidth(), enabled = name.isNotBlank()) { vm.save(name); close() }
}

@Composable private fun TempoDialog(vm: Studio, close: () -> Unit) {
    var bpm by remember { mutableIntStateOf(vm.project.bpm) }; var key by remember { mutableIntStateOf(vm.project.key) }
    val done = { vm.setTempo(bpm, key); close() }
    Sheet(tr("Tempo e tom", "Tempo and key"), done) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.minus, tr("Menos 1 BPM", "Minus 1 BPM")) { bpm = (bpm - 1).coerceAtLeast(60) }
            Text("$bpm BPM", Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconBtn(Ic.add, tr("Mais 1 BPM", "Plus 1 BPM")) { bpm = (bpm + 1).coerceAtMost(200) }
        }
        Slider(bpm.toFloat(), { bpm = it.roundToInt() }, valueRange = 60f..200f)
        Text(tr("Tom dos sons melódicos (menor)", "Key for melodic sounds (minor)"), color = Ink.dim, fontSize = 14.sp)
        for (r in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (k in r * 4 - 5..r * 4 - 2) Chip(tr(notes[k + 5], notesEn[k + 5]), key == k, Modifier.weight(1f)) { key = k } }
        MainButton(tr("Aplicar", "Apply"), Modifier.fillMaxWidth(), onClick = done)
    }
}

@Composable private fun TrackDialog(vm: Studio, i: Int, close: () -> Unit) = Sheet(tr("Pista ${i + 1}", "Track ${i + 1}"), close) {
    val t = vm.project.tracks[i]
    fun set(f: (Track) -> Track) = vm.live(vm.project.copy(tracks = vm.project.tracks.mapIndexed { k, x -> if (k == i) f(x) else x }))
    Text(tr("Volume", "Volume") + "  ${(t.volume * 100).roundToInt()}%", color = Ink.dim)
    Slider(t.volume, { v -> set { it.copy(volume = v) } }, valueRange = 0f..1.2f, onValueChangeFinished = { vm.liveEnd() })
    val p = (t.pan * 100).roundToInt()
    Text(tr("Balanço", "Pan") + "  " + if (p == 0) tr("centro", "centre") else if (p < 0) tr("${-p}% esquerda", "${-p}% left") else tr("$p% direita", "$p% right"), color = Ink.dim)
    Slider(t.pan, { v -> set { it.copy(pan = if (abs(v) < .06f) 0f else v) } }, valueRange = -1f..1f, onValueChangeFinished = { vm.liveEnd() })
    MainButton(tr("Fechar", "Close"), Modifier.fillMaxWidth(), onClick = close)
}

@Composable private fun ExportDialog(vm: Studio, close: () -> Unit) = Sheet(tr("Exportar música", "Export song"), close) {
    Text(tr("Duração: ", "Length: ") + formatTime(vm.project.endBarStep * framesPerStep(vm.project.bpm) / SR), color = Ink.dim)
    MainButton(tr("M4A, para partilhar", "M4A, for sharing"), Modifier.fillMaxWidth()) { close(); vm.export(true) }
    MainButton(tr("WAV, qualidade máxima", "WAV, full quality"), Modifier.fillMaxWidth(), solid = false) { close(); vm.export(false) }
}

@Composable private fun ExportStatus(vm: Studio) {
    val ctx = LocalContext.current
    vm.exporting?.let { x -> Sheet(tr("A exportar…", "Exporting…"), {}) { LinearProgressIndicator({ x }, Modifier.fillMaxWidth()); MainButton(tr("Cancelar", "Cancel"), Modifier.fillMaxWidth(), solid = false) { vm.cancelExport() } } }
    vm.exported?.let { (u, m) -> Sheet(tr("Música exportada", "Song exported"), { vm.exported = null }) {
        if (android.os.Build.VERSION.SDK_INT >= 29) Text(tr("Está na pasta Music/SuperBeatMaker do telemóvel.", "It is in the Music/SuperBeatMaker folder on your phone."), color = Ink.dim)
        MainButton(tr("Partilhar", "Share"), Modifier.fillMaxWidth()) { ctx.startActivity(vm.shareIntent(u, m)); vm.exported = null }
        MainButton(tr("Fechar", "Close"), Modifier.fillMaxWidth(), solid = false) { vm.exported = null }
    } }
}

@Composable private fun AboutDialog(vm: Studio, help: () -> Unit, close: () -> Unit) = Sheet(tr("Acerca", "About"), close) {
    val ctx = LocalContext.current; val uri = LocalUriHandler.current; val u = Updater
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Ink.bg), Alignment.Center) { Image(painterResource(com.tiagoventura.superbeatmaker.R.drawable.ic_fg), null, Modifier.requiredSize(92.dp)) }
        Column { Text("SuperBeatMaker", fontSize = 19.sp, fontWeight = FontWeight.Bold); Text(tr("Versão ", "Version ") + BuildConfig.VERSION_NAME, color = Ink.dim) }
    }
    Text(tr("Criado por Cloé Ventura", "Created by Cloé Ventura"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink.accent)
    Text(tr("Cria instrumentais a arrastar samples para uma timeline e recorta trechos de músicas e vídeos.", "Make beats by dragging samples onto a timeline, and cut sections from songs and videos."), color = Ink.dim, fontSize = 14.sp)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink.raised).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        val rel = u.release; val busy = u.busy; val mb = rel?.bytes?.takeIf { it > 0 }?.let { " (${it / 1_000_000} MB)" }.orEmpty()
        Text(tr("Atualizações", "Updates"), fontWeight = FontWeight.Bold)
        if (busy != null) {
            Text(busy, color = Ink.dim, fontSize = 14.sp)
            if (u.progress > 0) LinearProgressIndicator({ u.progress }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            if (rel != null) Text(tr("Está disponível a versão ${rel.version}$mb.", "Version ${rel.version} is available$mb."), fontSize = 14.sp)
            u.note?.let { Text(it, color = Ink.dim, fontSize = 14.sp) }
            MainButton(if (rel != null) tr("Instalar ${rel.version}", "Install ${rel.version}") else tr("Verificar e instalar", "Check and install"), Modifier.fillMaxWidth(), Ic.download) { vm.quiet(); u.update(ctx) { vm.flush() } }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MainButton(tr("Ajuda", "Help"), Modifier.weight(1f), solid = false, onClick = help)
        MainButton("GitHub", Modifier.weight(1f), solid = false) { runCatching { uri.openUri(Updater.PAGE) } }
    }
    Text(tr("Código aberto com licença GPL-3.0. Usa yt-dlp e youtubedl-android.", "Open source under GPL-3.0. Uses yt-dlp and youtubedl-android."), color = Ink.dim, fontSize = 13.sp)
    MainButton(tr("Fechar", "Close"), Modifier.fillMaxWidth(), solid = false, onClick = close)
}

@Composable private fun HelpDialog(close: () -> Unit) = Sheet(tr("Como fazer um beat", "How to make a beat"), close, { MainButton(tr("Começar", "Start"), Modifier.fillMaxWidth(), onClick = close) }) {
    @Composable fun line(a: String, b: String) = Column { Text(a, fontWeight = FontWeight.Bold); Text(b, color = Ink.dim, fontSize = 14.sp) }
    line(tr("Ouvir um som", "Hear a sound"), tr("Toca nele na biblioteca, em baixo.", "Tap it in the library below."))
    line(tr("Pôr na timeline", "Put it on the timeline"), tr("Arrasta-o para cima, até à pista que quiseres.", "Drag it up to the track you want."))
    line(tr("Mexer num bloco", "Work on a block"), tr("Toca para o selecionar, arrasta para o mover e puxa as pegas do início e do fim para o encurtar ou repetir.", "Tap to select, drag to move, and pull the start and end handles to shorten or repeat it."))
    line(tr("Mudar o tom e a duração", "Change pitch and length"), tr("Seleciona um bloco e toca no botão dos cursores, ao lado do lixo.", "Select a block and tap the sliders button, next to the bin."))
    line(tr("Mover o cursor", "Move the playhead"), tr("Arrasta-o na régua dos compassos, para qualquer posição.", "Drag it along the bar ruler to any position."))
    line(tr("Selecionar parte do tempo", "Select a time range"), tr("Mantém o dedo premido e arrasta. Depois podes repetir, duplicar ou apagar essa parte.", "Press and hold, then drag. You can then loop, duplicate or delete that part."))
    line(tr("Usar uma música ou vídeo", "Use a song or video"), tr("Toca em Pesquisar, transfere e recorta o trecho. Fica ajustado ao tempo do projeto.", "Tap Search, download it and cut a section. It is fitted to the project tempo."))
    line(tr("Gravar a tua voz", "Record your voice"), tr("Toca no microfone. Podes gravar por cima da mix; a gravação fica em Os meus.", "Tap the microphone. You can record over the mix; the take is kept in Mine."))
    line(tr("Versões A e B", "A and B versions"), tr("Os sons melódicos encaixam uns nos outros: põe A e depois B para completar a progressão.", "Melodic sounds fit together: play A then B to complete the progression."))
}

@Composable private fun MineDialog(vm: Studio, m: Mine, close: () -> Unit) = Sheet(m.name, close) {
    val used = remember { vm.usage(m.id) }
    if (m.origin.isNotBlank()) Text(tr("Origem: ", "Source: ") + m.origin, color = Ink.dim, fontSize = 14.sp)
    if (m.license.isNotBlank()) Text(tr("Licença: ", "Licence: ") + m.license, color = Ink.dim, fontSize = 14.sp)
    if (used.isNotEmpty()) Text(tr("É usado em: ", "Used in: ") + used.joinToString(", ") + tr(". Se o apagares, sai desses projetos.", ". Deleting removes it from them."), color = Color(0xFFFFD84D), fontSize = 14.sp)
    MainButton(tr("Apagar sample", "Delete sample"), Modifier.fillMaxWidth(), Ic.delete, false) { vm.deleteMine(m.id); close() }
    MainButton(tr("Fechar", "Close"), Modifier.fillMaxWidth(), onClick = close)
}
