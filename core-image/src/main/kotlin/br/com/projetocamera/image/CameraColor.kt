package br.com.projetocamera.image

import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.Mat3
import kotlin.math.abs
import kotlin.math.pow

/**
 * Camera RGB -> scene-linear BT.2020 (D65), following the DNG spec 1.6 chapter 6:
 * matrices interpolated by the inverse of the white's CCT between the two calibration
 * illuminants; with ForwardMatrix: XYZ(D50) = FM · diag(1/neutral) · cam; without it:
 * XYZ = CM⁻¹ · cam, adapted to D50 by Bradford. Then D50 -> D65 (Bradford) -> BT.2020.
 */
object CameraColor {
    val XY_D50 = doubleArrayOf(0.3457, 0.3585)
    val XY_D65 = doubleArrayOf(0.3127, 0.3290)

    fun xyToXyz(xy: DoubleArray) = doubleArrayOf(xy[0] / xy[1], 1.0, (1 - xy[0] - xy[1]) / xy[1])

    fun xyzToXy(v: DoubleArray): DoubleArray { val s = v[0] + v[1] + v[2]; return if (s <= 0) XY_D50.copyOf() else doubleArrayOf(v[0] / s, v[1] / s) }

    /** McCamy (1992) CCT from chromaticity; good to a few K between 2000 and 12500 K. */
    fun xyToCct(xy: DoubleArray): Double {
        val n = (xy[0] - 0.3320) / (0.1858 - xy[1])
        return (449 * n.pow(3) + 3525 * n.pow(2) + 6823.3 * n + 5520.33).coerceIn(1500.0, 25000.0)
    }

    /** EXIF LightSource / DNG CalibrationIlluminant code -> CCT. */
    fun illuminantCct(code: Int): Double = when (code) {
        17, 3 -> 2856.0; 24 -> 3200.0; 15 -> 3450.0; 2, 14 -> 4150.0; 18 -> 4874.0; 13, 23 -> 5003.0
        1, 4, 9, 20 -> 5503.0; 12 -> 6430.0; 10, 21 -> 6504.0; 19 -> 6774.0; 11, 22 -> 7504.0
        else -> 5003.0
    }

    private val BRADFORD = Mat3(0.8951, 0.2664, -0.1614, -0.7502, 1.7135, 0.0367, 0.0389, -0.0685, 1.0296)

    fun bradford(srcWhiteXyz: DoubleArray, dstWhiteXyz: DoubleArray): Mat3 {
        val s = BRADFORD.times(srcWhiteXyz); val d = BRADFORD.times(dstWhiteXyz)
        return BRADFORD.inverse() * Mat3.diag(d[0] / s[0], d[1] / s[1], d[2] / s[2]) * BRADFORD
    }

    private fun lerp(a: Mat3, b: Mat3, w: Double): Mat3 {
        val x = a.toList().flatten(); val y = b.toList().flatten()
        val z = x.zip(y) { p, q -> p * w + q * (1 - w) }
        return Mat3(z[0], z[1], z[2], z[3], z[4], z[5], z[6], z[7], z[8])
    }

    /** Weight of matrix 1 for a white of [cct] (inverse-CCT interpolation, DNG spec). */
    fun weight1(c: DngColor, cct: Double): Double {
        if (c.colorMatrix2 == null || c.illuminant2 == 0) return 1.0
        val t1 = illuminantCct(c.illuminant1); val t2 = illuminantCct(c.illuminant2)
        if (abs(t1 - t2) < 1) return 1.0
        return ((1 / cct - 1 / t2) / (1 / t1 - 1 / t2)).coerceIn(0.0, 1.0)
    }

    fun colorMatrix(c: DngColor, cct: Double): Mat3 {
        val w = weight1(c, cct)
        return if (w >= 1.0 || c.colorMatrix2 == null) c.colorMatrix1!! else lerp(c.colorMatrix1!!, c.colorMatrix2, w)
    }

    fun forwardMatrix(c: DngColor, cct: Double): Mat3? {
        val f1 = c.forwardMatrix1 ?: return null
        val f2 = c.forwardMatrix2 ?: return f1
        val w = weight1(c, cct)
        return lerp(f1, f2, w)
    }

    /** White chromaticity shifted by a tint (positive = green), in units of 0.01 on the v' axis. */
    fun tintXy(xy: DoubleArray, tint: Double): DoubleArray = doubleArrayOf(xy[0], xy[1] + tint * 0.01)

    class Solution(
        /** camera neutral, normalized so its largest component is 1 */
        val neutral: DoubleArray,
        /** white-balanced camera (cam / neutral) -> scene-linear BT.2020 D65 */
        val wbTo2020: Mat3,
        val cct: Double,
    )

    /**
     * Solves white and matrix. [kelvin] overrides the as-shot white (and [tint] shifts it);
     * [pickedNeutral] (eyedropper, camera RGB of a grey) overrides both.
     */
    fun solve(c: DngColor, kelvin: Double? = null, tint: Double = 0.0, pickedNeutral: DoubleArray? = null): Solution {
        var cct: Double
        var neutral: DoubleArray
        when {
            pickedNeutral != null || (kelvin == null && c.asShotNeutral != null) -> {
                neutral = (pickedNeutral ?: c.asShotNeutral!!).copyOf()
                cct = 5000.0
                repeat(8) {
                    val xyz = colorMatrix(c, cct).inverse().times(neutral)
                    cct = xyToCct(xyzToXy(xyz))
                }
            }
            else -> {
                val xy = when {
                    kelvin != null -> tintXy(ColorMath.cctToXy(kelvin), tint)
                    c.asShotWhiteXy != null -> c.asShotWhiteXy
                    else -> XY_D50
                }
                cct = kelvin ?: xyToCct(xy)
                neutral = colorMatrix(c, cct).times(xyToXyz(xy))
            }
        }
        val mx = neutral.maxOrNull()!!.takeIf { it > 0 } ?: 1.0
        neutral = DoubleArray(3) { (neutral[it] / mx).coerceAtLeast(1e-4) }
        val fm = forwardMatrix(c, cct)
        val camToD50: Mat3 = if (fm != null) {
            fm * Mat3.diag(1 / neutral[0], 1 / neutral[1], 1 / neutral[2])
        } else {
            val camToXyz = colorMatrix(c, cct).inverse()
            val white = camToXyz.times(neutral)
            val m = bradford(white, xyToXyz(XY_D50)) * camToXyz
            val y = m.times(neutral)[1]
            m.scale(1 / y)
        }
        val d50ToD65 = bradford(xyToXyz(XY_D50), xyToXyz(XY_D65))
        val xyzTo2020 = ColorMath.M2020_XYZ.inverse()
        val camTo2020 = xyzTo2020 * d50ToD65 * camToD50
        return Solution(neutral, camTo2020 * Mat3.diag(neutral[0], neutral[1], neutral[2]), cct)
    }
}
