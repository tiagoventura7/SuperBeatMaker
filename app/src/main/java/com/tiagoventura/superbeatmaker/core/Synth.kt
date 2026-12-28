package com.tiagoventura.superbeatmaker.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh
import kotlin.random.Random

private const val TAU = 2 * PI

fun midiHz(m: Double) = 440.0 * 2.0.pow((m - 69) / 12)

/** Buffer estéreo circular: o que passa do fim volta ao início, para os loops encaixarem sem cortes. */
class Buf(val n: Int, val wrap: Boolean = true) {
    val l = FloatArray(n)
    val r = FloatArray(n)

    fun mix(src: FloatArray, at: Int, gain: Float, pan: Float = 0f) {
        val gl = gain * sqrt((1 - pan) / 2) * 1.4142f
        val gr = gain * sqrt((1 + pan) / 2) * 1.4142f
        var j = at
        for (s in src) {
            if (j >= n) { if (!wrap) return; j %= n }
            l[j] += s * gl; r[j] += s * gr
            j++
        }
    }

    fun echo(delay: Int, feedback: Float, taps: Int, wet: Float) {
        val sl = l.copyOf(); val sr = r.copyOf()
        var g = wet
        for (t in 1..taps) {
            val d = delay * t
            val a = if (t % 2 == 1) sr else sl
            val b = if (t % 2 == 1) sl else sr
            for (i in 0 until n) {
                var j = i - d
                if (j < 0) { if (!wrap) continue; j = ((j % n) + n) % n }
                l[i] += a[j] * g; r[i] += b[j] * g
            }
            g *= feedback
        }
    }

    /** Reverberação por ruído esparso (tipo "velvet"), barata e circular. */
    fun reverb(seconds: Double, wet: Float, seed: Int = 7) {
        val rnd = Random(seed)
        val mono = FloatArray(n) { (l[it] + r[it]) * 0.5f }
        var lp = 0f
        for (i in 0 until n) { lp += 0.35f * (mono[i] - lp); mono[i] = lp }
        val taps = 90
        val span = seconds * SR
        for (ch in 0..1) {
            val out = if (ch == 0) l else r
            for (t in 0 until taps) {
                val d = ((t + rnd.nextDouble()) / taps * span).toInt() + 300
                val g = (wet * exp(-4.5 * d / span) * (if (rnd.nextBoolean()) 1 else -1) * 0.42).toFloat()
                var j = -d
                while (j < 0) { if (!wrap) break; j += n }
                if (!wrap) { for (i in d until n) out[i] += mono[i - d] * g } else
                for (i in 0 until n) { out[i] += mono[j] * g; if (++j == n) j = 0 }
            }
        }
    }

    fun toPcm(peak: Float, maxRms: Float): Pcm {
        for (ch in listOf(l, r)) { val dc = (ch.sumOf { it.toDouble() } / n).toFloat(); if (wrap) for (i in 0 until n) ch[i] -= dc }
        var pk = 1e-6f; var e = 0.0
        for (i in 0 until n) { pk = max(pk, max(abs(l[i]), abs(r[i]))); e += (l[i] * l[i] + r[i] * r[i]) / 2.0 }
        val rms = sqrt(e / n).toFloat()
        val g = min(peak / pk, maxRms / max(rms, 1e-6f)) * 32767f
        val d = ShortArray(n * 2)
        for (i in 0 until n) { d[2 * i] = (l[i] * g).toInt().toShort(); d[2 * i + 1] = (r[i] * g).toInt().toShort() }
        return Pcm(d)
    }
}

/** Filtro de variável de estado (TPT). */
class Svf {
    private var ic1 = 0.0
    private var ic2 = 0.0
    private var g = 0.0
    private var k = 1.0
    private var a1 = 0.0
    var low = 0.0; var band = 0.0; var high = 0.0
    fun set(hz: Double, q: Double) {
        g = tan(PI * hz.coerceIn(20.0, SR * 0.45) / SR); k = 1 / q; a1 = 1 / (1 + g * (g + k))
    }
    fun run(x: Double) {
        val v3 = x - ic2
        band = a1 * (ic1 + g * v3)
        low = ic2 + g * band
        ic1 = 2 * band - ic1; ic2 = 2 * low - ic2
        high = x - k * band - low
    }
}

private inline fun gen(sec: Double, f: (Int, Double) -> Double): FloatArray {
    val n = (sec * SR).toInt()
    val o = FloatArray(n)
    for (i in 0 until n) o[i] = f(i, i.toDouble() / SR).toFloat()
    val fade = min(n / 2, 220)
    for (i in 0 until fade) o[n - 1 - i] *= i / fade.toFloat()
    return o
}

