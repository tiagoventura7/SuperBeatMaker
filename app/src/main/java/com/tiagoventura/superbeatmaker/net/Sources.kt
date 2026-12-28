package com.tiagoventura.superbeatmaker.net

import android.content.Context
import com.tiagoventura.superbeatmaker.tr
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class Source(val label: String) {
    YOUTUBE("YouTube"), SOUNDCLOUD("SoundCloud"), OPENVERSE("Openverse"), ARCHIVE("Internet Archive"), LINK("Link");
    val hint: String get() = when (this) {
        YOUTUBE, SOUNDCLOUD -> tr("Confirma se tens direito a usar o que transferes.", "Check that you have the right to use what you download.")
        OPENVERSE -> tr("Sons e músicas com licenças livres (Freesound, Jamendo, Wikimedia). A licença aparece em cada resultado.", "Openly licensed sounds and music (Freesound, Jamendo, Wikimedia). Each result shows its licence.")
        ARCHIVE -> tr("Gravações e filmes de arquivo. Abre um resultado para veres as faixas.", "Archive recordings and films. Open a result to see its tracks.")
        LINK -> tr("Cola o endereço de um vídeo ou música: YouTube, Vimeo, Bandcamp, TikTok e centenas de outros sites. Também podes usar Partilhar noutra app e escolher SuperBeatMaker.", "Paste a video or music address: YouTube, Vimeo, Bandcamp, TikTok and hundreds of other sites. You can also use Share in another app and pick SuperBeatMaker.")
    }
}

data class Hit(
    val key: String, val title: String, val author: String, val seconds: Int, val thumb: String?, val license: String?,
    val page: String, val direct: String? = null, val folder: String? = null,
)

/** Endereço final de um som na internet, pronto a ouvir. */
class Remote(val url: String, val headers: Map<String, String>, val hls: Boolean = false)

object Net {
    private const val UA = "SuperBeatMaker/0.4 (Android; github.com/tiagoventura7/SuperBeatMaker)"

    fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(6) {
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 30000; c.setRequestProperty("User-Agent", UA); c.instanceFollowRedirects = false
            val code = c.responseCode
            if (code in 300..399) {
                val next = URL(u, c.getHeaderField("Location") ?: throw IOException("HTTP $code")); c.disconnect()
                if (next.protocol != "https" && next.protocol != "http") throw IOException("redirect")
                // Vários arquivos redirecionam para http; o Android bloqueia, por isso força-se https.
                u = URL("https", next.host, if (next.protocol == "http") -1 else next.port, next.file)
            } else { if (code >= 400) { c.disconnect(); throw IOException("HTTP $code") }; return c }
        }
        throw IOException("redirects")
    }
    /** Repete uma vez: os serviços públicos falham de vez em quando por estarem ocupados. */
    fun text(url: String): String = try { fetch(url) } catch (e: java.io.InterruptedIOException) { if (e is java.net.SocketTimeoutException) fetch(url) else throw e } catch (e: IOException) { Thread.sleep(1500); fetch(url) }
    private fun fetch(url: String) = open(url).run { try { inputStream.bufferedReader().readText() } finally { disconnect() } }
    /** Segue os redirecionamentos por https, que o leitor do Android nem sempre aceita. */
    fun resolve(url: String): Remote { val c = open(url); return try { Remote(c.url.toString(), mapOf("User-Agent" to UA)) } finally { c.disconnect() } }
    fun save(url: String, dst: File, progress: (Float) -> Unit) {
        val c = open(url)
        try {
            val total = c.contentLengthLong
            if (total > 400L shl 20) throw IOException(tr("Ficheiro demasiado grande.", "File too large."))
            c.inputStream.use { i -> dst.outputStream().use { o ->
                val b = ByteArray(1 shl 16); var n = 0L
                while (true) { val k = i.read(b); if (k < 0) break; if (Thread.interrupted()) throw InterruptedException(); o.write(b, 0, k); n += k; if (total > 0) progress(n.toFloat() / total) }
            } }
        } finally { c.disconnect() }
    }
    /** Guarda um som já resolvido, por partes: alguns servidores abrandam os pedidos do ficheiro inteiro. */
    fun save(r: Remote, dst: File, limit: Long) = dst.outputStream().use { o ->
        val part = 4L shl 20; var at = 0L; var total = Long.MAX_VALUE; val b = ByteArray(1 shl 16)
        while (at < total) {
            val c = URL(r.url).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000; r.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setRequestProperty("Accept-Encoding", "identity"); c.setRequestProperty("Range", "bytes=$at-${at + part - 1}")
            try {
                val code = c.responseCode
                if (code == 416) break
                if (code != 200 && code != 206) throw IOException("HTTP $code")
                total = if (code == 200) c.contentLengthLong.let { if (it > 0) it else Long.MAX_VALUE } else c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: Long.MAX_VALUE
                if (total != Long.MAX_VALUE && total > limit) throw IOException("too large: $total")
                val before = at
                c.inputStream.use { i -> while (true) { val k = i.read(b); if (k < 0) break; if (Thread.interrupted()) throw InterruptedException(); o.write(b, 0, k); at += k; if (at > limit) throw IOException("too large") } }
                if (code == 200 || at == before) break
            } finally { c.disconnect() }
        }
    }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun JSONObject.str(k: String) = if (isNull(k)) "" else when (val v = opt(k)) { is JSONArray -> (0 until v.length()).joinToString(", ") { v.optString(it) }; null -> ""; else -> v.toString() }

    fun openverse(q: String): List<Hit> {
        val a = JSONObject(text("https://api.openverse.org/v1/audio/?page_size=20&q=${enc(q)}")).getJSONArray("results")
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.str("url").startsWith("http") }.map { o ->
            val lic = o.str("license").uppercase().let { l -> if (l == "CC0" || l == "PDM") l else "CC $l ${o.str("license_version")}".trim() }
            Hit("ov-" + o.str("id"), o.str("title").ifBlank { tr("Sem título", "Untitled") }, o.str("creator"), (o.optDouble("duration", 0.0) / 1000).let { if (it.isNaN()) 0 else it.toInt() },
                o.str("thumbnail").ifBlank { null }, lic, o.str("foreign_landing_url"), direct = o.str("url").replaceFirst("http://", "https://"))
        }
    }
    fun archive(q: String): List<Hit> {
        val qq = enc("($q) AND mediatype:(audio OR movies) AND NOT access-restricted-item:true")
        val a = JSONObject(text("https://archive.org/advancedsearch.php?q=$qq&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=licenseurl&rows=25&page=1&output=json")).getJSONObject("response").getJSONArray("docs")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val id = o.str("identifier")
            Hit("ia-$id", o.str("title").ifBlank { id }, o.str("creator"), 0, "https://archive.org/services/img/$id", licenseName(o.str("licenseurl")), "https://archive.org/details/$id", folder = id)
        }
    }
    private fun licenseName(u: String) = when {
        u.isBlank() -> null
        "publicdomain" in u -> tr("Domínio público", "Public domain")
        "/licenses/" in u -> "CC " + u.substringAfter("/licenses/").trim('/').replace('/', ' ').uppercase()
        else -> null
    }
    fun archiveFiles(h: Hit): List<Hit> {
        val f = JSONObject(text("https://archive.org/metadata/${h.folder}")).optJSONArray("files") ?: return emptyList()
        val all = (0 until f.length()).map { f.getJSONObject(it) }.filter { it.str("private") != "true" }
        for (ext in listOf("mp3", "ogg", "m4a", "flac", "wav", "mp4")) {
            val m = all.filter { it.str("name").endsWith(".$ext", true) }
            if (m.isEmpty()) continue
            return m.take(60).map { o ->
                val n = o.str("name"); val len = o.str("length")
                val s = if (':' in len) len.split(':').fold(0) { a, x -> a * 60 + (x.toDoubleOrNull()?.toInt() ?: 0) } else len.toDoubleOrNull()?.toInt() ?: 0
                val url = "https://archive.org/download/${h.folder}/" + n.split('/').joinToString("/") { enc(it).replace("+", "%20") }
                Hit("ia-${h.folder}-$n", o.str("title").ifBlank { n.substringAfterLast('/').substringBeforeLast('.') }, h.author, s, h.thumb, h.license, h.page, direct = url)
            }
        }
        return emptyList()
    }
}

