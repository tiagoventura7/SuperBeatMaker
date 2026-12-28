package com.tiagoventura.superbeatmaker.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Muda a duração sem mudar o tom (WSOLA). */
object Stretch {
    private const val WIN = 2048
    private const val HOP = WIN / 2
    private const val SEEK = 600

    fun toFrames(src: Pcm, outFrames: Int): Pcm {
        val n = src.frames
        if (n == outFrames || n < WIN * 2 || outFrames < WIN * 2) return fit(src, outFrames)
        val ratio = n.toDouble() / outFrames
        val s = src.data
        val win = FloatArray(WIN) { (0.5 - 0.5 * cos(2 * PI * it / WIN)).toFloat() }
        val out = FloatArray(outFrames * 2)
        val norm = FloatArray(outFrames)
        val mono = FloatArray(n) { (s[2 * it] + s[2 * it + 1]) * 0.5f }
        var prev = 0
        var o = -HOP
        var first = true
        while (o < outFrames) {
            val target = (o * ratio).toInt()
            var pos = target
            if (!first) {
                // Procura o bloco que melhor continua o anterior.
                val want = prev + HOP
                var best = -Float.MAX_VALUE
                var d = -SEEK
                fun score(p: Int): Float {
                    var c = 0f; var e = 1f; var i = 0
                    while (i < HOP) {
                        val a = want + i; val b = p + i
                        if (a in 0 until n && b in 0 until n) { c += mono[a] * mono[b]; e += mono[b] * mono[b] }
                        i += 4
                    }
                    return c / sqrt(e)
                }
                while (d <= SEEK) { val v = score(target + d); if (v > best) { best = v; pos = target + d }; d += 8 }
                val c0 = pos
                for (k in -7..7) { val v = score(c0 + k); if (v > best) { best = v; pos = c0 + k } }
            }
            first = false
            for (i in 0 until WIN) {
                val a = o + i; val b = pos + i
                if (a < 0 || a >= outFrames || b < 0 || b >= n) continue
                out[2 * a] += s[2 * b] * win[i]; out[2 * a + 1] += s[2 * b + 1] * win[i]; norm[a] += win[i]
            }
            prev = pos
            o += HOP
        }
        val r = ShortArray(outFrames * 2)
        for (i in 0 until outFrames) {
            val g = if (norm[i] > 0.05f) 1f / norm[i] else 1f
            r[2 * i] = (out[2 * i] * g).toInt().coerceIn(-32768, 32767).toShort()
            r[2 * i + 1] = (out[2 * i + 1] * g).toInt().coerceIn(-32768, 32767).toShort()
        }
        return Pcm(r)
    }

    private fun fit(src: Pcm, outFrames: Int): Pcm = if (src.frames == outFrames) src else Pcm(src.data.copyOf(outFrames * 2))
}

/** Estima o tempo (BPM) de uma música a partir dos ataques. */
object Tempo {
    fun detect(mono: FloatArray, sr: Int = SR): Double? {
        val hop = 256
        val n = mono.size / hop
        if (n < 200) return null
        // Novidade em três bandas simples: graves, médios e agudos.
        val nov = FloatArray(n)
        val prev = FloatArray(3)
        var a = 0f; var b = 0f
        val ka = (1 - exp(-2 * PI * 180 / sr)).toFloat(); val kb = (1 - exp(-2 * PI * 2500 / sr)).toFloat()
        for (i in 0 until n) {
            val e = FloatArray(3)
            for (j in i * hop until (i + 1) * hop) {
                val x = mono[j]; a += ka * (x - a); b += kb * (x - b)
                e[0] += a * a; e[1] += (b - a) * (b - a); e[2] += (x - b) * (x - b)
            }
            for (k in 0..2) { val v = ln(1 + 2000 * e[k] / hop); nov[i] += max(0f, v - prev[k]); prev[k] = v }
        }
        val w = 40
        val clean = FloatArray(n)
        var sum = 0f
        for (i in 0 until min(w, n)) sum += nov[i]
        for (i in 0 until n) {
            val lo = max(0, i - w); val hi = min(n, i + w)
            clean[i] = max(0f, nov[i] - sum / (hi - lo))
            if (i + w < n) sum += nov[i + w]
            if (i - w >= 0) sum -= nov[i - w]
        }
        if (clean.all { it < 1e-4f }) return null
        val fr = sr.toDouble() / hop
        val maxLag = min(n - 2, (fr * 60 / 50 * 16).toInt())
        val ac = FloatArray(maxLag + 2)
        for (lag in 1..maxLag) { var s = 0f; for (i in 0 until n - lag) s += clean[i] * clean[i + lag]; ac[lag] = s / (n - lag) }
        fun at(l: Double): Double { val i = l.toInt(); if (i + 1 > maxLag) return -1.0; val f = l - i; return ac[i] * (1 - f) + ac[i + 1] * f }
        fun score(bpm: Double, reach: Int): Double {
            val lag = fr * 60 / bpm; var s = 0.0; var c = 0
            for (k in 1..reach) { val v = at(lag * k); if (v >= 0) { s += v * (if (k % 4 == 0) 1.5 else 1.0); c++ } }
            return if (c == 0) 0.0 else s / c
        }
        var best = 0.0; var bpm = 0.0; var x = 65.0
        while (x <= 190) {
            val prior = exp(-0.5 * (ln(x / 118) / 0.42).let { it * it })
            val v = score(x, 4) * prior
            if (v > best) { best = v; bpm = x }
            x += 0.25
        }
        if (bpm == 0.0) return null
        // Afinação com atrasos longos, onde pequenos erros se notam.
        for ((span, step) in listOf(1.2 to 0.05, 0.3 to 0.02)) {
            var b2 = 0.0; var r = bpm; var y = bpm - span
            while (y <= bpm + span) { val v = score(y, 16); if (v > b2) { b2 = v; r = y }; y += step }
            bpm = r
        }
        val near = Math.round(bpm).toDouble()
        return if (abs(bpm - near) < 0.12) near else Math.round(bpm * 100) / 100.0
    }
}

object Peaks {
    /** Máximos por fatia (0..1), para desenhar formas de onda. */
    fun of(p: Pcm, buckets: Int): FloatArray {
        val o = FloatArray(buckets); val n = p.frames
        for (b in 0 until buckets) {
            var m = 0; val from = (b.toLong() * n / buckets).toInt(); val to = max(from + 1, ((b + 1L) * n / buckets).toInt()); var i = from
            while (i < min(to, n)) { m = max(m, abs(p.data[2 * i].toInt())); i += 2 }
            o[b] = m / 32768f
        }
        return o
    }
}
