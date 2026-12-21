package br.com.projetocamera.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.ui.AccentColor
import br.com.projetocamera.ui.Io
import br.com.projetocamera.ui.QueueFile
import br.com.projetocamera.ui.ThemeChoice
import br.com.projetocamera.ui.luts.LutRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * P5.7: run by .github/scripts/atualizacao_test.sh after the previous APK left data in the old
 * formats and this one was installed over it. Skipped in the ordinary test run.
 */
@RunWith(AndroidJUnit4::class)
class UpdateTest {
    @Test fun dataSurvivedTheUpdate() {
        assumeTrue("só no teste de atualização", InstrumentationRegistry.getArguments().getString("fase") == "atualizacao")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val app = ctx.applicationContext as App
        app.awaitReady()
        // preferences of the old version
        val p = app.prefs.value
        assertTrue(p.tutorialDone); assertEquals(ThemeChoice.ESCURO, p.theme); assertEquals(AccentColor.VERDE, p.accent); assertEquals(2, p.gridSize)
        // LUT library (index.json as a bare list)
        val lut = LutRepo.items.value.firstOrNull { it.id == "antigo1" }
        assertNotNull("o LUT do usuário continua na biblioteca", lut)
        assertEquals(0.8, lut!!.intensidadePadrao, 1e-9)
        // gallery index (bare list)
        val meta = MediaRegistry.meta("ms:987654321")
        assertNotNull("o índice da Galeria continua", meta); assertTrue(meta!!.favorito)
        // export queue (fila.json v1)
        assertEquals(1, QueueFile.pendingCount())
        // after a save the gallery index is in the new format
        MediaRegistry.update("ms:987654321") { it.copy(favorito = !it.favorito) }
        Io.flush(); Thread.sleep(300); Io.flush()
        val g = File(Io.filesDir(ctx), "galeria.json").readText()
        android.util.Log.i("ProjetoCameraTest", "atualização: dados mantidos; galeria.json agora começa com ${g.take(14)}")
        assertTrue("galeria.json regravado com versão", g.trimStart().startsWith("{"))
    }
}
