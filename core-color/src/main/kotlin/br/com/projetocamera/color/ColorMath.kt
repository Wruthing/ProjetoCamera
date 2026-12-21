package br.com.projetocamera.color

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Port of `referencia/codigo/colorlib.py` (source of truth). Everything is float64 (Double),
 * per pixel, so it can run on the CPU to build LUTs and be mirrored in GLSL.
 *
 * Sources of the formulas are listed in colorlib.py: Samsung Log White Paper (2025),
 * Apple Log (colour-science), ITU-R BT.2020/BT.709/BT.2100, Oklab (Ottosson 2020), ACES RGC.
 */
object ColorMath {

    // ------------------------------------------------------------------ Samsung Log
    const val SL_XT = 0.01
    const val SL_X0 = -0.05
    const val SL_YT = 0.206561909
    const val SL_A1 = 0.258984868
    const val SL_B1 = 0.0003645
    const val SL_G1 = 0.720504856
    const val SL_A2 = -0.20942
    const val SL_B2 = 0.016904
    const val SL_G2 = -0.24597

    fun samsungLogEncode(x: Double): Double = when {
        x >= SL_XT -> SL_A1 * log10(max(x + SL_B1, 1e-12)) + SL_G1
        x >= SL_X0 -> SL_A2 * log10(max(SL_B2 - x, 1e-12)) + SL_G2
        else -> 0.0
    }

    fun samsungLogDecode(y: Double): Double = when {
        y >= SL_YT -> 10.0.pow((y - SL_G1) / SL_A1) - SL_B1
        y >= 0.0 -> SL_B2 - 10.0.pow((y - SL_G2) / SL_A2)
        else -> SL_X0
    }

    // ------------------------------------------------------------------ Apple Log
    const val AL_R0 = -0.05641088
    const val AL_RT = 0.01
    const val AL_C = 47.28711236
    const val AL_BE = 0.00964052
    const val AL_GA = 0.08550479
    const val AL_DE = 0.69336945
    val AL_PT = AL_C * (AL_RT - AL_R0) * (AL_RT - AL_R0)

    fun appleLogEncode(r: Double): Double = when {
        r < AL_R0 -> 0.0
        r < AL_RT -> AL_C * (r - AL_R0) * (r - AL_R0)
        else -> AL_GA * log2(max(r + AL_BE, 1e-12)) + AL_DE
    }

    fun appleLogDecode(p: Double): Double = when {
        p < 0 -> AL_R0
        p < AL_PT -> sqrt(max(p, 0.0) / AL_C) + AL_R0
        else -> 2.0.pow((p - AL_DE) / AL_GA) - AL_BE
    }

    // ------------------------------------------------------------------ HLG (ITU-R BT.2100)
    private const val HLG_A = 0.17883277
    private const val HLG_B = 0.28466892 // 1 - 4a
    private const val HLG_C = 0.55991073 // 0.5 - a ln(4a)

    /** HLG signal (0..1) -> scene linear E (0..1), inverse OETF, no OOTF. [oficial: BT.2100] */
    fun hlgInverseOetf(v: Double): Double {
        val x = v.coerceIn(0.0, 1.0)
        return if (x <= 0.5) x * x / 3.0 else (exp((x - HLG_C) / HLG_A) + HLG_B) / 12.0
    }

    // ---- PQ (SMPTE ST 2084), added for HDR10 inputs (v3) ----
    private const val PQ_M1 = 2610.0 / 16384
    private const val PQ_M2 = 2523.0 / 4096 * 128
    private const val PQ_C1 = 3424.0 / 4096
    private const val PQ_C2 = 2413.0 / 4096 * 32
    private const val PQ_C3 = 2392.0 / 4096 * 32

    /** PQ code -> absolute luminance in cd/m² (0..10000). [oficial: SMPTE ST 2084] */
    fun pqEotf(v: Double): Double {
        val p = v.coerceIn(0.0, 1.0).pow(1 / PQ_M2)
        return 10000.0 * (max(p - PQ_C1, 0.0) / (PQ_C2 - PQ_C3 * p)).pow(1 / PQ_M1)
    }

    /** cd/m² -> PQ code. */
    fun pqInvEotf(nits: Double): Double {
        val y = (nits / 10000.0).coerceIn(0.0, 1.0).pow(PQ_M1)
        return ((PQ_C1 + PQ_C2 * y) / (1 + PQ_C3 * y)).pow(PQ_M2)
    }

