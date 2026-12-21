package br.com.projetocamera.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.GregorianCalendar

class StudioEditsTest {
    @Test fun clampKeepsAValidPiece() {
        assertEquals(0L to null, TrimMath.clamp(-5, 20_000_000, 10_000_000))
        assertEquals(2_000_000L to 5_000_000L, TrimMath.clamp(2_000_000, 5_000_000, 10_000_000))
        // end before start becomes start + minimum
        assertEquals(3_000_000L to 3_100_000L, TrimMath.clamp(3_000_000, 1_000_000, 10_000_000))
        // start at the very end leaves room for the minimum piece
        assertEquals(9_900_000L to null, TrimMath.clamp(10_000_000, null, 10_000_000))
    }

    @Test fun framesAndTimestampsStartAtZero() {
        // 0.25 s .. 0.75 s at 24 fps = 12 frames; the first kept frame is written at 0
        assertEquals(12, TrimMath.frames(250_000, 750_000, 1_000_000, 24.0))
        assertTrue(TrimMath.keep(250_000, 250_000, 750_000))
        assertFalse(TrimMath.keep(208_333, 250_000, 750_000))
        assertFalse(TrimMath.keep(750_000, 250_000, 750_000))
        assertEquals(0L, TrimMath.outUs(250_000, 250_000))
        assertEquals(41_667L, TrimMath.outUs(291_667, 250_000))
        assertEquals(24, TrimMath.frames(0, null, 1_000_000, 24.0))
    }

    @Test fun sizeEstimate() {
        // 10 s at 50 Mbit/s + AAC = (50e6 + 256e3) * 10 / 8
        assertEquals(62_820_000L, TrimMath.estimatedBytes(0, 10_000_000, 30_000_000, 50_000_000, true))
    }

    @Test fun namePattern() {
        val d = GregorianCalendar(2026, 11, 21, 9, 5, 7).time
        assertEquals("C0001_CORINGA_20261221_090507.mp4", NamePattern.apply(NamePattern.DEFAULT, "C0001.mp4", "CORINGA", d))
        assertEquals("ferias_praia_Look_A.mp4", NamePattern.apply("{nome}_{look}", "férias praia.mov", "Look A", d).replace("f_rias", "ferias"))
        assertEquals("video.mp4", NamePattern.apply("///", "", "", d))
    }

    @Test fun presetsOnlyTouchExportFields() {
        val p = StudioPrefs(lookId = "x", exposure = 1f)
        val m = VideoPreset.BUILT_IN.first { it.id == "mestre" }.applyTo(p)
        assertEquals("x", m.lookId); assertEquals(1f, m.exposure, 0f); assertTrue(m.allIntra); assertEquals(200, m.bitrate)
        assertTrue(VideoPreset.BUILT_IN.first { it.id == "mestre" }.matches(m))
    }

    @Test fun eachClipKeepsItsOwnLook() {
        val p = StudioPrefs(lookId = "vivo", intensity = 0.8f, exposure = 0.5f)
        val own = mapOf("b" to ClipEdit("noir", 0.6f, br.com.projetocamera.color.LookAdjust(sat = 0.7), -1f, trimStartUs = 1_000_000, trimEndUs = 4_000_000))
        val out = StudioExport.settingsFor(listOf("a", "b", "c"), 0, p, own, 2_000_000, null, key = { it }, fullRange = { false }) { br.com.projetocamera.color.InputCurve.SAMSUNG_LOG }
        // current clip: live controls + its trim
        assertEquals("vivo", out[0].second.lookId); assertEquals(2_000_000L, out[0].second.trimStartUs); assertEquals(0.5, out[0].second.exposureEv, 1e-9)
        // a clip with its own edit
        assertEquals("noir", out[1].second.lookId); assertEquals(0.6, out[1].second.intensity, 1e-6); assertEquals(4_000_000L, out[1].second.trimEndUs)
        // a clip never edited gets the live look, without the current clip's trim
        assertEquals("vivo", out[2].second.lookId); assertEquals(0L, out[2].second.trimStartUs)
    }
}
