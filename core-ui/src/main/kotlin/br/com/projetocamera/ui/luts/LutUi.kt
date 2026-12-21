package br.com.projetocamera.ui.luts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.projetocamera.color.LutKind
import br.com.projetocamera.color.LutSpace
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.color.UserLut
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.ChipRow
import br.com.projetocamera.ui.EmptyState
import br.com.projetocamera.ui.LabeledSlider
import br.com.projetocamera.ui.R
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.Tag
import br.com.projetocamera.ui.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

fun spaceLabel(s: LutSpace): Int = when (s) {
    LutSpace.SAMSUNG_LOG -> R.string.lut_space_slog
    LutSpace.REC709 -> R.string.lut_space_709
    LutSpace.APPLE_LOG -> R.string.lut_space_alog
    LutSpace.HLG -> R.string.lut_space_hlg
}

fun kindLabel(k: LutKind): Int = when (k) {
    LutKind.ONE_D -> R.string.lut_kind_1d
    LutKind.THREE_D -> R.string.lut_kind_3d
    LutKind.BOTH -> R.string.lut_kind_both
}

@Composable
fun rememberLutThumb(lut: UserLut, frame: FloatArray?, frameKey: String): ImageBitmap? {
    val t by produceState<ImageBitmap?>(null, lut.id, lut.espacoEntrada, frameKey) {
        value = withContext(Dispatchers.Default) { LutRepo.thumbnail(lut, frame, frameKey) }
    }
    return t
}

/** Launcher that imports .cube/.zip/.projetocamera.json and reports the summary. */
@Composable
fun rememberLutImporter(onMessages: (List<UiText>) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { onMessages(LutRepo.importUris(ctx, uris)) }
    }
    return { launcher.launch(arrayOf("*/*")) }
}

/**
 * Library grid (favorites, mine, included). In [pickMode] a tap returns the LUT; otherwise it
 * opens the details sheet.
 */
@Composable
fun LutLibraryContent(
    modifier: Modifier = Modifier,
    pickMode: Boolean = false,
    onPick: (UserLut) -> Unit = {},
    frame: FloatArray? = null,
    frameKey: String = "chart",
    onMessages: (List<UiText>) -> Unit,
    onDeleted: (UserLut) -> Unit = {},
) {
    val items by LutRepo.items.collectAsStateWithLifecycle()
    var details by remember { mutableStateOf<UserLut?>(null) }
    val import = rememberLutImporter(onMessages)
    val favs = items.filter { it.favorito }
    val mine = items.filter { !it.incluido }
    val included = items.filter { it.incluido }
    LazyVerticalGrid(GridCells.Adaptive(150.dp), modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        item(key = "importar", contentType = "cabecalho", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Button(onClick = import) { Icon(AppIcons.Download, null); Text(stringResource(R.string.lut_import), Modifier.padding(start = 6.dp)) }
                Text(stringResource(R.string.lut_import_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        fun section(title: Int, list: List<UserLut>) {
            if (list.isEmpty()) return
            item(key = "secao-$title", contentType = "secao", span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = Spacing.s)) }
            items(list, key = { "$title-${it.id}" }, contentType = { "lut" }) { l ->
                LutCard(l, frame, frameKey) { if (pickMode) onPick(l) else details = l }
            }
        }
        section(R.string.lut_section_favorites, favs)
        if (mine.isEmpty()) {
            item(key = "vazio", contentType = "vazio", span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(stringResource(R.string.lut_empty_title), stringResource(R.string.lut_empty_body), illustration = br.com.projetocamera.ui.Illustrations.Cube)
            }
        }
        section(R.string.lut_section_mine, mine)
        section(R.string.lut_section_included, included)
    }
    details?.let { l ->
        LutDetailsSheet(l, onDismiss = { details = null }, onUse = if (pickMode) ({ onPick(l); details = null }) else null,
            onDelete = { LutRepo.delete(l.id)?.let(onDeleted); details = null })
    }
}

@Composable
fun LutCard(l: UserLut, frame: FloatArray?, frameKey: String, onClick: () -> Unit) {
    val thumb = rememberLutThumb(l, frame, frameKey)
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else LoadingIndicator(Modifier.align(Alignment.Center).size(32.dp))
                if (l.favorito) Icon(AppIcons.Star, stringResource(R.string.lut_unfavorite), Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.padding(8.dp)) {
                Text(l.nome, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Tag("${stringResource(kindLabel(l.tipo))} ${l.tamanho}")
                    Tag(if (l.espacoEntrada == LutSpace.REC709) "709" else "LOG", color = if (l.espacoEntrada == LutSpace.REC709) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer)
                }
            }
        }
    }
}

