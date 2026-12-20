package br.com.projetocamera.gl

import android.opengl.GLES11Ext
import android.opengl.GLES30
import br.com.projetocamera.color.Lut3D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

object Gl {
    fun check(op: String) {
        val e = GLES30.glGetError()
        if (e != GLES30.GL_NO_ERROR) throw IllegalStateException("$op: glError 0x${Integer.toHexString(e)}")
    }

    fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            GLES30.glDeleteShader(s)
            throw IllegalStateException("shader compile failed: $log")
        }
        return s
    }

    fun program(vs: String, fs: String): Int {
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw IllegalStateException("link failed: ${GLES30.glGetProgramInfoLog(p)}")
        return p
    }

    fun floatBuffer(vararg v: Float): FloatBuffer =
        ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v); position(0) }

    fun createOesTexture(): Int {
        val t = IntArray(1)
        GLES30.glGenTextures(1, t, 0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    fun glExtensions(): String = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
}

/**
 * A 3D LUT on the GPU, sampled with texelFetch (tetrahedral interpolation in the shader), so no
 * filtering is needed and full float32 precision is kept. Falls back to RGBA16F if 32F fails.
 */
class LutTexture(lut: Lut3D) {
    val size = lut.size
    val id: Int
    var internalFormat: Int = GLES30.GL_RGBA32F
        private set

    init {
        val t = IntArray(1)
        GLES30.glGenTextures(1, t, 0)
        id = t[0]
        upload(lut)
    }

    fun upload(lut: Lut3D) {
        require(lut.size == size)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, id)
        for (p in listOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) {
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, p, GLES30.GL_NEAREST)
        }
        for (p in listOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_TEXTURE_WRAP_R)) {
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, p, GLES30.GL_CLAMP_TO_EDGE)
        }
        val rgba = lut.toRgba()
        val buf = ByteBuffer.allocateDirect(rgba.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(rgba); position(0) }
        GLES30.glGetError()
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA32F, size, size, size, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, buf)
        if (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            internalFormat = GLES30.GL_RGBA16F
            GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F, size, size, size, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, buf)
            Gl.check("glTexImage3D RGBA16F")
        }
    }

    fun release() { GLES30.glDeleteTextures(1, intArrayOf(id), 0) }
}