/** Dente de serra e quadrada com correção PolyBLEP (sem aliasing audível). */
class Osc(var hz: Double, var ph: Double = 0.0) {
    private fun blep(t: Double, dt: Double): Double = when {
        t < dt -> { val x = t / dt; x + x - x * x - 1 }
        t > 1 - dt -> { val x = (t - 1) / dt; x * x + x + x + 1 }
        else -> 0.0
    }
    private fun step(): Double { val p = ph; ph += hz / SR; if (ph >= 1) ph -= 1.0; return p }
    fun saw(): Double { val p = step(); return 2 * p - 1 - blep(p, hz / SR) }
    fun pulse(w: Double = 0.5): Double {
        val p = step(); val dt = hz / SR
        var q = p - w; if (q < 0) q += 1.0
        return (if (p < w) 1.0 else -1.0) + blep(p, dt) - blep(q, dt)
    }
    fun sine() = sin(TAU * step())
}

object Drums {
    private val noise = Random(1).let { r -> FloatArray(SR * 2) { r.nextFloat() * 2 - 1 } }
    private fun nz(i: Int, o: Int = 0) = noise[(i + o) % noise.size].toDouble()

    fun kick(f0: Double = 170.0, f1: Double = 48.0, decay: Double = 0.32, drive: Double = 1.6, click: Double = 0.4): FloatArray {
        var ph = 0.0
        return gen(decay * 1.6) { i, t ->
            ph += (f1 + (f0 - f1) * exp(-t * 38)) / SR
            val body = sin(TAU * ph) * exp(-t / decay * 2.6)
            tanh((body + nz(i) * click * exp(-t * 420)) * drive) * 0.95
        }
    }
    fun snare(tone: Double = 190.0, decay: Double = 0.18, snap: Double = 0.8, hp: Double = 1500.0): FloatArray {
        val f = Svf().apply { set(hp, 0.8) }
        return gen(decay * 2.2) { i, t ->
            f.run(nz(i, 991))
            val b = sin(TAU * (tone * t + 0.9 * (1 - exp(-t * 60)))) * exp(-t * 24) * 0.7 + sin(TAU * tone * 1.62 * t) * exp(-t * 34) * 0.3
            tanh((b + f.high * snap * exp(-t / decay * 3)) * 1.4)
        }
    }
    fun clap(decay: Double = 0.16): FloatArray {
        val f = Svf().apply { set(1350.0, 1.6) }
        return gen(decay * 2.4) { i, t ->
            f.run(nz(i, 4021))
            var e = 0.0
            for (k in 0..2) { val d = t - k * 0.0105; if (d >= 0) e = max(e, exp(-d * 260)) }
            if (t > 0.03) e = max(e, exp(-(t - 0.03) / decay * 3) * 0.8)
            f.band * e * 1.7
        }
    }
    fun hat(decay: Double = 0.045, tone: Double = 1.0): FloatArray {
        val fr = doubleArrayOf(263.0, 400.0, 421.0, 474.0, 587.0, 845.0)
        val f = Svf().apply { set(7600.0, 0.9) }
        return gen(decay * 4 + 0.01) { i, t ->
            var m = 0.0
            for (x in fr) m += if ((x * tone * 4.1 * t) % 1.0 < 0.5) 1.0 else -1.0
            f.run(m / 6 * 0.8 + nz(i, 777) * 0.6)
            f.high * exp(-t / decay) * 0.8
        }
    }
    fun crash(decay: Double = 1.1): FloatArray {
        val f = Svf().apply { set(4200.0, 0.7) }
        return gen(decay * 2.4) { i, t ->
            var m = 0.0
            for (x in intArrayOf(1187, 1553, 2011, 2467, 3089, 3571)) m += if ((x * 1.37 * t) % 1.0 < 0.5) 1.0 else -1.0
            f.run(m / 6 * 0.6 + nz(i, 50)); f.high * exp(-t / decay * 2) * 0.7
        }
    }
    fun shaker(decay: Double = 0.05): FloatArray {
        val f = Svf().apply { set(5200.0, 1.4) }
        return gen(decay * 3) { i, t -> f.run(nz(i, 333)); f.band * min(1.0, t * 160) * exp(-t / decay) }
    }
    fun tom(hz: Double, decay: Double = 0.28): FloatArray {
        var ph = 0.0
        return gen(decay * 2) { i, t ->
            ph += hz * (1 + 0.7 * exp(-t * 28)) / SR
            tanh(sin(TAU * ph) * exp(-t / decay * 2.6) * 1.4 + nz(i) * 0.12 * exp(-t * 90))
        }
    }
    fun conga(hz: Double): FloatArray = gen(0.32) { i, t ->
        (sin(TAU * hz * t) * exp(-t * 15) + sin(TAU * hz * 1.51 * t) * exp(-t * 32) * 0.4 + nz(i, 9) * 0.3 * exp(-t * 260)) * 0.9
    }
    fun rim(): FloatArray = gen(0.06) { i, t -> (sin(TAU * 1720 * t) + sin(TAU * 2410 * t) * 0.6 + nz(i) * 0.3) * exp(-t * 95) * 0.7 }
    fun cowbell(): FloatArray {
        val a = Osc(562.0); val b = Osc(845.0); val f = Svf().apply { set(1500.0, 1.2) }
        return gen(0.3) { _, t -> f.run(a.pulse() + b.pulse()); f.band * (exp(-t * 60) * 0.6 + exp(-t * 12) * 0.4) }
    }
    fun scratch(up: Boolean): FloatArray {
        val f = Svf(); val o = Osc(300.0)
        return gen(0.2) { i, t ->
            val x = t / 0.2; val s = sin(PI * x); val c = if (up) x else 1 - x
            f.set(500 + 3200 * s * (0.4 + c), 2.8); o.hz = 160 + 700 * s * (0.3 + c)
            f.run(nz(i, 61) * 0.8 + o.saw() * 0.5); f.band * s
        }
    }
    fun noiseAt(i: Int) = nz(i, 12345)
}

