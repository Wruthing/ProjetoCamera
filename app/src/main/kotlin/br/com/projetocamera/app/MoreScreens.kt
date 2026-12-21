package br.com.projetocamera.app

import android.content.Context
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.projetocamera.ui.AppIcons
import br.com.projetocamera.ui.AppJson
import br.com.projetocamera.ui.MorphBadge
import br.com.projetocamera.ui.SectionCard
import br.com.projetocamera.ui.Spacing
import br.com.projetocamera.ui.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

/** First-run tutorial: three cards, skippable (N6 item 2). */
@Composable
fun TutorialScreen(onDone: () -> Unit) {
    val pages = listOf(
        Triple(R.string.tut1_title, R.string.tut1_body, AppIcons.Movie),
        Triple(R.string.tut2_title, R.string.tut2_body, AppIcons.Aperture),
        Triple(R.string.tut3_title, R.string.tut3_body, AppIcons.Layers),
        Triple(R.string.tut4_title, R.string.tut4_body, AppIcons.Download),
    )
    val shapes = listOf(MaterialShapes.Cookie9Sided to MaterialShapes.Clover4Leaf, MaterialShapes.Sunny to MaterialShapes.Flower, MaterialShapes.Pill to MaterialShapes.SoftBurst, MaterialShapes.Cookie6Sided to MaterialShapes.Puffy)
    val state = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.xl)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = onDone) { Text(stringResource(R.string.tut_skip)) } }
        HorizontalPager(state, Modifier.weight(1f)) { i ->
            val (t, b, icon) = pages[i]
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.l, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                MorphBadge(state.currentPage == i, Modifier.size(160.dp), shapes[i].first, shapes[i].second) {
                    Icon(icon, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text(stringResource(t), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(b), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val pageDesc = stringResource(R.string.tut_page, state.currentPage + 1, pages.size)
        Row(Modifier.fillMaxWidth().semantics { contentDescription = pageDesc }, horizontalArrangement = Arrangement.Center) {
            repeat(pages.size) { i ->
                Surface(Modifier.padding(4.dp).size(if (i == state.currentPage) 12.dp else 8.dp), shape = CircleShape,
                    color = if (i == state.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant) {}
            }
        }
        Button(onClick = { if (state.currentPage < pages.lastIndex) scope.launch { state.animateScrollToPage(state.currentPage + 1) } else onDone() },
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = Spacing.s)) {
            Text(stringResource(if (state.currentPage < pages.lastIndex) R.string.tut_next else R.string.tut_start))
        }
    }
}

private fun dirSize(f: File): Long = if (!f.exists()) 0 else if (f.isFile) f.length() else (f.listFiles()?.sumOf { dirSize(it) } ?: 0)

private fun mediaSize(ctx: Context, prefix: String): Long = runCatching {
    ctx.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), arrayOf(MediaStore.Files.FileColumns.SIZE),
        "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?", arrayOf("$prefix%"), null)?.use { c -> var t = 0L; while (c.moveToNext()) t += c.getLong(0); t } ?: 0L
}.getOrDefault(0L)

private data class StorageInfo(val movies: Long, val pictures: Long, val downloads: Long, val luts: Long, val data: Long, val reports: Long, val cache: Long)

private fun storage(ctx: Context): StorageInfo {
    val reports = File(ctx.cacheDir, "relatorios")
    return StorageInfo(
        mediaSize(ctx, "Movies/ProjetoCamera/"), mediaSize(ctx, "Pictures/ProjetoCamera/"), mediaSize(ctx, "Download/ProjetoCamera/"),
        dirSize(File(ctx.filesDir, "luts")), dirSize(ctx.filesDir) - dirSize(File(ctx.filesDir, "luts")),
        dirSize(reports), dirSize(ctx.cacheDir) - dirSize(reports),
    )
}

