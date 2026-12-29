package com.tiagoventura.superbeatmaker.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

enum class Cat(val pt: String, val en: String, val color: Long) {
    DRUMS("Bateria", "Drums", 0xFFFF6B4A),
    PERC("Percussão", "Percussion", 0xFFFFA63D),
    HITS("Batidas soltas", "One-shots", 0xFFFFD84D),
    BASS("Baixo", "Bass", 0xFF5BD66F),
    KEYS("Teclas", "Keys", 0xFF38CFC4),
    SYNTH("Sintetizador", "Synth", 0xFF4FA8FF),
    GUITAR("Guitarra", "Guitar", 0xFFD59A6A),
    PADS("Pads e cordas", "Pads & strings", 0xFF9A8CFF),
    VOICE("Voz", "Voice", 0xFFF27BC4),
    FX("Efeitos", "FX", 0xFFB4BCC8),
    MINE("Os meus", "Mine", 0xFFF4F1EA),
}

/** Um som de fábrica. É calculado ao tempo e tom do projeto, por isso encaixa sempre. */
class Builtin(val id: String, val name: String, val cat: Cat, val steps: Int, val loops: Boolean, val tonal: Boolean, val render: (Ctx) -> Pcm)

/** Contexto de síntese: tempo, tom e ajudas para posicionar notas. */
class Ctx(val bpm: Double, val key: Int, val steps: Int, loops: Boolean) {
    val fps = framesPerStep(bpm)
    val stepSec = fps / SR
    val buf = Buf(Math.round(steps * fps).toInt(), loops)
    fun at(step: Double) = Math.round(step * fps).toInt()

    /** Padrão em texto: um caráter por semicolcheia, '.' é silêncio e 1..9 a intensidade. */
    fun seq(pat: String, voice: FloatArray, gain: Float = 1f, pan: Float = 0f, swing: Double = 0.0) {
        val p = pat.filter { it != ' ' }
        for (s in 0 until steps) {
            val c = p[s % p.length]; if (c == '.') continue
            val v = if (c.isDigit()) c.digitToInt() / 9f else 1f
            buf.mix(voice, at(s + if (s % 2 == 1) swing else 0.0), gain * v * v, pan)
        }
    }
    fun note(step: Double, voice: FloatArray, gain: Float = 1f, pan: Float = 0f) = buf.mix(voice, at(step), gain, pan)
    fun done(peak: Float = 0.89f, rms: Float = 0.2f) = buf.toPcm(peak, rms)
}

object Library {
    /** Parte A: i – VI. Parte B: III – VII. Ligadas dão a progressão clássica de quatro acordes. */
    private val chords = arrayOf(intArrayOf(0, 3, 7), intArrayOf(-4, 0, 3), intArrayOf(-2, 3, 7), intArrayOf(-2, 2, 5))
    private val roots = intArrayOf(0, -4, 3, -2)

    val all: List<Builtin> by lazy { build() }
    private val byId by lazy { all.associateBy { it.id } }
    operator fun get(id: String) = byId[id]

    fun render(b: Builtin, bpm: Int, key: Int): Pcm = render(b, bpm.toDouble(), key)
    fun render(b: Builtin, bpm: Double, key: Int): Pcm = b.render(Ctx(bpm, if (b.tonal) key else 0, b.steps, b.loops))

