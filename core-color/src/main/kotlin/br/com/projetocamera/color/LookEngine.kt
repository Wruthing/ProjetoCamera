package br.com.projetocamera.color

import br.com.projetocamera.color.ColorMath.smoothstep
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Port of `referencia/codigo/lookengine.py`: Samsung Log -> look -> Rec.709 (gamma 2.4/2.2).
 * A compiled look is immutable and thread-safe; use [renderLog] per pixel or build a LUT with [Lut3D].
 */
class LookEngine(val params: LookParams) {

    private val tone = Tone(params.g, params.t, params.midOut, params.xw)
    private val gain = DoubleArray(7) { params.hueGain[HUE_KEYS[it]] ?: 1.0 }
    private val shift = DoubleArray(7) { params.hueShift[HUE_KEYS[it]] ?: 0.0 }
    private val light = DoubleArray(7) { params.hueLight[HUE_KEYS[it]] ?: 0.0 }
    private val wb: Mat3? = if (params.warm != 0.0 || params.tint != 0.0) {
        ColorMath.wbMatrix709(6504.0 + params.warm, 6504.0, params.tint)
    } else null
    private val expGain = 2.0.pow(params.exposure)

    /** Samsung Log code (0-1, full range) -> display code. `out` may alias nothing else. */
    fun renderLog(r: Double, g: Double, b: Double, out: DoubleArray = DoubleArray(3)): DoubleArray {
        val lin = DoubleArray(3)
        lin[0] = ColorMath.samsungLogDecode(r)
        lin[1] = ColorMath.samsungLogDecode(g)
        lin[2] = ColorMath.samsungLogDecode(b)
        return renderScene2020(lin, out)
    }

    /** Scene linear BT.2020 (18% grey = 0.18). Consumes/overwrites [lin]. (scene_lin709_from_log + render_from_lin709) */
    fun renderScene2020(lin: DoubleArray, out: DoubleArray = DoubleArray(3)): DoubleArray {
        for (i in 0..2) lin[i] *= expGain
        ColorMath.M2020_TO_709.applyInPlace(lin)
        ColorMath.gamutCompress(lin)
        wb?.applyInPlace(lin)
        return renderFromLin709(lin, out)
    }

    /** Scene linear BT.709 with exposure/WB already applied. Consumes/overwrites [lin]. */
    fun renderFromLin709(lin: DoubleArray, out: DoubleArray = DoubleArray(3)): DoubleArray {
        val p = params
        for (i in 0..2) lin[i] = max(lin[i], 0.0)
        // 5. hybrid tone curve
        val n = max(lin[0], max(lin[1], lin[2]))
        val tn = tone(n)
        val ratio = tn / max(n, 1e-10)
        val disp = DoubleArray(3)
        for (i in 0..2) disp[i] = (1 - p.pcMix) * (lin[i] * ratio) + p.pcMix * tone(lin[i])
        // 6. highlight desaturation toward output luminance
        val yd = disp[0] * ColorMath.LUMA709[0] + disp[1] * ColorMath.LUMA709[1] + disp[2] * ColorMath.LUMA709[2]
        val w = smoothstep(p.hlStart, 1.0, tn) * p.hlDesat
        for (i in 0..2) disp[i] = max(disp[i] + (yd - disp[i]) * w, 0.0)
        // 7. Oklab LCh
        val lab = ColorMath.lin709ToOklab(disp)
        val l = lab[0]; val a = lab[1]; val b = lab[2]
        val c = hypot(a, b)
        val h = ColorMath.pmod(Math.toDegrees(atan2(b, a)), 360.0)
        var gh = 1.0; var dh = 0.0; var dl = 0.0
        val wts = hueWeights(h)
        for (i in 0 until 7) {
            gh += wts[i] * (gain[i] - 1.0)
            dh += wts[i] * shift[i]
            dl += wts[i] * light[i]
        }
        val neutralGuard = smoothstep(0.004, 0.03, c)
        val vib = 1.0 - smoothstep(p.vibKnee[0], p.vibKnee[1], c)
        var gn = p.sat * (1 + (gh - 1) * (0.35 + 0.65 * vib))
        val sk = p.skin
        if (sk.strength > 0) {
            val dsk = ColorMath.pmod(h - sk.target + 180, 360.0) - 180
            var wsk = exp(-0.5 * (dsk / sk.width) * (dsk / sk.width)) *
                smoothstep(0.015, 0.04, c) * (1 - smoothstep(0.16, 0.24, c))
            wsk *= smoothstep(0.25, 0.4, l) * (1 - smoothstep(0.93, 0.99, l))
            wsk *= sk.strength
            gn = gn * (1 - wsk) + (p.sat * sk.sat) * wsk
            dh = dh * (1 - wsk) + (-dsk * 0.45) * wsk
        }
        if (p.shadowSat != 1.0) {
            val sh = 1 - smoothstep(0.12, 0.45, l)
            gn *= 1 + (p.shadowSat - 1) * sh
        }
        val h2 = h + dh * neutralGuard
        val c2 = c * gn
        val l2 = l + dl * neutralGuard * smoothstep(0.02, 0.08, c)
        var a2 = c2 * cos(Math.toRadians(h2))
        var b2 = c2 * sin(Math.toRadians(h2))
        val sp = p.split
        if (sp.amount > 0) {
            val ws = (1 - smoothstep(0.15, 0.55, l2)) * sp.amount
            val wh = smoothstep(0.55, 0.95, l2) * sp.amount
            a2 += ws * sp.shadowAb[0] + wh * sp.highAb[0]
            b2 += ws * sp.shadowAb[1] + wh * sp.highAb[1]
        }
        lab[0] = l2; lab[1] = a2; lab[2] = b2
        gamutMapOklab(lab, out)
        // 9. fade / white cap
        if (p.fade > 0 || p.whiteCap < 1) {
            for (i in 0..2) out[i] = p.fade + out[i] * (p.whiteCap - p.fade)
        }
        // 10. encode
        for (i in 0..2) out[i] = ColorMath.bt1886Inv(out[i], p.outGamma)
        return out
    }

