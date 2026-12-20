package br.com.projetocamera.camera

import android.app.Application
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.media.MediaCodec
import android.media.MediaRecorder
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.projetocamera.capture.CameraBusyException
import br.com.projetocamera.capture.CameraController
import br.com.projetocamera.capture.Lens
import br.com.projetocamera.capture.Lenses
import br.com.projetocamera.capture.Manual
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.LutStack
import br.com.projetocamera.gallery.ItemMeta
import br.com.projetocamera.gallery.ItemType
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.gl.GlPreviewThread
import br.com.projetocamera.gl.LookSettings
import br.com.projetocamera.gl.ScopeData
import br.com.projetocamera.probe.CapabilityStore
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.JsonStore
import br.com.projetocamera.ui.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.pow

@Serializable
data class CameraPrefs(
    val lensId: String? = null,
    val formatKey: String? = null,
    val manual: Boolean = false,
    val iso: Int = 100,
    val exposureNs: Long = 20_833_333,
    val kelvin: Int? = null,
    val focus: Float? = null,
    val ev: Double = 0.0,
    val viewLook: Boolean = true,
    val lookId: String = "01_CORINGA_iPhone_Vivo_70pct",
    val falseColor: Boolean = false,
    val zebra: Boolean = false,
    val scopes: Boolean = true,
    val ettr: Boolean = false,
)

data class CameraUi(
    val lenses: List<Lens> = emptyList(),
    val lens: Lens? = null,
    val formats: List<VideoFormat> = emptyList(),
    val format: VideoFormat? = null,
    val open: Boolean = false,
    val recording: Boolean = false,
    val startedAt: Long = 0,
    val error: UiText? = null,
    val message: UiText? = null,
    val lastVideo: Uri? = null,
    val thermal: Int = 0,
    val lastIso: Int = 0,
    val lastExposureNs: Long = 0,
    val baseIso: Int? = null,
    val audioOk: Boolean = true,
)