/** Motor yt-dlp: pesquisa no YouTube e SoundCloud e transfere de centenas de sites. */
object Ytdl {
    @Volatile private var ready = false
    private const val WEEK = 7 * 24 * 3600_000L

    @Synchronized fun prepare(c: Context, force: Boolean = false, status: (String) -> Unit = {}) {
        if (!ready) { status(tr("A preparar o motor de transferência…", "Preparing the download engine…")); YoutubeDL.init(c.applicationContext); ready = true }
        val sp = c.getSharedPreferences("ytdl", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (force || now - sp.getLong("checked", 0) > WEEK) {
            status(tr("A atualizar o motor de transferência…", "Updating the download engine…"))
            // Sem rede para o GitHub continua-se com a versão que já existe.
            runCatching { YoutubeDL.updateYoutubeDL(c.applicationContext, YoutubeDL.UpdateChannel.STABLE) }.onSuccess { sp.edit().putLong("checked", now).apply() }
        }
    }

    private fun list(c: Context, target: String): List<Hit> {
        val r = YoutubeDLRequest(target).addOption("--flat-playlist").addOption("--dump-json").addOption("--no-warnings").addOption("--playlist-end", 30)
        return YoutubeDL.execute(r, null, null).out.lineSequence().filter { it.startsWith("{") }.mapNotNull { runCatching { parse(JSONObject(it)) }.getOrNull() }.toList()
    }
    private fun parse(o: JSONObject): Hit {
        val page = o.optString("webpage_url").ifBlank { o.optString("url") }
        val th = o.optJSONArray("thumbnails")
        // Uma miniatura média chega; as maiores só gastam dados.
        val thumb = th?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.let { l -> l.firstOrNull { it.optInt("width") in 200..480 } ?: l.lastOrNull() }?.optString("url") } ?: o.optString("thumbnail").ifBlank { null }
        val author = sequenceOf("uploader", "channel", "artist", "extractor_key").map { if (o.isNull(it)) "" else o.optString(it) }.firstOrNull { it.isNotBlank() } ?: ""
        val lic = if (o.isNull("license")) null else o.optString("license").ifBlank { null }
        return Hit("yt-" + o.optString("id") + page.hashCode(), o.optString("title").ifBlank { page }, author, o.optDouble("duration", 0.0).let { if (it.isNaN()) 0 else it.toInt() }, thumb, lic, page)
    }

    fun search(c: Context, src: Source, q: String, status: (String) -> Unit): List<Hit> {
        prepare(c, status = status); status(tr("A pesquisar…", "Searching…"))
        val target = when (src) { Source.YOUTUBE -> "ytsearch20:$q"; Source.SOUNDCLOUD -> "scsearch20:$q"; else -> q }
        return try { list(c, target) } catch (e: Exception) { if (e is InterruptedException) throw e; prepare(c, true, status); list(c, target) }
    }

    /** Uma versão nova do motor não resolve conteúdos protegidos, privados ou bloqueados. */
    private fun hopeless(e: Exception) = e.message.orEmpty().let { m -> listOf("DRM", "Sign in to confirm", "Private video", "members-only", "Unsupported URL").any { it in m } }

