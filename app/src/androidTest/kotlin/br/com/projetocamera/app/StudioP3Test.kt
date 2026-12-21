package br.com.projetocamera.app

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES30
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.studio.ExportSettings
import br.com.projetocamera.studio.MediaInfo
import br.com.projetocamera.studio.Transcoder
import br.com.projetocamera.ui.luts.LutRepo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sin

/** P3 on the emulator: export a trimmed piece (duration, frames, audio) and a batch where each clip has its own look. */
@RunWith(AndroidJUnit4::class)
class StudioP3Test {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val created = ArrayList<Uri>()
    @After fun cleanup() { created.forEach { runCatching { ctx.contentResolver.delete(it, null, null) } } }

    /** 2 s of 640×360 H.264 at 24 fps, every frame the same Samsung Log grey [code], plus 2 s of AAC (440 Hz). */
    private fun clipWithAudio(out: File, code: Float = 0.45f, seconds: Int = 2) {
        val fps = 24; val frames = fps * seconds
        // ---- audio first (encoded samples kept in memory)
        val rate = 48_000
        val aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
        }
        val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        aEnc.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); aEnc.start()
        val aSamples = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var aOutFmt: MediaFormat? = null
        val total = rate * seconds; var fed = 0; var inEos = false; val ai = MediaCodec.BufferInfo()
        while (true) {
            if (!inEos) {
                val i = aEnc.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val b = aEnc.getInputBuffer(i)!!; b.clear()
                    val n = minOf(1024, total - fed)
                    if (n <= 0) { aEnc.queueInputBuffer(i, 0, 0, fed * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                    else {
                        for (k in 0 until n) b.putShort((sin(2 * Math.PI * 440 * (fed + k) / rate) * 8000).toInt().toShort())
                        aEnc.queueInputBuffer(i, 0, n * 2, fed * 1_000_000L / rate, 0); fed += n
                    }
                }
            }
            val o = aEnc.dequeueOutputBuffer(ai, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) aOutFmt = aEnc.outputFormat
            else if (o >= 0) {
                if (ai.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && ai.size > 0) {
                    val bb = aEnc.getOutputBuffer(o)!!; val bytes = ByteArray(ai.size); bb.position(ai.offset); bb.get(bytes)
                    aSamples += bytes to MediaCodec.BufferInfo().also { it.set(0, ai.size, ai.presentationTimeUs, ai.flags) }
                }
                aEnc.releaseOutputBuffer(o, false)
                if (ai.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        aEnc.stop(); aEnc.release()
        // ---- video through a GL surface, then mux both
        val w = 640; val h = 360
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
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
        var vTrack = -1; var aTrack = -1; val info = MediaCodec.BufferInfo()
        fun drain(eos: Boolean) {
            while (true) {
                val i = enc.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!eos) return else continue }
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { vTrack = mux.addTrack(enc.outputFormat); aTrack = mux.addTrack(aOutFmt!!); mux.start(); continue }
                if (i < 0) continue
                val b = enc.getOutputBuffer(i)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && vTrack >= 0) mux.writeSampleData(vTrack, b, info)
                enc.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
        for (k in 0 until frames) {
            GLES30.glClearColor(code, code, code, 1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            EGLExt.eglPresentationTimeANDROID(dpy, es, k * 1_000_000_000L / fps)
            EGL14.eglSwapBuffers(dpy, es)
            drain(false)
        }
        enc.signalEndOfInputStream(); drain(true)
        for ((bytes, bi) in aSamples) mux.writeSampleData(aTrack, ByteBuffer.wrap(bytes), bi)
        mux.stop(); mux.release(); enc.stop(); enc.release()
        EGL14.eglDestroySurface(dpy, es); EGL14.eglDestroyContext(dpy, ctxEgl); surf.release()
    }

    private fun tracks(uri: Uri): Pair<Long, Long?> {
        // first video and first audio sample times
        val ex = MediaExtractor(); ex.setDataSource(ctx, uri, null)
        var v = -1L; var a: Long? = null
        for (t in 0 until ex.trackCount) {
            val mime = ex.getTrackFormat(t).getString(MediaFormat.KEY_MIME) ?: continue
            ex.selectTrack(t); ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val first = ex.sampleTime
            if (mime.startsWith("video/")) v = first else if (mime.startsWith("audio/")) a = first
            ex.unselectTrack(t)
        }
        ex.release()
        return v to a
    }

    @Test fun trimmedExportHasTheRightLengthAndAudio() {
        assumeTrue("o Transcoder roda no serviço mediaProcessing (Android 15+)", Build.VERSION.SDK_INT >= 35)
        LutRepo.init(ctx); MediaRegistry.init(ctx)
        val f = File(ctx.cacheDir, "p3_corte.mp4"); clipWithAudio(f)
        val info = MediaInfo.read(ctx, Uri.fromFile(f))
        assertTrue("o clipe sintético tem áudio", info.hasAudio)
        val r = Transcoder(ctx).run(info, ExportSettings(targetFps = 24.0, tenBit = false, trimStartUs = 500_000, trimEndUs = 1_500_000)) { _, _ -> }
        created += r.uri
        val mmr = MediaMetadataRetriever().apply { setDataSource(ctx, r.uri) }
        val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        val count = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
        mmr.release()
        val (v0, a0) = tracks(r.uri)
        android.util.Log.i("ProjetoCameraTest", "corte 0,5 s a 1,5 s: ${r.frames} quadros escritos, contêiner $count quadros, $durMs ms, vídeo começa em $v0 µs, áudio em $a0 µs")
        assertTrue("quadros ${r.frames} (esperado 24 ± 1)", abs(r.frames - 24) <= 1)
        assertTrue("duração $durMs ms (esperado ~1000)", durMs in 900..1150)
        assertEquals("o vídeo recomeça em zero", 0L, v0)
        assertTrue("o áudio veio junto", a0 != null)
        assertTrue("o áudio recomeça perto de zero ($a0 µs)", a0!! < 60_000)
    }

    @Test fun eachClipOfTheBatchUsesItsOwnLook() {
        assumeTrue(Build.VERSION.SDK_INT >= 35)
        LutRepo.init(ctx); MediaRegistry.init(ctx)
        val code = 0.45f
        val f = File(ctx.cacheDir, "p3_lote.mp4"); clipWithAudio(f, code, 1)
        val info = MediaInfo.read(ctx, Uri.fromFile(f))
        // expected centre colour of each look on the CPU (Rec.709 code at gamma 2.4, intensity 1)
        fun expected(id: String): IntArray {
            val (look, base) = LookCatalog.luts(LookCatalog.byId(id), 33, 2.4)
            val o = DoubleArray(3); look.apply(code.toDouble(), code.toDouble(), code.toDouble(), o); base.hashCode()
            return IntArray(3) { (o[it].coerceIn(0.0, 1.0) * 255 + 0.5).toInt() }
        }
        val choices = LookCatalog.choices.map { it.id }
        // the two looks whose expected colours differ most
        val (a, b) = choices.flatMap { x -> choices.map { y -> x to y } }.filter { it.first != it.second }
            .maxBy { (x, y) -> val ex = expected(x); val ey = expected(y); (0..2).sumOf { abs(ex[it] - ey[it]) } }
        val outs = listOf(a, b).map { id ->
            Transcoder(ctx).run(info, ExportSettings(lookId = id, intensity = 1.0, targetFps = 24.0, tenBit = false, gamma = 2.4)) { _, _ -> }.also { created += it.uri }
        }
        val centres = outs.map { r ->
            val mmr = MediaMetadataRetriever().apply { setDataSource(ctx, r.uri) }
            val bmp = mmr.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!; mmr.release()
            val c = bmp.getPixel(bmp.width / 2, bmp.height / 2)
            intArrayOf((c shr 16) and 0xff, (c shr 8) and 0xff, c and 0xff)
        }
        val ea = expected(a); val eb = expected(b)
        fun d(x: IntArray, y: IntArray) = (0..2).sumOf { abs(x[it] - y[it]) }
        android.util.Log.i("ProjetoCameraTest", "lote: $a esperado ${ea.toList()} saiu ${centres[0].toList()}; $b esperado ${eb.toList()} saiu ${centres[1].toList()}")
        assertTrue("saída de $a mais perto do seu look", d(centres[0], ea) < d(centres[0], eb))
        assertTrue("saída de $b mais perto do seu look", d(centres[1], eb) < d(centres[1], ea))
    }

    /** Files of the app named [prefix]* in [relPath], pending ones included. */
    private fun leftovers(prefix: String): List<String> {
        val args = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("$prefix%"))
            putInt(android.provider.MediaStore.QUERY_ARG_MATCH_PENDING, android.provider.MediaStore.MATCH_INCLUDE)
        }
        val out = ArrayList<String>()
        ctx.contentResolver.query(android.provider.MediaStore.Files.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL), arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME), args, null)?.use { c ->
            while (c.moveToNext()) out += c.getString(0)
        }
        return out
    }

    /** P5.2: a cancelled export leaves no partial file and the next export still works (encoder, GL and Surface released). */
    @Test fun cancelledExportsLeaveNothingBehind() {
        assumeTrue(Build.VERSION.SDK_INT >= 35)
        LutRepo.init(ctx); MediaRegistry.init(ctx)
        // ---- video
        val f = File(ctx.cacheDir, "p5_cancela.mp4"); clipWithAudio(f, 0.45f, 2)
        val info = MediaInfo.read(ctx, Uri.fromFile(f))
        val token = br.com.projetocamera.studio.CancelToken()
        var cancelled = false
        try {
            br.com.projetocamera.studio.Transcoder(ctx, token).run(info, ExportSettings(targetFps = 24.0, tenBit = false)) { p, _ -> if (p > 0.1f) token.cancelled = true }
        } catch (_: br.com.projetocamera.studio.ExportCancelled) { cancelled = true }
        assertTrue("a exportação de vídeo foi cancelada", cancelled)
        assertEquals("nenhum vídeo parcial", emptyList<String>(), leftovers("p5_cancela"))
        val ok = Transcoder(ctx).run(info, ExportSettings(targetFps = 24.0, tenBit = false)) { _, _ -> }
        created += ok.uri
        assertTrue("depois do cancelamento, uma nova exportação funciona", ok.frames > 0)
        // ---- photo
        val tif = File(ctx.cacheDir, "p5_cancela_foto.tif")
        java.io.RandomAccessFile(tif, "rw").use { raf ->
            raf.setLength(0)
            val tw = br.com.projetocamera.image.TiffWriter(raf.channel)
            val img = tw.image(4000, 3000, 3, 8, compression = 8, rowsPerStrip = 64)
            var y = 0
            while (y < 3000) { val rows = minOf(64, 3000 - y); img.writeStrip(ByteArray(4000 * 3 * rows) { (it % 251).toByte() }); y += rows }
            tw.finish(img.baseTags() + listOf(br.com.projetocamera.image.TagValue.shorts(br.com.projetocamera.image.TiffTag.PHOTOMETRIC, 2)))
        }
        val ex = br.com.projetocamera.photo.PhotoExporter(ctx)
        var photoCancelled = false
        try {
            ex.run(br.com.projetocamera.photo.DevelopJob(Uri.fromFile(tif), br.com.projetocamera.photo.DevelopSettings(outTiffLog = true, outJpegP3 = true, outDngCopy = false))) { p, _ -> if (p > 0.2f) ex.cancelled = true }
        } catch (_: br.com.projetocamera.photo.DevelopCancelled) { photoCancelled = true }
        assertTrue("a exportação de foto foi cancelada", photoCancelled)
        assertEquals("nenhuma foto parcial", emptyList<String>(), leftovers("p5_cancela_foto"))
        android.util.Log.i("ProjetoCameraTest", "cancelamento: vídeo e foto cancelados sem arquivos parciais; nova exportação de vídeo com ${ok.frames} quadros")
    }
}
