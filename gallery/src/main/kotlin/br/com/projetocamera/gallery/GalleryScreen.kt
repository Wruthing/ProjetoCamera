package br.com.projetocamera.gallery

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.BeforeAfterSplit
import br.com.projetocamera.ui.EmptyState
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.Tag
import br.com.projetocamera.ui.br
import br.com.projetocamera.ui.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

private sealed interface Entry {
    data class Header(val day: LocalDate) : Entry
    data class Item(val index: Int, val item: GalleryItem) : Entry
}

fun typeLabel(t: ItemType): Int = when (t) {
    ItemType.VIDEO_EXPORTADO -> R.string.type_video_export
    ItemType.VIDEO_CAMERA -> R.string.type_video_camera
    ItemType.FOTO_REVELADA -> R.string.type_photo
    ItemType.FOTO_LOG -> R.string.type_photo_log
    ItemType.DNG -> R.string.type_dng
    ItemType.CUBE -> R.string.type_cube
    ItemType.OUTRO -> R.string.type_other
}

@Composable
fun GalleryScreen(onOpenStudio: () -> Unit, onOpenPhoto: () -> Unit, gridMin: androidx.compose.ui.unit.Dp = 112.dp, vm: GalleryViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    var pendingDelete by remember { mutableStateOf<Set<String>>(emptySet()) }
    val deleter = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) vm.onDeleted(pendingDelete)
        pendingDelete = emptySet()
    }
    val askDelete: (Set<String>) -> Unit = { keys ->
        vm.deleteRequest(keys)?.let { pendingDelete = keys; deleter.launch(IntentSenderRequest.Builder(it).build()) }
    }
    LaunchedEffect(ui.message) { ui.message?.let { snack.showSnackbar(it.resolve(ctx)); vm.clearMessage() } }
    BackHandler(enabled = ui.detail != null || ui.selection.isNotEmpty()) { if (ui.detail != null) vm.closeDetail() else vm.clearSelection() }

    Box(Modifier.fillMaxSize()) {
        SharedTransitionLayout {
            AnimatedContent(targetState = ui.detail, label = "galeria") { detail ->
                if (detail == null) {
                    GridView(vm, ui, this@SharedTransitionLayout, this@AnimatedContent, askDelete, gridMin)
                } else {
                    DetailView(vm, ui, detail, this@SharedTransitionLayout, this@AnimatedContent, askDelete, onOpenStudio, onOpenPhoto)
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridView(
    vm: GalleryViewModel,
    ui: GalleryUi,
    shared: SharedTransitionScope,
    avs: AnimatedVisibilityScope,
    askDelete: (Set<String>) -> Unit,
    gridMin: androidx.compose.ui.unit.Dp,
) {
    val ctx = LocalContext.current
    val prefs by vm.store.state.collectAsStateWithLifecycle()
    var sortOpen by remember { mutableStateOf(false) }
    val entries = remember(ui.visible) {
        val out = ArrayList<Entry>()
        var idx = 0
        for ((day, list) in GalleryLogic.groupByDay(ui.visible)) {
            out += Entry.Header(day)
            for (i in list) out += Entry.Item(idx++, i)
        }
        out
    }
    val groupCount = remember(ui.all) { ui.all.groupingBy { it.meta.grupoId }.eachCount() }
    val state = rememberLazyStaggeredGridState()
    val stickyDay by remember(entries) {
        derivedStateOf {
            val first = state.firstVisibleItemIndex
            (entries.getOrNull(first) as? Entry.Item)?.let { e -> entries.subList(0, first).lastOrNull { it is Entry.Header } as? Entry.Header }?.day
        }
    }
    val fmt = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale("pt", "BR")) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.gal_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            br.com.projetocamera.ui.HelpButton(stringResource(R.string.help_gallery))
            Box {
                TextButton(onClick = { sortOpen = true }) { Text(stringResource(R.string.gal_sort)) }
                DropdownMenu(sortOpen, { sortOpen = false }) {
                    listOf(GallerySort.DATA_DESC to R.string.gal_sort_new, GallerySort.DATA_ASC to R.string.gal_sort_old,
                        GallerySort.TAMANHO_DESC to R.string.gal_sort_size, GallerySort.NOME to R.string.gal_sort_name).forEach { (s, l) ->
                        DropdownMenuItem({ Text(stringResource(l)) }, { vm.setSort(s); sortOpen = false }, trailingIcon = { if (prefs.sort == s) Icon(AppIcons.Check, null) })
                    }
                }
            }
        }
        OutlinedTextField(
            ui.query, vm::setQuery, Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
            placeholder = { Text(stringResource(R.string.gal_search)) }, leadingIcon = { Icon(AppIcons.Search, null) }, singleLine = true,
            shape = RoundedCornerShape(28.dp),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l, vertical = Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            listOf(GalleryFilter.TUDO to R.string.gal_f_all, GalleryFilter.VIDEOS to R.string.gal_f_videos, GalleryFilter.FOTOS to R.string.gal_f_photos,
GalleryFilter.LOG to R.string.gal_f_log, GalleryFilter.LUTS to R.string.gal_f_luts,
                GalleryFilter.FAVORITOS to R.string.gal_f_fav).forEach { (f, l) ->
                FilterChip(prefs.filter == f, { vm.setFilter(f) }, { Text(stringResource(l)) })
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                ui.loading -> LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
                ui.all.isEmpty() -> EmptyState(stringResource(R.string.gal_empty_title), stringResource(R.string.gal_empty_body), Modifier.align(Alignment.Center), illustration = br.com.projetocamera.ui.Illustrations.Grid)
                ui.visible.isEmpty() -> Text(stringResource(R.string.gal_empty_filter), Modifier.align(Alignment.Center))
                else -> LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Adaptive(gridMin), state = state,
                    modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.s).testTag("galeria_grade"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalItemSpacing = 4.dp,
                ) {
                    entries.forEach { e ->
                        when (e) {
                            is Entry.Header -> item(key = "h${e.day}", contentType = "dia", span = StaggeredGridItemSpan.FullLine) {
                                Text(e.day.format(fmt), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(Spacing.s))
                            }
                            is Entry.Item -> item(key = e.item.key, contentType = if (e.item.isVideo) "video" else "foto") {
                                Thumb(
                                    e.item, selected = e.item.key in ui.selection, groupCount = e.item.meta.grupoId?.let { groupCount[it] } ?: 1,
                                    shared = shared, avs = avs,
                                    onClick = { if (ui.selection.isNotEmpty()) vm.toggleSelect(e.item.key) else vm.open(e.index) },
                                    onLongClick = { vm.toggleSelect(e.item.key) },
                                )
                            }
                        }
                    }
                }
            }
            stickyDay?.let { d ->
                Text(d.format(fmt), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.TopStart).padding(Spacing.s).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f)).padding(horizontal = 12.dp, vertical = 6.dp))
            }
            if (ui.selection.isNotEmpty()) {
                HorizontalFloatingToolbar(expanded = true, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Spacing.l)) {
                    Text(pluralStringResource(R.plurals.gal_selected, ui.selection.size, ui.selection.size), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = { ctx.startActivity(vm.shareIntent(ui.selection)) }) { Icon(AppIcons.Share, stringResource(R.string.gal_share)) }
                    IconButton(onClick = { vm.toggleFavorite(ui.selection) }) { Icon(AppIcons.Favorite, stringResource(R.string.gal_favorite)) }
                    IconButton(onClick = { askDelete(ui.selection) }) { Icon(AppIcons.Delete, stringResource(R.string.gal_delete)) }
                    IconButton(onClick = vm::clearSelection) { Icon(AppIcons.Close, stringResource(R.string.gal_clear_selection)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumb(
    item: GalleryItem,
    selected: Boolean,
    groupCount: Int,
    shared: SharedTransitionScope,
    avs: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, item.key) { value = MediaRegistry.thumbnail(ctx, item, 384)?.asImageBitmap() }
    val ratio = when {
        item.type == ItemType.CUBE -> 16f / 9f
        item.row.width > 0 && item.row.height > 0 -> (item.row.width.toFloat() / item.row.height).coerceIn(0.5f, 2f)
        item.isVideo -> 16f / 9f
        else -> 0.75f
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(if (selected) 20.dp else 10.dp))
            .border(if (selected) 3.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(if (selected) 20.dp else 10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = item.row.name),
    ) {
        with(shared) {
            bmp?.let { Image(it, item.row.name, Modifier.fillMaxSize().sharedElement(rememberSharedContentState(item.key), avs), contentScale = ContentScale.Crop) }
        }
        Row(Modifier.align(Alignment.TopStart).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (item.isRaw) Tag("RAW")
            if (item.isLog) Tag("LOG")
            if (item.meta.bits == 10) Tag("10 bit")
            if (item.type == ItemType.CUBE) Tag(".cube")
            if (item.meta.favorito) Icon(AppIcons.Favorite, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (groupCount > 1) Tag(pluralStringResource(R.plurals.gal_group, groupCount, groupCount), color = MaterialTheme.colorScheme.tertiaryContainer)
            if (item.isVideo && item.row.durationMs > 0) Tag(duration(item.row.durationMs), color = Color.Black.copy(alpha = 0.6f))
        }
    }
}

private fun duration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun DetailView(
    vm: GalleryViewModel,
    ui: GalleryUi,
    start: Int,
    shared: SharedTransitionScope,
    avs: AnimatedVisibilityScope,
    askDelete: (Set<String>) -> Unit,
    onOpenStudio: () -> Unit,
    onOpenPhoto: () -> Unit,
) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val pager = rememberPagerState(initialPage = start) { ui.visible.size }
    var info by remember { mutableStateOf(false) }
    var compare by remember { mutableStateOf(false) }
    val item = ui.visible.getOrNull(pager.currentPage) ?: return
    val original = remember(item.key, ui.all) { GalleryLogic.compareOriginal(ui.all, item) }
    LaunchedEffect(pager.currentPage) { compare = false; if (item.isVideo) vm.playVideo(item) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { ui.visible[it].key }) { page ->
            val it2 = ui.visible[page]
            when {
                it2.isVideo -> VideoPage(vm, page == pager.currentPage)
                compare && page == pager.currentPage && original != null -> BeforeAfterSplit(
                    before = { FullImage(original, null, null, Modifier.fillMaxSize()) },
                    after = { FullImage(it2, null, null, Modifier.fillMaxSize()) },
                    modifier = Modifier.fillMaxSize(),
                    beforeLabel = stringResource(typeLabel(original.type)), afterLabel = stringResource(typeLabel(it2.type)),
                )
                else -> ZoomableImage(it2, shared, avs)
            }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = vm::closeDetail) { Icon(AppIcons.Back, stringResource(br.com.projetocamera.ui.R.string.ui_back)) }
            Text(item.row.name, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.s))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(Spacing.s), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                if (item.isVideo) ActionChip(AppIcons.Movie, stringResource(R.string.gal_open_studio)) { vm.openInStudio(item); vm.closeDetail(); onOpenStudio() }
                if (item.type == ItemType.FOTO_REVELADA || item.type == ItemType.DNG || item.type == ItemType.FOTO_LOG) {
                    ActionChip(AppIcons.Tune, stringResource(R.string.gal_reveal_again)) { vm.revealAgain(item); vm.closeDetail(); onOpenPhoto() }
                }
                if (original != null) ActionChip(AppIcons.Compare, stringResource(R.string.gal_compare)) { compare = !compare }
                if (item.meta.lookId != null) ActionChip(AppIcons.Star, stringResource(R.string.gal_save_preset)) { vm.savePreset(item, res.getString(R.string.gal_preset_name, item.row.name)) }
                if (item.type == ItemType.CUBE) ActionChip(AppIcons.Layers, stringResource(R.string.gal_use_cube)) { vm.useCube(item) }
            }
            HorizontalFloatingToolbar(expanded = true, modifier = Modifier.padding(top = Spacing.s)) {
                IconButton(onClick = { ctx.startActivity(vm.shareIntent(listOf(item.key))) }) { Icon(AppIcons.Share, stringResource(R.string.gal_share)) }
                IconButton(onClick = { vm.toggleFavorite(listOf(item.key)) }) {
                    Icon(AppIcons.Favorite, stringResource(R.string.gal_favorite), tint = if (item.meta.favorito) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = { info = true }) { Icon(AppIcons.Info, stringResource(R.string.gal_info)) }
                IconButton(onClick = { askDelete(setOf(item.key)) }) { Icon(AppIcons.Delete, stringResource(R.string.gal_delete)) }
            }
        }
    }
    if (info) InfoSheet(item) { info = false }
}

