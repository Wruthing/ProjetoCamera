package br.com.projetocamera.app

import android.app.ActivityManager
import android.net.Uri
import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.image.TagValue
import br.com.projetocamera.image.TiffTag
import br.com.projetocamera.image.TiffWriter
import br.com.projetocamera.photo.DevelopJob
import br.com.projetocamera.photo.DevelopSettings
import br.com.projetocamera.photo.PhotoExporter
import br.com.projetocamera.ui.luts.LutRepo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/**
 * P1.5: a 100 MP picture (10000 × 10000 TIFF, generated here) goes through the whole export in
 * bands, WITHOUT largeHeap, inside the emulator's normal heap limit. Prints the heap class and the
 * peak Java / native heap so the decision in D22 rests on measured numbers.
 */
@RunWith(AndroidJUnit4::class)
class MemoryTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val created = ArrayList<Uri>()
    @After fun cleanup() { created.forEach { runCatching { ctx.contentResolver.delete(it, null, null) } } }

    private fun bigTiff(f: File, w: Int, h: Int) {
        RandomAccessFile(f, "rw").use { raf ->
            raf.setLength(0)
            val tw = TiffWriter(raf.channel)
            val rps = 64
            val img = tw.image(w, h, 3, 8, compression = 8, rowsPerStrip = rps)
            val row = ByteArray(w * 3)
            var y = 0
            while (y < h) {
                val rows = minOf(rps, h - y)
                val strip = ByteArray(w * 3 * rows)
                for (r in 0 until rows) {
                    val yy = y + r
                    for (x in 0 until w) { row[x * 3] = (x * 255 / w).toByte(); row[x * 3 + 1] = (yy * 255 / h).toByte(); row[x * 3 + 2] = 90 }
                    System.arraycopy(row, 0, strip, r * w * 3, w * 3)
                }
                img.writeStrip(strip)
                y += rows
            }
            tw.finish(img.baseTags() + listOf(TagValue.shorts(TiffTag.PHOTOMETRIC, 2)))
        }
    }

    @Test fun exports100MegapixelsWithoutLargeHeap() {
        (ctx.applicationContext as App).awaitReady()
        LutRepo.init(ctx); MediaRegistry.init(ctx)
        val am = ctx.getSystemService(ActivityManager::class.java)
        val info = ctx.packageManager.getApplicationInfo(ctx.packageName, 0)
        assertEquals("largeHeap tem de estar desligado (D22)", 0, info.flags and android.content.pm.ApplicationInfo.FLAG_LARGE_HEAP)
        val f = File(ctx.cacheDir, "grande_100mp.tif")
        val t0 = System.nanoTime()
        bigTiff(f, 10_000, 10_000)
        val genS = (System.nanoTime() - t0) / 1e9
        // peak sampler
        val peakJavaA = java.util.concurrent.atomic.AtomicLong(); val peakNativeA = java.util.concurrent.atomic.AtomicLong()
        val rt = Runtime.getRuntime()
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val sampler = Thread {
            while (running.get()) {
                peakJavaA.accumulateAndGet(rt.totalMemory() - rt.freeMemory(), ::maxOf)
                peakNativeA.accumulateAndGet(Debug.getNativeHeapAllocatedSize(), ::maxOf)
                Thread.sleep(50)
            }
        }.apply { start() }
        val t1 = System.nanoTime()
        val r = try {
            PhotoExporter(ctx).run(DevelopJob(Uri.fromFile(f), DevelopSettings(outJpegP3 = true, outTiffLog = true, outDngCopy = false, sharpen = 0.0, noise = 0.0))) { _, _ -> }
        } finally { running.set(false); sampler.join() }
        val peakJava = peakJavaA.get(); val peakNative = peakNativeA.get()
        created += r.outputs
        val expS = (System.nanoTime() - t1) / 1e9
        val mb = { b: Long -> b / 1024 / 1024 }
        android.util.Log.i("ProjetoCameraTest",
            "memória 100 MP: memoryClass=${am.memoryClass} MB, largeMemoryClass=${am.largeMemoryClass} MB, maxMemory=${mb(rt.maxMemory())} MB, " +
                "pico Java=${mb(peakJava)} MB, pico nativo=${mb(peakNative)} MB, gerar TIFF ${"%.1f".format(genS)} s, exportar ${"%.1f".format(expS)} s, saídas=${r.outputs.size}, avisos=${r.warnings}")
        assertEquals(2, r.outputs.size)
        assertTrue("o pico Java (${mb(peakJava)} MB) ficou dentro do heap normal (${mb(rt.maxMemory())} MB)", peakJava < rt.maxMemory())
        f.delete()
    }
}
