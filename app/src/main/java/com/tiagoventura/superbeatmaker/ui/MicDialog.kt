package com.tiagoventura.superbeatmaker.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiagoventura.superbeatmaker.Mic
import com.tiagoventura.superbeatmaker.Studio
import com.tiagoventura.superbeatmaker.audio.Recorder
import com.tiagoventura.superbeatmaker.core.SR
import com.tiagoventura.superbeatmaker.core.formatTime
import com.tiagoventura.superbeatmaker.tr

private val Red = Color(0xFFE5233B)

@Composable
fun MicDialog(vm: Studio) {
    val m = vm.mic; if (m.phase == Mic.Phase.CLOSED) return
    val ctx = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> denied = !ok; if (ok) m.start() }
    val go = { if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { denied = false; m.start() } else ask.launch(Manifest.permission.RECORD_AUDIO) }
    val live = m.phase == Mic.Phase.REC || m.phase == Mic.Phase.COUNT || m.phase == Mic.Phase.WORK
    // Um toque fora da janela não pode deitar fora uma gravação.
    Sheet(tr("Gravar voz", "Record voice"), { if (m.phase == Mic.Phase.READY) m.close() }) {
        if (m.phase == Mic.Phase.REVIEW) { Review(vm, m); return@Sheet }
        Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(12.dp)).background(Ink.bg), Alignment.Center) {
            if (m.phase == Mic.Phase.COUNT) Text("${m.count}", fontSize = 64.sp, fontWeight = FontWeight.Bold, color = Ink.accent)
            else Levels(m)
        }
        Text(formatTime(m.seconds), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (m.phase == Mic.Phase.REC) Ink.text else Ink.dim, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            val rec = m.phase == Mic.Phase.REC
            Box(Modifier.size(84.dp).clip(CircleShape).background(Ink.raised).clickable(m.phase == Mic.Phase.READY || rec) { if (rec) m.stop() else go() }
                .semantics { contentDescription = if (rec) tr("Parar gravação", "Stop recording") else tr("Iniciar gravação", "Start recording") }, Alignment.Center) {
                if (m.phase == Mic.Phase.WORK) CircularProgressIndicator(Modifier.size(36.dp)) else Box(Modifier.size(if (rec) 34.dp else 62.dp).clip(if (rec) RoundedCornerShape(7.dp) else CircleShape).background(if (m.phase == Mic.Phase.COUNT) Red.copy(alpha = .4f) else Red))
            }
        }
        if (denied) {
            Text(tr("A app precisa de autorização para usar o microfone.", "The app needs permission to use the microphone."), color = Color(0xFFFFD84D), fontSize = 14.sp)
            MainButton(tr("Abrir definições", "Open settings"), Modifier.fillMaxWidth(), solid = false) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))) }
        }
        m.error?.let { Text(it, color = Color(0xFFFFD84D), fontSize = 14.sp) }
        if (!live) {
            val can = vm.project.clips.isNotEmpty()
            Option(tr("Tocar a mix", "Play the mix"), if (!can) tr("A timeline está vazia.", "The timeline is empty.") else tr("Começa no cursor. Usa auscultadores com fio, para a mix não entrar na gravação.", "Starts at the playhead. Use wired headphones, so the mix is not recorded too."), m.withMix, can) { m.withMix = it }
            Option(tr("Contagem de 4 tempos", "4-beat count-in"), tr("Aos ${vm.project.bpm} BPM do projeto.", "At the project's ${vm.project.bpm} BPM."), m.countIn, true) { m.countIn = it }
            Text(tr("Até ${Recorder.MAX_SECONDS / 60} minutos. A gravação fica só no telemóvel.", "Up to ${Recorder.MAX_SECONDS / 60} minutes. The recording stays on your phone."), color = Ink.dim, fontSize = 13.sp)
            MainButton(tr("Fechar", "Close"), Modifier.fillMaxWidth(), solid = false) { m.close() }
        }
    }
}

