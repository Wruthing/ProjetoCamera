package br.com.projetocamera.gallery

import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import br.com.projetocamera.color.UserPreset
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.IncomingKind
import br.com.projetocamera.ui.JsonStore
import br.com.projetocamera.ui.UiText
import br.com.projetocamera.ui.luts.LutRepo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class GalleryPrefs(val filter: GalleryFilter = GalleryFilter.TUDO, val sort: GallerySort = GallerySort.DATA_DESC)

/** UI state: replaced with copy(), never mutated (arrays and bitmaps included), so it is @Immutable (P1.4). */
@androidx.compose.runtime.Immutable
data class GalleryUi(
    val all: List<GalleryItem> = emptyList(),
    val visible: List<GalleryItem> = emptyList(),
    val loading: Boolean = true,
    val query: String = "",
    val selection: Set<String> = emptySet(),
    /** index into [visible] of the open detail, or null for the grid */
    val detail: Int? = null,
    val message: UiText? = null,
)

class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val store = JsonStore(File(br.com.projetocamera.ui.Io.filesDir(app), "galeria_prefs.json"), GalleryPrefs.serializer(), GalleryPrefs())
    private val _ui = MutableStateFlow(GalleryUi())
    val ui: StateFlow<GalleryUi> = _ui

    /** One player for the detail pager (current page only). */
    val player: ExoPlayer by lazy { ExoPlayer.Builder(app).build().apply { repeatMode = Player.REPEAT_MODE_ONE } }
    private var playerUsed = false

    init {
        MediaRegistry.init(app)
        viewModelScope.launch { MediaRegistry.version.collect { reload() } }
    }

    fun reload() {
        viewModelScope.launch {
            val items = MediaRegistry.load(ctx)
            _ui.update { it.copy(all = items, loading = false) }
            recompute()
        }
    }

    private fun recompute() {
        val p = store.value
        _ui.update { u ->
            val vis = GalleryLogic.sort(GalleryLogic.filter(u.all, p.filter, u.query), p.sort)
            u.copy(visible = vis, detail = u.detail?.takeIf { it in vis.indices }, selection = u.selection.filterTo(HashSet()) { k -> vis.any { it.key == k } })
        }
    }

    fun setFilter(f: GalleryFilter) { store.update { it.copy(filter = f) }; recompute() }
    fun setSort(s: GallerySort) { store.update { it.copy(sort = s) }; recompute() }
    fun setQuery(q: String) { _ui.update { it.copy(query = q) }; recompute() }

    fun toggleSelect(key: String) = _ui.update { u -> u.copy(selection = if (key in u.selection) u.selection - key else u.selection + key) }
    fun clearSelection() = _ui.update { it.copy(selection = emptySet()) }
    fun open(index: Int) = _ui.update { it.copy(detail = index) }
    fun closeDetail() { _ui.update { it.copy(detail = null) }; if (playerUsed) player.pause() }
    fun clearMessage() = _ui.update { it.copy(message = null) }

    fun itemsFor(keys: Collection<String>) = _ui.value.all.filter { it.key in keys }

    fun toggleFavorite(keys: Collection<String>) {
        val items = itemsFor(keys)
        val target = items.any { !it.meta.favorito }
        items.forEach { i -> MediaRegistry.update(i.key) { it.copy(favorito = target) } }
    }

    fun shareIntent(keys: Collection<String>): Intent {
        val items = itemsFor(keys)
        val uris = ArrayList(items.map { Uri.parse(it.uri) })
        val mime = items.map { it.row.mime }.distinct().singleOrNull() ?: "*/*"
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        return Intent.createChooser(i.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
    }

    /** System delete confirmation (MediaStore.createDeleteRequest), N3 item 3. */
    fun deleteRequest(keys: Collection<String>): IntentSender? = runCatching {
        MediaStore.createDeleteRequest(ctx.contentResolver, itemsFor(keys).map { Uri.parse(it.uri) }).intentSender
    }.onFailure { ErrorLog.record("gallery.delete", it) }.getOrNull()

    fun onDeleted(keys: Collection<String>) {
        MediaRegistry.forget(keys)
        _ui.update { it.copy(selection = emptySet(), message = UiText.of(R.string.gal_deleted)) }
        if (_ui.value.detail != null) closeDetail()
    }

    private fun presetOf(i: GalleryItem, name: String) = i.meta.lookId?.let { look ->
        UserPreset("", name, look, i.meta.intensidade ?: 1.0, i.meta.ajustes ?: br.com.projetocamera.color.LookAdjust(), i.meta.gama ?: 2.4, i.meta.pilha)
    }

    /** Reopens the source video (or the item itself) in the Studio with look and stack restored. */
    fun openInStudio(i: GalleryItem) {
        val src = i.meta.origemUri?.let { Uri.parse(it) } ?: Uri.parse(i.uri)
        presetOf(i, i.row.name)?.let { Incoming.restore.value = IncomingKind.VIDEO to it }
        Incoming.offer(IncomingKind.VIDEO, listOf(src))
    }

    /** Sends a photo/DNG/Log TIFF to the developer with its parameters. */
    fun revealAgain(i: GalleryItem) {
        val src = i.meta.origemUri?.let { Uri.parse(it) } ?: Uri.parse(i.uri)
        presetOf(i, i.row.name)?.let { Incoming.restore.value = IncomingKind.PHOTO to it }
        Incoming.offer(IncomingKind.PHOTO, listOf(src))
    }

    fun savePreset(i: GalleryItem, name: String) {
        presetOf(i, name)?.let { LutRepo.savePreset(it); _ui.update { u -> u.copy(message = UiText.of(R.string.gal_preset_saved)) } }
    }

    fun useCube(i: GalleryItem) {
        viewModelScope.launch {
            val msgs = LutRepo.importUris(ctx, listOf(Uri.parse(i.uri)))
            _ui.update { it.copy(message = msgs.firstOrNull()) }
        }
    }

    fun playVideo(i: GalleryItem) {
        playerUsed = true
        player.setMediaItem(MediaItem.fromUri(Uri.parse(i.uri)))
        player.prepare()
        player.playWhenReady = false
    }

    override fun onCleared() { if (playerUsed) player.release() }
}
