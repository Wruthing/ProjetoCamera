package br.com.projetocamera.app

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import br.com.projetocamera.ui.primaryAction
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import br.com.projetocamera.probe.ProbeRunner
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.projetocamera.probe.CapabilityStore
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.br
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import br.com.projetocamera.ui.MorphBadge
import br.com.projetocamera.ui.MorphCard
import br.com.projetocamera.ui.SectionCard
import br.com.projetocamera.ui.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LatestMedia(val uri: Uri, val isVideo: Boolean, val name: String)

/** Newest files in the app folders (MediaStore; no permission needed for our own files). */
fun recentMedia(ctx: Context, n: Int): List<LatestMedia> = runCatching {
    val col = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
    val proj = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.DISPLAY_NAME)
    val sel = "(${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?) AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,3)"
    val out = ArrayList<LatestMedia>()
    ctx.contentResolver.query(col, proj, sel, arrayOf("Movies/ProjetoCamera%", "Pictures/ProjetoCamera%"), "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
        while (c.moveToNext() && out.size < n) {
            val id = c.getLong(0); val video = c.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
            val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            out += LatestMedia(ContentUris.withAppendedId(base, id), video, c.getString(2) ?: "")
        }
    }
    out
}.getOrDefault(emptyList())

@Composable
fun rememberThumbnail(uri: Uri?, size: Int = 512): ImageBitmap? {
    val ctx = LocalContext.current
    val s by produceState<ImageBitmap?>(null, uri) {
        value = uri?.let { u -> withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.loadThumbnail(u, Size(size, size), null).asImageBitmap() }.getOrNull() } }
    }
    return s
}

