package br.com.projetocamera.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Height of an editing panel (P4.2): one active slider over the picture, medium, or tall. */
enum class PanelLevel { COLLAPSED, MEDIUM, EXPANDED }

/**
 * Editing panel of 3 heights that never hides the picture (P4.2): the handle moves it one level
 * per swipe (down = smaller), a tap goes between collapsed and medium; the height springs (or
 * snaps when the system reduces motion). Accessibility actions do the same as the gestures.
 */
@Composable
fun EditPanel(
    level: PanelLevel, onLevel: (PanelLevel) -> Unit, medium: Dp, expanded: Dp, modifier: Modifier = Modifier,
    collapsedContent: @Composable () -> Unit, content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val threshold = with(density) { 40.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val down = stringResource(R.string.ui_panel_down); val up = stringResource(R.string.ui_panel_up)
    val state = stringResource(when (level) { PanelLevel.COLLAPSED -> R.string.ui_panel_collapsed; PanelLevel.MEDIUM -> R.string.ui_panel_medium; PanelLevel.EXPANDED -> R.string.ui_panel_expanded })
    fun step(d: Int) { onLevel(PanelLevel.entries[(level.ordinal + d).coerceIn(0, 2)]) }
    val max by animateDpAsState(if (level == PanelLevel.EXPANDED) expanded else medium, animationSpec = motionSpec(), label = "painel")
    Surface(modifier.fillMaxWidth().testTag("painel_edicao").then(if (level == PanelLevel.COLLAPSED) Modifier else Modifier.heightIn(max = max)),
        color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column {
            Box(
                Modifier.fillMaxWidth().height(28.dp)
                    .pointerInput(level) {
                        detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
                            if (drag > threshold) step(-1) else if (drag < -threshold) step(+1)
                        }) { _, dy -> drag += dy }
                    }
                    .pointerInput(level) { detectTapGestures { onLevel(if (level == PanelLevel.COLLAPSED) PanelLevel.MEDIUM else PanelLevel.COLLAPSED) } }
                    .semantics {
                        contentDescription = if (level == PanelLevel.COLLAPSED) up else down
                        stateDescription = state
                        customActions = listOf(CustomAccessibilityAction(down) { step(-1); true }, CustomAccessibilityAction(up) { step(+1); true })
                    },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp))) }
            if (level == PanelLevel.COLLAPSED) collapsedContent() else content()
        }
    }
}

/** One adjustable control of a [ToolStrip]. */
data class Tool(
    val id: String, val label: String, val value: Float, val range: ClosedFloatingPointRange<Float>, val default: Float,
    val valueText: String, val onChange: (Float) -> Unit,
)

/**
 * Tools in a horizontal row and ONE large precision slider for the selected one (P4.2): the end
 * of the long scroll of sliders. Each chip shows its value; a dot-free chip means default.
 */
@Composable
fun ToolStrip(tools: List<Tool>, selected: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    if (tools.isEmpty()) return
    val cur = tools.firstOrNull { it.id == selected } ?: tools.first()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        ChipRow(null) {
            tools.forEach { t ->
                val changed = kotlin.math.abs(t.value - t.default) > 1e-6f
                FilterChip(t.id == cur.id, { onSelect(t.id) }, {
                    Text(if (changed) "${t.label} ${t.valueText}" else t.label, maxLines = 1)
                })
            }
        }
        LabeledSlider(cur.label, cur.value, cur.onChange, cur.range, cur.valueText, default = cur.default)
    }
}
