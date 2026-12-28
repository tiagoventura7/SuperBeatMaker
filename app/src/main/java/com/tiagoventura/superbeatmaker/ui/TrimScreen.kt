package com.tiagoventura.superbeatmaker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiagoventura.superbeatmaker.Studio
import com.tiagoventura.superbeatmaker.core.SR
import com.tiagoventura.superbeatmaker.core.formatTime
import com.tiagoventura.superbeatmaker.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val MAX_SEL = 90.0
private const val MIN_SEL = 0.08

@Composable
fun TrimScreen(vm: Studio) {
    val t = vm.trim ?: return
    key(t) { Trimmer(vm, t) }
}

@Composable
private fun Trimmer(vm: Studio, t: Studio.Trim) {
    val total = t.audio.seconds
    val proj = vm.project.bpm
    // Aproxima o tempo detetado ao do projeto: 75 e 150 são o mesmo ritmo contado de outra forma.
    fun near(b: Double): Double { var x = b; while (x > proj * 1.42) x /= 2; while (x < proj / 1.42) x *= 2; return x }
    var bpm by remember { mutableDoubleStateOf(near(t.bpm ?: proj.toDouble())) }
    val music = total > 5
    var fit by remember { mutableStateOf(music) }
    fun bars(n: Int) = n * 240.0 / bpm
    val first = remember { (t.peaks.indexOfFirst { it > .06f }.coerceAtLeast(0) / 100.0) }
    var a by remember { mutableDoubleStateOf(first.coerceAtMost((total - MIN_SEL).coerceAtLeast(.0))) }
    var b by remember { mutableDoubleStateOf(if (music) minOf(first + bars(2), total) else minOf(total, first + MAX_SEL)) }
    var name by remember { mutableStateOf(t.media.title.take(28)) }
    val beats = ((b - a) * bpm / 60).roundToInt().coerceAtLeast(1)
    val steps = if (fit) beats * 4 else 0
    val on = vm.previewing == "trim"
    var busy by remember { mutableStateOf(false) }

    suspend fun cut() = withContext(Dispatchers.Default) { t.audio.slice((a * SR).toInt(), ((b - a) * SR).toInt()) }
    // Enquanto toca, cada ajuste ouve-se logo a seguir.
    LaunchedEffect(on, a, b, steps) { if (on) { delay(180); val raw = cut(); val p = withContext(Dispatchers.Default) { vm.fitted(raw, steps) }; if (vm.previewing == "trim") vm.previewPcm(p) } }
    var save by remember { mutableIntStateOf(0) }
    LaunchedEffect(save) { if (save > 0) { busy = true; vm.keep(name, cut(), steps, save == 2) } }
    BackHandler { vm.closeTrim() }

    var span by remember { mutableDoubleStateOf(minOf(total, maxOf((b - a) * 2.2, 3.0)) * 1.1) }
    var from by remember { mutableDoubleStateOf(-span * .05) }
    fun view(f: Double, s: Double) { span = s.coerceIn(minOf(.5, total), total * 1.1); val edge = span * .05; from = f.coerceIn(-edge, maxOf(-edge, total - span + edge)) }
    fun setBars(n: Int) { b = minOf(a + bars(n), total); if (b > from + span || b - a < span / 6) view(a - (b - a) * .3, (b - a) * 1.8) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = maxHeight < 480.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(Ink.panel).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.back, tr("Voltar", "Back")) { vm.closeTrim() }
                Column(Modifier.weight(1f)) {
                    Text(t.media.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(listOf(t.media.author, clock(total.toInt()), t.media.license).filter { it.isNotBlank() }.joinToString("  ·  "), color = Ink.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // Vista geral: toca para saltar
            Canvas(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(36.dp).clip(RoundedCornerShape(6.dp)).background(Ink.panel).semantics { contentDescription = tr("Vista geral da música", "Song overview") }
                .pointerInput(Unit) { detectTapGestures { o -> val at = o.x / size.width * total; val d = b - a; a = at.coerceIn(0.0, (total - d).coerceAtLeast(0.0)); b = minOf(a + d, total); view(a - d * .3, span) } }) {
                val n = (size.width / 2.dp.toPx()).toInt()
                for (i in 0 until n) { val v = peak(t.peaks, i * total / n, (i + 1) * total / n); drawLine(Ink.dim.copy(alpha = .6f), Offset(i * 2.dp.toPx(), size.height / 2 * (1 - v)), Offset(i * 2.dp.toPx(), size.height / 2 * (1 + v) + 1), 1.2.dp.toPx()) }
                drawRect(Ink.accent.copy(alpha = .45f), Offset((a / total * size.width).toFloat(), 0f), Size(((b - a) / total * size.width).toFloat().coerceAtLeast(3f), size.height))
                drawRect(Ink.text, Offset((from / total * size.width).toFloat(), 0f), Size((span / total * size.width).toFloat().coerceAtLeast(3f), size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            }
            var head by remember { mutableFloatStateOf(-1f) }
            LaunchedEffect(on) { if (!on) head = -1f; while (on) withFrameNanos { head = vm.player.previewHeard / SR.toFloat() } }
            Canvas(Modifier.fillMaxWidth().padding(horizontal = 12.dp).then(if (short) Modifier.height(110.dp) else Modifier.weight(1f)).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1C1826)).semantics { contentDescription = tr("Forma de onda: arrasta as pegas", "Waveform: drag the handles") }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val d = awaitFirstDown(); d.consume()
                        val w = size.width.toFloat(); fun x(s: Double) = ((s - from) / span * w).toFloat()
                        val da = abs(d.position.x - x(a)); val db = abs(d.position.x - x(b)); val reach = 30.dp.toPx()
                        val which = if (minOf(da, db) > reach) 0 else if (da < db) 1 else 2
                        var last = d.position.x; var spread = 0f
                        while (true) {
                            val e = awaitPointerEvent(); val p = e.changes.filter { it.pressed }; if (p.isEmpty()) break
                            if (p.size >= 2) {
                                val q = hypot(p[0].position.x - p[1].position.x, p[0].position.y - p[1].position.y); val c = (p[0].position.x + p[1].position.x) / 2
                                if (spread > 0) { val at = from + c / w * span; val ns = span * spread / q.coerceAtLeast(1f); view(at - c / w * ns - (c - last) / w * ns, ns) }
                                spread = q; last = c
                            } else {
                                val q = p[0].position.x; if (spread > 0) { spread = 0f; last = q }
                                val dt = (q - last) / w * span
                                when (which) { 1 -> a = (a + dt).coerceIn(maxOf(0.0, b - MAX_SEL), b - MIN_SEL); 2 -> b = (b + dt).coerceIn(a + MIN_SEL, minOf(total, a + MAX_SEL)); else -> view(from - dt, span) }
                                last = q
                            }
                            e.changes.forEach { it.consume() }
                        }
                    }
                }) {
                val w = size.width; val h = size.height; fun x(s: Double) = ((s - from) / span * w).toFloat()
                val xa = x(a); val xb = x(b)
                drawRect(Ink.accent.copy(alpha = .16f), Offset(xa, 0f), Size(xb - xa, h))
                // Tempos dentro da seleção, para acertar o corte a olho.
                if (music) { var k = 0; while (k <= beats) { val q = x(a + k * 60 / bpm); if (q in 0f..w) drawLine(if (k % 4 == 0) Color(0xFF6A5F88) else Color(0xFF3A3349), Offset(q, 0f), Offset(q, h), 1.dp.toPx()); k++ } }
                val dx = 3.dp.toPx(); var px = 0f
                while (px < w) { val s = from + px / w * span; val v = if (s < 0 || s > total) 0f else peak(t.peaks, s, s + dx / w * span) * .92f; drawLine(if (px in xa..xb) Ink.accent else Ink.dim.copy(alpha = .5f), Offset(px, h / 2 * (1 - v) - 1), Offset(px, h / 2 * (1 + v) + 1), dx * .66f); px += dx }
                for ((q, top) in listOf(xa to true, xb to false)) if (q in -20f..w + 20f) {
                    drawLine(Ink.text, Offset(q, 0f), Offset(q, h), 2.5.dp.toPx())
                    val s = Size(22.dp.toPx(), 30.dp.toPx()); drawRoundRect(Ink.text, Offset(q - s.width / 2, if (top) 0f else h - s.height), s, CornerRadius(7.dp.toPx()))
                    for (o in listOf(-3.dp.toPx(), 3.dp.toPx())) drawLine(Ink.bg, Offset(q + o, (if (top) 0f else h - s.height) + 9.dp.toPx()), Offset(q + o, (if (top) 0f else h - s.height) + 21.dp.toPx()), 1.5.dp.toPx())
                }
                if (head >= 0) { val ratio = if (fit) (b - a) / (steps * 15.0 / proj) else 1.0; val q = x(a + head * ratio); if (q in xa..xb) drawLine(Ink.ok, Offset(q, 0f), Offset(q, h), 2.dp.toPx()) }
            }
            Column((if (short) Modifier.weight(1f) else Modifier).verticalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(a) + "  –  " + formatTime(b) + "   (" + "%.2f".format(b - a) + " s)", Modifier.weight(1f), color = Ink.dim, fontSize = 14.sp)
                    Text(tr("Início", "Start"), color = Ink.dim, fontSize = 13.sp)
                    IconBtn(Ic.minus, tr("Início 10 ms mais cedo", "Start 10 ms earlier")) { val d = minOf(.01, a); a -= d; b -= d }
                    IconBtn(Ic.add, tr("Início 10 ms mais tarde", "Start 10 ms later")) { val d = minOf(.01, total - b); a += d; b += d }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    for (n in listOf(1, 2, 4, 8)) Chip(length(n * 16), beats == n * 4 && abs((b - a) - bars(n)) < .02) { setBars(n) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((if (t.bpm != null) tr("Tempo detetado", "Detected tempo") else tr("Tempo do trecho", "Section tempo")), Modifier.weight(1f), fontSize = 14.sp)
                    fun tempo(n: Double) { val k = (b - a) * bpm; bpm = n.coerceIn(40.0, 260.0); b = minOf(a + k / bpm, total) }
                    IconBtn(Ic.minus, tr("Tempo mais lento", "Slower tempo")) { tempo(bpm - .5) }
                    Text(if (bpm % 1 == 0.0) "${bpm.toInt()}" else "%.1f".format(bpm), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    IconBtn(Ic.add, tr("Tempo mais rápido", "Faster tempo")) { tempo(bpm + .5) }
                    Chip("÷2") { tempo(bpm / 2) }; Spacer(Modifier.width(6.dp)); Chip("×2") { tempo(bpm * 2) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Ajustar aos $proj BPM do projeto", "Fit to the project's $proj BPM"), fontSize = 14.sp)
                        Text(if (fit) tr("Fica com ", "Will be ") + length(steps) + tr(" e repete em loop", " and loops") else tr("Mantém a velocidade original", "Keeps the original speed"), color = Ink.dim, fontSize = 13.sp)
                    }
                    Switch(fit, { fit = it }, Modifier.semantics { contentDescription = tr("Ajustar ao tempo", "Fit to tempo") })
                }
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(tr("Nome do sample", "Sample name")) }, singleLine = true, shape = RoundedCornerShape(12.dp))
            }
            Row(Modifier.fillMaxWidth().background(Ink.panel).padding(10.dp), Arrangement.spacedBy(8.dp)) {
                MainButton(if (on) tr("Parar", "Stop") else tr("Ouvir", "Listen"), Modifier.weight(.8f), if (on) Ic.stop else Ic.play, false) { if (on) vm.stopPreview() else vm.previewing(true) }
                MainButton(tr("Guardar", "Save"), Modifier.weight(.8f), solid = false, enabled = !busy) { save = 1 }
                MainButton(tr("Pôr na timeline", "Add to timeline"), Modifier.weight(1.4f), enabled = !busy) { save = 2 }
            }
        }
    }
}

private fun peak(p: FloatArray, from: Double, to: Double): Float {
    var m = 0f; var i = (from * 100).toInt().coerceAtLeast(0); val e = maxOf(i, (to * 100).toInt()).coerceAtMost(p.size - 1)
    while (i <= e) { m = maxOf(m, p[i]); i++ }
    return m
}
