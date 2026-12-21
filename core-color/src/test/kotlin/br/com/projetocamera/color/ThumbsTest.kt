package br.com.projetocamera.color

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThumbsTest {
    @Test
    fun chartGreyRampCrossesMidGreyAtCode0528() {
        val w = 120; val h = 60
        val c = SyntheticChart.render(w, h)
        // middle of the ramp (fx = 0.5) is 18% grey
        val v = c[((h / 10) * w + w / 2) * 3]
        assertEquals(ColorMath.samsungLogEncode(0.18), v.toDouble(), 2e-3)
        assertTrue(c.all { it in 0f..1f })
    }

    @Test
    fun inputConversionMatchesInputCurve() {
        val src = floatArrayOf(0.38f, 0.38f, 0.38f, 0.75f, 0.5f, 0.2f)
        val out = LookThumbs.toSamsungLog(src, InputCurve.HLG, 0.0)
        val ref = doubleArrayOf(0.75, 0.5, 0.2).also { InputCurve.HLG.toSamsungLog(it) }
        for (k in 0..2) assertEquals(ref[k], out[3 + k].toDouble(), 1e-6)
        // +1 EV on Samsung Log moves 18% grey to 36%
        val g = ColorMath.samsungLogEncode(0.18).toFloat()
        val up = LookThumbs.toSamsungLog(floatArrayOf(g, g, g), InputCurve.SAMSUNG_LOG, 1.0)
        assertEquals(ColorMath.samsungLogEncode(0.36), up[0].toDouble(), 1e-6)
    }

    @Test
    fun identityLutRenderIsQuantizedInput() {
        val id = Lut3D.identity(9)
        val px = LookThumbs.render(floatArrayOf(0f, 0.5f, 1f), id, id, 0.4)
        assertEquals(0xff0080ff.toInt(), px[0])
    }
}

class PqTest {
    @org.junit.jupiter.api.Test
    fun pqRoundTripAndAnchors() {
        for (n in listOf(0.0, 0.1, 1.0, 26.0, 100.0, 203.0, 1000.0, 4000.0, 10000.0)) {
            org.junit.jupiter.api.Assertions.assertEquals(n, ColorMath.pqEotf(ColorMath.pqInvEotf(n)), 1e-6 * maxOf(1.0, n))
        }
        // reference points of SMPTE ST 2084: 100 nits ≈ 0.508, 1000 nits ≈ 0.752, 10000 = 1.0
        org.junit.jupiter.api.Assertions.assertEquals(0.508, ColorMath.pqInvEotf(100.0), 2e-3)
        org.junit.jupiter.api.Assertions.assertEquals(0.752, ColorMath.pqInvEotf(1000.0), 2e-3)
        // BT.2408 grey card (26 nits) -> scene 0.18 -> Samsung Log 0.528 (same place as every other input)
        val grey = ColorMath.pqInvEotf(26.0)
        org.junit.jupiter.api.Assertions.assertEquals(0.18, InputCurve.PQ.toSceneLinear(grey), 1e-6)
        val rgb = doubleArrayOf(grey, grey, grey).also { InputCurve.PQ.toSamsungLog(it) }
        org.junit.jupiter.api.Assertions.assertEquals(ColorMath.samsungLogEncode(0.18), rgb[0], 1e-6)
    }
}
