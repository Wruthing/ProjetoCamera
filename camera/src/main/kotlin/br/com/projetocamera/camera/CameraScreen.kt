package br.com.projetocamera.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.probe.ui.ScopesView
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.Dial
import br.com.projetocamera.ui.EmptyState
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import br.com.projetocamera.ui.MorphBadge
import br.com.projetocamera.ui.OverlayText
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.br
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val ISOS = listOf(50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 6400)
private val SHUTTERS = listOf(8000, 4000, 2000, 1000, 500, 250, 200, 125, 120, 100, 60, 50, 48, 30, 25, 24).map { 1_000_000_000L / it }
private val KELVINS = (2300..9000 step 100).toList()

/** Video camera (N5): Camera2 manual, HLG10 HEVC 10-bit, live monitor with the look pipeline. */
@Composable
fun CameraScreen(onExit: () -> Unit, onOpenStudio: () -> Unit, vm: CameraViewModel = viewModel()) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val p by vm.prefs.collectAsStateWithLifecycle()
    val scopes by vm.scopes.collectAsStateWithLifecycle()
    val levels by vm.levels.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    fun granted() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    var hasPerm by remember { mutableStateOf(granted()) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hasPerm = granted() }
    var logOpen by remember { mutableStateOf(false) }
    var dialTab by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(ui.recording) { while (ui.recording) { now = SystemClock.elapsedRealtime(); delay(250) } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.close() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.reopen() }
    val openStudioLabel = stringResource(R.string.vid_open_studio)
    LaunchedEffect(ui.message, ui.error) {
        val m = ui.message ?: ui.error ?: return@LaunchedEffect
        val r = snack.showSnackbar(m.resolve(ctx), if (ui.message != null && ui.lastVideo != null) openStudioLabel else null)
        if (r == SnackbarResult.ActionPerformed) ui.lastVideo?.let { Incoming.offer(IncomingKind.VIDEO, listOf(it)); onOpenStudio() }
        vm.clearMessages()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            !hasPerm -> EmptyState(stringResource(R.string.vid_title), stringResource(R.string.vid_need_permission), Modifier.align(Alignment.Center),
                icon = AppIcons.Videocam, actionLabel = stringResource(R.string.vid_grant), onAction = { perm.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) })
            ui.lenses.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(stringResource(R.string.vid_title), stringResource(R.string.vid_no_camera), icon = AppIcons.Videocam)
                Button(onClick = { logOpen = true }) { Text(stringResource(R.string.log_button)) }
            }
            else -> {
                val f = ui.format
                Box(Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(if (f != null) f.width.toFloat() / f.height else 16f / 9f)) {
                    AndroidView({ c ->
                        SurfaceView(c).apply {
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(h: SurfaceHolder) { vm.gl.setOutput(h.surface); vm.onSurface(true) }
                                override fun surfaceChanged(h: SurfaceHolder, fm: Int, w: Int, hh: Int) { vm.gl.setOutput(h.surface) }
                                override fun surfaceDestroyed(h: SurfaceHolder) { vm.onSurface(false); vm.gl.setOutput(null) }
                            })
                        }
                    }, Modifier.fillMaxSize())
                    Column(Modifier.align(Alignment.TopStart).padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        f?.let { OverlayText(it.label + " · " + stringResource(R.string.vid_bitrate, it.bitrate / 1_000_000)) }
                        if (ui.lastIso > 0) OverlayText(stringResource(R.string.vid_readout, ui.lastIso, shutterLabel(ui.lastExposureNs)))
                        if (ui.recording) OverlayText("● " + elapsed(now - ui.startedAt))
                    }
                    if (p.scopes) ScopesView(scopes, Modifier.align(Alignment.BottomStart).width(240.dp).padding(Spacing.s))
                    if (ui.recording) AudioMeters(levels, Modifier.align(Alignment.CenterEnd).padding(Spacing.s))
                }
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onExit, enabled = !ui.recording) { Icon(AppIcons.Back, stringResource(R.string.vid_back), tint = Color.White) }
                    Spacer(Modifier.weight(1f))
                    FilledTonalIconToggleButton(p.viewLook, { b -> vm.update { it.copy(viewLook = b) } }) { Icon(AppIcons.Layers, stringResource(R.string.vid_view_look)) }
                    FilledTonalIconToggleButton(p.falseColor, { b -> vm.update { it.copy(falseColor = b) } }) { Icon(AppIcons.Tune, stringResource(R.string.vid_false_color)) }
                    FilledTonalIconToggleButton(p.zebra, { b -> vm.update { it.copy(zebra = b) } }) { Icon(AppIcons.Grid, stringResource(R.string.vid_zebra)) }
                    FilledTonalIconToggleButton(p.scopes, { b -> vm.update { it.copy(scopes = b) } }) { Icon(AppIcons.Info, stringResource(R.string.vid_scopes)) }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(bottom = Spacing.s), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    if (ui.thermal >= PowerManager.THERMAL_STATUS_MODERATE) Text(stringResource(R.string.vid_thermal, ui.thermal), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                    if (f != null && !f.hlg && ui.formats.none { it.hlg }) Text(stringResource(R.string.vid_no_hlg), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = Spacing.l))
                    if (ui.formats.isNotEmpty() && ui.formats.none { it.proven }) Text(stringResource(R.string.vid_formats_unproven), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    if (p.manual) VideoDials(vm, p, dialTab) { dialTab = it }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        ui.formats.forEach { fm -> FilterChip(fm == f, { vm.selectFormat(fm) }, { Text(fm.label) }, enabled = !ui.recording) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        ui.lenses.forEach { l -> FilterChip(l.id == ui.lens?.id, { vm.selectLens(l) }, { Text(l.label) }, enabled = !ui.recording) }
                        FilterChip(p.manual, { vm.update { it.copy(manual = !it.manual, ettr = false) } }, { Text(stringResource(if (p.manual) R.string.vid_manual else R.string.vid_auto)) })
                        if (ui.baseIso != null) FilterChip(p.ettr, { vm.setEttr(!p.ettr) }, { Text(stringResource(R.string.vid_ettr)) })
                        if (p.viewLook) LookCatalog.choices.forEach { c -> FilterChip(c.id == p.lookId, { vm.selectLook(c.id) }, { Text(c.nome) }) }
                    }
                    if (p.ettr && ui.baseIso != null) Text(stringResource(R.string.vid_ettr_hint, ui.baseIso!!), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    if (ui.baseIso == null) Text(stringResource(R.string.vid_ettr_no_probe), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { logOpen = true }, enabled = !ui.recording) { Text(stringResource(R.string.log_button), color = Color.White) }
                        Spacer(Modifier.weight(1f))
                        val recLabel = stringResource(if (ui.recording) R.string.vid_stop else R.string.vid_record)
                        Surface(onClick = { view.performHapticFeedback(HapticFeedbackConstants.CONFIRM); vm.toggleRecord() }, shape = CircleShape,
                            color = Color.White.copy(alpha = 0.15f), modifier = Modifier.size(84.dp), enabled = ui.open) {
                            Box(contentAlignment = Alignment.Center) {
                                MorphBadge(ui.recording, Modifier.size(if (ui.recording) 40.dp else 64.dp), MaterialShapes.Circle, MaterialShapes.Square, color = Color(0xFFE53935)) {}
                                Text(recLabel, color = Color.Transparent)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Spacer(Modifier.width(96.dp))
                    }
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.Center))
    }
    if (logOpen) SamsungLogDialog(onDismiss = { logOpen = false }, onImported = { Incoming.offer(IncomingKind.VIDEO, it); logOpen = false; onOpenStudio() })
}

