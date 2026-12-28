package com.tiagoventura.superbeatmaker.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiagoventura.superbeatmaker.Drag
import com.tiagoventura.superbeatmaker.Studio
import com.tiagoventura.superbeatmaker.core.*
import com.tiagoventura.superbeatmaker.tr
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Vista da timeline: zoom, deslocamento e conversões entre píxeis e semicolcheias. */
class TimelineState(density: Float) {
    var pps by mutableFloatStateOf(3.4f * density)
    var sx by mutableFloatStateOf(0f)
    var sy by mutableFloatStateOf(0f)
    var bounds by mutableStateOf(Rect.Zero)
    val row = 46f * density
    val ruler = 30f * density
    val grab = 22f * density
    private val minPps = 1.6f * density
    private val maxPps = 34f * density
    var steps = 64
    /** 0 = automática: compasso para loops, tempo para sons curtos. */
    var grid by mutableIntStateOf(0)

    fun clamp() {
        sx = sx.coerceIn(0f, (steps * pps - bounds.width * .5f).coerceAtLeast(0f))
        sy = sy.coerceIn(0f, (TRACK_COUNT * row + ruler - bounds.height).coerceAtLeast(0f))
    }
    fun zoom(f: Float, at: Float) { val s = (at + sx) / pps; pps = (pps * f).coerceIn(minPps, maxPps); sx = s * pps - at; clamp() }
    fun step(x: Float) = (x + sx) / pps
    fun trackAt(y: Float) = ((y - ruler + sy) / row).toInt().coerceIn(0, TRACK_COUNT - 1)
    fun snapOf(len: Int) = if (grid > 0) grid else if (len >= STEPS_PER_BAR) STEPS_PER_BAR else STEPS_PER_BEAT
    fun snap(s: Float, len: Int): Int { val g = snapOf(len); return ((s / g).roundToInt() * g).coerceAtLeast(0) }
    fun target(d: Drag): Pair<Int, Int>? {
        if (!bounds.contains(d.pos)) return null
        val p = d.pos - bounds.topLeft
        return trackAt(p.y) to snap(step(p.x - grab), d.tile.steps)
    }
}

private class Ghost(val clip: Clip, val dx: Float, val pos: Offset)

