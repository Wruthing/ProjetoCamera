package br.com.projetocamera.baselineprofile

import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import java.io.File

const val TARGET = "br.com.projetocamera"
private const val WAIT = 5_000L

/** The journeys the profile and the benchmarks share (P1.2): open, each tab, video, sliders, photo, gallery. */
object Journeys {
    /** Media permissions and notifications granted by the shell, so no system dialog interrupts a journey. */
    fun MacrobenchmarkScope.grant() {
        for (p in listOf("POST_NOTIFICATIONS", "READ_MEDIA_VIDEO", "READ_MEDIA_IMAGES")) device.executeShellCommand("pm grant $TARGET android.permission.$p")
    }

    /** First run shows the tutorial: skip it. */
    fun MacrobenchmarkScope.skipTutorial() {
        device.wait(Until.findObject(By.text("Pular")), 1_500)?.click()
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.tab(tag: String) {
        device.wait(Until.findObject(By.res(tag)), WAIT)?.click()
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.visitTabs() {
        for (t in listOf("aba_estudio", "aba_fotos", "aba_galeria", "aba_mais")) tab(t)
    }

    /** Drags every slider on screen a little (Compose sliders are exposed as SeekBar). */
    fun MacrobenchmarkScope.moveSliders() {
        device.wait(Until.hasObject(By.clazz("android.widget.SeekBar")), WAIT)
        device.findObjects(By.clazz("android.widget.SeekBar")).take(3).forEach { s ->
            runCatching { s.swipe(Direction.RIGHT, 0.3f, 1500); s.swipe(Direction.LEFT, 0.3f, 1500) }
        }
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.openShared(uri: Uri, mime: String) {
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).setPackage(TARGET)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        i.clipData = ClipData.newRawUri("", uri)
        startActivityAndWait(i)
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.openSyntheticVideo() {
        openShared(SyntheticMedia.video(), "video/mp4")
        Thread.sleep(1500)
        moveSliders()
    }

    fun MacrobenchmarkScope.openSyntheticPhoto() {
        openShared(SyntheticMedia.photo(), "image/jpeg")
        Thread.sleep(2000)
        moveSliders()
    }

    fun MacrobenchmarkScope.scrollGallery() {
        tab("aba_galeria")
        val grid = device.wait(Until.findObject(By.res("galeria_grade")), WAIT) ?: return
        grid.setGestureMargin(device.displayWidth / 5)
        repeat(2) { grid.fling(Direction.DOWN); grid.fling(Direction.UP) }
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.all() {
        visitTabs(); openSyntheticVideo(); openSyntheticPhoto(); scrollGallery()
    }
}

/** A synthetic photo and video created by the test APK in shared storage (once per run). */
object SyntheticMedia {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().context
    private var videoUri: Uri? = null
    private var photoUri: Uri? = null

    fun photo(): Uri = photoUri ?: run {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "perfil_sintetico_${System.nanoTime()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PerfilSintetico")
        }
        val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        val bmp = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888)
        val px = IntArray(4000)
        for (y in 0 until 3000) {
            for (x in 0 until 4000) px[x] = (0xff shl 24) or ((x * 255 / 4000) shl 16) or ((y * 255 / 3000) shl 8) or 0x60
            bmp.setPixels(px, 0, 4000, 0, y, 4000, 1)
        }
        ctx.contentResolver.openOutputStream(u)!!.use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        u.also { photoUri = it }
    }

    /** 2 s of 1280×720 H.264 grey ramp, encoded with byte-buffer input (no GL needed). */
    fun video(): Uri = videoUri ?: run {
        val f = File(ctx.cacheDir, "perfil_sintetico.mp4")
        val w = 1280; val h = 720; val fps = 30; val frames = 60
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); enc.start()
        val mux = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val info = MediaCodec.BufferInfo(); var track = -1; var k = 0; var inputDone = false
        while (true) {
            if (!inputDone) {
                val i = enc.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    if (k == frames) { enc.queueInputBuffer(i, 0, 0, k * 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                    else {
                        val img = enc.getInputImage(i)!!
                        val luma = 40 + k * 3
                        for ((p, plane) in img.planes.withIndex()) {
                            val bb = plane.buffer; val pw = if (p == 0) w else w / 2; val ph = if (p == 0) h else h / 2
                            for (y in 0 until ph) for (x in 0 until pw) bb.put(y * plane.rowStride + x * plane.pixelStride, (if (p == 0) luma else 128).toByte())
                        }
                        enc.queueInputBuffer(i, 0, w * h * 3 / 2, k * 1_000_000L / fps, 0); k++
                    }
                }
            }
            val o = enc.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(enc.outputFormat); mux.start() }
            else if (o >= 0) {
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && track >= 0) mux.writeSampleData(track, enc.getOutputBuffer(o)!!, info)
                enc.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        mux.stop(); mux.release(); enc.stop(); enc.release()
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "perfil_sintetico_${System.nanoTime()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/PerfilSintetico")
        }
        val u = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
        ctx.contentResolver.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        u.also { videoUri = it }
    }
}
