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
import br.com.projetocamera.color.LutStack
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.color.UserLut
import br.com.projetocamera.color.UserPreset
import br.com.projetocamera.ui.luts.LutRepo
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
    /** user LUT stack (N2), max 3 */
    val stack: List<StackEntry> = emptyList(),
    /** longest side of the export; null = like the source (P3.3) */
    val maxSide: Int? = null,
    /** SAF folder (tree URI) for exports; null = Movies/ProjetoCamera (P3.3) */
    val outputTree: String? = null,
    val namePattern: String = NamePattern.DEFAULT,
)

/** UI state: replaced with copy(), never mutated (arrays and bitmaps included), so it is @Immutable (P1.4). */
@androidx.compose.runtime.Immutable
data class StudioUi(
    val clips: List<MediaInfo> = emptyList(),
    val current: Int = 0,
    val status: UiText? = null,
    val lutBusy: Boolean = false,
    val playing: Boolean = false,
    /** 0 = off; else screen fraction that shows the original (before/after). */
    val split: Float = 0f,
    val holdOriginal: Boolean = false,
    val thumbs: Map<String, ImageBitmap> = emptyMap(),
    val thumbsFromFrame: Boolean = false,
    val cubeBusy: Boolean = false,
    // ---- P3: trim of the current clip, its film strip, look comparer, history
    val trimStartUs: Long = 0,
    val trimEndUs: Long? = null,
    val filmstrip: List<ImageBitmap> = emptyList(),
    /** look comparer: (look id, rendered frame) for 2 or 4 panels; null = closed */
    val compare: List<Pair<String, ImageBitmap>>? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val historyLabels: List<String> = emptyList(),
    val historyIndex: Int = -1,
) {
    val clip: MediaInfo? get() = clips.getOrNull(current)
}

private data class LutKey(val lookId: String, val adjust: LookAdjust, val gamma: Double, val stack: List<StackEntry>)

