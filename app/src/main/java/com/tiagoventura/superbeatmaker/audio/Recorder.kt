package com.tiagoventura.superbeatmaker.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import com.tiagoventura.superbeatmaker.core.SR
import kotlin.math.abs
import kotlin.math.max

/** Grava o microfone para a memória. [songAt] diz que ponto da música se ouve num dado instante. */
class Recorder(private val songAt: ((Long) -> Double?)?, private val level: (Float) -> Unit, private val full: () -> Unit) {
    companion object { const val MAX_SECONDS = 180 }
    private val parts = ArrayList<ShortArray>()
    private val offsets = ArrayList<Double>()
    @Volatile private var on = true
    private val rec: AudioRecord
    private val thread: Thread

    init {
        val min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        @SuppressLint("MissingPermission") // O ecrã só chega aqui com a autorização dada.
        val r = AudioRecord(MediaRecorder.AudioSource.MIC, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min, SR / 5 * 2))
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); throw IllegalStateException("mic") }
        rec = r; r.startRecording()
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); throw IllegalStateException("mic") }
        thread = Thread(::run, "mic").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    private fun run() {
        var total = 0; var top = 0; var n = 0; val ts = AudioTimestamp()
        while (on) {
            val b = ShortArray(1024); val k = rec.read(b, 0, b.size); if (k <= 0) break
            parts += if (k == b.size) b else b.copyOf(k); total += k
            for (i in 0 until k) { top = max(top, abs(b[i].toInt())); if (++n == SR / 20) { level(top / 32768f); n = 0; top = 0 } }
            if (songAt != null && offsets.size < 60 && rec.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) songAt.invoke(ts.nanoTime)?.let { offsets += it - ts.framePosition }
            if (total >= MAX_SECONDS * SR) { full(); break }
        }
        runCatching { rec.stop() }; rec.release()
    }

    /** Termina e devolve o som, com a posição da música na primeira amostra (nula se não se conseguiu medir). */
    fun stop(): Pair<ShortArray, Double?> {
        on = false; thread.join(1500)
        val out = ShortArray(parts.sumOf { it.size }); var at = 0
        for (p in parts) { p.copyInto(out, at); at += p.size }
        return out to offsets.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
    }
}
