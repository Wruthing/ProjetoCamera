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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import br.com.projetocamera.ui.MorphBadge
import br.com.projetocamera.ui.MorphCard
import br.com.projetocamera.ui.SectionCard
import br.com.projetocamera.ui.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Opens the system picker already in the Samsung camera folder (DCIM/Camera). */
class OpenCameraFolder : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).apply {
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:DCIM/Camera"))
    }
}

fun openSamsungCamera(ctx: Context, action: String = MediaStore.INTENT_ACTION_VIDEO_CAMERA): Boolean {
    val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { ctx.startActivity(Intent(i).setPackage("com.sec.android.app.camera")) }.recoverCatching { ctx.startActivity(i) }.isSuccess
}

/** "Gravar em Samsung Log": steps + open Samsung camera + import the last recording. */
@Composable
fun LogDialog(onDismiss: () -> Unit, onImported: (List<Uri>) -> Unit) {
    val ctx = LocalContext.current
    val noApp = stringResource(R.string.log_no_camera_app)
    val picker = rememberLauncherForActivityResult(OpenCameraFolder()) { if (it.isNotEmpty()) onImported(it) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.log_title)) },
        text = { Text(stringResource(R.string.log_steps)) },
        confirmButton = {
            TextButton(onClick = { if (!openSamsungCamera(ctx)) ErrorLog.record("log", noApp); onDismiss() }) {
                Text(stringResource(R.string.log_open_samsung))
            }
        },
        dismissButton = { TextButton(onClick = { picker.launch(arrayOf("video/*")) }) { Text(stringResource(R.string.log_import_last)) } },
    )
}

data class LatestMedia(val uri: Uri, val isVideo: Boolean, val name: String)

