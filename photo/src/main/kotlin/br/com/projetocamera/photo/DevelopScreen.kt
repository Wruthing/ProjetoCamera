package br.com.projetocamera.photo

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.image.OutputSpace
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.BeforeAfterSplit
import br.com.projetocamera.ui.BottomSheetTabs
import br.com.projetocamera.ui.ChipRow
import br.com.projetocamera.ui.EmptyState
import br.com.projetocamera.ui.LabeledSlider
import br.com.projetocamera.ui.OpenCameraFolder
import br.com.projetocamera.ui.SectionCard
import br.com.projetocamera.ui.EditPanel
import br.com.projetocamera.ui.PanelLevel
import br.com.projetocamera.ui.Tool
import br.com.projetocamera.ui.ToolStrip
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.UiText
import br.com.projetocamera.ui.br
import br.com.projetocamera.ui.luts.LutLibraryContent
import br.com.projetocamera.ui.luts.LutRepo
import br.com.projetocamera.ui.luts.StackEditor
import br.com.projetocamera.ui.luts.StackLabels
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun DevelopScreen(vm: DevelopViewModel, onOpenGallery: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u: List<Uri> -> vm.openMany(u) }
    val samsung = rememberLauncherForActivityResult(OpenCameraFolder()) { u: List<Uri> -> vm.openMany(u) }
    var tab by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    var queueOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var pasteOpen by remember { mutableStateOf(false) }
    var level by rememberSaveable { mutableStateOf(PanelLevel.MEDIUM) }
    // selected tool of each tab (P4.2), kept across rotation
    var tools by rememberSaveable { mutableStateOf(mapOf<String, String>()) }
    LaunchedEffect(ui.message) { ui.message?.let { snack.showSnackbar(it.resolve(ctx)); vm.clearMessage() } }
    // "Zerar tudo" can be undone for 8 s (P2.3)
    val resetMsg = stringResource(R.string.dev_reset_done); val undoLabel = stringResource(R.string.dev_undo)
    LaunchedEffect(ui.resetUndo) {
        if (ui.resetUndo == null) return@LaunchedEffect
        val r = kotlinx.coroutines.withTimeoutOrNull(8_000) {
            snack.showSnackbar(resetMsg, actionLabel = undoLabel, duration = androidx.compose.material3.SnackbarDuration.Indefinite)
        }
        if (r == null) snack.currentSnackbarData?.dismiss()
        if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) vm.undoReset() else vm.clearResetUndo()
    }
    val showMessages: (List<UiText>) -> Unit = { m -> scope.launch { m.forEach { snack.showSnackbar(it.resolve(ctx)) } } }
    val openPicker = { picker.launch(arrayOf("image/*", "application/octet-stream")) }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val wide = maxWidth > maxHeight && maxWidth >= 600.dp
        val panelMax = maxHeight * 0.48f
        val panelTall = maxHeight * 0.72f
        val imageArea: @Composable (Modifier) -> Unit = { m -> PhotoArea(vm, ui, m, onImport = openPicker) }
        val tabs = listOf(R.string.dev_tab_light, R.string.dev_tab_color, R.string.dev_tab_detail, R.string.dev_tab_look, R.string.dev_tab_crop, R.string.dev_tab_out).map { stringResource(it) }
        val changed = tabChanges(s, ui.kind == InputKind.DNG)
        val pick: (String) -> Unit = { id -> tools = tools + (tab.toString() to id) }
        val panels: @Composable (Int) -> Unit = { i ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.l).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                val sel = tools[i.toString()]
                when (i) {
                    0 -> LightPanel(vm, s, ui, sel, pick)
                    1 -> ColorPanel(vm, s, ui, sel, pick)
                    2 -> DetailPanel(vm, s, sel, pick)
                    3 -> { LookPanelPhoto(vm, s, ui); LutsPanelPhoto(vm, s, showMessages) }
                    4 -> CropPanel(vm, s)
                    else -> OutputPanel(vm, s, ui)
                }
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            EditorTopBar(vm, ui, onGallery = onOpenGallery, onOpen = openPicker, onSamsung = { samsung.launch(arrayOf("image/*")) },
                onQueue = { queueOpen = true }, onHistory = { historyOpen = true }, onPaste = { pasteOpen = true })
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    imageArea(Modifier.weight(1.3f).fillMaxHeight())
                    Surface(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        BottomSheetTabs(tabs, tab, { tab = it }, changed = changed) { panels(it) }
                    }
                }
            } else {
                imageArea(Modifier.fillMaxWidth().weight(1f))
                EditPanel(level, { level = it }, medium = panelMax, expanded = panelTall,
                    collapsedContent = {
                        // the photo takes the screen; only the active slider stays (P2.5 / P4.2)
                        Column(Modifier.padding(horizontal = Spacing.l).padding(bottom = Spacing.s).navigationBarsPadding()) { if (ui.source != null) CollapsedControl(vm, s, ui, tab, tools[tab.toString()]) }
                    },
                ) { BottomSheetTabs(tabs, tab, { tab = it }, changed = changed) { panels(it) } }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
    }
    if (historyOpen) HistorySheet(ui, onJump = { vm.jumpTo(it) }, onDismiss = { historyOpen = false })
    if (pasteOpen) PasteDialog(onPaste = vm::pasteAdjustments, onDismiss = { pasteOpen = false })
    if (queueOpen) {
        ModalBottomSheet(onDismissRequest = { queueOpen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { DevelopQueueList() }
    }
}

@Composable
private fun LightPanel(vm: DevelopViewModel, s: DevelopSettings, ui: DevelopUi, sel: String?, onSel: (String) -> Unit) {
    ui.kind?.let {
        Text(stringResource(R.string.dev_input, stringResource(when (it) {
            InputKind.DNG -> R.string.dev_input_dng; InputKind.LOG_TIFF -> R.string.dev_input_log; InputKind.DISPLAY -> R.string.dev_input_display
            InputKind.ULTRA_HDR -> R.string.dev_input_uhdr; InputKind.TIFF_RGB -> R.string.dev_input_tiff
        })), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(if (ui.realLog) R.string.dev_log_real else R.string.dev_log_pseudo), style = MaterialTheme.typography.labelSmall,
            color = if (ui.realLog) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary)
    }
    ui.warnings.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
    if (ui.batch.size > 1) BatchRow(vm, ui)
    if (ui.kind != null) ModeRow(vm, s, ui)
    ToolStrip(lightTools(vm, s, ui), sel, onSel)
    if (ui.kind != null && !ui.realLog && !(ui.directAllowed && s.mode == PhotoMode.DIRECT))
        Text(stringResource(R.string.dev_recover_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ScopesSection(ui)
}

/** Luz (P4.2): exposure first, then "Recuperar realces" when it applies. */
@Composable
fun lightTools(vm: DevelopViewModel, s: DevelopSettings, ui: DevelopUi): List<Tool> = buildList {
    add(Tool("ev", stringResource(R.string.dev_ev), s.ev.toFloat(), -4f..4f, 0f, "${if (s.ev >= 0) "+" else ""}${s.ev.br(2)} EV") { v -> vm.update { it.copy(ev = v.toDouble()) } })
    if (ui.kind != null && !ui.realLog && !(ui.directAllowed && s.mode == PhotoMode.DIRECT)) {
        val r = (s.recover ?: ui.autoRecover).toFloat()
        add(Tool("recover", stringResource(R.string.dev_recover), r, 0f..1f, ui.autoRecover.toFloat(),
            if (r <= 0f) stringResource(R.string.dev_recover_off) else "${(r * 100).roundToInt()}%") { v -> vm.update { it.copy(recover = v.toDouble()) } })
    }
}

/** Cor (P4.2): white balance and the colour adjustments. */
@Composable
fun colorTools(vm: DevelopViewModel, s: DevelopSettings, ui: DevelopUi): List<Tool> = buildList {
    if (ui.kind == InputKind.DNG) {
        val k = s.kelvin?.toFloat() ?: 5500f
        add(Tool("kelvin", stringResource(R.string.dev_kelvin), k, 2000f..12000f, 5500f,
            if (s.kelvin == null && s.picked == null) stringResource(R.string.dev_kelvin_as_shot) else "${k.roundToInt()} K") { v -> vm.update { it.copy(kelvin = v.toDouble(), picked = null) } })
        add(Tool("tint", stringResource(R.string.dev_tint), s.tint.toFloat(), -2f..2f, 0f, s.tint.br(2)) { v -> vm.update { it.copy(tint = v.toDouble()) } })
    } else {
        add(Tool("kelvin", stringResource(R.string.dev_kelvin), s.adjust.warm.toFloat(), -1500f..1500f, 0f, "${if (s.adjust.warm >= 0) "+" else ""}${s.adjust.warm.toInt()} K") { v -> vm.update { it.copy(adjust = it.adjust.copy(warm = v.toDouble())) } })
        add(Tool("tint", stringResource(R.string.dev_tint), s.adjust.tint.toFloat(), -0.02f..0.02f, 0f, s.adjust.tint.br(3)) { v -> vm.update { it.copy(adjust = it.adjust.copy(tint = v.toDouble())) } })
    }
    val a = s.adjust
    add(Tool("sat", stringResource(R.string.dev_adj_sat), a.sat.toFloat(), 0.5f..1.5f, 1f, "×${a.sat.br(2)}") { v -> vm.update { it.copy(adjust = it.adjust.copy(sat = v.toDouble())) } })
    add(Tool("contrast", stringResource(R.string.dev_adj_contrast), a.contrast.toFloat(), 0.85f..1.15f, 1f, "×${a.contrast.br(2)}") { v -> vm.update { it.copy(adjust = it.adjust.copy(contrast = v.toDouble())) } })
    add(Tool("highlights", stringResource(R.string.dev_adj_highlights), a.highlight.toFloat(), 0.5f..2f, 1f, "×${a.highlight.br(2)}") { v -> vm.update { it.copy(adjust = it.adjust.copy(highlight = v.toDouble())) } })
    add(Tool("skin", stringResource(R.string.dev_adj_skin), a.skin.toFloat(), 0f..1.5f, 1f, "×${a.skin.br(2)}") { v -> vm.update { it.copy(adjust = it.adjust.copy(skin = v.toDouble())) } })
    add(Tool("sky", stringResource(R.string.dev_adj_sky), a.sky.toFloat(), 0.7f..1.3f, 1f, "×${a.sky.br(2)}") { v -> vm.update { it.copy(adjust = it.adjust.copy(sky = v.toDouble())) } })
}

/** Detalhe (P4.2). */
@Composable
fun detailTools(vm: DevelopViewModel, s: DevelopSettings): List<Tool> = listOf(
    Tool("sharpen", stringResource(R.string.dev_sharpen), s.sharpen.toFloat(), 0f..1f, 0.2f, "${(s.sharpen * 100).roundToInt()}%") { v -> vm.update { it.copy(sharpen = v.toDouble()) } },
    Tool("noise", stringResource(R.string.dev_noise), s.noise.toFloat(), 0f..1f, 0.2f, "${(s.noise * 100).roundToInt()}%") { v -> vm.update { it.copy(noise = v.toDouble()) } },
)

@Composable
private fun ColorPanel(vm: DevelopViewModel, s: DevelopSettings, ui: DevelopUi, sel: String?, onSel: (String) -> Unit) {
    ToolStrip(colorTools(vm, s, ui), sel, onSel)
    if (ui.kind == InputKind.DNG) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            OutlinedButton(onClick = { vm.toggleEyedropper() }) { Text(stringResource(R.string.dev_eyedropper)) }
            if (s.kelvin != null || s.picked != null) TextButton(onClick = { vm.update { it.copy(kelvin = null, tint = 0.0, picked = null) } }) { Text(stringResource(R.string.dev_wb_reset)) }
        }
    } else Text(stringResource(R.string.dev_eyedropper_raw_only), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DetailPanel(vm: DevelopViewModel, s: DevelopSettings, sel: String?, onSel: (String) -> Unit) {
    ToolStrip(detailTools(vm, s), sel, onSel)
    Text(stringResource(R.string.dev_detail_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun BatchRow(vm: DevelopViewModel, ui: DevelopUi) {
    Text(pluralStringResource(R.plurals.dev_batch, ui.batch.size, ui.batch.size), style = MaterialTheme.typography.labelLarge)
    ChipRow(null) {
        ui.batch.forEachIndexed { i, u -> FilterChip(u == ui.source, { if (u != ui.source) vm.open(u) }, { Text("${i + 1}") }) }
    }
}

@Composable
private fun ModeRow(vm: DevelopViewModel, s: DevelopSettings, ui: DevelopUi) {
    ChipRow(stringResource(R.string.dev_mode)) {
        FilterChip(s.mode == PhotoMode.LOG_LUT || !ui.directAllowed, { vm.update { it.copy(mode = PhotoMode.LOG_LUT) } }, { Text(stringResource(R.string.dev_mode_log)) })
        FilterChip(s.mode == PhotoMode.DIRECT && ui.directAllowed, { vm.update { it.copy(mode = PhotoMode.DIRECT) } }, { Text(stringResource(R.string.dev_mode_direct)) }, enabled = ui.directAllowed)
    }
    Text(stringResource(when {
        !ui.directAllowed -> R.string.dev_mode_direct_unavailable
        s.mode == PhotoMode.DIRECT -> R.string.dev_mode_direct_hint
        else -> R.string.dev_mode_log_hint
    }), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LookPanelPhoto(vm: DevelopViewModel, s: DevelopSettings, ui: DevelopUi) {
    if (ui.directAllowed && s.mode == PhotoMode.DIRECT) {
        Text(stringResource(R.string.dev_look_direct), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
        return
    }
    val presets by LutRepo.presets.collectAsStateWithLifecycle()
    if (presets.isNotEmpty()) ChipRow(stringResource(R.string.dev_tab_look)) {
        presets.forEach { p -> FilterChip(false, { vm.restore(p) }, { Text(p.nome) }) }
    }
    ChipRow(null) {
        LookCatalog.choices.forEach { c -> FilterChip(c.id == s.lookId, { vm.update { it.copy(lookId = c.id, intensity = c.intensity) } }, { Text(c.nome) }) }
    }
    LabeledSlider(stringResource(R.string.dev_intensity), s.intensity.toFloat(), { v -> vm.update { it.copy(intensity = v.toDouble()) } }, 0f..1f,
        "${(s.intensity * 100).roundToInt()}%", default = LookCatalog.byId(s.lookId).intensity.toFloat())
    ChipRow(null) {
        FilterChip(s.gamma == 2.2, { vm.update { it.copy(gamma = 2.2) } }, { Text(stringResource(R.string.dev_gamma_22)) })
        FilterChip(s.gamma == 2.4, { vm.update { it.copy(gamma = 2.4) } }, { Text(stringResource(R.string.dev_gamma_24)) })
    }
}

@Composable
private fun LutsPanelPhoto(vm: DevelopViewModel, s: DevelopSettings, onMessages: (List<UiText>) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    StackEditor(
        s.stack, { st -> vm.update { it.copy(stack = st.take(3)) } }, { picking = true },
        StackLabels(stringResource(R.string.dev_luts_add), stringResource(R.string.dev_luts_remove), stringResource(R.string.dev_luts_reorder),
            stringResource(R.string.dev_luts_up), stringResource(R.string.dev_luts_down), stringResource(R.string.dev_luts_intensity)),
    )
    if (picking) ModalBottomSheet(onDismissRequest = { picking = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LutLibraryContent(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = Spacing.l), pickMode = true,
            onPick = { l -> vm.update { it.copy(stack = (it.stack + br.com.projetocamera.color.StackEntry(l.id, l.intensidadePadrao)).take(3)) }; picking = false },
            onMessages = onMessages)
    }
}


@Composable
private fun CropPanel(vm: DevelopViewModel, s: DevelopSettings) {
    ChipRow(stringResource(R.string.dev_tab_crop)) {
        listOf(CropAspect.ORIGINAL to R.string.dev_crop_original, CropAspect.QUADRADO to R.string.dev_crop_square, CropAspect.RETRATO_4_5 to R.string.dev_crop_45,
            CropAspect.FOTO_3_2 to R.string.dev_crop_32, CropAspect.WIDE_16_9 to R.string.dev_crop_169).forEach { (c, l) ->
            FilterChip(s.crop == c, { vm.update { it.copy(crop = c) } }, { Text(stringResource(l)) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        OutlinedButton(onClick = { vm.update { it.copy(rotation = (it.rotation + 1) % 4) } }) { Text(stringResource(R.string.dev_rotate)) }
        FilterChip(s.flip, { vm.update { it.copy(flip = !it.flip) } }, { Text(stringResource(R.string.dev_mirror)) })
    }
}

@Composable
private fun OutputPanel(vm: DevelopViewModel, s: DevelopSettings, ui: DevelopUi) {
    @Composable fun check(label: Int, v: Boolean, f: (Boolean) -> DevelopSettings.() -> DevelopSettings) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(v, { b -> vm.update { f(b)(it) } }); Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
        }
    }
    ExportPresetsSection(vm, s)
    SectionCard(null) {
        check(R.string.dev_out_jpeg, s.outJpegP3) { b -> { copy(outJpegP3 = b) } }
        check(R.string.dev_out_uhdr, s.outUltraHdr) { b -> { copy(outUltraHdr = b) } }
        check(R.string.dev_out_tiff_log, s.outTiffLog) { b -> { copy(outTiffLog = b) } }
        check(R.string.dev_out_jpeg_log, s.outJpegLog) { b -> { copy(outJpegLog = b) } }
        check(R.string.dev_out_tiff_look, s.outTiffLook) { b -> { copy(outTiffLook = b) } }
        if (s.outTiffLook) ChipRow(stringResource(R.string.dev_out_space)) {
            OutputSpace.entries.forEach { sp -> FilterChip(s.tiffSpace == sp, { vm.update { it.copy(tiffSpace = sp) } }, { Text(sp.label) }) }
        }
        if (ui.kind == InputKind.DNG) check(R.string.dev_out_dng, s.outDngCopy) { b -> { copy(outDngCopy = b) } }
    }
    Text(stringResource(R.string.dev_out_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(onClick = vm::export, enabled = ui.source != null && ui.after != null, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Icon(AppIcons.Download, null); Text(stringResource(R.string.dev_export), Modifier.padding(start = 8.dp))
    }
}

@Composable
fun DevelopQueueList() {
    val jobs by PhotoQueue.jobs.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dev_queue), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (jobs.isNotEmpty()) TextButton(onClick = { PhotoQueue.clearFinished() }) { Text(stringResource(br.com.projetocamera.ui.R.string.ui_close)) }
        }
        jobs.forEach { j -> androidx.compose.runtime.key(j.id) {
            Text(j.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            when (val st = j.state) {
                DevState.Waiting -> Text(stringResource(R.string.dev_waiting), style = MaterialTheme.typography.labelSmall)
                is DevState.Running -> { LinearWavyProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth()); Text(st.message, style = MaterialTheme.typography.labelSmall) }
                is DevState.Done -> Text(pluralStringResource(R.plurals.dev_done_files, st.result.outputs.size, st.result.outputs.size) + st.result.warnings.joinToString("") { "\n$it" },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                is DevState.Failed -> Text(stringResource(R.string.dev_failed, st.message), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        } }
        Box(Modifier.height(24.dp))
    }
}
