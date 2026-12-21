package br.com.projetocamera.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.abs
import kotlin.math.roundToInt

/** Shape drawn from a [Morph] between two Material shapes at [progress] (0..1). */
class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p: Path = morph.toPath(progress, Path())
        p.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(p)
    }
}

/** A Material shape badge that morphs from [from] to [to] when [active]. */
@Composable
fun MorphBadge(
    active: Boolean,
    modifier: Modifier = Modifier,
    from: RoundedPolygon = MaterialShapes.Cookie9Sided,
    to: RoundedPolygon = MaterialShapes.Clover4Leaf,
    color: Color = MaterialTheme.colorScheme.primaryContainer,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val morph = remember(from, to) { Morph(from, to) }
    val t by animateFloatAsState(if (active) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "morph")
    Box(modifier.clip(MorphShape(morph, t)).background(color), contentAlignment = Alignment.Center, content = content)
}

/**
 * Large entry card: the corners tighten and the badge morphs while pressed (expressive feedback).
 */
@Composable
fun MorphCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    from: RoundedPolygon = MaterialShapes.Cookie9Sided,
    to: RoundedPolygon = MaterialShapes.Clover4Leaf,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    trailing: @Composable (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 14.dp else 28.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corner")
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 88.dp),
        shape = RoundedCornerShape(corner),
        color = container,
        interactionSource = source,
    ) {
        Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
            MorphBadge(pressed, Modifier.size(56.dp), from, to) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f).padding(start = Spacing.l)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing?.invoke()
        }
    }
}

/**
 * Slider with label and value. Double tap resets to [default]; haptic tick at both ends and
 * when crossing the default.
 */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    modifier: Modifier = Modifier,
    default: Float = range.start.coerceAtLeast(0f).coerceAtMost(range.endInclusive),
    enabled: Boolean = true,
    steps: Int = 0,
    /** the finger left the slider (or a reset): one history step (v4 P2.2) */
    onValueChangeFinished: () -> Unit = {},
) {
    val view = LocalView.current
    var last by remember { mutableFloatStateOf(value) }
    val haptic = LocalHapticLevel.current
    fun tick() = Feel.tick(view, haptic)
    Column(
        modifier
            .fillMaxWidth()
            .pointerInput(default, enabled) { detectTapGestures(onDoubleTap = { if (enabled) { onValueChange(default); onValueChangeFinished(); tick() } }) }
            .semantics(mergeDescendants = false) { stateDescription = valueText },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            // visible reset when the value differs from its default (P2.3); double tap still works
            if (enabled && kotlin.math.abs(value - default) > 1e-6f) {
                val desc = stringResource(R.string.ui_reset_x, label)
                IconButton(onClick = { onValueChange(default); onValueChangeFinished(); tick() }) {
                    Icon(AppIcons.Undo, desc, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Slider(
            value = value.coerceIn(range),
            onValueChange = { v ->
                val crossed = (last - default) * (v - default) < 0f || (v == default && last != default)
                val edge = (v == range.start || v == range.endInclusive) && v != last
                if (crossed || edge) tick()
                last = v
                onValueChange(v)
            },
            valueRange = range,
            steps = steps,
            enabled = enabled,
            onValueChangeFinished = onValueChangeFinished,
            // P4.7: TalkBack reads "Exposição, mais 0,30 EV" instead of a bare percentage
            modifier = Modifier.semantics { contentDescription = label; stateDescription = spoken(valueText) },
        )
    }
}

/** Label + horizontally scrolling chips. */
@Composable
fun ChipRow(label: String?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (label != null) Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = Spacing.xs))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s), content = content)
    }
}

/** Grouping card used in every settings-like panel. */
@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    trailing?.invoke()
                }
            }
            content()
        }
    }
}

/** Tabs + animated content, used inside bottom sheets (Studio, Develop). */
@Composable
fun BottomSheetTabs(
    tabs: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    /** a dot on the tabs whose controls differ from their defaults (P2.3) */
    changed: List<Boolean> = emptyList(),
    content: @Composable (Int) -> Unit,
) {
    Column(modifier) {
        val changedDesc = stringResource(R.string.ui_tab_changed)
        PrimaryScrollableTabRow(selectedTabIndex = selected, edgePadding = Spacing.l, containerColor = Color.Transparent) {
            tabs.forEachIndexed { i, t ->
                val dot = changed.getOrElse(i) { false }
                Tab(selected = i == selected, onClick = { onSelect(i) },
                    modifier = if (dot) Modifier.semantics { stateDescription = changedDesc } else Modifier,
                    text = {
                        BadgedBox(badge = { if (dot) Badge(Modifier.size(6.dp)) }) { Text(t, maxLines = 1) }
                    })
            }
        }
        if (LocalReduceMotion.current) content(selected) else AnimatedContent(selected, label = "tabs") { content(it) }
    }
}