@Composable
private fun ActionChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    androidx.compose.material3.AssistChip(onClick, { Text(label) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) },
        colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh))
}

/** Decodes a display-sized bitmap (never the full 50/200 MP image). */
private suspend fun decodeForScreen(ctx: android.content.Context, item: GalleryItem, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        if (item.type == ItemType.CUBE) return@runCatching MediaRegistry.thumbnail(ctx, item, 512)
        if (item.row.name.lowercase().let { it.endsWith(".tif") || it.endsWith(".tiff") }) return@runCatching MediaRegistry.tiffPreview(ctx, Uri.parse(item.uri))
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, Uri.parse(item.uri))) { d, info, _ ->
            val s = info.size
            val k = maxOf(1, maxOf(s.width, s.height) / maxSide)
            d.setTargetSampleSize(k)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrElse { MediaRegistry.thumbnail(ctx, item, 1024) }
}

@Composable
private fun FullImage(item: GalleryItem, shared: SharedTransitionScope?, avs: AnimatedVisibilityScope?, modifier: Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, item.key) { value = decodeForScreen(ctx, item, 2560)?.asImageBitmap() }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bmp
        if (b == null) LoadingIndicator(Modifier.size(56.dp))
        else {
            val m = if (shared != null && avs != null) with(shared) { Modifier.sharedElement(rememberSharedContentState(item.key), avs) } else Modifier
            Image(b, item.row.name, m.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun ZoomableImage(item: GalleryItem, shared: SharedTransitionScope, avs: AnimatedVisibilityScope) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(item.key) {
                detectTapGestures(onDoubleTap = { scale = if (scale > 1.1f) 1f else 2.5f; offset = Offset.Zero })
            }
            .pointerInput(item.key) {
                detectTransformGestures(panZoomLock = false) { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    offset = if (scale > 1f) offset + pan else Offset.Zero
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
    ) {
        FullImage(item, shared, avs, Modifier.fillMaxSize())
    }
}

@Composable
private fun VideoPage(vm: GalleryViewModel, active: Boolean) {
    var playing by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (active) {
            AndroidView({ c -> SurfaceView(c).also { vm.player.setVideoSurfaceView(it) } }, Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                onRelease = { vm.player.clearVideoSurface() })
            FilledTonalIconButton(onClick = { if (vm.player.isPlaying) vm.player.pause() else vm.player.play(); playing = !playing }, Modifier.size(64.dp)) {
                Icon(if (playing) AppIcons.Pause else AppIcons.Play, stringResource(if (playing) R.string.gal_pause else R.string.gal_play))
            }
        }
    }
}

@Composable
private fun InfoSheet(item: GalleryItem, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val hist by produceState<FloatArray?>(null, item.key) {
        value = if (item.isVideo || item.type == ItemType.CUBE) null else decodeForScreen(ctx, item, 512)?.let { histogram(it) }
    }
    val m = item.meta
    val trimEnd = stringResource(R.string.info_trim_end)
    val rows = buildList {
        add(R.string.info_type to stringResource(typeLabel(item.type)))
        add(R.string.info_name to item.row.name)
        add(R.string.info_size to formatBytes(item.row.sizeBytes))
        add(R.string.info_date to DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, Locale("pt", "BR")).format(Date(item.row.dateMs)))
        val w = m.largura ?: item.row.width; val h = m.altura ?: item.row.height
        if (w > 0 && h > 0) add(R.string.info_res to "$w × $h (${(w.toLong() * h / 1e6).br(1)} MP)")
        if (item.row.durationMs > 0) add(R.string.info_duration to duration(item.row.durationMs))
        m.fps?.let { add(R.string.info_fps to it.br(3)) }
        m.bits?.let { add(R.string.info_bits to "$it") }
        m.bitrate?.let { add(R.string.info_bitrate to "${it / 1_000_000} Mb/s") }
        m.lookId?.let { add(R.string.info_look to br.com.projetocamera.color.LookCatalog.byId(it).nome) }
        m.intensidade?.let { add(R.string.info_intensity to "${(it * 100).toInt()}%") }
        m.gama?.let { add(R.string.info_gamma to it.br(1)) }
        if (m.pilha.isNotEmpty()) add(R.string.info_stack to m.pilha.joinToString { br.com.projetocamera.ui.luts.LutRepo.byId(it.lutId)?.nome ?: it.lutId })
        m.origemNome?.let { add(R.string.info_source to it) }
        m.lente?.let { add(R.string.info_lens to it) }
        m.iso?.let { add(R.string.info_iso to "$it") }
        m.velocidadeNs?.let { add(R.string.info_shutter to shutter(it)) }
        m.wbK?.let { add(R.string.info_wb to "$it K") }
        m.ev?.let { add(R.string.info_ev to "${if (it >= 0) "+" else ""}${it.br(1)} EV") }
        if (m.corteInicioUs != null || m.corteFimUs != null) add(R.string.info_trim to "${((m.corteInicioUs ?: 0) / 1e6).br(1)} s a ${m.corteFimUs?.let { (it / 1e6).br(1) + " s" } ?: trimEnd}")
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.l).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(stringResource(R.string.gal_info), style = MaterialTheme.typography.titleLarge)
            rows.forEach { (k, v) ->
                Row {
                    Text(stringResource(k), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.4f))
                    Text(v, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
                }
            }
            // P3.6: what the export changed or could not keep, readable
            if (m.relatorio.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text(stringResource(R.string.info_report), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        m.relatorio.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                    }
                }
            }
            hist?.let { h ->
                Text(stringResource(R.string.info_histogram), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = Spacing.s))
                val c = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    val bw = size.width / h.size
                    h.forEachIndexed { i, v -> drawRect(c, Offset(i * bw, size.height * (1 - v)), Size(bw, size.height * v)) }
                }
            }
        }
    }
}

private fun shutter(ns: Long): String = if (ns >= 1_000_000_000L) "${(ns / 1e9).br(1)} s" else "1/${(1e9 / ns).toInt()}"

private fun histogram(b: Bitmap): FloatArray {
    val px = IntArray(b.width * b.height)
    b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    val h = IntArray(64)
    for (p in px) {
        val y = (0.2126 * ((p shr 16) and 0xff) + 0.7152 * ((p shr 8) and 0xff) + 0.0722 * (p and 0xff)).toInt()
        h[(y * 64 / 256).coerceIn(0, 63)]++
    }
    val mx = (h.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
    return FloatArray(64) { h[it] / mx }
}
