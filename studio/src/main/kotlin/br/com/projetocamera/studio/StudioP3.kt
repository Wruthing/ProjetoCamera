package br.com.projetocamera.studio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.ChipRow
import br.com.projetocamera.ui.SectionCard
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.br
import br.com.projetocamera.ui.formatBytes

private fun clock(us: Long): String { val s = us / 1e6; return "%d:%s".format((s / 60).toInt(), (s % 60).br(1).padStart(4, '0')) }

/** Undo / redo of the Studio (P3.7): long press on Desfazer opens the history. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StudioUndoRedo(vm: StudioViewModel, ui: StudioUi) {
    var open by remember { mutableStateOf(false) }
    val undo = stringResource(R.string.s_undo); val hist = stringResource(R.string.s_history)
    Box(
        Modifier.size(48.dp).combinedClickable(enabled = ui.clip != null, onClick = { vm.undo() }, onLongClick = { open = true }, onLongClickLabel = hist)
            .semantics { contentDescription = undo; customActions = listOf(CustomAccessibilityAction(hist) { open = true; true }) },
        contentAlignment = Alignment.Center,
    ) { Icon(AppIcons.Undo, null, tint = if (ui.canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline) }
    IconButton(onClick = { vm.redo() }, enabled = ui.canRedo) { Icon(AppIcons.Undo, stringResource(R.string.s_redo), Modifier.graphicsLayer { scaleX = -1f }) }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(hist, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Spacing.l))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            itemsIndexed(ui.historyLabels, key = { i, _ -> i }, contentType = { _, _ -> "passo" }) { i, l ->
                ListItem(headlineContent = { Text(l, color = if (i == ui.historyIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                    modifier = Modifier.clickable { vm.jumpTo(i); open = false })
            }
        }
    }
}

/** Trim (P3.1): two handles over a film strip; final length and estimated size. */
@Composable
fun TrimSection(vm: StudioViewModel, p: StudioPrefs, ui: StudioUi) {
    val c = ui.clip ?: return
    val d = c.durationUs.coerceAtLeast(1)
    SectionCard(stringResource(R.string.trim_title)) {
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(8.dp))) {
            Row(Modifier.fillMaxWidth()) {
                ui.filmstrip.forEach { f -> Image(f, null, Modifier.weight(1f).height(56.dp), contentScale = ContentScale.Crop) }
            }
        }
        val start = ui.trimStartUs.toFloat() / d; val end = (ui.trimEndUs ?: d).toFloat() / d
        val desc = stringResource(R.string.trim_desc, clock(ui.trimStartUs), clock(ui.trimEndUs ?: d))
        RangeSlider(
            value = start..end,
            onValueChange = { r -> vm.setTrim((r.start * d).toLong(), if (r.endInclusive >= 0.999f) null else (r.endInclusive * d).toLong()) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = desc; stateDescription = desc },
        )
        val piece = TrimMath.durationUs(ui.trimStartUs, ui.trimEndUs, d)
        val fps = p.fps ?: c.measuredFps.takeIf { it > 0 } ?: 30.0
        val bps = (p.bitrate?.toLong()?.times(1_000_000)) ?: (0.25 * c.displayWidth * c.displayHeight * fps * (if (p.allIntra) 3 else 1)).toLong()
        Text(stringResource(R.string.trim_summary, clock(ui.trimStartUs), clock(ui.trimEndUs ?: d), (piece / 1e6).br(1),
            formatBytes(TrimMath.estimatedBytes(ui.trimStartUs, ui.trimEndUs, d, bps, c.hasAudio))), style = MaterialTheme.typography.labelMedium)
        if (ui.trimStartUs > 0 || ui.trimEndUs != null) TextButton(onClick = { vm.setTrim(0, null) }) { Text(stringResource(R.string.trim_reset)) }
    }
}

/** Input warnings (P3.6): audio that MP4 cannot carry, VFR, rotation, PQ. */
@Composable
fun InputWarnings(ui: StudioUi) {
    val c = ui.clip ?: return
    val w = inputWarnings(c)
    if (w.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            w.forEach { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer) }
        }
    }
}

/** Per clip (P3.2): copy the look to every clip, or take the previous clip's. */
@Composable
fun ClipLookActions(vm: StudioViewModel, ui: StudioUi) {
    if (ui.clips.size < 2) return
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        OutlinedButton(onClick = { vm.applyToAll() }) { Text(stringResource(R.string.clip_apply_all)) }
        OutlinedButton(onClick = { vm.copyFromPrevious() }, enabled = ui.current > 0) { Text(stringResource(R.string.clip_copy_prev)) }
    }
}

