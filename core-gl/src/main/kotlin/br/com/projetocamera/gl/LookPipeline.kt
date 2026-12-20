package br.com.projetocamera.gl

import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.Lut3D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/** Everything the shader needs per frame. Immutable; swap the whole object to change settings. */
data class LookSettings(
    val input: InputCurve = InputCurve.SAMSUNG_LOG,
    val exposureEv: Double = 0.0,
    val intensity: Double = 1.0,
    val view: View = View.LOOK,
    val falseColor: Boolean = false,
    val zebra: Boolean = false,
    /** Zebra threshold in SOURCE code (0..1), e.g. 0.95 = "95%" on the recorded curve. */
    val zebraLevel: Double = 0.95,
    val peaking: Boolean = false,
    val peakThreshold: Double = 0.06,
    /** Y2Y only: full-range Y'CbCr (otherwise limited/video range). */
    val fullRangeYuv: Boolean = false,
    /** Y2Y only: Y'CbCr matrix; BT.2020 for Log/HLG sources, BT.709 for SDR sources. */
    val bt2020Matrix: Boolean = true,
    /** Before/after: 0 = off; otherwise the screen fraction (from the left) that shows the source. */
    val split: Float = 0f,
) {
    enum class View(val id: Int) { LOOK(0), SOURCE(1), BASE(2), ANALYSIS(3) }
}

/**
 * GL renderer for the look. Must be created and used on a thread with a current GLES 3 context.
 * The look LUT and the Base 0 LUT (for intensity) must have the same size.
 */
class LookPipeline(val source: LookShader.Source) {
    private val program = Gl.program(LookShader.VERTEX, LookShader.fragment(source))
    private val aPos = GLES30.glGetAttribLocation(program, "aPos")
    private val aTex = GLES30.glGetAttribLocation(program, "aTex")
    private val loc = HashMap<String, Int>()
    private val quad = Gl.floatBuffer(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)
    private var lut: LutTexture? = null
    private var base: LutTexture? = null
    val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private fun u(name: String) = loc.getOrPut(name) { GLES30.glGetUniformLocation(program, name) }

    /** Uploads (or replaces) the LUTs. Cheap for 33³; call from the GL thread. */
    fun setLuts(look: Lut3D, base0: Lut3D) {
        require(look.size == base0.size) { "LUT sizes differ" }
        if (lut?.size != look.size) { lut?.release(); base?.release(); lut = LutTexture(look); base = LutTexture(base0) }
        else { lut!!.upload(look); base!!.upload(base0) }
    }

    val lutFormatName: String get() = if (lut?.internalFormat == GLES30.GL_RGBA16F) "RGBA16F" else "RGBA32F"

    /**
     * Draws the source texture into the current framebuffer/viewport.
     * [texMatrix] comes from SurfaceTexture.getTransformMatrix (or identity), [mvp] positions the quad.
     */
    private val viewport = IntArray(4)

