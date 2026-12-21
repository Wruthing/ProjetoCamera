package br.com.projetocamera.gl

import android.opengl.EGLSurface
import android.opengl.GLES30
import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.Lut3D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Photo editor proxy in GL (v4 P2.1, D23): the preview scene, already encoded as Samsung Log
 * (RGBA32F texture, NEAREST, drawn 1:1), goes through the same [LookShader] as the Studio with the
 * stacked 33³ LUT, offscreen, and comes back as ARGB pixels. Exposure changes are the shader's
 * uExposure, so a slider updates without waiting for the CPU. The CPU (LookApplier) remains the
 * source of truth for the export and for the fine preview after the slider is released.
 *
 * Every GL call runs on one private thread; [render] blocks the caller until the pixels are back.
 */
class OffscreenLook private constructor() {
    private val gl = Executors.newSingleThreadExecutor { r -> Thread(r, "gl-fotos") }
    private lateinit var egl: EglCore
    private lateinit var surface: EGLSurface
    private lateinit var pipeline: LookPipeline
    private var srcTex = 0
    private var fbo = 0
    private var fboTex = 0
    var width = 0; private set
    var height = 0; private set
    private var released = false

    private fun <T> onGl(f: () -> T): T = gl.submit(Callable { f() }).get()

    private fun init() = onGl {
        egl = EglCore()
        surface = egl.createPbuffer(1, 1)
        egl.makeCurrent(surface)
        pipeline = LookPipeline(LookShader.Source.TEXTURE_2D)
        val t = IntArray(2); GLES30.glGenTextures(2, t, 0); srcTex = t[0]; fboTex = t[1]
        val f = IntArray(1); GLES30.glGenFramebuffers(1, f, 0); fbo = f[0]
    }

    /** Replaces the proxy: [logRgb] = Samsung Log codes (0..1), 3 per pixel, row 0 = top. */
    fun setSource(logRgb: FloatArray, w: Int, h: Int) = onGl {
        val rgba = ByteBuffer.allocateDirect(w * h * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until w * h) { rgba.put(logRgb[i * 3]); rgba.put(logRgb[i * 3 + 1]); rgba.put(logRgb[i * 3 + 2]); rgba.put(1f) }
        rgba.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTex)
        for (p in listOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_NEAREST)
        for (p in listOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F, w, h, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, rgba)
        Gl.check("proxy RGBA32F")
        if (w != width || h != height) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTex)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboTex, 0)
            check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "FBO incompleto" }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            width = w; height = h
        }
    }

    fun setLuts(look: Lut3D, base: Lut3D) = onGl { pipeline.setLuts(look, base) }

    /**
     * Draws the proxy with [exposureEv] (relative to the proxy) and [intensity]; returns ARGB in
     * sRGB: the shader gives the display code at [gamma], converted like LookApplier.toSpace(SRGB).
     */
    fun render(exposureEv: Double, intensity: Double, gamma: Double): IntArray = onGl {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, width, height)
        val s = LookSettings(input = InputCurve.SAMSUNG_LOG, exposureEv = exposureEv, intensity = intensity)
        pipeline.draw(srcTex, pipeline.identity, s, width, height)
        val buf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        Gl.check("render proxy")
        val table = toSrgbTable(gamma)
        val out = IntArray(width * height)
        val bytes = ByteArray(width * height * 4); buf.position(0); buf.get(bytes)
        for (i in out.indices) {
            val r = bytes[i * 4].toInt() and 0xff
            val g = bytes[i * 4 + 1].toInt() and 0xff
            val bl = bytes[i * 4 + 2].toInt() and 0xff
            out[i] = (0xff shl 24) or (table[r] shl 16) or (table[g] shl 8) or table[bl]
        }
        out
    }

    fun release() {
        if (released) return
        released = true
        runCatching {
            onGl {
                pipeline.release()
                GLES30.glDeleteTextures(2, intArrayOf(srcTex, fboTex), 0)
                GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
                egl.releaseSurface(surface); egl.release()
            }
        }
        gl.shutdown()
    }

    companion object {
        /** null when the device has no usable GLES 3 offscreen path: the editor stays on the CPU. */
        fun create(): OffscreenLook? = runCatching { OffscreenLook().also { it.init() } }
            .onFailure { lastError = "${it.javaClass.simpleName}: ${it.message}" }.getOrNull()

        /** why [create] failed, for the Diagnostics and the tests */
        @Volatile var lastError: String? = null

        /** 8-bit display code at [gamma] -> 8-bit sRGB, same math as LookApplier.toSpace(SRGB). */
        fun toSrgbTable(gamma: Double): IntArray = IntArray(256) { c ->
            if (gamma == 2.2) c else (ColorMath.srgbOetf(ColorMath.bt1886(c / 255.0, gamma)) * 255.0 + 0.5).toInt().coerceIn(0, 255)
        }
    }
}
