package br.com.projetocamera.photo

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.UserPreset
import br.com.projetocamera.image.CameraColor
import br.com.projetocamera.image.DirectApplier
import br.com.projetocamera.image.OutputSpace
import br.com.projetocamera.image.PhotoLog
import br.com.projetocamera.image.SceneStrip
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.EditHistory
import br.com.projetocamera.ui.JsonStore
import br.com.projetocamera.ui.MemoryPressure
import br.com.projetocamera.ui.UiText
import br.com.projetocamera.ui.luts.LutRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import br.com.projetocamera.gl.OffscreenLook
import br.com.projetocamera.color.LutStack
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.log2

/** UI state: replaced with copy(), never mutated (arrays and bitmaps included), so it is @Immutable (P1.4). */
@androidx.compose.runtime.Immutable
data class DevelopUi(
    val source: Uri? = null,
    val name: String = "",
    val kind: InputKind? = null,
    val loading: Boolean = false,
    val rendering: Boolean = false,
    val after: ImageBitmap? = null,
    val before: ImageBitmap? = null,
    val falseColor: ImageBitmap? = null,
    val histogram: FloatArray? = null,
    val width: Int = 0,
    val height: Int = 0,
    val warnings: List<String> = emptyList(),
    val eyedropper: Boolean = false,
    val compare: Boolean = false,
    val showFalseColor: Boolean = false,
    val message: UiText? = null,
    /** files opened together; export applies the same settings to all */
    val batch: List<Uri> = emptyList(),
    /** scene light from the file (DNG, Ultra HDR, Foto Log) vs pseudo-Log from an SDR picture */
    val realLog: Boolean = true,
    val directAllowed: Boolean = false,
    val autoRecover: Double = 0.0,
    /** the "before" picture is the original (SDR inputs) rather than the flat Log */
    val beforeIsOriginal: Boolean = false,
    /** the picture on screen came from the GL proxy; the CPU fine preview is still coming (P2.1) */
    val refining: Boolean = false,
    /** the GL proxy path is available on this device */
    val glPreview: Boolean = false,
    // ---- history (P2.2)
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val historyLabels: List<String> = emptyList(),
    val historyIndex: Int = -1,
    /** settings before "Zerar tudo", offered back for 8 s (P2.3) */
    val resetUndo: DevelopSettings? = null,
    /** "Copiar ajustes" holds something to paste (P2.4) */
    val canPaste: Boolean = false,
    // ---- reading tools (P2.7)
    val greyReader: Boolean = false,
    /** last grey-eyedropper reading: Samsung Log code in percent */
    val logReading: Float? = null,
    val showClipping: Boolean = false,
    val clipping: ImageBitmap? = null,
    val scopes: br.com.projetocamera.gl.ScopeData? = null,
    /** CPU render of the area visible in zoom, at up to 100 % (P2.1); rect in displayed 0..1 coordinates */
    val detail: PhotoDetail? = null,
)