    /** Obtém o endereço do som para o ouvir sem o transferir. */
    fun resolve(c: Context, url: String, status: (String) -> Unit): Remote {
        prepare(c, status = status)
        fun go(): Remote {
            status(tr("A abrir…", "Opening…"))
            val r = YoutubeDLRequest(url).addOption("--no-playlist").addOption("--no-warnings").addOption("--dump-json")
                .addOption("-f", "ba[ext=m4a][protocol^=http]/ba[ext=mp3][protocol^=http]/ba[protocol^=http]/ba[protocol^=m3u8]/b[height<=480]/ba/b")
            val o = JSONObject(YoutubeDL.execute(r, null, null).out.lineSequence().first { it.startsWith("{") })
            val h = o.optJSONObject("http_headers")
            return Remote(o.getString("url"), h?.keys()?.asSequence()?.associateWith { h.getString(it) }.orEmpty(), o.optString("protocol").startsWith("m3u8"))
        }
        return try { go() } catch (e: Exception) { if (e is InterruptedException || hopeless(e)) throw e; prepare(c, true, status); go() }
    }

    fun download(c: Context, url: String, dir: File, id: String, status: (String) -> Unit, progress: (Float) -> Unit): File {
        prepare(c, status = status)
        fun go(): File {
            dir.listFiles()?.forEach { it.delete() }
            val r = YoutubeDLRequest(url).addOption("--no-playlist").addOption("--no-mtime").addOption("--no-part").addOption("--fixup", "never").addOption("--no-warnings")
                .addOption("--max-filesize", "400M").addOption("--match-filter", "!is_live")
                .addOption("-f", "ba[ext=m4a][protocol^=http]/ba[ext=mp3]/ba[protocol^=http]/ba/b[height<=480]/b").addOption("-o", File(dir, "audio.%(ext)s").path)
            YoutubeDL.execute(r, id) { p, _, _ -> if (p > 0) progress(p / 100) }
            return dir.listFiles()?.filter { it.length() > 0 }?.maxByOrNull { it.length() } ?: throw IOException(tr("Nada para transferir neste endereço.", "Nothing to download at this address."))
        }
        status(tr("A transferir…", "Downloading…"))
        return try { go() } catch (e: Exception) {
            if (e is InterruptedException || e is YoutubeDL.CanceledException || hopeless(e)) throw e
            prepare(c, true, status); status(tr("A transferir…", "Downloading…")); go()
        }
    }
    fun cancel(id: String) { runCatching { YoutubeDL.destroyProcessById(id) } }

    /** Reduz os erros do yt-dlp a uma frase útil. */
    fun explain(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m == "no-audio" -> tr("Este ficheiro não tem som.", "This file has no sound.")
            "Sign in to confirm" in m || "not a bot" in m -> tr("O YouTube está a pedir início de sessão nesta rede. Tenta noutra rede ou mais tarde.", "YouTube is asking for a sign-in on this network. Try another network or later.")
            m.startsWith("HTTP 429") || m.startsWith("HTTP 5") || e is java.net.SocketTimeoutException -> tr("O serviço está ocupado. Tenta daqui a pouco.", "The service is busy. Try again shortly.")
            m == "HTTP 401" || m == "HTTP 403" -> tr("O site não permite transferir este conteúdo.", "The site does not allow this content to be downloaded.")
            "DRM" in m -> tr("Este conteúdo está protegido e não pode ser transferido.", "This content is protected and cannot be downloaded.")
            "Private video" in m || "members-only" in m || "unavailable" in m || "t available" in m -> tr("Este conteúdo é privado ou não está disponível.", "This content is private or unavailable.")
            "Unsupported URL" in m || "is not a valid URL" in m -> tr("Este endereço não é suportado.", "This address is not supported.")
            "Unable to resolve" in m || "resolve host" in m || "Failed to resolve" in m || e is java.net.UnknownHostException -> tr("Sem ligação à internet.", "No internet connection.")
            else -> (m.lineSequence().lastOrNull { "ERROR" in it } ?: m.lineSequence().lastOrNull { it.isNotBlank() } ?: e.javaClass.simpleName).removePrefix("ERROR: ").take(180)
        }
    }
}