@Composable
fun HomeScreen(onOpen: (Any) -> Unit, onProbe: () -> Unit) {
    val ctx = LocalContext.current
    var logOpen by remember { mutableStateOf(false) }
    val caps by produceState<br.com.projetocamera.probe.Capabilities?>(null) { value = withContext(Dispatchers.IO) { CapabilityStore.load(ctx) } }
    val recent by produceState<List<LatestMedia>>(emptyList()) { value = withContext(Dispatchers.IO) { recentMedia(ctx, 6) } }
    val last = br.com.projetocamera.ui.LastProject.state?.collectAsStateWithLifecycle()?.value
    val importLast = rememberLauncherForActivityResult(br.com.projetocamera.ui.OpenCameraFolder()) { uris ->
        // each file to its screen (video to the Studio, photo to Fotos)
        val byKind = uris.groupBy { u -> runCatching { Incoming.classify(ctx.contentResolver, u, null) }.getOrDefault(IncomingKind.UNKNOWN) }
        byKind.forEach { (k, l) -> if (k != IncomingKind.UNKNOWN) Incoming.offer(k, l) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MorphBadge(true, Modifier.size(52.dp), MaterialShapes.Circle, MaterialShapes.Cookie9Sided) {
                Icon(AppIcons.Aperture, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.padding(start = Spacing.m).weight(1f)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            br.com.projetocamera.ui.HelpButton(stringResource(R.string.help_home))
        }
        // the one highlight of Home (P4.1/P4.4): pick up where you left off
        if (last != null && last.uri.isNotEmpty()) {
            val thumb = rememberThumbnail(Uri.parse(last.uri), 384)
            val kind = if (last.kind == br.com.projetocamera.ui.LastProject.VIDEO) IncomingKind.VIDEO else IncomingKind.PHOTO
            Surface(onClick = { Incoming.offer(kind, listOf(Uri.parse(last.uri))) }, shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().primaryAction()) {
                Row(Modifier.padding(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(96.dp, 64.dp).clip(RoundedCornerShape(12.dp))) {
                        if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Icon(if (kind == IncomingKind.VIDEO) AppIcons.Movie else AppIcons.Aperture, null, Modifier.align(Alignment.Center))
                    }
                    Column(Modifier.padding(start = Spacing.m).weight(1f)) {
                        Text(stringResource(R.string.home_continue), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(last.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(stringResource(R.string.home_continue_look, br.com.projetocamera.color.LookCatalog.byId(last.lookId).nome, (last.intensity * 100).toInt()),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
        }
        // quick access (P4.4)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            androidx.compose.material3.FilledTonalButton(onClick = { logOpen = true }, modifier = Modifier.weight(1f)) {
                Icon(AppIcons.Record, null); Text(stringResource(R.string.home_log_short), Modifier.padding(start = 6.dp), maxLines = 2)
            }
            androidx.compose.material3.FilledTonalButton(onClick = { importLast.launch(arrayOf("video/*", "image/*")) }, modifier = Modifier.weight(1f)) {
                Icon(AppIcons.Folder, null); Text(stringResource(R.string.home_import_last), Modifier.padding(start = 6.dp), maxLines = 2)
            }
        }
        // the last 6 items of the Gallery
        if (recent.isNotEmpty()) {
            Text(stringResource(R.string.home_latest), style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                items(recent, key = { it.uri.toString() }, contentType = { "recente" }) { m ->
                    val t = rememberThumbnail(m.uri, 256)
                    Surface(onClick = { onOpen(GalleryRoute) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.size(96.dp).semantics { contentDescription = m.name }) {
                        if (t != null) Image(t, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Box(Modifier.fillMaxSize()) { Icon(if (m.isVideo) AppIcons.Movie else AppIcons.Aperture, null, Modifier.align(Alignment.Center)) }
                    }
                }
            }
        }
        MorphCard(stringResource(R.string.nav_studio), stringResource(R.string.home_studio_desc), AppIcons.Movie, { onOpen(StudioRoute) })
        MorphCard(stringResource(R.string.nav_photo), stringResource(R.string.home_photo_desc), AppIcons.Aperture, { onOpen(PhotoRoute) },
            from = MaterialShapes.Sunny, to = MaterialShapes.Flower)
        MorphCard(stringResource(R.string.nav_gallery), stringResource(R.string.home_gallery_desc), AppIcons.Gallery, { onOpen(GalleryRoute) },
            from = MaterialShapes.Square, to = MaterialShapes.Clover8Leaf)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, onClick = onProbe) {
            Text(
                caps?.let { c -> stringResource(R.string.home_device, DeviceSummary.line(c) ?: stringResource(R.string.home_device_none)) }
                    ?: stringResource(R.string.home_device_unknown),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(Spacing.l),
            )
        }
    }
    if (logOpen) br.com.projetocamera.ui.SamsungLogDialog(onDismiss = { logOpen = false }, onImported = { Incoming.offer(IncomingKind.VIDEO, it); logOpen = false; onOpen(StudioRoute) })
}

@Composable
fun MoreScreen(app: App, onDiagnostics: () -> Unit, onLuts: () -> Unit, onStorage: () -> Unit, onAbout: () -> Unit) {
    val prefs by app.prefs.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.more_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(bottom = Spacing.s))
            br.com.projetocamera.ui.HelpButton(stringResource(R.string.help_more))
        }
        MoreItem(stringResource(br.com.projetocamera.ui.R.string.lut_library), stringResource(R.string.more_luts_desc), AppIcons.Layers, onLuts)
        MoreItem(stringResource(R.string.more_diag), stringResource(R.string.more_diag_desc), AppIcons.Info, onDiagnostics)
        MoreExtraItems(onStorage, onAbout, onTutorial = { app.prefs.update { it.copy(tutorialDone = false) } })
        HorizontalDivider()
        PersonalizeSection(app, prefs)
        ListItem(
            headlineContent = { Text(stringResource(R.string.more_dynamic)) },
            supportingContent = { Text(stringResource(R.string.more_dynamic_desc)) },
            trailingContent = { Switch(prefs.dynamicColor, { b -> app.prefs.update { it.copy(dynamicColor = b) } }) },
        )
    }
}

/** Mais > Personalizar (P4.5): theme, accent, haptics, Gallery grid. The app is pt-BR only. */
@Composable
fun PersonalizeSection(app: App, prefs: AppPrefs) {
    Text(stringResource(R.string.pers_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.s))
    br.com.projetocamera.ui.ChipRow(stringResource(R.string.pers_theme)) {
        listOf(br.com.projetocamera.ui.ThemeChoice.SISTEMA to R.string.pers_theme_system, br.com.projetocamera.ui.ThemeChoice.CLARO to R.string.pers_theme_light,
            br.com.projetocamera.ui.ThemeChoice.ESCURO to R.string.pers_theme_dark).forEach { (t, l) ->
            androidx.compose.material3.FilterChip(prefs.theme == t, { app.prefs.update { it.copy(theme = t) } }, { Text(stringResource(l)) })
        }
    }
    br.com.projetocamera.ui.ChipRow(stringResource(R.string.pers_accent)) {
        br.com.projetocamera.ui.AccentColor.entries.forEach { a ->
            androidx.compose.material3.FilterChip(prefs.accent == a, { app.prefs.update { it.copy(accent = a) } }, { Text(stringResource(a.label)) },
                leadingIcon = { androidx.compose.foundation.layout.Box(Modifier.size(14.dp).background(androidx.compose.ui.graphics.Color(a.darkPrimary), androidx.compose.foundation.shape.CircleShape)) })
        }
    }
    Text(stringResource(R.string.pers_accent_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    br.com.projetocamera.ui.ChipRow(stringResource(R.string.pers_haptics)) {
        listOf(0 to R.string.pers_haptics_off, 1 to R.string.pers_haptics_light, 2 to R.string.pers_haptics_normal).forEach { (h, l) ->
            androidx.compose.material3.FilterChip(prefs.haptics == h, { app.prefs.update { it.copy(haptics = h) } }, { Text(stringResource(l)) })
        }
    }
    br.com.projetocamera.ui.ChipRow(stringResource(R.string.pers_grid)) {
        listOf(0 to R.string.pers_grid_small, 1 to R.string.pers_grid_medium, 2 to R.string.pers_grid_large).forEach { (g, l) ->
            androidx.compose.material3.FilterChip(prefs.gridSize == g, { app.prefs.update { it.copy(gridSize = g) } }, { Text(stringResource(l)) })
        }
    }
    Text(stringResource(R.string.pers_language), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun MoreItem(title: String, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.semantics { contentDescription = "$title. $desc" }) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(desc) },
            leadingContent = { Icon(icon, null) },
            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        )
    }
}

fun diagnosticsText(ctx: Context): String {
    val caps = CapabilityStore.load(ctx)
    return buildString {
        append("ProjetoCamera ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append(ctx.getString(R.string.about_build, BuildConfig.GIT_HASH, BuildConfig.BUILD_DATE, BuildConfig.GIT_BRANCH)).append('\n')
        StartupLog.recent(ctx).takeIf { it.isNotEmpty() }?.let { l ->
            append(ctx.getString(R.string.diag_startup, l.last(), l.sorted()[l.size / 2], l.size)).append('\n')
        }
        append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\n")
        append("== ").append(ctx.getString(R.string.diag_features)).append(" ==\n")
        Features.list(caps).forEach { f ->
            append("- ").append(ctx.getString(f.nameRes)).append(": ").append(
                ctx.getString(when (f.state) { FeatureState.OK -> R.string.diag_state_ok; FeatureState.DEVICE_TEST -> R.string.diag_state_device; FeatureState.OFF -> R.string.diag_state_off }),
            )
            f.reasonRes?.let { append(" (").append(ctx.getString(it)).append(')') }
            append('\n')
        }
        // P5.6: memory, temperature, space, last exports and the photo preview path
        append("\n== ").append(ctx.getString(R.string.diag_system)).append(" ==\n")
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        val rt = Runtime.getRuntime()
        append(ctx.getString(R.string.diag_heap, am.memoryClass, am.largeMemoryClass, rt.maxMemory() / 1048576, (rt.totalMemory() - rt.freeMemory()) / 1048576)).append('\n')
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        append(ctx.getString(R.string.diag_thermal, pm.currentThermalStatus)).append('\n')
        val free = runCatching { android.os.StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(-1L)
        append(ctx.getString(R.string.diag_free, br.com.projetocamera.ui.formatBytes(free))).append('\n')
        append(ctx.getString(R.string.diag_preview_path, br.com.projetocamera.ui.ExportStats.photoPreviewPath ?: ctx.getString(R.string.diag_not_used))).append('\n')
        for (tipo in listOf("video", "foto")) {
            val st = br.com.projetocamera.ui.ExportStats.read(ctx, tipo) ?: continue
            append(ctx.getString(R.string.diag_last_export, tipo, st.segundos.br(1), st.detalhes.joinToString(", "))).append('\n')
        }
        append("\n== ").append(ctx.getString(R.string.diag_errors)).append(" ==\n")
        // the last 20 lines, without file names, paths or URIs
        ErrorLog.recent(20).map { br.com.projetocamera.ui.Redact.line(it) }.ifEmpty { listOf(ctx.getString(R.string.diag_no_errors)) }.forEach { append(it).append('\n') }
        if (caps != null) append("\n== Sondagem ==\n").append(br.com.projetocamera.probe.ReportText.summary(caps))
    }
}

@Composable
fun DiagnosticsScreen(onBack: () -> Unit, onProbeReport: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var probing by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf("") }
    var version by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.diag_share)
    LaunchedEffect(version) { text = withContext(Dispatchers.IO) { diagnosticsText(ctx) } }
    fun runProbe() {
        probing = true
        scope.launch {
            runCatching { ProbeRunner.run(ctx, ProbeRunner.Mode.RAPIDA) { step = it } }.onFailure { ErrorLog.record("probe", it) }
            probing = false; version++
        }
    }
    // the device test asks for CAMERA only now, when the owner chooses to run it (D19)
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) runProbe() }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(AppIcons.Back, stringResource(br.com.projetocamera.ui.R.string.ui_back)) }
            Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            br.com.projetocamera.ui.HelpButton(stringResource(R.string.help_diag))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Button(onClick = {
                val f = java.io.File(java.io.File(ctx.cacheDir, "relatorios").apply { mkdirs() }, "diagnostico.txt")
                f.writeText(text)
                CrashReporter.share(ctx, f, shareTitle)
            }, enabled = text.isNotEmpty()) {
                Icon(AppIcons.Share, null); Text(stringResource(R.string.diag_share), Modifier.padding(start = 6.dp))
            }
            OutlinedButton(onClick = { ErrorLog.clear(); version++ }) { Text(stringResource(R.string.diag_clear_errors)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) runProbe()
                else camPerm.launch(Manifest.permission.CAMERA)
            }, enabled = !probing) { Text(stringResource(R.string.diag_run_probe)) }
            TextButton(onClick = onProbeReport) { Text(stringResource(R.string.diag_probe_report)) }
        }
        if (probing) {
            Row(verticalAlignment = Alignment.CenterVertically) { LoadingIndicator(Modifier.size(32.dp)); Text(step, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 8.dp)) }
        }
        Text(stringResource(R.string.diag_probe_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer(Modifier.weight(1f)) {
            Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
    }
}