/** Friendly empty state with an optional action. */
@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    /** original line drawing (P4.6), shown instead of the icon badge */
    illustration: ImageVector? = null,
) {
    Column(modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        if (illustration != null) {
            Icon(illustration, null, Modifier.size(132.dp), tint = MaterialTheme.colorScheme.primary)
        } else if (icon != null) {
            MorphBadge(false, Modifier.size(96.dp), MaterialShapes.SoftBurst, MaterialShapes.Cookie12Sided) {
                Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) Button(onClick = onAction, modifier = Modifier.primaryAction()) { Text(actionLabel) }
    }
}

/** Small tag (RAW, LOG, 10-bit...). */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(modifier, shape = RoundedCornerShape(6.dp), color = color) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), maxLines = 1)
    }
}

/**
 * Circular dial for discrete values (ISO, shutter, WB): the selected value sits at the top of an
 * arc; drag sideways to turn it. One haptic tick per detent.
 */
@Composable
fun Dial(
    values: List<String>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val view = LocalView.current
    val measurer = rememberTextMeasurer()
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelMedium
    val valueStyle = MaterialTheme.typography.titleMedium
    var drag by remember { mutableFloatStateOf(0f) }
    val stepPx = 28f
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = dim)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(92.dp)
                .semantics { contentDescription = label; stateDescription = values.getOrElse(index) { "" } }
                .pointerInput(values.size, enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(onDragEnd = { drag = 0f }) { _, dx ->
                        drag -= dx
                        val steps = (drag / stepPx).toInt()
                        if (steps != 0) {
                            val n = (index + steps).coerceIn(0, values.lastIndex)
                            drag -= steps * stepPx
                            if (n != index) {
                                onIndexChange(n)
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                    }
                },
        ) {
            val cx = size.width / 2
            val r = size.width * 0.9f
            val cy = r + 30.dp.toPx()
            val degPerStep = 7f
            for (k in -8..8) {
                val i = index + k
                if (i !in values.indices) continue
                val a = k * degPerStep
                rotate(a, Offset(cx, cy)) {
                    val major = k == 0
                    drawLine(if (major) primary else dim, Offset(cx, cy - r), Offset(cx, cy - r + if (major) 18f else 10f), strokeWidth = if (major) 5f else 2.5f)
                }
            }
            val txt = measurer.measure(values.getOrElse(index) { "" }, valueStyle.copy(color = onSurface))
            drawText(txt, topLeft = Offset(cx - txt.size.width / 2f, cy - r + 24.dp.toPx()))
            if (index > 0) {
                val l = measurer.measure(values[index - 1], labelStyle.copy(color = dim))
                drawText(l, topLeft = Offset(cx - size.width * 0.28f - l.size.width / 2f, cy - r + 30.dp.toPx()))
            }
            if (index < values.lastIndex) {
                val l = measurer.measure(values[index + 1], labelStyle.copy(color = dim))
                drawText(l, topLeft = Offset(cx + size.width * 0.28f - l.size.width / 2f, cy - r + 30.dp.toPx()))
            }
            drawArc(dim.copy(alpha = 0.3f), 240f, 60f, false, Offset(cx - r, cy - r), Size(2 * r, 2 * r), style = Stroke(2f))
        }
    }
}

/** Drag a divider to compare two layers: left shows [before], right shows [after]. */
@Composable
fun BeforeAfterSplit(
    before: @Composable BoxScope.() -> Unit,
    after: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    initial: Float = 0.5f,
    beforeLabel: String? = null,
    afterLabel: String? = null,
) {
    var fraction by remember { mutableFloatStateOf(initial) }
    var width by remember { mutableIntStateOf(1) }
    Box(
        modifier
            .pointerInput(Unit) {
                width = size.width
                detectHorizontalDragGestures { _, dx -> fraction = (fraction + dx / size.width).coerceIn(0f, 1f) }
            },
    ) {
        Box(Modifier.fillMaxSize(), content = after)
        Box(Modifier.fillMaxSize().drawWithContent { clipRect(right = size.width * fraction) { this@drawWithContent.drawContent() } }, content = before)
        Box(
            Modifier
                .fillMaxHeight()
                .width(3.dp)
                .offset { androidx.compose.ui.unit.IntOffset((width * fraction).roundToInt() - 2, 0) }
                .background(Color.White.copy(alpha = 0.85f)),
        )
        if (beforeLabel != null) Tag(beforeLabel, Modifier.align(Alignment.TopStart).padding(Spacing.s))
        if (afterLabel != null) Tag(afterLabel, Modifier.align(Alignment.TopEnd).padding(Spacing.s))
    }
}

/** Tiny round icon button with a 48 dp target. */
@Composable
fun RoundIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, container: Color = MaterialTheme.colorScheme.surfaceContainerHighest) {
    Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = container, modifier = modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription, Modifier.size(22.dp)) }
    }
}

/** Value readout for overlays on dark previews. */
@Composable
fun OverlayText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Suppress("unused")
private fun Float.near(o: Float) = abs(this - o) < 1e-4f

@Composable
fun VSpace(h: androidx.compose.ui.unit.Dp = Spacing.m) = Spacer(Modifier.height(h))


/** Value text as it should be spoken (P4.7): "+0,30 EV" -> "mais 0,30 EV", "×1,10" -> "vezes 1,10". */
fun spoken(v: String): String = v.trim()
    .replace(Regex("^\\+"), "mais ").replace(Regex("^[-\u2212]"), "menos ").replace(Regex("^\u00d7"), "vezes ")
