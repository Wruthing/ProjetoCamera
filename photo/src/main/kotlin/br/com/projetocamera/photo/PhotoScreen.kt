package br.com.projetocamera.photo

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.MediaStore
import android.view.HapticFeedbackConstants
import android.view.OrientationEventListener
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.math.atan2
import kotlin.math.roundToInt

private val ISOS = listOf(50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 12800)
private val SHUTTERS = listOf(8000, 4000, 2000, 1000, 500, 250, 125, 100, 60, 50, 30, 25, 15, 8, 4, 2).map { 1_000_000_000L / it } + listOf(1_000_000_000L, 2_000_000_000L, 4_000_000_000L)
private val KELVINS = (2300..9000 step 100).toList()

/** Photo tab: capture (immersive) or develop ("Revelar"), N4. */
@Composable
fun PhotoScreen(onExit: () -> Unit, onOpenGallery: () -> Unit) {
    val dev: DevelopViewModel = viewModel()
    var developing by remember { mutableStateOf(false) }
    val incoming by Incoming.state.collectAsStateWithLifecycle()
    val restore by Incoming.restore.collectAsStateWithLifecycle()
    LaunchedEffect(incoming[IncomingKind.PHOTO]) {
        Incoming.take(IncomingKind.PHOTO).firstOrNull()?.let { dev.open(it); developing = true }
    }
    LaunchedEffect(restore) { restore?.takeIf { it.first == IncomingKind.PHOTO }?.let { dev.restore(it.second); Incoming.restore.value = null } }
    BackHandler(enabled = developing) { developing = false }
    if (developing) DevelopScreen(dev, onBack = { developing = false })
    else CaptureScreen(onExit = onExit, onReveal = { developing = true }, onOpenGallery = onOpenGallery)
}

