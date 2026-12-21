package br.com.projetocamera.image

import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.Lut3D
import br.com.projetocamera.color.LutSpace
import br.com.projetocamera.color.Mat3
import br.com.projetocamera.color.StackStep
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * "Deixar em Log" for display-referred photos (JPEG/HEIC/PNG/WebP/TIFF SDR, v3 N3):
 * display code -> linear (sRGB transfer, primaries of the file) -> optional "recover highlights"
 * -> BT.2020 linear. This is a pseudo-Log: it organizes colours for the LUTs but cannot create
 * range the file already lost [consenso técnico]. DNG and Ultra HDR give real scene light.
 */
object SdrToLog {
    const val KNEE = 0.85
    const val MAX_STOPS = 1.5

    /**
     * Gain applied to the linear value of a pixel whose largest channel has display code [v]:
     * 1 below the knee, rising smoothly to 2^(1.5·strength) at code 1 (monotonic, hue preserving).
     */
    fun highlightGain(v: Double, strength: Double): Double {
        if (strength <= 0 || v <= KNEE) return 1.0
        val t = ((v - KNEE) / (1 - KNEE)).coerceIn(0.0, 1.0)
        return 2.0.pow(strength * MAX_STOPS * t * t)
    }

    fun matrixTo2020(p3: Boolean): Mat3 = if (p3) ColorMath.M2020_XYZ.inverse() * ColorMath.MP3_XYZ else ColorMath.M709_TO_2020

    /** 8-bit ARGB rows -> scene-linear BT.2020 strip. */
    fun fromArgb(px: IntArray, width: Int, rows: Int, y0: Int, p3: Boolean, ev: Double, recover: Double): SceneStrip {
        val m = matrixTo2020(p3).toList().flatten()
        val k = 2.0.pow(ev)
        val lut = FloatArray(256) { ColorMath.srgbEotf(it / 255.0).toFloat() }
        val gain = FloatArray(256) { (highlightGain(it / 255.0, recover) * k).toFloat() }
        val out = FloatArray(width * rows * 3)
        for (i in 0 until width * rows) {
            val c = px[i]
            val cr = (c shr 16) and 0xff; val cg = (c shr 8) and 0xff; val cb = c and 0xff
            val g = gain[maxOf(cr, cg, cb)]
            val r = lut[cr] * g; val gg = lut[cg] * g; val b = lut[cb] * g
            out[i * 3] = (m[0] * r + m[1] * gg + m[2] * b).toFloat()
            out[i * 3 + 1] = (m[3] * r + m[4] * gg + m[5] * b).toFloat()
            out[i * 3 + 2] = (m[6] * r + m[7] * gg + m[8] * b).toFloat()
        }
        return SceneStrip(y0, rows, width, out)
    }

    /** RGB TIFF samples (8 or 16 bit, sRGB encoded) -> scene-linear BT.2020 strip. */
    fun fromTiffRgb(samples: ShortArray, spp: Int, bits: Int, width: Int, rows: Int, y0: Int, ev: Double, recover: Double): SceneStrip {
        val px = IntArray(width * rows) { p ->
            fun c(k: Int): Int { val v = samples[p * spp + k].toInt() and 0xffff; return if (bits == 16) v shr 8 else v.coerceAtMost(255) }
            (0xff shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2)
        }
        return fromArgb(px, width, rows, y0, false, ev, recover)
    }

    /**
     * Ultra HDR: reconstructs the HDR rendition from the SDR linear value and the gain map
     * (ISO 21496-1 / Android Gainmap): hdr = (sdr + εsdr)·exp(ln(min)·(1−g') + ln(max)·g') − εhdr,
     * g' = g^(1/γ), full weight. [oficial: android.graphics.Gainmap; uso pela câmera da Samsung: hipótese]
     */
    fun applyGain(sdrLinear: Float, g: Float, ratioMin: Float, ratioMax: Float, gamma: Float, epsSdr: Float, epsHdr: Float): Float {
        val gp = g.coerceIn(0f, 1f).toDouble().pow(1.0 / gamma.coerceAtLeast(1e-3f))
        val logBoost = ln(ratioMin.toDouble().coerceAtLeast(1e-6)) * (1 - gp) + ln(ratioMax.toDouble().coerceAtLeast(1e-6)) * gp
        return ((sdrLinear + epsSdr) * exp(logBoost) - epsHdr).toFloat().coerceAtLeast(0f)
    }
}

