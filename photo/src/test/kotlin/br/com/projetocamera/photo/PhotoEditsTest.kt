package br.com.projetocamera.photo

import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoEditsTest {
    private val src = DevelopSettings(ev = 0.7, kelvin = 4200.0, tint = 0.3, lookId = "02_x", intensity = 0.5, stack = listOf(StackEntry("l1", 0.8)),
        adjust = LookAdjust(sat = 1.2), sharpen = 0.6, noise = 0.1, flip = true, mode = PhotoMode.DIRECT)

    @Test fun pasteOnlyTheTickedGroups() {
        val out = AdjustGroup.apply(DevelopSettings(), src, AdjustGroup.DEFAULT_COPY)
        assertEquals(0.7, out.ev, 0.0)
        assertEquals("02_x", out.lookId); assertEquals(0.5, out.intensity, 0.0)
        assertEquals(src.stack, out.stack); assertEquals(src.adjust, out.adjust)
        // not ticked: white balance, detail, mode, geometry stay as they were
        assertEquals(null, out.kelvin); assertEquals(0.2, out.sharpen, 0.0); assertEquals(PhotoMode.LOG_LUT, out.mode); assertEquals(false, out.flip)
    }

    @Test fun syncKeepsEachPhotosWhiteBalance() {
        val other = DevelopSettings(kelvin = 6100.0, tint = -0.2, picked = listOf(0.5, 1.0, 0.7))
        val out = AdjustGroup.apply(other, src, AdjustGroup.SYNC)
        assertEquals(6100.0, out.kelvin!!, 0.0); assertEquals(-0.2, out.tint, 0.0); assertEquals(other.picked, out.picked)
        assertEquals(0.7, out.ev, 0.0); assertEquals(true, out.flip); assertEquals(PhotoMode.DIRECT, out.mode)
    }

    @Test fun outputsAreNotEdits() {
        val a = DevelopSettings(ev = 1.0, outTiffLog = false, outUltraHdr = true)
        assertEquals(DevelopSettings(ev = 1.0).edits(), a.edits())
    }

    @Test fun readableLabels() {
        val e = EditLabels.describe(DevelopSettings(), DevelopSettings(ev = 0.3)) as UiText.Res
        assertEquals(R.string.hist_ev, e.id); assertEquals(listOf("+0,3"), e.args)
        val l = EditLabels.describe(DevelopSettings(), DevelopSettings(intensity = 0.55)) as UiText.Res
        assertEquals(R.string.hist_look, l.id); assertEquals(55, l.args[1])
        val m = EditLabels.describe(DevelopSettings(), DevelopSettings(ev = 1.0, flip = true)) as UiText.Res
        assertEquals(R.string.hist_many, m.id); assertEquals(listOf(2), m.args)
    }
}

class JpegFinishTest {
    @Test fun exactSizeCropsToTheAspectThenResizes() {
        val (crop, size) = JpegFinish.target(4000, 3000, ExportOptions(exactW = 1080, exactH = 1350))!!
        assertEquals(1080 to 1350, size)
        assertEquals(2400, crop.width); assertEquals(3000, crop.height); assertEquals(800, crop.left)
    }

    @Test fun longSideOnlyShrinks() {
        assertEquals(2560 to 1920, JpegFinish.target(4000, 3000, ExportOptions(longSide = 2560))!!.second)
        assertEquals(null, JpegFinish.target(2000, 1500, ExportOptions(longSide = 2560)))
        assertEquals(null, JpegFinish.target(4000, 3000, ExportOptions()))
    }

    @Test fun presetsApplyOnlyOutputs() {
        val s = DevelopSettings(ev = 1.0)
        val r = PhotoExportPreset.BUILT_IN.first { it.id == "redes" }.applyTo(s)
        assertEquals(1.0, r.ev, 0.0); assertEquals(true, r.outJpegP3); assertEquals(false, r.outTiffLog); assertEquals(1350, r.export.exactH)
        assertEquals(true, PhotoExportPreset.BUILT_IN.first { it.id == "redes" }.matches(r))
    }
}
