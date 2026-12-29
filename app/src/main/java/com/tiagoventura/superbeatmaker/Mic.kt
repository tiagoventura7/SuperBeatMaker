package com.tiagoventura.superbeatmaker

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tiagoventura.superbeatmaker.audio.Recorder
import com.tiagoventura.superbeatmaker.core.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Gravação de voz: contagem, gravação (com ou sem a mix) e revisão antes de guardar. */
class Mic(private val vm: Studio, private val scope: CoroutineScope) {
    enum class Phase { CLOSED, READY, COUNT, REC, WORK, REVIEW }
    var phase by mutableStateOf(Phase.CLOSED); private set
    var withMix by mutableStateOf(false)
    var countIn by mutableStateOf(true)
    var count by mutableIntStateOf(0); private set
    var error by mutableStateOf<String?>(null); private set
    /** Volume a cada 50 ms, para desenhar a onda enquanto se grava. */
    val levels = mutableStateListOf<Float>()
    var take by mutableStateOf<Take?>(null); private set
    var wave by mutableStateOf(FloatArray(0)); private set
    val seconds: Double get() = levels.size / 20.0

    private var rec: Recorder? = null
    private var job: Job? = null

    fun open() { vm.quiet(); vm.stream.stop(); error = null; take = null; levels.clear(); withMix = withMix && vm.project.clips.isNotEmpty(); phase = Phase.READY }
    fun close() { cancel(); vm.stopPreview(); take = null; phase = Phase.CLOSED }
    fun again() { vm.stopPreview(); take = null; levels.clear(); phase = Phase.READY }

    fun start() {
        if (phase != Phase.READY) return
        error = null; levels.clear(); vm.stopPreview()
        job = scope.launch {
            if (countIn) {
                phase = Phase.COUNT
                val beat = 60_000.0 / vm.project.bpm
                vm.player.preview(clicks(vm.project.bpm), false, false)
                for (k in 4 downTo 1) { count = k; delay(beat.toLong()) }
            }
            try {
                if (withMix) { vm.player.loop(0, 0); vm.startMix() }
                val r = Recorder(if (withMix) vm.player::songAt else null, { v -> scope.launch { if (phase == Phase.REC) levels += v } }, { scope.launch { stop() } })
                rec = r; phase = Phase.REC
            } catch (e: Exception) {
                Log.w("SBM", "mic", e); vm.stopMix(); phase = Phase.READY
                error = tr("O microfone não está disponível. Fecha outras apps que o estejam a usar, como chamadas.", "The microphone is not available. Close other apps using it, such as calls.")
            }
        }
    }

    fun stop() {
        val r = rec ?: return; rec = null; phase = Phase.WORK
        val bpm = vm.project.bpm; val mix = withMix
        scope.launch {
            val t = withContext(Dispatchers.Default) { val (s, at) = r.stop(); if (s.isEmpty()) null else Take.of(s, if (mix) at else null, bpm).also { Log.i("SBM", "take ${s.size} at=$at step=${it.step} quiet=${it.quiet}") } }
            vm.stopMix()
            if (phase != Phase.WORK) return@launch
            if (t == null) { phase = Phase.READY; error = tr("Não ficou nada gravado. Tenta outra vez.", "Nothing was recorded. Try again."); return@launch }
            wave = withContext(Dispatchers.Default) { Peaks.of(t.pcm, 240) }; take = t; phase = Phase.REVIEW
        }
    }

    /** A app saiu do ecrã: guarda o que já estava gravado, para não se perder. */
    fun pause() { if (phase == Phase.REC) stop() else if (phase == Phase.COUNT) { cancel(); phase = Phase.READY } }
    private fun cancel() { job?.cancel(); job = null; rec?.let { r -> rec = null; scope.launch(Dispatchers.Default) { r.stop() } }; vm.stopMix() }

    fun suggestedName(): String { var n = 1; while (vm.mine.any { it.name == tr("Voz $n", "Voice $n") }) n++; return tr("Voz $n", "Voice $n") }

    private fun clicks(bpm: Int): Pcm {
        val beat = (SR * 60.0 / bpm).toInt(); val b = Buf(beat * 4, false)
        for (k in 0..3) b.mix(Drums.rim(), beat * k, if (k == 0) 1f else .6f)
        return b.toPcm(.6f, .3f)
    }
}
