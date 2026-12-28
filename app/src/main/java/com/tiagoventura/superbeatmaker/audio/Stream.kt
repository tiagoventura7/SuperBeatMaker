package com.tiagoventura.superbeatmaker.audio

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.tiagoventura.superbeatmaker.net.Hit
import com.tiagoventura.superbeatmaker.net.Net
import com.tiagoventura.superbeatmaker.net.Remote
import com.tiagoventura.superbeatmaker.net.Ytdl
import com.tiagoventura.superbeatmaker.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.io.File

/** Escuta de um resultado da pesquisa diretamente da internet, sem o transferir. Usar só no fio principal. */
class Stream(private val ctx: Context, private val scope: CoroutineScope) {
    var hit by mutableStateOf<Hit?>(null); private set
    /** Texto do que está a acontecer enquanto o som não começa. */
    var status by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var duration by mutableIntStateOf(0); private set

    /** Picos da música (0..1) e quantos já foram calculados. Vazio enquanto não há onda para mostrar. */
    var wave by mutableStateOf(FloatArray(0)); private set
    var waveReady by mutableIntStateOf(0); private set

    private val dir = File(ctx.cacheDir, "listen").apply { deleteRecursively(); mkdirs() }
    // Últimos sons ouvidos: voltar a eles não gasta mais dados e transferi-los é imediato.
    private class Kept(val file: File, val wave: FloatArray)
    private val kept = LinkedHashMap<String, Kept>()
    private var waveJob: Job? = null
    /** Som já recebido durante a escuta, se existir. */
    fun received(key: String): File? = kept[key]?.file?.takeIf { it.exists() }

    private var mp: ExoPlayer? = null
    private var job: Job? = null
    // Os endereços do YouTube expiram; meia hora é folgado para voltar a ouvir sem esperar.
    private val known = HashMap<String, Pair<Long, Remote>>()

    val position: Int get() = mp?.currentPosition?.toInt() ?: 0

    fun play(h: Hit) {
        if (hit?.key == h.key && error == null) { toggle(); return }
        stop()
        hit = h; duration = h.seconds * 1000; status = tr("A abrir…", "Opening…")
        job = scope.launch {
            try {
                val now = System.currentTimeMillis()
                val r = known[h.key]?.takeIf { now - it.first < 30 * 60_000 }?.second ?: runInterruptible(Dispatchers.IO) {
                    if (h.direct != null) Net.resolve(h.direct) else Ytdl.resolve(ctx, h.page) { s -> scope.launch { if (hit?.key == h.key && status != null) status = s } }
                }.also { known[h.key] = now to it }
                start(h, r)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { ensureActive(); fail(h, e) }
        }
    }

    @OptIn(UnstableApi::class)
    private fun start(h: Hit, r: Remote) {
        status = tr("A carregar…", "Loading…")
        val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(r.headers).setAllowCrossProtocolRedirects(true)
        r.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { http.setUserAgent(it.value) }
        val p = ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build(); mp = p
        // Trata de se calar quando entra uma chamada ou se tiram os auscultadores.
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        p.setHandleAudioBecomingNoisy(true)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (mp !== p) return
                status = if (state == Player.STATE_BUFFERING) tr("A carregar…", "Loading…") else null
                if (state == Player.STATE_READY && p.duration > 0) duration = p.duration.toInt()
                if (state == Player.STATE_READY && waveJob == null) loadWave(h, r)
                sync(p)
            }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { if (mp === p) sync(p) }
            override fun onPlayerError(e: PlaybackException) { if (mp === p) { known.remove(h.key); fail(h, e) } }
        })
        p.setMediaItem(MediaItem.Builder().setUri(r.url).apply { if (r.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build())
        p.prepare(); p.play()
    }
    private fun loadWave(h: Hit, r: Remote) {
        kept[h.key]?.let { wave = it.wave; waveReady = it.wave.size; return }
        // Só se vai buscar a música inteira quando é curta; com dados móveis, ainda mais curta.
        val metered = (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
        if (duration > (if (metered) 10 else 20) * 60_000) return
        val known = duration / 1000.0
        waveJob = scope.launch {
            val d = File(dir, "w" + System.nanoTime()).apply { mkdirs() }; var ok = false
            try {
                val (f, w) = runInterruptible(Dispatchers.IO) {
                    fun engine() = Ytdl.download(ctx, h.page, d, "wave-" + d.name, {}, {})
                    val f = if (r.hls) engine() else try { File(d, "audio").also { Net.save(r, it, 40L shl 20) } } catch (e: java.io.IOException) {
                        // O site recusou o pedido direto: o motor de transferência sabe pedir de outras formas.
                        if (h.direct != null || e is java.io.InterruptedIOException || e.message.orEmpty().startsWith("too large")) throw e
                        engine()
                    }
                    var last = FloatArray(0)
                    val sink = Media.PeakSink(Media.seconds(f).takeIf { it > 0 } ?: known, 300) { p, n -> last = p; scope.launch { if (hit?.key == h.key) { wave = p; waveReady = n } } }
                    Media.decode(f, sink) {}; sink.finish()
                    f to last
                }
                kept[h.key] = Kept(f, w); ok = true
                while (kept.size > 5) { val k = kept.keys.first(); kept.remove(k)?.file?.parentFile?.deleteRecursively() }
                Log.i("SBM", "wave ok ${h.page}")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { ensureActive(); Log.w("SBM", "wave ${h.page}", e) } // Sem onda, a barra de tempo continua a funcionar.
            finally { if (!ok) d.deleteRecursively() }
        }
    }
    private fun sync(p: ExoPlayer) { playing = p.playWhenReady && (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING) }

    private fun fail(h: Hit, e: Exception) {
        Log.w("SBM", "listen ${h.page}", e); release(); status = null; playing = false
        error = if (e is PlaybackException) tr("Não foi possível ouvir. Podes transferir na mesma.", "Could not play this. You can still download it.") else Ytdl.explain(e)
    }

    fun toggle() { val p = mp ?: return; if (p.playbackState == Player.STATE_ENDED) { p.seekTo(0); p.play() } else p.playWhenReady = !p.playWhenReady }
    fun pause() { mp?.pause() }
    fun seek(ms: Int) { mp?.seekTo(ms.toLong()) }
    fun stop() { job?.cancel(); job = null; waveJob?.cancel(); waveJob = null; wave = FloatArray(0); waveReady = 0; release(); hit = null; status = null; error = null; playing = false; duration = 0 }
    private fun release() { val p = mp; mp = null; p?.release() }
}