object Tones {
    fun bass(m: Double, sec: Double, cut: Double = 700.0, res: Double = 1.2, env: Double = 1200.0, sub: Double = 0.6, dec: Double = 7.0): FloatArray {
        val hz = midiHz(m); val a = Osc(hz); val b = Osc(hz * 1.004, 0.3); val s = Osc(hz / (if (m > 40) 2 else 1)); val f = Svf()
        return gen(sec) { _, t ->
            f.set(cut + env * exp(-t * dec), res); f.run((a.saw() + b.saw()) * 0.4)
            tanh((f.low + s.sine() * sub) * 1.3) * min(1.0, t * 500) * min(1.0, (sec - t) * 90)
        }
    }
    fun sub(m: Double, sec: Double, glide: Double = 0.0): FloatArray {
        var ph = 0.0
        return gen(sec) { _, t ->
            ph += midiHz(m + glide * exp(-t * 22)) / SR
            tanh(sin(TAU * ph) * 1.9) * min(1.0, t * 300) * exp(-t * 0.9) * min(1.0, (sec - t) * 60)
        }
    }
    fun acid(m: Double, sec: Double, cut: Double, accent: Double, from: Double = m): FloatArray {
        val o = Osc(midiHz(m)); val f = Svf()
        return gen(sec) { _, t ->
            o.hz = midiHz(m + (from - m) * exp(-t * 60))
            f.set(cut + (900 + 2600 * accent) * exp(-t * 14), 7.5); f.run(o.saw() * 0.55)
            tanh(f.low * 1.6) * (0.7 + 0.3 * accent) * min(1.0, t * 700) * min(1.0, (sec - t) * 140)
        }
    }
    fun reese(m: Double, sec: Double): FloatArray {
        val o = doubleArrayOf(0.988, 1.0, 1.013).mapIndexed { i, d -> Osc(midiHz(m) * d, i * 0.31) }
        val s = Osc(midiHz(m)); val f = Svf()
        return gen(sec) { _, t ->
            f.set(420 + 260 * sin(TAU * 0.8 * t), 1.1); f.run(o.sumOf { it.saw() } * 0.33)
            tanh(f.low * 1.7 + s.sine() * 0.4) * min(1.0, t * 200) * min(1.0, (sec - t) * 60)
        }
    }
    fun epiano(m: Double, sec: Double, bright: Double = 1.0): FloatArray {
        val w = TAU * midiHz(m)
        return gen(sec) { _, t ->
            val md = sin(w * 14 * t) * exp(-t * 22) * 0.35 * bright + sin(w * t) * exp(-t * 3) * 1.1 * bright
            sin(w * t + md) * exp(-t * 2.3) * min(1.0, t * 700) * min(1.0, (sec - t) * 40)
        }
    }
    fun piano(m: Double, sec: Double): FloatArray {
        val hz = midiHz(m); val amp = doubleArrayOf(1.0, 0.62, 0.36, 0.25, 0.15, 0.1, 0.07)
        return gen(sec) { i, t ->
            var s = 0.0
            for (k in amp.indices) {
                val h = hz * (k + 1) * sqrt(1 + 0.0004 * (k + 1) * (k + 1))
                if (h < 15000) s += (sin(TAU * h * t) + sin(TAU * h * 1.0009 * t)) * 0.5 * amp[k] * exp(-t * (1.8 + k * 1.3))
            }
            (s * 0.6 + Drums.noiseAt(i) * 0.05 * exp(-t * 180)) * min(1.0, t * 900) * min(1.0, (sec - t) * 40)
        }
    }
    fun organ(m: Double, sec: Double): FloatArray {
        val w = TAU * midiHz(m)
        return gen(sec) { _, t ->
            (sin(w * t) + sin(w * 2 * t) * 0.7 + sin(w * 3 * t) * 0.45 + sin(w * 4 * t) * 0.2 + sin(w * 6 * t) * exp(-t * 26) * 0.6) * 0.4 *
                min(1.0, t * 400) * min(1.0, (sec - t) * 120)
        }
    }
    fun saws(m: Double, sec: Double, voices: Int, spread: Double, c0: Double, c1: Double, att: Double, rel: Double, res: Double = 0.9, pluck: Double = 0.0): FloatArray {
        val rnd = Random(m.toInt() * 31 + voices)
        val os = List(voices) { Osc(midiHz(m + (if (voices == 1) 0.0 else (it.toDouble() / (voices - 1) - 0.5) * spread)), rnd.nextDouble()) }
        val f = Svf(); val g = 1.0 / sqrt(voices.toDouble())
        return gen(sec) { _, t ->
            f.set(if (pluck > 0) c1 + (c0 - c1) * exp(-t * pluck) else c0 + (c1 - c0) * t / sec, res)
            var s = 0.0; for (o in os) s += o.saw()
            f.run(s * g * 0.5)
            f.low * min(1.0, t / att) * min(1.0, (sec - t) / rel) * (if (pluck > 0) exp(-t * pluck * 0.35) else 1.0)
        }
    }
    fun square(m: Double, sec: Double, vib: Double = 0.0): FloatArray {
        val o = Osc(midiHz(m)); val f = Svf().apply { set(3800.0, 0.8) }
        return gen(sec) { _, t ->
            o.hz = midiHz(m + vib * sin(TAU * 5.6 * t) * min(1.0, t * 5)); f.run(o.pulse(0.5 - 0.2 * sin(TAU * 0.7 * t)) * 0.5)
            f.low * min(1.0, t * 300) * min(1.0, (sec - t) * 60)
        }
    }
    /** Corda dedilhada (Karplus-Strong). */
    fun string(m: Double, sec: Double, damp: Double = 0.5, sustain: Double = 0.996, seed: Int = 0): FloatArray {
        val per = SR / midiHz(m) - 0.5; val len = per.toInt(); val frac = per - len
        val rnd = Random(m.toInt() + seed * 97); var lp = 0.0
        val d = DoubleArray(len + 2) { lp += 0.55 * ((rnd.nextDouble() * 2 - 1) - lp); lp }
        var p = 0; var prev = 0.0
        return gen(sec) { _, t ->
            val sz = len + 1
            val a = d[p]; val b = d[(p + 1) % sz]
            val x = b + (a - b) * frac // atraso total: len + frac
            val y = (x * (1 - damp) + prev * damp) * sustain
            prev = x; d[p] = y; p = (p + 1) % sz
            x * 0.9 * min(1.0, (sec - t) * 60)
        }
    }
    /** Voz sintética: serra através de três formantes que passam de uma vogal à outra. */
    fun vox(m: Double, sec: Double, v0: DoubleArray, v1: DoubleArray, att: Double = 0.03, breath: Double = 0.08): FloatArray {
        val o = List(3) { Osc(midiHz(m + (it - 1) * 0.09), it * 0.37) }
        val fs = List(3) { Svf() }; val amp = doubleArrayOf(1.0, 0.65, 0.3)
        return gen(sec) { i, t ->
            val x = min(1.0, t / sec * 1.5); val vib = 0.18 * sin(TAU * 5.3 * t) * min(1.0, t * 3)
            var s = 0.0
            for (k in 0..2) { o[k].hz = midiHz(m + (k - 1) * 0.09 + vib); s += o[k].saw() }
            s = s * 0.3 + Drums.noiseAt(i) * breath
            var y = 0.0
            for (k in 0..2) { if (i and 31 == 0) fs[k].set(v0[k] + (v1[k] - v0[k]) * x, 9.0); fs[k].run(s); y += fs[k].band / 3 * amp[k] }
            y * min(1.0, t / att) * min(1.0, (sec - t) * 20)
        }
    }
    val AH = doubleArrayOf(780.0, 1220.0, 2650.0)
    val OH = doubleArrayOf(430.0, 820.0, 2450.0)
    val EE = doubleArrayOf(300.0, 2250.0, 3000.0)
    val OO = doubleArrayOf(320.0, 700.0, 2300.0)
    val EH = doubleArrayOf(560.0, 1800.0, 2550.0)
}
