package br.com.projetocamera.photo

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.BeforeAfterSplit
import br.com.projetocamera.ui.ChipRow
import br.com.projetocamera.ui.EmptyState
import br.com.projetocamera.ui.LabeledSlider
import br.com.projetocamera.ui.SectionCard
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.br
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Which panel tabs differ from their defaults (dot on the tab, P2.3). */
fun tabChanges(s: DevelopSettings, raw: Boolean): List<Boolean> {
    val d = DevelopSettings()
    val a = s.adjust
    val light = s.ev != 0.0 || s.kelvin != null || s.tint != 0.0 || s.picked != null || s.sharpen != d.sharpen || s.noise != d.noise ||
        s.mode != d.mode || s.recover != null || (!raw && (a.warm != 0.0 || a.tint != 0.0))
    val look = s.lookId != d.lookId || s.intensity != LookCatalog.byId(s.lookId).intensity || s.gamma != d.gamma
    val adjust = a.copy(warm = 0.0, tint = 0.0) != LookAdjust()
    val geometry = s.crop != d.crop || s.rotation != 0 || s.flip
    val outputs = s.withOutputsOf(d) != s
    return listOf(light, look, s.stack.isNotEmpty(), adjust, geometry, outputs)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorTopBar(
    vm: DevelopViewModel, ui: DevelopUi, onGallery: () -> Unit, onOpen: () -> Unit, onSamsung: () -> Unit, onQueue: () -> Unit,
    onHistory: () -> Unit, onPaste: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onGallery) { Icon(AppIcons.Gallery, stringResource(R.string.dev_open_gallery)) }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.dev_title), style = MaterialTheme.typography.titleLarge)
            if (ui.name.isNotEmpty()) Text(ui.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Desfazer: tap = one step; long press = the whole history (P2.2)
        val undoDesc = stringResource(R.string.dev_undo); val histDesc = stringResource(R.string.dev_history_open)
        Box(
            Modifier.size(48.dp).combinedClickable(enabled = ui.source != null, onClick = { vm.undo() }, onLongClick = onHistory, onLongClickLabel = histDesc)
                .semantics { contentDescription = undoDesc; customActions = listOf(CustomAccessibilityAction(histDesc) { onHistory(); true }) },
            contentAlignment = Alignment.Center,
        ) { Icon(AppIcons.Undo, null, tint = if (ui.canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline) }
        IconButton(onClick = { vm.redo() }, enabled = ui.canRedo) {
            Icon(AppIcons.Undo, stringResource(R.string.dev_redo), Modifier.graphicsLayer { scaleX = -1f })
        }
        IconButton(onClick = onOpen) { Icon(AppIcons.Add, stringResource(R.string.dev_import)) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(AppIcons.More, stringResource(R.string.dev_more)) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(stringResource(br.com.projetocamera.ui.R.string.log_import_photo)) }, { menu = false; onSamsung() }, leadingIcon = { Icon(AppIcons.Folder, null) })
                DropdownMenuItem({ Text(stringResource(R.string.dev_queue)) }, { menu = false; onQueue() }, leadingIcon = { Icon(AppIcons.Layers, null) })
                if (ui.source != null) {
                    DropdownMenuItem({ Text(stringResource(R.string.dev_history)) }, { menu = false; onHistory() })
                    DropdownMenuItem({ Text(stringResource(R.string.dev_copy)) }, { menu = false; vm.copyAdjustments() })
                    DropdownMenuItem({ Text(stringResource(R.string.hist_paste)) }, { menu = false; onPaste() }, enabled = ui.canPaste)
                    if (ui.batch.size > 1) DropdownMenuItem({ Text(stringResource(R.string.hist_sync)) }, { menu = false; vm.syncBatch() })
                    DropdownMenuItem({ Text(stringResource(R.string.hist_reset_all)) }, { menu = false; vm.resetAll() })
                }
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
fun PhotoArea(vm: DevelopViewModel, ui: DevelopUi, modifier: Modifier, onImport: () -> Unit) {
    var container by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.background(Color.Black).onSizeChanged { container = it }, contentAlignment = Alignment.Center) {
        when {
            ui.source == null -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                EmptyState(stringResource(R.string.dev_empty_title), stringResource(R.string.dev_empty_body), icon = AppIcons.Aperture,
                    actionLabel = stringResource(R.string.dev_import), onAction = onImport)
            }
            ui.after == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator(Modifier.size(64.dp)); Text(stringResource(R.string.dev_loading), color = Color.White)
            }
            else -> {
                val main = if (ui.showFalseColor) ui.falseColor ?: ui.after else ui.after
                var zoom by remember(ui.source) { mutableFloatStateOf(1f) }
                var pan by remember(ui.source) { mutableStateOf(Offset.Zero) }
                var node by remember { mutableStateOf(IntSize.Zero) }
                var hold by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                val longSide = maxOf(ui.width, ui.height).toFloat()
                // 100 % = one photo pixel per screen pixel (double tap, P2.5)
                val full = if (node.width > 0) (longSide / maxOf(node.width, node.height)).coerceAtLeast(1f) else 1f
                val maxZoom = maxOf(8f, full)
                val zoomState = rememberTransformableState { z, p, _ ->
                    zoom = (zoom * z).coerceIn(1f, maxZoom)
                    pan = if (zoom == 1f) Offset.Zero else pan + p
                }
                // detail of the visible area once the zoom rests (P2.1)
                LaunchedEffect(ui.source, ui.after) {
                    snapshotFlow { Triple(zoom, pan, node) }.debounce(400).collect { (z, p, n) ->
                        if (z < 1.5f || n.width == 0 || container.width == 0) { vm.clearDetail(); return@collect }
                        val cx = container.width / 2f; val cy = container.height / 2f
                        val nl = (container.width - n.width) / 2f; val nt = (container.height - n.height) / 2f
                        fun toNode(qx: Float, qy: Float) = ((cx + (qx - cx - p.x) / z - nl) / n.width) to ((cy + (qy - cy - p.y) / z - nt) / n.height)
                        val (l, t) = toNode(0f, 0f); val (r, b) = toNode(container.width.toFloat(), container.height.toFloat())
                        vm.renderDetail(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
                    }
                }
                val zoomMod = Modifier.transformable(zoomState).graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
                val ratio = main.width.toFloat() / main.height.coerceAtLeast(1)
                if (ui.compare && ui.before != null) {
                    BeforeAfterSplit(
                        before = { Image(ui.before, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) },
                        after = { Image(main, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) },
                        modifier = Modifier.fillMaxSize().then(zoomMod),
                        beforeLabel = stringResource(if (ui.beforeIsOriginal) R.string.dev_before_original else R.string.dev_before), afterLabel = stringResource(R.string.dev_after),
                    )
                } else {
                    val holdHint = stringResource(R.string.dev_hold_original)
                    Box(Modifier.fillMaxSize().then(zoomMod), contentAlignment = Alignment.Center) {
                        BoxWithConstraints(
                            Modifier.aspectRatio(ratio).onSizeChanged { node = it }
                                .semantics { contentDescription = ui.name; customActions = listOf(CustomAccessibilityAction(holdHint) { vm.toggleCompare(); true }) }
                                .pointerInput(ui.source, ui.eyedropper, ui.greyReader, full) {
                                    detectTapGestures(
                                        // hold = the original (P2.5); a short delay leaves taps and double taps alone
                                        onPress = {
                                            val j = scope.launch { delay(250); hold = true }
                                            tryAwaitRelease(); j.cancel(); hold = false
                                        },
                                        onDoubleTap = { o ->
                                            if (zoom > 1.01f) { zoom = 1f; pan = Offset.Zero } else {
                                                zoom = full.coerceAtLeast(2f)
                                                val c = Offset(size.width / 2f, size.height / 2f)
                                                pan = (o - c) * (1f - zoom)
                                            }
                                        },
                                        onTap = { o ->
                                            val nx = o.x / size.width; val ny = o.y / size.height
                                            if (ui.eyedropper) vm.pick(nx, ny) else if (ui.greyReader) vm.readLog(nx, ny)
                                        },
                                    )
                                },
                            contentAlignment = Alignment.TopStart,
                        ) {
                            val shown = if (hold) ui.before ?: main else main
                            Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            val d = ui.detail
                            if (d != null && !hold && !ui.showFalseColor) {
                                val w = maxWidth; val h = maxHeight
                                val density = LocalDensity.current
                                Image(d.image, null, contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.width(w * (d.right - d.left)).height(h * (d.bottom - d.top))
                                        .offset { with(density) { IntOffset((w * d.left).roundToPx(), (h * d.top).roundToPx()) } })
                            }
                            if (ui.showClipping && !hold) ui.clipping?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                        }
                    }
                }
                Row(Modifier.align(Alignment.TopEnd).padding(Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    FilledTonalIconToggleButton(ui.compare, { vm.toggleCompare() }) { Icon(AppIcons.Compare, stringResource(R.string.dev_compare)) }
                    FilledTonalIconToggleButton(ui.showFalseColor, { vm.toggleFalseColor() }) { Icon(AppIcons.Grid, stringResource(R.string.dev_false_color)) }
                    FilledTonalIconToggleButton(ui.showClipping, { vm.toggleClipping() }) { Icon(AppIcons.Flash, stringResource(R.string.dev_clipping)) }
                    FilledTonalIconToggleButton(ui.greyReader, { vm.toggleGreyReader() }) { Icon(AppIcons.Search, stringResource(R.string.dev_grey_reader)) }
                }
                Column(Modifier.align(Alignment.TopStart).padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    val badge = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp)
                    if (ui.refining || ui.rendering) Text(stringResource(R.string.dev_refining), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = badge)
                    if (ui.eyedropper) Text(stringResource(R.string.dev_eyedropper_active), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = badge)
                    if (ui.greyReader) Text(ui.logReading?.let { stringResource(R.string.dev_log_reading, it.br(1)) } ?: stringResource(R.string.dev_grey_reader_active),
                        color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = badge)
                }
            }
        }
    }
}