private fun elapsed(ms: Long): String { val s = ms / 1000; return "%02d:%02d".format(s / 60, s % 60) }
private fun shutterLabel(ns: Long): String = if (ns > 0) "1/${(1e9 / ns).roundToInt()}" else "-"

@Composable
private fun AudioMeters(levels: FloatArray, modifier: Modifier) {
    val label = stringResource(R.string.vid_audio)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.width(18.dp).height(120.dp)) {
            levels.forEachIndexed { i, db ->
                val v = ((db + 60f) / 60f).coerceIn(0f, 1f)
                val w = size.width / 2 - 2
                val c = when { db > -3f -> Color(0xFFE53935); db > -12f -> Color(0xFFFDD835); else -> Color(0xFF66BB6A) }
                drawRect(Color.White.copy(alpha = 0.15f), Offset(i * (w + 4), 0f), Size(w, size.height))
                drawRect(c, Offset(i * (w + 4), size.height * (1 - v)), Size(w, size.height * v))
            }
        }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun VideoDials(vm: CameraViewModel, p: CameraPrefs, tab: Int, onTab: (Int) -> Unit) {
    val labels = listOf(R.string.vid_iso, R.string.vid_shutter, R.string.vid_wb, R.string.vid_focus, R.string.vid_ev).map { stringResource(it) }
    val auto = stringResource(R.string.vid_auto)
    val lens = vm.ui.collectAsStateWithLifecycle().value.lens
    Surface(color = Color.Black.copy(alpha = 0.55f), shape = MaterialTheme.shapes.large, modifier = Modifier.padding(horizontal = Spacing.l)) {
        Column(Modifier.padding(Spacing.s)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                labels.forEachIndexed { i, l -> FilterChip(i == tab, { onTab(i) }, { Text(l) }) }
            }
            when (tab) {
                0 -> { val r = lens?.isoRange; val list = ISOS.filter { r == null || it in r.lower..r.upper }
                    Dial(list.map { "$it" }, list.indexOf(p.iso).coerceAtLeast(0), { i -> vm.update { it.copy(iso = list[i], ettr = false) } }, labels[0]) }
                1 -> { val list = SHUTTERS
                    Dial(list.map(::shutterLabel), list.indexOfFirst { it == p.exposureNs }.coerceAtLeast(0), { i -> vm.update { it.copy(exposureNs = list[i], ettr = false) } }, labels[1]) }
                2 -> { val vals = listOf(0) + KELVINS
                    Dial(vals.map { if (it == 0) auto else "$it K" }, vals.indexOf(p.kelvin ?: 0).coerceAtLeast(0), { i -> vm.update { it.copy(kelvin = vals[i].takeIf { v -> v > 0 }) } }, labels[2]) }
                3 -> { val max = lens?.minFocus ?: 0f; val steps = (0..20).map { if (it == 0) -1f else max * (it - 1) / 19f }
                    Dial(steps.map { if (it < 0) auto else if (it == 0f) "∞" else "${(1 / it).br(2)} m" }, steps.indexOfFirst { it == (p.focus ?: -1f) }.coerceAtLeast(0),
                        { i -> vm.update { it.copy(focus = steps[i].takeIf { v -> v >= 0 }) } }, labels[3]) }
                else -> { val evs = (-9..9).map { it / 3.0 }
                    Dial(evs.map { "${if (it >= 0) "+" else ""}${it.br(1)}" }, evs.indexOfFirst { kotlin.math.abs(it - p.ev) < 0.01 }.coerceAtLeast(9), { i -> vm.update { it.copy(ev = evs[i]) } }, labels[4]) }
            }
        }
    }
}