    companion object {
        val HUE_KEYS = arrayOf("red", "orange", "yellow", "green", "cyan", "blue", "magenta")
        val HUE_CENTERS = doubleArrayOf(25.0, 55.0, 100.0, 145.0, 200.0, 262.0, 330.0)
        private const val HUE_SIGMA = 24.0

        fun hueWeights(h: Double): DoubleArray {
            val w = DoubleArray(7)
            var sum = 0.0
            for (i in 0 until 7) {
                val d = ColorMath.pmod(h - HUE_CENTERS[i] + 180, 360.0) - 180
                w[i] = exp(-0.5 * (d / HUE_SIGMA) * (d / HUE_SIGMA))
                sum += w[i]
            }
            val k = max(sum, 1e-9)
            for (i in 0 until 7) w[i] /= k
            return w
        }

        private fun inRange(rgb: DoubleArray): Boolean =
            rgb[0] >= -1e-7 && rgb[0] <= 1 + 1e-7 && rgb[1] >= -1e-7 && rgb[1] <= 1 + 1e-7 && rgb[2] >= -1e-7 && rgb[2] <= 1 + 1e-7

        /** Reduces chroma at constant L until linear 709 fits [0,1] (16 bisection steps), then clips. */
        fun gamutMapOklab(lab: DoubleArray, out: DoubleArray) {
            lab[0] = lab[0].coerceIn(0.0, 1.0)
            ColorMath.oklabToLin709(lab, out)
            if (!inRange(out)) {
                var lo = 0.0; var hi = 1.0
                val t = DoubleArray(3); val r = DoubleArray(3)
                repeat(16) {
                    val mid = (lo + hi) / 2
                    t[0] = lab[0]; t[1] = lab[1] * mid; t[2] = lab[2] * mid
                    ColorMath.oklabToLin709(t, r)
                    if (inRange(r)) lo = mid else hi = mid
                }
                lab[1] *= lo; lab[2] *= lo
                ColorMath.oklabToLin709(lab, out)
            }
            for (i in 0..2) out[i] = ColorMath.clamp01(out[i])
        }
    }
}

/** LUT 0: neutral technical conversion (lookengine.render_base) and its inverse for "look only" LUTs. */
class BaseEngine(base: BaseParams = BaseParams(), val outGamma: Double = 2.4) {
    val tone = Tone(base.g, base.t, base.midOut, base.xw)

    fun renderLog(r: Double, g: Double, b: Double, out: DoubleArray = DoubleArray(3)): DoubleArray {
        out[0] = ColorMath.samsungLogDecode(r)
        out[1] = ColorMath.samsungLogDecode(g)
        out[2] = ColorMath.samsungLogDecode(b)
        return renderScene2020(out, out)
    }

    fun renderScene2020(lin: DoubleArray, out: DoubleArray = DoubleArray(3)): DoubleArray {
        ColorMath.M2020_TO_709.applyInPlace(lin)
        ColorMath.gamutCompress(lin)
        for (i in 0..2) out[i] = ColorMath.bt1886Inv(tone(max(lin[i], 0.0)), outGamma)
        return out
    }

    /** Rec.709 code from the Base 0 (gamma 2.4) -> scene linear 709 (base_inverse_to_lin709). */
    fun inverseToLin709(code: Double): Double = tone.inverse(ColorMath.bt1886(code, 2.4))
}

/**
 * Convenience: a preset with an intensity (mix with the Base 0 in output-code space, exactly as
 * build_pack.py does for the CORINGA 100/70/40%).
 */
class LookRenderer(val params: LookParams, val intensity: Double = 1.0, base: BaseParams = BaseParams()) {
    val look = LookEngine(params)
    val base = BaseEngine(base, params.outGamma)

    fun renderLog(r: Double, g: Double, b: Double, out: DoubleArray = DoubleArray(3)): DoubleArray {
        look.renderLog(r, g, b, out)
        if (intensity != 1.0) {
            val bb = base.renderLog(r, g, b)
            for (i in 0..2) out[i] = bb[i] + (out[i] - bb[i]) * intensity
        }
        return out
    }

    /** "Só look" input: Rec.709 gamma 2.4 produced by the Base 0 (render_look_from_base709). */
    fun renderFromBase709(r: Double, g: Double, b: Double, out: DoubleArray = DoubleArray(3)): DoubleArray {
        val lin = doubleArrayOf(base.inverseToLin709(r), base.inverseToLin709(g), base.inverseToLin709(b))
        val k = 2.0.pow(params.exposure)
        for (i in 0..2) lin[i] *= k
        if (params.warm != 0.0 || params.tint != 0.0) {
            ColorMath.wbMatrix709(6504.0 + params.warm, 6504.0, params.tint).applyInPlace(lin)
        }
        look.renderFromLin709(lin, out)
        if (intensity != 1.0) {
            for (i in 0..2) {
                val src = if (i == 0) r else if (i == 1) g else b
                out[i] = src + (out[i] - src) * intensity
            }
        }
        return out
    }
}
