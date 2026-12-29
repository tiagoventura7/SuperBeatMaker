package com.tiagoventura.superbeatmaker

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiagoventura.superbeatmaker.audio.Player
import com.tiagoventura.superbeatmaker.audio.RawAudio
import com.tiagoventura.superbeatmaker.audio.Stream
import com.tiagoventura.superbeatmaker.core.*
import com.tiagoventura.superbeatmaker.net.Hit
import com.tiagoventura.superbeatmaker.net.Net
import com.tiagoventura.superbeatmaker.net.Source
import com.tiagoventura.superbeatmaker.net.Ytdl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt
import com.tiagoventura.superbeatmaker.audio.Media as Codec

enum class Screen { STUDIO, SEARCH, TRIM }

/** Como um sample aparece na biblioteca e na timeline. */
data class Tile(val id: String, val name: String, val cat: Cat, val steps: Int)
data class Drag(val tile: Tile, val pos: Offset)
class Ready(val voice: Voice, val peaks: FloatArray)
data class Dl(val key: String, val title: String, val progress: Float, val status: String)

@OptIn(ExperimentalCoroutinesApi::class)
class Studio(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val store = Store(app.filesDir)
    private val prefs = app.getSharedPreferences("ui", 0)
    val player = Player()
    /** Escuta de resultados da pesquisa, sem transferir. */
    val stream = Stream(app, viewModelScope)

    /** Gravação de voz pelo microfone. */
    val mic by lazy { Mic(this, viewModelScope) }

    var screen by mutableStateOf(Screen.STUDIO)
    var project by mutableStateOf(store.loadCurrent() ?: Library.demo()); private set
    var selected by mutableStateOf<Long?>(null)
    var playing by mutableStateOf(false); private set
    var looping by mutableStateOf(false); private set
    /** Parte do tempo selecionada, em semicolcheias. Com a repetição ligada, é ela que se repete. */
    var region by mutableStateOf<IntRange?>(null); private set
    var cursor by mutableStateOf(0); private set
    /** Sobe a cada salto, mesmo para o mesmo sítio, para a vista acompanhar. */
    var jumps by mutableStateOf(0); private set
    /** Posição do cursor enquanto o dedo o arrasta. */
    var scrub by mutableStateOf<Float?>(null)
    var previewing by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    var drag by mutableStateOf<Drag?>(null)
    var category by mutableStateOf(Cat.DRUMS)
    var firstRun by mutableStateOf(!prefs.getBoolean("seen", false)); private set
    var mine by mutableStateOf(store.loadMine()); private set
    var media by mutableStateOf(store.loadMedia()); private set
    val ready = mutableStateMapOf<String, Ready>()

    private val undo = mutableStateListOf<Project>()
    private val redo = mutableStateListOf<Project>()
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    private val render = Dispatchers.Default.limitedParallelism(3)
    private val jobs = HashMap<String, Job>()
    private var generation = 0
    private var saver: Job? = null

    init {
        player.onStop = { viewModelScope.launch { playing = false; cursor = 0; jumps++ } }
        player.onPreviewEnd = { viewModelScope.launch { previewing = null } }
        sync(1.0)
    }

    // ---- Samples
    fun tile(id: String): Tile? = Library[id]?.let { Tile(id, name(it), it.cat, it.steps) } ?: mine.firstOrNull { it.id == id }?.let { Tile(id, it.name, Cat.MINE, stepsOf(it)) }
    private fun name(b: Builtin) = b.name
    private fun stepsOf(m: Mine) = if (m.steps > 0) m.steps else ceil(m.frames / framesPerStep(project.bpm)).toInt().coerceAtLeast(1)
    fun tiles(c: Cat): List<Tile> = if (c == Cat.MINE) mine.map { Tile(it.id, it.name, Cat.MINE, stepsOf(it)) } else Library.all.filter { it.cat == c }.map { Tile(it.id, it.name, it.cat, it.steps) }

    private fun build(voice: String, bpm: Int, key: Int): Ready? {
        val part = voice.split('|'); val id = part[0]; val pitch = part.getOrNull(1)?.toFloat() ?: 0f; val stretch = part.getOrNull(2)?.toFloat() ?: 1f
        fun ready(p: Pcm, steps: Int, loops: Boolean) = Ready(Voice(p, steps, loops), Peaks.of(p, (steps * 6).coerceAtMost(6000)))
        fun lasts(p: Pcm) = ceil(p.frames / framesPerStep(bpm)).toInt().coerceAtLeast(1)
        Library[id]?.let { b ->
            // Os sons da app são tocados de novo no tom e na duração pedidos: não perdem qualidade nenhuma.
            val whole = if (b.tonal) pitch.roundToInt() else 0; val rest = pitch - whole
            if (b.loops) {
                val steps = stretchedSteps(b.steps, stretch); val out = stepToFrame(steps, bpm).toInt()
                val p = Library.render(b, bpm.toDouble() * b.steps / steps, key + whole)
                return ready(Shift.process(p, rest, out, true), steps, true)
            }
            val p = Library.render(b, bpm, key + whole).let { Shift.process(it, rest, (it.frames * stretch).roundToInt(), false) }
            return ready(p, if (stretch == 1f) b.steps else lasts(p), false)
        }
        val m = mine.firstOrNull { it.id == id } ?: return null
        val raw = RawAudio(File(store.samples, "$id.pcm")).use { it.slice(0, it.frames) }
        if (m.steps > 0) {
            val steps = stretchedSteps(m.steps, stretch); val out = stepToFrame(steps, bpm).toInt()
            return ready(if (pitch == 0f && stretch == 1f) Stretch.toFrames(raw, out) else Shift.process(raw, pitch, out, true), steps, true)
        }
        val p = Shift.process(raw, pitch, (raw.frames * stretch).roundToInt(), false)
        return ready(p, lasts(p), false)
    }

    // ---- Tom e duração
    /** Duração original de um som: em semicolcheias se for um loop, em segundos se não repetir. */
    fun loopSteps(id: String): Int? = loopOf(id)
    fun naturalSeconds(id: String): Double = mine.firstOrNull { it.id == id }?.let { it.frames / SR.toDouble() } ?: ((Library[id]?.steps ?: 0) * framesPerStep(project.bpm) / SR)
    suspend fun shaped(c: Clip): Ready? = ready[c.voiceId] ?: withContext(render) { runCatching { build(c.voiceId, project.bpm, project.key) }.getOrNull() }
    fun shape(c: Clip, all: Boolean) {
        val ids = if (all) project.clips.filter { it.sampleId == c.sampleId }.map { it.id }.toSet() else setOf(c.id)
        commit(Edit.shape(project, ids, c.pitch, c.stretch))
    }
    fun previewShaped(r: Ready) { previewing = "tone"; player.preview(r.voice.pcm, r.voice.loops, false) }
    /** Liga a escuta; a janela envia o som assim que estiver pronto. */
    fun previewTone() { if (playing) toggle(); previewing = "tone" }
    fun keepShaped(c: Clip, name: String) = viewModelScope.launch {
        val r = shaped(c) ?: return@launch; val old = mineInfo(c.sampleId)
        addMine(name, r.voice.pcm, if (r.voice.loops) r.voice.steps else 0, old?.origin ?: tr("Som da app alterado", "Edited built-in sound"), old?.license.orEmpty()) ?: return@launch
        message = tr("Guardado em Os meus.", "Saved to Mine.")
    }

    private fun need(id: String, then: ((Ready) -> Unit)? = null) {
        ready[id]?.let { then?.invoke(it); return }
        val gen = generation; val bpm = project.bpm; val key = project.key
        val running = jobs[id]
        if (running != null) { if (then != null) viewModelScope.launch { running.join(); if (gen == generation) ready[id]?.let(then) }; return }
        jobs[id] = viewModelScope.launch {
            val r = withContext(render) { runCatching { build(id, bpm, key) }.getOrNull() }
            if (gen != generation) return@launch
            jobs.remove(id)
            if (r != null) { ready[id] = r; compile(); then?.invoke(r) }
        }
    }

    private fun compile(scale: Double = 1.0) {
        val p = project
        player.gains(TrackGains(p.tracks))
        player.set(Arrangement.compile(p) { ready[it]?.voice }, scale)
        updateLoop()
    }
    private fun updateLoop() {
        val p = project
        if (!looping) player.loop(0, 0) else region?.let { player.loop(stepToFrame(it.first, p.bpm), stepToFrame(it.last + 1, p.bpm)) } ?: player.loop(0, stepToFrame(p.endBarStep, p.bpm))
    }
    private fun sync(scale: Double) {
        val used = project.clips.map { it.voiceId }.toSet()
        // Versões de tom e duração que já ninguém usa só ocupavam memória.
        ready.keys.filter { '|' in it && it !in used }.forEach { ready.remove(it) }
        used.forEach { need(it) }
        compile(scale)
    }
    /** O tempo ou o tom mudou: tudo o que está calculado deixa de servir. */
    private fun invalidate(scale: Double, tonalOnly: Boolean = false) {
        generation++; jobs.values.forEach { it.cancel() }; jobs.clear()
        if (tonalOnly) ready.keys.filter { Library[it.substringBefore('|')]?.tonal == true }.forEach { ready.remove(it) } else ready.clear()
        sync(scale)
    }

    // ---- Edição
    private fun commit(p: Project, history: Boolean = true) {
        if (p == project) return
        val old = project
        if (history) { undo += old; if (undo.size > 80) undo.removeAt(0); redo.clear() }
        project = p
        after(old)
    }
    private fun after(old: Project) {
        if (selected != null && project.clips.none { it.id == selected }) selected = null
        when {
            old.bpm != project.bpm -> invalidate(old.bpm.toDouble() / project.bpm)
            old.key != project.key -> invalidate(1.0, true)
            else -> sync(1.0)
        }
        saver?.cancel()
        saver = viewModelScope.launch { delay(400); val p = project; withContext(Dispatchers.IO) { store.saveCurrent(p) } }
    }
    fun undo() { val p = undo.removeLastOrNull2() ?: return; redo += project; val o = project; project = p; after(o) }
    fun redo() { val p = redo.removeLastOrNull2() ?: return; undo += project; val o = project; project = p; after(o) }
    private fun MutableList<Project>.removeLastOrNull2() = if (isEmpty()) null else removeAt(size - 1)

    fun drop(t: Tile, track: Int, step: Int) { val (p, id) = Edit.add(project, t.id, track, step, t.steps); commit(p); selected = id }
    fun move(id: Long, track: Int, start: Int) { val c = project.clips.firstOrNull { it.id == id } ?: return; if (c.track != track || c.start != start) commit(Edit.place(project, c.copy(track = track, start = start))) }
    fun resize(id: Long, len: Int) { val c = project.clips.firstOrNull { it.id == id } ?: return; if (c.length != len) commit(Edit.place(project, c.copy(length = len))) }
    /** Duração do loop de um som, ou nula se só toca uma vez. */
    private fun loopOf(id: String): Int? = Library[id]?.let { if (it.loops) it.steps else null } ?: mine.firstOrNull { it.id == id }?.steps?.takeIf { it > 0 }
    fun trimmed(id: Long, start: Int) = project.clips.firstOrNull { it.id == id }?.let { c -> Edit.trimStart(project, id, start, loopOf(c.sampleId)?.let { stretchedSteps(it, c.stretch) }) }
    fun trimStart(id: Long, start: Int) { trimmed(id, start)?.let { commit(it) } }
    fun delete(id: Long) = commit(Edit.remove(project, id))
    fun duplicate(id: Long) { val (p, n) = Edit.duplicate(project, id); commit(p); selected = n }
    fun splitAtCursor(id: Long) {
        val c = project.clips.firstOrNull { it.id == id } ?: return
        val s = cursorStep()
        val at = if (s > c.start && s < c.end) s else c.start + c.length / 2
        if (c.length < 2) return
        commit(Edit.split(project, id, at)); selected = id
    }
    private var gainEdit: Project? = null
    /** Mudança contínua (cursores): só cria um passo de "anular" quando o dedo levanta. */
    fun live(p: Project) { if (gainEdit == null) gainEdit = project; project = p; compile() }
    fun liveEnd() { val before = gainEdit ?: return; gainEdit = null; if (before != project) { undo += before; redo.clear(); after(project) } }
    fun track(i: Int, history: Boolean = true, f: (Track) -> Track) = commit(project.copy(tracks = project.tracks.mapIndexed { k, t -> if (k == i) f(t) else t }), history)
    fun setTempo(bpm: Int, key: Int) { commit(project.copy(bpm = bpm.coerceIn(60, 200), key = key.coerceIn(-5, 6))) }

    // ---- Transporte
    fun cursorStep() = (player.heard / framesPerStep(project.bpm)).toInt()
    fun toggle() {
        if (playing) { player.pause(); playing = false; cursor = cursorStep(); return }
        if (project.clips.isEmpty()) { message = tr("Arrasta um som para a timeline para começares.", "Drag a sound onto the timeline to start."); return }
        stopPreview()
        val f = player.heard
        if (looping && region != null) { val r = region!!; val s = cursorStep(); if (s !in r) player.seek(stepToFrame(r.first, project.bpm)) }
        else if (f >= stepToFrame(project.endStep, project.bpm)) player.seek(0)
        player.play(); playing = true
    }
    fun seek(step: Float) { val s = step.coerceAtLeast(0f); cursor = s.toInt(); player.seek(Math.round(s * framesPerStep(project.bpm))); jumps++ }
    fun toStart() = seek(0f)
    /** No fim já não há nada para tocar: a reprodução para. */
    fun toEnd() { if (playing) toggle(); seek(project.endStep.toFloat()) }
    fun toggleLoop() { looping = !looping; updateLoop() }
    fun selectRegion(r: IntRange?) { if (r == null) { if (region != null) looping = false } else selected = null; region = r; updateLoop() }
    fun deleteRegion() { val r = region ?: return; commit(Edit.clear(project, r.first, r.last + 1)) }
    fun repeatRegion() { val r = region ?: return; val n = r.last + 1 - r.first; commit(Edit.repeat(project, r.first, r.last + 1)); region = r.first + n..r.last + n; updateLoop() }
    fun preview(t: Tile) {
        if (previewing == t.id) { stopPreview(); return }
        previewing = t.id
        need(t.id) { r -> if (previewing == t.id) player.preview(r.voice.pcm, r.voice.loops && playing, true) }
    }
    /** Liga a escuta do corte; o ecrã de corte envia o som logo a seguir. */
    fun previewing(on: Boolean) { previewing = if (on) "trim" else null }
    /** Toca a mix a partir do cursor, sem repetir, para gravar por cima. */
    fun startMix() { if (player.heard >= stepToFrame(project.endStep, project.bpm)) player.seek(0); player.play(); playing = true }
    fun stopMix() { if (playing) { player.pause(); playing = false; cursor = cursorStep(); jumps++ }; updateLoop() }
    fun previewTake(p: Pcm) { previewing = "mic"; player.preview(p, false, false) }
    fun previewPcm(p: Pcm) { previewing = "trim"; player.preview(p, true, false) }
    fun stopPreview() { previewing = null; player.preview(null, false, false) }
    fun quiet() { if (playing) toggle(); stopPreview(); stream.pause() }

    fun seenHelp() { firstRun = false; prefs.edit().putBoolean("seen", true).apply() }

    // ---- Projetos
    var saved by mutableStateOf(store.list()); private set
    /** Muda sempre que se abre outro projeto, para a vista voltar ao início. */
    var opened by mutableStateOf(0); private set
    private fun open(p: Project) { opened++; quiet(); player.seek(0); cursor = 0; region = null; selected = null; undo.clear(); redo.clear(); val o = project; project = p; if (o.bpm == p.bpm && o.key != p.key) invalidate(1.0) else after(o) }
    fun newProject() = open(Project())
    fun openDemo() = open(Library.demo())
    fun load(name: String) = runCatching { open(store.load(name).copy(name = name)) }.onFailure { message = tr("Não foi possível abrir este projeto.", "Could not open this project.") }
    fun exists(name: String) = store.exists(name)
    fun save(name: String) {
        val p = project.copy(name = name.trim()); project = p
        runCatching { store.save(p); store.saveCurrent(p) }.onSuccess { message = tr("Projeto guardado.", "Project saved.") }.onFailure { message = tr("Não foi possível guardar. Verifica o espaço livre.", "Could not save. Check your free space.") }
        saved = store.list()
    }
    fun deleteProject(name: String) { store.delete(name); saved = store.list() }

    // ---- Exportação
    var exporting by mutableStateOf<Float?>(null); private set
    var exported by mutableStateOf<Pair<Uri, String>?>(null)
    private var exportJob: Job? = null
    fun cancelExport() { exportJob?.cancel() }
    fun export(m4a: Boolean) {
        val p = project; if (p.clips.isEmpty()) { message = tr("A timeline está vazia.", "The timeline is empty."); return }
        quiet(); exporting = 0f
        exportJob = viewModelScope.launch {
            val ext = if (m4a) "m4a" else "wav"
            val tmp = File(ctx.cacheDir, "export.$ext")
            try {
                val voices = HashMap<String, Voice?>()
                for (id in p.clips.map { it.voiceId }.distinct()) voices[id] = ready[id]?.voice ?: withContext(render) { build(id, p.bpm, p.key)?.voice }
                val uri = runInterruptible(Dispatchers.IO) {
                    val a = Arrangement.compile(p) { voices[it] }; val g = TrackGains(p.tracks); var last = 0f
                    val prog = { x: Float -> if (Thread.interrupted()) throw InterruptedException(); if (x - last > .02f) { last = x; exporting = x } }
                    if (m4a) Codec.AacWriter(tmp).use { w -> Mixer.render(a, g, { s, n -> w.write(s, n) }, prog); w.finish() }
                    else BufferedOutputStream(tmp.outputStream()).use { o ->
                        o.write(Codec.wavHeader((a.endFrame * 4).toInt())); val b = ByteArray(4096 * 4)
                        Mixer.render(a, g, { s, n -> for (i in 0 until n * 2) { b[2 * i] = s[i].toByte(); b[2 * i + 1] = (s[i].toInt() shr 8).toByte() }; o.write(b, 0, n * 4) }, prog)
                    }
                    publish(tmp, (p.name.ifBlank { "SuperBeatMaker" }).replace(Regex("[^\\p{L}\\p{N} ._-]"), "_") + "." + ext, if (m4a) "audio/mp4" else "audio/x-wav")
                }
                exported = uri to if (m4a) "audio/mp4" else "audio/x-wav"
            } catch (e: CancellationException) { throw e } catch (e: Exception) { message = tr("A exportação falhou: ", "Export failed: ") + (e.message ?: "") } finally { tmp.delete(); exporting = null }
        }
    }
    private fun publish(f: File, name: String, mime: String): Uri {
        if (Build.VERSION.SDK_INT >= 29) {
            val r = ctx.contentResolver
            val v = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, name); put(MediaStore.Audio.Media.MIME_TYPE, mime); put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/SuperBeatMaker"); put(MediaStore.Audio.Media.IS_PENDING, 1) }
            val u = r.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v) ?: throw IllegalStateException("MediaStore")
            r.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            r.update(u, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null); return u
        }
        val d = File(ctx.getExternalFilesDir("Music"), name); f.copyTo(d, true)
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", d)
    }
    fun shareIntent(u: Uri, mime: String): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)

    // ---- Pesquisa
    var source by mutableStateOf(Source.YOUTUBE)
    var query by mutableStateOf("")
    var hits by mutableStateOf<List<Hit>>(emptyList()); private set
    var folder by mutableStateOf<Hit?>(null); private set
    private var beforeFolder: List<Hit> = emptyList()
    var searching by mutableStateOf<String?>(null); private set
    var searchError by mutableStateOf<String?>(null); private set
    var searched by mutableStateOf(false); private set
    private var searchJob: Job? = null
    fun pick(s: Source) { if (s != source) { source = s; searchJob?.cancel(); hits = emptyList(); folder = null; searchError = null; searched = false; searching = null; if (s != Source.LINK && query.isNotBlank() && !query.startsWith("http")) search() } }
    fun search() {
        val q = query.trim(); if (q.isEmpty()) return
        // Um endereço colado em qualquer fonte é tratado como link.
        if (q.startsWith("http")) source = Source.LINK
        val url = if (source == Source.LINK && !q.startsWith("http")) "https://$q" else q
        val src = source
        run { when (src) { Source.OPENVERSE -> Net.openverse(q); Source.ARCHIVE -> Net.archive(q); else -> Ytdl.search(ctx, src, url) { s -> viewModelScope.launch { if (searching != null) searching = s } } } }
        folder = null
    }
    private fun run(f: () -> List<Hit>) {
        searchJob?.cancel(); hits = emptyList(); searchError = null; searched = false; searching = tr("A pesquisar…", "Searching…")
        searchJob = viewModelScope.launch {
            try { hits = runInterruptible(Dispatchers.IO) { f() }.distinctBy { it.key }; searched = true; searching = null }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { coroutineContext.ensureActive(); Log.w("SBM", "search", e); searchError = Ytdl.explain(e); searching = null }
        }
    }
    fun openFolder(h: Hit) { beforeFolder = hits; folder = h; run { Net.archiveFiles(h) } }
    fun closeFolder() { searchJob?.cancel(); searching = null; searchError = null; hits = beforeFolder; folder = null; searched = true }
    fun shared(text: String) { val u = Regex("https?://\\S+").find(text)?.value ?: return; quiet(); screen = Screen.SEARCH; source = Source.LINK; query = u; search() }

    // ---- Transferências
    val downloads = mutableStateMapOf<String, Dl>()
    /** Motivo da última falha de cada transferência. */
    val failed = mutableStateMapOf<String, String>()
    private val dlJobs = HashMap<String, Job>()
    fun cancelDownload(key: String) { Ytdl.cancel(key); dlJobs[key]?.cancel() }

    fun download(h: Hit) { val got = stream.received(h.key); import(h.key, h.title, h.author, h.page, h.license.orEmpty()) { dir, prog, status ->
        if (got != null && got.exists()) got.copyTo(File(dir, "audio")) else if (h.direct != null) File(dir, "audio").also { Net.save(h.direct, it, prog) } else Ytdl.download(ctx, h.page, dir, h.key, status, prog)
    } }
    fun importFile(u: Uri) {
        val name = runCatching { ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: tr("Ficheiro", "File")
        import("file-$u", name.substringBeforeLast('.'), tr("Do telemóvel", "From this phone"), "", "") { dir, _, _ -> File(dir, "audio").also { f -> ctx.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } } } }
    }
    private fun import(key: String, title: String, author: String, page: String, license: String, fetch: (File, (Float) -> Unit, (String) -> Unit) -> File) {
        media.firstOrNull { it.key == key }?.let { openTrim(it); return }
        if (key in downloads) return
        failed.remove(key)
        downloads[key] = Dl(key, title, 0f, tr("A transferir…", "Downloading…"))
        fun put(f: (Dl) -> Dl) = viewModelScope.launch { downloads[key]?.let { downloads[key] = f(it) } }
        dlJobs[key] = viewModelScope.launch {
            val id = "m" + UUID.randomUUID().toString().take(12)
            val dir = File(ctx.cacheDir, id).apply { mkdirs() }; val pcm = File(store.media, "$id.pcm")
            var ok = false
            try {
                val sec = runInterruptible(Dispatchers.IO) {
                    var last = -1f
                    val prog = { x: Float -> if (x - last > .01f || x < last) { last = x; put { it.copy(progress = x) } } }
                    val f = fetch(dir, prog) { s -> put { it.copy(status = s, progress = 0f) } }
                    put { it.copy(status = tr("A preparar o som…", "Preparing the sound…"), progress = 0f) }; last = -1f
                    Codec.decode(f, pcm) { x -> if (Thread.interrupted()) throw InterruptedException(); prog(x) }
                    RawAudio(pcm).use { it.seconds }
                }
                if (sec < .05) throw IllegalStateException("no-audio")
                val m = Media(id, key, title, author, sec, page, license, pcm.length())
                media = listOf(m) + media; store.saveMedia(media); ok = true
                if (screen == Screen.SEARCH) openTrim(m) else message = tr("Pronto a cortar: ", "Ready to cut: ") + title
            } catch (e: CancellationException) { throw e } catch (e: YoutubeCancel) { } catch (e: Exception) { coroutineContext.ensureActive(); Log.w("SBM", "download $page", e); failed[key] = Ytdl.explain(e); if (screen != Screen.SEARCH) message = failed[key] }
            finally { if (!ok) pcm.delete(); dir.deleteRecursively(); downloads.remove(key); dlJobs.remove(key) }
        }
    }
    fun deleteMedia(m: Media) { File(store.media, m.id + ".pcm").delete(); media = media.filter { it.id != m.id }; store.saveMedia(media) }

    // ---- Corte
    var trim by mutableStateOf<Trim?>(null); private set
    class Trim(val media: Media, val audio: RawAudio, val peaks: FloatArray, val bpm: Double?)
    fun openTrim(m: Media) {
        quiet(); stream.stop()
        viewModelScope.launch {
            val t = runCatching { withContext(Dispatchers.Default) {
                val a = RawAudio(File(store.media, m.id + ".pcm"))
                // Meio minuto a partir de um quarto da música costuma apanhar uma zona com ritmo.
                val n = minOf(a.frames, 40 * SR); val from = ((a.frames - n) / 4).coerceAtLeast(0)
                Trim(m, a, a.peaks(), Tempo.detect(a.mono(from, n)))
            } }.getOrNull()
            if (t == null) { message = tr("Não foi possível abrir este som.", "Could not open this sound."); return@launch }
            trim?.audio?.close(); trim = t; screen = Screen.TRIM
        }
    }
    fun closeTrim() { stopPreview(); screen = Screen.SEARCH }
    fun fitted(raw: Pcm, steps: Int) = if (steps > 0) Stretch.toFrames(raw, stepToFrame(steps, project.bpm).toInt()) else raw
    fun keep(name: String, raw: Pcm, steps: Int, place: Boolean) {
        val m = trim?.media ?: return
        viewModelScope.launch {
            val s = addMine(name.trim().ifBlank { m.title }, raw, steps, listOf(m.title, m.author, m.page).filter { it.isNotBlank() }.joinToString(" · "), m.license) ?: return@launch
            if (place) { val t = tile(s.id)!!; val at = cursorStep() / STEPS_PER_BEAT * STEPS_PER_BEAT; drop(t, Edit.freeTrack(project, at, t.steps), at) }
            else message = tr("Guardado em Os meus.", "Saved to Mine.")
        }
    }
    private suspend fun addMine(name: String, raw: Pcm, steps: Int, origin: String, license: String): Mine? {
        val s = Mine("my-" + UUID.randomUUID().toString().take(12), name, steps, raw.frames, origin, license)
        val ok = withContext(Dispatchers.IO) { runCatching { Codec.writeRaw(raw, File(store.samples, s.id + ".pcm")) }.isSuccess }
        if (!ok) { message = tr("Não foi possível guardar. Verifica o espaço livre.", "Could not save. Check your free space."); return null }
        stopPreview(); mine = listOf(s) + mine; store.saveMine(mine); category = Cat.MINE; screen = Screen.STUDIO
        return s
    }
    /** Guarda a gravação em Os meus e, se pedido, põe-na na timeline: no sítio onde foi cantada ou no cursor. */
    fun keepTake(name: String, t: Take, place: Boolean) = viewModelScope.launch {
        val s = addMine(name.trim().ifBlank { mic.suggestedName() }, t.pcm, 0, tr("Gravação do microfone", "Microphone recording"), "") ?: return@launch
        mic.close()
        if (place) { val x = tile(s.id)!!; val at = t.step ?: (cursorStep() / STEPS_PER_BEAT * STEPS_PER_BEAT); drop(x, Edit.freeTrack(project, at, x.steps), at) }
        else message = tr("Guardado em Os meus. Arrasta-o para a timeline.", "Saved to Mine. Drag it onto the timeline.")
    }
    /** Leva a gravação para o ecrã de corte, onde se pode escolher só uma parte ou ajustá-la ao tempo. */
    fun cutTake(name: String, t: Take) = viewModelScope.launch {
        val id = "m" + UUID.randomUUID().toString().take(12); val f = File(store.media, "$id.pcm")
        if (withContext(Dispatchers.IO) { runCatching { Codec.writeRaw(t.pcm, f) }.isFailure }) { f.delete(); message = tr("Não foi possível guardar. Verifica o espaço livre.", "Could not save. Check your free space."); return@launch }
        val m = Media(id, "rec-$id", name.trim().ifBlank { mic.suggestedName() }, tr("Gravação do microfone", "Microphone recording"), t.pcm.frames / SR.toDouble(), "", "", f.length())
        media = listOf(m) + media; store.saveMedia(media); mic.close(); openTrim(m)
    }
    fun mineInfo(id: String) = mine.firstOrNull { it.id == id }
    fun usage(id: String) = (if (project.clips.any { it.sampleId == id }) listOf(tr("projeto aberto", "open project")) else emptyList()) + store.usersOf(id)
    fun deleteMine(id: String) {
        stopPreview(); File(store.samples, "$id.pcm").delete(); mine = mine.filter { it.id != id }; store.saveMine(mine)
        // Sem o ficheiro, "anular" não o poderia recuperar: sai também do histórico.
        undo.clear(); redo.clear(); val o = project; project = project.copy(clips = project.clips.filter { it.sampleId != id }); ready.keys.filter { it.substringBefore('|') == id }.forEach { ready.remove(it) }; after(o)
    }

    fun flush() { runCatching { store.saveCurrent(project) } }
    override fun onCleared() { flush(); stream.stop(); player.release(); trim?.audio?.close() }
}
private typealias YoutubeCancel = com.yausername.youtubedl_android.YoutubeDL.CanceledException
