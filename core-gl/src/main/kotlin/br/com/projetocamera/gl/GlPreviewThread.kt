package br.com.projetocamera.gl

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import br.com.projetocamera.color.Lut3D
import java.util.concurrent.CountDownLatch

/**
 * GL thread for live preview: a producer (the video decoder) renders into [inputSurface]
 * (a SurfaceTexture on an OES texture); each frame is drawn with the look into the display surface.
 * Every [analysisEvery] frames a small analysis frame is read back and sent to [onScopes].
 */
class GlPreviewThread(
    private val wantY2y: Boolean,
    private val onScopes: (ScopeData) -> Unit = {},
    private val onFps: (Float) -> Unit = {},
    private val onError: (Throwable) -> Unit = {},
) {
    private val thread = HandlerThread("GlPreview").apply { start() }
    private val handler = Handler(thread.looper)
    private lateinit var egl: EglCore
    private lateinit var dummy: EGLSurface
    private var window: EGLSurface? = null
    private var pipeline: LookPipeline? = null
    private var analysis: AnalysisTarget? = null
    private var oesTex = 0
    private lateinit var surfaceTexture: SurfaceTexture
    lateinit var inputSurface: Surface
        private set
    @Volatile var settings = LookSettings()
    @Volatile var rotationDeg = 0
    @Volatile var srcWidth = 1920
    @Volatile var srcHeight = 1080
    var analysisEvery = 6
    var usingY2y = false
        private set
    var glInfo: String = ""
        private set
    private val texMatrix = FloatArray(16)
    private var frames = 0
    private var fpsT0 = SystemClock.elapsedRealtime()
    private var fpsCount = 0

    init {
        val latch = CountDownLatch(1)
        handler.post {
            try {
                egl = EglCore()
                dummy = egl.createPbuffer(1, 1)
                egl.makeCurrent(dummy)
                val ext = Gl.glExtensions()
                usingY2y = wantY2y && ext.contains("GL_EXT_YUV_target")
                pipeline = try {
                    LookPipeline(if (usingY2y) LookShader.Source.OES_Y2Y else LookShader.Source.OES)
                } catch (t: Throwable) {
                    usingY2y = false
                    LookPipeline(LookShader.Source.OES)
                }
                analysis = AnalysisTarget(192, 108)
                glInfo = "${GLES30.glGetString(GLES30.GL_RENDERER)} | ${GLES30.glGetString(GLES30.GL_VERSION)} | Y2Y=${usingY2y}"
                oesTex = Gl.createOesTexture()
                surfaceTexture = SurfaceTexture(oesTex)
                surfaceTexture.setOnFrameAvailableListener({ drawFrame() }, handler)
                inputSurface = Surface(surfaceTexture)
            } catch (t: Throwable) {
                onError(t)
            } finally {
                latch.countDown()
            }
        }
        latch.await()
    }

    fun setDefaultBufferSize(w: Int, h: Int) = handler.post { surfaceTexture.setDefaultBufferSize(w, h) }

    fun setLuts(look: Lut3D, base: Lut3D) = handler.post { runCatching { pipeline?.setLuts(look, base) }.onFailure(onError) }

    fun setOutput(surface: Surface?) = handler.post {
        window?.let { egl.makeCurrent(dummy); egl.releaseSurface(it) }
        window = surface?.let { runCatching { egl.createWindowSurface(it) }.onFailure(onError).getOrNull() }
        redraw()
    }

    /**
     * Grabs the current frame as the SOURCE signal (no look) at [w]x[h], letterboxed, top row first.
     * Values are source codes 0..1 (RGB, after the Y'CbCr matrix). Used for the look thumbnails.
     * [cb] runs on the GL thread; it receives null if no frame was decoded yet.
     */
    fun captureSource(w: Int, h: Int, cb: (FloatArray?) -> Unit) = handler.post {
        val p = pipeline
        if (p == null || texMatrix.all { it == 0f }) { cb(null); return@post }
        try {
            egl.makeCurrent(window ?: dummy)
            val t = AnalysisTarget(w, h)
            val s = settings.copy(view = LookSettings.View.SOURCE, falseColor = false, zebra = false, peaking = false, split = 0f)
            val buf = t.capture {
                GLES30.glClearColor(0f, 0f, 0f, 1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                p.draw(oesTex, texMatrix, s, srcWidth, srcHeight, LookPipeline.fitMvp(srcWidth, srcHeight, w, h, rotationDeg))
            }
            val out = FloatArray(w * h * 3)
            for (y in 0 until h) for (x in 0 until w) {
                val i = ((h - 1 - y) * w + x) * 4
                val o = (y * w + x) * 3
                out[o] = (buf.get(i).toInt() and 0xff) / 255f
                out[o + 1] = (buf.get(i + 1).toInt() and 0xff) / 255f
                out[o + 2] = (buf.get(i + 2).toInt() and 0xff) / 255f
            }
            t.release()
            cb(out)
        } catch (e: Throwable) {
            onError(e); cb(null)
        }
    }

    /** Redraws the last frame (e.g. after a settings change while paused). */
    fun redraw() = handler.post { drawFrame(update = false) }

    val lutFormat: String get() = pipeline?.lutFormatName ?: "?"

    private fun drawFrame(update: Boolean = true) {
        val p = pipeline ?: return
        try {
            if (update) {
                egl.makeCurrent(window ?: dummy)
                surfaceTexture.updateTexImage()
                surfaceTexture.getTransformMatrix(texMatrix)
            }
            val w = window ?: return
            egl.makeCurrent(w)
            if (!update && texMatrix.all { it == 0f }) return
            val (vw, vh) = egl.surfaceSize(w)
            GLES30.glViewport(0, 0, vw, vh)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            val s = settings
            val stripe = ((SystemClock.uptimeMillis() / 40) % 12).toFloat()
            p.draw(oesTex, texMatrix, s, srcWidth, srcHeight, LookPipeline.fitMvp(srcWidth, srcHeight, vw, vh, rotationDeg), stripe)
            egl.swap(w)
            frames++
            if (frames % analysisEvery == 0) {
                val a = analysis!!
                val buf = a.capture { p.draw(oesTex, texMatrix, s.copy(view = LookSettings.View.ANALYSIS, falseColor = false, zebra = false, peaking = false), srcWidth, srcHeight) }
                onScopes(ScopeData.compute(buf, a.width, a.height))
            }
            fpsCount++
            val now = SystemClock.elapsedRealtime()
            if (now - fpsT0 >= 1000) { onFps(fpsCount * 1000f / (now - fpsT0)); fpsT0 = now; fpsCount = 0 }
        } catch (t: Throwable) {
            onError(t)
        }
    }

    fun release() {
        handler.post {
            runCatching {
                window?.let { egl.releaseSurface(it) }
                pipeline?.release(); analysis?.release()
                inputSurface.release(); surfaceTexture.release()
                egl.makeCurrent(dummy)
                egl.releaseSurface(dummy)
                EGL14.eglMakeCurrent(egl.display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                egl.release()
            }
            thread.quitSafely()
        }
    }
}