@OptIn(FlowPreview::class)
class StudioViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val store = JsonStore(File(br.com.projetocamera.ui.Io.filesDir(app), "estudio.json"), StudioPrefs.serializer(), StudioPrefs())
    val prefs: StateFlow<StudioPrefs> = store.state

    private val _ui = MutableStateFlow(StudioUi())
    val ui: StateFlow<StudioUi> = _ui
    private val _scopes = MutableStateFlow<ScopeData?>(null)
    val scopes: StateFlow<ScopeData?> = _scopes
    /** last captured frame (Samsung Log, 160×90) for LUT thumbnails; null = synthetic chart */
    private val _frame = MutableStateFlow<FloatArray?>(null)
    val frame: StateFlow<FloatArray?> = _frame
    private val _frameKey = MutableStateFlow("chart")
    val frameKey: StateFlow<String> = _frameKey
    private val _position = MutableStateFlow(0f)
    val position: StateFlow<Float> = _position
    /** measured preview fps: its own flow so a once-a-second update does not rebuild StudioUi (P1.4) */
    private val _previewFps = MutableStateFlow(0f)
    val previewFps: StateFlow<Float> = _previewFps

    val gl = GlPreviewThread(
        wantY2y = true,
        onScopes = { _scopes.value = it },
        onFps = { f -> _previewFps.value = f },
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
            combine(prefs.map { LutKey(it.lookId, it.adjust, it.gamma, it.stack) }, LutRepo.items) { k, items -> k to items.map { it.id to it.espacoEntrada } }
                .distinctUntilChanged().debounce(90).collect { (k, _) ->
                _ui.update { it.copy(lutBusy = true) }
                runCatching {
                    val (look, base) = withContext(Dispatchers.Default) {
                        LutStack.build(LookCatalog.byId(k.lookId), LutFactory.PREVIEW_SIZE, k.gamma, k.adjust, LutRepo.steps(k.stack))
                    }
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
        // P3.2: the clip we leave keeps its own look; the one we open gets its own back
        _ui.value.clip?.let { prev -> if (prev.uri != c.uri) perClip[prev.uri.toString()] = ClipEdit.from(prefs.value, _ui.value.trimStartUs, _ui.value.trimEndUs) }
        val own = perClip[c.uri.toString()]
        if (own != null) update { it.copy(lookId = own.lookId, intensity = own.intensity, adjust = own.adjust, exposure = own.exposure, stack = own.stack) }
        _ui.update { it.copy(current = i, trimStartUs = own?.trimStartUs ?: 0, trimEndUs = own?.trimEndUs, filmstrip = emptyList()) }
        loadFilmstrip(c)
        publishHistory()
        br.com.projetocamera.ui.LastProject.set(br.com.projetocamera.ui.LastProject.VIDEO, c.uri.toString(), c.name, prefs.value.lookId, prefs.value.intensity.toDouble())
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
                if (frame != null) { _frame.value = slog; _frameKey.value = "f${System.nanoTime()}" }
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
        // P3.2: each clip with its own look, adjustments, exposure and trim
        val list = StudioExport.settingsFor(u.clips, u.current, p, perClip, u.trimStartUs, u.trimEndUs,
            key = { it.uri.toString() }, fullRange = { it.colorRange == MediaFormat.COLOR_RANGE_FULL }) { c -> inputFor(p, c) }
        ExportQueue.enqueue(ctx, list.map { (c, s) -> c to s.copy(stack = LutRepo.steps(s.stackEntries)) })
        _ui.update { it.copy(status = UiText.Plural(R.plurals.exp_queued, u.clips.size)) }
    }

    fun saveCube(size: Int) {
        val p = prefs.value
        _ui.update { it.copy(cubeBusy = true, status = UiText.of(R.string.lut_saving)) }
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.Default) { CubeExport.save(ctx, p.lookId, p.intensity.toDouble(), p.adjust, p.gamma, size, LutRepo.steps(p.stack), p.stack) } }
            r.onFailure { ErrorLog.record("studio.cube", it) }
            _ui.update {
                it.copy(cubeBusy = false, status = r.fold({ UiText.of(R.string.lut_saved) }, { e -> UiText.of(R.string.lut_save_failed, e.message ?: "") }))
            }
        }
    }

    // ---------------------------------------------------------------- LUT stack and presets (N2)
    fun setStack(s: List<StackEntry>) = update { it.copy(stack = s.take(LutStack.MAX)) }
    fun addToStack(l: UserLut) = update { it.copy(stack = (it.stack + StackEntry(l.id, l.intensidadePadrao)).take(LutStack.MAX)) }

    fun importLuts(uris: List<android.net.Uri>, then: (List<UiText>) -> Unit) {
        viewModelScope.launch { then(LutRepo.importUris(ctx, uris)) }
    }

    fun applyPreset(p: UserPreset) = update {
        it.copy(lookId = LookCatalog.byId(p.lookId).id, intensity = p.intensity.toFloat(), adjust = p.adjust, gamma = p.gamma, stack = p.stack)
    }

    fun savePreset(name: String) {
        val p = prefs.value
        LutRepo.savePreset(UserPreset("", name.trim(), p.lookId, p.intensity.toDouble(), p.adjust, p.gamma, p.stack))
        _ui.update { it.copy(status = UiText.of(R.string.preset_saved, name.trim())) }
    }

    val thermalStatus: Int get() = ctx.getSystemService(PowerManager::class.java).currentThermalStatus

    // ---------------------------------------------------------------- P3: per clip, trim, presets, comparer, history
    internal val perClip = HashMap<String, ClipEdit>()

    fun setTrim(startUs: Long, endUs: Long?) {
        val c = _ui.value.clip ?: return
        val (s, e) = TrimMath.clamp(startUs, endUs, c.durationUs)
        _ui.update { it.copy(trimStartUs = s, trimEndUs = e) }
    }

    /** "Aplicar a todos": this clip's look (not its trim) on every clip (P3.2). */
    fun applyToAll() {
        val p = prefs.value
        for (c in _ui.value.clips) {
            val k = c.uri.toString(); val old = perClip[k]
            perClip[k] = ClipEdit.from(p, old?.trimStartUs ?: 0, old?.trimEndUs)
        }
        _ui.update { it.copy(status = UiText.Plural(R.plurals.clip_applied_all, it.clips.size, listOf(it.clips.size))) }
    }

    /** "Copiar do anterior": the look of the previous clip in the list (P3.2). */
    fun copyFromPrevious() {
        val u = _ui.value
        val prev = u.clips.getOrNull(u.current - 1) ?: return
        val e = perClip[prev.uri.toString()] ?: return
        update { it.copy(lookId = e.lookId, intensity = e.intensity, adjust = e.adjust, exposure = e.exposure, stack = e.stack) }
    }

    /** 8 frames of the clip for the trim bar (P3.1), read off the main thread. */
    private fun loadFilmstrip(c: MediaInfo) {
        viewModelScope.launch {
            val frames = withContext(Dispatchers.IO) {
                runCatching {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(ctx, c.uri)
                        (0 until 8).mapNotNull { k ->
                            r.getScaledFrameAtTime(c.durationUs * (2 * k + 1) / 16, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 90)?.asImageBitmap()
                        }
                    } finally { r.release() }
                }.onFailure { ErrorLog.record("studio.filmstrip", it) }.getOrDefault(emptyList())
            }
            if (_ui.value.clip?.uri == c.uri) _ui.update { it.copy(filmstrip = frames) }
        }
    }

    val videoPresets = JsonStore(File(br.com.projetocamera.ui.Io.filesDir(app), "predefinicoes_video.json"),
        kotlinx.serialization.builtins.ListSerializer(VideoPreset.serializer()), emptyList())
    fun applyVideoPreset(v: VideoPreset) = update { v.applyTo(it) }
    fun saveVideoPreset(nome: String) { if (nome.isNotBlank()) videoPresets.update { it + VideoPreset.from(nome.trim(), prefs.value) } }
    fun deleteVideoPreset(id: String) = videoPresets.update { l -> l.filterNot { it.id == id } }

    /** Export folder chosen with the system picker (SAF); null = Movies/ProjetoCamera (P3.3). */
    fun setOutputTree(uri: Uri?) {
        if (uri != null) runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        update { it.copy(outputTree = uri?.toString()) }
    }

    /** Look comparer (P3.5): the same frame with 2 or 4 looks side by side. */
    fun openCompare(ids: List<String>) {
        viewModelScope.launch {
            val w = 480; val h = 270
            val p = prefs.value
            val frame: FloatArray? = suspendCancellableCoroutine { cont -> gl.captureSource(w, h) { cont.resume(it) } }
            val slog = withContext(Dispatchers.Default) {
                if (frame != null) LookThumbs.toSamsungLog(frame, inputFor(p, _ui.value.clip), p.exposure.toDouble()) else SyntheticChart.render(w, h)
            }
            val panels = withContext(Dispatchers.Default) {
                ids.map { id ->
                    val c = LookCatalog.byId(id)
                    val (look, base) = LookCatalog.luts(c, LutFactory.PREVIEW_SIZE, p.gamma, p.adjust)
                    id to Bitmap.createBitmap(LookThumbs.render(slog, look, base, c.intensity), w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
                }
            }
            _ui.update { it.copy(compare = panels) }
        }
    }
    fun closeCompare() = _ui.update { it.copy(compare = null) }

    // history of the current clip's look (P3.7): one step when the controls rest for 0.5 s
    private val histories = HashMap<String, br.com.projetocamera.ui.EditHistory<ClipEdit>>()
    private fun history() = _ui.value.clip?.let { histories.getOrPut(it.uri.toString()) { br.com.projetocamera.ui.EditHistory(100) } }
    init {
        viewModelScope.launch {
            prefs.map { ClipEdit.from(it) }.distinctUntilChanged().debounce(500).collect { e ->
                val h = history() ?: return@collect
                val cur = h.current
                if (cur == null) h.reset(ctx.getString(R.string.hist_s_open), e) else h.push(StudioLabels.describe(cur, e).resolve(ctx), e)
                publishHistory()
            }
        }
    }
    private fun publishHistory() {
        val h = history()
        _ui.update { it.copy(canUndo = h?.canUndo == true, canRedo = h?.canRedo == true, historyLabels = h?.labels().orEmpty(), historyIndex = h?.index ?: -1) }
    }
    private fun applyEdit(e: ClipEdit) { update { it.copy(lookId = e.lookId, intensity = e.intensity, adjust = e.adjust, exposure = e.exposure, stack = e.stack) }; publishHistory() }
    fun undo() { history()?.undo()?.let(::applyEdit) }
    fun redo() { history()?.redo()?.let(::applyEdit) }
    fun jumpTo(i: Int) { history()?.jumpTo(i)?.let(::applyEdit) }

    override fun onCleared() {
        player.removeListener(listener)
        player.release()
        gl.release()
    }
}
