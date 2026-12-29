package com.tiagoventura.superbeatmaker.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Gravação pronta a usar. [step] é o sítio onde encaixa na timeline, se foi feita por cima da mix. */
class Take(val pcm: Pcm, val step: Int?, val quiet: Boolean) {
    companion object {
        private const val BEFORE = SR * 6 / 100
        private const val AFTER = SR / 4

        /**
         * Tira o silêncio das pontas e acerta o volume.
         * [song] é a posição da música (em frames) a que corresponde a primeira amostra gravada.
         */
        fun of(mono: ShortArray, song: Double?, bpm: Int): Take {
            var peak = 0; for (x in mono) peak = max(peak, abs(x.toInt()))
            val quiet = peak < 330
            val thr = max(peak / 25, 130)
            var first = 0; var last = mono.size
            if (!quiet) { first = mono.indexOfFirst { abs(it.toInt()) >= thr }; last = mono.indexOfLast { abs(it.toInt()) >= thr } + 1 }
            var from = max(0, first - BEFORE); val to = min(mono.size, last + AFTER)
            // Gravado antes do compasso 1 não tem lugar na timeline.
            if (song != null && song + from < 0) from = min(to, (-song).toInt())
            val fps = framesPerStep(bpm)
            val at = song?.let { max(0.0, it + from) }
            val step = at?.let { floor(it / fps).toInt() }
            // A timeline anda de semicolcheia em semicolcheia: o que falta até lá é preenchido com silêncio.
            val pad = if (at != null) (at - step!! * fps).toInt() else 0
            val gain = if (quiet) 1f else min(6f, 0.9f * 32767 / peak)
            val n = max(1, to - from); val out = ShortArray((pad + n) * 2); val fade = min(n / 2, 220)
            for (i in 0 until to - from) {
                val e = min(1f, min(i, n - 1 - i) / fade.coerceAtLeast(1).toFloat())
                val v = (mono[from + i] * gain * e).toInt().coerceIn(-32768, 32767).toShort()
                out[2 * (pad + i)] = v; out[2 * (pad + i) + 1] = v
            }
            return Take(Pcm(out), step, quiet)
        }
    }
}
