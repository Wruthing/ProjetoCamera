package br.com.projetocamera.studio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.gl.LookSettings
import br.com.projetocamera.probe.ui.ScopesView
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.ChipRow
import br.com.projetocamera.ui.Tool
import br.com.projetocamera.ui.ToolStrip
import br.com.projetocamera.ui.LabeledSlider
import br.com.projetocamera.ui.SectionCard
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.br
import android.os.PowerManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import br.com.projetocamera.color.UserPreset
import br.com.projetocamera.ui.UiText
import br.com.projetocamera.ui.luts.LutLibraryContent
import br.com.projetocamera.ui.luts.LutRepo
import br.com.projetocamera.ui.luts.StackEditor
import br.com.projetocamera.ui.luts.StackLabels
import br.com.projetocamera.ui.luts.rememberLutImporter

private val FPS_CHOICES = listOf(null, 24000.0 / 1001, 24.0, 25.0, 30000.0 / 1001, 30.0, 50.0, 60000.0 / 1001, 60.0)
private val BITRATES = listOf(null, 50, 100, 200, 400)

fun inputLabelRes(c: InputCurve): Int = when (c) {
    InputCurve.SAMSUNG_LOG -> R.string.input_slog
    InputCurve.HLG -> R.string.input_hlg
    InputCurve.APPLE_LOG -> R.string.input_alog
    InputCurve.REC709 -> R.string.input_709
    InputCurve.LINEAR_2020 -> R.string.input_lin2020
    InputCurve.LINEAR_709 -> R.string.input_lin709
    InputCurve.PQ -> R.string.input_pq
}

@Composable
private fun PanelColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.l).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) { content() }
}

@Composable
fun LookPanel(vm: StudioViewModel, p: StudioPrefs, ui: StudioUi, onMessages: (List<UiText>) -> Unit) {
    PanelColumn {
        val choices = LookCatalog.choices
        val state = rememberLazyListState()
        LaunchedEffect(Unit) { state.scrollToItem(choices.indexOfFirst { it.id == p.lookId }.coerceAtLeast(0)) }
        LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            items(choices, key = { it.id }, contentType = { "look" }) { c ->
                LookCard(c.nome, ui.thumbs[c.id], c.id == p.lookId) { vm.selectLook(c.id) }
            }
        }
        if (!ui.thumbsFromFrame) {
            Text(stringResource(R.string.look_thumb_chart), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            TextButton(onClick = { vm.refreshThumbs(true) }) { Text(stringResource(R.string.look_refresh_thumbs)) }
        }
        Text(LookCatalog.byId(p.lookId).desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PresetRow(vm, onMessages)
        var comparing by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            OutlinedButton(onClick = { comparing = true }, enabled = ui.clip != null) { Text(stringResource(R.string.cmp_open)) }
        }
        if (comparing) LookComparer(vm, p, ui) { comparing = false }
        ClipLookActions(vm, ui)
        LabeledSlider(stringResource(R.string.look_intensity), p.intensity, { v -> vm.update { it.copy(intensity = v) } }, 0f..1f,
            "${(p.intensity * 100).toInt()}%", default = LookCatalog.byId(p.lookId).intensity.toFloat())
        LabeledSlider(stringResource(R.string.look_exposure), p.exposure, { v -> vm.update { it.copy(exposure = v) } }, -3f..3f,
            "${if (p.exposure >= 0) "+" else ""}${p.exposure.br(2)} EV", default = 0f)
        ChipRow(stringResource(R.string.look_input)) {
            val auto = ui.clip?.guessedInput
            FilterChip(p.inputId == null, { vm.update { it.copy(inputId = null) } },
                { Text(stringResource(R.string.look_input_auto, auto?.let { stringResource(inputLabelRes(it)) } ?: "?")) })
            InputCurve.entries.forEach { ic ->
                FilterChip(p.inputId == ic.id, { vm.update { it.copy(inputId = ic.id) } }, { Text(stringResource(inputLabelRes(ic))) })
            }
        }
        ChipRow(stringResource(R.string.look_gamma)) {
            FilterChip(p.gamma == 2.4, { vm.update { it.copy(gamma = 2.4) } }, { Text(stringResource(R.string.look_gamma_24)) })
            FilterChip(p.gamma == 2.2, { vm.update { it.copy(gamma = 2.2) } }, { Text(stringResource(R.string.look_gamma_22)) })
        }
    }
}

