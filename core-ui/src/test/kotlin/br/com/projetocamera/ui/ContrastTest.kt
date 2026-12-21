package br.com.projetocamera.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * P4.1: every text/background pair of every accent, light and dark, passes WCAG AA
 * (4.5:1 for text; 3:1 for the accent itself as a non-text component on the surface).
 */
class ContrastTest {
    private fun lum(c: Color): Double {
        val argb = c.toArgb()
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch((argb shr 16) and 0xff) + 0.7152 * ch((argb shr 8) and 0xff) + 0.0722 * ch(argb and 0xff)
    }
    private fun ratio(a: Color, b: Color): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

    @Test fun allPairsPassAA() {
        val bad = ArrayList<String>()
        for (accent in AccentColor.entries) for (dark in listOf(true, false)) {
            val s = schemeFor(accent, dark)
            val text = listOf(
                "onPrimary/primary" to (s.onPrimary to s.primary),
                "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
                "onSurface/surface" to (s.onSurface to s.surface),
                "onSurfaceVariant/surface" to (s.onSurfaceVariant to s.surface),
                "onSurfaceVariant/surfaceContainerLow" to (s.onSurfaceVariant to s.surfaceContainerLow),
                "onSurface/surfaceContainerHighest" to (s.onSurface to s.surfaceContainerHighest),
                "onBackground/background" to (s.onBackground to s.background),
                "onSecondaryContainer/secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
                "onTertiaryContainer/tertiaryContainer" to (s.onTertiaryContainer to s.tertiaryContainer),
                "onError/error" to (s.onError to s.error),
                "primary/surface (texto de destaque)" to (s.primary to s.surface),
            )
            for ((name, pair) in text) {
                val r = ratio(pair.first, pair.second)
                if (r < 4.5) bad += "${accent.name} ${if (dark) "escuro" else "claro"} $name = ${"%.2f".format(r)}"
            }
            val ui = ratio(s.outline, s.surface)
            if (ui < 3.0) bad += "${accent.name} ${if (dark) "escuro" else "claro"} outline/surface = ${"%.2f".format(ui)}"
        }
        assertTrue("pares abaixo de AA:\n" + bad.joinToString("\n"), bad.isEmpty())
    }
}