@Composable
fun LutDetailsSheet(l: UserLut, onDismiss: () -> Unit, onUse: (() -> Unit)?, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember(l.id) { mutableStateOf(l.nome) }
    var intensity by remember(l.id) { mutableFloatStateOf(l.intensidadePadrao.toFloat()) }
    val live = LutRepo.items.collectAsStateWithLifecycle().value.firstOrNull { it.id == l.id } ?: l
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.l).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Text(stringResource(R.string.lut_details), style = MaterialTheme.typography.titleLarge)
            val thumb = rememberLutThumb(live, null, "chart")
            if (thumb != null) Image(thumb, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
            Text(stringResource(R.string.lut_info, "${stringResource(kindLabel(live.tipo))} ${live.tamanho}", stringResource(spaceLabel(live.espacoEntrada)), live.origem.ifBlank { "-" }),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (live.incluido) {
                Text(stringResource(R.string.lut_included_readonly), style = MaterialTheme.typography.bodySmall)
            } else {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.lut_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { if (name != live.nome) IconButton(onClick = { LutRepo.rename(l.id, name) }) { Icon(AppIcons.Check, stringResource(R.string.ui_save)) } })
                ChipRow(stringResource(R.string.lut_space)) {
                    LutSpace.entries.forEach { s ->
                        FilterChip(live.espacoEntrada == s, { LutRepo.setSpace(l.id, s) }, { Text(stringResource(spaceLabel(s))) })
                    }
                }
                Text(stringResource(R.string.lut_space_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (live.estrangeiro) Text(stringResource(R.string.lut_foreign), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                LabeledSlider(stringResource(R.string.lut_default_intensity), intensity, { intensity = it; LutRepo.setDefaultIntensity(l.id, it.toDouble()) }, 0f..1f,
                    "${(intensity * 100).roundToInt()}%", default = 1f)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                if (!live.incluido) {
                    OutlinedButton(onClick = { LutRepo.setFavorite(l.id, !live.favorito) }) {
                        Icon(AppIcons.Star, null); Text(stringResource(if (live.favorito) R.string.lut_unfavorite else R.string.lut_favorite), Modifier.padding(start = 6.dp))
                    }
                }
                OutlinedButton(onClick = { LutRepo.shareLutIntent(ctx, l.id)?.let { ctx.startActivity(it) } }) { Icon(AppIcons.Share, stringResource(R.string.lut_share)) }
                if (!live.incluido) OutlinedButton(onClick = onDelete) { Icon(AppIcons.Delete, stringResource(R.string.ui_delete)) }
            }
            if (onUse != null) Button(onClick = onUse, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.lut_use)) }
        }
    }
}

/**
 * The user LUT stack (max 3): intensity per LUT, remove, and reorder by long-press dragging the
 * handle (with accessibility actions to move up/down).
 */