@Composable
private fun LookCard(name: String, thumb: androidx.compose.ui.graphics.ImageBitmap?, selected: Boolean, onClick: () -> Unit) {
    val border = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(if (selected) 22.dp else 14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.width(132.dp).semantics { this.selected = selected; role = Role.RadioButton },
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).border(2.dp, border, RoundedCornerShape(12.dp)).background(Color.Black)) {
                if (thumb != null) Image(thumb, null, Modifier.fillMaxWidth(), contentScale = ContentScale.Crop)
                else LoadingIndicator(Modifier.align(Alignment.Center))
            }
            Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(8.dp).heightIn(min = 32.dp))
        }
    }
}

@Composable
fun AdjustPanel(vm: StudioViewModel, p: StudioPrefs, sel: String? = null, onSel: (String) -> Unit = {}) {
    PanelColumn {
        Text(stringResource(R.string.adj_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // P4.2: tools in a row and one large precision slider
        ToolStrip(adjustTools(vm, p), sel, onSel)
        OutlinedButton(onClick = { vm.update { it.copy(adjust = LookAdjust()) } }, enabled = !p.adjust.isIdentity) {
            Icon(AppIcons.Undo, null); Text(stringResource(R.string.adj_reset), Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
fun adjustTools(vm: StudioViewModel, p: StudioPrefs): List<Tool> {
    val a = p.adjust
    fun set(f: (LookAdjust) -> LookAdjust) = vm.update { it.copy(adjust = f(it.adjust)) }
    return listOf(
        Tool("exposure", stringResource(R.string.look_exposure), p.exposure, -3f..3f, 0f, "${if (p.exposure >= 0) "+" else ""}${p.exposure.br(2)} EV") { v -> vm.update { it.copy(exposure = v) } },
        Tool("temp", stringResource(R.string.adj_temperature), a.warm.toFloat(), -1500f..1500f, 0f, "${if (a.warm >= 0) "+" else ""}${a.warm.toInt()} K") { v -> set { it.copy(warm = v.toDouble()) } },
        Tool("tint", stringResource(R.string.adj_tint), a.tint.toFloat(), -0.02f..0.02f, 0f, "${if (a.tint >= 0) "+" else ""}${a.tint.br(3)}") { v -> set { it.copy(tint = v.toDouble()) } },
        Tool("sat", stringResource(R.string.adj_saturation), a.sat.toFloat(), 0.5f..1.5f, 1f, "×${a.sat.br(2)}") { v -> set { it.copy(sat = v.toDouble()) } },
        Tool("contrast", stringResource(R.string.adj_contrast), a.contrast.toFloat(), 0.85f..1.15f, 1f, "×${a.contrast.br(2)}") { v -> set { it.copy(contrast = v.toDouble()) } },
        Tool("highlights", stringResource(R.string.adj_highlights), a.highlight.toFloat(), 0.5f..2f, 1f, "×${a.highlight.br(2)}") { v -> set { it.copy(highlight = v.toDouble()) } },
        Tool("skin", stringResource(R.string.adj_skin), a.skin.toFloat(), 0f..1.5f, 1f, "×${a.skin.br(2)}") { v -> set { it.copy(skin = v.toDouble()) } },
        Tool("sky", stringResource(R.string.adj_sky), a.sky.toFloat(), 0.7f..1.3f, 1f, "×${a.sky.br(2)}") { v -> set { it.copy(sky = v.toDouble()) } },
    )
}

@Composable
fun LutPanel(vm: StudioViewModel, p: StudioPrefs, ui: StudioUi, onMessages: (List<UiText>) -> Unit, onManage: () -> Unit) {
    var size by remember { mutableIntStateOf(LutFactory.EXPORT_SIZE) }
    var picking by remember { mutableStateOf(false) }
    val frame by vm.frame.collectAsStateWithLifecycle()
    val frameKey by vm.frameKey.collectAsStateWithLifecycle()
    val import = rememberLutImporter(onMessages)
    PanelColumn {
        SectionCard(stringResource(R.string.lut_stack_title), subtitle = stringResource(R.string.lut_stack_body)) {
            StackEditor(
                stack = p.stack,
                onChange = { vm.setStack(it) },
                onAdd = { picking = true },
                labels = StackLabels(
                    add = stringResource(R.string.lut_stack_add), remove = stringResource(R.string.lut_stack_remove),
                    reorder = stringResource(R.string.lut_stack_reorder), moveUp = stringResource(R.string.lut_stack_up),
                    moveDown = stringResource(R.string.lut_stack_down), intensity = stringResource(R.string.lut_stack_intensity),
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedButton(onClick = import) { Icon(AppIcons.Download, null); Text(stringResource(br.com.projetocamera.ui.R.string.lut_import), Modifier.padding(start = 6.dp)) }
                TextButton(onClick = onManage) { Text(stringResource(R.string.lut_manage)) }
            }
        }
        SectionCard(stringResource(R.string.lut_save_cube), subtitle = stringResource(R.string.lut_save_cube_body)) {
            ChipRow(null) {
                FilterChip(size == 33, { size = 33 }, { Text(stringResource(R.string.lut_size_33)) })
                FilterChip(size == 65, { size = 65 }, { Text(stringResource(R.string.lut_size_65)) })
            }
            Button(onClick = { vm.saveCube(size) }, enabled = !ui.cubeBusy) {
                if (ui.cubeBusy) LoadingIndicator(Modifier.height(20.dp).width(20.dp)) else Icon(AppIcons.Download, null)
                Text(stringResource(R.string.lut_save_cube), Modifier.padding(start = 6.dp))
            }
        }
    }
    if (picking) {
        ModalBottomSheet(onDismissRequest = { picking = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.padding(horizontal = Spacing.l)) {
                Text(stringResource(R.string.lut_pick_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = Spacing.s))
                LutLibraryContent(
                    Modifier.fillMaxWidth().heightIn(max = 640.dp),
                    pickMode = true,
                    onPick = { vm.addToStack(it); picking = false },
                    frame = frame, frameKey = frameKey,
                    onMessages = onMessages,
                )
            }
        }
    }
}

@Composable
fun MonitorPanel(vm: StudioViewModel, p: StudioPrefs) {
    PanelColumn {
        Text(stringResource(R.string.mon_view), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            val views = listOf(
                LookSettings.View.LOOK to R.string.mon_view_look,
                LookSettings.View.BASE to R.string.mon_view_base,
                LookSettings.View.SOURCE to R.string.mon_view_source,
            )
            views.forEach { (v, label) ->
                ToggleButton(checked = p.view == v.id, onCheckedChange = { vm.update { it.copy(view = v.id) } }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(label), maxLines = 1)
                }
            }
        }
        SwitchRow(stringResource(R.string.mon_false_color), p.falseColor) { b -> vm.update { it.copy(falseColor = b) } }
        if (p.falseColor) Text(stringResource(R.string.mon_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SwitchRow(stringResource(R.string.mon_zebra), p.zebra) { b -> vm.update { it.copy(zebra = b) } }
        if (p.zebra) {
            LabeledSlider(stringResource(R.string.mon_zebra_level), p.zebraLevel, { v -> vm.update { it.copy(zebraLevel = v) } }, 0.7f..1f,
                "${(p.zebraLevel * 100).toInt()}%", default = 0.95f)
        }
        SwitchRow(stringResource(R.string.mon_peaking), p.peaking) { b -> vm.update { it.copy(peaking = b) } }
        Text(stringResource(R.string.mon_scopes), style = MaterialTheme.typography.labelLarge)
        LiveScopes(vm)
    }
}

/** Scopes change every measured frame: collected here so only the scopes recompose (P1.4). */
@Composable
private fun LiveScopes(vm: StudioViewModel) {
    val scopes by vm.scopes.collectAsStateWithLifecycle()
    ScopesView(scopes, Modifier.fillMaxWidth())
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
fun ExportPanel(vm: StudioViewModel, p: StudioPrefs, ui: StudioUi) {
    PanelColumn {
        InputWarnings(ui)
        TrimSection(vm, p, ui)
        VideoPresetsSection(vm, p)
        Text(stringResource(R.string.exp_title, stringResource(if (p.tenBit) R.string.exp_10bit else R.string.exp_8bit)), style = MaterialTheme.typography.titleSmall)
        ChipRow(stringResource(R.string.exp_fps)) {
            FPS_CHOICES.forEach { f ->
                FilterChip(p.fps == f, { vm.update { it.copy(fps = f) } }, { Text(f?.br(if (f % 1.0 == 0.0) 0 else 3) ?: stringResource(R.string.exp_fps_original)) })
            }
        }
        if (ui.clip?.vfr == true && p.fps == null) Text(stringResource(R.string.exp_vfr_warning), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        ChipRow(stringResource(R.string.exp_bitrate)) {
            BITRATES.forEach { b ->
                FilterChip(p.bitrate == b, { vm.update { it.copy(bitrate = b) } }, { Text(b?.let { stringResource(R.string.exp_mbps, it) } ?: stringResource(R.string.exp_bitrate_auto)) })
            }
        }
        SwitchRow(stringResource(R.string.exp_10bit), p.tenBit) { b -> vm.update { it.copy(tenBit = b) } }
        SwitchRow(stringResource(R.string.exp_all_intra), p.allIntra) { b -> vm.update { it.copy(allIntra = b) } }
        if (!ExportQueue.supported) Text(stringResource(R.string.exp_needs_android15), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        val thermal = vm.thermalStatus
        if (thermal >= PowerManager.THERMAL_STATUS_MODERATE) {
            Text(stringResource(R.string.exp_thermal, thermal), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        Button(onClick = { vm.exportAll() }, enabled = ui.clips.isNotEmpty() && ExportQueue.supported, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Icon(AppIcons.Movie, null)
            Text(if (ui.clips.size > 1) pluralStringResource(R.plurals.exp_export_n, ui.clips.size, ui.clips.size) else stringResource(R.string.exp_export_one), Modifier.padding(start = 8.dp))
        }
        Text(stringResource(R.string.exp_dest), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ClipStrip(vm: StudioViewModel, ui: StudioUi) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.padding(vertical = Spacing.xs)) {
        itemsIndexed(ui.clips, key = { _, c -> c.uri.toString() }, contentType = { _, _ -> "clipe" }) { i, c ->
            InputChip(
                selected = i == ui.current,
                onClick = { vm.select(i) },
                label = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.dp)) },
                trailingIcon = {
                    androidx.compose.material3.IconButton(onClick = { vm.removeClip(i) }) {
                        Icon(AppIcons.Close, stringResource(R.string.studio_clip_remove, c.name))
                    }
                },
            )
        }
    }
}


@Composable
private fun PresetRow(vm: StudioViewModel, onMessages: (List<UiText>) -> Unit) {
    val ctx = LocalContext.current
    val presets by LutRepo.presets.collectAsStateWithLifecycle()
    var saving by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<UserPreset?>(null) }
    val import = rememberLutImporter(onMessages)
    ChipRow(stringResource(R.string.preset_mine)) {
        presets.forEach { pr ->
            Box {
                FilterChip(false, { vm.applyPreset(pr) }, { Text(pr.nome) },
                    trailingIcon = { Icon(AppIcons.More, stringResource(br.com.projetocamera.ui.R.string.ui_more), Modifier.size(18.dp).clickable { menu = pr }) })
                DropdownMenu(menu == pr, { menu = null }) {
                    DropdownMenuItem({ Text(stringResource(R.string.preset_apply)) }, { vm.applyPreset(pr); menu = null })
                    DropdownMenuItem({ Text(stringResource(R.string.preset_share)) }, { ctx.startActivity(LutRepo.sharePresetIntent(ctx, pr)); menu = null })
                    DropdownMenuItem({ Text(stringResource(R.string.preset_delete)) }, { LutRepo.deletePreset(pr.id); menu = null })
                }
            }
        }
        AssistChip({ saving = true }, { Text(stringResource(R.string.preset_save)) }, leadingIcon = { Icon(AppIcons.Add, null, Modifier.size(18.dp)) })
        AssistChip(import, { Text(stringResource(R.string.preset_import)) }, leadingIcon = { Icon(AppIcons.Download, null, Modifier.size(18.dp)) })
    }
    if (saving) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text(stringResource(R.string.preset_save)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Text(stringResource(R.string.preset_save_body), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.preset_name)) }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { vm.savePreset(name); saving = false }, enabled = name.isNotBlank()) { Text(stringResource(br.com.projetocamera.ui.R.string.ui_save)) } },
            dismissButton = { TextButton(onClick = { saving = false }) { Text(stringResource(br.com.projetocamera.ui.R.string.ui_cancel)) } },
        )
    }
}
