package br.com.projetocamera.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Rational
import android.util.Size
import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.Mat3
import br.com.projetocamera.image.CameraColor
import br.com.projetocamera.image.DngColor
import br.com.projetocamera.image.RawImage
import br.com.projetocamera.probe.CapabilityStore
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One selectable back lens. [zoom] is relative to the main camera by 35 mm equivalent focal. */
data class Lens(val id: String, val zoom: Double, val label: String, val chars: CameraCharacteristics) {
    val rawSize: Size? get() = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width.toLong() * it.height }
    val jpegSize: Size? get() = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
    val maxResJpeg: Size? get() = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
    val hasRaw: Boolean get() = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true && rawSize != null
    val hasManual: Boolean get() = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
    val isoRange: Range<Int>? get() = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
    val exposureRange: Range<Long>? get() = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
    val minFocus: Float get() = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
    val sensorOrientation: Int get() = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
    val zoomRange: Range<Float>? get() = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
    val hasCctWb: Boolean get() = android.os.Build.VERSION.SDK_INT >= 36 && cctModes()

    @androidx.annotation.RequiresApi(36)
    private fun cctModes() = chars.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES)?.contains(CameraMetadata.COLOR_CORRECTION_MODE_CCT) == true
}

object Lenses {
    /**
     * Back cameras that can be opened (proved by the probe when available), labelled 0,6× 1× 3× 5×
     * by 35 mm equivalent focal length relative to the main camera.
     */
    fun list(ctx: Context): List<Lens> {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val caps = CapabilityStore.load(ctx)
        val openable = caps?.autoTeste?.filter { it.kind == "open" && !it.ok }?.map { it.cameraId }?.toSet() ?: emptySet()
        val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        val back = ids.mapNotNull { id ->
            val c = runCatching { cm.getCameraCharacteristics(id) }.getOrNull() ?: return@mapNotNull null
            if (c.get(CameraCharacteristics.LENS_FACING) != CameraMetadata.LENS_FACING_BACK || id in openable) null else id to c
        }
        if (back.isEmpty()) return emptyList()
        fun eq(c: CameraCharacteristics): Double {
            val f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return 0.0
            val s = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return f.toDouble()
            return f * 43.27 / sqrt((s.width * s.width + s.height * s.height).toDouble())
        }
        val main = back.firstOrNull { it.first == "0" } ?: back.minByOrNull { abs(eq(it.second) - 24.0) }!!
        val mainEq = eq(main.second).takeIf { it > 0 } ?: 24.0
        return back.map { (id, c) ->
            val z = (eq(c) / mainEq).takeIf { it > 0 } ?: 1.0
            val label = if (z < 0.95) "%.1f×".format(z).replace('.', ',') else "${z.roundToInt()}×"
            Lens(id, z, label, c)
        }.distinctBy { it.label }.sortedBy { it.zoom }
    }
}

/** Manual controls (null = automatic). */
data class Manual(
    val iso: Int? = null,
    val exposureNs: Long? = null,
    /** diopters; null = continuous AF */
    val focus: Float? = null,
    val kelvin: Int? = null,
    val tint: Double = 0.0,
    /** exposure compensation in EV (AE on) */
    val ev: Double = 0.0,
    val aeLock: Boolean = false,
    val awbLock: Boolean = false,
    val zoom: Float = 1f,
) {
    val manualExposure get() = iso != null && exposureNs != null
}

/** Camera2 colour data -> DngColor (same semantics as the DNG tags written by DngCreator). */
object Camera2Color {
    private fun mat(t: ColorSpaceTransform?): Mat3? = t?.let {
        fun e(c: Int, r: Int) = it.getElement(c, r).toDouble()
        Mat3(e(0, 0), e(1, 0), e(2, 0), e(0, 1), e(1, 1), e(2, 1), e(0, 2), e(1, 2), e(2, 2))
    }

    fun of(chars: CameraCharacteristics, result: CaptureResult?): DngColor = DngColor(
        colorMatrix1 = mat(chars.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)) ?: ColorMath.M709_XYZ.inverse(),
        colorMatrix2 = mat(chars.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2)),
        forwardMatrix1 = mat(chars.get(CameraCharacteristics.SENSOR_FORWARD_MATRIX1)),
        forwardMatrix2 = mat(chars.get(CameraCharacteristics.SENSOR_FORWARD_MATRIX2)),
        illuminant1 = chars.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1) ?: 21,
        illuminant2 = chars.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt() ?: 0,
        asShotNeutral = result?.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)?.map { it.toDouble() }?.toDoubleArray(),
        asShotWhiteXy = null,
        baselineExposure = 0.0,
    )

    /** Gains + transform that make [kelvin] neutral (manual WB without COLOR_CORRECTION_MODE_CCT). */
    fun wbFor(chars: CameraCharacteristics, kelvin: Int, tint: Double): Pair<RggbChannelVector, ColorSpaceTransform> {
        val sol = CameraColor.solve(of(chars, null), kelvin.toDouble(), tint)
        val n = sol.neutral
        val gains = RggbChannelVector((1 / n[0]).toFloat(), (1 / n[1]).toFloat(), (1 / n[1]).toFloat(), (1 / n[2]).toFloat())
        val to709 = ColorMath.M2020_TO_709 * sol.wbTo2020
        val e = to709.toList().flatten()
        val r = Array(9) { Rational((e[it] * 10000).roundToInt(), 10000) }
        return gains to ColorSpaceTransform(r)
    }
}