@Composable
fun CaptureScreen(onExit: () -> Unit, onReveal: () -> Unit, onOpenGallery: () -> Unit, vm: CaptureViewModel = viewModel()) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val p by vm.prefs.collectAsStateWithLifecycle()
    val scopes by vm.scopes.collectAsStateWithLifecycle()
    var hasPerm by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPerm = it }
    var dialTab by remember { mutableIntStateOf(0) }
    var roll by remember { mutableFloatStateOf(0f) }

    // device orientation for EXIF/DNG and the level indicator
    DisposableEffect(Unit) {
        val ol = object : OrientationEventListener(ctx) {
            override fun onOrientationChanged(o: Int) { if (o >= 0) vm.deviceRotation = ((o + 45) / 90 * 90) % 360 }
        }
        ol.enable()
        val sm = ctx.getSystemService(SensorManager::class.java)
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val sl = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { roll = Math.toDegrees(atan2(e.values[0].toDouble(), e.values[1].toDouble())).toFloat() }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (p.grid) sm.registerListener(sl, acc, SensorManager.SENSOR_DELAY_UI)
        onDispose { ol.disable(); sm.unregisterListener(sl) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.close() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.reopen() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            !hasPerm -> EmptyState(stringResource(R.string.cap_title), stringResource(R.string.cap_need_permission), Modifier.align(Alignment.Center),
                icon = AppIcons.Camera, actionLabel = stringResource(R.string.cap_grant), onAction = { perm.launch(Manifest.permission.CAMERA) })
            ui.lenses.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(stringResource(R.string.cap_title), stringResource(R.string.cap_no_camera), icon = AppIcons.Camera)
                Button(onClick = { runCatching { ctx.startActivity(android.content.Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).setPackage("com.sec.android.app.camera")) } }) {
                    Text(stringResource(R.string.cap_open_samsung))
                }
                TextButton(onClick = onReveal) { Text(stringResource(R.string.cap_reveal)) }
            }
            else -> {
                // viewfinder
                Box(Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(3f / 4f)) {
                    AndroidView(factory = { c ->
                        SurfaceView(c).apply {
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(h: SurfaceHolder) { vm.gl.setOutput(h.surface); vm.onSurface(true) }
                                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { vm.gl.setOutput(h.surface) }
                                override fun surfaceDestroyed(h: SurfaceHolder) { vm.onSurface(false); vm.gl.setOutput(null) }
                            })
                        }
                    }, modifier = Modifier.fillMaxSize())
                    val focusLabel = stringResource(R.string.cap_tap_focus)
                    Box(Modifier.fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { o -> vm.tapFocus(o.y / size.height, 1 - o.x / size.width); view.announceForAccessibility(focusLabel) } }
                        .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) vm.setZoom(ui.zoom * zoom) } })
                    if (p.grid) Canvas(Modifier.fillMaxSize()) {
                        val c = Color.White.copy(alpha = 0.35f)
                        for (k in 1..2) {
                            drawLine(c, Offset(size.width * k / 3, 0f), Offset(size.width * k / 3, size.height), 1.5f)
                            drawLine(c, Offset(0f, size.height * k / 3), Offset(size.width, size.height * k / 3), 1.5f)
                        }
                        val level = (roll + 360) % 90
                        val tilt = if (level > 45) level - 90 else level
                        rotate(-tilt, Offset(size.width / 2, size.height / 2)) {
                            drawLine(if (kotlin.math.abs(tilt) < 1f) Color(0xFF66BB6A) else Color.White, Offset(size.width * 0.35f, size.height / 2), Offset(size.width * 0.65f, size.height / 2), 3f)
                        }
                    }
                    if (ui.countdown > 0) Text("${ui.countdown}", style = MaterialTheme.typography.displayLarge, color = Color.White, modifier = Modifier.align(Alignment.Center))
                    ScopesView(scopes, Modifier.align(Alignment.BottomStart).width(220.dp).padding(Spacing.s))
                    Column(Modifier.align(Alignment.TopStart).padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ui.lens?.rawSize?.takeIf { ui.lens!!.hasRaw }?.let { OverlayText(stringResource(R.string.cap_raw_size, (it.width.toLong() * it.height / 1e6).br(1))) }
                        if (ui.lastIso > 0) OverlayText(stringResource(R.string.cap_readout, ui.lastIso, shutterLabel(ui.lastExposureNs)))
                        if (ui.zoom != 1f) OverlayText("${ui.zoom.br(1)}×")
                    }
                }
                // top bar
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onExit) { Icon(AppIcons.Back, stringResource(R.string.cap_back), tint = Color.White) }
                    Spacer(Modifier.weight(1f))
                    FilledTonalIconToggleButton(p.grid, { b -> vm.update { it.copy(grid = b) } }) { Icon(AppIcons.Grid, stringResource(R.string.cap_grid)) }
                    TextButton(onClick = { vm.update { it.copy(timer = when (it.timer) { 0 -> 3; 3 -> 10; else -> 0 }) } }) {
                        Text(if (p.timer == 0) stringResource(R.string.cap_timer_off) else stringResource(R.string.cap_timer_s, p.timer), color = Color.White)
                    }
                    FilledTonalIconToggleButton(p.falseColor, { b -> vm.update { it.copy(falseColor = b, zebra = b) } }) { Icon(AppIcons.Tune, stringResource(R.string.cap_monitor)) }
                }
                // bottom controls
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(bottom = Spacing.s), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    ui.error?.let { Text(it.resolveText(), color = MaterialTheme.colorScheme.error, modifier = Modifier.background(Color.Black.copy(alpha = 0.7f)).padding(8.dp)) }
                    ui.status?.let { Text(it.resolveText(), color = Color.White, style = MaterialTheme.typography.labelMedium) }
                    if (p.manual) ManualDials(vm, p, dialTab) { dialTab = it }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        ui.lenses.forEach { l -> FilterChip(l.id == ui.lens?.id, { vm.selectLens(l) }, { Text(l.label) }) }
                        FilterChip(p.manual, { vm.update { it.copy(manual = !it.manual) } }, { Text(stringResource(if (p.manual) R.string.cap_manual else R.string.cap_auto)) })
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        ui.modes.forEach { m -> FilterChip(m == p.mode, { vm.selectMode(m) }, { Text(stringResource(modeLabel(m))) }) }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onOpenGallery) { Text(stringResource(R.string.cap_last_photo), color = Color.White) }
                        Spacer(Modifier.weight(1f))
                        val shutterDesc = stringResource(R.string.cap_shutter)
                        Surface(onClick = { view.performHapticFeedback(HapticFeedbackConstants.CONFIRM); vm.shoot() }, shape = CircleShape, color = Color.White.copy(alpha = 0.15f),
                            modifier = Modifier.size(84.dp), enabled = ui.open && !ui.busy) {
                            Box(contentAlignment = Alignment.Center) {
                                MorphBadge(ui.busy, Modifier.size(68.dp), MaterialShapes.Circle, MaterialShapes.Cookie12Sided, color = if (ui.busy) MaterialTheme.colorScheme.primary else Color.White) {
                                    if (ui.busy) LoadingIndicator(Modifier.size(36.dp), color = Color.Black)
                                }
                                Text(shutterDesc, color = Color.Transparent)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onReveal) { Text(stringResource(R.string.cap_reveal), color = Color.White) }
                    }
                }
                if (p.mode == PhotoMode.FUSION && ui.memoryFrames in 1..5) Text(stringResource(R.string.cap_memory, ui.memoryFrames), color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(Spacing.s))
            }
        }
    }
    LaunchedEffect(ui.status) { if (ui.status != null) { kotlinx.coroutines.delay(2500); vm.clearMessages() } }
}

