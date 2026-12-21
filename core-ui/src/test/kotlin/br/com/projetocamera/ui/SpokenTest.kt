package br.com.projetocamera.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTest {
    @Test fun signsAreSpoken() {
        assertEquals("mais 0,30 EV", spoken("+0,30 EV"))
        assertEquals("menos 1,00 EV", spoken("-1,00 EV"))
        assertEquals("menos 2", spoken("\u22122"))
        assertEquals("vezes 1,10", spoken("×1,10"))
        assertEquals("70%", spoken("70%"))
    }
}