/** Camera2 RAW_SENSOR Image -> RawImage (cropped to the pre-correction active array, even aligned). */
object RawFromCamera {
    fun convert(img: Image, chars: CameraCharacteristics, result: CaptureResult, orientation: Int): RawImage {
        val plane = img.planes[0]
        val buf = plane.buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val rowStride = plane.rowStride
        val fullW = img.width; val fullH = img.height
        val active = chars.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)?.takeIf { it.right <= fullW && it.bottom <= fullH }
            ?: Rect(0, 0, fullW, fullH)
        val x0 = active.left and 1.inv(); val y0 = active.top and 1.inv()
        val w = (active.width() and 1.inv()); val h = (active.height() and 1.inv())
        val out = ShortArray(w * h)
        for (y in 0 until h) {
            val rowStart = (y + y0) * rowStride + x0 * 2
            for (x in 0 until w) out[y * w + x] = buf.getShort(rowStart + x * 2)
        }
        val arrangement = chars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT) ?: 0
        val base = when (arrangement) { 1 -> intArrayOf(1, 0, 2, 1); 2 -> intArrayOf(1, 2, 0, 1); 3 -> intArrayOf(2, 1, 1, 0); else -> intArrayOf(0, 1, 1, 2) }
        val cfa = IntArray(4) { k -> val yy = (k shr 1) + y0; val xx = (k and 1) + x0; base[((yy and 1) shl 1) or (xx and 1)] }
        val dyn = result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)
        val pattern = chars.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
        val black = DoubleArray(4) { k ->
            val xx = (k and 1) + x0; val yy = (k shr 1) + y0
            dyn?.getOrNull(((yy and 1) shl 1) or (xx and 1))?.toDouble() ?: pattern?.getOffsetForIndex(xx and 1, yy and 1)?.toDouble() ?: 64.0
        }
        val white = (result.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL) ?: chars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 1023).toDouble()
        val noise = result.get(CaptureResult.SENSOR_NOISE_PROFILE)?.let { p -> doubleArrayOf(p.map { it.first }.average(), p.map { it.second }.average()) }
        return RawImage(
            w, h, out, 1, cfa, black, white, Camera2Color.of(chars, result), orientation, noise,
            make = android.os.Build.MANUFACTURER, model = android.os.Build.MODEL,
            iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0, exposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0,
        )
    }
}

class CameraBusyException(msg: String) : Exception(msg)

/** Coroutine wrapper around one CameraDevice + session. */
class CameraController(private val ctx: Context) {
    private val thread = HandlerThread("Camera").apply { start() }
    val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    var device: CameraDevice? = null
        private set
    var session: CameraCaptureSession? = null
        private set