@androidx.compose.runtime.Immutable
data class PhotoDetail(val image: ImageBitmap, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Process-wide clipboard of "Copiar ajustes" (P2.4): survives switching photos. */
object AdjustClipboard { @Volatile var copied: DevelopSettings? = null }

private data class SceneKey(val ev: Double, val kelvin: Double?, val tint: Double, val picked: List<Double>?, val sharpen: Double, val noise: Double, val crop: CropAspect,
                            val mode: PhotoMode, val recover: Double?)
private data class FastKey(val lookId: String, val intensity: Double, val adjust: br.com.projetocamera.color.LookAdjust, val gamma: Double, val stack: List<br.com.projetocamera.color.StackEntry>,
                           val ev: Double, val mode: PhotoMode, val rotation: Int, val flip: Boolean)
private data class LookKey(val lookId: String, val intensity: Double, val adjust: br.com.projetocamera.color.LookAdjust, val gamma: Double, val stack: List<br.com.projetocamera.color.StackEntry>, val rotation: Int,
                           val mode: PhotoMode, val flip: Boolean)

@OptIn(FlowPreview::class)
class DevelopViewModel(app: Application) : AndroidViewModel(app) {
    companion object {
        /** frames drawn by the GL proxy since the process started (read by the emulator test, P2.1) */
        val glFrames = java.util.concurrent.atomic.AtomicInteger()
    }

    private val ctx get() = getApplication<Application>()
    val store = JsonStore(File(br.com.projetocamera.ui.Io.filesDir(app), "revelar.json"), DevelopSettings.serializer(), DevelopSettings())
    val settings: StateFlow<DevelopSettings> = store.state
    private val _ui = MutableStateFlow(DevelopUi())
    val ui: StateFlow<DevelopUi> = _ui
    private var photo: LoadedPhoto? = null
    private var scene: SceneStrip? = null
    private var sceneJob: Job? = null
    private val sceneVersion = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            settings.map { SceneKey(it.ev, it.kelvin, it.tint, it.picked, it.sharpen, it.noise, it.crop, it.mode, it.recover) }.distinctUntilChanged().debounce(150).collect { rebuildScene() }
        }
        viewModelScope.launch {
            combine(settings.map { LookKey(it.lookId, it.intensity, it.adjust, it.gamma, it.stack, it.rotation, it.mode, it.flip) }.distinctUntilChanged(), sceneVersion, LutRepo.items) { k, _, _ -> k }
                .debounce(250).collect { render() }
        }
        // P2.1: every change is drawn at once by the GL proxy; the CPU render above (debounced) then replaces it
        viewModelScope.launch(Dispatchers.Default) {
            settings.map { FastKey(it.lookId, it.intensity, it.adjust, it.gamma, it.stack, it.ev, it.mode, it.rotation, it.flip) }
                .distinctUntilChanged().drop(1).conflate().collect { runCatching { fastRender() }.onFailure { ErrorLog.record("develop.gl", it) } }
        }
    }

    // ---------------- history (P2.2) and per-photo settings in a batch (P2.4)
    private val histories = HashMap<String, EditHistory<DevelopSettings>>()
    private val perPhoto = HashMap<String, DevelopSettings>()
    private fun history(): EditHistory<DevelopSettings>? = _ui.value.source?.let { histories.getOrPut(it.toString()) { EditHistory(100) } }

    init {
        // a step is recorded when the controls rest for 0.5 s: one slider gesture = one entry
        viewModelScope.launch {
            settings.map { it.edits() }.distinctUntilChanged().debounce(500).collect { e ->
                val h = history() ?: return@collect
                if (photo == null) return@collect
                val cur = h.current
                if (cur == null) h.reset(ctx.getString(R.string.hist_open), e)
                else h.push(EditLabels.describe(cur, e).resolve(ctx), e)
                publishHistory()
            }
        }
    }

    private fun publishHistory() {
        val h = history()
        _ui.update { it.copy(canUndo = h?.canUndo == true, canRedo = h?.canRedo == true, historyLabels = h?.labels().orEmpty(), historyIndex = h?.index ?: -1) }
    }

    private fun applyEdits(e: DevelopSettings) { store.update { e.withOutputsOf(it) }; publishHistory() }
    fun undo() { history()?.undo()?.let(::applyEdits) }
    fun redo() { history()?.redo()?.let(::applyEdits) }
    fun jumpTo(i: Int) { history()?.jumpTo(i)?.let(::applyEdits) }

    /** "Zerar tudo" (P2.3): every edit back to default; the previous settings are offered back for 8 s. */
    fun resetAll() {
        val before = settings.value
        update { DevelopSettings().withOutputsOf(it) }
        _ui.update { it.copy(resetUndo = before) }
    }
    fun undoReset() { _ui.value.resetUndo?.let { b -> store.update { b } }; _ui.update { it.copy(resetUndo = null) } }
    fun clearResetUndo() = _ui.update { it.copy(resetUndo = null) }

    fun copyAdjustments() { AdjustClipboard.copied = settings.value; _ui.update { it.copy(canPaste = true, message = UiText.of(R.string.dev_copied)) } }
    fun pasteAdjustments(groups: Set<AdjustGroup>) {
        val c = AdjustClipboard.copied ?: return
        update { AdjustGroup.apply(it, c, groups) }
    }

    /** Applies this photo's settings to the rest of the batch, keeping each one's white balance (P2.4). */
    fun syncBatch() {
        val u = _ui.value; val src = u.source ?: return
        val s = settings.value
        val others = u.batch.filter { it != src }
        for (o in others) {
            val k = o.toString()
            perPhoto[k] = AdjustGroup.apply(perPhoto[k] ?: s.copy(kelvin = null, tint = 0.0, picked = null), s, AdjustGroup.SYNC)
        }
        _ui.update { it.copy(message = UiText.Plural(R.plurals.dev_synced, others.size, listOf(others.size))) }
    }

    // ---------------- zoom detail (P2.1): the visible area rendered on the CPU at up to 100 %
    private var detailJob: Job? = null

    /** Displayed point (0..1, after rotation and mirror) -> scene 0..1. */
    private fun toScene(nx0: Float, ny: Float, p: LoadedPhoto, s: DevelopSettings): Pair<Float, Float> {
        val nx = if (s.flip) 1 - nx0 else nx0
        val rot = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 360
        return when (rot) { 90 -> ny to 1 - nx; 180 -> 1 - nx to 1 - ny; 270 -> 1 - ny to nx; else -> nx to ny }
    }

    fun renderDetail(left: Float, top: Float, right: Float, bottom: Float) {
        val p = photo ?: return
        val s = settings.value
        detailJob?.cancel()
        detailJob = viewModelScope.launch(Dispatchers.Default) {
            val a = toScene(left, top, p, s); val b = toScene(right, bottom, p, s)
            val u0 = minOf(a.first, b.first).coerceIn(0f, 1f); val u1 = maxOf(a.first, b.first).coerceIn(0f, 1f)
            val v0 = minOf(a.second, b.second).coerceIn(0f, 1f); val v1 = maxOf(a.second, b.second).coerceIn(0f, 1f)
            val base = (p as? LoadedPhoto.Raw)?.let { PhotoSource.rawCrop(it.raw, s) } ?: br.com.projetocamera.image.CropRect(0, 0, p.width, p.height)
            // even origin keeps the Bayer phase of a DNG
            val x = (base.x + (u0 * base.width).toInt()) and 1.inv(); val y = (base.y + (v0 * base.height).toInt()) and 1.inv()
            val region = br.com.projetocamera.image.CropRect(x, y, ((u1 - u0) * base.width).toInt().coerceAtLeast(16), ((v1 - v0) * base.height).toInt().coerceAtLeast(16))
            val scale = maxOf(1, kotlin.math.ceil(maxOf(region.width, region.height) / 2048.0).toInt())
            if (scale >= PhotoSource.previewScale(p, 2048)) return@launch // no more detail than the proxy
            val st = runCatching { PhotoSource.sceneRegion(ctx, p, s, region, scale) }.onFailure { ErrorLog.record("develop.detail", it) }.getOrNull() ?: return@launch
            val px = PhotoSource.renderer(p, s, LutFactory.PREVIEW_SIZE).argb(st, OutputSpace.SRGB)
            val rot = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 360
            val img = bmp(px, st, rot, s.flip)
            if (settings.value == s) _ui.update { it.copy(detail = PhotoDetail(img, left, top, right, bottom)) }
        }
    }

    fun clearDetail() { detailJob?.cancel(); if (_ui.value.detail != null) _ui.update { it.copy(detail = null) } }

    // ---------------- GL proxy (P2.1, D23)
    @Volatile private var gl: OffscreenLook? = null
    @Volatile private var glFailed = false
    @Volatile private var sceneEv = 0.0
    private var glSceneVersion = -1
    private var glLutKey: Any? = null

    private fun glFor(st: SceneStrip): OffscreenLook? {
        if (glFailed) return null
        val g = gl ?: OffscreenLook.create().also { gl = it; if (it == null) { glFailed = true; ErrorLog.record("develop.gl", "sem GL: ${OffscreenLook.lastError}"); br.com.projetocamera.ui.ExportStats.photoPreviewPath = "CPU (${OffscreenLook.lastError})" } } ?: return null
        if (glSceneVersion != sceneVersion.value) {
            val codes = FloatArray(st.rgb.size) { PhotoLog.code(st.rgb[it]) }
            g.setSource(codes, st.width, st.rows)
            glSceneVersion = sceneVersion.value
        }
        _ui.update { if (it.glPreview) it else it.copy(glPreview = true) }
        br.com.projetocamera.ui.ExportStats.photoPreviewPath = "GL"
        return g
    }

    private suspend fun fastRender() {
        val st = scene ?: return
        val p = photo ?: return
        val s = settings.value
        if (p.direct(s)) return // "Direto" has no Log stage: CPU only
        val g = glFor(st) ?: return
        val key = listOf(s.lookId, s.adjust, s.gamma, s.stack, LutRepo.items.value.size)
        if (key != glLutKey) {
            val (look, base) = LutStack.build(LookCatalog.byId(s.lookId), LutFactory.PREVIEW_SIZE, s.gamma, s.adjust, LutRepo.steps(s.stack))
            g.setLuts(look, base); glLutKey = key
        }
        clearDetail()
        val px = g.render(s.ev - sceneEv, s.intensity, s.gamma)
        val rot = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 360
        val b = bmp(px, st, rot, s.flip)
        _ui.update { it.copy(after = b, refining = true) }
        glFrames.incrementAndGet()
    }

    /** Memory pressure (P1.5): the before / false-colour pictures not on screen are dropped and redrawn when shown. */
    private val trim: (MemoryPressure.Level) -> Unit = { _ ->
        _ui.update { u -> u.copy(before = if (u.compare) u.before else null, falseColor = if (u.showFalseColor) u.falseColor else null) }
    }
    init { MemoryPressure.register(trim) }
    override fun onCleared() { MemoryPressure.unregister(trim); gl?.release(); gl = null; super.onCleared() }

    private fun redrawIfMissing() {
        val u = _ui.value
        if ((u.compare && u.before == null) || (u.showFalseColor && u.falseColor == null)) viewModelScope.launch { render() }
    }

    fun update(f: (DevelopSettings) -> DevelopSettings) = store.update(f)

    // ---------------- export presets (P2.6)
    val presets = JsonStore(File(br.com.projetocamera.ui.Io.filesDir(app), "predefinicoes_fotos.json"),
        kotlinx.serialization.builtins.ListSerializer(PhotoExportPreset.serializer()), emptyList())
    fun applyPreset(p: PhotoExportPreset) = update { p.applyTo(it) }
    fun savePreset(nome: String) { if (nome.isNotBlank()) presets.update { it + PhotoExportPreset.from(nome.trim(), settings.value) } }
    fun deletePreset(id: String) = presets.update { l -> l.filterNot { it.id == id } }

    /** Several files (batch): the first opens in the editor, the rest wait in [DevelopUi.batch]. */
    fun openMany(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _ui.update { it.copy(batch = uris) }
        open(uris.first())
    }

    fun open(uri: Uri) {
        // batch: the photo we leave keeps its own settings
        _ui.value.source?.let { prev -> if (uri in _ui.value.batch) perPhoto[prev.toString()] = settings.value }
        _ui.update { DevelopUi(source = uri, loading = true, compare = it.compare, showFalseColor = it.showFalseColor, batch = it.batch.takeIf { b -> uri in b } ?: emptyList(), canPaste = AdjustClipboard.copied != null) }
        if (uri !in _ui.value.batch) { histories.clear(); perPhoto.clear() }
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { PhotoSource.open(ctx, uri, ctx.getString(R.string.dev_system_decoder)) } }
            r.onFailure { e ->
                ErrorLog.record("develop.open", e)
                _ui.update { it.copy(loading = false, source = null, message = UiText.of(R.string.dev_open_failed, e.message ?: "")) }
            }
            r.onSuccess { p ->
                photo = p
                // a fresh photo starts with the camera's own white balance and automatic "Recuperar realces";
                // a photo of the batch seen before gets its own settings back
                val saved = perPhoto[uri.toString()]
                if (saved != null) store.update { saved.withOutputsOf(it) }
                else update { it.copy(kelvin = null, tint = 0.0, picked = null, recover = null) }
                history()?.let { h -> if (h.current == null) h.reset(ctx.getString(R.string.hist_open), settings.value.edits()) }
                publishHistory()
                br.com.projetocamera.ui.LastProject.set(br.com.projetocamera.ui.LastProject.PHOTO, uri.toString(), p.name, settings.value.lookId, settings.value.intensity)
                _ui.update {
                    it.copy(name = p.name, kind = p.kind, width = p.width, height = p.height, warnings = p.warnings,
                        realLog = p.realLog, directAllowed = p.directAllowed, autoRecover = p.autoRecover, beforeIsOriginal = !p.realLog,
                        // SDR pictures open with before and after side by side (v3 N3)
                        compare = it.compare || !p.realLog)
                }
                rebuildScene()
            }
        }
    }

    /** Restores look settings sent by the Gallery ("Revelar de novo"). */
    fun restore(p: UserPreset) = update {
        it.copy(lookId = LookCatalog.byId(p.lookId).id, intensity = p.intensity, adjust = p.adjust, gamma = p.gamma, stack = p.stack)
    }

    private fun rebuildScene() {
        val p = photo ?: return
        sceneJob?.cancel()
        sceneJob = viewModelScope.launch {
            _ui.update { it.copy(rendering = true) }
            val s = settings.value
            val st = runCatching {
                withContext(Dispatchers.Default) {
                    // the proxy: at most 2048 px on the long side (P2.1)
                    val scale = PhotoSource.previewScale(p, 2048)
                    val parts = ArrayList<SceneStrip>()
                    // a newer request cancels this one: stop at the next band instead of finishing the photo
                    val job = coroutineContext[Job]
                    PhotoSource.scene(ctx, p, s, scale) { if (job?.isActive == false) throw kotlinx.coroutines.CancellationException(); parts += it }
                    merge(parts)
                }
            }.onFailure { ErrorLog.record("develop.scene", it) }.getOrNull()
            scene = st
            sceneEv = s.ev
            _ui.update { it.copy(loading = false) }
            sceneVersion.value++
        }
    }

    private fun merge(parts: List<SceneStrip>): SceneStrip {
        val w = parts.maxOf { it.width }
        val h = parts.sumOf { it.rows }
        val out = FloatArray(w * h * 3)
        var y = 0
        for (p in parts) {
            for (r in 0 until p.rows) System.arraycopy(p.rgb, r * p.width * 3, out, (y + r) * w * 3, minOf(p.width, w) * 3)
            y += p.rows
        }
        return SceneStrip(0, h, w, out)
    }

    private suspend fun render() {
        val st = scene ?: return
        val s = settings.value
        clearDetail()
        _ui.update { it.copy(rendering = true) }
        val r = runCatching {
            withContext(Dispatchers.Default) {
                val p = photo ?: error("sem foto")
                val after = PhotoSource.renderer(p, s, LutFactory.PREVIEW_SIZE).argb(st, OutputSpace.SRGB)
                // SDR inputs compare against the original picture; scene inputs against the flat Log
                val before = if (p.realLog) PhotoLog.encode8(st) else DirectApplier(emptyList()).argb(st, OutputSpace.SRGB)
                val fc = falseColor(st)
                val rot = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 360
                val extras = bmp(clippingMask(after), st, rot, s.flip) to scopes(st, after, if (p.realLog) null else before)
                Triple(Triple(bmp(after, st, rot, s.flip), bmp(before, st, rot, s.flip), bmp(fc, st, rot, s.flip)), histogram(after), extras)
            }
        }.onFailure { ErrorLog.record("develop.render", it) }.getOrNull()
        _ui.update { u ->
            if (r == null) u.copy(rendering = false, refining = false)
            else u.copy(rendering = false, refining = false, after = r.first.first, before = r.first.second, falseColor = r.first.third, histogram = r.second,
                clipping = r.third.first, scopes = r.third.second)
        }
    }

    private fun bmp(px: IntArray, st: SceneStrip, rot: Int, flip: Boolean): ImageBitmap {
        val b = Bitmap.createBitmap(px, st.width, st.rows, Bitmap.Config.ARGB_8888)
        return (if (rot == 0 && !flip) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, PhotoSource.displayMatrix(rot, flip), true)).asImageBitmap()
    }

    /** Clipping overlay (P2.7): red where a channel is at the top, blue where all are at the bottom. */
    private fun clippingMask(px: IntArray): IntArray = IntArray(px.size) { i ->
        val c = px[i]; val r = (c shr 16) and 0xff; val g = (c shr 8) and 0xff; val b = c and 0xff
        when {
            r >= 254 || g >= 254 || b >= 254 -> 0xccff1744.toInt()
            r <= 1 && g <= 1 && b <= 1 -> 0xcc2979ff.toInt()
            else -> 0
        }
    }

    /**
     * The Studio's scopes (P2.7) from the CPU: R = scene stops around 18% grey, G = output luma,
     * B = largest code of the original picture (SDR) or of the Log (scene inputs), every 2nd pixel.
     */
    private fun scopes(st: SceneStrip, after: IntArray, original: IntArray?): br.com.projetocamera.gl.ScopeData {
        val w = st.width / 2; val h = st.rows / 2
        val buf = java.nio.ByteBuffer.allocate(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val sx = x * 2; val sy = y * 2; val i = sy * st.width + sx
            val yl = 0.2627f * st.rgb[i * 3] + 0.678f * st.rgb[i * 3 + 1] + 0.0593f * st.rgb[i * 3 + 2]
            val stops = log2(maxOf(yl, 1e-6f) / 0.18f)
            val c = after[i]
            val luma = (0.2126 * ((c shr 16) and 0xff) + 0.7152 * ((c shr 8) and 0xff) + 0.0722 * (c and 0xff)).toInt()
            val src = original?.get(i)?.let { o -> maxOf((o shr 16) and 0xff, (o shr 8) and 0xff, o and 0xff) }
                ?: (PhotoLog.code(maxOf(st.rgb[i * 3], st.rgb[i * 3 + 1], st.rgb[i * 3 + 2])) * 255).toInt()
            val o = (y * w + x) * 4
            buf.put(o, (((stops + 8f) / 16f) * 255f).toInt().coerceIn(0, 255).toByte())
            buf.put(o + 1, luma.coerceIn(0, 255).toByte()); buf.put(o + 2, src.coerceIn(0, 255).toByte()); buf.put(o + 3, -1)
        }
        return br.com.projetocamera.gl.ScopeData.compute(buf, w, h)
    }

    /** Same bands as the shader's false colour, on scene stops relative to 18% grey. */
    private fun falseColor(st: SceneStrip): IntArray = IntArray(st.rows * st.width) { p ->
        val y = 0.2627f * st.rgb[p * 3] + 0.678f * st.rgb[p * 3 + 1] + 0.0593f * st.rgb[p * 3 + 2]
        val stops = log2(maxOf(y, 1e-6f) / 0.18f)
        val c = when {
            stops < -5.5f -> 0x6A3FB5; stops < -3.5f -> 0x1E5BD8; stops > 5.4f -> 0xE53935; stops > 4.4f -> 0xFDD835
            stops in -0.5f..0.5f -> 0x43A047; stops in 0.4f..1.1f -> 0xF48FB1
            else -> { val g = (PhotoLog.code(y) * 255).toInt().coerceIn(0, 255); (g shl 16) or (g shl 8) or g }
        }
        (0xff shl 24) or c
    }

    private fun histogram(px: IntArray): FloatArray {
        val h = IntArray(64)
        for (c in px) h[((0.2126 * ((c shr 16) and 0xff) + 0.7152 * ((c shr 8) and 0xff) + 0.0722 * (c and 0xff)) * 64 / 256).toInt().coerceIn(0, 63)]++
        val mx = (h.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
        return FloatArray(64) { h[it] / mx }
    }

    fun toggleEyedropper() = _ui.update { it.copy(eyedropper = !it.eyedropper, greyReader = false) }
    fun toggleGreyReader() = _ui.update { it.copy(greyReader = !it.greyReader, eyedropper = false, logReading = null) }
    fun toggleClipping() = _ui.update { it.copy(showClipping = !it.showClipping) }

    /** Grey eyedropper (P2.7): Samsung Log code at a point of the displayed picture, in percent. */
    fun readLog(nx0: Float, ny0: Float) {
        val st = scene ?: return
        val s = settings.value
        val (x, y) = sceneXY(nx0, ny0, st, s) ?: return
        var sum = 0.0
        for (dy in -1..1) for (dx in -1..1) {
            val i = ((y + dy) * st.width + x + dx) * 3
            sum += 0.2627 * st.rgb[i] + 0.678 * st.rgb[i + 1] + 0.0593 * st.rgb[i + 2]
        }
        _ui.update { it.copy(logReading = PhotoLog.code((sum / 9).toFloat()) * 100f) }
    }

    /** Displayed point (0..1, after rotation and mirror) -> scene pixel. */
    private fun sceneXY(nx0: Float, ny: Float, st: SceneStrip, s: DevelopSettings): Pair<Int, Int>? {
        val p = photo ?: return null
        val nx = if (s.flip) 1 - nx0 else nx0
        val rot = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 360
        val (u, v) = when (rot) { 90 -> ny to 1 - nx; 180 -> 1 - nx to 1 - ny; 270 -> 1 - ny to nx; else -> nx to ny }
        return (u * st.width).toInt().coerceIn(1, st.width - 2) to (v * st.rows).toInt().coerceIn(1, st.rows - 2)
    }
    fun toggleCompare() { _ui.update { it.copy(compare = !it.compare) }; redrawIfMissing() }
    fun toggleFalseColor() { _ui.update { it.copy(showFalseColor = !it.showFalseColor) }; redrawIfMissing() }
    fun clearMessage() = _ui.update { it.copy(message = null) }

    /**
     * Eyedropper at a point of the displayed image (0..1): reads the scene value there and turns it
     * back into camera RGB, which becomes the neutral for the DNG (DNG spec: camera neutral).
     */
    fun pick(nx0: Float, ny: Float) {
        val st = scene ?: return
        val p = photo as? LoadedPhoto.Raw ?: return
        val s = settings.value
        val nx = if (s.flip) 1 - nx0 else nx0
        val rot = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 360
        val (u, v) = when (rot) { 90 -> ny to 1 - nx; 180 -> 1 - nx to 1 - ny; 270 -> 1 - ny to nx; else -> nx to ny }
        val x = (u * st.width).toInt().coerceIn(1, st.width - 2); val y = (v * st.rows).toInt().coerceIn(1, st.rows - 2)
        val avg = DoubleArray(3)
        for (dy in -1..1) for (dx in -1..1) for (c in 0..2) avg[c] += st.rgb[((y + dy) * st.width + x + dx) * 3 + c] / 9.0
        val sol = CameraColor.solve(p.raw.color, s.kelvin, s.tint, s.picked?.toDoubleArray())
        val gain = Math.pow(2.0, s.ev + p.raw.color.baselineExposure)
        val camWb = sol.wbTo2020.inverse().times(DoubleArray(3) { avg[it] / gain })
        val cam = DoubleArray(3) { camWb[it] * sol.neutral[it] }
        if (cam.any { it <= 1e-5 }) return
        update { it.copy(picked = cam.toList(), kelvin = null) }
        _ui.update { it.copy(eyedropper = false) }
    }

    fun export() {
        val u = _ui.value
        val src = u.source ?: return
        val s = settings.value
        if (!(s.outJpegP3 || s.outUltraHdr || s.outTiffLog || s.outJpegLog || s.outTiffLook || s.outDngCopy)) {
            _ui.update { it.copy(message = UiText.of(R.string.dev_export_none)) }; return
        }
        fun ours(uri: Uri) = br.com.projetocamera.gallery.MediaRegistry.meta(br.com.projetocamera.gallery.MediaRegistry.keyOf(uri)) != null
        PhotoQueue.enqueue(ctx, DevelopJob(src, s, sourceIsOurs = ours(src)), u.name)
        // batch: each photo with its own settings when it was edited, else these (without this photo's eyedropper neutral)
        val others = u.batch.filter { it != src }
        for (o in others) {
            val name = br.com.projetocamera.ui.Incoming.displayName(ctx.contentResolver, o) ?: o.lastPathSegment ?: "foto"
            val own = perPhoto[o.toString()]?.withOutputsOf(s) ?: s.copy(picked = null)
            PhotoQueue.enqueue(ctx, DevelopJob(o, own, sourceIsOurs = ours(o)), name)
        }
        _ui.update { it.copy(message = if (others.isEmpty()) UiText.of(R.string.dev_queued) else UiText.Plural(R.plurals.dev_queued_many, others.size + 1, listOf(others.size + 1))) }
    }
}
