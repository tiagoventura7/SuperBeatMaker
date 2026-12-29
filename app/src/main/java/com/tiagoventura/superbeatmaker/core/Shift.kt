package com.tiagoventura.superbeatmaker.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Muda o tom e a duração de um som, cada um sem mexer no outro. */
object Shift {
    private const val PAD = 8192
    private const val JOIN = 256

    /** [semis] em meios-tons (aceita frações); o resultado tem exatamente [out] frames. */
    fun process(src: Pcm, semis: Float, out: Int, loop: Boolean): Pcm {
        if (src.frames == 0 || (abs(semis) < 0.005f && out == src.frames)) return src
        val r = 2.0.pow(semis / 12.0)
        // Primeiro reamostra (muda tom e duração); depois estica até à duração pedida sem voltar a mexer no tom.
        if (!loop) return Stretch.toFrames(if (abs(semis) < 0.005f) src else resample(src, r), out)
        // Num loop, processa também um pouco antes e depois, para a volta ao início não se notar.
        val n = src.frames; val d = src.data
        val ext = ShortArray((n + 2 * PAD) * 2) { val f = (it / 2 - PAD).mod(n); d[2 * f + it % 2] }
        val y = Stretch.toFrames(if (abs(semis) < 0.005f) Pcm(ext) else resample(Pcm(ext), r), Math.round(out.toDouble() * (n + 2 * PAD) / n).toInt())
        val s = Math.round(out.toDouble() * PAD / n).toInt(); val o = ShortArray(out * 2)
        for (i in 0 until out) for (c in 0..1) {
            val a = y.data.getOrElse(2 * (s + i) + c) { 0 }.toFloat()
            o[2 * i + c] = (if (i < JOIN) { val m = i / JOIN.toFloat(); a * m + y.data.getOrElse(2 * (s + out + i) + c) { 0 } * (1 - m) } else a).toInt().toShort()
        }
        return Pcm(o)
    }

    /** Lê o som [r] vezes mais depressa, com filtro para os agudos não se dobrarem. */
    fun resample(src: Pcm, r: Double): Pcm {
        val n = src.frames; val m = max(1, (n / r).toInt()); val d = src.data
        val cut = min(1.0, 1 / r); val half = ceil(8 / cut).toInt(); val phases = 256; val w = 2 * half
        val table = FloatArray((phases + 1) * w)
        for (p in 0..phases) {
            var sum = 0.0; val at = p * w
            for (k in 0 until w) {
                val x = k - half + 1 - p / phases.toDouble()
                val s = if (abs(x) < 1e-9) cut else sin(PI * x * cut) / (PI * x)
                val v = if (abs(x) >= half) 0.0 else s * (0.5 + 0.5 * cos(PI * x / half))
                table[at + k] = v.toFloat(); sum += v
            }
            for (k in 0 until w) table[at + k] = (table[at + k] / sum).toFloat()
        }
        val o = ShortArray(m * 2)
        for (i in 0 until m) {
            val pos = i * r; val b = pos.toInt(); val t = Math.round((pos - b) * phases).toInt() * w
            var l = 0f; var q = 0f
            for (k in 0 until w) { val j = b + k - half + 1; if (j < 0 || j >= n) continue; val g = table[t + k]; l += d[2 * j] * g; q += d[2 * j + 1] * g }
            o[2 * i] = l.toInt().coerceIn(-32768, 32767).toShort(); o[2 * i + 1] = q.toInt().coerceIn(-32768, 32767).toShort()
        }
        return Pcm(o)
    }
}