    private fun build(): List<Builtin> {
        val out = ArrayList<Builtin>()
        fun loop(id: String, name: String, cat: Cat, steps: Int = 32, f: Ctx.() -> Pcm) { out += Builtin(id, name, cat, steps, true, false) { it.f() } }
        fun hit(id: String, name: String, cat: Cat, steps: Int, tonal: Boolean = false, f: Ctx.() -> Pcm) { out += Builtin(id, name, cat, steps, false, tonal) { it.f() } }
        /** Loop melódico em duas versões, A e B. [f] recebe o compasso, o índice do acorde e a tónica (MIDI). */
        fun tonal(id: String, name: String, cat: Cat, rms: Float, fx: Ctx.() -> Unit = {}, f: Ctx.(Int, IntArray, Int) -> Unit) {
            for (part in 0..1) out += Builtin("$id-${"ab"[part]}", "$name ${"AB"[part]}", cat, 32, true, true) { c ->
                for (bar in 0..1) { val i = part * 2 + bar; c.f(bar * 16, IntArray(3) { k -> 57 + c.key + chords[i][k] }, 57 + c.key + roots[i]) }
                c.fx(); c.done(0.85f, rms)
            }
        }

        // ---- Bateria
        loop("dr-house", "House 4x4", Cat.DRUMS) {
            seq("9...9...9...9...", Drums.kick()); seq("....9.......9...", Drums.clap(), .75f)
            seq("..9...9...9...9.", Drums.hat(.13), .42f, .1f); seq("4.3.4.3.4.3.4.35", Drums.hat(.03), .4f, -.15f); done()
        }
        loop("dr-disco", "Disco", Cat.DRUMS) {
            seq("9...9...9...9...", Drums.kick(150.0, 55.0, .24)); seq("....9.......9..3", Drums.snare(210.0, .16), .7f)
            seq("5.9.5.9.5.9.5.9.", Drums.hat(.09), .4f, .12f); seq("6646664666466646", Drums.shaker(), .35f, -.3f); done()
        }
        loop("dr-boombap", "Boom bap", Cat.DRUMS) {
            seq("9......7..9..... 9.....7...96....", Drums.kick(140.0, 52.0, .28, 2.2), swing = .28); seq("....9.......9..2", Drums.snare(180.0, .2, .9), .85f, swing = .28)
            seq("8.6.8.638.6.8.6.", Drums.hat(.04), .42f, .15f, .28); done()
        }
        loop("dr-trap", "Trap", Cat.DRUMS) {
            seq("9.....7...9..... 9..9......7..9..", Drums.kick(150.0, 42.0, .42, 1.8)); seq("........9.......", Drums.clap(.2), .85f); seq("........7.......", Drums.snare(200.0, .16), .5f)
            val h = Drums.hat(.028); seq("8.7.8.7.8.7.8.7. 8.7.8.7.8...8.7.", h, .5f, .1f)
            for (k in 0..7) note(26 + k * .333, h, .16f + k * .04f, .1f); seq("..............6.", Drums.hat(.16), .4f, -.1f); done()
        }
        loop("dr-techno", "Techno", Cat.DRUMS) {
            seq("9...9...9...9...", Drums.kick(210.0, 46.0, .36, 3.0)); seq("..9...9...9...9.", Drums.hat(.08, 1.1), .5f); seq("...4..5....4..6.", Drums.rim(), .5f, .3f)
            seq("....7.......7...", Drums.clap(.1), .5f); buf.reverb(.35, .2f); done()
        }
        loop("dr-dnb", "Drum'n'bass", Cat.DRUMS) {
            seq("9.........9..... 9.........9..4..", Drums.kick(180.0, 58.0, .2, 2.0)); seq("....9..3.4..9..4", Drums.snare(220.0, .16, .9), .85f)
            seq("8.5.8.5.8.5.8.5.", Drums.hat(.04), .4f, .15f); seq("4444444444444444", Drums.shaker(.03), .4f, -.2f); done()
        }
        loop("dr-break", "Breakbeat", Cat.DRUMS) {
            seq("9.9.......99.... 9.9.......9..9..", Drums.kick(160.0, 60.0, .2, 2.0)); seq("....9..4.4..9..4 ....9..4.4....9.", Drums.snare(200.0, .19, 1.0), .85f)
            seq("8.8.8.8.8.8.8.8.", Drums.hat(.06), .42f, .1f); done()
        }
        loop("dr-reggaeton", "Reggaeton", Cat.DRUMS) {
            seq("9...9...9...9...", Drums.kick(150.0, 50.0, .3)); seq("...8..8....8..8.", Drums.snare(230.0, .12, .7), .75f); seq("6.6.6.6.6.6.6.6.", Drums.hat(.035), .35f, .2f); done()
        }
        loop("dr-garage", "UK garage", Cat.DRUMS) {
            seq("9.........8..... 9..7......8.....", Drums.kick(170.0, 54.0, .2)); seq("....9.......9...", Drums.clap(.12), .75f)
            seq("..7..6.7..7..67.", Drums.hat(.035), .45f, .15f, .3); seq("..8...8...8...8.", Drums.hat(.1), .3f, -.1f); done()
        }
        loop("dr-lofi", "Lo-fi", Cat.DRUMS) {
            seq("9......6.9...... 9......6.9....5.", Drums.kick(120.0, 50.0, .24, 1.4, .1), swing = .3); seq("....8.......8...", Drums.rim(), .7f, swing = .3); seq("....7.......7...", Drums.snare(170.0, .13, .4), .5f)
            seq("6.4.6.4.6.4.6.4.", Drums.hat(.03, .8), .3f, .1f, .3); for (i in 0 until buf.n step 1) { val x = Drums.noiseAt(i * 7 % 88000).toFloat(); if (x > .9995f) { buf.l[i] += .12f; buf.r[i] += .08f } }; done()
        }
        loop("dr-rock", "Rock", Cat.DRUMS) {
            seq("9.....7.9.7..... 9.....7.9.7...7.", Drums.kick(140.0, 60.0, .2, 2.2)); seq("....9.......9...", Drums.snare(185.0, .24, 1.0), .9f); seq("9.7.9.7.9.7.9.7.", Drums.hat(.07), .45f, .25f)
            note(0.0, Drums.crash(), .3f, -.3f); buf.reverb(.3, .25f); done()
        }
        loop("dr-fill", "Viragem", Cat.DRUMS, 16) {
            seq("9.......9.......", Drums.kick()); seq("9..9..9.........", Drums.snare(), .8f)
            listOf(210.0 to 8, 210.0 to 9, 160.0 to 10, 160.0 to 11, 120.0 to 12, 120.0 to 13, 90.0 to 14, 90.0 to 15).forEachIndexed { i, (h, s) -> note(s.toDouble(), Drums.tom(h), .8f, .4f - i * .1f) }; done()
        }
        // ---- Percussão
        loop("pc-hats", "Pratos 16", Cat.PERC) { seq("9.6.9.6.9.6.9.67", Drums.hat(.035), .8f, .1f); seq("..............9.", Drums.hat(.18), .6f); done(.6f, .09f) }
        loop("pc-open", "Prato aberto", Cat.PERC) { seq("..9...9...9...9.", Drums.hat(.14), .8f); done(.6f, .1f) }
        loop("pc-shaker", "Shaker", Cat.PERC) { seq("9468946894689468", Drums.shaker(), 1f, .2f, .12); done(.55f, .09f) }
        loop("pc-conga", "Congas", Cat.PERC) { seq("9..6..9...6.9...", Drums.conga(210.0), 1f, -.25f); seq("..5..7..99....76", Drums.conga(290.0), .8f, .25f); buf.reverb(.3, .25f); done(.75f, .14f) }
        loop("pc-latin", "Latino", Cat.PERC) { seq("9..9..9...9.9...", Drums.rim(), .8f, .2f); seq("9...6.6.9...6.6.", Drums.cowbell(), .4f, -.3f); seq("..6..67...6..67.", Drums.conga(250.0), .8f); done(.7f, .13f) }
        loop("pc-toms", "Tribal", Cat.PERC) { seq("9.....6..9....6.", Drums.tom(95.0), 1f, -.2f); seq("...7......7.7...", Drums.tom(140.0), .8f, .2f); seq("......7........7", Drums.tom(190.0), .7f, .4f); buf.reverb(.5, .3f); done(.8f, .16f) }
        loop("pc-clap", "Palmas", Cat.PERC) { seq("....9.......9..4", Drums.clap(), 1f); buf.reverb(.4, .35f); done(.75f, .12f) }
        // ---- Batidas soltas
        hit("ht-kick", "Bombo", Cat.HITS, 4) { note(0.0, Drums.kick()); done(.92f, .4f) }
        hit("ht-808", "Bombo 808", Cat.HITS, 8) { note(0.0, Drums.kick(130.0, 41.0, .9, 1.5, .2)); done(.92f, .4f) }
        hit("ht-snare", "Tarola", Cat.HITS, 4) { note(0.0, Drums.snare()); done(.85f, .3f) }
        hit("ht-clap", "Palma", Cat.HITS, 4) { note(0.0, Drums.clap()); done(.8f, .3f) }
        hit("ht-hat", "Prato fechado", Cat.HITS, 2) { note(0.0, Drums.hat()); done(.55f, .2f) }
        hit("ht-ohat", "Prato aberto", Cat.HITS, 4) { note(0.0, Drums.hat(.18)); done(.55f, .2f) }
        hit("ht-crash", "Crash", Cat.HITS, 16) { note(0.0, Drums.crash()); done(.65f, .2f) }
        hit("ht-tom", "Timbalão", Cat.HITS, 4) { note(0.0, Drums.tom(110.0)); done(.85f, .3f) }
        hit("ht-cow", "Cowbell", Cat.HITS, 4) { note(0.0, Drums.cowbell()); done(.6f, .2f) }
        hit("ht-rim", "Aro", Cat.HITS, 2) { note(0.0, Drums.rim()); done(.65f, .2f) }

        // ---- Baixo
        tonal("bs-house", "House", Cat.BASS, .2f) { b, _, r -> for (s in intArrayOf(2, 6, 10, 14)) note(b + s + .0, Tones.bass(r - 24.0, stepSec * 1.7)); note(b + 15.0, Tones.bass(r - 12.0, stepSec * .9), .7f) }
        tonal("bs-disco", "Disco oitavas", Cat.BASS, .19f) { b, _, r -> for (s in 0..15 step 2) note(b + s + .0, Tones.bass(r - (if (s % 4 == 0) 24.0 else 12.0), stepSec * 1.6, 900.0, 1.0), if (s % 4 == 0) 1f else .8f) }
        tonal("bs-sub", "Sub 808", Cat.BASS, .24f) { b, _, r -> note(b + .0, Tones.sub(r - 24.0, stepSec * 6, 7.0)); note(b + 6.0, Tones.sub(r - 24.0, stepSec * 4)); note(b + 10.0, Tones.sub(r - 24.0, stepSec * 3)); note(b + 13.0, Tones.sub(r - 17.0, stepSec * 3), .9f) }
        tonal("bs-acid", "Acid", Cat.BASS, .17f) { b, _, r ->
            val nt = intArrayOf(0, 0, 12, 0, 3, 0, 12, 10, 0, 0, 15, 12, 0, 7, 0, 10); val ac = "9.99.99.9.99.999"; var prev = r - 24.0
            for (s in 0..15) if (ac[s] != '.') { val m = r - 24.0 + nt[s]; note(b + s + .0, Tones.acid(m, stepSec * 1.05, 260.0 + (b + s) * 26, if (s % 3 == 0) 1.0 else .3, prev)); prev = m }
        }
        tonal("bs-reese", "Reese", Cat.BASS, .19f) { b, _, r -> note(b + .0, Tones.reese(r - 24.0, stepSec * 9.8)); note(b + 10.0, Tones.reese(r - 24.0, stepSec * 3.8)); note(b + 14.0, Tones.reese(r - 17.0, stepSec * 2)) }
        tonal("bs-funk", "Funk", Cat.BASS, .18f) { b, _, r -> for ((s, n, d) in listOf(Triple(0, 0, 2.6), Triple(3, 0, .8), Triple(5, 10, .8), Triple(6, 12, 1.5), Triple(10, 7, 1.0), Triple(12, 0, 1.4), Triple(14, 10, .8), Triple(15, 12, .8))) note(b + s + .0, Tones.bass(r - 24.0 + n, stepSec * d, 500.0, 2.4, 2600.0, .5, 18.0)) }

        // ---- Teclas
        tonal("ky-ep", "Piano elétrico", Cat.KEYS, .13f, { buf.reverb(.7, .3f) }) { b, c, _ -> for ((s, d) in listOf(0.0 to 5.5, 6.0 to 3.5, 11.0 to 4.5)) c.forEachIndexed { i, m -> note(b + s + i * .06, Tones.epiano(m + .0, stepSec * d), .6f, (i - 1) * .35f) } }
        tonal("ky-house", "Piano house", Cat.KEYS, .15f, { buf.reverb(.4, .2f) }) { b, c, r -> for (s in intArrayOf(0, 3, 6, 10, 13)) { c.forEachIndexed { i, m -> note(b + s + .0, Tones.piano(m + 12.0, stepSec * 2.2), .6f, (i - 1) * .4f) }; note(b + s + .0, Tones.piano(r - 12.0, stepSec * 2.2), .6f) } }
        tonal("ky-ballad", "Piano arpejo", Cat.KEYS, .12f, { buf.reverb(.9, .35f) }) { b, c, r -> note(b + .0, Tones.piano(r - 12.0, stepSec * 14), .8f); intArrayOf(0, 1, 2, 3, 2, 1, 2, 1).forEachIndexed { i, k -> note(b + i * 2.0, Tones.piano((if (k == 3) c[0] + 12 else c[k]) + 12.0, stepSec * 5), .6f, (i - 4) * .08f) } }
        tonal("ky-organ", "Órgão", Cat.KEYS, .13f, { buf.reverb(.3, .15f) }) { b, c, _ -> for (s in intArrayOf(2, 5, 8, 11, 14)) c.forEachIndexed { i, m -> note(b + s + .0, Tones.organ(m + .0, stepSec * 1.3), .5f, (i - 1) * .2f) } }
        tonal("ky-lofi", "Teclas lo-fi", Cat.KEYS, .12f, { buf.reverb(.5, .25f) }) { b, c, _ -> for ((s, d) in listOf(0.0 to 7.0, 9.3 to 6.0)) (c.toList() + (c[0] + 10)).forEachIndexed { i, m -> note(b + s + i * .18, Tones.epiano(m + .0, stepSec * d, .45), .55f, (i - 1.5f) * .2f) } }

        // ---- Sintetizador
        tonal("sy-arp", "Arpejo", Cat.SYNTH, .12f, { buf.echo(at(3.0), .45f, 3, .35f) }) { b, c, _ -> for (s in 0..15) { val k = intArrayOf(0, 1, 2, 1)[s % 4]; note(b + s + .0, Tones.saws(c[k] + 12.0 + (if (s % 8 >= 4) 12 else 0), stepSec * 1.2, 2, .12, 5200.0, 500.0, .002, .02, 1.6, 16.0), .7f, if (s % 2 == 0) -.3f else .3f) } }
        tonal("sy-stab", "Stab rave", Cat.SYNTH, .15f, { buf.reverb(.6, .3f) }) { b, c, _ -> for (s in intArrayOf(0, 3, 6, 9, 12)) c.forEach { m -> note(b + s + .0, Tones.saws(m + 12.0, stepSec * 1.9, 5, .5, 7000.0, 700.0, .002, .03, 1.2, 9.0), .5f) } }
        tonal("sy-super", "Super serra", Cat.SYNTH, .16f, { buf.reverb(.6, .3f) }) { b, c, _ -> for ((s, d) in listOf(0 to 2.8, 3 to 2.8, 6 to 3.8, 10 to 1.8, 12 to 3.8)) c.forEachIndexed { i, m -> note(b + s + .0, Tones.saws(m + 12.0, stepSec * d, 7, .36, 5500.0, 6500.0, .004, .03), .5f, (i - 1) * .5f) } }
        tonal("sy-lead", "Melodia", Cat.SYNTH, .12f, { buf.echo(at(3.0), .5f, 3, .35f) }) { b, c, _ -> for ((s, k, d) in listOf(Triple(0, 2, 2.8), Triple(3, 1, 2.8), Triple(6, 2, 1.8), Triple(8, 3, 3.6), Triple(12, 2, 1.8), Triple(14, 1, 1.8))) note(b + s + .0, Tones.square((if (k == 3) c[0] + 12 else c[k]) + 12.0, stepSec * d, .15)) }
        tonal("sy-pluck", "Pluck", Cat.SYNTH, .12f, { buf.echo(at(3.0), .4f, 3, .3f); buf.reverb(.5, .2f) }) { b, c, _ -> for ((s, k) in listOf(0 to 2, 3 to 1, 6 to 0, 8 to 2, 11 to 1, 14 to 2)) note(b + s + .0, Tones.saws(c[k] + 24.0, stepSec * 3, 3, .15, 6500.0, 350.0, .001, .03, 1.1, 14.0)) }
        tonal("sy-chip", "8 bits", Cat.SYNTH, .1f) { b, c, _ -> for (s in 0..15) if (s % 8 != 7) note(b + s + .0, Tones.square(c[s % 3] + (if (s % 4 == 3) 24.0 else 12.0), stepSec * .85), .8f, if (s % 2 == 0) -.2f else .2f) }

        // ---- Guitarra
        tonal("gt-funk", "Funk", Cat.GUITAR, .12f, { buf.reverb(.25, .15f) }) { b, c, _ -> "9.35..9.53.9..53".forEachIndexed { s, ch -> if (ch != '.') { val open = ch == '9'; c.forEachIndexed { i, m -> note(b + s + i * .05, Tones.string(m + 12.0, stepSec * (if (open) 1.5 else .5), .5, if (open) .995 else .95, i), (ch.digitToInt() / 9f) * .7f, .2f) } } } }
        tonal("gt-acoustic", "Acústica", Cat.GUITAR, .13f, { buf.reverb(.5, .25f) }) { b, c, r -> for ((s, up) in listOf(0 to false, 4 to false, 6 to true, 10 to true, 12 to false, 14 to true)) { val n = listOf(r - 12, c[0], c[1], c[2], c[0] + 12); (if (up) n.reversed().take(3) else n).forEachIndexed { i, m -> note(b + s + i * .09, Tones.string(m + .0, stepSec * 4, .5, .997, s), if (up) .45f else .7f, (i - 2) * .15f) } } }
        tonal("gt-power", "Power chords", Cat.GUITAR, .17f, { for (i in 0 until buf.n) { buf.l[i] = kotlin.math.tanh(buf.l[i] * 5f) * .5f; buf.r[i] = kotlin.math.tanh(buf.r[i] * 5f) * .5f }; softLow(buf); buf.reverb(.3, .15f) }) { b, _, r -> for (s in intArrayOf(0, 2, 4, 6, 8, 10, 12, 14)) for (k in intArrayOf(-12, -5, 0)) { note(b + s + .0, Tones.string(r + k + .0, stepSec * 1.8, .5, if (s % 8 == 0) .998 else .985, s), .5f, -.5f); note(b + s + .06, Tones.string(r + k + .04, stepSec * 1.8, .5, if (s % 8 == 0) .998 else .985, s + 50), .5f, .5f) } }

        // ---- Pads e cordas
        tonal("pd-warm", "Pad quente", Cat.PADS, .11f, { buf.reverb(1.2, .4f) }) { b, c, r -> (c.toList() + (r - 12)).forEachIndexed { i, m -> note(b + .0, Tones.saws(m + .0, stepSec * 17, 4, .22, 700.0, 1500.0, .25, .3), .6f, (i - 1.5f) * .4f) } }
        tonal("pd-strings", "Cordas", Cat.PADS, .12f, { buf.reverb(1.0, .4f) }) { b, c, _ -> (c.map { it + 12 } + c.toList()).forEachIndexed { i, m -> note(b + .0, Tones.saws(m + .0, stepSec * 16.6, 5, .3, 3200.0, 3800.0, .12, .18), .5f, (i - 2.5f) * .28f) } }
        tonal("pd-stacc", "Cordas staccato", Cat.PADS, .13f, { buf.reverb(.7, .35f) }) { b, c, _ -> for (s in intArrayOf(0, 3, 6, 8, 11, 14)) c.forEachIndexed { i, m -> note(b + s + .0, Tones.saws(m + 12.0, stepSec * 1.5, 4, .25, 4200.0, 1200.0, .012, .05, .9, 8.0), .6f, (i - 1) * .4f) } }

        // ---- Voz
        tonal("vx-choir", "Coro aah", Cat.VOICE, .11f, { buf.reverb(1.2, .45f) }) { b, c, _ -> c.forEachIndexed { i, m -> note(b + .0, Tones.vox(m + .0, stepSec * 16.4, Tones.OH, Tones.AH, .15), .7f, (i - 1) * .5f) } }
        tonal("vx-chop", "Voz picada", Cat.VOICE, .13f, { buf.echo(at(3.0), .4f, 2, .3f); buf.reverb(.4, .2f) }) { b, c, _ -> for ((s, k) in listOf(0 to 2, 3 to 2, 6 to 1, 10 to 0, 12 to 1)) note(b + s + .0, Tones.vox(c[k] + 12.0, stepSec * 1.7, Tones.EH, Tones.AH, .008)) }
        tonal("vx-ooh", "Ooh yeah", Cat.VOICE, .12f, { buf.reverb(.7, .35f) }) { b, c, _ -> note(b + .0, Tones.vox(c[2] + .0, stepSec * 6, Tones.OO, Tones.OH, .05)); note(b + 8.0, Tones.vox(c[1] + .0, stepSec * 3, Tones.EE, Tones.EH, .02)); note(b + 11.0, Tones.vox(c[0] + .0, stepSec * 4.5, Tones.EH, Tones.AH, .02)) }
        hit("vx-hey", "Hey!", Cat.VOICE, 4, true) { for (d in intArrayOf(-12, -5, 0)) note(0.0, Tones.vox(57.0 + key + d, .3, Tones.EH, Tones.EE, .01, .5), .6f, d * .03f); buf.reverb(.2, .3f); done(.8f, .25f) }

        // ---- Efeitos
        fun sweep(id: String, name: String, steps: Int, up: Boolean) = hit(id, name, Cat.FX, steps) {
            val f = Svf(); val g = Svf(); val o = Osc(200.0)
            for (i in 0 until buf.n) {
                val x = i.toDouble() / buf.n; val e = if (up) x else 1 - x
                if (i and 15 == 0) { f.set(300 * Math.pow(30.0, e), 2.2); g.set(330 * Math.pow(30.0, e), 2.2) }
                o.hz = 180 * Math.pow(6.0, e); val t = o.saw() * .15
                f.run(Drums.noiseAt(i) + t); g.run(Drums.noiseAt(i + 9000) + t)
                val a = (if (up) e * e else e * e * e) * min(1.0, (1 - x) * 60)
                buf.l[i] = (f.band * a).toFloat(); buf.r[i] = (g.band * a).toFloat()
            }
            done(.7f, .15f)
        }
        sweep("fx-riser", "Subida 2 comp.", 32, true); sweep("fx-riser1", "Subida 1 comp.", 16, true); sweep("fx-down", "Descida", 16, false)
        hit("fx-impact", "Impacto", Cat.FX, 16) { note(0.0, Drums.kick(110.0, 32.0, 1.2, 2.4)); note(0.0, Drums.crash(1.2), .4f); buf.reverb(1.2, .6f); done(.9f, .25f) }
        hit("fx-laser", "Laser", Cat.FX, 4) { var p = 0.0; note(0.0, FloatArray(at(4.0)) { i -> val t = i / SR.toDouble(); p += (120 + 3200 * exp(-t * 14)) / SR; (sin(2 * PI * p) * exp(-t * 6)).toFloat() }); buf.echo(at(1.0), .5f, 3, .4f); done(.6f, .15f) }
        loop("fx-scratch", "Scratch", Cat.FX, 16) { listOf(0.0 to true, 1.0 to false, 2.0 to true, 4.0 to false, 6.0 to true, 7.0 to false, 8.0 to true, 9.0 to true, 10.0 to false, 12.0 to true, 14.0 to false).forEach { (s, u) -> note(s, Drums.scratch(u), 1f, if (u) .15f else -.15f) }; done(.7f, .15f) }
        loop("fx-siren", "Sirene", Cat.FX, 16) { val o = Osc(600.0); val v = FloatArray(buf.n) { i -> o.hz = 620 + 260 * sin(2 * PI * 2 * i / buf.n); (o.pulse() * .5).toFloat() }; note(0.0, v); buf.echo(at(2.0), .4f, 2, .3f); done(.45f, .11f) }
        loop("fx-vinyl", "Ruído de vinil", Cat.FX, 32) { val f = Svf().apply { set(1200.0, .7) }; val rn = kotlin.random.Random(5); for (i in 0 until buf.n) { f.run(Drums.noiseAt(i) * .05 + if (rn.nextInt(4200) == 0) rn.nextDouble() * 3 else 0.0); buf.l[i] = f.low.toFloat(); buf.r[i] = f.low.toFloat() }; done(.3f, .03f) }
        return out
    }

