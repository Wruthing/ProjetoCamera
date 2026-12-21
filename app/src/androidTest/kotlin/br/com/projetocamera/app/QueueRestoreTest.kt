package br.com.projetocamera.app

import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.projetocamera.image.TagValue
import br.com.projetocamera.image.TiffTag
import br.com.projetocamera.image.TiffWriter
import br.com.projetocamera.photo.DevState
import br.com.projetocamera.photo.DevelopJob
import br.com.projetocamera.photo.DevelopSettings
import br.com.projetocamera.photo.PhotoQueue
import br.com.projetocamera.ui.Io
import br.com.projetocamera.ui.QueueFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/**
 * P1.7: the export queue survives the process being killed. Two phases run by
 * .github/scripts/queue_kill_test.sh with `am instrument -e fase 1|2` and `am force-stop` between
 * them; in the ordinary test run both are skipped.
 */
@RunWith(AndroidJUnit4::class)
class QueueRestoreTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() { override fun before() = Shots.prepareApp() }).around(compose)

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun phase() = InstrumentationRegistry.getArguments().getString("fase")

    private fun tiff(f: File, w: Int, h: Int) = RandomAccessFile(f, "rw").use { raf ->
        raf.setLength(0)
        val tw = TiffWriter(raf.channel)
        val img = tw.image(w, h, 3, 8, compression = 8, rowsPerStrip = 64)
        var y = 0
        while (y < h) {
            val rows = minOf(64, h - y)
            img.writeStrip(ByteArray(w * 3 * rows) { i -> ((i / 3 % w) * 255 / w).toByte() })
            y += rows
        }
        tw.finish(img.baseTags() + listOf(TagValue.shorts(TiffTag.PHOTOMETRIC, 2)))
    }

    @Test fun phase1EnqueueAndDie() {
        assumeTrue("só no teste de matar o processo", phase() == "1")
        val f = File(ctx.cacheDir, "fila_40mp.tif"); tiff(f, 8000, 5000)
        val s = DevelopSettings(outJpegP3 = true, outTiffLog = true, outDngCopy = false)
        PhotoQueue.enqueue(ctx, DevelopJob(Uri.fromFile(f), s), "fila_1")
        PhotoQueue.enqueue(ctx, DevelopJob(Uri.fromFile(f), s), "fila_2")
        val t0 = System.currentTimeMillis()
        while (PhotoQueue.jobs.value.none { it.state is DevState.Running } && System.currentTimeMillis() - t0 < 20_000) Thread.sleep(100)
        assertTrue("a primeira exportação começou", PhotoQueue.jobs.value.any { it.state is DevState.Running })
        Io.flush()
        assertEquals(2, QueueFile.pending(PhotoQueue.SECTION).size)
        android.util.Log.i("ProjetoCameraTest", "fila: 1 em andamento + 1 esperando gravadas em fila.json; o processo vai ser encerrado")
    }

    @Test fun phase2ResumeAfterKill() {
        assumeTrue("só no teste de matar o processo", phase() == "2")
        assertEquals("fila.json sobreviveu ao processo", 2, QueueFile.pending(PhotoQueue.SECTION).size)
        val title = ctx.resources.getQuantityString(R.plurals.resume_title, 2, 2)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty() }
        Shots.take("09_retomar_fila")
        compose.onAllNodesWithText(ctx.getString(R.string.resume_yes)).onFirst().performClick()
        compose.waitUntil(20_000) { PhotoQueue.jobs.value.size == 2 }
        val states = PhotoQueue.jobs.value.map { it.state }
        android.util.Log.i("ProjetoCameraTest", "fila retomada: ${states.map { it.javaClass.simpleName }}")
        assertTrue("os dois voltaram (o que estava em andamento volta como Waiting)", states.all { it is DevState.Waiting || it is DevState.Running })
        PhotoQueue.cancelAll(ctx)
        File(ctx.cacheDir, "fila_40mp.tif").delete()
    }
}