/** Collapsed panel (P2.5): a handle and the slider of the last tab used, over the photo. */
@Composable
fun CollapsedControl(vm: DevelopViewModel, s: DevelopSettings, tab: Int) {
    when (tab) {
        1, 2 -> LabeledSlider(stringResource(R.string.dev_intensity), s.intensity.toFloat(), { v -> vm.update { it.copy(intensity = v.toDouble()) } }, 0f..1f,
            "${(s.intensity * 100).roundToInt()}%", default = LookCatalog.byId(s.lookId).intensity.toFloat())
        3 -> LabeledSlider(stringResource(R.string.dev_adj_sat), s.adjust.sat.toFloat(), { v -> vm.update { it.copy(adjust = it.adjust.copy(sat = v.toDouble())) } }, 0.5f..1.5f,
            "×${s.adjust.sat.br(2)}", default = 1f)
        else -> LabeledSlider(stringResource(R.string.dev_ev), s.ev.toFloat(), { v -> vm.update { it.copy(ev = v.toDouble()) } }, -4f..4f,
            "${if (s.ev >= 0) "+" else ""}${s.ev.br(2)} EV", default = 0f)
    }
}

/** The handle of the panel: drag down to collapse, up to reopen (P2.5); tap toggles. */
@Composable
fun PanelHandle(collapsed: Boolean, onCollapse: (Boolean) -> Unit) {
    val density = LocalDensity.current
    val threshold = with(density) { 40.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val desc = stringResource(if (collapsed) R.string.dev_expand else R.string.dev_collapse)
    Box(
        Modifier.fillMaxWidth().height(28.dp)
            .pointerInput(collapsed) {
                detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
                    if (drag > threshold) onCollapse(true) else if (drag < -threshold) onCollapse(false)
                }) { _, dy -> drag += dy }
            }
            .pointerInput(collapsed) { detectTapGestures { onCollapse(!collapsed) } }
            .semantics { contentDescription = desc; customActions = listOf(CustomAccessibilityAction(desc) { onCollapse(!collapsed); true }) },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
    }
}