    @SuppressLint("MissingPermission")
    suspend fun open(id: String): CameraDevice = suspendCancellableCoroutine { cont ->
        val cm = ctx.getSystemService(CameraManager::class.java)
        try {
            cm.openCamera(id, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { device = d; if (cont.isActive) cont.resume(d) else d.close() }
                override fun onDisconnected(d: CameraDevice) { d.close(); if (cont.isActive) cont.resumeWithException(CameraBusyException("desconectada")) }
                override fun onError(d: CameraDevice, error: Int) { d.close(); if (cont.isActive) cont.resumeWithException(CameraBusyException("erro $error")) }
            })
        } catch (e: Exception) {
            if (cont.isActive) cont.resumeWithException(e)
        }
    }

    suspend fun createSession(outputs: List<OutputConfiguration>, sessionParams: CaptureRequest? = null): CameraCaptureSession = suspendCancellableCoroutine { cont ->
        val d = device ?: run { cont.resumeWithException(IllegalStateException("câmera fechada")); return@suspendCancellableCoroutine }
        val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) { session = s; if (cont.isActive) cont.resume(s) }
            override fun onConfigureFailed(s: CameraCaptureSession) { if (cont.isActive) cont.resumeWithException(IllegalStateException("sessão recusada")) }
        })
        sessionParams?.let { cfg.sessionParameters = it }
        try { d.createCaptureSession(cfg) } catch (e: Exception) { if (cont.isActive) cont.resumeWithException(e) }
    }

    fun isSupported(outputs: List<OutputConfiguration>): Boolean = runCatching {
        val d = device ?: return false
        val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {}
            override fun onConfigureFailed(s: CameraCaptureSession) {}
        })
        d.isSessionConfigurationSupported(cfg)
    }.getOrDefault(true)

    /** Applies [m] to a request (AE/AF/AWB modes, manual values, WB in Kelvin, zoom). */
    fun apply(b: CaptureRequest.Builder, lens: Lens, m: Manual) {
        if (m.manualExposure && lens.hasManual) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.SENSOR_SENSITIVITY, m.iso)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, m.exposureNs)
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(m.exposureNs!!, 33_333_333L))
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            val step = lens.chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toDouble() ?: (1.0 / 3)
            val range = lens.chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val idx = (m.ev / step).roundToInt().let { if (range != null) it.coerceIn(range.lower, range.upper) else it }
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, idx)
            b.set(CaptureRequest.CONTROL_AE_LOCK, m.aeLock)
        }
        if (m.focus != null) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, m.focus.coerceIn(0f, lens.minFocus))
        } else {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        if (m.kelvin != null) {
            if (lens.hasCctWb && android.os.Build.VERSION.SDK_INT >= 36) {
                applyCct(b, m.kelvin, m.tint)
            } else runCatching {
                val (g, t) = Camera2Color.wbFor(lens.chars, m.kelvin, m.tint)
                b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
                b.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
                b.set(CaptureRequest.COLOR_CORRECTION_GAINS, g)
                b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, t)
            }
        } else {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            b.set(CaptureRequest.CONTROL_AWB_LOCK, m.awbLock)
        }
        lens.zoomRange?.let { b.set(CaptureRequest.CONTROL_ZOOM_RATIO, m.zoom.coerceIn(it.lower, it.upper)) }
    }

    /** Android 16: the camera does the Kelvin white balance itself (COLOR_CORRECTION_MODE_CCT). */
    @androidx.annotation.RequiresApi(36)
    private fun applyCct(b: CaptureRequest.Builder, kelvin: Int, tint: Double) {
        b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
        b.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_CCT)
        b.set(CaptureRequest.COLOR_CORRECTION_COLOR_TEMPERATURE, kelvin)
        b.set(CaptureRequest.COLOR_CORRECTION_COLOR_TINT, (tint * 50).roundToInt())
    }

    /** Tap to focus/meter at a normalized point of the sensor's active array. */
    fun focusRegion(b: CaptureRequest.Builder, lens: Lens, nx: Float, ny: Float) {
        val a = lens.chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val half = a.width() / 20
        val cx = (nx.coerceIn(0f, 1f) * a.width()).toInt(); val cy = (ny.coerceIn(0f, 1f) * a.height()).toInt()
        val r = arrayOf(MeteringRectangle(maxOf(0, cx - half), maxOf(0, cy - half), half * 2, half * 2, MeteringRectangle.METERING_WEIGHT_MAX - 1))
        b.set(CaptureRequest.CONTROL_AF_REGIONS, r)
        b.set(CaptureRequest.CONTROL_AE_REGIONS, r)
        b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
        b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
    }

    suspend fun capture(req: CaptureRequest): TotalCaptureResult = suspendCancellableCoroutine { cont ->
        val s = session ?: run { cont.resumeWithException(IllegalStateException("sem sessão")); return@suspendCancellableCoroutine }
        s.capture(req, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) { if (cont.isActive) cont.resume(result) }
            override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException("captura falhou (${failure.reason})"))
            }
        }, handler)
    }

    /** Burst: returns one result per request, in order. */
    suspend fun burst(reqs: List<CaptureRequest>): List<TotalCaptureResult> = suspendCancellableCoroutine { cont ->
        val s = session ?: run { cont.resumeWithException(IllegalStateException("sem sessão")); return@suspendCancellableCoroutine }
        val got = arrayOfNulls<TotalCaptureResult>(reqs.size)
        var done = 0
        s.captureBurst(reqs, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                got[reqs.indexOf(request)] = result; done++
                if (done == reqs.size && cont.isActive) cont.resume(got.filterNotNull())
            }
            override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException("rajada falhou (${failure.reason})"))
            }
        }, handler)
    }

    fun close() {
        runCatching { session?.close() }; session = null
        runCatching { device?.close() }; device = null
    }

    fun release() { close(); thread.quitSafely() }
}

/** Device rotation (0/90/180/270) + sensor orientation -> TIFF/EXIF orientation code. */
fun exifOrientation(sensorOrientation: Int, deviceRotation: Int): Int =
    when ((sensorOrientation + deviceRotation) % 360) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }
