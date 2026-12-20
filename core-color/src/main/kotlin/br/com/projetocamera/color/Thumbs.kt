package br.com.projetocamera.color

import kotlin.math.pow

/**
 * Synthetic test chart used for look thumbnails when there is no frame yet: a grey ramp
 * (-6..+6 stops), the 18 ColorChecker colors, a skin band and a sky gradient, in scene light,
 * encoded as Samsung Log BT.2020 (the domain every LUT of the app expects).
 */
object SyntheticChart {
    /** ColorChecker classic (sRGB 8-bit, D65-adapted), first 18 patches. Linearized below. */
    private val PATCHES = intArrayOf(
        0x735244, 0xC29682, 0x627A9D, 0x576C43, 0x8580B1, 0x67BDAA,
        0xD67E2C, 0x505BA6, 0xC15A63, 0x5E3C6C, 0x9DBC40, 0xE0A32E,
        0x383D96, 0x469449, 0xAF363C, 0xE7C71F, 0xBB5695, 0x0885A1,
    )
    private val SKIN = intArrayOf(0xF1C27D, 0xE0AC69, 0xC68642, 0x8D5524, 0xFFDBAC)

    private fun srgbToLin(c: Int, shift: Int) = ColorMath.srgbEotf(((c shr shift) and 0xff) / 255.0)

    /** Returns w*h*3 Samsung Log codes, top row first. */
    fun render(w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h * 3)
        val rgb = DoubleArray(3)
        for (y in 0 until h) for (x in 0 until w) {
            val fy = y.toDouble() / h
            val fx = x.toDouble() / w
            when {
                fy < 0.22 -> { // grey ramp -6..+6 stops
                    val v = 0.18 * 2.0.pow(-6 + 12 * fx)
                    rgb[0] = v; rgb[1] = v; rgb[2] = v
                }
                fy < 0.70 -> { // 6x3 ColorChecker
                    val col = (fx * 6).toInt().coerceIn(0, 5)
                    val row = ((fy - 0.22) / 0.48 * 3).toInt().coerceIn(0, 2)
                    val c = PATCHES[row * 6 + col]
                    rgb[0] = srgbToLin(c, 16); rgb[1] = srgbToLin(c, 8); rgb[2] = srgbToLin(c, 0)
                    ColorMath.M709_TO_2020.applyInPlace(rgb)
                }
                fy < 0.85 -> { // skin tones
                    val c = SKIN[(fx * SKIN.size).toInt().coerceIn(0, SKIN.lastIndex)]
                    rgb[0] = srgbToLin(c, 16); rgb[1] = srgbToLin(c, 8); rgb[2] = srgbToLin(c, 0)
                    ColorMath.M709_TO_2020.applyInPlace(rgb)
                }
                else -> { // sky: saturated blue to bright cyan-white
                    val t = fx
                    rgb[0] = 0.05 + 0.9 * t * t; rgb[1] = 0.18 + 0.8 * t; rgb[2] = 0.65 + 0.6 * t
                    ColorMath.M709_TO_2020.applyInPlace(rgb)
                }
            }
            val o = (y * w + x) * 3
            for (k in 0..2) out[o + k] = ColorMath.samsungLogEncode(rgb[k].coerceAtLeast(0.0)).toFloat()
        }
        return out
    }
}

/** CPU render of small previews with the same LUT math as the shader (tetrahedral + intensity mix). */
object LookThumbs {
    /**
     * Converts a frame of source codes ([input] curve, any primaries) into Samsung Log codes with
     * exposure, mirroring `sceneLinear2020` + `slogEncode` in LookShader.
     */
    fun toSamsungLog(src: FloatArray, input: InputCurve, exposureEv: Double): FloatArray {
        if (input == InputCurve.SAMSUNG_LOG && exposureEv == 0.0) return src
        val gain = 2.0.pow(exposureEv)
        val out = FloatArray(src.size)
        val rgb = DoubleArray(3)
        var i = 0
        while (i < src.size) {
            for (k in 0..2) rgb[k] = input.toSceneLinear(src[i + k].toDouble())
            if (input.isBt709Primaries) ColorMath.M709_TO_2020.applyInPlace(rgb)
            for (k in 0..2) out[i + k] = ColorMath.samsungLogEncode((rgb[k] * gain).coerceAtLeast(0.0)).toFloat()
            i += 3
        }
        return out
    }

    /** Applies (look, base, intensity) to Samsung Log codes; returns packed ARGB_8888. */
    fun render(slog: FloatArray, look: Lut3D, base: Lut3D, intensity: Double): IntArray {
        val n = slog.size / 3
        val px = IntArray(n)
        val a = DoubleArray(3); val b = DoubleArray(3)
        for (p in 0 until n) {
            val r = slog[p * 3].toDouble(); val g = slog[p * 3 + 1].toDouble(); val bl = slog[p * 3 + 2].toDouble()
            look.apply(r, g, bl, a)
            if (intensity < 1.0) {
                base.apply(r, g, bl, b)
                for (k in 0..2) a[k] = b[k] + intensity * (a[k] - b[k])
            }
            px[p] = (0xff shl 24) or (q(a[0]) shl 16) or (q(a[1]) shl 8) or q(a[2])
        }
        return px
    }

    private fun q(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()
}

/** Thumbnail of a single user LUT on a Samsung Log frame (as it would look alone in the stack). */
object LutThumbs {
    fun render(slog: FloatArray, cube: CubeFile, space: LutSpace, base: Lut3D): IntArray {
        val n = slog.size / 3
        val px = IntArray(n)
        val y = DoubleArray(3); val z = DoubleArray(3)
        for (p in 0 until n) {
            val r = slog[p * 3].toDouble(); val g = slog[p * 3 + 1].toDouble(); val b = slog[p * 3 + 2].toDouble()
            if (space == LutSpace.REC709) {
                base.apply(r, g, b, y)
                cube.apply(y[0].coerceIn(0.0, 1.0), y[1].coerceIn(0.0, 1.0), y[2].coerceIn(0.0, 1.0), z)
            } else {
                cube.apply(space.fromSamsungLog(r), space.fromSamsungLog(g), space.fromSamsungLog(b), z)
            }
            px[p] = (0xff shl 24) or (q(z[0]) shl 16) or (q(z[1]) shl 8) or q(z[2])
        }
        return px
    }

    private fun q(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()
}
