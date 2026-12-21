package br.com.projetocamera.color

import java.io.ByteArrayInputStream
import java.io.StringWriter
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * P5.1: 10 000 bad inputs for the .cube parser and the preset importer (fixed seed): random
 * bytes, mutations of a valid file, truncations and giant claims. Only the parser's own error
 * (with a message) is allowed; never another exception, never out of memory.
 */
class FuzzTest {
    private val validCube: String = StringWriter().also { Lut3D.generate(5) { r, g, b, o -> o[0] = r; o[1] = g * 0.9; o[2] = b }.writeCube(it) }.toString()

    private fun mutate(rnd: Random, s: String): String {
        val b = StringBuilder(s)
        repeat(1 + rnd.nextInt(6)) {
            if (b.isEmpty()) return@repeat
            val i = rnd.nextInt(b.length)
            when (rnd.nextInt(6)) {
                0 -> b.setCharAt(i, (32 + rnd.nextInt(95)).toChar())
                1 -> b.deleteCharAt(i)
                2 -> b.insert(i, listOf("-", "1e308", "NaN", "\n", " ", "LUT_3D_SIZE 129\n", "LUT_1D_SIZE 65536\n", "DOMAIN_MIN 1 1 1\n", "\u0000", "99999999999")[rnd.nextInt(10)])
                3 -> b.setLength(i) // truncation
                4 -> b.append(b.substring(0, minOf(b.length, rnd.nextInt(200))))
                else -> b.replace(i, minOf(b.length, i + 8), "LUT_3D_SIZE ${rnd.nextInt(-5, 300)}")
            }
        }
        return b.toString()
    }

    private fun check(what: String, block: () -> Unit, allowed: (Throwable) -> Boolean, bad: MutableList<String>) {
        try { block() } catch (e: Throwable) {
            if (!allowed(e) || e.message.isNullOrBlank()) bad += "$what: ${e.javaClass.name}: ${e.message}"
        }
    }

    @Test fun cubeParserNeverThrowsLoose() {
        val rnd = Random(20261221)
        val bad = ArrayList<String>()
        val t0 = System.nanoTime()
        for (k in 0 until 10_000) {
            val input: ByteArray = when (k % 4) {
                0 -> ByteArray(rnd.nextInt(0, 2048)).also { rnd.nextBytes(it) }
                1, 2 -> mutate(rnd, validCube).toByteArray()
                else -> listOf("LUT_3D_SIZE 129\n", "LUT_1D_SIZE 65536\n0 0 0\n", "LUT_3D_SIZE 2\n" + "1e308 1e308 1e308\n".repeat(8), "TITLE \"" + "x".repeat(rnd.nextInt(1, 5000)),
                    "LUT_3D_SIZE 2\nLUT_1D_SIZE 2\n" + "0 0 0\n".repeat(10), "")[rnd.nextInt(6)].toByteArray()
            }
            check("cube #$k", { CubeParser.parse(ByteArrayInputStream(input)) }, { it is CubeParseException }, bad)
        }
        val s = (System.nanoTime() - t0) / 1e9
        assertTrue(bad.isEmpty(), "exceções soltas no parser .cube:\n" + bad.take(20).joinToString("\n"))
        assertTrue(s < 60, "10 000 casos em $s s")
    }

    @Test fun presetImportNeverThrowsLoose() {
        val rnd = Random(77)
        val lib = LutLibrary(Files.createTempDirectory("fuzzlib").toFile())
        val store = PresetStore(Files.createTempDirectory("fuzzpre").toFile().resolve("p.json"))
        val valid = store.export(UserPreset(id = "x", nome = "teste", lookId = "01", intensity = 0.7), lib)
        val bad = ArrayList<String>()
        for (k in 0 until 10_000) {
            val text = when (k % 3) {
                0 -> String(ByteArray(rnd.nextInt(0, 512)).also { rnd.nextBytes(it) }, Charsets.ISO_8859_1)
                else -> mutate(rnd, valid)
            }
            check("preset #$k", { store.import(text, lib) }, { it is kotlinx.serialization.SerializationException || it is IllegalArgumentException }, bad)
        }
        assertTrue(bad.isEmpty(), "exceções soltas no importador de presets:\n" + bad.take(20).joinToString("\n"))
    }
}
