package br.com.projetocamera.ui

import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditHistoryTest {
    @Serializable data class S(val ev: Double = 0.0, val look: String = "a")

    @Test fun undoRedoAndBranching() {
        val h = EditHistory<S>()
        h.reset("Abrir", S())
        assertFalse(h.canUndo)
        h.push("Exposição +0,3 EV", S(0.3))
        h.push("Look B", S(0.3, "b"))
        assertEquals(S(0.3), h.undo())
        assertEquals(S(), h.undo())
        assertNull(h.undo())
        assertEquals(S(0.3), h.redo())
        // a new step after undo drops the redo branch
        h.push("Exposição +1 EV", S(1.0))
        assertFalse(h.canRedo)
        assertEquals(listOf("Abrir", "Exposição +0,3 EV", "Exposição +1 EV"), h.labels())
    }

    @Test fun equalStateIsNotAStep() {
        val h = EditHistory<S>(); h.reset("Abrir", S())
        assertFalse(h.push("nada", S()))
        assertEquals(1, h.size)
    }

    @Test fun limitKeepsTheNewest() {
        val h = EditHistory<S>(limit = 100); h.reset("Abrir", S())
        for (i in 1..150) h.push("passo $i", S(i.toDouble()))
        assertEquals(100, h.size)
        assertEquals("passo 150", h.labels().last())
        assertEquals("passo 51", h.labels().first())
        var n = 0; while (h.undo() != null) n++
        assertEquals(99, n)
    }

    @Test fun snapshotRoundTripThroughJson() {
        val h = EditHistory<S>(); h.reset("Abrir", S())
        h.push("A", S(1.0)); h.push("B", S(2.0)); h.undo()
        val ser = EditHistory.snapshotSerializer(S.serializer())
        val json = AppJson.encodeToString(ser, h.snapshot())
        val h2 = EditHistory<S>(); h2.restore(AppJson.decodeFromString(ser, json))
        assertEquals(h.labels(), h2.labels())
        assertEquals(S(1.0), h2.current)
        assertTrue(h2.canRedo)
        assertEquals(S(2.0), h2.redo())
    }

    @Test fun jumpToAnEntry() {
        val h = EditHistory<S>(); h.reset("Abrir", S())
        h.push("A", S(1.0)); h.push("B", S(2.0))
        assertEquals(S(), h.jumpTo(0))
        assertTrue(h.canRedo)
    }
}
