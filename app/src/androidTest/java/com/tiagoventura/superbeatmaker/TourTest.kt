package com.tiagoventura.superbeatmaker

import android.content.Intent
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

    private fun chipRow(s: String, ref: String) {
        repeat(4) { dev.findObject(By.desc(s))?.let { tap(it); return }; val y = desc(ref)?.visibleBounds?.centerY() ?: desc("Openverse")!!.visibleBounds.centerY(); dev.swipe(dev.displayWidth * 9 / 10, y, dev.displayWidth / 3, y, 25); Thread.sleep(600) }
        tap(desc(s))
    }
    private fun chip(s: String) {
        repeat(5) {
            desc(s, 700)?.let { if (it.visibleBounds.width() > 40) { tap(it); return } }
            val y = desc("Pesquisar músicas e vídeos")!!.visibleBounds.centerY(); dev.swipe(dev.displayWidth * 9 / 10, y, dev.displayWidth / 2, y, 25); Thread.sleep(600)
        }
        tap(desc(s))
    }
    @Before fun launch() {
        dev.wakeUp(); dev.executeShellCommand("wm dismiss-keyguard")
        val c = ins.targetContext
        c.startActivity(c.packageManager.getLaunchIntentForPackage(pkg)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        dev.wait(Until.hasObject(By.pkg(pkg)), 20000)
    }

    @Test fun tour() {
        shot("ajuda"); tap(text("Começar")); Thread.sleep(4000); shot("estudio")
        // Tocar
        tap(desc("Tocar")); Thread.sleep(3500); shot("a-tocar"); assertNotNull("não está a tocar", desc("Pausa")); tap(desc("Pausa"))
        // Projeto vazio e arrastar três sons
        tap(desc("Projetos")); shot("projetos"); tap(text("Novo")); Thread.sleep(500)
        fun dragTo(sound: String, bar: Int, track: Int) {
            val a = desc("Som $sound")!!.visibleBounds; val tl = desc("Timeline")!!.visibleBounds; val d = ins.targetContext.resources.displayMetrics.density
            val x = tl.left + ((bar * 16 * 3.4f + 24) * d).toInt(); val y = tl.top + ((30 + 46 * track + 23) * d).toInt()
            dev.swipe(a.centerX(), a.centerY(), x, y, 40); Thread.sleep(500)
        }
        dragTo("House 4x4", 0, 0); shot("arrastado"); assertNotNull("o bloco não foi criado", desc("Duplicar"))
        tap(desc("Duplicar"))
        chip("Baixo"); dragTo("House A", 0, 1); chip("Teclas"); dragTo("Piano house A", 0, 2)
        shot("tres-sons")
        tap(desc("Dividir no cursor")); shot("dividido"); tap(desc("Anular"))
        tap(desc("Tempo e tom")); shot("tempo"); tap(text("Aplicar"))
        // Exportar
        tap(desc("Exportar")); tap(text("M4A")); assertNotNull("exportação", text("Música exportada", 40000)); shot("exportado"); tap(text("Fechar"))
        dev.setOrientationLeft(); Thread.sleep(1500); shot("horizontal"); dev.setOrientationNatural(); Thread.sleep(1500)
    }

    @Test fun search() {
        text("Começar", 3000)?.let { tap(it) }
        val report = StringBuilder()
        for ((src, q) in listOf("Openverse" to "piano loop", "Internet Archive" to "jazz", "SoundCloud" to "drum break", "YouTube" to "creative commons funk music", "Link" to "https://archive.org/details/testmp3testfile")) {
            if (desc("Iniciar pesquisa", 1500) == null) tap(desc("Pesquisar músicas e vídeos"))
            if (src == "YouTube") dev.findObject(By.desc("SoundCloud"))?.let { val r = it.visibleBounds; dev.swipe(r.left, r.centerY(), dev.displayWidth - 40, r.centerY(), 20); Thread.sleep(500) }
            if (src == "Link") chipRow("Link", "SoundCloud") else tap(desc(src)); val f = dev.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000); assertNotNull("caixa de pesquisa", f); f.text = q; Thread.sleep(300); tap(desc("Iniciar pesquisa"))
            val ic = if (src == "Internet Archive") "Abrir" else "Transferir"
            val ok = dev.wait(Until.hasObject(By.desc(ic)), 120000) == true
            Thread.sleep(2500); shot("pesquisa-" + src.lowercase().replace(' ', '-')); report.append("$src pesquisa=$ok\n"); if (!ok) continue
            if (ic == "Abrir") { tap(dev.findObject(By.desc(ic))); if (dev.wait(Until.hasObject(By.desc("Transferir")), 40000) != true) { shot("arquivo-falhou"); report.append("$src faixas=false\n"); dev.pressBack(); continue } }
            tap(dev.findObject(By.desc("Transferir"))); Thread.sleep(1500); shot("a-transferir")
            dev.wait(Until.hasObject(By.text(java.util.regex.Pattern.compile("Pôr na timeline|Falhou.*", java.util.regex.Pattern.DOTALL))), 240000)
            val cut = text("Pôr na timeline", 500) != null
            shot((if (cut) "corte-" else "falhou-") + src.lowercase().replace(' ', '-')); report.append("$src transferencia=$cut\n")
            if (cut) { tap(text("Ouvir")); Thread.sleep(1500); shot("a-ouvir"); tap(text("Pôr na timeline")); assertNotNull("trecho na timeline", desc("Duplicar")); Thread.sleep(1200); shot("trecho-na-timeline") }
        }
        Log.i("TOUR", report.toString()); dev.executeShellCommand("mkdir -p /sdcard/shots")
        report.lines().filter { it.isNotBlank() }.forEach { Log.i("RESULT", it) }
        assertTrue("fontes livres falharam: $report", "Openverse transferencia=true" in report)
    }
}
