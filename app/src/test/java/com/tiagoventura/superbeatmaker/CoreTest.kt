package com.tiagoventura.superbeatmaker

import com.tiagoventura.superbeatmaker.core.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class CoreTest {
    @Test fun placingCutsWhatIsUnderneath() {
        var p = Edit.add(Project(), "a", 0, 0, 64).first
        p = Edit.add(p, "b", 0, 16, 16).first
        val c = p.clips.sortedBy { it.start }
        assertEquals(listOf(0 to 16, 16 to 16, 32 to 32), c.map { it.start to it.length })
        assertEquals(32, c[2].offset); assertEquals(3, c.map { it.id }.toSet().size)
        assertEquals(2, Edit.add(p, "c", 1, 0, 16).first.clips.count { it.start == 0 })
    }
    @Test fun splitKeepsSoundInPlace() {
        val (p, id) = Edit.add(Project(), "a", 2, 8, 32)
        val s = Edit.split(p, id, 20).clips.sortedBy { it.start }
        assertEquals(listOf(12, 20), s.map { it.length }); assertEquals(12, s[1].offset)
    }
    @Test fun trimmingTheStartKeepsTheEndAndTheSoundInPlace() {
        val (p, id) = Edit.add(Project(), "a", 0, 16, 32)
        var c = Edit.trimStart(p, id, 24, 32).clips[0]; assertEquals(listOf(24, 48, 8), listOf(c.start, c.end, c.offset))
        c = Edit.trimStart(p, id, 8, 32).clips[0]; assertEquals(listOf(8, 48, 24), listOf(c.start, c.end, c.offset))
        c = Edit.trimStart(p, id, 0, null).clips[0]; assertEquals("um som que não repete não tem nada antes do início", 16, c.start)
    }
    @Test fun rangeIsClearedAndRepeatedOnAllTracks() {
        var p = Edit.add(Project(), "a", 0, 0, 64).first; p = Edit.add(p, "b", 1, 24, 16).first
        val q = Edit.clear(p, 16, 32).clips.sortedWith(compareBy({ it.track }, { it.start }))
        assertEquals(listOf(0 to 16, 32 to 32, 32 to 8), q.map { it.start to it.length }); assertEquals(8, q[2].offset)
        val r = Edit.repeat(p, 16, 32); assertTrue(r.clips.any { it.track == 1 && it.start == 40 && it.length == 8 && it.offset == 0 })
        assertEquals(r.clips.size, r.clips.map { it.id }.toSet().size); assertEquals(64, r.endStep)
    }
    @Test fun updateIsChosenByVersionAndProcessor() {
        fun rel(v: String, vararg f: String) = """{"tag_name":"v$v","draft":false,"assets":[${f.joinToString(",") { """{"name":"App-$v-$it.apk","browser_download_url":"u/$v/$it","size":5,"digest":"sha256:ab"}""" }}]}"""
        val j = "[${rel("0.10.0")},${rel("0.9.0", "arm64-v8a", "x86_64")},${rel("0.4.0", "arm64-v8a")}]"
        val r = com.tiagoventura.superbeatmaker.net.Updater.pick(j, "0.4.0", listOf("arm64-v8a", "armeabi-v7a"))!!
        assertEquals("0.9.0", r.version); assertEquals("u/0.9.0/arm64-v8a", r.url); assertEquals("ab", r.sha256)
        assertNull(com.tiagoventura.superbeatmaker.net.Updater.pick(j, "0.9.0", listOf("arm64-v8a")))
        assertTrue(com.tiagoventura.superbeatmaker.net.Updater.newer("0.10.0", "0.9.9"))
    }
    @Test fun takeIsTrimmedAndLinedUpWithTheSong() {
        val m = ShortArray(SR * 4); val hit = SR * 2; for (i in hit until hit + 4000) m[i] = 8000
        val free = Take.of(m, null, 120); assertNull(free.step); assertTrue(free.pcm.frames < SR); assertTrue(free.pcm.data.max() > 28000)
        // Primeira amostra a 1000 frames da música: o ataque tem de ficar em 1000 + hit.
        val t = Take.of(m, 1000.0, 120); val at = stepToFrame(t.step!!, 120) + (0 until t.pcm.frames).first { t.pcm.data[2 * it] > 20000 }
        assertEquals(1000.0 + hit, at.toDouble(), 3.0)
        val early = Take.of(ShortArray(SR) { 5000 }, -10000.0, 120); assertEquals(0, early.step); assertEquals(SR - 10000, early.pcm.frames)
        assertTrue(Take.of(ShortArray(SR), null, 120).quiet)
    }
    @Test fun versionsAreReadFromThePublicFeed() = assertEquals(listOf("0.5.0", "0.4.0"), com.tiagoventura.superbeatmaker.net.Updater.versions("""<link href="https://github.com/x/y/releases/tag/v0.5.0"/><link href="https://github.com/x/y/releases/tag/v0.4.0"/>"""))
    @Test fun shapingScalesTheBlockWithoutErasingTheNext() {
        var p = Edit.add(Project(), "a", 0, 0, 32).first; p = Edit.add(p, "a", 0, 32, 32).first
        val q = Edit.shape(p, p.clips.map { it.id }.toSet(), 3f, 2f).clips.sortedBy { it.start }
        assertEquals(listOf(0 to 32, 32 to 64), q.map { it.start to it.length }); assertEquals("a|3.0|2.0", q[0].voiceId)
        assertEquals(listOf(16, 16), Edit.shape(p, p.clips.map { it.id }.toSet(), 0f, .5f).clips.map { it.length })
        val s = Project(clips = listOf(Clip(1, "a", 0, 0, 16, 8, 1f, -2.5f, 1.5f)), nextId = 2)
        assertEquals(s, Json.project(org.json.JSONObject(Json.project(s).toString())))
    }
    @Test fun shiftKeepsTheRequestedLength() {
        val s = Library.render(Library["ky-ep-a"]!!, 120, 0)
        for (loop in listOf(true, false)) for (semi in listOf(-7f, 0f, 5.5f)) assertEquals(100_000, Shift.process(s, semi, 100_000, loop).frames)
    }
    @Test fun everyBuiltinFillsItsLengthAndIsAudible() {
        for (b in Library.all) {
            val p = Library.render(b, 97, 3)
            assertEquals(b.id, stepToFrame(b.steps, 97).toInt(), p.frames)
            assertTrue(b.id, p.data.any { abs(it.toInt()) > 3000 })
        }
    }
    @Test fun demoOnlyUsesExistingSounds() = assertTrue(Library.demo().clips.all { Library[it.sampleId] != null })
    @Test fun stretchGivesExactLength() {
        val s = Library.render(Library["dr-house"]!!, 100, 0)
        assertEquals(123456, Stretch.toFrames(s, 123456).frames)
    }
    @Test fun tempoIsDetected() {
        val p = Edit.add(Project(bpm = 112), "dr-house", 0, 0, 128).first
        val a = Arrangement.compile(p) { val b = Library[it]!!; Voice(Library.render(b, 112, 0), b.steps, b.loops) }
        val f = FloatArray(a.endFrame.toInt() * 2); Mixer.mix(a, TrackGains(p.tracks), 0, a.endFrame.toInt(), f)
        assertEquals(112.0, Tempo.detect(FloatArray(f.size / 2) { f[2 * it] })!!, 0.3)
    }
    @Test fun projectSurvivesJson() { val p = Library.demo().copy(bpm = 93, key = -2); assertEquals(p, Json.project(org.json.JSONObject(Json.project(p).toString()))) }
}
