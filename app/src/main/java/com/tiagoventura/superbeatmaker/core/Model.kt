package com.tiagoventura.superbeatmaker.core

import kotlin.math.roundToInt

const val SR = 44100
const val STEPS_PER_BEAT = 4
const val STEPS_PER_BAR = 16
const val TRACK_COUNT = 12

/** Áudio estéreo intercalado de 16 bits a 44,1 kHz. */
class Pcm(val data: ShortArray) {
    val frames: Int get() = data.size / 2
}

data class Clip(
    val id: Long,
    val sampleId: String,
    val track: Int,
    /** Posição e duração em semicolcheias (16 por compasso). */
    val start: Int,
    val length: Int,
    /** Avanço dentro do sample, também em semicolcheias. */
    val offset: Int = 0,
    val gain: Float = 1f,
    /** Mudança de tom em meios-tons, sem mexer na duração. */
    val pitch: Float = 0f,
    /** Duração em relação ao original (2 = o dobro), sem mexer no tom. */
    val stretch: Float = 1f,
) {
    /** Identifica o som tal como este bloco o usa. Sem alterações é o próprio sample. */
    val voiceId: String get() = if (pitch == 0f && stretch == 1f) sampleId else "$sampleId|$pitch|$stretch"
    val end: Int get() = start + length
}

data class Track(val volume: Float = 0.8f, val pan: Float = 0f, val muted: Boolean = false, val solo: Boolean = false)

data class Project(
    val name: String = "",
    val bpm: Int = 120,
    /** Meios-tons em relação a Lá menor (-5..6). */
    val key: Int = 0,
    val tracks: List<Track> = List(TRACK_COUNT) { Track() },
    val clips: List<Clip> = emptyList(),
    val nextId: Long = 1,
) {
    val endStep: Int get() = clips.maxOfOrNull { it.end } ?: 0
    /** Fim da música arredondado ao compasso. */
    val endBarStep: Int get() = ((endStep + STEPS_PER_BAR - 1) / STEPS_PER_BAR) * STEPS_PER_BAR
}

fun framesPerStep(bpm: Double): Double = SR * 60.0 / bpm / STEPS_PER_BEAT
fun framesPerStep(bpm: Int): Double = framesPerStep(bpm.toDouble())

/** Duração de um loop depois de esticado: sempre um número certo de semicolcheias, para repetir a compasso. */
fun stretchedSteps(steps: Int, stretch: Float) = (steps * stretch).roundToInt().coerceAtLeast(1)
fun stepToFrame(step: Int, bpm: Int): Long = Math.round(step * framesPerStep(bpm))

/** Operações sobre a timeline. Devolvem sempre um projeto novo, o que torna o "anular" trivial. */
object Edit {
    /** Coloca [clip], cortando o que estiver por baixo na mesma pista. */
    fun place(p: Project, clip: Clip): Project {
        val c = clip.copy(
            track = clip.track.coerceIn(0, p.tracks.size - 1),
            start = clip.start.coerceAtLeast(0),
            length = clip.length.coerceAtLeast(1),
        )
        var next = p.nextId
        val out = ArrayList<Clip>()
        for (o in p.clips) {
            if (o.id == c.id) continue
            if (o.track != c.track || o.end <= c.start || o.start >= c.end) { out += o; continue }
            val left = c.start - o.start
            val right = o.end - c.end
            if (left > 0) out += o.copy(length = left)
            if (right > 0) {
                val cut = c.end - o.start
                val id = if (left > 0) next++ else o.id
                out += o.copy(id = id, start = c.end, length = right, offset = o.offset + cut)
            }
        }
        out += c
        return p.copy(clips = out, nextId = next)
    }

    fun add(p: Project, sampleId: String, track: Int, start: Int, length: Int): Pair<Project, Long> {
        val id = p.nextId
        return place(p.copy(nextId = id + 1), Clip(id, sampleId, track, start, length)) to id
    }

    fun remove(p: Project, id: Long) = p.copy(clips = p.clips.filter { it.id != id })

    fun duplicate(p: Project, id: Long): Pair<Project, Long> {
        val c = p.clips.firstOrNull { it.id == id } ?: return p to id
        val n = p.nextId
        return place(p.copy(nextId = n + 1), c.copy(id = n, start = c.end)) to n
    }

    fun split(p: Project, id: Long, step: Int): Project {
        val c = p.clips.firstOrNull { it.id == id } ?: return p
        if (step <= c.start || step >= c.end) return p
        val a = c.copy(length = step - c.start)
        val b = c.copy(id = p.nextId, start = step, length = c.end - step, offset = c.offset + step - c.start)
        return p.copy(clips = p.clips.filter { it.id != id } + a + b, nextId = p.nextId + 1)
    }

    /** Puxa o início do bloco sem mexer no fim. [loop] é a duração do loop, ou nula se o som não repete. */
    fun trimStart(p: Project, id: Long, start: Int, loop: Int?): Project {
        val c = p.clips.firstOrNull { it.id == id } ?: return p
        val s = start.coerceIn(if (loop == null) maxOf(0, c.start - c.offset) else 0, c.end - 1)
        val off = c.offset + s - c.start
        return place(p, c.copy(start = s, length = c.end - s, offset = if (loop == null) off else off.mod(loop)))
    }

    /** Muda tom e duração de blocos. O tamanho acompanha a duração, mas nunca apaga o bloco seguinte. */
    fun shape(p: Project, ids: Set<Long>, pitch: Float, stretch: Float): Project = p.copy(clips = p.clips.map { c ->
        if (c.id !in ids) return@map c
        val k = stretch / c.stretch
        val room = (p.clips.filter { it.track == c.track && it.start >= c.end }.minOfOrNull { it.start } ?: Int.MAX_VALUE) - c.start
        c.copy(pitch = pitch, stretch = stretch, length = (c.length * k).roundToInt().coerceIn(1, room), offset = (c.offset * k).roundToInt())
    })

    /** Esvazia um intervalo em todas as pistas, cortando os blocos que o atravessam. */
    fun clear(p: Project, from: Int, to: Int): Project {
        var next = p.nextId; val out = ArrayList<Clip>()
        for (c in p.clips) {
            if (c.end <= from || c.start >= to) { out += c; continue }
            if (c.start < from) out += c.copy(length = from - c.start)
            if (c.end > to) out += c.copy(id = if (c.start < from) next++ else c.id, start = to, length = c.end - to, offset = c.offset + to - c.start)
        }
        return p.copy(clips = out, nextId = next)
    }

    /** Copia o que está num intervalo para logo a seguir. */
    fun repeat(p: Project, from: Int, to: Int): Project {
        var q = p
        for (c in p.clips) {
            val a = maxOf(c.start, from); val b = minOf(c.end, to); if (b <= a) continue
            val id = q.nextId
            q = place(q.copy(nextId = id + 1), c.copy(id = id, start = a + to - from, length = b - a, offset = c.offset + a - c.start))
        }
        return q
    }

    fun update(p: Project, id: Long, f: (Clip) -> Clip) = p.copy(clips = p.clips.map { if (it.id == id) f(it) else it })

    /** Primeira pista livre no intervalo pedido, ou a última se estiverem todas ocupadas. */
    fun freeTrack(p: Project, start: Int, length: Int): Int =
        p.tracks.indices.firstOrNull { t -> p.clips.none { it.track == t && it.end > start && it.start < start + length } }
            ?: (p.tracks.size - 1)
}

fun formatTime(seconds: Double): String {
    val t = (seconds * 10).roundToInt().coerceAtLeast(0)
    return "%d:%02d.%d".format(t / 600, t / 10 % 60, t % 10)
}
