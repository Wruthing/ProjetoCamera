package br.com.projetocamera.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RedactTest {
    @Test fun noFileNamesPathsOrUris() {
        val l = "2026-12-21 10:00:00 [export Viagem Maria.mp4] falhou em content://media/external/video/media/123 e /storage/emulated/0/DCIM/Camera/IMG_1.jpg"
        val r = Redact.line(l)
        assertFalse(r.contains("Maria.mp4")); assertFalse(r.contains("content://")); assertFalse(r.contains("DCIM")); assertFalse(r.contains("IMG_1"))
        assertEquals("2026-12-21 10:00:00 [photo.export] TiffFormatException: arquivo truncado", Redact.line("2026-12-21 10:00:00 [photo.export] TiffFormatException: arquivo truncado"))
    }
}
