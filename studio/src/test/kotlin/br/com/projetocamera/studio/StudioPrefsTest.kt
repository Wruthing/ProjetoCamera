package br.com.projetocamera.studio

import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.ui.AppJson
import org.junit.Assert.assertEquals
import org.junit.Test

class StudioPrefsTest {
    @Test
    fun defaultLookIsTheCatalogDefault() {
        assertEquals(LookCatalog.default.id, StudioPrefs().lookId)
        assertEquals(LookCatalog.default.intensity.toFloat(), StudioPrefs().intensity, 1e-6f)
    }

    @Test
    fun roundTripKeepsEverything() {
        val p = StudioPrefs(lookId = "05_Retrato_Pele", intensity = 0.4f, exposure = -0.7f, inputId = 1,
            adjust = LookAdjust(warm = 300.0, sat = 1.1), gamma = 2.2, view = 2, zebra = true, fps = 24000.0 / 1001, bitrate = 100, allIntra = true, tenBit = false, tab = 3)
        val back = AppJson.decodeFromString(StudioPrefs.serializer(), AppJson.encodeToString(StudioPrefs.serializer(), p))
        assertEquals(p, back)
    }
}
