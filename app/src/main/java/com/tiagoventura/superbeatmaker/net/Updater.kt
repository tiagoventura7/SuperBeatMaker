package com.tiagoventura.superbeatmaker.net

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tiagoventura.superbeatmaker.BuildConfig
import com.tiagoventura.superbeatmaker.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Procura versões novas nas releases do repositório oficial e instala-as. */
object Updater {
    const val REPO = "tiagoventura7/SuperBeatMaker"
    const val PAGE = "https://github.com/$REPO"
    private const val EVERY = 6 * 3600_000L

    class Release(val version: String, val url: String, val bytes: Long, val sha256: String?)

    var release by mutableStateOf<Release?>(null); private set
    /** O que está a decorrer, ou nulo se estiver parado. */
    var busy by mutableStateOf<String?>(null); private set
    var progress by mutableStateOf(0f); private set
    /** Resultado da última ação, para mostrar em Acerca. */
    var note by mutableStateOf<String?>(null); private set
    private var last = 0L
    private val scope: CoroutineScope = MainScope()

    fun newer(a: String, b: String): Boolean {
        fun n(s: String) = s.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val x = n(a); val y = n(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    /** A release mais recente que já tenha o APK certo para este telemóvel, se for mais nova do que [current]. */
    fun pick(json: String, current: String, abis: List<String>): Release? {
        val a = JSONArray(json); var best: Release? = null
        for (i in 0 until a.length()) {
            val r = a.getJSONObject(i); val v = r.getString("tag_name").removePrefix("v")
            if (r.optBoolean("draft") || !newer(v, best?.version ?: current)) continue
            val files = r.getJSONArray("assets").let { l -> (0 until l.length()).map { l.getJSONObject(it) } }
            val f = abis.firstNotNullOfOrNull { abi -> files.firstOrNull { it.getString("name").endsWith("-$abi.apk") } } ?: continue
            best = Release(v, f.getString("browser_download_url"), f.optLong("size"), if (f.isNull("digest")) null else f.optString("digest").removePrefix("sha256:").ifBlank { null })
        }
        return best
    }

    /** Verificação silenciosa ao abrir a app: sem rede, não incomoda. */
    fun auto() {
        val now = System.currentTimeMillis()
        if (busy != null || now - last < EVERY) return
        last = now
        scope.launch { runCatching { find() }.onSuccess { release = it }.onFailure { last = 0; Log.w("SBM", "update check", it) } }
    }

    private suspend fun find() = withContext(Dispatchers.IO) {
        val abis = Build.SUPPORTED_ABIS.toList()
        try { pick(Net.text("https://api.github.com/repos/$REPO/releases?per_page=15"), BuildConfig.VERSION_NAME, abis) }
        catch (e: IOException) {
            // A API tem um limite de pedidos por rede, partilhado em dados móveis. A lista pública de versões não.
            if (e.message != "HTTP 403" && e.message != "HTTP 429") throw e
            versions(Net.text("$PAGE/releases.atom")).filter { newer(it, BuildConfig.VERSION_NAME) }.sortedWith { a, b -> if (newer(a, b)) -1 else 1 }.firstNotNullOfOrNull { v ->
                abis.firstNotNullOfOrNull { abi -> val u = "$PAGE/releases/download/v$v/SuperBeatMaker-$v-$abi.apk"; if (runCatching { Net.resolve(u) }.isSuccess) Release(v, u, 0, null) else null }
            }
        }
    }
    fun versions(atom: String) = Regex("releases/tag/v([0-9.]+)\"").findAll(atom).map { it.groupValues[1] }.distinct().toList()

    /** Verifica e, se houver versão nova, transfere-a e instala-a. [before] guarda o trabalho antes de a app fechar. */
    fun update(ctx: Context, before: () -> Unit) {
        if (busy != null) return
        val c = ctx.applicationContext
        note = null; progress = 0f; busy = tr("A verificar…", "Checking…")
        scope.launch {
            try {
                val r = find(); release = r; last = System.currentTimeMillis()
                if (r == null) { note = tr("Já tens a versão mais recente.", "You have the latest version."); busy = null; return@launch }
                busy = tr("A transferir a versão ${r.version}…", "Downloading version ${r.version}…")
                val f = File(c.cacheDir, "update.apk")
                withContext(Dispatchers.IO) {
                    var p = 0f
                    Net.save(r.url, f) { x -> if (x - p > .01f) { p = x; scope.launch { progress = x } } }
                    if (r.sha256 != null && hash(f) != r.sha256) { f.delete(); throw IOException(tr("O ficheiro chegou danificado. Tenta outra vez.", "The file arrived damaged. Try again.")) }
                }
                busy = tr("A instalar… A app fecha-se no fim; volta a abri-la.", "Installing… The app will close; open it again."); progress = 0f
                before()
                withContext(Dispatchers.IO) { install(c, f); f.delete() }
            } catch (e: Exception) { Log.w("SBM", "update", e); busy = null; note = Ytdl.explain(e) }
        }
    }

    private fun hash(f: File): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 16)
        f.inputStream().use { i -> while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private fun install(c: Context, f: File) {
        val pi = c.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(c.packageName); p.setSize(f.length())
        // O Android só dispensa a confirmação quando a versão instalada já veio por aqui.
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        pi.openSession(pi.createSession(p)).use { s ->
            s.openWrite("app", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(c, 0, Intent(c, InstallReceiver::class.java), flags).intentSender)
        }
    }

    internal fun result(c: Context, i: Intent) {
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                runCatching { c.startActivity(ask!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { busy = null; note = tr("O Android não abriu o instalador. Descarrega a versão nova na página do GitHub.", "Android did not open the installer. Download the new version from the GitHub page.") }
            }
            PackageInstaller.STATUS_SUCCESS -> busy = null
            PackageInstaller.STATUS_FAILURE_ABORTED -> { busy = null; note = tr("Instalação cancelada.", "Installation cancelled.") }
            else -> {
                Log.w("SBM", "install $st ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"); busy = null
                note = if (st == PackageInstaller.STATUS_FAILURE_STORAGE) tr("Não há espaço livre para instalar.", "Not enough free space to install.") else tr("O Android recusou a instalação ($st).", "Android refused the installation ($st).")
            }
        }
    }
}

class InstallReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = Updater.result(c, i) }