@Composable private fun Option(title: String, sub: String, on: Boolean, enabled: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 10.dp)) { Text(title, fontWeight = FontWeight.Medium, color = if (enabled) Ink.text else Ink.dim); Text(sub, color = Ink.dim, fontSize = 13.sp, lineHeight = 17.sp) }
    Switch(on, set, Modifier.semantics { contentDescription = title }, enabled = enabled)
}

/** Onda da gravação a correr, com o som mais recente à direita. */
@Composable private fun Levels(m: Mic) = Canvas(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
    val dx = 5.dp.toPx(); val n = (size.width / dx).toInt(); val from = maxOf(0, m.levels.size - n); val mid = size.height / 2
    for (i in 0 until n) {
        val v = m.levels.getOrNull(from + i); val h = maxOf(1.5.dp.toPx(), kotlin.math.sqrt(v ?: 0f) * (mid - 8.dp.toPx())); val x = (i + .5f) * dx
        drawLine(if (v == null) Ink.line else if (v > .97f) Color(0xFFFFD84D) else Red, Offset(x, mid - h), Offset(x, mid + h), 3.dp.toPx(), StrokeCap.Round)
    }
}

@Composable private fun Review(vm: Studio, m: Mic) {
    val t = m.take ?: return
    var name by remember(t) { mutableStateOf(m.suggestedName()) }
    var busy by remember(t) { mutableStateOf(false) }
    val on = vm.previewing == "mic"
    var head by remember(t) { mutableFloatStateOf(0f) }
    LaunchedEffect(on) { head = 0f; while (on) withFrameNanos { head = vm.player.previewHeard.toFloat() / t.pcm.frames } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(Ink.accent).clickable { if (on) vm.stopPreview() else vm.previewTake(t.pcm) }.semantics { contentDescription = if (on) tr("Parar de ouvir", "Stop listening") else tr("Ouvir gravação", "Listen to the recording") }, Alignment.Center) { Icon(if (on) Ic.stop else Ic.play, null, tint = Ink.onAccent) }
        Canvas(Modifier.weight(1f).height(76.dp).clip(RoundedCornerShape(10.dp)).background(Ink.bg).padding(horizontal = 8.dp)) {
            val dx = 4.dp.toPx(); val n = (size.width / dx).toInt().coerceAtLeast(1); val mid = size.height / 2
            for (i in 0 until n) {
                var v = 0f; for (k in i * m.wave.size / n until maxOf(i * m.wave.size / n + 1, (i + 1) * m.wave.size / n)) v = maxOf(v, m.wave.getOrElse(k) { 0f })
                val h = maxOf(1.2.dp.toPx(), v * (mid - 6.dp.toPx())); val x = (i + .5f) * dx
                drawLine(if (on && i < head * n) Ink.accent else Ink.dim, Offset(x, mid - h), Offset(x, mid + h), 2.6.dp.toPx(), StrokeCap.Round)
            }
        }
        Text(formatTime(t.pcm.frames / SR.toDouble()), color = Ink.dim, fontSize = 14.sp)
    }
    if (t.quiet) Text(tr("Quase não se ouve nada. Verifica se o microfone está tapado ou desligado.", "Almost nothing can be heard. Check whether the microphone is covered or off."), color = Color(0xFFFFD84D), fontSize = 14.sp)
    OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(tr("Nome", "Name")) }, singleLine = true, shape = RoundedCornerShape(12.dp))
    MainButton(tr("Guardar em Os meus", "Save to Mine"), Modifier.fillMaxWidth(), enabled = !busy) { busy = true; vm.keepTake(name, t, false) }
    MainButton(tr("Pôr na timeline", "Add to timeline"), Modifier.fillMaxWidth(), solid = false, enabled = !busy) { busy = true; vm.keepTake(name, t, true) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MainButton(tr("Cortar", "Cut"), Modifier.weight(1f), Ic.cut, false, !busy) { busy = true; vm.cutTake(name, t) }
        MainButton(tr("Repetir", "Redo"), Modifier.weight(1f), Ic.mic, false, !busy) { m.again() }
    }
    MainButton(tr("Deitar fora", "Discard"), Modifier.fillMaxWidth(), Ic.delete, false, !busy) { m.close() }
}
