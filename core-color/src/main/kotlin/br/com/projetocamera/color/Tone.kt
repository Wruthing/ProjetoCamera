package br.com.projetocamera.color

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Parametric tone curve (lookengine.Tone):
 * y = f²/(f+t), f = n·(x/(x+s))^g, solved for (mid_in -> mid_out) and (xw -> 1.0).
 */
class Tone(
    val g: Double = 1.12,
    val t: Double = 0.012,
    val midOut: Double = 0.14,
    val xw: Double = 16.0,
    val midIn: Double = 0.18,
) {
    private val fw = (1 + sqrt(1 + 4 * t)) / 2
    val s: Double = Brent.root({ s -> yOf(midIn, s) - midOut }, 1e-4, 1e3)
    val n: Double = fw / (xw / (xw + s)).pow(g)

    private fun yOf(x: Double, s: Double): Double {
        val n = fw / (xw / (xw + s)).pow(g)
        val f = n * (x / (x + s)).pow(g)
        return f * f / (f + t)
    }

    operator fun invoke(x0: Double): Double {
        val x = max(x0, 0.0)
        val f = n * (x / (x + s)).pow(g)
        return min(f * f / (f + t), 1.0)
    }

    fun inverse(y0: Double): Double {
        val y = y0.coerceIn(0.0, 0.999999)
        val f = (y + sqrt(y * y + 4 * y * t)) / 2
        val r = min((f / n).pow(1 / g), 0.999999)
        return s * r / (1 - r)
    }
}

/** Brent's root finder, same contract as scipy.optimize.brentq (xtol=2e-12, rtol=4·eps). */
object Brent {
    fun root(f: (Double) -> Double, a0: Double, b0: Double, xtol: Double = 2e-12, rtol: Double = 8.881784197001252e-16, maxIter: Int = 200): Double {
        var xpre = a0; var xcur = b0
        var fpre = f(xpre); var fcur = f(xcur)
        if (fpre == 0.0) return xpre
        if (fcur == 0.0) return xcur
        require(fpre * fcur < 0) { "f(a) and f(b) must have different signs" }
        var xblk = 0.0; var fblk = 0.0; var spre = 0.0; var scur = 0.0
        repeat(maxIter) {
            if (fpre != 0.0 && fcur != 0.0 && (fpre < 0) != (fcur < 0)) {
                xblk = xpre; fblk = fpre; spre = xcur - xpre; scur = spre
            }
            if (abs(fblk) < abs(fcur)) {
                xpre = xcur; xcur = xblk; xblk = xpre
                fpre = fcur; fcur = fblk; fblk = fpre
            }
            val delta = (xtol + rtol * abs(xcur)) / 2
            val sbis = (xblk - xcur) / 2
            if (fcur == 0.0 || abs(sbis) < delta) return xcur
            if (abs(spre) > delta && abs(fcur) < abs(fpre)) {
                val stry = if (xpre == xblk) {
                    -fcur * (xcur - xpre) / (fcur - fpre)
                } else {
                    val dpre = (fpre - fcur) / (xpre - xcur)
                    val dblk = (fblk - fcur) / (xblk - xcur)
                    -fcur * (fblk * dblk - fpre * dpre) / (dblk * dpre * (fblk - fpre))
                }
                if (2 * abs(stry) < min(abs(spre), 3 * abs(sbis) - delta)) {
                    spre = scur; scur = stry
                } else {
                    spre = sbis; scur = sbis
                }
            } else {
                spre = sbis; scur = sbis
            }
            xpre = xcur; fpre = fcur
            xcur += if (abs(scur) > delta) scur else if (sbis > 0) delta else -delta
            fcur = f(xcur)
        }
        return xcur
    }
}