    fun draw(textureId: Int, texMatrix: FloatArray, s: LookSettings, srcWidth: Int, srcHeight: Int, mvp: FloatArray = identity, stripePhase: Float = 0f) {
        val l = lut ?: return
        val b = base ?: return
        GLES30.glUseProgram(program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(if (source == LookShader.Source.TEXTURE_2D) GLES30.GL_TEXTURE_2D else GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES30.glUniform1i(u("uTex"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, l.id)
        GLES30.glUniform1i(u("uLut"), 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, b.id)
        GLES30.glUniform1i(u("uBase"), 2)
        GLES30.glUniform1i(u("uLutSize"), l.size)
        GLES30.glUniform1f(u("uIntensity"), s.intensity.toFloat())
        GLES30.glUniform1i(u("uInput"), s.input.id)
        GLES30.glUniform1f(u("uExposure"), 2.0.pow(s.exposureEv).toFloat())
        GLES30.glUniform1f(u("uHlgRef"), ColorMath.HLG_REF_WHITE_E.toFloat())
        GLES30.glUniform1i(u("uView"), s.view.id)
        GLES30.glUniform1i(u("uFalseColor"), if (s.falseColor) 1 else 0)
        GLES30.glUniform1i(u("uZebra"), if (s.zebra) 1 else 0)
        GLES30.glUniform1f(u("uZebraLevel"), s.zebraLevel.toFloat())
        GLES30.glUniform1f(u("uStripe"), stripePhase)
        GLES30.glUniform1i(u("uPeaking"), if (s.peaking) 1 else 0)
        GLES30.glUniform1f(u("uPeakThreshold"), s.peakThreshold.toFloat())
        GLES30.glUniform2f(u("uTexel"), 1f / srcWidth.coerceAtLeast(1), 1f / srcHeight.coerceAtLeast(1))
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, viewport, 0)
        GLES30.glUniform1f(u("uSplit"), s.split)
        GLES30.glUniform1f(u("uViewW"), viewport[2].toFloat())
        val (m, off) = YuvMatrices.forSettings(s)
        GLES30.glUniformMatrix3fv(u("uYuv2Rgb"), 1, false, m, 0)
        GLES30.glUniform3f(u("uYuvOffset"), off[0], off[1], off[2])
        GLES30.glUniform1f(u("uYuvScale"), YuvMatrices.P010_SCALE)
        GLES30.glUniformMatrix4fv(u("uTexMatrix"), 1, false, texMatrix, 0)
        GLES30.glUniformMatrix4fv(u("uMvp"), 1, false, mvp, 0)
        quad.position(0)
        GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 16, quad)
        GLES30.glEnableVertexAttribArray(aPos)
        quad.position(2)
        GLES30.glVertexAttribPointer(aTex, 2, GLES30.GL_FLOAT, false, 16, quad)
        GLES30.glEnableVertexAttribArray(aTex)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(aPos)
        GLES30.glDisableVertexAttribArray(aTex)
    }

    fun release() {
        lut?.release(); base?.release()
        GLES30.glDeleteProgram(program)
    }

    companion object {
        /** Fits a w×h source into a viewport keeping aspect ratio (letterbox). */
        fun fitMvp(srcW: Int, srcH: Int, viewW: Int, viewH: Int, rotationDeg: Int = 0): FloatArray {
            val m = FloatArray(16); Matrix.setIdentityM(m, 0)
            val rotated = rotationDeg % 180 != 0
            val sw = if (rotated) srcH else srcW
            val sh = if (rotated) srcW else srcH
            val srcAr = sw.toFloat() / sh; val viewAr = viewW.toFloat() / viewH
            if (srcAr > viewAr) Matrix.scaleM(m, 0, 1f, viewAr / srcAr, 1f) else Matrix.scaleM(m, 0, srcAr / viewAr, 1f, 1f)
            if (rotationDeg != 0) Matrix.rotateM(m, 0, -rotationDeg.toFloat(), 0f, 0f, 1f)
            return m
        }
    }
}

/** Y'CbCr -> R'G'B' matrices for the Y2Y path (column-major for GLSL). */
object YuvMatrices {
    /** P010 stores 10-bit codes in the top bits of 16; UNORM16 sampling gives code*64/65535. [hipótese: driver] */
    const val P010_SCALE: Float = 65535f / 65472f

    fun forSettings(s: LookSettings): Pair<FloatArray, FloatArray> {
        val (kr, kb) = if (s.bt2020Matrix) 0.2627 to 0.0593 else 0.2126 to 0.0722
        val kg = 1 - kr - kb
        val sy: Double; val sc: Double; val offY: Double
        if (s.fullRangeYuv) { sy = 1.0; sc = 1.0; offY = 0.0 } else { sy = 1023.0 / 876.0; sc = 1023.0 / 896.0; offY = 64.0 / 1023.0 }
        val offC = 512.0 / 1023.0
        val crR = 2 * (1 - kr) * sc
        val cbB = 2 * (1 - kb) * sc
        val cbG = -2 * (1 - kb) * kb / kg * sc
        val crG = -2 * (1 - kr) * kr / kg * sc
        // columns: Y, Cb, Cr
        val m = floatArrayOf(
            sy.toFloat(), sy.toFloat(), sy.toFloat(),
            0f, cbG.toFloat(), cbB.toFloat(),
            crR.toFloat(), crG.toFloat(), 0f,
        )
        return m to floatArrayOf(offY.toFloat(), offC.toFloat(), offC.toFloat())
    }
}

/** Offscreen RGBA8 target used to read back a small analysis frame for scopes. */
class AnalysisTarget(val width: Int, val height: Int) {
    private val fbo = IntArray(1)
    private val tex = IntArray(1)
    val buffer: ByteBuffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())

    init {
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /** Renders [drawCall] into the target and reads it back into [buffer]. */
    fun capture(drawCall: () -> Unit): ByteBuffer {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glViewport(0, 0, width, height)
        drawCall()
        buffer.position(0)
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return buffer
    }

    fun release() {
        GLES30.glDeleteFramebuffers(1, fbo, 0)
        GLES30.glDeleteTextures(1, tex, 0)
    }
}
