package br.com.projetocamera.ui

import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

class JsonStoreTest {
    @Serializable data class P(val a: Int = 1, val b: String = "x")

    @Test
    fun persistsAndRestores() {
        val dir = Files.createTempDirectory("js").toFile()
        val f = File(dir, "p.json")
        val s1 = JsonStore(f, P.serializer(), P())
        assertEquals(P(), s1.value)
        s1.update { it.copy(a = 7) }
        s1.flush()
        val s2 = JsonStore(f, P.serializer(), P())
        assertEquals(P(7, "x"), s2.value)
    }

    @Test
    fun corruptFileFallsBackToDefault() {
        val dir = Files.createTempDirectory("js").toFile()
        val f = File(dir, "p.json").apply { writeText("{not json") }
        assertEquals(P(), JsonStore(f, P.serializer(), P()).value)
    }

    @Test
    fun unknownFieldsAreIgnored() {
        val dir = Files.createTempDirectory("js").toFile()
        val f = File(dir, "p.json").apply { writeText("""{"a":3,"novo":true}""") }
        assertEquals(P(3, "x"), JsonStore(f, P.serializer(), P()).value)
    }
}