/** Newest file in the app folders (MediaStore; no permission needed for our own files). */
fun latestMedia(ctx: Context): LatestMedia? = runCatching {
    val col = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
    val proj = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.DISPLAY_NAME)
    val sel = "(${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?) AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,3)"
    ctx.contentResolver.query(col, proj, sel, arrayOf("Movies/ProjetoCamera%", "Pictures/ProjetoCamera%"), "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
        if (!c.moveToFirst()) return@use null
        val id = c.getLong(0); val video = c.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        LatestMedia(ContentUris.withAppendedId(base, id), video, c.getString(2) ?: "")
    }
}.getOrNull()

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
    val caps = remember { CapabilityStore.load(ctx) }
    val latest by produceState<LatestMedia?>(null) { value = withContext(Dispatchers.IO) { latestMedia(ctx) } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MorphBadge(true, Modifier.size(52.dp), MaterialShapes.Circle, MaterialShapes.Cookie9Sided) {
                Icon(AppIcons.Aperture, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.padding(start = Spacing.m)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, onClick = onProbe) {
            Text(
                caps?.let { c -> stringResource(R.string.home_device, DeviceSummary.line(c) ?: stringResource(R.string.home_device_none)) }
                    ?: stringResource(R.string.home_device_unknown),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(Spacing.l),
            )
        }
        SectionCard(stringResource(R.string.home_latest)) {
            val l = latest
            if (l == null) {
                Text(stringResource(R.string.home_latest_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val thumb = rememberThumbnail(l.uri)
                Surface(onClick = { onOpen(GalleryRoute) }, shape = RoundedCornerShape(20.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                        if (thumb != null) Image(thumb, l.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else LoadingIndicator(Modifier.align(Alignment.Center))
                    }
                }
                Text(l.name, style = MaterialTheme.typography.labelMedium)
            }
        }
        MorphCard(stringResource(R.string.nav_studio), stringResource(R.string.home_studio_desc), AppIcons.Movie, { onOpen(StudioRoute) })
        MorphCard(stringResource(R.string.nav_photo), stringResource(R.string.home_photo_desc), AppIcons.Camera, { onOpen(PhotoRoute) },
            from = MaterialShapes.Sunny, to = MaterialShapes.Flower)
        MorphCard(stringResource(R.string.nav_camera), stringResource(R.string.home_camera_desc), AppIcons.Videocam, { onOpen(CameraRoute) },
            from = MaterialShapes.Pill, to = MaterialShapes.Burst)
        MorphCard(stringResource(R.string.nav_gallery), stringResource(R.string.home_gallery_desc), AppIcons.Gallery, { onOpen(GalleryRoute) },
            from = MaterialShapes.Square, to = MaterialShapes.Clover8Leaf)
        MorphCard(stringResource(R.string.home_log), stringResource(R.string.home_log_desc), AppIcons.Record, { logOpen = true },
            from = MaterialShapes.Gem, to = MaterialShapes.SoftBurst)
        MorphCard(stringResource(R.string.home_probe), stringResource(R.string.home_probe_desc), AppIcons.Search, onProbe,
            from = MaterialShapes.Pentagon, to = MaterialShapes.Cookie12Sided)
    }
    if (logOpen) LogDialog(onDismiss = { logOpen = false }, onImported = { Incoming.offer(IncomingKind.VIDEO, it); logOpen = false })
}

@Composable
fun FirstRunContent(running: Boolean, step: String, hasCamera: Boolean, onGrant: () -> Unit, onSkip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.l, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MorphBadge(running, Modifier.size(120.dp), MaterialShapes.Cookie12Sided, MaterialShapes.SoftBurst) {
            Icon(AppIcons.Aperture, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(stringResource(R.string.probe_first_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.probe_first_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (running) {
            LoadingIndicator(Modifier.size(64.dp))
            Text(step, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
        } else {
            if (!hasCamera) {
                Text(stringResource(R.string.probe_first_need_camera), style = MaterialTheme.typography.bodySmall)
                Button(onClick = onGrant) { Text(stringResource(R.string.probe_first_grant)) }
            }
            TextButton(onClick = onSkip) { Text(stringResource(R.string.probe_first_skip)) }
        }
    }
}

@Composable
fun MoreScreen(app: App, onProbe: () -> Unit, onDiagnostics: () -> Unit, onLuts: () -> Unit) {
    val prefs by app.prefs.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Text(stringResource(R.string.more_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = Spacing.s))
        MoreItem(stringResource(br.com.projetocamera.ui.R.string.lut_library), stringResource(R.string.more_luts_desc), AppIcons.Layers, onLuts)
        MoreItem(stringResource(R.string.more_probe), stringResource(R.string.more_probe_desc), AppIcons.Search, onProbe)
        MoreItem(stringResource(R.string.more_diag), stringResource(R.string.more_diag_desc), AppIcons.Info, onDiagnostics)
        HorizontalDivider()
        ListItem(
            headlineContent = { Text(stringResource(R.string.more_dynamic)) },
            supportingContent = { Text(stringResource(R.string.more_dynamic_desc)) },
            trailingContent = { Switch(prefs.dynamicColor, { b -> app.prefs.update { it.copy(dynamicColor = b) } }) },
        )
    }
}

@Composable
fun MoreItem(title: String, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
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
        append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\n")
        append("== ").append(ctx.getString(R.string.diag_features)).append(" ==\n")
        Features.list(caps).forEach { f ->
            append("- ").append(ctx.getString(f.nameRes)).append(": ").append(
                ctx.getString(when (f.state) { FeatureState.OK -> R.string.diag_state_ok; FeatureState.DEVICE_TEST -> R.string.diag_state_device; FeatureState.OFF -> R.string.diag_state_off }),
            )
            f.reasonRes?.let { append(" (").append(ctx.getString(it)).append(')') }
            append('\n')
        }
        append("\n== ").append(ctx.getString(R.string.diag_errors)).append(" ==\n")
        ErrorLog.recent(80).ifEmpty { listOf(ctx.getString(R.string.diag_no_errors)) }.forEach { append(it).append('\n') }
        if (caps != null) append("\n== Sondagem ==\n").append(br.com.projetocamera.probe.ReportText.summary(caps))
    }
}

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    val shareTitle = stringResource(R.string.diag_share)
    LaunchedEffect(Unit) { text = withContext(Dispatchers.IO) { diagnosticsText(ctx) } }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(AppIcons.Back, stringResource(br.com.projetocamera.ui.R.string.ui_back)) }
            Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.headlineSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Button(onClick = {
                val f = java.io.File(java.io.File(ctx.cacheDir, "relatorios").apply { mkdirs() }, "diagnostico.txt")
                f.writeText(text)
                CrashReporter.share(ctx, f, shareTitle)
            }, enabled = text.isNotEmpty()) {
                Icon(AppIcons.Share, null); Text(stringResource(R.string.diag_share), Modifier.padding(start = 6.dp))
            }
            OutlinedButton(onClick = { ErrorLog.clear(); text = diagnosticsText(ctx) }) { Text(stringResource(R.string.diag_clear_errors)) }
        }
        SelectionContainer(Modifier.weight(1f)) {
            Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
    }
}

@Composable
fun PhotoTab(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        IconButton(onClick = onBack) { Icon(AppIcons.Back, stringResource(br.com.projetocamera.ui.R.string.ui_back)) }
        Text(stringResource(R.string.placeholder_photo_title), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = { openSamsungCamera(ctx, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA) }) { Text(stringResource(R.string.open_samsung_photo)) }
    }
}

@Composable
fun CameraTab(onBack: () -> Unit) {
    var logOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        IconButton(onClick = onBack) { Icon(AppIcons.Back, stringResource(br.com.projetocamera.ui.R.string.ui_back)) }
        Text(stringResource(R.string.placeholder_camera_title), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = { logOpen = true }) { Text(stringResource(R.string.home_log)) }
    }
    if (logOpen) LogDialog(onDismiss = { logOpen = false }, onImported = { Incoming.offer(IncomingKind.VIDEO, it); logOpen = false })
}

@Composable
fun SimpleGallery() {
    val ctx = LocalContext.current
    val latest by produceState<LatestMedia?>(null) { value = withContext(Dispatchers.IO) { latestMedia(ctx) } }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Text(stringResource(R.string.nav_gallery), style = MaterialTheme.typography.headlineSmall)
        val l = latest
        if (l == null) Text(stringResource(R.string.home_latest_none))
        else {
            val thumb = rememberThumbnail(l.uri)
            if (thumb != null) Image(thumb, l.name, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Crop)
            Text(l.name)
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, backgroundColor = 0xFF0F0D0A)
@Composable
private fun FirstRunPreview() {
    br.com.projetocamera.ui.ProjetoCameraTheme { Surface { FirstRunContent(running = true, step = "codificadores", hasCamera = true, onGrant = {}, onSkip = {}) } }
}