    private fun softLow(b: Buf) { for (ch in listOf(b.l, b.r)) { val f = Svf().apply { set(3400.0, .8) }; for (i in ch.indices) { f.run(ch[i].toDouble()); ch[i] = f.low.toFloat() } } }

    /** Projeto de demonstração que aparece no primeiro arranque. */
    fun demo(): Project {
        var p = Project(name = "Demo", bpm = 124)
        fun put(id: String, track: Int, bar: Int, bars: Int) { p = Edit.add(p, id, track, bar * 16, bars * 16).first }
        put("pd-warm-a", 5, 0, 2); put("pd-warm-b", 5, 2, 2); put("sy-arp-a", 4, 0, 2); put("sy-arp-b", 4, 2, 2)
        put("fx-riser", 7, 2, 2)
        put("dr-house", 0, 4, 11); put("dr-fill", 0, 15, 1); put("pc-shaker", 1, 8, 8)
        for (k in 0..2) { put("bs-house-a", 2, 4 + k * 4, 2); put("bs-house-b", 2, 6 + k * 4, 2) }
        for (k in 1..2) { put("ky-house-a", 3, 4 + k * 4, 2); put("ky-house-b", 3, 6 + k * 4, 2) }
        put("sy-arp-a", 4, 12, 2); put("sy-arp-b", 4, 14, 2); put("vx-chop-a", 6, 12, 2); put("vx-chop-b", 6, 14, 2)
        put("ht-crash", 7, 4, 1); put("ht-crash", 7, 12, 1); put("fx-impact", 7, 16, 1)
        return p
    }
}