@Composable
private fun br.com.projetocamera.ui.UiText.resolveText() = resolve(LocalContext.current)

private fun shutterLabel(ns: Long): String = if (ns >= 500_000_000L) "${(ns / 1e9).br(1)} s" else if (ns > 0) "1/${(1e9 / ns).roundToInt()}" else "-"

fun modeLabel(m: PhotoMode): Int = when (m) {
    PhotoMode.LOG_RAW -> R.string.cap_mode_lograw
    PhotoMode.FUSION -> R.string.cap_mode_fusion
    PhotoMode.MAX_RES -> R.string.cap_mode_maxres
    PhotoMode.PORTRAIT -> R.string.cap_mode_portrait
    PhotoMode.NIGHT -> R.string.cap_mode_night
    PhotoMode.JPEG -> R.string.cap_mode_jpeg
}

@Composable
private fun ManualDials(vm: CaptureViewModel, p: CapturePrefs, tab: Int, onTab: (Int) -> Unit) {
    val labels = listOf(R.string.cap_iso, R.string.cap_shutter_speed, R.string.cap_wb, R.string.cap_focus, R.string.cap_ev).map { stringResource(it) }
    val auto = stringResource(R.string.cap_auto)
    val lens = vm.ui.collectAsStateWithLifecycle().value.lens
    Surface(color = Color.Black.copy(alpha = 0.55f), shape = MaterialTheme.shapes.large, modifier = Modifier.padding(horizontal = Spacing.l)) {
        Column(Modifier.padding(Spacing.s)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                labels.forEachIndexed { i, l -> FilterChip(i == tab, { onTab(i) }, { Text(l) }) }
            }
            when (tab) {
                0 -> {
                    val r = lens?.isoRange
                    val list = ISOS.filter { r == null || it in r.lower..r.upper }
                    Dial(list.map { "$it" }, list.indexOf(p.iso).coerceAtLeast(0), { i -> vm.update { it.copy(iso = list[i]) } }, labels[0])
                }
                1 -> {
                    val r = lens?.exposureRange
                    val list = SHUTTERS.filter { r == null || it in r.lower..r.upper }
                    Dial(list.map(::shutterLabel), list.indexOfFirst { it == p.exposureNs }.coerceAtLeast(0), { i -> vm.update { it.copy(exposureNs = list[i]) } }, labels[1])
                }
                2 -> {
                    val vals = listOf(0) + KELVINS
                    Dial(vals.map { if (it == 0) auto else "$it K" }, vals.indexOf(p.kelvin ?: 0).coerceAtLeast(0),
                        { i -> vm.update { it.copy(kelvin = vals[i].takeIf { v -> v > 0 }) } }, labels[2])
                }
                3 -> {
                    val max = lens?.minFocus ?: 0f
                    val steps = (0..20).map { if (it == 0) -1f else max * (it - 1) / 19f }
                    Dial(steps.map { if (it < 0) auto else if (it == 0f) "∞" else "${(1 / it).br(2)} m" }, steps.indexOfFirst { it == (p.focus ?: -1f) }.coerceAtLeast(0),
                        { i -> vm.update { it.copy(focus = steps[i].takeIf { v -> v >= 0 }) } }, labels[3])
                }
                else -> {
                    val evs = (-12..12).map { it / 3.0 }
                    Dial(evs.map { "${if (it >= 0) "+" else ""}${it.br(1)}" }, evs.indexOfFirst { kotlin.math.abs(it - p.ev) < 0.01 }.coerceAtLeast(12),
                        { i -> vm.update { it.copy(ev = evs[i]) } }, labels[4])
                }
            }
        }
    }
}