/** What turns scene-linear strips into the output picture. */
interface PhotoRenderer {
    fun argb(s: SceneStrip, space: OutputSpace): IntArray
    fun rgb16(s: SceneStrip, space: OutputSpace): ByteArray
    /** SDR linear luminance (BT.709) of one pixel, for the Ultra HDR gain map */
    fun sdrLuminance(r: Float, g: Float, b: Float): Double
}

/**
 * "Direto" mode: no Log. The picture stays in its display encoding (sRGB) and only the
 * Rec.709 → Rec.709 LUTs of the stack are applied, each with its intensity. Technical (log) LUTs
 * are skipped (the UI says so).
 */
class DirectApplier(steps: List<StackStep>, n: Int = 33) {
    private val creative = steps.filter { it.space == LutSpace.REC709 && it.intensity > 0 }
    private val lut: Lut3D? = if (creative.isEmpty()) null else Lut3D.generate(n) { r, g, b, o ->
        o[0] = r; o[1] = g; o[2] = b
        val z = DoubleArray(3)
        for (s in creative) {
            s.cube.apply(o[0], o[1], o[2], z)
            val k = s.intensity.coerceIn(0.0, 1.0)
            for (c in 0..2) o[c] = (o[c] + k * (z[c].coerceIn(0.0, 1.0) - o[c])).coerceIn(0.0, 1.0)
        }
    }
    private val from2020 = ColorMath.M2020_TO_709
    private val toP3: Mat3 = ColorMath.MP3_XYZ.inverse() * ColorMath.M709_XYZ

    /** sRGB-encoded BT.709 code of one scene pixel, with the creative LUTs applied. */
    fun code(r: Float, g: Float, b: Float, out: DoubleArray) {
        out[0] = r.toDouble(); out[1] = g.toDouble(); out[2] = b.toDouble()
        from2020.applyInPlace(out)
        for (c in 0..2) out[c] = ColorMath.srgbOetf(out[c].coerceIn(0.0, 1.0))
        lut?.let { val t = DoubleArray(3); it.apply(out[0], out[1], out[2], t); for (c in 0..2) out[c] = t[c] }
    }

    fun toSpace(v: DoubleArray, space: OutputSpace) {
        if (space == OutputSpace.SRGB) return
        for (c in 0..2) v[c] = ColorMath.srgbEotf(v[c])
        when (space) {
            OutputSpace.DISPLAY_P3 -> { toP3.applyInPlace(v); for (c in 0..2) v[c] = ColorMath.srgbOetf(v[c].coerceIn(0.0, 1.0)) }
            OutputSpace.REC2020 -> { ColorMath.M709_TO_2020.applyInPlace(v); for (c in 0..2) v[c] = ColorMath.bt1886Inv(v[c].coerceIn(0.0, 1.0), 2.4) }
            OutputSpace.SRGB -> Unit
        }
    }

    fun argb(s: SceneStrip, space: OutputSpace): IntArray {
        val v = DoubleArray(3)
        return IntArray(s.rows * s.width) { p ->
            code(s.rgb[p * 3], s.rgb[p * 3 + 1], s.rgb[p * 3 + 2], v); toSpace(v, space)
            (0xff shl 24) or (q(v[0]) shl 16) or (q(v[1]) shl 8) or q(v[2])
        }
    }

