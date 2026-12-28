package com.tiagoventura.superbeatmaker.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import com.tiagoventura.superbeatmaker.core.Pcm
import com.tiagoventura.superbeatmaker.core.SR
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Ficheiro PCM cru (16 bits, estéreo, 44,1 kHz) lido por mapeamento, sem o carregar todo para a memória. */
class RawAudio(val file: File) : AutoCloseable {
    private val raf = RandomAccessFile(file, "r")
    private val map = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length() / 4 * 4).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val frames = map.limit() / 2
    val seconds get() = frames.toDouble() / SR

    fun slice(from: Int, count: Int): Pcm {
        val a = from.coerceIn(0, frames); val n = count.coerceIn(0, frames - a)
        val d = ShortArray(n * 2); val b = map.duplicate(); b.position(a * 2); b.get(d); return Pcm(d)
    }
    fun mono(from: Int, count: Int): FloatArray { val p = slice(from, count); return FloatArray(p.frames) { (p.data[2 * it] + p.data[2 * it + 1]) / 65536f } }

    /** Máximos a 100 pontos por segundo. */
    fun peaks(): FloatArray {
        val hop = SR / 100; val o = FloatArray(frames / hop + 1); val b = map.duplicate(); val buf = ShortArray(hop * 2)
        for (i in 0 until frames / hop) { b.get(buf); var m = 0; var j = 0; while (j < buf.size) { m = max(m, abs(buf[j].toInt())); j += 3 }; o[i] = m / 32768f }
        return o
    }
    override fun close() = raf.close()
}

object Media {
    const val MAX_SECONDS = 20 * 60

    fun writeRaw(p: Pcm, f: File) {
        val b = ByteBuffer.allocate(p.data.size * 2).order(ByteOrder.LITTLE_ENDIAN); b.asShortBuffer().put(p.data); f.writeBytes(b.array())
    }

    /** Descodifica a faixa de áudio de qualquer ficheiro de som ou vídeo suportado pelo Android. */
    fun decode(src: File, dst: File, progress: (Float) -> Unit) = BufferedOutputStream(FileOutputStream(dst), 1 shl 18).use { decode(src, it, progress) }