@Composable
fun StackEditor(
    stack: List<StackEntry>,
    onChange: (List<StackEntry>) -> Unit,
    onAdd: () -> Unit,
    labels: StackLabels,
) {
    val items by LutRepo.items.collectAsStateWithLifecycle()
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 112.dp.toPx() }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        stack.forEachIndexed { i, e ->
            val lut = items.firstOrNull { it.id == e.lutId }
            val dragging = dragIndex == i
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 104.dp)
                    .offset { IntOffset(0, if (dragging) dragOffset.roundToInt() else 0) }
                    .semantics {
                        customActions = listOfNotNull(
                            if (i > 0) CustomAccessibilityAction(labels.moveUp) { onChange(stack.swap(i, i - 1)); true } else null,
                            if (i < stack.lastIndex) CustomAccessibilityAction(labels.moveDown) { onChange(stack.swap(i, i + 1)); true } else null,
                        )
                    },
            ) {
                Row(Modifier.padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).pointerInput(stack) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragIndex = i; dragOffset = 0f },
                                onDragEnd = { dragIndex = -1; dragOffset = 0f },
                                onDragCancel = { dragIndex = -1; dragOffset = 0f },
                            ) { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val cur = dragIndex
                                if (dragOffset > rowPx / 2 && cur < stack.lastIndex) { onChange(stack.swap(cur, cur + 1)); dragIndex = cur + 1; dragOffset -= rowPx }
                                if (dragOffset < -rowPx / 2 && cur > 0) { onChange(stack.swap(cur, cur - 1)); dragIndex = cur - 1; dragOffset += rowPx }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(AppIcons.DragHandle, labels.reorder) }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}. ${lut?.nome ?: e.lutId}", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onChange(stack.filterIndexed { k, _ -> k != i }) }) { Icon(AppIcons.Close, labels.remove) }
                        }
                        if (lut != null) Text(stringResource(spaceLabel(lut.espacoEntrada)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LabeledSlider(labels.intensity, e.intensity.toFloat(), { v -> onChange(stack.mapIndexed { k, x -> if (k == i) x.copy(intensity = v.toDouble()) else x }) },
                            0f..1f, "${(e.intensity * 100).roundToInt()}%", default = lut?.intensidadePadrao?.toFloat() ?: 1f)
                    }
                }
            }
        }
        if (stack.size < br.com.projetocamera.color.LutStack.MAX) {
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Icon(AppIcons.Add, null); Text(labels.add, Modifier.padding(start = 6.dp)) }
        }
    }
}

data class StackLabels(val add: String, val remove: String, val reorder: String, val moveUp: String, val moveDown: String, val intensity: String)

private fun <T> List<T>.swap(a: Int, b: Int): List<T> = toMutableList().also { val t = it[a]; it[a] = it[b]; it[b] = t }

/** Full-screen library (More > LUT library). */
@Composable
fun LutLibraryScreen(onBack: () -> Unit) {
    val res = androidx.compose.ui.platform.LocalResources.current
    val ctx = LocalContext.current
    val snack = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = rememberCoroutineScope()
    androidx.compose.material3.Scaffold(snackbarHost = { androidx.compose.material3.SnackbarHost(snack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = Spacing.l)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(AppIcons.Back, stringResource(R.string.ui_back)) }
                Text(stringResource(R.string.lut_library), style = MaterialTheme.typography.headlineSmall)
            }
            LutLibraryContent(
                Modifier.weight(1f),
                onMessages = { msgs -> scope.launch { msgs.forEach { snack.showSnackbar(it.resolve(ctx)) } } },
                onDeleted = { l -> scope.launch { if (undoSnackbar(snack, res.getString(R.string.lut_deleted, l.nome), res.getString(R.string.ui_undo))) LutRepo.undoDelete(l) } },
            )
        }
    }
}

/** Snackbar with an action that stays exactly 8 s (N2: undo delete). Returns true if undone. */
suspend fun undoSnackbar(host: androidx.compose.material3.SnackbarHostState, message: String, action: String): Boolean = kotlinx.coroutines.coroutineScope {
    val timer = launch { kotlinx.coroutines.delay(8000); host.currentSnackbarData?.dismiss() }
    val r = host.showSnackbar(message, action, duration = androidx.compose.material3.SnackbarDuration.Indefinite)
    timer.cancel()
    r == androidx.compose.material3.SnackbarResult.ActionPerformed
}