/** More > Storage (N6 item 3). */
@Composable
fun StorageScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val info by produceState<StorageInfo?>(null, version) { value = withContext(Dispatchers.IO) { storage(ctx) } }
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(AppIcons.Back, stringResource(br.com.projetocamera.ui.R.string.ui_back)) }
            Text(stringResource(R.string.sto_title), style = MaterialTheme.typography.headlineSmall)
        }
        val i = info
        if (i == null) { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingIndicator() }; return@Column }
        SectionCard(stringResource(R.string.sto_media), subtitle = stringResource(R.string.sto_media_hint)) {
            Line(R.string.sto_movies, i.movies); Line(R.string.sto_pictures, i.pictures); Line(R.string.sto_downloads, i.downloads)
        }
        SectionCard(stringResource(R.string.sto_internal)) {
            Line(R.string.sto_luts, i.luts); Line(R.string.sto_app_data, i.data); Line(R.string.sto_reports, i.reports); Line(R.string.sto_cache, i.cache)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedButton(onClick = { confirm = { ctx.cacheDir.listFiles()?.filter { it.name != "relatorios" }?.forEach { it.deleteRecursively() }; version++ } }) {
                    Text(stringResource(R.string.sto_clear_cache))
                }
                OutlinedButton(onClick = { confirm = { File(ctx.cacheDir, "relatorios").deleteRecursively(); version++ } }) { Text(stringResource(R.string.sto_clear_reports)) }
            }
        }
    }
    confirm?.let { action ->
        AlertDialog(onDismissRequest = { confirm = null }, text = { Text(stringResource(R.string.sto_confirm)) },
            confirmButton = { TextButton(onClick = { action(); confirm = null }) { Text(stringResource(br.com.projetocamera.ui.R.string.ui_delete)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(br.com.projetocamera.ui.R.string.ui_cancel)) } })
    }
}

@Composable
private fun Line(label: Int, bytes: Long) {
    Row(Modifier.fillMaxWidth()) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(formatBytes(bytes), style = MaterialTheme.typography.labelLarge)
    }
}

@Serializable private data class Component(val nome: String, val autor: String, val licenca: String, val uso: String)
@Serializable private data class ComponentList(val versao: Int, val componentes: List<Component>)

/** More > About: version and third-party licenses, read from the versioned assets list (N6 item 3). */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val list by produceState<List<Component>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching { AppJson.decodeFromString(ComponentList.serializer(), ctx.assets.open("licencas/componentes.json").bufferedReader().readText()).componentes }.getOrDefault(emptyList())
        }
    }
    var open by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(AppIcons.Back, stringResource(br.com.projetocamera.ui.R.string.ui_back)) }
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.headlineSmall)
        }
        Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_build, BuildConfig.GIT_HASH, BuildConfig.BUILD_DATE, BuildConfig.GIT_BRANCH), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        InstallLatestCard()
        HorizontalDivider()
        Text(stringResource(R.string.about_licenses), style = MaterialTheme.typography.titleSmall)
        list.forEach { c ->
            ListItem(headlineContent = { Text(c.nome) }, supportingContent = { Text("${c.autor} · ${c.uso}") },
                trailingContent = { TextButton(onClick = { open = c.licenca }) { Text(c.licenca) } })
        }
    }
    open?.let { lic ->
        val text by produceState("", lic) { value = withContext(Dispatchers.IO) { runCatching { ctx.assets.open("licencas/$lic.txt").bufferedReader().readText() }.getOrDefault("") } }
        AlertDialog(onDismissRequest = { open = null }, title = { Text(stringResource(R.string.about_license_text, lic)) },
            text = { Text(text, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.height(420.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { open = null }) { Text(stringResource(br.com.projetocamera.ui.R.string.ui_close)) } })
    }
}

/** "Como instalar a versão mais nova" (P0): the app has no network, so it only shows the steps and a copyable link. */
@Composable
fun InstallLatestCard() {
    val ctx = LocalContext.current
    val link = stringResource(R.string.install_link)
    val copied = stringResource(R.string.install_copied)
    SectionCard(stringResource(R.string.install_title)) {
        Text(stringResource(R.string.install_steps), style = MaterialTheme.typography.bodyMedium)
        SelectionContainer { Text(link, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary) }
        TextButton(onClick = {
            ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("ProjetoCamera", link))
            android.widget.Toast.makeText(ctx, copied, android.widget.Toast.LENGTH_SHORT).show()
        }) { Icon(AppIcons.Share, null); Text(stringResource(R.string.install_copy), Modifier.padding(start = 6.dp)) }
        Text(stringResource(R.string.install_offline), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MoreExtraItems(onStorage: () -> Unit, onAbout: () -> Unit, onTutorial: () -> Unit) {
    MoreItem(stringResource(R.string.more_storage), stringResource(R.string.more_storage_desc), AppIcons.Folder, onStorage)
    MoreItem(stringResource(R.string.more_about), stringResource(R.string.more_about_desc), AppIcons.Info, onAbout)
    ListItem(headlineContent = { Text(stringResource(R.string.more_tutorial)) }, modifier = Modifier.padding(0.dp),
        trailingContent = { TextButton(onClick = onTutorial) { Text(stringResource(R.string.tut_start)) } })
}
