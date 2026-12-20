package br.com.projetocamera.studio

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaFormat
import android.net.Uri
import android.os.PowerManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LookThumbs
import br.com.projetocamera.color.Lut3D
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.SyntheticChart
import br.com.projetocamera.gl.GlPreviewThread
import br.com.projetocamera.gl.LookSettings
import br.com.projetocamera.gl.ScopeData
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.JsonStore
import br.com.projetocamera.ui.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Everything the Studio remembers between runs (N1 item 4). */
@Serializable
data class StudioPrefs(
    val lookId: String = "01_CORINGA_iPhone_Vivo_70pct",
    val intensity: Float = 0.7f,
    val exposure: Float = 0f,
    /** null = automatic from the file tags */
    val inputId: Int? = null,
    val adjust: LookAdjust = LookAdjust(),
    val gamma: Double = 2.4,
    val view: Int = 0,
    val falseColor: Boolean = false,
    val zebra: Boolean = false,
    val zebraLevel: Float = 0.95f,
    val peaking: Boolean = false,
    val fps: Double? = null,
    val bitrate: Int? = null,
    val allIntra: Boolean = false,
    val tenBit: Boolean = true,
    val tab: Int = 0,
)

data class StudioUi(
    val clips: List<MediaInfo> = emptyList(),
    val current: Int = 0,
    val status: UiText? = null,
    val lutBusy: Boolean = false,
    val playing: Boolean = false,
    val previewFps: Float = 0f,
    /** 0 = off; else screen fraction that shows the original (before/after). */
    val split: Float = 0f,
    val holdOriginal: Boolean = false,
    val thumbs: Map<String, ImageBitmap> = emptyMap(),
    val thumbsFromFrame: Boolean = false,
    val cubeBusy: Boolean = false,
) {
    val clip: MediaInfo? get() = clips.getOrNull(current)
}

