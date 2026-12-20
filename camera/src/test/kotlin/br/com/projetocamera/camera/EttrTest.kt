package br.com.projetocamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EttrTest {
    private val s30 = 1_000_000_000L / 30

    @Test fun clippingShortensShutterAtBaseIso() {
        val (iso, e) = Ettr.next(400, s30 / 2, 0.01f, 0.1f, 400, 30, 50..6400, 100_000L..1_000_000_000L)!!
        assertEquals(400, iso)
        assertTrue(e < s30 / 2)
    }

    @Test fun darkLengthensUntil1OverFpsThenRaisesIso() {
        var iso = 400; var e = s30 / 2
        repeat(10) { Ettr.next(iso, e, 0f, 0f, 400, 30, 50..6400, 100_000L..1_000_000_000L)?.let { iso = it.first; e = it.second } }
        assertEquals(s30, e)
        assertTrue(iso > 400)
    }

    @Test fun tooBrightLowersIsoBeforeShutter() {
        val (iso, e) = Ettr.next(1600, s30, 0.02f, 0.5f, 400, 30, 50..6400, null)!!
        assertTrue(iso < 1600); assertEquals(s30, e)
    }

    @Test fun inBandDoesNothing() {
        assertNull(Ettr.next(400, s30 / 4, 0.001f, 0.1f, 400, 30, null, null))
    }

    @Test fun formatLabelsAndBitrates() {
        assertEquals("4K 30 HLG", VideoFormat(3840, 2160, 30, true, true).label)
        assertEquals("1080p 60", VideoFormat(1920, 1080, 60, false, true).label)
        assertEquals("4K 4:3 24", VideoFormat(4032, 3024, 24, false, true).label)
        assertEquals(62_208_000, VideoFormat(3840, 2160, 30, true, true).bitrate)
    }
}
