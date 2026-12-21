package br.com.projetocamera.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.SemanticsMatcher
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.projetocamera.photo.DevelopViewModel
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File

/**
 * P2 on the emulator: a 24 MP photo; dragging the exposure is drawn by the GL proxy while the
 * slider moves; the history survives rotation (undo after recreate); the panel collapses and
 * reopens by swiping its handle.
 */
@RunWith(AndroidJUnit4::class)
class PhotoEditorTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() { override fun before() = Shots.prepareApp() }).around(compose)
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun str(id: Int) = ctx.getString(id)

    private fun photo24mp(): Uri {
        val f = File(ctx.cacheDir, "editor_24mp.jpg")
        if (!f.exists()) {
            val w = 6000; val h = 4000
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val row = IntArray(w)
            for (y in 0 until h) {
                for (x in 0 until w) row[x] = (0xff shl 24) or ((x * 255 / w) shl 16) or ((y * 255 / h) shl 8) or 0x70
                bmp.setPixels(row, 0, w, 0, y, w, 1)
            }
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
        }
        return Uri.fromFile(f)
    }

    private fun evSlider() = compose.onAllNodes(hasContentDescription(str(br.com.projetocamera.photo.R.string.dev_ev)) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).onFirst()

    private fun evValue(): Float = evSlider().fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    @Test fun liveExposureHistoryAndPanel() {
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(str(R.string.home_tagline))).fetchSemanticsNodes().isNotEmpty() }
        val t0 = System.currentTimeMillis()
        Incoming.offer(IncomingKind.PHOTO, listOf(photo24mp()))
        // the editor opens and finishes the first preview (a 24 MP JPEG decoded in bands on a software emulator)
        try {
            compose.waitUntil(180_000) { compose.onAllNodes(hasContentDescription(str(br.com.projetocamera.photo.R.string.dev_compare))).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            runCatching { compose.onRoot().printToLog("ProjetoCameraTest") }
            android.util.Log.e("ProjetoCameraTest", "editor não abriu em 180 s; erros: ${br.com.projetocamera.ui.ErrorLog.recent(10)}")
            Shots.take("falha_editor_24mp")
            throw e
        }
        android.util.Log.i("ProjetoCameraTest", "foto 24 MP aberta no editor em ${System.currentTimeMillis() - t0} ms")
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription(str(br.com.projetocamera.photo.R.string.dev_ev)) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes().isNotEmpty() }
        Shots.take("10_fotos_editor")

        // drag the exposure in 12 steps: the GL proxy draws while the slider moves
        val gl0 = DevelopViewModel.glFrames.get()
        var worst = 0L
        for (i in 1..12) {
            val t = System.nanoTime()
            evSlider().performSemanticsAction(SemanticsActions.SetProgress) { it(i * 0.1f) }
            compose.waitForIdle()
            worst = maxOf(worst, (System.nanoTime() - t) / 1_000_000)
        }
        // the first GL frame creates the context and uploads the proxy (slow with the emulator's software GLES)
        val tGl = System.currentTimeMillis()
        while (DevelopViewModel.glFrames.get() == gl0 && System.currentTimeMillis() - tGl < 20_000) Thread.sleep(100)
        android.util.Log.i("ProjetoCameraTest", "primeiro quadro GL ${System.currentTimeMillis() - tGl} ms depois do arraste")
        Thread.sleep(500)
        val glFrames = DevelopViewModel.glFrames.get() - gl0
        android.util.Log.i("ProjetoCameraTest", "foto 24 MP: $glFrames quadros GL durante o arraste de 12 passos; passo mais lento da UI $worst ms")
        if (glFrames < 1) { br.com.projetocamera.ui.Io.flush(); android.util.Log.e("ProjetoCameraTest", "erros: ${br.com.projetocamera.ui.ErrorLog.recent(15)}; GL: ${br.com.projetocamera.gl.OffscreenLook.lastError}") }
        assertTrue("o proxy GL desenhou durante o arraste ($glFrames); erros: ${br.com.projetocamera.ui.ErrorLog.recent(5)}", glFrames >= 1)
        assertTrue("a UI não travou: passo mais lento $worst ms", worst < 2000)
        assertEquals(1.2f, evValue(), 0.01f)
        Shots.take("11_fotos_exposicao")

        // the step is recorded after 0.5 s of rest; it survives recreation (rotation)
        Thread.sleep(1200)
        compose.activityRule.scenario.recreate()
        compose.waitUntil(30_000) { compose.onAllNodes(hasContentDescription(str(br.com.projetocamera.photo.R.string.dev_ev)) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription(str(br.com.projetocamera.photo.R.string.dev_undo)).onFirst().performClick()
        compose.waitUntil(10_000) { kotlin.math.abs(evValue()) < 0.01f }

        // swipe the handle down: the panel collapses to one slider; up: the tabs come back
        val down = str(br.com.projetocamera.ui.R.string.ui_panel_down); val up = str(br.com.projetocamera.ui.R.string.ui_panel_up)
        // a real swipe of the handle (400 px, longer than the 40 dp threshold)
        compose.onAllNodesWithContentDescription(down).onFirst().performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(0f, 400f), 300) }
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(up).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodes(hasText(str(br.com.projetocamera.photo.R.string.dev_tab_look))).fetchSemanticsNodes().isEmpty())
        Shots.take("12_fotos_painel_recolhido")
        compose.onAllNodesWithContentDescription(up).onFirst().performTouchInput { swipe(center, center - androidx.compose.ui.geometry.Offset(0f, 400f), 300) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(str(br.com.projetocamera.photo.R.string.dev_tab_look))).fetchSemanticsNodes().isNotEmpty() }
    }
}