@OptIn(FlowPreview::class)
class StudioViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val store = JsonStore(File(app.filesDir, "estudio.json"), StudioPrefs.serializer(), StudioPrefs())
    val prefs: StateFlow<StudioPrefs> = store.state

    private val _ui = MutableStateFlow(StudioUi())
    val ui: StateFlow<StudioUi> = _ui
    private val _scopes = MutableStateFlow<ScopeData?>(null)
    val scopes: StateFlow<ScopeData?> = _scopes
    private val _position = MutableStateFlow(0f)
    val position: StateFlow<Float> = _position

    val gl = GlPreviewThread(
        wantY2y = true,
        onScopes = { _scopes.value = it },
        onFps = { f -> _ui.update { it.copy(previewFps = f) } },
        onError = { e -> ErrorLog.record("studio.gl", e) },
    )
    val player: ExoPlayer = ExoPlayer.Builder(app).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    private val handledUris = HashSet<String>()
    private val thumbLuts = ConcurrentHashMap<String, Pair<Lut3D, Lut3D>>()

    private val listener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0) {
                gl.srcWidth = videoSize.width; gl.srcHeight = videoSize.height
                gl.rotationDeg = videoSize.unappliedRotationDegrees
                gl.redraw()
            }
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _ui.update { it.copy(playing = isPlaying) }
            if (!isPlaying) refreshThumbs(fromFrame = true)
        }
        override fun onRenderedFirstFrame() { viewModelScope.launch { delay(300); refreshThumbs(fromFrame = true) } }
    }

    init {
        player.setVideoSurface(gl.inputSurface)
        player.addListener(listener)
        // 33³ preview LUTs follow look, adjustments and gamma (debounced)
        viewModelScope.launch {
            prefs.map { Triple(it.lookId, it.adjust, it.gamma) }.distinctUntilChanged().debounce(90).collect { (id, adj, g) ->
                _ui.update { it.copy(lutBusy = true) }
                runCatching {
                    val (look, base) = withContext(Dispatchers.Default) { LookCatalog.luts(LookCatalog.byId(id), LutFactory.PREVIEW_SIZE, g, adj) }
                    gl.setLuts(look, base); gl.redraw()
                }.onFailure { ErrorLog.record("studio.lut", it) }
                _ui.update { it.copy(lutBusy = false) }
            }
        }
        // per-frame shader settings
        viewModelScope.launch {
            combine(prefs, _ui) { p, u -> settingsFor(p, u) }.distinctUntilChanged().collect { gl.settings = it; gl.redraw() }
        }
        // thumbnails follow gamma, input and exposure
        viewModelScope.launch {
            prefs.map { Triple(it.gamma, it.inputId, it.exposure) }.distinctUntilChanged().debounce(250).collect { refreshThumbs(_ui.value.thumbsFromFrame) }
        }
        // playback position
        viewModelScope.launch {
            while (isActive) {
                val d = player.duration
                if (d > 0) _position.value = player.currentPosition.toFloat() / d
                delay(250)
            }
        }
        refreshThumbs(fromFrame = false)
    }

    fun inputFor(p: StudioPrefs, clip: MediaInfo?): InputCurve =
        p.inputId?.let { InputCurve.fromId(it) } ?: clip?.guessedInput ?: InputCurve.SAMSUNG_LOG

    private fun settingsFor(p: StudioPrefs, u: StudioUi): LookSettings {
        val clip = u.clip
        val view = if (u.holdOriginal) LookSettings.View.SOURCE else LookSettings.View.entries.firstOrNull { it.id == p.view } ?: LookSettings.View.LOOK
        return LookSettings(
            input = inputFor(p, clip), exposureEv = p.exposure.toDouble(), intensity = p.intensity.toDouble(), view = view,
            falseColor = p.falseColor, zebra = p.zebra, zebraLevel = p.zebraLevel.toDouble(), peaking = p.peaking,
            fullRangeYuv = clip?.colorRange == MediaFormat.COLOR_RANGE_FULL,
            bt2020Matrix = clip?.colorStandard != MediaFormat.COLOR_STANDARD_BT709,
            split = if (u.holdOriginal) 0f else u.split,
        )
    }

    fun update(f: (StudioPrefs) -> StudioPrefs) = store.update(f)

    fun selectLook(id: String) {
        val c = LookCatalog.byId(id)
        update { it.copy(lookId = c.id, intensity = c.intensity.toFloat()) }
    }

    fun addUris(uris: List<Uri>) {
        val fresh = uris.filter { handledUris.add(it.toString()) }
        if (fresh.isEmpty()) return
        viewModelScope.launch {
            val added = withContext(Dispatchers.IO) {
                fresh.mapNotNull { u ->
                    runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    runCatching { MediaInfo.read(ctx, u) }
                        .onFailure { e ->
                            ErrorLog.record("studio.import", e)
                            _ui.update { it.copy(status = UiText.of(R.string.studio_open_failed, u.lastPathSegment ?: "?", e.message ?: "")) }
                        }.getOrNull()
                }
            }
            val wasEmpty = _ui.value.clips.isEmpty()
            _ui.update { u -> u.copy(clips = u.clips + added.filter { a -> u.clips.none { it.uri == a.uri } }) }
            if (wasEmpty && _ui.value.clips.isNotEmpty()) select(0)
        }
    }

    fun select(i: Int) {
        val c = _ui.value.clips.getOrNull(i) ?: return
        _ui.update { it.copy(current = i) }
        player.setMediaItem(MediaItem.fromUri(c.uri))
        player.prepare()
        player.playWhenReady = true
    }

    fun removeClip(i: Int) {
        val u = _ui.value
        if (i !in u.clips.indices) return
        handledUris.remove(u.clips[i].uri.toString())
        val list = u.clips.toMutableList().also { it.removeAt(i) }
        val cur = u.current.coerceAtMost(list.lastIndex).coerceAtLeast(0)
        _ui.update { it.copy(clips = list, current = cur) }
        if (list.isEmpty()) { player.stop(); player.clearMediaItems() } else if (i == u.current) select(cur)
    }

    fun togglePlay() { if (player.isPlaying) player.pause() else player.play() }
    fun seek(f: Float) { val d = player.duration; if (d > 0) { player.seekTo((f * d).toLong()); _position.value = f } }
    fun setSplit(f: Float) = _ui.update { it.copy(split = f.coerceIn(0f, 1f)) }
    fun setHold(h: Boolean) = _ui.update { it.copy(holdOriginal = h) }
    fun clearStatus() = _ui.update { it.copy(status = null) }

    /** Renders 160×90 previews of every look, from the current frame or from the synthetic chart. */
    fun refreshThumbs(fromFrame: Boolean) {
        viewModelScope.launch {
            val w = 160; val h = 90
            val p = prefs.value
            val frame: FloatArray? = if (fromFrame && _ui.value.clip != null) {
                suspendCancellableCoroutine { cont -> gl.captureSource(w, h) { cont.resume(it) } }
            } else null
            val input = if (frame != null) inputFor(p, _ui.value.clip) else InputCurve.SAMSUNG_LOG
            val map = withContext(Dispatchers.Default) {
                val slog = if (frame != null) LookThumbs.toSamsungLog(frame, input, p.exposure.toDouble()) else SyntheticChart.render(w, h)
                LookCatalog.choices.associate { c ->
                    val key = "${c.params.hashCode()}_${p.gamma}"
                    val (look, base) = thumbLuts.getOrPut(key) { LookCatalog.luts(c, 17, p.gamma) }
                    val px = LookThumbs.render(slog, look, base, c.intensity)
                    c.id to Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
                }
            }
            _ui.update { it.copy(thumbs = map, thumbsFromFrame = frame != null) }
        }
    }

    fun exportAll() {
        val u = _ui.value
        val p = prefs.value
        if (u.clips.isEmpty()) return
        ExportQueue.enqueue(ctx, u.clips.map { c ->
            c to ExportSettings(
                lookId = p.lookId, intensity = p.intensity.toDouble(), adjust = p.adjust,
                input = inputFor(p, c), exposureEv = p.exposure.toDouble(),
                fullRangeYuv = c.colorRange == MediaFormat.COLOR_RANGE_FULL,
                gamma = p.gamma, targetFps = p.fps, bitrateMbps = p.bitrate, allIntra = p.allIntra, tenBit = p.tenBit,
            )
        })
        _ui.update { it.copy(status = UiText.Plural(R.plurals.exp_queued, u.clips.size)) }
    }

    fun saveCube(size: Int) {
        val p = prefs.value
        _ui.update { it.copy(cubeBusy = true, status = UiText.of(R.string.lut_saving)) }
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.Default) { CubeExport.save(ctx, p.lookId, p.intensity.toDouble(), p.adjust, p.gamma, size) } }
            r.onFailure { ErrorLog.record("studio.cube", it) }
            _ui.update {
                it.copy(cubeBusy = false, status = r.fold({ UiText.of(R.string.lut_saved) }, { e -> UiText.of(R.string.lut_save_failed, e.message ?: "") }))
            }
        }
    }

    val thermalStatus: Int get() = ctx.getSystemService(PowerManager::class.java).currentThermalStatus

    override fun onCleared() {
        player.removeListener(listener)
        player.release()
        gl.release()
    }
}