    /**
     * PQ scene anchoring: the BT.2408 18% grey card sits at 26 cd/m² (diffuse white 203), so
     * scene linear = nits × 0.18 / 26. [oficial: ITU-R BT.2408; mapping choice: hipótese, D20]
     */
    const val PQ_NITS_PER_SCENE = 26.0 / 0.18

    fun hlgOetf(e: Double): Double {
        val x = max(e, 0.0)
        return if (x <= 1.0 / 12.0) sqrt(3.0 * x) else HLG_A * ln(12.0 * x - HLG_B) + HLG_C
    }

    /**
     * Scale from HLG scene light to the engine's scene linear (18% grey = 0.18).
     * BT.2408: HDR reference white = 75% HLG signal; 18% grey ~ 38% signal. 75% -> E = 0.2647,
     * so diffuse white (1.0 in the engine) = E 0.2647. [oficial: ITU-R BT.2408]
     */
    val HLG_REF_WHITE_E: Double = hlgInverseOetf(0.75)

    // ------------------------------------------------------------------ matrices
    private fun xyz(x: Double, y: Double) = doubleArrayOf(x / y, 1.0, (1 - x - y) / y)

    /** Normalized primary matrix RGB->XYZ (colorlib._npm). */
    fun npm(prim: Array<DoubleArray>, white: DoubleArray): Mat3 {
        val p = Mat3.fromColumns(xyz(prim[0][0], prim[0][1]), xyz(prim[1][0], prim[1][1]), xyz(prim[2][0], prim[2][1]))
        val s = p.inverse().times(xyz(white[0], white[1]))
        return p.scaleColumns(s)
    }

    val D65 = doubleArrayOf(0.3127, 0.3290)
    val P709 = arrayOf(doubleArrayOf(0.640, 0.330), doubleArrayOf(0.300, 0.600), doubleArrayOf(0.150, 0.060))
    val P2020 = arrayOf(doubleArrayOf(0.708, 0.292), doubleArrayOf(0.170, 0.797), doubleArrayOf(0.131, 0.046))
    val P_DISPLAY_P3 = arrayOf(doubleArrayOf(0.680, 0.320), doubleArrayOf(0.265, 0.690), doubleArrayOf(0.150, 0.060))
    val M709_XYZ: Mat3 = npm(P709, D65)
    val M2020_XYZ: Mat3 = npm(P2020, D65)
    val MP3_XYZ: Mat3 = npm(P_DISPLAY_P3, D65)
    val M2020_TO_709: Mat3 = M709_XYZ.inverse() * M2020_XYZ
    val M709_TO_2020: Mat3 = M2020_TO_709.inverse()
    val M709_TO_P3: Mat3 = MP3_XYZ.inverse() * M709_XYZ
    val LUMA709: DoubleArray = M709_XYZ.row(1)
    val LUMA2020: DoubleArray = M2020_XYZ.row(1)

    // ------------------------------------------------------------------ gamut compression (ACES RGC style)
    private val RGC_THR = doubleArrayOf(0.815, 0.803, 0.880)
    private val RGC_LIM = doubleArrayOf(1.147, 1.264, 1.312)
    private const val RGC_POWER = 1.2
    private val RGC_SCL = DoubleArray(3) { i ->
        val thr = RGC_THR[i]; val lim = RGC_LIM[i]
        (lim - thr) / ((((1 - thr) / (lim - thr)).pow(-RGC_POWER) - 1).pow(1 / RGC_POWER))
    }

    /** In place. Smoothly compresses out-of-gamut (negative) values toward the achromatic axis. */
    fun gamutCompress(rgb: DoubleArray) {
        val ach = max(rgb[0], max(rgb[1], rgb[2]))
        val safe = if (abs(ach) < 1e-10) 1e-10 else abs(ach)
        for (i in 0..2) {
            val dist = if (ach == 0.0) 0.0 else (ach - rgb[i]) / safe
            val thr = RGC_THR[i]
            val scl = RGC_SCL[i]
            val cdist = if (dist < thr) dist else {
                val nd = (dist - thr) / scl
                thr + scl * nd / (1 + max(nd, 0.0).pow(RGC_POWER)).pow(1 / RGC_POWER)
            }
            rgb[i] = ach - cdist * safe
        }
    }

    // ------------------------------------------------------------------ display encodings
    fun bt1886Inv(l: Double, gamma: Double = 2.4): Double = l.coerceIn(0.0, 1.0).pow(1.0 / gamma)
    fun bt1886(v: Double, gamma: Double = 2.4): Double = v.coerceIn(0.0, 1.0).pow(gamma)

    fun srgbOetf(l0: Double): Double {
        val l = l0.coerceIn(0.0, 1.0)
        return if (l <= 0.0031308) 12.92 * l else 1.055 * l.pow(1 / 2.4) - 0.055
    }

    fun srgbEotf(v0: Double): Double {
        val v = v0.coerceIn(0.0, 1.0)
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    // ------------------------------------------------------------------ Oklab
    val OK_M1 = Mat3(
        0.4122214708, 0.5363325363, 0.0514459929,
        0.2119034982, 0.6806995451, 0.1073969566,
        0.0883024619, 0.2817188376, 0.6299787005,
    )
    val OK_M2 = Mat3(
        0.2104542553, 0.7936177850, -0.0040720468,
        1.9779984951, -2.4285922050, 0.4505937099,
        0.0259040371, 0.7827717662, -0.8086757660,
    )
    val OK_M1I: Mat3 = OK_M1.inverse()
    val OK_M2I: Mat3 = OK_M2.inverse()

    fun lin709ToOklab(rgb: DoubleArray, out: DoubleArray = DoubleArray(3)): DoubleArray {
        val l = OK_M1.r0(rgb); val m = OK_M1.r1(rgb); val s = OK_M1.r2(rgb)
        val l_ = cbrt(l); val m_ = cbrt(m); val s_ = cbrt(s)
        out[0] = OK_M2.a00 * l_ + OK_M2.a01 * m_ + OK_M2.a02 * s_
        out[1] = OK_M2.a10 * l_ + OK_M2.a11 * m_ + OK_M2.a12 * s_
        out[2] = OK_M2.a20 * l_ + OK_M2.a21 * m_ + OK_M2.a22 * s_
        return out
    }

    fun oklabToLin709(lab: DoubleArray, out: DoubleArray = DoubleArray(3)): DoubleArray {
        val l_ = OK_M2I.r0(lab); val m_ = OK_M2I.r1(lab); val s_ = OK_M2I.r2(lab)
        val l = l_ * l_ * l_; val m = m_ * m_ * m_; val s = s_ * s_ * s_
        out[0] = OK_M1I.a00 * l + OK_M1I.a01 * m + OK_M1I.a02 * s
        out[1] = OK_M1I.a10 * l + OK_M1I.a11 * m + OK_M1I.a12 * s
        out[2] = OK_M1I.a20 * l + OK_M1I.a21 * m + OK_M1I.a22 * s
        return out
    }

    // ------------------------------------------------------------------ chromatic adaptation
    /** CIE daylight locus (4000–25000 K). */
    fun cctToXy(t: Double): DoubleArray {
        val x = if (t <= 7000) {
            -4.6070e9 / (t * t * t) + 2.9678e6 / (t * t) + 0.09911e3 / t + 0.244063
        } else {
            -2.0064e9 / (t * t * t) + 1.9018e6 / (t * t) + 0.24748e3 / t + 0.237040
        }
        val y = -3.000 * x * x + 2.870 * x - 0.275
        return doubleArrayOf(x, y)
    }

    private val CAT02 = Mat3(
        0.7328, 0.4296, -0.1624,
        -0.7036, 1.6975, 0.0061,
        0.0030, 0.0136, 0.9834,
    )
    private val CAT02_INV = CAT02.inverse()

    /** CAT02 von Kries in linear 709, luminance-normalized (colorlib.wb_matrix_709). */
    fun wbMatrix709(srcT: Double, dstT: Double = 6504.0, tint: Double = 0.0): Mat3 {
        val s = cctToXy(srcT); s[1] += tint
        val d = cctToXy(dstT)
        val ws = CAT02.times(xyz(s[0], s[1]))
        val wd = CAT02.times(xyz(d[0], d[1]))
        val a = CAT02_INV * Mat3.diag(wd[0] / ws[0], wd[1] / ws[1], wd[2] / ws[2]) * CAT02
        val m = M709_XYZ.inverse() * a * M709_XYZ
        val g = m.times(doubleArrayOf(1.0, 1.0, 1.0))
        val k = LUMA709[0] * g[0] + LUMA709[1] * g[1] + LUMA709[2] * g[2]
        return m.scale(1.0 / k)
    }

    fun smoothstep(e0: Double, e1: Double, x: Double): Double {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    /** Python-style float modulo (result has the sign of the divisor). */
    fun pmod(a: Double, m: Double): Double {
        val r = a % m
        return if (r < 0) r + m else r
    }

    fun clamp01(x: Double) = min(max(x, 0.0), 1.0)
}
