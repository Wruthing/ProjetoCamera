package br.com.projetocamera.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Simple line illustrations of the empty states (P4.6), drawn for this app (no third-party art).
 * Single colour (tinted by the caller), 96×96 viewport, 3 px strokes.
 */
object Illustrations {
    private fun line(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 160.dp, 160.dp, 96f, 96f).path(
            stroke = SolidColor(Color.Black), strokeLineWidth = 3f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
        ).build()

    /** A film strip with a play mark (Estúdio). */
    val Film: ImageVector by lazy {
        line("filme") {
            moveTo(16f, 24f); lineTo(80f, 24f); lineTo(80f, 72f); lineTo(16f, 72f); close()
            for (x in listOf(22f, 34f, 46f, 58f, 70f)) { moveTo(x, 29f); lineTo(x + 4f, 29f); moveTo(x, 67f); lineTo(x + 4f, 67f) }
            moveTo(42f, 39f); lineTo(58f, 48f); lineTo(42f, 57f); close()
        }
    }

    /** A photo frame with a sun over two hills (Fotos). */
    val Photo: ImageVector by lazy {
        line("foto") {
            moveTo(14f, 20f); lineTo(82f, 20f); lineTo(82f, 76f); lineTo(14f, 76f); close()
            moveTo(18f, 70f); lineTo(38f, 46f); lineTo(52f, 60f); lineTo(62f, 50f); lineTo(78f, 70f)
            moveTo(68f, 34f); arcToRelative(6f, 6f, 0f, true, true, -12f, 0f); arcToRelative(6f, 6f, 0f, true, true, 12f, 0f)
        }
    }

    /** A small grid of tiles, one taller (Galeria). */
    val Grid: ImageVector by lazy {
        line("grade") {
            moveTo(14f, 16f); lineTo(42f, 16f); lineTo(42f, 52f); lineTo(14f, 52f); close()
            moveTo(50f, 16f); lineTo(82f, 16f); lineTo(82f, 38f); lineTo(50f, 38f); close()
            moveTo(50f, 46f); lineTo(82f, 46f); lineTo(82f, 80f); lineTo(50f, 80f); close()
            moveTo(14f, 60f); lineTo(42f, 60f); lineTo(42f, 80f); lineTo(14f, 80f); close()
        }
    }

    /** An isometric cube (LUT library). */
    val Cube: ImageVector by lazy {
        line("cubo") {
            moveTo(48f, 14f); lineTo(80f, 30f); lineTo(80f, 66f); lineTo(48f, 82f); lineTo(16f, 66f); lineTo(16f, 30f); close()
            moveTo(16f, 30f); lineTo(48f, 46f); lineTo(80f, 30f)
            moveTo(48f, 46f); lineTo(48f, 82f)
            moveTo(32f, 38f); lineTo(32f, 74f); moveTo(64f, 38f); lineTo(64f, 74f)
        }
    }
}
