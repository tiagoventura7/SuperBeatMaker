package com.tiagoventura.superbeatmaker.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiagoventura.superbeatmaker.Studio
import com.tiagoventura.superbeatmaker.core.*
import com.tiagoventura.superbeatmaker.tr
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private fun signed(v: Float): String { val c = (v * 10).roundToInt(); return (if (c > 0) "+" else if (c < 0) "−" else "") + (if (c % 10 == 0) "${abs(c) / 10}" else "%.1f".format(abs(c) / 10f)) }

/** Marca curta no nome do bloco, para se ver o que foi alterado. */
fun toneTag(c: Clip) = (if (c.pitch != 0f) "  ♪" + signed(c.pitch) else "") + (if (c.stretch != 1f) "  ↔${(c.stretch * 100).roundToInt()}%" else "")

private const val MIN = .5f
private const val MAX = 2f

@Composable
fun ToneDialog(vm: Studio, clip: Clip, close: () -> Unit) {
    var pitch by remember { mutableFloatStateOf(clip.pitch) }
    var stretch by remember { mutableFloatStateOf(clip.stretch) }
    var all by remember { mutableStateOf(false) }
    val steps = remember { vm.loopSteps(clip.sampleId) }
    val beat = 60.0 / vm.project.bpm
    val c = clip.copy(pitch = pitch, stretch = stretch)
    val on = vm.previewing == "tone"
    val done = { vm.stopPreview(); close() }
    fun semi(v: Float) { pitch = (v * 10).roundToInt().coerceIn(-120, 120) / 10f }
    // Um loop muda de semicolcheia em semicolcheia, para continuar a repetir a compasso.
    fun size(v: Float) { val f = v.coerceIn(MIN, MAX); stretch = if (steps != null) (steps * f).roundToInt().coerceIn((steps * MIN).roundToInt().coerceAtLeast(1), (steps * MAX).roundToInt()) / steps.toFloat() else (f * 100).roundToInt() / 100f }
    LaunchedEffect(on, pitch, stretch) { if (on) { delay(200); vm.shaped(c)?.let { if (vm.previewing == "tone") vm.previewShaped(it) } } }

    Sheet(tr("Tom e duração", "Pitch and length"), done, {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MainButton(if (on) tr("Parar", "Stop") else tr("Ouvir", "Listen"), Modifier.weight(1f), if (on) Ic.stop else Ic.play, false) { if (on) vm.stopPreview() else vm.previewTone() }
            MainButton(tr("Aplicar", "Apply"), Modifier.weight(1f)) { vm.shape(c, all); done() }
        }
    }) {
        Text(vm.tile(clip.sampleId)?.name.orEmpty(), color = Ink.dim)
        Text(tr("Tom", "Pitch"), fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.minus, tr("Descer meio-tom", "Down a semitone")) { semi(pitch - 1) }
            Text(if (pitch == 0f) tr("Original", "Original") else signed(pitch) + if (abs(pitch) == 1f) tr(" meio-tom", " semitone") else tr(" meios-tons", " semitones"), Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            IconBtn(Ic.add, tr("Subir meio-tom", "Up a semitone")) { semi(pitch + 1) }
        }
        Slider(pitch, { semi(it.roundToInt().toFloat()) }, Modifier.semantics { contentDescription = tr("Tom em meios-tons", "Pitch in semitones") }, valueRange = -12f..12f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Afinação fina", "Fine tuning"), Modifier.weight(1f), color = Ink.dim, fontSize = 14.sp)
            Chip("−0,1", label = tr("Descer um décimo de meio-tom", "Down a tenth of a semitone")) { semi(pitch - .1f) }; Spacer(Modifier.width(6.dp)); Chip("+0,1", label = tr("Subir um décimo de meio-tom", "Up a tenth of a semitone")) { semi(pitch + .1f) }
        }
        HorizontalDivider(color = Ink.line)
        Text(tr("Duração", "Length"), fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val inc = if (steps == null) .01f else (if (steps >= 16) 4f else 1f) / steps
            IconBtn(Ic.minus, tr("Encurtar", "Shorter")) { size(stretch - inc) }
            Text((if (steps != null) stretchedSteps(steps, stretch).let { if (it % 4 == 0) length(it) else tr("%.2f tempos", "%.2f beats").format(it / 4f) } else "%.2f s".format(vm.naturalSeconds(clip.sampleId) * stretch)) + "  ·  ${(stretch * 100).roundToInt()}%", Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            IconBtn(Ic.add, tr("Alongar", "Longer")) { size(stretch + inc) }
        }
        Slider(stretch, { size(it) }, Modifier.semantics { contentDescription = tr("Duração em relação ao original", "Length relative to the original") }, valueRange = MIN..MAX)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("½", stretch == .5f, Modifier.weight(1f), label = tr("Metade da duração", "Half length")) { size(.5f) }
            Chip("1×", stretch == 1f, Modifier.weight(1f), label = tr("Duração original", "Original length")) { size(1f) }
            Chip("2×", stretch == 2f, Modifier.weight(1f), label = tr("Dobro da duração", "Double length")) { size(2f) }
            if (steps == null) Chip(tr("Ao tempo", "To beat"), false, Modifier.weight(1.7f), label = tr("Acertar a duração ao tempo mais próximo", "Fit to the nearest beat")) {
                // Sem arredondar à percentagem, senão deixava de bater certo.
                val s = vm.naturalSeconds(clip.sampleId); val n = (s * stretch / beat).roundToInt().coerceAtLeast(1); (n * beat / s).toFloat().let { if (it in MIN..MAX) stretch = it }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Aplicar a todos os blocos deste som", "Apply to every block of this sound"), Modifier.weight(1f).padding(end = 10.dp), fontSize = 14.sp)
            Switch(all, { all = it }, Modifier.semantics { contentDescription = tr("Aplicar a todos", "Apply to all") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val same = pitch == 0f && stretch == 1f
            MainButton(tr("Repor", "Reset"), Modifier.weight(1f), solid = false, enabled = !same) { pitch = 0f; stretch = 1f }
            MainButton(tr("Guardar cópia", "Save a copy"), Modifier.weight(1.4f), solid = false, enabled = !same) { vm.keepShaped(c, (vm.tile(clip.sampleId)?.name.orEmpty() + toneTag(c)).take(40)); done() }
        }
    }
}