    fun decode(src: File, out: OutputStream, progress: (Float) -> Unit) {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(src.path)
            val idx = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw IllegalStateException("no-audio")
            ex.selectTrack(idx)
            val fmt = ex.getTrackFormat(idx)
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(fmt, null, null, 0); codec.start()
                run {
                    var rs = Resampler(fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE), out)
                    var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var isFloat = false
                    val info = MediaCodec.BufferInfo(); var eosIn = false
                    while (true) {
                        if (!eosIn) {
                            val i = codec.dequeueInputBuffer(5000)
                            if (i >= 0) {
                                val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                                if (n < 0 || ex.sampleTime > MAX_SECONDS * 1_000_000L) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eosIn = true }
                                else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                            }
                        }
                        val o = codec.dequeueOutputBuffer(info, 5000)
                        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val of = codec.outputFormat
                            ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            isFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                            val sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (sr != rs.rate) rs = Resampler(sr, out)
                        } else if (o >= 0) {
                            if (info.size > 0) {
                                val b = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); b.position(info.offset); b.limit(info.offset + info.size)
                                if (isFloat) { val fb = b.asFloatBuffer(); while (fb.remaining() >= ch) { val l = fb.get(); val r = if (ch > 1) fb.get() else l; repeat(ch - 2) { fb.get() }; rs.push(l * 32767f, r * 32767f) } }
                                else { val sb = b.asShortBuffer(); while (sb.remaining() >= ch) { val l = sb.get().toFloat(); val r = if (ch > 1) sb.get().toFloat() else l; repeat(ch - 2) { sb.get() }; rs.push(l, r) } }
                                if (durUs > 0) progress((info.presentationTimeUs.toFloat() / min(durUs, MAX_SECONDS * 1_000_000L)).coerceIn(0f, 1f))
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        }
                    }
                }
                codec.stop()
            } finally { codec.release() }
        } finally { ex.release() }
    }

    /** Converte para 44,1 kHz com interpolação de Hermite. */
    private class Resampler(val rate: Int, private val out: OutputStream) {
        private val l = FloatArray(4); private val r = FloatArray(4)
        private var t = 0.0; private val step = rate.toDouble() / SR
        private val b = ByteArray(4)
        fun push(x: Float, y: Float) {
            if (rate == SR) { put(x, y); return }
            for (i in 0..2) { l[i] = l[i + 1]; r[i] = r[i + 1] }
            l[3] = x; r[3] = y
            while (t < 1) { put(herm(l, t.toFloat()), herm(r, t.toFloat())); t += step }
            t -= 1
        }
        private fun herm(h: FloatArray, x: Float): Float {
            val c1 = 0.5f * (h[2] - h[0]); val c2 = h[0] - 2.5f * h[1] + 2f * h[2] - 0.5f * h[3]; val c3 = 0.5f * (h[3] - h[0]) + 1.5f * (h[1] - h[2])
            return ((c3 * x + c2) * x + c1) * x + h[1]
        }
        private fun put(x: Float, y: Float) {
            val a = x.toInt().coerceIn(-32768, 32767); val c = y.toInt().coerceIn(-32768, 32767)
            b[0] = a.toByte(); b[1] = (a shr 8).toByte(); b[2] = c.toByte(); b[3] = (c shr 8).toByte(); out.write(b)
        }
    }

    fun seconds(f: File): Double = MediaMetadataRetriever().let { r -> try { r.setDataSource(f.path); (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0 } catch (e: RuntimeException) { 0.0 } finally { r.release() } }

    /** Recebe o som descodificado e só guarda os picos, avisando à medida que a onda cresce. */
    class PeakSink(seconds: Double, points: Int, private val grown: (FloatArray, Int) -> Unit) : OutputStream() {
        private val peaks = FloatArray(points)
        private val per = (seconds * SR / points).toInt().coerceAtLeast(1)
        private var n = 0; private var at = 0; private var top = 0
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray) {
            if (at >= peaks.size) return
            val l = abs((b[0].toInt() and 255) or (b[1].toInt() shl 8)); val r = abs((b[2].toInt() and 255) or (b[3].toInt() shl 8))
            top = max(top, max(l, r))
            if (++n == per) { peaks[at++] = top / 32768f; n = 0; top = 0; if (at % 10 == 0 || at == peaks.size) { if (Thread.interrupted()) throw InterruptedException(); grown(peaks.copyOf(), at) } }
        }
        fun finish() { if (at < peaks.size && n > 0) peaks[at++] = top / 32768f; grown(peaks.copyOf(), peaks.size) }
    }

    fun wavHeader(dataBytes: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + dataBytes); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(2)
        putInt(SR); putInt(SR * 4); putShort(4); putShort(16); put("data".toByteArray()); putInt(dataBytes)
    }.array()

    /** Codificador AAC (.m4a) a 256 kbps. */
    class AacWriter(dst: File) : AutoCloseable {
        private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        private val mux = MediaMuxer(dst.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val info = MediaCodec.BufferInfo(); private var track = -1; private var frames = 0L
        init {
            val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 2)
            f.setInteger(MediaFormat.KEY_BIT_RATE, 256_000); f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 15)
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start()
        }
        fun write(s: ShortArray, n: Int) {
            var done = 0
            while (done < n) {
                val i = codec.dequeueInputBuffer(10000)
                if (i >= 0) {
                    val b = codec.getInputBuffer(i)!!.order(ByteOrder.nativeOrder()); b.clear()
                    val k = min(n - done, b.remaining() / 4)
                    b.asShortBuffer().put(s, done * 2, k * 2)
                    codec.queueInputBuffer(i, 0, k * 4, frames * 1_000_000L / SR, 0); frames += k; done += k
                }
                drain(false)
            }
        }
        private fun drain(end: Boolean) {
            while (true) {
                val o = codec.dequeueOutputBuffer(info, if (end) 10000 else 0)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(codec.outputFormat); mux.start() }
                else if (o >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (!end) return
            }
        }
        fun finish() {
            while (true) { val i = codec.dequeueInputBuffer(10000); if (i >= 0) { codec.queueInputBuffer(i, 0, 0, frames * 1_000_000L / SR, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }; drain(false) }
            drain(true); mux.stop()
        }
        override fun close() { runCatching { codec.stop() }; codec.release(); runCatching { mux.release() } }
    }
}
