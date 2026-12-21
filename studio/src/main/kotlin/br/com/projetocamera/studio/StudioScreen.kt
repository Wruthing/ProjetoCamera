package br.com.projetocamera.studio

import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import br.com.projetocamera.ui.UiText
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.BottomSheetTabs
import br.com.projetocamera.ui.EmptyState
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import br.com.projetocamera.ui.OverlayText
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.br

/**
 * Studio (N1): fixed preview on top, a partially expandable sheet with the panels below.
 * On wide windows (>= 600 dp) the panels sit beside the preview.
 */
@Composable
fun StudioScreen(initialUris: List<Uri>, onOpenGallery: () -> Unit = {}, onManageLuts: () -> Unit = {}, vm: StudioViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessagesRef = remember { mutableStateOf<(List<UiText>) -> Unit>({}) }
    var queueOpen by remember { mutableStateOf(false) }
    val jobs by ExportQueue.jobs.collectAsStateWithLifecycle()

    LaunchedEffect(initialUris) { if (initialUris.isNotEmpty()) vm.addUris(initialUris) }
    // files shared while the Studio is already open
    val incoming by Incoming.state.collectAsStateWithLifecycle()
    LaunchedEffect(incoming[IncomingKind.VIDEO]) {
        val more = Incoming.take(IncomingKind.VIDEO)
        if (more.isNotEmpty()) vm.addUris(more)
    }
    // reopened from the Gallery: restore look, intensity, adjustments, gamma and stack
    val restore by Incoming.restore.collectAsStateWithLifecycle()
    LaunchedEffect(restore) {
        restore?.takeIf { it.first == IncomingKind.VIDEO }?.let { vm.applyPreset(it.second); Incoming.restore.value = null }
    }
    // .cube / .zip / preset shared from another app: import and open the LUT tab
    LaunchedEffect(incoming[IncomingKind.LUT]) {
        val luts = Incoming.take(IncomingKind.LUT)
        if (luts.isNotEmpty()) { vm.update { it.copy(tab = 2) }; vm.importLuts(luts, showMessagesRef.value) }
    }
    LaunchedEffect(ui.status) {
        ui.status?.let { snack.showSnackbar(it.resolve(ctx)); vm.clearStatus() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addUris(it) }
    val pickVideo = { picker.launch(arrayOf("video/*")) }

    val tabs = listOf(
        stringResource(R.string.tab_look), stringResource(R.string.tab_adjust), stringResource(R.string.tab_luts),
        stringResource(R.string.tab_monitor), stringResource(R.string.tab_export),
    )
    val showMessages: (List<UiText>) -> Unit = { msgs -> scope.launch { msgs.forEach { snack.showSnackbar(it.resolve(ctx)) } } }
    showMessagesRef.value = showMessages
    val panels: @Composable (Int) -> Unit = { i ->
        when (i) {
            0 -> LookPanel(vm, prefs, ui, showMessages)
            1 -> AdjustPanel(vm, prefs)
            2 -> LutPanel(vm, prefs, ui, showMessages, onManageLuts)
            3 -> MonitorPanel(vm, prefs)
            else -> ExportPanel(vm, prefs, ui)
        }
    }
    val running = jobs.count { it.state is JobState.Running || it.state is JobState.Waiting }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight
        val header: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.studio_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                StudioUndoRedo(vm, ui)
                BadgedBox(badge = { if (running > 0) Badge { Text("$running") } }) {
                    IconButton(onClick = { queueOpen = true }) { Icon(AppIcons.Layers, stringResource(R.string.studio_queue)) }
                }
                Button(onClick = pickVideo) { Icon(AppIcons.Add, null); Text(stringResource(R.string.studio_import), Modifier.padding(start = 6.dp)) }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().statusBarsPadding()) {
                Column(Modifier.weight(1.35f).fillMaxHeight()) {
                    header()
                    PreviewArea(vm, ui, pickVideo, Modifier.weight(1f))
                    Transport(vm, ui)
                }
                Surface(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    BottomSheetTabs(tabs, prefs.tab, { t -> vm.update { it.copy(tab = t) } }) { panels(it) }
                }
            }
        } else {
            val sheet = rememberBottomSheetScaffoldState(rememberStandardBottomSheetState(initialValue = SheetValue.PartiallyExpanded))
            val previewH = maxWidth * 9f / 16f
            val peek = (maxHeight - previewH - 180.dp).coerceAtLeast(160.dp)
            val sheetMax = maxHeight * 0.82f
            BottomSheetScaffold(
                scaffoldState = sheet,
                sheetPeekHeight = peek,
                snackbarHost = { SnackbarHost(snack) },
                sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                sheetContent = {
                    Box(Modifier.heightIn(max = sheetMax)) {
                        BottomSheetTabs(tabs, prefs.tab, { t -> vm.update { it.copy(tab = t) } }) { panels(it) }
                    }
                },
            ) { pad ->
                Column(Modifier.fillMaxSize().padding(pad).statusBarsPadding()) {
                    header()
                    PreviewArea(vm, ui, pickVideo, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    Transport(vm, ui)
                }
            }
        }
        if (wide) SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
    }

    if (queueOpen) {
        ModalBottomSheet(onDismissRequest = { queueOpen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            QueuePanel(jobs)
        }
    }
}

