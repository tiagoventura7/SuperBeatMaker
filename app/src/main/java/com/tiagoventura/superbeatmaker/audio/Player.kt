package com.tiagoventura.superbeatmaker.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import com.tiagoventura.superbeatmaker.core.Arrangement
import com.tiagoventura.superbeatmaker.core.Mixer
import com.tiagoventura.superbeatmaker.core.Pcm
import com.tiagoventura.superbeatmaker.core.SR
import com.tiagoventura.superbeatmaker.core.TrackGains
import kotlin.math.min

/** Reprodução em tempo real: um único fio de áudio que mistura a timeline e a pré-escuta. */
class Player {
    private val lock = Object()
    private var arr = Arrangement.EMPTY
    private var gains = TrackGains(emptyList())
    private var pos = 0L
    private var loopStart = 0L
    private var loopEnd = 0L
    private var playing = false
    private var prev: Pcm? = null
    private var prevLoop = false
    private var prevPos = 0
    private var alive = true
    @Volatile private var out: AudioTrack? = null
    // Correspondência entre o que já foi enviado para a placa de som e a posição na música.
    private var markPos = 0L
    private var markWritten = -1L

    /** Posição que está a ser ouvida, em frames. */
    @Volatile var heard = 0L; private set
    @Volatile var previewHeard = 0; private set
    var onStop: () -> Unit = {}
    var onPreviewEnd: () -> Unit = {}

    init { Thread(::run, "audio").apply { priority = Thread.MAX_PRIORITY; start() } }

    /** [scale] ajusta a posição quando o tempo (BPM) muda a meio da reprodução. */
    fun set(a: Arrangement, scale: Double = 1.0) = synchronized(lock) { arr = a; if (scale != 1.0) { pos = (pos * scale).toLong(); heard = pos } }
    fun gains(g: TrackGains) = synchronized(lock) { gains = g }
    fun loop(start: Long, end: Long) = synchronized(lock) { loopStart = start; loopEnd = end }
    fun play() = synchronized(lock) { playing = true; lock.notifyAll() }
    fun pause() = synchronized(lock) { playing = false; pos = heard }
    fun seek(f: Long) = synchronized(lock) { pos = f.coerceAtLeast(0); heard = pos }
    fun preview(p: Pcm?, loop: Boolean, inSync: Boolean) = synchronized(lock) {
        prev = p; prevLoop = loop
        prevPos = if (p != null && inSync && playing && loop) (pos % p.frames).toInt() else 0
        previewHeard = prevPos
        lock.notifyAll()
    }
    /** Ponto da música que saía do altifalante no instante [nanos], contando com o atraso do telemóvel. */
    fun songAt(nanos: Long): Double? = synchronized(lock) {
        val t = out ?: return null; val ts = AudioTimestamp()
        if (!playing || markWritten < 0 || !t.getTimestamp(ts) || ts.framePosition <= 0) return null
        val heardFrames = ts.framePosition + (nanos - ts.nanoTime) * SR / 1e9
        (markPos - (markWritten - heardFrames)).takeIf { kotlin.math.abs(it - heard) < SR }
    }
    fun release() = synchronized(lock) { alive = false; lock.notifyAll() }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val block = 512
        val fmt = AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        val size = maxOf(AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT), block * 4 * 4)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(fmt).setBufferSizeInBytes(size).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
        out = track
        val f = FloatArray(block * 2); val s = ShortArray(block * 2)
        var written = 0L; var idle = 0; var running = false
        while (true) {
            var stopped = false; var prevDone = false
            synchronized(lock) {
                if (!alive) { out = null; track.release(); return }
                if (!playing && prev == null && idle > 12) {
                    if (running) { track.pause(); track.flush(); written = 0; running = false }
                    while (alive && !playing && prev == null) lock.wait()
                    idle = 0
                    return@synchronized
                }
                f.fill(0f)
                val queued = if (running) written - (track.playbackHeadPosition.toLong() and 0xffffffffL) else 0L
                if (playing) {
                    var done = 0
                    val looping = loopEnd > loopStart
                    while (done < block) {
                        val end = if (looping && pos < loopEnd) loopEnd else arr.endFrame
                        if (pos >= end) {
                            if (looping) { pos = loopStart; continue }
                            playing = false; pos = 0; heard = 0; stopped = true; break
                        }
                        val n = min((block - done).toLong(), end - pos).toInt()
                        Mixer.mix(arr, gains, pos, n, f, done * 2)
                        pos += n; done += n
                    }
                    markPos = pos; markWritten = if (playing) written + block else -1
                    if (playing) {
                        var h = pos - queued - block
                        if (looping && h < loopStart && pos >= loopStart) h += loopEnd - loopStart
                        heard = h.coerceAtLeast(0)
                    }
                }
                prev?.let { p ->
                    var i = 0
                    while (i < block) {
                        if (prevPos >= p.frames) { if (prevLoop) prevPos = 0 else { prev = null; prevDone = true; break } }
                        f[2 * i] += p.data[2 * prevPos] / 32768f * 0.85f; f[2 * i + 1] += p.data[2 * prevPos + 1] / 32768f * 0.85f
                        prevPos++; i++
                    }
                    var h = prevPos - queued.toInt() - block
                    if (h < 0) h = if (prevLoop) h.mod(p.frames) else 0
                    previewHeard = h
                }
                idle = if (playing || prev != null) 0 else idle + 1
            }
            if (stopped) onStop()
            if (prevDone) onPreviewEnd()
            for (i in s.indices) s[i] = (Mixer.limit(f[i]) * 32767f).toInt().toShort()
            if (!running) { track.play(); running = true }
            val w = track.write(s, 0, s.size)
            if (w > 0) written += w / 2 else Thread.sleep(20)
        }
    }
}
