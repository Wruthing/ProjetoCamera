package br.com.projetocamera.app

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES30
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.LutStack
import br.com.projetocamera.gallery.ItemType
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.image.DngColor
import br.com.projetocamera.image.DngWriter
import br.com.projetocamera.image.RawImage
import br.com.projetocamera.photo.DevelopJob
import br.com.projetocamera.photo.DevelopSettings
import br.com.projetocamera.photo.InputKind
import br.com.projetocamera.photo.PhotoExporter
import br.com.projetocamera.photo.PhotoMode
import br.com.projetocamera.photo.PhotoSource
import br.com.projetocamera.image.OutputSpace
import br.com.projetocamera.studio.ExportSettings
import br.com.projetocamera.studio.MediaInfo
import br.com.projetocamera.studio.Transcoder
import br.com.projetocamera.ui.luts.LutRepo
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/** End-to-end pipelines on a real Android runtime (emulator in CI). */
@RunWith(AndroidJUnit4::class)
class PipelineTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val created = ArrayList<Uri>()

    @After fun cleanup() { created.forEach { runCatching { ctx.contentResolver.delete(it, null, null) } } }

    /** v3 N2: three generated cubes (1D, 33³, 65³) imported, stacked and applied to the preview LUT. */
    @Test fun importCubeAndComposePreview() {
        LutRepo.init(ctx)
        fun cube(name: String, n: Int): File {
            val f = File(ctx.cacheDir, "$name.cube")
            val sw = java.io.StringWriter()
            br.com.projetocamera.color.Lut3D.generate(n) { r, g, b, o -> o[0] = r * 0.95; o[1] = g; o[2] = b * 0.9 }.writeCube(sw)
            f.writeText(sw.toString()); return f
        }
        val oneD = File(ctx.cacheDir, "teste_1d.cube").apply {
            writeText(buildString {
                append("TITLE \"teste 1D\"\nLUT_1D_SIZE 256\n")
                for (i in 0 until 256) { val v = Math.pow(i / 255.0, 1.1); append("%.6f %.6f %.6f\n".format(java.util.Locale.ROOT, v, v, v)) }
            })
        }
        val files = listOf(oneD, cube("teste_33", 33), cube("teste_65", 65))
        val msgs = runBlocking { LutRepo.importUris(ctx, files.map { Uri.fromFile(it) }) }
        assertTrue(msgs.isNotEmpty())
        val luts = files.map { f -> LutRepo.items.value.first { it.origem == f.name || it.nome == f.name.removeSuffix(".cube") } }
        assertEquals(listOf(256, 33, 65), luts.map { it.tamanho })
        val t0 = System.nanoTime()
        val steps = LutRepo.steps(luts.map { br.com.projetocamera.color.StackEntry(it.id, 1.0) })
        assertEquals(3, steps.size)
        LutStack.build(LookCatalog.default, LutFactory.PREVIEW_SIZE, 2.4, steps = steps)
        val ms = (System.nanoTime() - t0) / 1e6
        android.util.Log.i("ProjetoCameraTest", "prévia 33³ com 3 LUTs importados (1D, 33³, 65³): $ms ms")
        luts.forEach { LutRepo.delete(it.id) }
    }

    private fun syntheticVideo(out: File, w: Int = 640, h: Int = 360, frames: Int = 24) {
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, 24); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surf = enc.createInputSurface(); enc.start()
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); EGL14.eglInitialize(dpy, IntArray(2), 0, IntArray(2), 1)
        val cfgs = arrayOfNulls<android.opengl.EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(dpy, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, 0x3142, 1, EGL14.EGL_NONE), 0, cfgs, 0, 1, n, 0)
        val ctxEgl = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        val es = EGL14.eglCreateWindowSurface(dpy, cfgs[0], surf, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(dpy, es, es, ctxEgl)
        val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1; val info = MediaCodec.BufferInfo()
        fun drain(eos: Boolean) {
            while (true) {
                val i = enc.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!eos) return else continue }
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(enc.outputFormat); mux.start(); continue }
                if (i < 0) continue
                val b = enc.getOutputBuffer(i)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && track >= 0) mux.writeSampleData(track, b, info)
                enc.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
        for (k in 0 until frames) {
            val v = ColorMath.samsungLogEncode(0.18 * Math.pow(2.0, (k - 12) / 6.0)).toFloat()
            GLES30.glClearColor(v, v * 0.95f, v * 0.9f, 1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            EGLExt.eglPresentationTimeANDROID(dpy, es, k * 1_000_000_000L / 24)
            EGL14.eglSwapBuffers(dpy, es)
            drain(false)
        }
        enc.signalEndOfInputStream(); drain(true)
        mux.stop(); mux.release(); enc.stop(); enc.release()
        EGL14.eglDestroySurface(dpy, es); EGL14.eglDestroyContext(dpy, ctxEgl); surf.release()
    }

    @Test fun transcoderExportsSyntheticVideo() {
        assumeTrue("o Transcoder roda no serviço mediaProcessing (Android 15+)", Build.VERSION.SDK_INT >= 35)
        val mp4 = File(ctx.cacheDir, "sintetico.mp4")
        syntheticVideo(mp4)
        val info = MediaInfo.read(ctx, Uri.fromFile(mp4))
        assertEquals(640, info.width)
        LutRepo.init(ctx); MediaRegistry.init(ctx)
        val r = Transcoder(ctx).run(info, ExportSettings(targetFps = 24.0, tenBit = true)) { _, _ -> }
        created += r.uri
        assertTrue("quadros ${r.frames}", r.frames >= 20)
        val items = runBlocking { MediaRegistry.load(ctx) }
        assertTrue(items.any { it.type == ItemType.VIDEO_EXPORTADO && it.meta.lookId == LookCatalog.default.id })
        android.util.Log.i("ProjetoCameraTest", "exportação: ${r.frames} quadros, ${r.realtimeFactor}x, 10 bits=${r.tenBitUsed}, avisos=${r.warnings}")
    }

    private fun syntheticDng(f: File) {
        val w = 512; val h = 384
        val cfa = intArrayOf(0, 1, 1, 2)
        val s = ShortArray(w * h) { i ->
            val x = i % w; val y = i / w
            val rgb = doubleArrayOf(0.05 + 0.6 * x / w, 0.05 + 0.5 * y / h, 0.2)
            (64 + rgb[cfa[((y and 1) shl 1) or (x and 1)]] * (1023 - 64)).toInt().toShort()
        }
        val color = DngColor(ColorMath.M709_XYZ.inverse(), null, null, null, 21, 0, doubleArrayOf(1.0, 1.0, 1.0), null, 0.0)
        val raw = RawImage(w, h, s, 1, cfa, DoubleArray(4) { 64.0 }, 1023.0, color)
        RandomAccessFile(f, "rw").use { DngWriter.write(it.channel, raw) }
    }

    @Test fun developsSyntheticDngAndJpeg() {
        LutRepo.init(ctx); MediaRegistry.init(ctx)
        val dng = File(ctx.cacheDir, "sintetico.dng"); syntheticDng(dng)
        val r1 = PhotoExporter(ctx).run(DevelopJob(Uri.fromFile(dng), DevelopSettings(outJpegP3 = true, outTiffLog = true, outUltraHdr = true, outDngCopy = false))) { _, _ -> }
        created += r1.outputs
        assertEquals(3, r1.outputs.size)
        val jpg = File(ctx.cacheDir, "sintetico.jpg")
        Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff8a6a4a.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, jpg.outputStream())
        val sdr = PhotoSource.open(ctx, Uri.fromFile(jpg), "")
        assertTrue("JPEG SDR é pseudo-Log", !sdr.realLog && sdr.directAllowed && sdr.autoRecover > 0)
        val r2 = PhotoExporter(ctx).run(DevelopJob(Uri.fromFile(jpg), DevelopSettings(outJpegP3 = true, outTiffLog = false, outDngCopy = false))) { _, _ -> }
        created += r2.outputs
        assertEquals(1, r2.outputs.size)
        // "Direto", mirrored, TIFF sRGB with the look
        val r3 = PhotoExporter(ctx).run(DevelopJob(Uri.fromFile(jpg), DevelopSettings(mode = PhotoMode.DIRECT, flip = true, outJpegP3 = true,
            outTiffLog = false, outTiffLook = true, tiffSpace = OutputSpace.SRGB, outDngCopy = false))) { _, _ -> }
        created += r3.outputs
        assertEquals(2, r3.outputs.size)
        // Ultra HDR input: a JPEG with a gain map is read as real Log (when the platform writes the map)
        val uhdr = File(ctx.cacheDir, "sintetico_uhdr.jpg")
        val base = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(0xffe0e0e0.toInt()) }
        val map = Bitmap.createBitmap(160, 120, Bitmap.Config.ALPHA_8).apply { eraseColor(android.graphics.Color.argb(200, 0, 0, 0)) }
        base.gainmap = android.graphics.Gainmap(map).apply { setRatioMax(4f, 4f, 4f); displayRatioForFullHdr = 4f }
        uhdr.outputStream().use { base.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val hasMap = android.graphics.BitmapFactory.decodeFile(uhdr.path).hasGainmap()
        android.util.Log.i("ProjetoCameraTest", "JPEG com mapa de ganho gravado pelo sistema: $hasMap")
        if (hasMap) {
            val p = PhotoSource.open(ctx, Uri.fromFile(uhdr), "")
            assertTrue("Ultra HDR lido como Log real", p.realLog && p.kind == InputKind.ULTRA_HDR)
            var peak = 0f
            PhotoSource.scene(ctx, p, DevelopSettings(), 1) { st -> for (v in st.rgb) peak = maxOf(peak, v) }
            android.util.Log.i("ProjetoCameraTest", "Ultra HDR: pico de cena $peak (SDR branco = 1)")
            assertTrue("o mapa de ganho leva o branco acima de 1: $peak", peak > 1.5f)
        }
        val items = runBlocking { MediaRegistry.load(ctx) }
        val keys = (r1.outputs + r2.outputs + r3.outputs).map { MediaRegistry.keyOf(it) }.toSet()
        val mine = items.filter { it.key in keys }
        assertTrue("galeria: ${mine.map { it.type }}", mine.any { it.type == ItemType.FOTO_LOG } && mine.count { it.type == ItemType.FOTO_REVELADA } >= 2)
        assertTrue(r3.outputs.all { o -> mine.any { it.key == MediaRegistry.keyOf(o) } })
        assertTrue(mine.all { it.meta.grupoId != null })
        // the TIFF preview the gallery uses
        val tiff = mine.first { it.type == ItemType.FOTO_LOG }
        assertTrue(MediaRegistry.tiffPreview(ctx, Uri.parse(tiff.uri)) != null)
    }

    /** v3 N4: a .cube exported by the Studio shows up in the Gallery under the LUTs chip. */
    @Test fun exportedCubeAppearsUnderLuts() {
        MediaRegistry.init(ctx)
        val u = br.com.projetocamera.studio.CubeExport.save(ctx, LookCatalog.default.id, 0.7, br.com.projetocamera.color.LookAdjust(), 2.2, 33)
        created += u
        val items = runBlocking { MediaRegistry.load(ctx) }
        val luts = br.com.projetocamera.gallery.GalleryLogic.filter(items, br.com.projetocamera.gallery.GalleryFilter.LUTS)
        assertTrue("LUTs: ${luts.map { it.row.name }}", luts.any { it.key == MediaRegistry.keyOf(u) })
    }
}
