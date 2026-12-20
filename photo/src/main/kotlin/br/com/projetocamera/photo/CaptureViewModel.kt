package br.com.projetocamera.photo

import android.app.Application
import android.content.ContentValues
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.media.Image
import android.media.ImageReader
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.projetocamera.capture.CameraBusyException
import br.com.projetocamera.capture.CameraController
import br.com.projetocamera.capture.Lens
import br.com.projetocamera.capture.Lenses
import br.com.projetocamera.capture.Manual
import br.com.projetocamera.capture.RawFromCamera
import br.com.projetocamera.capture.exifOrientation
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.gallery.ItemMeta
import br.com.projetocamera.gallery.ItemType
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.gl.GlPreviewThread
import br.com.projetocamera.gl.LookSettings
import br.com.projetocamera.gl.ScopeData
import br.com.projetocamera.image.BurstFusion
import br.com.projetocamera.image.DngWriter
import br.com.projetocamera.image.RawImage
import br.com.projetocamera.ui.AppJson
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.JsonStore
import br.com.projetocamera.ui.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

@Serializable
enum class PhotoMode { LOG_RAW, FUSION, MAX_RES, PORTRAIT, NIGHT, JPEG }

@Serializable
data class CapturePrefs(
    val mode: PhotoMode = PhotoMode.LOG_RAW,
    val lensId: String? = null,
    val manual: Boolean = false,
    val iso: Int = 100,
    val exposureNs: Long = 8_333_333,
    val kelvin: Int? = null,
    val focus: Float? = null,
    val ev: Double = 0.0,
    val grid: Boolean = true,
    val timer: Int = 0,
    val falseColor: Boolean = false,
    val zebra: Boolean = false,
)

data class CaptureUi(
    val lenses: List<Lens> = emptyList(),
    val lens: Lens? = null,
    val modes: List<PhotoMode> = emptyList(),
    val open: Boolean = false,
    val busy: Boolean = false,
    val countdown: Int = 0,
    val status: UiText? = null,
    val error: UiText? = null,
    val zoom: Float = 1f,
    val lastIso: Int = 0,
    val lastExposureNs: Long = 0,
    val memoryFrames: Int = 0,
)

class CaptureViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val store = JsonStore(File(app.filesDir, "foto_captura.json"), CapturePrefs.serializer(), CapturePrefs())
    val prefs: StateFlow<CapturePrefs> = store.state
    private val _ui = MutableStateFlow(CaptureUi())
    val ui: StateFlow<CaptureUi> = _ui
    private val _scopes = MutableStateFlow<ScopeData?>(null)
    val scopes: StateFlow<ScopeData?> = _scopes
    val gl = GlPreviewThread(wantY2y = false, onScopes = { _scopes.value = it }, onError = { ErrorLog.record("photo.gl", it) })
    private val cam = CameraController(app)
    private var rawReader: ImageReader? = null
    private var jpegReader: ImageReader? = null
    private val images = Channel<Image>(Channel.UNLIMITED)
    private var lastResult: TotalCaptureResult? = null
    @Volatile var deviceRotation = 0

    init {
        val lenses = runCatching { Lenses.list(app) }.onFailure { ErrorLog.record("photo.lenses", it) }.getOrDefault(emptyList())
        val lens = lenses.firstOrNull { it.id == prefs.value.lensId } ?: lenses.firstOrNull { it.label == "1×" } ?: lenses.firstOrNull()
        _ui.update { it.copy(lenses = lenses, lens = lens, modes = lens?.let(::modesFor) ?: emptyList()) }
        gl.settings = LookSettings(input = InputCurve.REC709, view = LookSettings.View.SOURCE)
    }

    fun update(f: (CapturePrefs) -> CapturePrefs) { store.update(f); applyMonitor(); repeat() }

    /** Only the modes this lens really offers appear (N4 item A2). */
    fun modesFor(l: Lens): List<PhotoMode> = buildList {
        if (l.hasRaw) { add(PhotoMode.LOG_RAW); add(PhotoMode.FUSION); add(PhotoMode.PORTRAIT); add(PhotoMode.NIGHT) }
        val mr = l.maxResJpeg; val j = l.jpegSize
        if (mr != null && j != null && mr.width.toLong() * mr.height > j.width.toLong() * j.height) add(PhotoMode.MAX_RES)
        add(PhotoMode.JPEG)
    }

    private fun applyMonitor() {
        val p = prefs.value
        gl.settings = gl.settings.copy(falseColor = p.falseColor, zebra = p.zebra, zebraLevel = 0.97)
        gl.redraw()
    }

    fun selectLens(l: Lens) {
        store.update { it.copy(lensId = l.id, mode = if (it.mode in modesFor(l)) it.mode else modesFor(l).first()) }
        _ui.update { it.copy(lens = l, modes = modesFor(l)) }
        reopen()
    }

    fun selectMode(m: PhotoMode) { if (m != prefs.value.mode) { store.update { it.copy(mode = m) }; reopen() } }

    private var surfaceReady = false
    fun onSurface(ready: Boolean) { surfaceReady = ready; if (ready) reopen() else close() }

    fun close() {
        cam.close()
        rawReader?.close(); rawReader = null
        jpegReader?.close(); jpegReader = null
        _ui.update { it.copy(open = false) }
    }

    private fun previewSize(l: Lens): Size {
        val sizes = l.chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java) ?: return Size(1440, 1080)
        val arr = l.chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val ratio = arr?.let { it.width().toDouble() / it.height() } ?: (4.0 / 3)
        return sizes.filter { it.width <= 1920 && kotlin.math.abs(it.width.toDouble() / it.height - ratio) < 0.02 }.maxByOrNull { it.width * it.height }
            ?: sizes.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height } ?: sizes.first()
    }

    fun reopen() {
        if (!surfaceReady) return
        val l = _ui.value.lens ?: return
        close()
        viewModelScope.launch {
            try {
                cam.open(l.id)
                val ps = previewSize(l)
                gl.setDefaultBufferSize(ps.width, ps.height)
                gl.srcWidth = ps.width; gl.srcHeight = ps.height
                gl.rotationDeg = l.sensorOrientation
                val outs = ArrayList<OutputConfiguration>()
                outs += OutputConfiguration(gl.inputSurface)
                val mode = prefs.value.mode
                if (mode in listOf(PhotoMode.LOG_RAW, PhotoMode.FUSION, PhotoMode.PORTRAIT, PhotoMode.NIGHT) && l.hasRaw) {
                    val rs = l.rawSize!!
                    rawReader = ImageReader.newInstance(rs.width, rs.height, ImageFormat.RAW_SENSOR, burstFrames(rs) + 2).also { r ->
                        r.setOnImageAvailableListener({ rr -> rr.acquireNextImage()?.let { images.trySend(it) } }, cam.handler)
                        outs += OutputConfiguration(r.surface)
                    }
                }
                if (mode == PhotoMode.MAX_RES || mode == PhotoMode.JPEG) {
                    val js = if (mode == PhotoMode.MAX_RES) l.maxResJpeg!! else l.jpegSize!!
                    jpegReader = ImageReader.newInstance(js.width, js.height, ImageFormat.JPEG, 2).also { r ->
                        r.setOnImageAvailableListener({ rr -> rr.acquireNextImage()?.let { images.trySend(it) } }, cam.handler)
                        outs += OutputConfiguration(r.surface).apply {
                            if (mode == PhotoMode.MAX_RES) addSensorPixelModeUsed(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                        }
                    }
                }
                cam.createSession(outs)
                _ui.update { it.copy(open = true, error = null, memoryFrames = l.rawSize?.let(::burstFrames) ?: 0) }
                repeat()
            } catch (e: Exception) {
                ErrorLog.record("photo.open", e)
                _ui.update { it.copy(open = false, error = if (e is CameraBusyException || e is android.hardware.camera2.CameraAccessException) UiText.of(R.string.cap_busy) else UiText.of(R.string.cap_error, e.message ?: "")) }
            }
        }
    }

    private fun manual(): Manual {
        val p = prefs.value
        return Manual(
            iso = if (p.manual) p.iso else null, exposureNs = if (p.manual) p.exposureNs else null,
            focus = if (p.manual) p.focus else null, kelvin = if (p.manual) p.kelvin else null, ev = p.ev, zoom = _ui.value.zoom,
        )
    }

    /** Preview repeating request; remembers the last AE result to lock bursts. */
    fun repeat() {
        val s = cam.session ?: return
        val l = _ui.value.lens ?: return
        runCatching {
            val b = cam.device!!.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            b.addTarget(gl.inputSurface)
            cam.apply(b, l, manual())
            s.setRepeatingRequest(b.build(), object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: android.hardware.camera2.CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    lastResult = result
                    val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0; val ex = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0
                    if (iso != _ui.value.lastIso || ex != _ui.value.lastExposureNs) _ui.update { it.copy(lastIso = iso, lastExposureNs = ex) }
                }
            }, cam.handler)
        }.onFailure { ErrorLog.record("photo.preview", it) }
    }

    fun setZoom(z: Float) {
        val r = _ui.value.lens?.zoomRange
        _ui.update { it.copy(zoom = if (r != null) z.coerceIn(r.lower, r.upper) else 1f) }
        repeat()
    }

    fun tapFocus(nx: Float, ny: Float) {
        val s = cam.session ?: return; val l = _ui.value.lens ?: return
        runCatching {
            val b = cam.device!!.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            b.addTarget(gl.inputSurface)
            cam.apply(b, l, manual())
            cam.focusRegion(b, l, nx, ny)
            s.capture(b.build(), null, cam.handler)
        }
    }

    /** Frames that fit in memory for a burst (each RAW frame ~2 bytes/pixel + merge buffers). */
    fun burstFrames(rs: Size): Int {
        val frameBytes = rs.width.toLong() * rs.height * 2
        val budget = Runtime.getRuntime().maxMemory() * 6 / 10 - 96L * 1024 * 1024
        return (budget / (frameBytes * 3 / 2)).toInt().coerceIn(2, 12)
    }

    private fun groupMeta(t: ItemType, gid: String, r: CaptureResult?) = ItemMeta(
        uri = "", tipo = t, grupoId = gid, lente = _ui.value.lens?.label,
        iso = r?.get(CaptureResult.SENSOR_SENSITIVITY), velocidadeNs = r?.get(CaptureResult.SENSOR_EXPOSURE_TIME),
        wbK = prefs.value.kelvin.takeIf { prefs.value.manual }, ev = prefs.value.ev,
    )

    private fun developSettings(lookOverride: String? = null): DevelopSettings {
        val f = File(ctx.filesDir, "revelar.json")
        val s = runCatching { AppJson.decodeFromString(DevelopSettings.serializer(), f.readText()) }.getOrDefault(DevelopSettings())
        return (if (lookOverride != null) s.copy(lookId = lookOverride, intensity = 1.0, stack = emptyList()) else s).copy(kelvin = null, tint = 0.0, picked = null, outDngCopy = false)
    }

    private fun newImageUri(name: String, mime: String): Uri = ctx.contentResolver.insert(
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ProjetoCamera"); put(MediaStore.Images.Media.IS_PENDING, 1)
        },
    ) ?: error(ctx.getString(R.string.dev_err_create, name))

    private fun publish(u: Uri) = ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)

    private suspend fun nextImage(): Image = withTimeout(8000) { images.receive() }

    fun shoot() {
        val l = _ui.value.lens ?: return
        if (_ui.value.busy || !_ui.value.open) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            try {
                val t = prefs.value.timer
                for (k in t downTo 1) { _ui.update { it.copy(countdown = k) }; delay(1000) }
                _ui.update { it.copy(countdown = 0, status = UiText.of(R.string.cap_capturing)) }
                while (true) { val stale = images.tryReceive().getOrNull() ?: break; stale.close() }
                val orient = exifOrientation(l.sensorOrientation, deviceRotation)
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
                val gid = UUID.randomUUID().toString()
                when (prefs.value.mode) {
                    PhotoMode.LOG_RAW -> shootRaw(l, orient, "IMG_$stamp", gid)
                    PhotoMode.FUSION -> shootBurst(l, orient, "IMG_${stamp}_fusao", gid, null)
                    PhotoMode.PORTRAIT -> shootBurst(l, orient, "IMG_${stamp}_retrato", gid, "06_Retrato_Pele")
                    PhotoMode.NIGHT -> shootBurst(l, orient, "IMG_${stamp}_noite", gid, "05_Noite_Cidade")
                    PhotoMode.MAX_RES, PhotoMode.JPEG -> shootJpeg(l, orient, "IMG_$stamp", gid)
                }
                _ui.update { it.copy(status = UiText.of(R.string.cap_saved)) }
            } catch (e: Exception) {
                ErrorLog.record("photo.shoot", e)
                _ui.update { it.copy(error = UiText.of(R.string.cap_error, e.message ?: e.javaClass.simpleName)) }
            } finally {
                _ui.update { it.copy(busy = false, countdown = 0) }
                repeat()
            }
        }
    }

    private fun stillRequest(l: Lens, target: Surface, orient: Int, manualOverride: Manual? = null): CaptureRequest {
        val b = cam.device!!.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
        b.addTarget(target)
        cam.apply(b, l, manualOverride ?: manual())
        b.set(CaptureRequest.JPEG_ORIENTATION, (l.sensorOrientation + deviceRotation) % 360)
        b.set(CaptureRequest.JPEG_QUALITY, 97.toByte())
        b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON)
        return b.build()
    }

    /** Log + RAW: DNG (DngCreator) -> develop job (Foto Log + revealed + choices) in the same group. */
    private suspend fun shootRaw(l: Lens, orient: Int, name: String, gid: String) {
        val r = rawReader ?: error(ctx.getString(R.string.cap_no_raw))
        val result = cam.capture(stillRequest(l, r.surface, orient))
        val img = nextImage()
        val uri = newImageUri("$name.dng", "image/x-adobe-dng")
        withContext(Dispatchers.IO) {
            img.use { im ->
                DngCreator(l.chars, result).use { d ->
                    d.setOrientation(orient)
                    ctx.contentResolver.openOutputStream(uri)!!.use { o -> d.writeImage(o, im) }
                }
            }
            publish(uri)
        }
        MediaRegistry.init(ctx)
        val meta = groupMeta(ItemType.DNG, gid, result)
        MediaRegistry.register(uri, meta)
        PhotoQueue.enqueue(ctx, DevelopJob(uri, developSettings(), gid, sourceIsOurs = true, baseName = name, lens = l.label, captureExtra = meta), "$name.dng")
    }

    /** Burst fusion: N RAW at the locked exposure -> robust merge -> fused DNG -> develop. */
    private suspend fun shootBurst(l: Lens, orient: Int, name: String, gid: String, look: String?) {
        val r = rawReader ?: error(ctx.getString(R.string.cap_no_raw))
        val last = lastResult
        val lock = Manual(
            iso = prefs.value.iso.takeIf { prefs.value.manual } ?: last?.get(CaptureResult.SENSOR_SENSITIVITY),
            exposureNs = prefs.value.exposureNs.takeIf { prefs.value.manual } ?: last?.get(CaptureResult.SENSOR_EXPOSURE_TIME),
            focus = manual().focus, kelvin = manual().kelvin, zoom = _ui.value.zoom,
        )
        val n = minOf(burstFrames(l.rawSize!!), if (look == "05_Noite_Cidade") 12 else 8)
        _ui.update { it.copy(status = UiText.of(R.string.cap_burst, n)) }
        val reqs = List(n) { stillRequest(l, r.surface, orient, lock) }
        val results = cam.burst(reqs)
        val frames = ArrayList<RawImage>()
        for (k in 0 until n) {
            val img = nextImage()
            img.use { frames += RawFromCamera.convert(it, l.chars, results.getOrElse(k) { results.last() }, orient) }
        }
        _ui.update { it.copy(status = UiText.of(R.string.cap_merging, frames.size)) }
        val fused = withContext(Dispatchers.Default) {
            val nz = frames[0].noise
            BurstFusion.fuse(frames, noiseS = nz?.getOrNull(0) ?: 2e-4, noiseO = nz?.getOrNull(1) ?: 2e-6).raw
        }
        frames.clear()
        val uri = newImageUri("$name.dng", "image/x-adobe-dng")
        withContext(Dispatchers.IO) {
            val pfd = ctx.contentResolver.openFileDescriptor(uri, "rw")!!
            try { FileOutputStream(pfd.fileDescriptor).channel.use { ch -> DngWriter.write(ch, fused, "ProjetoCamera: fusão de $n quadros RAW") } } finally { pfd.close() }
            publish(uri)
        }
        MediaRegistry.init(ctx)
        val meta = groupMeta(ItemType.DNG, gid, results.firstOrNull())
        MediaRegistry.register(uri, meta)
        PhotoQueue.enqueue(ctx, DevelopJob(uri, developSettings(look), gid, sourceIsOurs = true, baseName = name, lens = l.label, captureExtra = meta), "$name.dng")
    }

    /** JPEG / maximum resolution: the camera JPEG is kept and a revealed copy with the look is made. */
    private suspend fun shootJpeg(l: Lens, orient: Int, name: String, gid: String) {
        val r = jpegReader ?: error(ctx.getString(R.string.cap_no_maxres))
        val b = cam.device!!.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
        b.addTarget(r.surface)
        cam.apply(b, l, manual())
        b.set(CaptureRequest.JPEG_ORIENTATION, (l.sensorOrientation + deviceRotation) % 360)
        if (prefs.value.mode == PhotoMode.MAX_RES) b.set(CaptureRequest.SENSOR_PIXEL_MODE, CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
        val result = cam.capture(b.build())
        val img = nextImage()
        val uri = newImageUri("${name}_camera.jpg", "image/jpeg")
        withContext(Dispatchers.IO) {
            img.use { im -> val buf = im.planes[0].buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes); ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) } }
            publish(uri)
        }
        MediaRegistry.init(ctx)
        val meta = groupMeta(ItemType.FOTO_REVELADA, gid, result)
        MediaRegistry.register(uri, meta)
        PhotoQueue.enqueue(ctx, DevelopJob(uri, developSettings().copy(outTiffLog = false, outJpegLog = false), gid, sourceIsOurs = true, baseName = name, lens = l.label, captureExtra = meta), "${name}_camera.jpg")
    }

    fun clearMessages() = _ui.update { it.copy(status = null, error = null) }

    override fun onCleared() { cam.release(); rawReader?.close(); jpegReader?.close(); gl.release() }
}