class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val store = JsonStore(File(app.filesDir, "camera_video.json"), CameraPrefs.serializer(), CameraPrefs())
    val prefs: StateFlow<CameraPrefs> = store.state
    private val _ui = MutableStateFlow(CameraUi())
    val ui: StateFlow<CameraUi> = _ui
    private val _scopes = MutableStateFlow<ScopeData?>(null)
    val scopes: StateFlow<ScopeData?> = _scopes
    val levels = MutableStateFlow(floatArrayOf(-90f, -90f))
    val gl = GlPreviewThread(wantY2y = true, onScopes = { _scopes.value = it }, onError = { ErrorLog.record("video.gl", it) })
    private val cam = CameraController(app)
    private var persistent: Surface? = null
    private var recorder: VideoRecorder? = null
    private var levelJob: Job? = null
    private var surfaceReady = false
    private val pm = app.getSystemService(PowerManager::class.java)
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { s ->
        _ui.update { it.copy(thermal = s) }
        if (s >= PowerManager.THERMAL_STATUS_SEVERE && _ui.value.recording) {
            stopRecording(rearm = true); _ui.update { it.copy(message = UiText.of(R.string.vid_thermal_severe)) }
        }
    }

    init {
        val lenses = runCatching { Lenses.list(app) }.getOrDefault(emptyList())
        val lens = lenses.firstOrNull { it.id == prefs.value.lensId } ?: lenses.firstOrNull { it.label == "1×" } ?: lenses.firstOrNull()
        val base = CapabilityStore.load(app)?.isoRecomendado?.takeIf { it.cameraId == lens?.id || lens?.label == "1×" }?.baseIso
        _ui.update { it.copy(lenses = lenses, baseIso = base) }
        lens?.let { setLensInternal(it) }
        pm.addThermalStatusListener(thermalListener)
        viewModelScope.launch { while (isActive) { delay(400); ettrStep() } }
    }

    fun update(f: (CameraPrefs) -> CameraPrefs) { store.update(f); applyMonitor(); repeat() }

    /** Formats the probe proved for this lens (or the camera's declared ones, marked not proven). */
    fun formatsFor(l: Lens): List<VideoFormat> {
        val caps = CapabilityStore.load(ctx)
        val proven = caps?.autoTeste?.filter { it.kind == "video" && it.ok && it.cameraId == l.id && (it.profile == "STANDARD" || it.profile == "HLG10") }
            ?.map { VideoFormat(it.width, it.height, it.fps, it.profile == "HLG10", true) }?.distinct()
        if (!proven.isNullOrEmpty()) return proven.sortedWith(compareByDescending<VideoFormat> { it.width * it.height }.thenBy { it.fps }.thenByDescending { it.hlg })
        val map = l.chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return emptyList()
        val sizes = map.getOutputSizes(MediaRecorder::class.java)?.filter { (it.width == 3840 && it.height == 2160) || (it.width == 1920 && it.height == 1080) } ?: emptyList()
        val fpsList = l.chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.filter { it.lower == it.upper && it.upper <= 60 }?.map { it.upper }?.distinct() ?: listOf(30)
        val hlg = l.chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles?.contains(DynamicRangeProfiles.HLG10) == true
        return sizes.flatMap { s -> fpsList.flatMap { f -> listOfNotNull(VideoFormat(s.width, s.height, f, false, false), if (hlg) VideoFormat(s.width, s.height, f, true, false) else null) } }
    }

    private fun key(f: VideoFormat) = "${f.width}x${f.height}@${f.fps}${if (f.hlg) "h" else ""}"

    private fun setLensInternal(l: Lens) {
        val formats = formatsFor(l)
        val fmt = formats.firstOrNull { key(it) == prefs.value.formatKey } ?: formats.firstOrNull { it.hlg && it.width == 3840 && it.fps == 30 } ?: formats.firstOrNull()
        _ui.update { it.copy(lens = l, formats = formats, format = fmt) }
    }

    fun selectLens(l: Lens) { if (_ui.value.recording) return; store.update { it.copy(lensId = l.id) }; setLensInternal(l); reopen() }
    fun selectFormat(f: VideoFormat) { if (_ui.value.recording) return; store.update { it.copy(formatKey = key(f)) }; _ui.update { it.copy(format = f) }; reopen() }

    fun onSurface(ready: Boolean) { surfaceReady = ready; if (ready) reopen() else close() }

    fun close() {
        val wasRecording = _ui.value.recording
        if (wasRecording) stopRecording(rearm = false)
        cam.close()
        if (!wasRecording) { recorder?.release(); persistent?.release() }
        recorder = null; persistent = null
        _ui.update { it.copy(open = false) }
    }

    private fun previewSize(l: Lens, f: VideoFormat): Size {
        val sizes = l.chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java) ?: return Size(1920, 1080)
        val ratio = f.width.toDouble() / f.height
        return sizes.filter { it.width <= 1920 && kotlin.math.abs(it.width.toDouble() / it.height - ratio) < 0.02 }.maxByOrNull { it.width * it.height } ?: Size(1920, 1080)
    }

    private fun applyMonitor() {
        val p = prefs.value; val f = _ui.value.format
        gl.settings = LookSettings(
            input = if (f?.hlg == true) InputCurve.HLG else InputCurve.REC709,
            view = if (p.viewLook) LookSettings.View.LOOK else LookSettings.View.SOURCE,
            intensity = LookCatalog.byId(p.lookId).intensity,
            falseColor = p.falseColor, zebra = p.zebra, zebraLevel = if (f?.hlg == true) 0.92 else 0.97,
            bt2020Matrix = f?.hlg == true,
        )
        gl.redraw()
    }

    private fun loadLook() {
        val p = prefs.value
        viewModelScope.launch {
            val (look, base) = withContext(Dispatchers.Default) { LutStack.build(LookCatalog.byId(p.lookId), LutFactory.PREVIEW_SIZE, 2.2) }
            gl.setLuts(look, base); gl.redraw()
        }
    }

    fun selectLook(id: String) { store.update { it.copy(lookId = id) }; loadLook(); applyMonitor() }

    fun reopen() {
        if (!surfaceReady) return
        val l = _ui.value.lens ?: return
        val f = _ui.value.format ?: return
        close()
        loadLook()
        viewModelScope.launch {
            try {
                cam.open(l.id)
                val ps = previewSize(l, f)
                gl.setDefaultBufferSize(ps.width, ps.height)
                gl.srcWidth = ps.width; gl.srcHeight = ps.height; gl.rotationDeg = l.sensorOrientation
                val surf = MediaCodec.createPersistentInputSurface().also { persistent = it }
                recorder = VideoRecorder(ctx, f, surf, VideoRecorder.timestampIsRealtime(l.chars)).also { it.prepare(VideoRecorder.maxBitrate()) }
                val outs = listOf(OutputConfiguration(gl.inputSurface), OutputConfiguration(surf)).onEach { oc ->
                    if (f.hlg) oc.dynamicRangeProfile = DynamicRangeProfiles.HLG10
                }
                val params = cam.device!!.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                    set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(f.fps, f.fps))
                }.build()
                cam.createSession(outs, params)
                applyMonitor()
                _ui.update { it.copy(open = true, error = null) }
                repeat()
            } catch (e: Exception) {
                ErrorLog.record("video.open", e)
                _ui.update { it.copy(open = false, error = if (e is CameraBusyException || e is android.hardware.camera2.CameraAccessException) UiText.of(R.string.vid_busy) else UiText.of(R.string.vid_error, e.message ?: "")) }
            }
        }
    }

    private fun manual(): Manual {
        val p = prefs.value
        return Manual(iso = if (p.manual) p.iso else null, exposureNs = if (p.manual) p.exposureNs else null,
            focus = if (p.manual) p.focus else null, kelvin = if (p.manual) p.kelvin else null, ev = p.ev)
    }

    fun repeat() {
        val s = cam.session ?: return; val l = _ui.value.lens ?: return; val f = _ui.value.format ?: return
        runCatching {
            val b = cam.device!!.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
            b.addTarget(gl.inputSurface)
            if (_ui.value.recording) persistent?.let { b.addTarget(it) }
            b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(f.fps, f.fps))
            b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
            cam.apply(b, l, manual())
            if (prefs.value.manual) b.set(CaptureRequest.SENSOR_FRAME_DURATION, 1_000_000_000L / f.fps)
            s.setRepeatingRequest(b.build(), object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: android.hardware.camera2.CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0; val ex = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0
                    if (iso != _ui.value.lastIso || ex != _ui.value.lastExposureNs) _ui.update { it.copy(lastIso = iso, lastExposureNs = ex) }
                }
            }, cam.handler)
        }.onFailure { ErrorLog.record("video.repeat", it) }
    }

    /**
     * Auto-ETTR: at the probe's base ISO (max dynamic range), push exposure up until just before
     * clipping on the recorded signal; never slower than 1/fps (then ISO goes up).
     */
    private fun ettrStep() {
        val p = prefs.value
        if (!p.ettr || !_ui.value.open) return
        val sc = _scopes.value ?: return
        val f = _ui.value.format ?: return
        val base = _ui.value.baseIso ?: return
        val l = _ui.value.lens
        val (iso, exp) = Ettr.next(p.iso, p.exposureNs, sc.clipFraction, sc.stopsHistogram.takeLast(6).sum(), base, f.fps,
            l?.isoRange?.let { it.lower..it.upper }, l?.exposureRange?.let { it.lower..it.upper }) ?: return
        if (iso != p.iso || exp != p.exposureNs) { store.update { it.copy(manual = true, iso = iso, exposureNs = exp) }; repeat() }
    }

    fun setEttr(on: Boolean) {
        val base = _ui.value.baseIso
        if (on && base != null) store.update { it.copy(ettr = true, manual = true, iso = base, exposureNs = 1_000_000_000L / (2 * (_ui.value.format?.fps ?: 30))) }
        else store.update { it.copy(ettr = false) }
        repeat()
    }

    fun toggleRecord() { if (_ui.value.recording) stopRecording(rearm = true) else startRecording() }

    private fun startRecording() {
        val r = recorder ?: return
        if (!_ui.value.open) return
        try {
            val name = "VID_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".mp4"
            RecordingService.start(ctx, true)
            r.start(name)
            _ui.update { it.copy(recording = true, startedAt = SystemClock.elapsedRealtime(), audioOk = r.audioOk) }
            levelJob = viewModelScope.launch { r.levels.collect { levels.value = it } }
            repeat()
        } catch (e: Exception) {
            ErrorLog.record("video.start", e)
            RecordingService.stop(ctx)
            _ui.update { it.copy(error = UiText.of(R.string.vid_failed, e.message ?: "")) }
        }
    }

    private fun stopRecording(rearm: Boolean = true) {
        val r = recorder ?: return
        val surf = persistent
        _ui.update { it.copy(recording = false) }
        repeat()
        levelJob?.cancel()
        val l = _ui.value.lens; val f = _ui.value.format
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) { runCatching { r.stop() }.onFailure { ErrorLog.record("video.stop", it) }.getOrNull() }
            RecordingService.stop(ctx)
            if (uri != null && f != null) {
                MediaRegistry.init(ctx)
                MediaRegistry.register(uri, ItemMeta(
                    uri = "", tipo = ItemType.VIDEO_CAMERA, entrada = if (f.hlg) InputCurve.HLG.id else InputCurve.REC709.id,
                    fps = f.fps.toDouble(), largura = f.width, altura = f.height, bits = if (f.hlg) 10 else 8, bitrate = r.bitrateUsed,
                    lente = l?.label, iso = _ui.value.lastIso.takeIf { it > 0 }, velocidadeNs = _ui.value.lastExposureNs.takeIf { it > 0 },
                    wbK = prefs.value.kelvin.takeIf { prefs.value.manual }, ev = prefs.value.ev,
                ))
                _ui.update { it.copy(lastVideo = uri, message = UiText.of(R.string.vid_saved)) }
            } else _ui.update { it.copy(error = UiText.of(R.string.vid_failed, "")) }
            if (rearm && surf != null && persistent === surf) {
                // a fresh encoder on the same persistent surface for the next take
                runCatching { recorder = VideoRecorder(ctx, f!!, surf, VideoRecorder.timestampIsRealtime(l!!.chars)).also { it.prepare(VideoRecorder.maxBitrate()) } }
                    .onFailure { ErrorLog.record("video.rearm", it); reopen() }
            } else if (!rearm) surf?.release()
        }
    }

    fun clearMessages() = _ui.update { it.copy(message = null, error = null) }

    override fun onCleared() {
        close()
        pm.removeThermalStatusListener(thermalListener)
        cam.release(); gl.release()
    }
}
