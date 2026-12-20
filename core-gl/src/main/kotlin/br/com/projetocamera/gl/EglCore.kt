package br.com.projetocamera.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface

/**
 * Minimal EGL 1.4 + GLES 3 helper. [tenBit] asks for an RGBA 1010102 config (needed to feed a
 * HEVC Main10 encoder Surface with 10-bit precision); [recordable] sets EGL_RECORDABLE_ANDROID.
 */
class EglCore(sharedContext: EGLContext? = null, val tenBit: Boolean = false, recordable: Boolean = false) {
    val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    val config: EGLConfig
    val context: EGLContext
    /** True when the 10-bit config request was satisfied. */
    val isTenBit: Boolean

    init {
        check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize failed" }
        var cfg = if (tenBit) chooseConfig(10, 2, recordable) else null
        isTenBit = cfg != null
        if (cfg == null) cfg = chooseConfig(8, 8, recordable) ?: error("no EGL config")
        config = cfg
        val attrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, config, sharedContext ?: EGL14.EGL_NO_CONTEXT, attrs, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
    }

    private fun chooseConfig(rgbBits: Int, alphaBits: Int, recordable: Boolean): EGLConfig? {
        val list = mutableListOf(
            EGL14.EGL_RED_SIZE, rgbBits, EGL14.EGL_GREEN_SIZE, rgbBits, EGL14.EGL_BLUE_SIZE, rgbBits,
            EGL14.EGL_ALPHA_SIZE, alphaBits,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
        )
        if (recordable) { list += EGL_RECORDABLE_ANDROID; list += 1 }
        list += EGL14.EGL_NONE
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, list.toIntArray(), 0, configs, 0, 1, n, 0) || n[0] == 0) return null
        // eglChooseConfig sorts by bit depth; make sure we really got what we asked for
        val r = IntArray(1)
        EGL14.eglGetConfigAttrib(display, configs[0], EGL14.EGL_RED_SIZE, r, 0)
        return if (r[0] == rgbBits) configs[0] else null
    }

    fun createWindowSurface(surface: Surface): EGLSurface {
        val s = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(s != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        return s
    }

    fun createPbuffer(w: Int, h: Int): EGLSurface =
        EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0)

    fun makeCurrent(s: EGLSurface) {
        check(EGL14.eglMakeCurrent(display, s, s, context)) { "eglMakeCurrent failed" }
    }

    fun swap(s: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, s)

    fun setPresentationTime(s: EGLSurface, nanos: Long) {
        EGLExt.eglPresentationTimeANDROID(display, s, nanos)
    }

    fun surfaceSize(s: EGLSurface): Pair<Int, Int> {
        val w = IntArray(1); val h = IntArray(1)
        EGL14.eglQuerySurface(display, s, EGL14.EGL_WIDTH, w, 0)
        EGL14.eglQuerySurface(display, s, EGL14.EGL_HEIGHT, h, 0)
        return w[0] to h[0]
    }

    fun releaseSurface(s: EGLSurface) { EGL14.eglDestroySurface(display, s) }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }

    fun extensions(): String = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS) ?: ""

    companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