@Composable
fun Timeline(vm: Studio, st: TimelineState, onTrack: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = vm.project
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    st.steps = maxOf(p.endBarStep + 8 * STEPS_PER_BAR, 32 * STEPS_PER_BAR)
    var ghost by remember { mutableStateOf<Ghost?>(null) }
    var sizing by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var regionDraft by remember { mutableStateOf<IntRange?>(null) }
    var head by remember { mutableFloatStateOf(0f) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) } }

    // Cursor de reprodução, com a vista a segui-lo.
    LaunchedEffect(vm.playing) {
        while (vm.playing) withFrameNanos {
            head = (vm.player.heard / framesPerStep(vm.project.bpm)).toFloat()
            val x = head * st.pps - st.sx
            if (ghost == null && vm.drag == null && (x > st.bounds.width * .92f || x < 0)) { st.sx = head * st.pps - st.bounds.width * .1f; st.clamp() }
        }
    }
    LaunchedEffect(vm.playing, vm.cursor, p.bpm) {
        if (!vm.playing) head = (vm.player.heard / framesPerStep(vm.project.bpm)).toFloat()
        val x = head * st.pps - st.sx; if (!vm.playing && st.bounds.width > 0 && (x < 0 || x > st.bounds.width)) { st.sx = head * st.pps - st.bounds.width * .1f; st.clamp() }
    }
    LaunchedEffect(vm.opened) { st.sx = 0f; st.sy = 0f }
    // Ao parar o dedo junto às margens, a timeline desliza sozinha. Só passar por lá não conta.
    val dragging = vm.drag != null || ghost != null
    LaunchedEffect(dragging) {
        var since = 0L
        while (dragging) withFrameNanos { now ->
            val q = vm.drag?.pos?.let { if (st.bounds.contains(it)) it - st.bounds.topLeft else null } ?: ghost?.pos
            if (q == null) { since = 0; return@withFrameNanos }
            val m = 36 * density.density; val v = 7 * density.density
            val h = if (q.x > st.bounds.width - m) 1 else if (q.x < m * .5f && st.sx > 0) -1 else 0
            val u = if (q.y > st.bounds.height - m * .6f) 1 else if (q.y < st.ruler + m * .3f && st.sy > 0) -1 else 0
            if (h == 0 && u == 0) { since = 0; return@withFrameNanos }
            if (since == 0L) since = now
            if (now - since < 350_000_000L) return@withFrameNanos
            st.sx += v * h; st.sy += v / 2 * u
            st.clamp()
        }
    }

    Row(modifier.background(Ink.bg)) {
        // Cabeçalhos das pistas
        Box(Modifier.width(76.dp).fillMaxHeight().clipToBounds().background(Ink.panel)) {
            val rowDp = with(density) { st.row.toDp() }
            Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).offset { IntOffset(0, (st.ruler - st.sy).roundToInt()) }) {
                p.tracks.forEachIndexed { i, t ->
                    Row(Modifier.height(rowDp).fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(28.dp).fillMaxHeight().clickable { onTrack(i) }.semantics { contentDescription = tr("Pista ${i + 1}: volume", "Track ${i + 1}: volume") }, Alignment.Center) { Text("${i + 1}", color = Ink.dim, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                        HeadToggle("M", t.muted, Ink.accent, tr("Silenciar pista ${i + 1}", "Mute track ${i + 1}")) { vm.track(i) { it.copy(muted = !it.muted) } }
                        HeadToggle("S", t.solo, Color(0xFFFFD84D), tr("Solo da pista ${i + 1}", "Solo track ${i + 1}")) { vm.track(i) { it.copy(solo = !it.solo) } }
                    }
                }
            }
            val gridName = when (st.grid) { 0 -> "Auto"; 16 -> "1/1"; 4 -> "1/4"; else -> "1/16" }
            Box(Modifier.fillMaxWidth().height(with(density) { st.ruler.toDp() }).background(Ink.raised).clickable { st.grid = when (st.grid) { 0 -> 16; 16 -> 4; 4 -> 1; else -> 0 } }.semantics { contentDescription = tr("Grelha: $gridName", "Grid: $gridName") }, Alignment.Center) {
                Text("⌗ $gridName", color = Ink.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().onGloballyPositioned { st.bounds = it.boundsInRoot(); st.clamp() }) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Timeline" }.pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val y0 = down.position.y; val x0 = down.position.x
                    val onRuler = y0 < st.ruler
                    val sel = vm.project.clips.firstOrNull { it.id == vm.selected }
                    val handle = if (!onRuler && sel != null && st.trackAt(y0) == sel.track) { val e = sel.end * st.pps - st.sx; if (x0 > e - 14.dp.toPx() && x0 < e + 24.dp.toPx()) sel else null } else null
                    val s0 = st.step(x0); val t0 = st.trackAt(y0)
                    val hit = if (onRuler) null else vm.project.clips.firstOrNull { it.track == t0 && s0 >= it.start && s0 < it.end }
                    var mode = 0 // 0 por decidir, 1 deslizar, 2 mover, 3 esticar, 4 zoom, 5 zona de repetição
                    var last = down.position
                    var spread = 0f
                    var ox = 0f; var len0 = 0
                    fun grab(c: Clip) { mode = 2; ox = s0 * st.pps - c.start * st.pps; vm.selected = c.id; ghost = Ghost(c, ox, last); haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                    val t = System.nanoTime(); val hold = viewConfiguration.longPressTimeoutMillis
                    var cancelled = false
                    while (true) {
                        val wait = hold - (System.nanoTime() - t) / 1_000_000
                        val ev = if (mode == 0 && hit != null && wait > 0) withTimeoutOrNull(wait) { awaitPointerEvent() } else if (mode == 0 && hit != null && handle == null) { grab(hit); null } else awaitPointerEvent()
                        if (ev == null) { if (mode == 0 && hit != null && handle == null) grab(hit); if (mode == 0) mode = if (handle != null) 3.also { len0 = handle.length } else 1; continue }
                        val downs = ev.changes.filter { it.pressed }
                        if (downs.isEmpty()) break
                        if (ev.changes.any { it.isConsumed }) { cancelled = true; break }
                        if (downs.size >= 2 && (mode == 0 || mode == 1 || mode == 4)) {
                            val a = downs[0].position; val b = downs[1].position; val d = hypot(a.x - b.x, a.y - b.y); val c = (a + b) / 2f
                            if (mode != 4) { mode = 4; spread = d; last = c } else { st.zoom(d / spread.coerceAtLeast(1f), c.x); st.sx -= c.x - last.x; st.clamp(); spread = d; last = c }
                            ev.changes.forEach { it.consume() }; continue
                        }
                        if (mode == 4) { ev.changes.forEach { it.consume() }; continue }
                        val c = downs[0]; val q = c.position
                        if (mode == 0 && (q - down.position).getDistance() > slop) {
                            when {
                                handle != null -> { mode = 3; len0 = handle.length }
                                onRuler -> mode = 5
                                hit != null && hit.id == vm.selected -> grab(hit)
                                else -> { mode = 1; last = q }
                            }
                        }
                        when (mode) {
                            1 -> { st.sx -= q.x - last.x; st.sy -= q.y - last.y; st.clamp() }
                            2 -> ghost = ghost?.let { Ghost(it.clip, it.dx, q) }
                            3 -> {
                                val g = if (st.grid > 0) st.grid else STEPS_PER_BEAT
                                val e = (st.step(q.x) / g).roundToInt() * g
                                sizing = handle!!.id to (e - handle.start).coerceAtLeast(minOf(g, len0))
                            }
                            5 -> { val a = minOf(s0, st.step(q.x)); val b = maxOf(s0, st.step(q.x)); val from = (a / 16).toInt().coerceAtLeast(0) * 16; regionDraft = from..((b / 16).toInt() * 16 + 15) }
                        }
                        last = q
                        if (c.positionChanged()) c.consume()
                    }
                    if (!cancelled) when (mode) {
                        0 -> if (onRuler) { vm.loopRegion(null); vm.seek(((s0 / 4).toInt() * 4).coerceAtLeast(0)) } else vm.selected = if (hit?.id == vm.selected) null else hit?.id
                        2 -> ghost?.let { g -> vm.move(g.clip.id, st.trackAt(g.pos.y), st.snap((g.pos.x + st.sx - g.dx) / st.pps, g.clip.length)) }
                        3 -> sizing?.let { vm.resize(it.first, it.second) }
                        5 -> regionDraft?.let { vm.loopRegion(it) }
                    }
                    ghost = null; sizing = null; regionDraft = null
                }
            }) {
                val w = size.width; val h = size.height; val bar = STEPS_PER_BAR * st.pps
                clipRect(top = st.ruler) {
                    for (i in 0 until TRACK_COUNT) {
                        val y = st.ruler + i * st.row - st.sy
                        if (y > h || y + st.row < 0) continue
                        drawRect(if (i % 2 == 0) Color(0xFF1C1826) else Color(0xFF201C2B), Offset(0f, y), Size(w, st.row))
                        drawLine(Color(0xFF15121C), Offset(0f, y + st.row), Offset(w, y + st.row), 1.dp.toPx())
                    }
                    val unit = if (st.pps > 11.dp.toPx()) 1 else if (st.pps > 3.dp.toPx()) 4 else 16
                    var s = (st.sx / st.pps).toInt() / unit * unit
                    while (s * st.pps - st.sx < w) {
                        val x = s * st.pps - st.sx
                        drawLine(if (s % 16 == 0) Color(0xFF51496A) else if (s % 4 == 0) Color(0xFF302A3E) else Color(0xFF282334), Offset(x, st.ruler), Offset(x, h), 1.dp.toPx())
                        s += unit
                    }
                    for (c in p.clips) {
                        val len = sizing?.takeIf { it.first == c.id }?.second ?: c.length
                        val x = c.start * st.pps - st.sx; val y = st.ruler + c.track * st.row - st.sy
                        if (x > w || x + len * st.pps < 0 || y > h || y + st.row < 0) continue
                        clip(vm, st, c.copy(length = len), x, y, paint, c.id == vm.selected, if (ghost?.clip?.id == c.id) .3f else if (p.tracks[c.track].muted) .4f else 1f)
                    }
                    ghost?.let { g ->
                        val tr = st.trackAt(g.pos.y); val at = st.snap((g.pos.x + st.sx - g.dx) / st.pps, g.clip.length)
                        clip(vm, st, g.clip, at * st.pps - st.sx, st.ruler + tr * st.row - st.sy, paint, true, .9f)
                    }
                    vm.drag?.let { d -> st.target(d)?.let { (tr, at) ->
                        val r = Offset(at * st.pps - st.sx, st.ruler + tr * st.row - st.sy + 2.dp.toPx()); val z = Size(d.tile.steps * st.pps, st.row - 4.dp.toPx())
                        drawRoundRect(Color(d.tile.cat.color).copy(alpha = .45f), r, z, CornerRadius(5.dp.toPx()))
                        drawRoundRect(Ink.text, r, z, CornerRadius(5.dp.toPx()), Stroke(2.dp.toPx()))
                    } }
                }
                // Régua
                drawRect(Ink.raised, Offset.Zero, Size(w, st.ruler))
                (regionDraft ?: vm.region)?.let { r -> drawRect(Ink.accent.copy(alpha = if (vm.looping || regionDraft != null) .55f else .2f), Offset(r.first * st.pps - st.sx, 0f), Size((r.last + 1 - r.first) * st.pps, st.ruler)) }
                paint.textSize = 12.sp.toPx(); paint.color = Ink.text.toArgb()
                val every = if (bar > 34.dp.toPx()) 1 else if (bar > 17.dp.toPx()) 2 else 4
                var b = (st.sx / bar).toInt()
                while (b * bar - st.sx < w) {
                    val x = b * bar - st.sx
                    drawLine(Ink.dim, Offset(x, st.ruler * (if (b % every == 0) .45f else .7f)), Offset(x, st.ruler), 1.dp.toPx())
                    if (b % every == 0) drawContext.canvas.nativeCanvas.drawText("${b + 1}", x + 4.dp.toPx(), st.ruler * .62f, paint)
                    b++
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val x = head * st.pps - st.sx
                if (x >= -8f && x <= size.width) {
                    drawLine(Ink.text, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                    val k = 7.dp.toPx(); drawPath(Path().apply { moveTo(x - k, 0f); lineTo(x + k, 0f); lineTo(x, k * 1.5f); close() }, Ink.text)
                }
            }
            if (p.clips.isEmpty() && vm.drag == null) Text(tr("Arrasta um som para aqui", "Drag a sound here"), Modifier.align(Alignment.Center), color = Ink.dim, fontSize = 16.sp)
        }
    }
}

