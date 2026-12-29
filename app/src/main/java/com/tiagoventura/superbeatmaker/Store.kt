package com.tiagoventura.superbeatmaker

import com.tiagoventura.superbeatmaker.core.Clip
import com.tiagoventura.superbeatmaker.core.Project
import com.tiagoventura.superbeatmaker.core.TRACK_COUNT
import com.tiagoventura.superbeatmaker.core.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Trecho recortado pelo utilizador. [steps] > 0 significa que é ajustado ao tempo do projeto. */
data class Mine(val id: String, val name: String, val steps: Int, val frames: Int, val origin: String, val license: String)

/** Música ou vídeo transferido, já descodificado e pronto a cortar. */
data class Media(val id: String, val key: String, val title: String, val author: String, val seconds: Double, val page: String, val license: String, val bytes: Long)

object Json {
    fun project(p: Project): JSONObject = JSONObject().put("v", 1).put("name", p.name).put("bpm", p.bpm).put("key", p.key).put("next", p.nextId)
        .put("tracks", JSONArray().apply { p.tracks.forEach { put(JSONObject().put("vol", it.volume.toDouble()).put("pan", it.pan.toDouble()).put("mute", it.muted).put("solo", it.solo)) } })
        .put("clips", JSONArray().apply { p.clips.forEach { put(JSONObject().put("id", it.id).put("s", it.sampleId).put("t", it.track).put("at", it.start).put("len", it.length).put("off", it.offset).put("g", it.gain.toDouble()).put("p", it.pitch.toDouble()).put("st", it.stretch.toDouble())) } })

    fun project(o: JSONObject): Project {
        val t = o.getJSONArray("tracks"); val c = o.getJSONArray("clips")
        val tracks = (0 until t.length()).map { t.getJSONObject(it) }.map { Track(it.getDouble("vol").toFloat(), it.getDouble("pan").toFloat(), it.getBoolean("mute"), it.getBoolean("solo")) }
        val clips = (0 until c.length()).map { c.getJSONObject(it) }.map { Clip(it.getLong("id"), it.getString("s"), it.getInt("t").coerceIn(0, TRACK_COUNT - 1), it.getInt("at"), it.getInt("len"), it.getInt("off"), it.getDouble("g").toFloat(), it.optDouble("p", 0.0).toFloat(), it.optDouble("st", 1.0).toFloat()) }
        return Project(o.optString("name"), o.getInt("bpm").coerceIn(60, 200), o.getInt("key").coerceIn(-5, 6), tracks + List((TRACK_COUNT - tracks.size).coerceAtLeast(0)) { Track() }, clips, maxOf(o.getLong("next"), (clips.maxOfOrNull { it.id } ?: 0) + 1))
    }
}

class Store(root: File) {
    val samples = File(root, "samples").apply { mkdirs() }
    val media = File(root, "media").apply { mkdirs() }
    private val projects = File(root, "projects").apply { mkdirs() }
    private val current = File(root, "current.json")

    /** Escreve primeiro ao lado, para uma falha a meio nunca estragar o ficheiro anterior. */
    private fun write(f: File, s: String) { val t = File(f.path + ".tmp"); t.writeText(s); if (!t.renameTo(f)) { f.delete(); t.renameTo(f) } }
    private fun arr(f: File) = runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    fun loadCurrent(): Project? = runCatching { Json.project(JSONObject(current.readText())) }.getOrNull()
    fun saveCurrent(p: Project) = write(current, Json.project(p).toString())

    private fun fileFor(name: String) = File(projects, name.map { if (it.isLetterOrDigit() || it in " -_()") it else '_' }.joinToString("").trim().ifBlank { "_" } + ".json")
    fun list(): List<String> = projects.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.lastModified() }.map { it.name.removeSuffix(".json") }
    fun exists(name: String) = fileFor(name).exists()
    fun save(p: Project) = write(fileFor(p.name), Json.project(p).toString())
    fun load(name: String): Project = Json.project(JSONObject(fileFor(name).readText()))
    fun delete(name: String) { fileFor(name).delete() }
    /** Nomes dos projetos guardados que usam um sample. */
    fun usersOf(sample: String) = list().filter { n -> runCatching { load(n).clips.any { it.sampleId == sample } }.getOrDefault(false) }

    fun loadMine() = arr(File(samples, "index.json")).map { Mine(it.getString("id"), it.getString("name"), it.getInt("steps"), it.getInt("frames"), it.optString("origin"), it.optString("license")) }.filter { File(samples, it.id + ".pcm").exists() }
    fun saveMine(l: List<Mine>) = write(File(samples, "index.json"), JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("steps", it.steps).put("frames", it.frames).put("origin", it.origin).put("license", it.license)) } }.toString())
    fun loadMedia() = arr(File(media, "index.json")).map { Media(it.getString("id"), it.getString("key"), it.getString("title"), it.optString("author"), it.getDouble("sec"), it.optString("page"), it.optString("license"), File(media, it.getString("id") + ".pcm").length()) }.filter { it.bytes > 0 }
    fun saveMedia(l: List<Media>) = write(File(media, "index.json"), JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("key", it.key).put("title", it.title).put("author", it.author).put("sec", it.seconds).put("page", it.page).put("license", it.license)) } }.toString())
}
