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
import br.com.projetocamera.ui.JsonStore
import br.com.projetocamera.ui.MemoryPressure
import br.com.projetocamera.ui.UiText
import br.com.projetocamera.ui.luts.LutRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
)

private data class SceneKey(val ev: Double, val kelvin: Double?, val tint: Double, val picked: List<Double>?, val sharpen: Double, val noise: Double, val crop: CropAspect,
                            val mode: PhotoMode, val recover: Double?)
private data class LookKey(val lookId: String, val intensity: Double, val adjust: br.com.projetocamera.color.LookAdjust, val gamma: Double, val stack: List<br.com.projetocamera.color.StackEntry>, val rotation: Int,
                           val mode: PhotoMode, val flip: Boolean)

@OptIn(FlowPreview::class)
class DevelopViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val store = JsonStore(File(app.filesDir, "revelar.json"), DevelopSettings.serializer(), DevelopSettings())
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
                .debounce(80).collect { render() }
        }
    }

    /** Memory pressure (P1.5): the before / false-colour pictures not on screen are dropped and redrawn when shown. */
    private val trim: (MemoryPressure.Level) -> Unit = { _ ->
        _ui.update { u -> u.copy(before = if (u.compare) u.before else null, falseColor = if (u.showFalseColor) u.falseColor else null) }
    }
    init { MemoryPressure.register(trim) }
    override fun onCleared() { MemoryPressure.unregister(trim); super.onCleared() }

    private fun redrawIfMissing() {
        val u = _ui.value
        if ((u.compare && u.before == null) || (u.showFalseColor && u.falseColor == null)) viewModelScope.launch { render() }
    }

    fun update(f: (DevelopSettings) -> DevelopSettings) = store.update(f)

    /** Several files (batch): the first opens in the editor, the rest wait in [DevelopUi.batch]. */
    fun openMany(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _ui.update { it.copy(batch = uris) }
        open(uris.first())
    }

    fun open(uri: Uri) {
        _ui.update { DevelopUi(source = uri, loading = true, compare = it.compare, showFalseColor = it.showFalseColor, batch = it.batch.takeIf { b -> uri in b } ?: emptyList()) }
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { PhotoSource.open(ctx, uri, ctx.getString(R.string.dev_system_decoder)) } }
            r.onFailure { e ->
                ErrorLog.record("develop.open", e)
                _ui.update { it.copy(loading = false, source = null, message = UiText.of(R.string.dev_open_failed, e.message ?: "")) }
            }
            r.onSuccess { p ->
                photo = p
                // a fresh photo starts with the camera's own white balance
                // and automatic "Recuperar realces"
                update { it.copy(kelvin = null, tint = 0.0, picked = null, recover = null) }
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
                    val scale = PhotoSource.previewScale(p, 1600)
                    val parts = ArrayList<SceneStrip>()
                    PhotoSource.scene(ctx, p, s, scale) { parts += it }
                    merge(parts)
                }
            }.onFailure { ErrorLog.record("develop.scene", it) }.getOrNull()
            scene = st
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
        _ui.update { it.copy(rendering = true) }
        val r = runCatching {
            withContext(Dispatchers.Default) {
                val p = photo ?: error("sem foto")
                val after = PhotoSource.renderer(p, s, LutFactory.PREVIEW_SIZE).argb(st, OutputSpace.SRGB)
                // SDR inputs compare against the original picture; scene inputs against the flat Log
                val before = if (p.realLog) PhotoLog.encode8(st) else DirectApplier(emptyList()).argb(st, OutputSpace.SRGB)
                val fc = falseColor(st)
                val rot = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 360
                Triple(bmp(after, st, rot, s.flip), bmp(before, st, rot, s.flip), bmp(fc, st, rot, s.flip)) to histogram(after)
            }
        }.onFailure { ErrorLog.record("develop.render", it) }.getOrNull()
        _ui.update { u -> if (r == null) u.copy(rendering = false) else u.copy(rendering = false, after = r.first.first, before = r.first.second, falseColor = r.first.third, histogram = r.second) }
    }

    private fun bmp(px: IntArray, st: SceneStrip, rot: Int, flip: Boolean): ImageBitmap {
        val b = Bitmap.createBitmap(px, st.width, st.rows, Bitmap.Config.ARGB_8888)
        return (if (rot == 0 && !flip) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, PhotoSource.displayMatrix(rot, flip), true)).asImageBitmap()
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

    fun toggleEyedropper() = _ui.update { it.copy(eyedropper = !it.eyedropper) }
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
        // batch: the other files get the same settings (the eyedropper neutral belongs to this photo only)
        val others = u.batch.filter { it != src }
        for (o in others) {
            val name = br.com.projetocamera.ui.Incoming.displayName(ctx.contentResolver, o) ?: o.lastPathSegment ?: "foto"
            PhotoQueue.enqueue(ctx, DevelopJob(o, s.copy(picked = null, recover = s.recover), sourceIsOurs = ours(o)), name)
        }
        _ui.update { it.copy(message = if (others.isEmpty()) UiText.of(R.string.dev_queued) else UiText.Plural(R.plurals.dev_queued_many, others.size + 1, listOf(others.size + 1))) }
    }
}
