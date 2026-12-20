package br.com.projetocamera.studio

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.gl.GlPreviewThread
import br.com.projetocamera.gl.LookSettings
import br.com.projetocamera.gl.ScopeData
import br.com.projetocamera.probe.ui.ScopesView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val FPS_CHOICES = listOf<Pair<String, Double?>>(
    "Original" to null, "23,976" to 24000.0 / 1001, "24" to 24.0, "25" to 25.0,
    "29,97" to 30000.0 / 1001, "30" to 30.0, "50" to 50.0, "60" to 60.0,
)
private val BITRATES = listOf<Pair<String, Int?>>("Auto" to null, "50 Mb/s" to 50, "100 Mb/s" to 100, "200 Mb/s" to 200, "400 Mb/s" to 400)

@Composable
fun StudioScreen(initialUri: Uri?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clips = remember { mutableStateListOf<MediaInfo>() }
    var current by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }

    // ---- look state
    var lookId by remember { mutableStateOf(LookCatalog.default.id) }
    var intensity by remember { mutableFloatStateOf(LookCatalog.default.intensity.toFloat()) }
    var exposure by remember { mutableFloatStateOf(0f) }
    var forcedInput by remember { mutableStateOf<InputCurve?>(null) }
    var adjust by remember { mutableStateOf(LookAdjust()) }
    var gamma by remember { mutableDoubleStateOf(2.4) }
    var view by remember { mutableStateOf(LookSettings.View.LOOK) }
    var falseColor by remember { mutableStateOf(false) }
    var zebra by remember { mutableStateOf(false) }
    var peaking by remember { mutableStateOf(false) }
    // ---- export state
    var fps by remember { mutableStateOf<Double?>(null) }
    var bitrate by remember { mutableStateOf<Int?>(null) }
    var allIntra by remember { mutableStateOf(false) }
    var tenBit by remember { mutableStateOf(true) }
    // ---- preview state
    var scopes by remember { mutableStateOf<ScopeData?>(null) }
    var previewFps by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    var lutBusy by remember { mutableStateOf(false) }

    val clip = clips.getOrNull(current)
    val input = forcedInput ?: clip?.guessedInput ?: InputCurve.SAMSUNG_LOG

    val gl = remember {
        GlPreviewThread(
            wantY2y = true,
            onScopes = { scopes = it },
            onFps = { previewFps = it },
            onError = { status = "GL: ${it.message}" },
        )
    }
    val player = remember { ExoPlayer.Builder(ctx).build().apply { repeatMode = Player.REPEAT_MODE_ONE } }

    DisposableEffect(Unit) {
        player.setVideoSurface(gl.inputSurface)
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0) {
                    gl.srcWidth = videoSize.width; gl.srcHeight = videoSize.height
                    gl.rotationDeg = videoSize.unappliedRotationDegrees
                    gl.redraw()
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            player.release()
            gl.release()
        }
    }

    fun addUris(uris: List<Uri>) {
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                uris.mapNotNull { u ->
                    runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    runCatching { MediaInfo.read(ctx, u) }.onFailure { status = "não abriu ${u.lastPathSegment}: ${it.message}" }.getOrNull()
                }
            }
            val wasEmpty = clips.isEmpty()
            clips += added.filter { a -> clips.none { it.uri == a.uri } }
            if (wasEmpty && clips.isNotEmpty()) current = 0
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addUris(it) }
    LaunchedEffect(initialUri) { initialUri?.let { addUris(listOf(it)) } }

    // load the selected clip in the player
    LaunchedEffect(clip?.uri) {
        val c = clip ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(c.uri))
        player.prepare()
        player.playWhenReady = true
    }
    // playback position
    LaunchedEffect(Unit) {
        while (true) {
            val d = player.duration
            if (d > 0) position = player.currentPosition.toFloat() / d
            delay(250)
        }
    }
    // regenerate the 33³ preview LUTs when the look changes (debounced)
    LaunchedEffect(lookId, adjust, gamma) {
        delay(120)
        lutBusy = true
        val (look, base) = withContext(Dispatchers.Default) {
            LookCatalog.luts(LookCatalog.byId(lookId), LutFactory.PREVIEW_SIZE, gamma, adjust)
        }
        gl.setLuts(look, base)
        gl.redraw()
        lutBusy = false
    }
    // push per-frame settings
    LaunchedEffect(input, exposure, intensity, view, falseColor, zebra, peaking, clip?.colorRange, clip?.colorStandard) {
        gl.settings = LookSettings(
            input = input, exposureEv = exposure.toDouble(), intensity = intensity.toDouble(), view = view,
            falseColor = falseColor, zebra = zebra, peaking = peaking,
            fullRangeYuv = clip?.colorRange == android.media.MediaFormat.COLOR_RANGE_FULL,
            bt2020Matrix = clip?.colorStandard != android.media.MediaFormat.COLOR_STANDARD_BT709,
        )
        gl.redraw()
    }

    val jobs by ExportQueue.jobs.collectAsState()
    val pm = remember { ctx.getSystemService(PowerManager::class.java) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Voltar") }
            Text("Estúdio", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Button(onClick = { picker.launch(arrayOf("video/*")) }) { Text("Importar") }
        }

        // ---------------------------------------------------------------- preview
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            AndroidView(
                factory = { c ->
                    SurfaceView(c).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) { gl.setOutput(h.surface) }
                            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { gl.setOutput(h.surface) }
                            override fun surfaceDestroyed(h: SurfaceHolder) { gl.setOutput(null) }
                        })
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (clip == null) {
                Text("Importe um vídeo gravado em Samsung Log (ou HLG / Rec.709).", color = Color.Gray, modifier = Modifier.align(Alignment.Center).padding(16.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (player.isPlaying) player.pause() else player.play() }, enabled = clip != null) { Text(if (playing) "Pausar" else "Tocar") }
            Slider(value = position, onValueChange = { position = it; if (player.duration > 0) player.seekTo((it * player.duration).toLong()) }, modifier = Modifier.weight(1f), enabled = clip != null)
            Text("%.0f fps".format(previewFps), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(52.dp).padding(start = 6.dp))
        }
        clip?.let { Text(it.name + " · " + it.describe(), style = MaterialTheme.typography.labelSmall) }
        if (clip?.isPq == true) {
            Text("Clipe HDR10/PQ: entrada PQ ainda não implementada; o look sairá errado.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        if (lutBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        ScopesView(scopes, Modifier.fillMaxWidth())

        if (clips.size > 1) {
            ChipRow("Clipes") {
                clips.forEachIndexed { i, c ->
                    FilterChip(selected = i == current, onClick = { current = i }, label = { Text(c.name.take(22)) })
                }
            }
        }

        // ---------------------------------------------------------------- monitoring
        ChipRow("Ver") {
            FilterChip(view == LookSettings.View.LOOK, { view = LookSettings.View.LOOK }, { Text("Look") })
            FilterChip(view == LookSettings.View.BASE, { view = LookSettings.View.BASE }, { Text("Base") })
            FilterChip(view == LookSettings.View.SOURCE, { view = LookSettings.View.SOURCE }, { Text("Original (Log)") })
            FilterChip(falseColor, { falseColor = !falseColor }, { Text("Falsa cor") })
            FilterChip(zebra, { zebra = !zebra }, { Text("Zebra 95%") })
            FilterChip(peaking, { peaking = !peaking }, { Text("Foco") })
        }
        if (falseColor) {
            Text("Falsa cor (stops vs cinza 18%): roxo < −5,5 · azul < −3,5 · verde ±0,5 · rosa pele +0,4…+1,1 · amarelo > +4,4 · vermelho > +5,4", style = MaterialTheme.typography.labelSmall)
        }

        HorizontalDivider()
        // ---------------------------------------------------------------- look
        ChipRow("Look") {
            LookCatalog.choices.forEach { c ->
                FilterChip(selected = c.id == lookId, onClick = { lookId = c.id; intensity = c.intensity.toFloat() }, label = { Text(c.nome) })
            }
        }
        Text(LookCatalog.byId(lookId).desc, style = MaterialTheme.typography.bodySmall)
        LabeledSlider("Intensidade", intensity, 0f..1f, "%.0f%%".format(intensity * 100)) { intensity = it }
        LabeledSlider("Exposição", exposure, -3f..3f, "%+.2f EV".format(exposure)) { exposure = it }
        ChipRow("Entrada") {
            FilterChip(forcedInput == null, { forcedInput = null }, { Text("Auto (${clip?.guessedInput?.label ?: "—"})") })
            InputCurve.entries.forEach { ic -> FilterChip(forcedInput == ic, { forcedInput = ic }, { Text(ic.label) }) }
        }
        ChipRow("Gama de saída") {
            FilterChip(gamma == 2.4, { gamma = 2.4 }, { Text("2,4 (Rec.709 / TV)") })
            FilterChip(gamma == 2.2, { gamma = 2.2 }, { Text("2,2 (celular)") })
        }

        Text("Ajustes finos", style = MaterialTheme.typography.titleSmall)
        LabeledSlider("Temperatura", adjust.warm.toFloat(), -1500f..1500f, "%+.0f K".format(adjust.warm)) { adjust = adjust.copy(warm = it.toDouble()) }
        LabeledSlider("Tint", adjust.tint.toFloat(), -0.02f..0.02f, "%+.3f".format(adjust.tint)) { adjust = adjust.copy(tint = it.toDouble()) }
        LabeledSlider("Saturação", adjust.sat.toFloat(), 0.5f..1.5f, "×%.2f".format(adjust.sat)) { adjust = adjust.copy(sat = it.toDouble()) }
        LabeledSlider("Contraste", adjust.contrast.toFloat(), 0.85f..1.15f, "×%.2f".format(adjust.contrast)) { adjust = adjust.copy(contrast = it.toDouble()) }
        LabeledSlider("Realces (ombro)", adjust.highlight.toFloat(), 0.5f..2f, "×%.2f".format(adjust.highlight)) { adjust = adjust.copy(highlight = it.toDouble()) }
        LabeledSlider("Pele (ímã)", adjust.skin.toFloat(), 0f..1.5f, "×%.2f".format(adjust.skin)) { adjust = adjust.copy(skin = it.toDouble()) }
        LabeledSlider("Céu", adjust.sky.toFloat(), 0.7f..1.3f, "×%.2f".format(adjust.sky)) { adjust = adjust.copy(sky = it.toDouble()) }
        if (!adjust.isIdentity) TextButton(onClick = { adjust = LookAdjust() }) { Text("Zerar ajustes") }

        HorizontalDivider()
        // ---------------------------------------------------------------- export
        Text("Exportar (HEVC ${if (tenBit) "10-bit" else "8-bit"} Rec.709, áudio original)", style = MaterialTheme.typography.titleSmall)
        ChipRow("FPS") { FPS_CHOICES.forEach { (l, v) -> FilterChip(fps == v, { fps = v }, { Text(l) }) } }
        if (clip?.vfr == true && fps == null) Text("Este clipe tem fps variável: escolha um fps constante para editar sem dessincronizar.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        ChipRow("Taxa") { BITRATES.forEach { (l, v) -> FilterChip(bitrate == v, { bitrate = v }, { Text(l) }) } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(tenBit, { tenBit = it }); Text("10-bit")
            Switch(allIntra, { allIntra = it }); Text("Só quadros-chave (edição)")
        }
        if (!ExportQueue.supported) Text("Exportação exige Android 15 ou mais novo (o preview e o .cube funcionam).", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        val thermal = pm.currentThermalStatus
        if (thermal >= PowerManager.THERMAL_STATUS_MODERATE) {
            Text("Aparelho aquecido (nível $thermal): a exportação pode ficar lenta ou pausar.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = clips.isNotEmpty(), onClick = {
                ExportQueue.enqueue(ctx, clips.map { c ->
                    c to ExportSettings(
                        lookId = lookId, intensity = intensity.toDouble(), adjust = adjust,
                        input = forcedInput ?: c.guessedInput, exposureEv = exposure.toDouble(),
                        fullRangeYuv = c.colorRange == android.media.MediaFormat.COLOR_RANGE_FULL,
                        gamma = gamma, targetFps = fps, bitrateMbps = bitrate, allIntra = allIntra, tenBit = tenBit,
                    )
                })
                status = "${clips.size} clipe(s) na fila"
            }) { Text(if (clips.size > 1) "Exportar ${clips.size} clipes" else "Exportar vídeo") }
            OutlinedButton(onClick = {
                scope.launch {
                    status = "gerando .cube 65³…"
                    status = runCatching {
                        withContext(Dispatchers.Default) { CubeExport.save(ctx, lookId, intensity.toDouble(), adjust, gamma, LutFactory.EXPORT_SIZE) }
                        ".cube salvo em Downloads/ProjetoCamera"
                    }.getOrElse { "erro no .cube: ${it.message}" }
                }
            }) { Text("Salvar .cube") }
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.labelMedium)

        if (jobs.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Fila", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { ExportQueue.clearFinished() }) { Text("Limpar concluídos") }
            }
            jobs.forEach { j -> JobRow(j) }
        }
    }
}

@Composable
private fun JobRow(j: ExportJob) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(j.info.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            if (j.state is JobState.Waiting || j.state is JobState.Running) TextButton(onClick = { ExportQueue.cancel(j.id) }) { Text("Cancelar") }
        }
        when (val s = j.state) {
            JobState.Waiting -> Text("na fila", style = MaterialTheme.typography.labelSmall)
            is JobState.Running -> {
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                Text(s.message, style = MaterialTheme.typography.labelSmall)
            }
            is JobState.Done -> Text(
                "pronto · %d quadros · %.1f× tempo real · %s · %d Mb/s%s".format(
                    s.result.frames, s.result.realtimeFactor, if (s.result.tenBitUsed) "10-bit" else "8-bit", s.result.bitrate / 1_000_000,
                    if (s.result.warnings.isEmpty()) "" else " · " + s.result.warnings.joinToString("; ")),
                style = MaterialTheme.typography.labelSmall, color = Color(0xFF7BC47F),
            )
            is JobState.Failed -> Text("erro: ${s.message}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            JobState.Cancelled -> Text("cancelado", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ChipRow(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(64.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(96.dp))
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(64.dp).padding(start = 6.dp))
    }
}