@Composable
private fun PreviewArea(vm: StudioViewModel, ui: StudioUi, onImport: () -> Unit, modifier: Modifier) {
    val desc = stringResource(R.string.studio_preview_desc)
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { c ->
                SurfaceView(c).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) { vm.gl.setOutput(h.surface) }
                        override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { vm.gl.setOutput(h.surface) }
                        override fun surfaceDestroyed(h: SurfaceHolder) { vm.gl.setOutput(null) }
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (ui.clip == null) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                EmptyState(
                    title = stringResource(R.string.studio_empty_title),
                    body = stringResource(R.string.studio_empty_body),
                    icon = AppIcons.Movie,
                    actionLabel = stringResource(R.string.studio_import),
                    onAction = onImport,
                )
            }
        } else {
            // gestures: long press = original; horizontal drag = before/after split
            Box(
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = desc }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = { vm.setHold(true); tryAwaitRelease(); vm.setHold(false) },
                            onDoubleTap = { vm.setSplit(0f) },
                        )
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, _ -> vm.setSplit(change.position.x / size.width) }
                    },
            )
            Row(Modifier.align(Alignment.TopStart).padding(Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FpsOverlay(vm)
                if (ui.holdOriginal) OverlayText(stringResource(br.com.projetocamera.ui.R.string.ui_before))
            }
            if (ui.lutBusy) LinearWavyProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter))
        }
    }
}

/** Reads the fps flow here only, so its updates recompose just this label (P1.4). */
@Composable
private fun FpsOverlay(vm: StudioViewModel) {
    val fps by vm.previewFps.collectAsStateWithLifecycle()
    OverlayText(stringResource(R.string.studio_fps, fps.br(0)))
}

/** The playback position changes many times a second: only this slider recomposes with it (P1.4). */
@Composable
private fun PositionSlider(vm: StudioViewModel, enabled: Boolean, modifier: Modifier) {
    val pos by vm.position.collectAsStateWithLifecycle()
    val posDesc = stringResource(R.string.studio_position)
    Slider(pos, { vm.seek(it) }, modifier.semantics { contentDescription = posDesc }, enabled = enabled)
}

@Composable
private fun Transport(vm: StudioViewModel, ui: StudioUi) {
    val clip = ui.clip
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconToggleButton(checked = ui.playing, onCheckedChange = { vm.togglePlay() }, enabled = clip != null) {
                Icon(if (ui.playing) AppIcons.Pause else AppIcons.Play, stringResource(if (ui.playing) R.string.studio_pause else R.string.studio_play))
            }
            PositionSlider(vm, clip != null, Modifier.weight(1f).padding(horizontal = Spacing.s))
            FilledTonalIconToggleButton(checked = ui.split > 0f, onCheckedChange = { vm.setSplit(if (it) 0.5f else 0f) }, enabled = clip != null) {
                Icon(AppIcons.Compare, stringResource(R.string.studio_compare))
            }
        }
        if (clip != null) {
            Text(clip.name + " · " + clip.describe(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (ui.split > 0f) Text(stringResource(R.string.studio_compare_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
        if (ui.clips.size > 1) ClipStrip(vm, ui)
    }
}

@Composable
private fun QueuePanel(jobs: List<ExportJob>) {
    Column(Modifier.fillMaxWidth().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (jobs.isNotEmpty()) androidx.compose.material3.TextButton(onClick = { ExportQueue.clearFinished() }) { Text(stringResource(R.string.queue_clear)) }
        }
        if (jobs.isEmpty()) Text(stringResource(R.string.queue_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        jobs.forEach { j -> androidx.compose.runtime.key(j.id) { JobRow(j) } }
        Box(Modifier.width(1.dp).heightIn(min = 24.dp))
    }
}

@Composable
private fun JobRow(j: ExportJob) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(j.info.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                // each item shows its own look (P3.2)
                Text(br.com.projetocamera.color.LookCatalog.byId(j.settings.lookId).nome + " " + (j.settings.intensity * 100).toInt() + "%",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (j.state is JobState.Waiting || j.state is JobState.Running) {
                androidx.compose.material3.TextButton(onClick = { ExportQueue.cancel(j.id) }) { Text(stringResource(R.string.queue_cancel)) }
            }
        }
        when (val s = j.state) {
            JobState.Waiting -> Text(stringResource(R.string.queue_waiting), style = MaterialTheme.typography.labelSmall)
            is JobState.Running -> {
                LinearWavyProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                Text(s.message, style = MaterialTheme.typography.labelSmall)
            }
            is JobState.Done -> Text(
                pluralStringResource(
                    R.plurals.queue_done, s.result.frames, s.result.frames, s.result.realtimeFactor.br(1),
                    stringResource(if (s.result.tenBitUsed) R.string.exp_10bit else R.string.exp_8bit), s.result.bitrate / 1_000_000,
                ) + if (s.result.warnings.isEmpty()) "" else "\n" + s.result.warnings.joinToString("\n"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary,
            )
            is JobState.Failed -> Text(stringResource(R.string.queue_failed, s.message), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            JobState.Cancelled -> Text(stringResource(R.string.queue_cancelled), style = MaterialTheme.typography.labelSmall)
        }
    }
}

