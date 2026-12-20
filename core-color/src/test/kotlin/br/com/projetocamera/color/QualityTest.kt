package br.com.projetocamera.color

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/** Validators from the report (13.2 "Qualidade") run on every preset as automatic tests. */
class QualityTest {
    private val presets = Presets.bundled()

    private fun scene709ToLog(lin: DoubleArray): DoubleArray {
        val v = lin.copyOf(); ColorMath.M709_TO_2020.applyInPlace(v)
        return DoubleArray(3) { ColorMath.samsungLogEncode(v[it]) }
    }

    @Test
    fun greyAxisMonotonicAndNeutral() {
        for (lp in presets.looks) {
            val r = LookRenderer(lp.params)
            var prev = -1.0
            for (i in 0..200) {
                val stops = -8.0 + i * 15.0 / 200
                val log = scene709ToLog(DoubleArray(3) { 0.18 * 2.0.pow(stops) })
                val o = r.renderLog(log[0], log[1], log[2])
                val y = o.average()
                assertTrue(y >= prev - 1e-9, "${lp.id}: grey axis not monotonic at $stops")
                prev = y
            }
        }
    }

    @Test
    fun midGreyLandsWhereTheReportSays() {
        // report 6.4: grey 18% -> code 0.439 (Coringa 100%), 0.414 (Base 0)
        val log = ColorMath.samsungLogEncode(0.18)
        val base = BaseEngine(presets.base).renderLog(log, log, log)[1]
        val cor = LookRenderer(presets.looks.first { it.id.startsWith("01_") }.params).renderLog(log, log, log)[1]
        assertTrue(kotlin.math.abs(base - 0.414) < 0.002, "base grey $base")
        assertTrue(kotlin.math.abs(cor - 0.439) < 0.002, "coringa grey $cor")
    }

    @Test
    fun exposureMonotonicForNaturalColors() {
        // ColorChecker (sRGB) from -2 to +2 EV: luma must not drop when exposure rises (report 6.4)
        val cc = listOf(
            intArrayOf(115, 82, 68), intArrayOf(194, 150, 130), intArrayOf(98, 122, 157), intArrayOf(87, 108, 67),
            intArrayOf(133, 128, 177), intArrayOf(103, 189, 170), intArrayOf(214, 126, 44), intArrayOf(80, 91, 166),
            intArrayOf(193, 90, 99), intArrayOf(94, 60, 108), intArrayOf(157, 188, 64), intArrayOf(224, 163, 46),
            intArrayOf(56, 61, 150), intArrayOf(70, 148, 73), intArrayOf(175, 54, 60), intArrayOf(231, 199, 31),
            intArrayOf(187, 86, 149), intArrayOf(8, 133, 161))
        for (lp in presets.looks) {
            val r = LookRenderer(lp.params)
            for (p in cc) {
                val lin = DoubleArray(3) { ColorMath.srgbEotf(p[it] / 255.0) }
                var prev = -1.0
                for (k in 0..48) {
                    val ev = -6.0 + k * 0.25
                    val log = scene709ToLog(DoubleArray(3) { lin[it] * 2.0.pow(ev) })
                    val o = r.renderLog(log[0], log[1], log[2])
                    val y = o[0] * 0.2126 + o[1] * 0.7152 + o[2] * 0.0722
                    assertTrue(y >= prev - 0.004, "${lp.id} ${p.toList()} drops at $ev EV")
                    prev = y
                }
            }
        }
    }

    @Test
    fun inputCurvesRoundTrip() {
        for (v in listOf(0.0, 0.005, 0.012, 0.18, 0.5, 1.0, 4.0)) {
            val e = ColorMath.samsungLogDecode(ColorMath.samsungLogEncode(v))
            assertTrue(kotlin.math.abs(e - v) < 1e-9)
            val a = ColorMath.appleLogDecode(ColorMath.appleLogEncode(v))
            assertTrue(kotlin.math.abs(a - v) < 1e-9)
        }
        for (v in listOf(0.0, 0.01, 0.0833, 0.2, 0.5, 1.0)) {
            assertTrue(kotlin.math.abs(ColorMath.hlgInverseOetf(ColorMath.hlgOetf(v)) - v) < 1e-7)
        }
        // BT.2408: 18% grey ~ 38% HLG
        val grey = ColorMath.hlgOetf(0.18 * ColorMath.HLG_REF_WHITE_E)
        assertTrue(kotlin.math.abs(grey - 0.38) < 0.01, "HLG grey $grey")
    }
}