@Composable private fun HeadToggle(t: String, on: Boolean, c: Color, label: String, f: () -> Unit) {
    Box(Modifier.width(24.dp).fillMaxHeight().clickable(onClick = f).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(if (on) c else Ink.raised), Alignment.Center) { Text(t, color = if (on) Ink.onAccent else Ink.dim, fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold) }
    }
}

private fun DrawScope.clip(vm: Studio, st: TimelineState, c: Clip, x: Float, y: Float, paint: Paint, selected: Boolean, alpha: Float) {
    val tile = vm.tile(c.sampleId); val color = Color(tile?.cat?.color ?: 0xFF777777)
    val pad = 2.dp.toPx(); val rad = CornerRadius(5.dp.toPx()); val wd = c.length * st.pps - 1.dp.toPx(); val ht = st.row - pad * 2; val top = y + pad
    val dark = Color(0xFF17141F)
    drawRoundRect(color.copy(alpha = alpha), Offset(x, top), Size(wd, ht), rad)
    val r = vm.ready[c.sampleId]
    val l = maxOf(x, 0f); val e = minOf(x + wd, size.width)
    if (e <= l) return
    clipRect(l, top, e, top + ht) {
        val th = 15.dp.toPx()
        if (r != null) {
            val mid = top + th + (ht - th) / 2; val half = (ht - th) / 2 - 1.dp.toPx(); val dx = 2.dp.toPx()
            val per = r.peaks.size.toFloat() / r.voice.steps
            val natural = if (r.voice.loops) Float.MAX_VALUE else r.voice.pcm.frames / framesPerStep(vm.project.bpm).toFloat()
            var px = l
            while (px < e) {
                var s = (px - x) / st.pps + c.offset
                if (s >= natural) break
                s %= r.voice.steps
                val a = (s * per).toInt().coerceIn(0, r.peaks.size - 1); val z = ((s + dx / st.pps) * per).toInt().coerceIn(a, r.peaks.size - 1)
                var v = 0f; for (i in a..z) v = maxOf(v, r.peaks[i])
                val hh = (v * half).coerceAtLeast(.5f)
                drawLine(dark.copy(alpha = .62f * alpha), Offset(px, mid - hh), Offset(px, mid + hh), dx * .7f); px += dx
            }
            // Marca onde o loop recomeça.
            if (r.voice.loops) { var k = r.voice.steps - c.offset % r.voice.steps; while (k < c.length) { val q = x + k * st.pps; drawLine(dark.copy(alpha = .45f), Offset(q, top), Offset(q, top + ht), 1.dp.toPx()); k += r.voice.steps } }
        }
        paint.textSize = 11.5.sp.toPx(); paint.color = dark.copy(alpha = alpha).toArgb()
        drawContext.canvas.nativeCanvas.drawText(tile?.name ?: tr("Som em falta", "Missing sound"), l + 5.dp.toPx(), top + 12.dp.toPx(), paint)
    }
    if (selected) {
        drawRoundRect(Ink.text, Offset(x, top), Size(wd, ht), rad, Stroke(2.5.dp.toPx()))
        val hx = x + wd
        drawRoundRect(Ink.text, Offset(hx - 5.dp.toPx(), top + ht * .18f), Size(12.dp.toPx(), ht * .64f), CornerRadius(4.dp.toPx()))
        drawLine(dark, Offset(hx + 1.dp.toPx(), top + ht * .34f), Offset(hx + 1.dp.toPx(), top + ht * .66f), 2.dp.toPx())
    }
}
