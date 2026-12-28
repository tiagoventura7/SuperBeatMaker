package com.tiagoventura.superbeatmaker.core

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Som pronto a tocar: dados já ao tempo do projeto e quantas semicolcheias ocupa. */
class Voice(val pcm: Pcm, val steps: Int, val loops: Boolean)

class Event(val start: Long, val end: Long, val pcm: Pcm, val offset: Int, val gain: Float, val track: Int)

class Arrangement(val events: Array<Event>, val endFrame: Long) {
    companion object {
        val EMPTY = Arrangement(emptyArray(), 0)

        fun compile(p: Project, voice: (String) -> Voice?): Arrangement {
            val ev = ArrayList<Event>()
            for (c in p.clips) {
                val v = voice(c.sampleId) ?: continue
                val endF = stepToFrame(c.end, p.bpm)
                if (!v.loops) {
                    val off = stepToFrame(c.offset, p.bpm).toInt()
                    val s = stepToFrame(c.start, p.bpm)
                    val e = min(endF, s + v.pcm.frames - off)
                    if (e > s) ev += Event(s, e, v.pcm, off, c.gain, c.track)
                    continue
                }
                var skip = c.offset % v.steps
                var at = c.start
                while (at < c.end) {
                    val s = stepToFrame(at, p.bpm); val off = stepToFrame(skip, p.bpm).toInt()
                    val nxt = at + v.steps - skip
                    val e = min(endF, stepToFrame(nxt, p.bpm))
                    if (e > s) ev += Event(s, e, v.pcm, off, c.gain, c.track)
                    at = nxt; skip = 0
                }
            }
            ev.sortBy { it.start }
            return Arrangement(ev.toTypedArray(), stepToFrame(p.endBarStep, p.bpm))
        }
    }
}

/** Ganhos por pista, já com mudo, solo e panorâmica aplicados. */
class TrackGains(tracks: List<Track>) {
    val l = FloatArray(tracks.size); val r = FloatArray(tracks.size)
    init {
        val solo = tracks.any { it.solo }
        tracks.forEachIndexed { i, t ->
            val g = if (t.muted || (solo && !t.solo)) 0f else t.volume * t.volume * 1.25f
            l[i] = g * sqrt(1 - t.pan.coerceIn(-1f, 1f)); r[i] = g * sqrt(1 + t.pan.coerceIn(-1f, 1f))
        }
    }
}

object Mixer {
    private const val FADE = 96

    /** Soma em [out] (estéreo intercalado) os [frames] a partir de [from]. */
    fun mix(a: Arrangement, g: TrackGains, from: Long, frames: Int, out: FloatArray, outOffset: Int = 0) {
        val to = from + frames
        for (e in a.events) {
            if (e.start >= to) break
            if (e.end <= from) continue
            val gl = g.l[e.track] * e.gain / 32768f; val gr = g.r[e.track] * e.gain / 32768f
            if (gl == 0f && gr == 0f) continue
            val s = maxOf(e.start, from); val t = minOf(e.end, to)
            val d = e.pcm.data; val lim = e.pcm.frames
            var src = (s - e.start).toInt() + e.offset; var dst = outOffset + ((s - from) * 2).toInt()
            var pos = s - e.start; var left = e.end - s
            // Só há fade de entrada quando se começa a meio do som, para não amaciar os ataques.
            val fadeIn = e.offset > 0
            for (k in 0 until (t - s).toInt()) {
                if (src >= lim) break
                var f = 1f
                if (fadeIn && pos < FADE) f = pos / FADE.toFloat()
                if (left < FADE) f *= left / FADE.toFloat()
                out[dst] += d[2 * src] * gl * f; out[dst + 1] += d[2 * src + 1] * gr * f
                src++; dst += 2; pos++; left--
            }
        }
    }

    /** Limitador suave: linear até 0,7 e depois arredonda até 1. */
    fun limit(x: Float): Float {
        val a = abs(x); if (a <= 0.7f) return x
        val y = 0.7f + 0.3f * (1 - 1 / (1 + (a - 0.7f) / 0.3f))
        return if (x < 0) -y else y
    }

    /** Mistura completa para exportar, em blocos. */
    fun render(a: Arrangement, g: TrackGains, sink: (ShortArray, Int) -> Unit, progress: (Float) -> Unit = {}) {
        val block = 4096; val f = FloatArray(block * 2); val s = ShortArray(block * 2); var pos = 0L
        while (pos < a.endFrame) {
            val n = min(block.toLong(), a.endFrame - pos).toInt()
            f.fill(0f); mix(a, g, pos, n, f)
            for (i in 0 until n * 2) s[i] = (limit(f[i]) * 32767f).toInt().toShort()
            sink(s, n); pos += n; progress(pos.toFloat() / a.endFrame)
        }
    }
}
