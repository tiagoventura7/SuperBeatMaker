package com.tiagoventura.superbeatmaker

import android.content.Intent
import android.os.Environment
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Percorre a app como um utilizador e guarda capturas de cada ecrã. */
@RunWith(AndroidJUnit4::class)
class TourTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val dev = UiDevice.getInstance(ins)
    private val pkg = "com.tiagoventura.superbeatmaker"
    private var n = 0

    private fun shot(name: String) { Thread.sleep(700); dev.executeShellCommand("mkdir -p /sdcard/shots"); dev.executeShellCommand("screencap -p /sdcard/shots/%02d-%s.png".format(++n, name)); Log.i("TOUR", "shot $name") }
    private fun desc(s: String, t: Long = 8000): UiObject2? = dev.wait(Until.findObject(By.desc(s)), t)
    private fun text(s: String, t: Long = 8000): UiObject2? = dev.wait(Until.findObject(By.textContains(s)), t)
    private fun tap(o: UiObject2?) { assertNotNull("elemento em falta", o); val r = o!!.visibleBounds; dev.click(r.centerX(), r.centerY()); Thread.sleep(400) }

    @Before fun launch() {
        dev.wakeUp(); dev.executeShellCommand("wm dismiss-keyguard")
        val c = ins.targetContext
        c.startActivity(c.packageManager.getLaunchIntentForPackage(pkg)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        dev.wait(Until.hasObject(By.pkg(pkg)), 20000)
    }

    @Test fun tour() {
        shot("ajuda"); tap(text("Start") ?: text("Começar")); Thread.sleep(4000); shot("estudio")
        // Tocar
        tap(desc("Play")); Thread.sleep(3500); shot("a-tocar"); assertNotNull("não está a tocar", desc("Pause")); tap(desc("Pause"))
        // Projeto vazio e arrastar três sons
        tap(desc("Projects")); shot("projetos"); tap(text("New")); Thread.sleep(500)
        fun dragTo(sound: String, bar: Int, track: Int) {
            val a = desc("Sound $sound")!!.visibleBounds; val tl = desc("Timeline")!!.visibleBounds; val d = ins.targetContext.resources.displayMetrics.density
            val x = tl.left + ((bar * 16 * 6.5f + 24) * d).toInt(); val y = tl.top + ((30 + 46 * track + 23) * d).toInt()
            dev.swipe(a.centerX(), a.centerY(), x, y, 40); Thread.sleep(500)
        }
        dragTo("House 4x4", 0, 0); shot("arrastado"); assertNotNull("o bloco não foi criado", desc("Duplicate"))
        tap(desc("Duplicate"))
        tap(desc("Bass")); dragTo("House A", 0, 1); tap(desc("Keys")); dragTo("Piano house A", 0, 2)
        shot("tres-sons")
        tap(desc("Split at playhead")); shot("dividido"); tap(desc("Undo"))
        tap(desc("Tempo and key")); shot("tempo"); tap(text("Apply"))
        // Exportar
        tap(desc("Export")); tap(text("M4A")); assertNotNull("exportação", text("Song exported", 40000)); shot("exportado"); tap(text("Close"))
        dev.setOrientationLeft(); Thread.sleep(1500); shot("horizontal"); dev.setOrientationNatural(); Thread.sleep(1500)
    }

    @Test fun search() {
        text("Start", 3000)?.let { tap(it) }
        val report = StringBuilder()
        for ((src, q) in listOf("Openverse" to "piano loop", "Internet Archive" to "jazz", "SoundCloud" to "drum break", "YouTube" to "creative commons funk music")) {
            if (desc("Start search", 1500) == null) tap(desc("Search music and videos"))
            if (src == "YouTube") dev.findObject(By.desc("SoundCloud"))?.let { val r = it.visibleBounds; dev.swipe(r.left, r.centerY(), dev.displayWidth - 40, r.centerY(), 20); Thread.sleep(500) }
            tap(desc(src)); val f = desc("Search text")!!; f.text = q; Thread.sleep(300); tap(desc("Start search"))
            val ic = if (src == "Internet Archive") "Open" else "Download"
            val ok = dev.wait(Until.hasObject(By.desc(ic)), 120000) == true
            Thread.sleep(2500); shot("pesquisa-" + src.lowercase().replace(' ', '-')); report.append("$src pesquisa=$ok\n"); if (!ok) continue
            if (ic == "Open") { tap(dev.findObject(By.desc(ic))); if (dev.wait(Until.hasObject(By.desc("Download")), 40000) != true) { shot("arquivo-falhou"); report.append("$src faixas=false\n"); dev.pressBack(); continue } }
            tap(dev.findObject(By.desc("Download"))); Thread.sleep(1500); shot("a-transferir")
            val cut = text("Add to timeline", 150000) != null
            shot((if (cut) "corte-" else "falhou-") + src.lowercase().replace(' ', '-')); report.append("$src transferencia=$cut\n")
            if (cut) { tap(text("Listen")); Thread.sleep(1500); shot("a-ouvir"); tap(text("Add to timeline")); assertNotNull("trecho na timeline", desc("Duplicate")); Thread.sleep(1200); shot("trecho-na-timeline") }
        }
        Log.i("TOUR", report.toString()); dev.executeShellCommand("mkdir -p /sdcard/shots")
        File(Environment.getExternalStorageDirectory(), "x"); report.lines().filter { it.isNotBlank() }.forEach { Log.i("RESULT", it) }
        assertTrue("fontes livres falharam: $report", "Openverse transferencia=true" in report)
    }
}
