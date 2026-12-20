package br.com.projetocamera.color

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CatalogTest {
    @Test
    fun catalogHasEveryLookAndCoringaIntensities() {
        val ids = LookCatalog.choices.map { it.id }
        assertEquals(1 + (LookCatalog.presets.looks.size - 1) + 3, ids.size)
        assertEquals(0.7, LookCatalog.default.intensity, 1e-12)
        assertEquals(ids.size, ids.toSet().size)
    }

    /** Base + "neutral" adjustment must stay close to the true Base (same tone, no look). */
    @Test
    fun adjustedBaseStaysCloseToBase() {
        val base = LookCatalog.choices.first { it.isBase }
        val (pureLook, pureBase) = LookCatalog.luts(base, 17, 2.4)
        assertTrue(pureLook === pureBase)
        val (adj, ref) = LookCatalog.luts(base, 17, 2.4, LookAdjust(sat = 1.000001))
        val d = (0 until adj.size * adj.size * adj.size).map { i ->
            val a = DoubleArray(3) { adj.data[i * 3 + it].toDouble() }
            val b = DoubleArray(3) { ref.data[i * 3 + it].toDouble() }
            TestData.deltaE(a, b)
        }.sorted()
        val mean = d.average(); val p50 = d[d.size / 2]
        TestData.report("Base ajustada (neutra) vs Base: ΔE médio %.3f, mediana %.3f, máx %.3f".format(mean, p50, d.last()))
        assertTrue(p50 < 1.0, "mediana ΔE $p50")
    }
}
