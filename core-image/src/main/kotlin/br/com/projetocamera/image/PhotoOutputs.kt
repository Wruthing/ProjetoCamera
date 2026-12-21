package br.com.projetocamera.image

import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.Lut3D
import br.com.projetocamera.color.Mat3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * "Foto Log": scene-linear BT.2020 encoded with the app's Samsung Log curve (the inverse of
 * InputCurve.SAMSUNG_LOG: 18% grey -> code 540/1023, 1.0 at 12.0 linear). An imitation faithful
 * to the published curve, not Samsung's internal ISP Log (D16).
 */
object PhotoLog {
    const val DESCRIPTION = "ProjetoCamera Foto Log: Samsung Log (curva publicada, imitacao), primarias BT.2020, branco D65, cena linear 18% = codigo 540/1023"

    fun code(v: Float): Float = ColorMath.samsungLogEncode(v.toDouble().coerceAtLeast(0.0)).toFloat()

    /** 16-bit little-endian RGB samples of a strip. */
    fun encode16(s: SceneStrip): ByteArray {
        val bb = ByteBuffer.allocate(s.rgb.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in s.rgb) bb.putShort((code(v).coerceIn(0f, 1f) * 65535f + 0.5f).toInt().toShort())
        return bb.array()
    }

    /** ARGB_8888 "flat" Log (for a JPEG anyone can grade). */
    fun encode8(s: SceneStrip): IntArray = IntArray(s.rows * s.width) { p ->
        val r = q8(code(s.rgb[p * 3])); val g = q8(code(s.rgb[p * 3 + 1])); val b = q8(code(s.rgb[p * 3 + 2]))
        (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun q8(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
}

/** Output colour spaces for developed photos. */
enum class OutputSpace(val label: String) {
    SRGB("sRGB IEC61966-2.1"), DISPLAY_P3("Display P3"), REC2020("ITU-R BT.2020 (gama 2,4)");
}

/**
 * Look on the CPU with the same math as the shader: scene -> Samsung Log -> composed LUT
 * (tetrahedral) mixed with Base 0 by [intensity] -> display code (BT.709, gamma [gamma]).
 * Then converted to the requested output space.
 */
class LookApplier(private val look: Lut3D, private val base: Lut3D, private val intensity: Double, private val gamma: Double) {
    private val toP3: Mat3 = ColorMath.MP3_XYZ.inverse() * ColorMath.M709_XYZ
    private val to2020: Mat3 = ColorMath.M709_TO_2020

    /** Display code (709, [gamma]) for one scene-linear 2020 pixel. */
    fun display(r: Float, g: Float, b: Float, out: DoubleArray, tmp: DoubleArray) {
        val x = PhotoLog.code(r).toDouble(); val y = PhotoLog.code(g).toDouble(); val z = PhotoLog.code(b).toDouble()
        look.apply(x, y, z, out)
        if (intensity < 1.0) {
            base.apply(x, y, z, tmp)
            for (c in 0..2) out[c] = tmp[c] + intensity * (out[c] - tmp[c])
        }
        for (c in 0..2) out[c] = out[c].coerceIn(0.0, 1.0)
    }

    /** Converts a display code (709, [gamma]) to [space] (non-linear, 0..1) in place. */
    fun toSpace(v: DoubleArray, space: OutputSpace) {
        if (space == OutputSpace.SRGB && gamma == 2.2) return
        for (c in 0..2) v[c] = ColorMath.bt1886(v[c], gamma)
        when (space) {
            OutputSpace.SRGB -> for (c in 0..2) v[c] = ColorMath.srgbOetf(v[c])
            OutputSpace.DISPLAY_P3 -> { toP3.applyInPlace(v); for (c in 0..2) v[c] = ColorMath.srgbOetf(v[c].coerceIn(0.0, 1.0)) }
            OutputSpace.REC2020 -> { to2020.applyInPlace(v); for (c in 0..2) v[c] = ColorMath.bt1886Inv(v[c].coerceIn(0.0, 1.0), 2.4) }
        }
    }

    fun argb(s: SceneStrip, space: OutputSpace): IntArray {
        val out = IntArray(s.rows * s.width)
        val v = DoubleArray(3); val t = DoubleArray(3)
        for (p in out.indices) {
            display(s.rgb[p * 3], s.rgb[p * 3 + 1], s.rgb[p * 3 + 2], v, t)
            toSpace(v, space)
            out[p] = (0xff shl 24) or (q8(v[0]) shl 16) or (q8(v[1]) shl 8) or q8(v[2])
        }
        return out
    }

    fun rgb16(s: SceneStrip, space: OutputSpace): ByteArray {
        val bb = ByteBuffer.allocate(s.rgb.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        val v = DoubleArray(3); val t = DoubleArray(3)
        for (p in 0 until s.rows * s.width) {
            display(s.rgb[p * 3], s.rgb[p * 3 + 1], s.rgb[p * 3 + 2], v, t)
            toSpace(v, space)
            for (c in 0..2) bb.putShort((v[c].coerceIn(0.0, 1.0) * 65535 + 0.5).toInt().toShort())
        }
        return bb.array()
    }

    private fun q8(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()

    fun renderer() = object : PhotoRenderer {
        override fun argb(s: SceneStrip, space: OutputSpace) = this@LookApplier.argb(s, space)
        override fun rgb16(s: SceneStrip, space: OutputSpace) = this@LookApplier.rgb16(s, space)
        override fun sdrLuminance(r: Float, g: Float, b: Float): Double {
            val v = DoubleArray(3); val t = DoubleArray(3)
            display(r, g, b, v, t)
            return 0.2126 * ColorMath.bt1886(v[0], gamma) + 0.7152 * ColorMath.bt1886(v[1], gamma) + 0.0722 * ColorMath.bt1886(v[2], gamma)
        }
    }
}

/** Display-referred inputs (JPEG/HEIC/our Log TIFF) -> scene-linear BT.2020 strips. */
object DisplayInput {
    /** sRGB or Display P3 8-bit pixels (sRGB transfer) -> scene linear 2020 (diffuse white = 1). */
    fun fromArgb(px: IntArray, width: Int, rows: Int, y0: Int, p3: Boolean, ev: Double = 0.0): SceneStrip {
        val m = (if (p3) ColorMath.M2020_XYZ.inverse() * ColorMath.MP3_XYZ else ColorMath.M709_TO_2020).toList().flatten()
        val k = Math.pow(2.0, ev)
        val lut = FloatArray(256) { ColorMath.srgbEotf(it / 255.0).toFloat() }
        val out = FloatArray(width * rows * 3)
        for (i in 0 until width * rows) {
            val c = px[i]
            val r = lut[(c shr 16) and 0xff]; val g = lut[(c shr 8) and 0xff]; val b = lut[c and 0xff]
            out[i * 3] = ((m[0] * r + m[1] * g + m[2] * b) * k).toFloat()
            out[i * 3 + 1] = ((m[3] * r + m[4] * g + m[5] * b) * k).toFloat()
            out[i * 3 + 2] = ((m[6] * r + m[7] * g + m[8] * b) * k).toFloat()
        }
        return SceneStrip(y0, rows, width, out)
    }

    /** Our Foto Log TIFF (16-bit Samsung Log codes) -> scene linear. */
    fun fromLog16(samples: ShortArray, width: Int, rows: Int, y0: Int, ev: Double = 0.0): SceneStrip {
        val k = Math.pow(2.0, ev)
        val lut = FloatArray(65536) { (ColorMath.samsungLogDecode(it / 65535.0) * k).toFloat() }
        val out = FloatArray(width * rows * 3) { lut[samples[it].toInt() and 0xffff] }
        return SceneStrip(y0, rows, width, out)
    }
}

/** Writes 16-bit RGB TIFFs strip by strip (Deflate + horizontal predictor). */
class Tiff16Writer(ch: FileChannel, val width: Int, val height: Int, private val description: String, private val orientation: Int = 1, rowsPerStrip: Int = 64) {
    private val w = TiffWriter(ch)
    private val img = w.image(width, height, 3, 16, compression = 8, rowsPerStrip = rowsPerStrip, predictor = 2)
    private val rps = rowsPerStrip
    private var pending = ByteArray(0)
    private var pendingRows = 0

    /** Accepts strips of any height; re-chunks them into TIFF strips of [rowsPerStrip]. */
    fun write(rows: Int, data: ByteArray) {
        var buf = if (pendingRows == 0) data else pending + data
        var have = pendingRows + rows
        val rowBytes = width * 6
        while (have >= rps) {
            img.writeStrip(buf.copyOfRange(0, rps * rowBytes))
            buf = buf.copyOfRange(rps * rowBytes, buf.size); have -= rps
        }
        pending = buf; pendingRows = have
    }

    /**
     * Ends the file. [thumb] (8-bit RGB, ≤ 1024 px) goes into a SubIFD marked as reduced
     * resolution (NewSubFileType 1), so viewers that cannot decode 16-bit TIFF still get a preview.
     */
    fun finish(extra: List<TagValue> = emptyList(), thumb: Thumb? = null) {
        if (pendingRows > 0) img.writeStrip(pending)
        img.close()
        val sub = thumb?.let { t ->
            val ti = w.image(t.width, t.height, 3, 8, compression = 8, rowsPerStrip = t.height)
            val b = ByteArray(t.width * t.height * 3)
            for (i in 0 until t.width * t.height) { val c = t.argb[i]; b[i * 3] = (c shr 16).toByte(); b[i * 3 + 1] = (c shr 8).toByte(); b[i * 3 + 2] = c.toByte() }
            ti.writeStrip(b); ti.close()
            ti.baseTags() + listOf(TagValue.longs(TiffTag.NEW_SUBFILE_TYPE, 1), TagValue.shorts(TiffTag.PHOTOMETRIC, 2))
        }
        w.finish(img.baseTags() + listOf(
            TagValue.shorts(TiffTag.PHOTOMETRIC, 2),
            TagValue.ascii(TiffTag.IMAGE_DESCRIPTION, description),
            TagValue.ascii(TiffTag.SOFTWARE, "ProjetoCamera"),
            TagValue.shorts(TiffTag.ORIENTATION, orientation),
            TagValue.rationals(TiffTag.X_RESOLUTION, 300.0), TagValue.rationals(TiffTag.Y_RESOLUTION, 300.0),
            TagValue.shorts(TiffTag.RESOLUTION_UNIT, 2),
        ) + extra, sub)
    }

    class Thumb(val width: Int, val height: Int, val argb: IntArray)
}

/** Collects a small ARGB preview from strips (nearest neighbour), e.g. for TIFF thumbnails. */
class ThumbCollector(srcW: Int, srcH: Int, maxSide: Int = 1024) {
    private val k = maxOf(1, (maxOf(srcW, srcH) + maxSide - 1) / maxSide)
    val width = srcW / k
    val height = srcH / k
    val argb = IntArray(width * height)

    /** [px]: ARGB of a strip starting at source row [y0], [rows] rows of [srcWidth]. */
    fun add(y0: Int, rows: Int, srcWidth: Int, px: IntArray) {
        for (r in 0 until rows) {
            val y = y0 + r
            if (y % k != 0 || y / k >= height) continue
            for (x in 0 until width) argb[(y / k) * width + x] = px[r * srcWidth + x * k]
        }
    }

    fun thumb() = Tiff16Writer.Thumb(width, height, argb)
}
