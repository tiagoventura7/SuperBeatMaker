package com.tiagoventura.superbeatmaker

import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.StaleObjectException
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
    /** Deita fora a cópia antiga do ecrã, que o UiAutomator por vezes guarda depois de um deslize. */
    private fun fresh() { if (android.os.Build.VERSION.SDK_INT >= 34) ins.uiAutomation.clearCache() }
    private fun desc(s: String, t: Long = 8000): UiObject2? { fresh(); return dev.wait(Until.findObject(By.desc(s)), t) }
    private fun text(s: String, t: Long = 8000): UiObject2? = dev.wait(Until.findObject(By.textContains(s)), t)
    private fun tap(o: UiObject2?) { assertNotNull("elemento em falta", o); val r = o!!.visibleBounds; dev.click(r.centerX(), r.centerY()); Thread.sleep(400) }

    /** Procura um botão numa fila horizontal, deslizando-a devagar para não saltar por cima dele. */
    private fun chip(s: String, row: String = "Pesquisar músicas e vídeos") {
        for (dir in listOf(-1, -1, -1, 1, 1, 1, 1, 1, 1, 1, 1)) {
            try {
                val o = desc(s, 600)
                if (o != null && o.visibleBounds.width() > 60) { tap(o); return }
                val y = (desc(row, 600) ?: desc("Openverse", 600) ?: desc("Internet Archive", 600) ?: desc("Link", 600))!!.visibleBounds.centerY(); val w = dev.displayWidth
                if (dir > 0) dev.swipe(w * 85 / 100, y, w * 50 / 100, y, 35) else dev.swipe(w * 40 / 100, y, w * 95 / 100, y, 20)
                Thread.sleep(700)
            } catch (e: StaleObjectException) { Thread.sleep(300) }
        }
        val seen = dev.findObjects(By.pkg(pkg).desc(java.util.regex.Pattern.compile(".+"))).mapNotNull { runCatching { it.contentDescription + "@" + it.visibleBounds.toShortString() }.getOrNull() }
        Log.w("RESULT", "sem $s; visíveis: $seen"); shot("sem-botao")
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
            val x = tl.left + ((bar * 16 * 3.4f + 38) * d).toInt(); val y = tl.top + ((30 + 46 * track + 23) * d).toInt()
            dev.swipe(a.centerX(), a.centerY(), x, y, 40); Thread.sleep(500)
        }
        dragTo("House 4x4", 0, 0); shot("arrastado"); assertNotNull("o bloco não foi criado", desc("Duplicar"))
        tap(desc("Duplicar"))
        chip("Baixo"); dragTo("House A", 0, 1); chip("Teclas"); dragTo("Piano house A", 0, 2)
        shot("tres-sons")
        val tl = desc("Timeline")!!.visibleBounds; val d = ins.targetContext.resources.displayMetrics.density
        fun px(step: Float) = tl.left + ((14 + step * 3.4f) * d).toInt()
        fun py(track: Int) = tl.top + ((30 + 46 * track + 23) * d).toInt()
        val ruler = tl.top + (15 * d).toInt()
        fun time() = dev.findObject(By.text(java.util.regex.Pattern.compile("\\d+:\\d\\d\\.\\d")))?.text ?: "?"
        // Pega do início: encurta o segundo bloco pela esquerda.
        dev.click(px(48f), py(0)); Thread.sleep(500); shot("pegas"); dev.swipe(px(32f), py(0), px(48f), py(0), 40); Thread.sleep(500); shot("inicio-encurtado"); tap(desc("Anular"))
        // Tom e duração: +3 meios-tons e o dobro da duração.
        dev.click(px(8f), py(2)); Thread.sleep(500); if (desc("Tom e duração", 1000) == null) dev.click(px(8f), py(2))
        tap(desc("Tom e duração")); repeat(3) { tap(desc("Subir meio-tom")) }; tap(desc("Dobro da duração")); assertNotNull("tom", text("+3 meios-tons", 3000)); tap(text("Ouvir")); Thread.sleep(1500); shot("tom-e-duracao")
        tap(dev.findObject(By.text("Aplicar"))); Thread.sleep(2500); shot("tom-aplicado"); tap(desc("Anular"))
        // Cursor arrastado na régua e botões de início e fim.
        dev.swipe(px(4f), ruler, px(37f), ruler, 40); Thread.sleep(500); fresh(); val a = time(); shot("cursor-arrastado")
        tap(desc("Ir para o fim")); fresh(); val b = time(); shot("cursor-no-fim"); tap(desc("Voltar ao início")); fresh(); Log.i("RESULT", "cursor arrastado=$a fim=$b inicio=${time()}")
        assertTrue("cursor: $a $b ${time()}", a != "0:00.0" && b > a && time() == "0:00.0")
        // Manter premido e arrastar: por cima de blocos e numa zona vazia.
        dev.drag(px(17f), py(1), px(30f), py(3), 40); Thread.sleep(600); shot("selecao"); assertNotNull("seleção de tempo", desc("Duplicar seleção"))
        tap(desc("Repetir seleção")); tap(desc("Duplicar seleção")); shot("selecao-duplicada"); tap(desc("Apagar seleção")); shot("selecao-apagada"); tap(desc("Anular")); tap(desc("Anular")); tap(desc("Fechar seleção"))
        tap(desc("Acerca")); assertNotNull("autoria", text("Criado por Cloé Ventura")); shot("acerca"); tap(text("Verificar e instalar")); Log.i("RESULT", "verificação de atualizações=${text("versão mais recente", 40000) != null}"); shot("acerca-verificado"); tap(text("Fechar"))
        dev.click(px(8f), py(2)); Thread.sleep(400); tap(desc("Dividir no cursor")); shot("dividido"); tap(desc("Anular"))
        tap(desc("Tempo e tom")); shot("tempo"); tap(text("Aplicar"))
        // Exportar
        tap(desc("Exportar")); tap(text("M4A")); assertNotNull("exportação", text("Música exportada", 40000)); shot("exportado"); tap(text("Fechar"))
        dev.setOrientationLeft(); Thread.sleep(1500); shot("horizontal"); dev.setOrientationNatural(); Thread.sleep(1500)
    }

    @Test fun voice() {
        text("Começar", 3000)?.let { tap(it) }; Thread.sleep(3000)
        shot("botao-gravar"); tap(desc("Gravar voz")); shot("gravar"); tap(desc("Iniciar gravação"))
        val ok = dev.wait(Until.findObject(By.res(java.util.regex.Pattern.compile(".*permission_allow_foreground_only_button"))), 8000); shot("autorizacao"); if (ok != null) tap(ok)
        Thread.sleep(700); shot("contagem"); Thread.sleep(5000); assertNotNull("não está a gravar", desc("Parar gravação")); shot("a-gravar"); tap(desc("Parar gravação"))
        assertNotNull("revisão", text("Guardar em Os meus", 8000)); shot("revisao"); tap(desc("Ouvir gravação")); Thread.sleep(900); shot("a-ouvir"); tap(text("Guardar em Os meus")); Thread.sleep(1200); shot("em-os-meus")
        // Arrastar a gravação da biblioteca para a pista 7.
        val a = desc("Som Voz 1")!!.visibleBounds; val tl = desc("Timeline")!!.visibleBounds; val d = ins.targetContext.resources.displayMetrics.density
        dev.swipe(a.centerX() - 60, a.centerY(), tl.left + (120 * d).toInt(), tl.top + ((30 + 46 * 6 + 23) * d).toInt(), 40); Thread.sleep(900); shot("voz-na-timeline"); assertNotNull("voz arrastada", desc("Duplicar"))
        // Por cima da mix, a gravação tem de cair no sítio onde foi feita.
        tap(desc("Fechar")); tap(desc("Voltar ao início")); tap(desc("Gravar voz")); tap(desc("Tocar a mix")); shot("gravar-com-mix"); tap(desc("Iniciar gravação")); Thread.sleep(6500); shot("a-gravar-com-mix"); tap(desc("Parar gravação"))
        assertNotNull(text("Pôr na timeline", 8000)); shot("revisao-com-mix"); tap(text("Pôr na timeline")); Thread.sleep(1200); assertNotNull("voz na mix", desc("Duplicar")); shot("voz-na-mix")
    }

    @Test fun search() {
        text("Começar", 3000)?.let { tap(it) }
        val report = StringBuilder()
        for ((src, q) in listOf("Openverse" to "piano loop", "Internet Archive" to "jazz", "SoundCloud" to "drum break", "YouTube" to "creative commons funk music", "Link" to "https://archive.org/details/testmp3testfile")) {
            if (desc("Iniciar pesquisa", 1500) == null) tap(desc("Pesquisar músicas e vídeos"))
            chip(src, "SoundCloud"); val f = dev.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000); assertNotNull("caixa de pesquisa", f); f.text = q; Thread.sleep(300); tap(desc("Iniciar pesquisa"))
            val ic = if (src == "Internet Archive") "Abrir" else "Transferir"
            val ok = dev.wait(Until.hasObject(By.desc(ic)), 120000) == true
            Thread.sleep(2500); shot("pesquisa-" + src.lowercase().replace(' ', '-')); report.append("$src pesquisa=$ok\n"); if (!ok) continue
            if (ic == "Abrir") { tap(dev.findObject(By.desc(ic))); if (dev.wait(Until.hasObject(By.desc("Transferir")), 40000) != true) { shot("arquivo-falhou"); report.append("$src faixas=false\n"); dev.pressBack(); continue } }
            // Ouvir sem transferir, e saltar com o cursor.
            fun time() = runCatching { fresh(); dev.findObject(By.desc(java.util.regex.Pattern.compile("t=\\d+")))?.contentDescription?.substring(2)?.toIntOrNull() }.getOrNull() ?: -1
            var heard = false
            for (k in if (src == "SoundCloud") 0..3 else if (src == "Openverse") 1..2 else 0..0) {
                val o = dev.findObjects(By.descStartsWith("Ouvir ")).getOrNull(k) ?: break; tap(o); Thread.sleep(2500)
                if (k == 0 && src == "SoundCloud") shot("escuta-a-abrir")
                val end = System.currentTimeMillis() + 60000
                while (!heard && System.currentTimeMillis() < end && !dev.hasObject(By.textStartsWith("Não foi possível ouvir")) && !dev.hasObject(By.textContains("protegido"))) { heard = dev.hasObject(By.desc("Pausar escuta")) && time() > 0; Thread.sleep(300) }
                if (heard) break
            }
            if (heard) {
                Thread.sleep(if (src == "SoundCloud") 25000 else if (src == "Openverse") 18000 else if (src == "Internet Archive") 14000 else 3000); val t1 = time()
                val b = desc("Posição na música")!!.visibleBounds; dev.click(b.left + b.width() * 6 / 10, b.centerY()); Thread.sleep(2500); val t2 = time()
                shot("escuta-" + src.lowercase().replace(' ', '-')); report.append("$src escuta=true inicio=$t1 depois-do-salto=$t2\n")
                runCatching { desc("Pausar escuta", 1500)?.let { tap(it) } }
            } else { shot("escuta-falhou-" + src.lowercase().replace(' ', '-')); report.append("$src escuta=false\n") }
            // Há faixas protegidas que ninguém pode transferir: tenta algumas antes de desistir.
            var cut = false
            for (k in 0 until if (src == "SoundCloud") 5 else 1) {
                val o = dev.findObjects(By.desc("Transferir")).getOrNull(k) ?: break
                tap(o); if (k == 0) { Thread.sleep(1200); shot("a-transferir") }
                val end = System.currentTimeMillis() + 200000
                while (System.currentTimeMillis() < end && !cut && dev.findObjects(By.textStartsWith("Falhou")).size <= k) { cut = dev.hasObject(By.text("Pôr na timeline")); Thread.sleep(500) }
                if (cut) break
            }
            shot((if (cut) "corte-" else "falhou-") + src.lowercase().replace(' ', '-')); report.append("$src transferencia=$cut\n")
            if (cut) { tap(text("Ouvir")); Thread.sleep(1500); shot("a-ouvir"); tap(text("Pôr na timeline")); assertNotNull("trecho na timeline", desc("Duplicar")); Thread.sleep(1200); shot("trecho-na-timeline") }
        }
        Log.i("TOUR", report.toString()); dev.executeShellCommand("mkdir -p /sdcard/shots")
        report.lines().filter { it.isNotBlank() }.forEach { Log.i("RESULT", it) }
        // Os serviços externos podem estar em baixo: basta que a maioria funcione.
        assertTrue("demasiadas fontes falharam: $report", report.lines().count { it.endsWith("transferencia=true") } >= 2)
        assertTrue("a escuta falhou: $report", report.lines().count { "escuta=true" in it } >= 2)
    }
}