@Composable
fun HistorySheet(ui: DevelopUi, onJump: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(stringResource(R.string.dev_history), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Spacing.l))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            itemsIndexed(ui.historyLabels, key = { i, _ -> i }, contentType = { _, _ -> "passo" }) { i, label ->
                ListItem(
                    headlineContent = { Text(label, color = if (i == ui.historyIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                    leadingContent = { Text("${i + 1}", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.combinedClickableCompat { onJump(i) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

@Composable
fun PasteDialog(onPaste: (Set<AdjustGroup>) -> Unit, onDismiss: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(AdjustGroup.DEFAULT_COPY.map { it.name }.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dev_paste_title)) },
        text = {
            Column {
                AdjustGroup.entries.forEach { g ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(g.name in chosen, { b -> chosen = if (b) chosen + g.name else chosen - g.name })
                        Text(stringResource(g.label))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPaste(chosen.map { AdjustGroup.valueOf(it) }.toSet()); onDismiss() }) { Text(stringResource(R.string.hist_paste)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dev_cancel)) } },
    )
}

/** Export presets and the JPEG finishing (P2.6). */
@Composable
fun ExportPresetsSection(vm: DevelopViewModel, s: DevelopSettings) {
    val mine by vm.presets.state.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    ChipRow(stringResource(R.string.preset_title)) {
        (PhotoExportPreset.BUILT_IN + mine).forEach { p ->
            val label = PhotoExportPreset.label(p.id)?.let { stringResource(it) } ?: p.nome
            FilterChip(p.matches(s), { vm.applyPreset(p) }, { Text(label) },
                trailingIcon = if (PhotoExportPreset.label(p.id) == null) ({
                    Icon(AppIcons.Close, stringResource(R.string.preset_delete), Modifier.size(18.dp).pointerInput(p.id) { detectTapGestures { vm.deletePreset(p.id) } })
                }) else null)
        }
    }
    TextButton(onClick = { naming = true }) { Text(stringResource(R.string.preset_save)) }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { naming = false }, title = { Text(stringResource(R.string.preset_save)) },
            text = { OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.preset_name)) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.savePreset(name); naming = false }, enabled = name.isNotBlank()) { Text(stringResource(R.string.preset_save)) } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.dev_cancel)) } })
    }
    val o = s.export
    fun set(f: (ExportOptions) -> ExportOptions) = vm.update { it.copy(export = f(it.export)) }
    SectionCard(stringResource(R.string.exp_size)) {
        ChipRow(null) {
            FilterChip(o.longSide == null && o.exactW == null, { set { it.copy(longSide = null, exactW = null, exactH = null) } }, { Text(stringResource(R.string.exp_size_original)) })
            listOf(4096, 2560, 2048, 1080).forEach { px -> FilterChip(o.longSide == px && o.exactW == null, { set { it.copy(longSide = px, exactW = null, exactH = null) } }, { Text("$px") }) }
            FilterChip(o.exactW == 1080 && o.exactH == 1350, { set { it.copy(longSide = null, exactW = 1080, exactH = 1350) } }, { Text(stringResource(R.string.exp_size_exact, 1080, 1350)) })
        }
        LabeledSlider(stringResource(R.string.exp_quality), o.jpegQuality.toFloat(), { v -> set { it.copy(jpegQuality = v.roundToInt()) } }, 70f..100f, "${o.jpegQuality}", default = 95f)
        OutlinedTextField(o.watermark, { t -> set { it.copy(watermark = t.take(60)) } }, label = { Text(stringResource(R.string.exp_watermark)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.exp_strip_location), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(o.stripLocation, { b -> set { it.copy(stripLocation = b) } })
        }
        Text(stringResource(R.string.exp_no_location), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ScopesSection(ui: DevelopUi) {
    ui.scopes?.let {
        Text(stringResource(R.string.dev_scopes), style = MaterialTheme.typography.labelLarge)
        br.com.projetocamera.probe.ui.ScopesView(it, Modifier.fillMaxWidth())
    }
}