/** Export presets, folder and file name (P3.3). */
@Composable
fun VideoPresetsSection(vm: StudioViewModel, p: StudioPrefs) {
    val mine by vm.videoPresets.state.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    ChipRow(stringResource(R.string.vpreset_title)) {
        (VideoPreset.BUILT_IN + mine).forEach { v ->
            val label = VideoPreset.label(v.id)?.let { stringResource(it) } ?: v.nome
            FilterChip(v.matches(p), { vm.applyVideoPreset(v) }, { Text(label) },
                trailingIcon = if (VideoPreset.label(v.id) == null) ({
                    Icon(AppIcons.Close, stringResource(R.string.vpreset_delete), Modifier.size(18.dp).pointerInput(v.id) { detectTapGestures { vm.deleteVideoPreset(v.id) } })
                }) else null)
        }
    }
    TextButton(onClick = { naming = true }) { Text(stringResource(R.string.vpreset_save)) }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { naming = false }, title = { Text(stringResource(R.string.vpreset_save)) },
            text = { OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.vpreset_name)) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.saveVideoPreset(name); naming = false }, enabled = name.isNotBlank()) { Text(stringResource(R.string.vpreset_save)) } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.s_cancel)) } })
    }
    ChipRow(stringResource(R.string.exp_size_max)) {
        listOf<Int?>(null, 3840, 1920, 1280).forEach { m ->
            FilterChip(p.maxSide == m, { vm.update { it.copy(maxSide = m) } }, { Text(m?.let { "${it}p".replace("3840p", "4K").replace("1920p", "1080p").replace("1280p", "720p") } ?: stringResource(R.string.exp_size_source)) })
        }
    }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u: Uri? -> if (u != null) vm.setOutputTree(u) }
    SectionCard(stringResource(R.string.out_folder)) {
        Text(p.outputTree?.let { Uri.parse(it).lastPathSegment?.substringAfterLast(':') } ?: stringResource(R.string.out_folder_default), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            OutlinedButton(onClick = { tree.launch(null) }) { Text(stringResource(R.string.out_folder_pick)) }
            if (p.outputTree != null) TextButton(onClick = { vm.setOutputTree(null) }) { Text(stringResource(R.string.out_folder_reset)) }
        }
        if (p.outputTree != null) Text(stringResource(R.string.out_folder_gallery), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(p.namePattern, { t -> vm.update { it.copy(namePattern = t.take(80)) } }, label = { Text(stringResource(R.string.out_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.out_name_hint, NamePattern.apply(p.namePattern, ui_nameSample, "CORINGA")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val ui_nameSample = "C0001.mp4"

/** Look comparer (P3.5): the same frame with 2 or 4 looks; tapping a panel picks that look. */
@Composable
fun LookComparer(vm: StudioViewModel, p: StudioPrefs, ui: StudioUi, onClose: () -> Unit) {
    val all = LookCatalog.choices
    var chosen by rememberSaveable {
        val i = all.indexOfFirst { it.id == p.lookId }.coerceAtLeast(0)
        mutableStateOf(listOf(all[i].id, all[(i + 1) % all.size].id))
    }
    androidx.compose.runtime.LaunchedEffect(chosen) { vm.openCompare(chosen) }
    AlertDialog(
        onDismissRequest = { vm.closeCompare(); onClose() },
        title = { Text(stringResource(R.string.cmp_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                ChipRow(null) {
                    FilterChip(chosen.size == 2, { chosen = chosen.take(2) }, { Text(stringResource(R.string.cmp_two)) })
                    FilterChip(chosen.size == 4, { chosen = (chosen + all.map { it.id }.filterNot { it in chosen }).take(4) }, { Text(stringResource(R.string.cmp_four)) })
                }
                ChipRow(null) {
                    all.forEach { c -> FilterChip(c.id in chosen, {
                        chosen = if (c.id in chosen) (if (chosen.size > 2) chosen - c.id else chosen) else (chosen.drop(1) + c.id)
                    }, { Text(c.nome) }) }
                }
                val panels = ui.compare.orEmpty()
                panels.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        row.forEach { (id, img) ->
                            Column(Modifier.weight(1f).clickable { vm.selectLook(id); vm.closeCompare(); onClose() }) {
                                Image(img, LookCatalog.byId(id).nome, Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
                                Text(LookCatalog.byId(id).nome, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
                Text(stringResource(R.string.cmp_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { vm.closeCompare(); onClose() }) { Text(stringResource(R.string.s_close)) } },
    )
}