    fun rgb16(s: SceneStrip, space: OutputSpace): ByteArray {
        val bb = ByteBuffer.allocate(s.rgb.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        val v = DoubleArray(3)
        for (p in 0 until s.rows * s.width) {
            code(s.rgb[p * 3], s.rgb[p * 3 + 1], s.rgb[p * 3 + 2], v); toSpace(v, space)
            for (c in 0..2) bb.putShort((v[c].coerceIn(0.0, 1.0) * 65535 + 0.5).toInt().toShort())
        }
        return bb.array()
    }

    private fun q(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()

    fun renderer() = object : PhotoRenderer {
        override fun argb(s: SceneStrip, space: OutputSpace) = this@DirectApplier.argb(s, space)
        override fun rgb16(s: SceneStrip, space: OutputSpace) = this@DirectApplier.rgb16(s, space)
        override fun sdrLuminance(r: Float, g: Float, b: Float): Double {
            val v = DoubleArray(3); code(r, g, b, v)
            return 0.2126 * ColorMath.srgbEotf(v[0]) + 0.7152 * ColorMath.srgbEotf(v[1]) + 0.0722 * ColorMath.srgbEotf(v[2])
        }
    }
}

/** EXIF/TIFF orientation for a clockwise [rotation] followed by an optional horizontal mirror of the displayed picture. */
fun orientationCode(rotation: Int, mirror: Boolean): Int {
    val r = ((rotation % 360) + 360) % 360
    return if (!mirror) when (r) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 } else when (r) { 90 -> 5; 180 -> 4; 270 -> 7; else -> 2 }
}

/**
 * Decoded gain map of an Ultra HDR file (values 0..1), covering the whole picture, with the
 * metadata of android.graphics.Gainmap (one value per channel; a 1-channel map uses index 0).
 */
class GainmapData(
    val width: Int, val height: Int, val channels: Int, val values: FloatArray,
    val ratioMin: FloatArray, val ratioMax: FloatArray, val gamma: FloatArray, val epsSdr: FloatArray, val epsHdr: FloatArray,
) {
    /** Bilinear sample at normalized (u, v) of the picture. */
    fun sample(u: Float, v: Float, c: Int): Float {
        val ch = if (channels == 1) 0 else c
        val x = (u * width - 0.5f).coerceIn(0f, (width - 1).toFloat()); val y = (v * height - 0.5f).coerceIn(0f, (height - 1).toFloat())
        val x0 = x.toInt(); val y0 = y.toInt(); val x1 = minOf(x0 + 1, width - 1); val y1 = minOf(y0 + 1, height - 1)
        val fx = x - x0; val fy = y - y0
        fun at(xx: Int, yy: Int) = values[(yy * width + xx) * channels + ch]
        val top = at(x0, y0) + fx * (at(x1, y0) - at(x0, y0)); val bot = at(x0, y1) + fx * (at(x1, y1) - at(x0, y1))
        return top + fy * (bot - top)
    }

    fun hdr(sdrLinear: Float, u: Float, v: Float, c: Int): Float {
        val k = if (ratioMin.size == 1) 0 else c
        return SdrToLog.applyGain(sdrLinear, sample(u, v, c), ratioMin[k], ratioMax[k], gamma[k], epsSdr[k], epsHdr[k])
    }
}

/**
 * Ultra HDR band -> scene-linear BT.2020: the SDR base (8-bit, sRGB transfer, primaries of the
 * file) is linearized and lifted by the gain map, so SDR diffuse white stays at 1.0 and the
 * highlights the camera kept go above it (real range, not a guess). [oficial: Gainmap; medido no CI com mapa sintético]
 */
fun fromArgbHdr(px: IntArray, width: Int, rows: Int, y0: Int, imageW: Int, imageH: Int, p3: Boolean, ev: Double, gm: GainmapData, x0: Int = 0): SceneStrip {
    val m = SdrToLog.matrixTo2020(p3).toList().flatten()
    val k = 2.0.pow(ev).toFloat()
    val lut = FloatArray(256) { ColorMath.srgbEotf(it / 255.0).toFloat() }
    val out = FloatArray(width * rows * 3)
    for (r in 0 until rows) {
        val v = (y0 + r + 0.5f) / imageH
        for (x in 0 until width) {
            val i = r * width + x
            val c = px[i]; val u = (x0 + x + 0.5f) / imageW
            val rr = gm.hdr(lut[(c shr 16) and 0xff], u, v, 0) * k
            val gg = gm.hdr(lut[(c shr 8) and 0xff], u, v, 1) * k
            val bb = gm.hdr(lut[c and 0xff], u, v, 2) * k
            out[i * 3] = (m[0] * rr + m[1] * gg + m[2] * bb).toFloat()
            out[i * 3 + 1] = (m[3] * rr + m[4] * gg + m[5] * bb).toFloat()
            out[i * 3 + 2] = (m[6] * rr + m[7] * gg + m[8] * bb).toFloat()
        }
    }
    return SceneStrip(y0, rows, width, out)
}
