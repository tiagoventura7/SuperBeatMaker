package com.tiagoventura.superbeatmaker.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/** Escuta de um resultado da pesquisa diretamente da internet, sem o transferir. Usar só no fio principal. */
class Stream(private val ctx: Context, private val scope: CoroutineScope) {
    var hit by mutableStateOf<Hit?>(null); private set
    /** Texto do que está a acontecer enquanto o som não começa. */
    var status by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var duration by mutableIntStateOf(0); private set

    private var mp: MediaPlayer? = null
    private var ready = false
    private var job: Job? = null
    // Os endereços do YouTube expiram; meia hora é folgado para voltar a ouvir sem esperar.
    private val known = HashMap<String, Pair<Long, Remote>>()

    val position: Int get() = if (ready) runCatching { mp!!.currentPosition }.getOrDefault(0) else 0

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

    private fun start(h: Hit, r: Remote) {
        status = tr("A carregar…", "Loading…")
        val p = MediaPlayer(); mp = p
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        p.setOnPreparedListener { if (mp === p) { ready = true; if (p.duration > 0) duration = p.duration; p.start(); playing = true; status = null } }
        p.setOnInfoListener { _, what, _ ->
            if (mp === p) when (what) { MediaPlayer.MEDIA_INFO_BUFFERING_START -> status = tr("A carregar…", "Loading…"); MediaPlayer.MEDIA_INFO_BUFFERING_END -> status = null }
            false
        }
        p.setOnCompletionListener { if (mp === p) playing = false }
        p.setOnErrorListener { _, a, b -> if (mp === p) { known.remove(h.key); fail(h, IllegalStateException("MediaPlayer $a/$b")) }; true }
        p.setDataSource(ctx, Uri.parse(r.url), r.headers)
        p.prepareAsync()
    }

    private fun fail(h: Hit, e: Exception) {
        Log.w("SBM", "listen ${h.page}", e); release(); status = null; playing = false
        error = if (e.message?.startsWith("MediaPlayer") == true) tr("Não foi possível ouvir. Podes transferir na mesma.", "Could not play this. You can still download it.") else Ytdl.explain(e)
    }

    fun toggle() { val p = mp ?: return; if (!ready) return; if (playing) { p.pause(); playing = false } else { p.start(); playing = true } }
    fun pause() { if (playing) toggle() }
    fun seek(ms: Int) { if (ready) mp?.seekTo(ms.toLong(), MediaPlayer.SEEK_CLOSEST) }
    fun stop() { job?.cancel(); job = null; release(); hit = null; status = null; error = null; playing = false; duration = 0 }
    private fun release() { val p = mp; mp = null; ready = false; p?.release() }
}
