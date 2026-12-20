package br.com.projetocamera.probe.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import br.com.projetocamera.gl.ScopeData

/**
 * Histogram in scene stops (relative to 18% grey, -8..+8) and output-luma waveform.
 * Both come from the analysis pass (computed on the source signal, not the look).
 */
@Composable
fun ScopesView(data: ScopeData?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.weight(1f).height(96.dp)) {
                drawRect(Color(0xFF111111))
                // stop grid: every 2 stops; 0 = 18% grey highlighted
                for (s in -8..8 step 2) {
                    val x = (s + 8) / 16f * size.width
                    drawLine(if (s == 0) Color(0xFF7A7A7A) else Color(0xFF2A2A2A), Offset(x, 0f), Offset(x, size.height), 1f)
                }
                val h = data?.stopsHistogram ?: return@Canvas
                val bw = size.width / h.size
                for (i in h.indices) {
                    val v = h[i]
                    if (v <= 0f) continue
                    val stops = i * 16f / h.size - 8f
                    val c = when {
                        stops < -5.5f -> Color(0xFF6A3FB5)
                        stops > 5.4f -> Color(0xFFE53935)
                        stops > 4.4f -> Color(0xFFFDD835)
                        else -> Color(0xFFDDDDDD)
                    }
                    drawRect(c, Offset(i * bw, size.height * (1 - v)), Size(bw * 0.9f, size.height * v))
                }
            }
            Canvas(Modifier.weight(1f).height(96.dp)) {
                drawRect(Color(0xFF111111))
                for (k in 1..4) { val y = size.height * k / 5f; drawLine(Color(0xFF2A2A2A), Offset(0f, y), Offset(size.width, y), 1f) }
                val w = data?.waveform ?: return@Canvas
                val cw = size.width / w.size
                val lh = size.height / ScopeData.WAVE_LEVELS
                for (c in w.indices) for (l in w[c].indices) {
                    val v = w[c][l]
                    if (v < 0.01f) continue
                    drawRect(Color(0.35f, 1f, 0.45f, (v * 3f).coerceAtMost(1f)), Offset(c * cw, size.height - (l + 1) * lh), Size(cw, lh))
                }
            }
        }
        if (data != null) {
            Text(
                "Exposição mediana %+.1f stops vs cinza 18%% · estouro no sinal gravado %.1f%%".format(data.medianStops, data.clipFraction * 100),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
