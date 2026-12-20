package br.com.projetocamera.probe

import android.annotation.SuppressLint
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.view.Surface
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.sqrt

/**
 * Opens each camera and tries real combinations (resolution × fps × dynamic range × RAW),
 * measuring the delivered frame rate. Also tests encoders and sweeps ISO reading
 * SENSOR_NOISE_PROFILE. Every step has a timeout and is isolated (zero-crash goal).
 */
class AutoTest(private val cm: CameraManager, private val log: (String) -> Unit) {
    private val thread = HandlerThread("ProbeCam").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    fun close() { thread.quitSafely() }

    @SuppressLint("MissingPermission")
    private suspend fun open(id: String): CameraDevice = suspendCancellableCoroutine { cont ->
        cm.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) { if (cont.isActive) cont.resume(d) else d.close() }
            override fun onDisconnected(d: CameraDevice) { d.close(); if (cont.isActive) cont.resumeWithException(IllegalStateException("desconectada")) }
            override fun onError(d: CameraDevice, e: Int) { d.close(); if (cont.isActive) cont.resumeWithException(IllegalStateException("erro $e")) }
        }, handler)
    }

    private suspend fun session(d: CameraDevice, outs: List<OutputConfiguration>, params: CaptureRequest? = null): CameraCaptureSession =
        suspendCancellableCoroutine { cont ->
            val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, executor, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) { if (cont.isActive) cont.resume(s) else s.close() }
                override fun onConfigureFailed(s: CameraCaptureSession) { if (cont.isActive) cont.resumeWithException(IllegalStateException("configureFailed")) }
            })
            params?.let { cfg.sessionParameters = it }
            d.createCaptureSession(cfg)
        }

    private fun declared(d: CameraDevice, outs: List<OutputConfiguration>): Boolean? = runCatching {
        d.isSessionConfigurationSupported(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, executor, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {}
            override fun onConfigureFailed(s: CameraCaptureSession) {}
        }))
    }.getOrNull()

    private fun profileId(name: String) = when (name) {
        "HLG10" -> DynamicRangeProfiles.HLG10
        "HDR10" -> DynamicRangeProfiles.HDR10
        else -> DynamicRangeProfiles.STANDARD
    }

    /** Video stream tests for one openable camera. */
    suspend fun videoTests(caps: CameraCaps, full: Boolean, progress: (String) -> Unit): List<TestResult> {
        val out = ArrayList<TestResult>()
        val dev = runCatching { withTimeout(5000) { open(caps.id) } }.getOrElse {
            out += TestResult(caps.id, "open", 0, 0, 0, "-", ok = false, detail = it.message ?: "falha ao abrir")
            return out
        }
        try {
            val vs = caps.videoSizes.map { it[0] to it[1] }.toSet()
            val wanted = listOf(7680 to 4320, 3840 to 2160, 1920 to 1080) + listOfNotNull(
                caps.videoSizes.firstOrNull { it[0] * 3 == it[1] * 4 && it[0] <= 4096 }?.let { it[0] to it[1] }) // "open gate" 4:3
            val sizes = wanted.filter { it in vs }.distinct().let { if (full) it else it.filter { s -> s.first == 3840 || s.first == 1920 } }
            val profiles = listOf("STANDARD") + caps.dynamicRangeProfiles.filter { it == "HLG10" || it == "HDR10" }
            val fpsAll = listOf(24, 25, 30, 60, 120).filter { f -> caps.fpsRanges.any { it[1] == f } }
            val fpsList = if (full) fpsAll else fpsAll.filter { it == 30 }
            for ((w, h) in sizes) for (prof in profiles) {
                val st = SurfaceTexture(false).apply { setDefaultBufferSize(w, h) }
                val surf = Surface(st)
                try {
                    val oc = OutputConfiguration(surf).apply { if (prof != "STANDARD") dynamicRangeProfile = profileId(prof) }
                    val decl = declared(dev, listOf(oc))
                    for (fps in fpsList) {
                        progress("câmera ${caps.id}: ${w}x$h $prof $fps fps")
                        val r = runCatching {
                            withTimeout(6000) { measure(dev, listOf(oc), surf, fps) }
                        }
                        out += TestResult(caps.id, "video", w, h, fps, prof, decl, ok = r.isSuccess && (r.getOrNull() ?: 0.0) > fps * 0.85,
                            measuredFps = r.getOrNull() ?: 0.0, detail = r.exceptionOrNull()?.message ?: "")
                    }
                } finally {
                    surf.release(); st.release()
                }
            }
            if (caps.has("RAW") && caps.rawSizes.isNotEmpty()) out += rawTest(dev, caps, false, progress)
            if (caps.maxResRawSizes.isNotEmpty() || caps.maxResJpegSizes.isNotEmpty()) out += rawTest(dev, caps, true, progress)
        } finally {
            dev.close()
        }
        return out
    }

    private suspend fun measure(dev: CameraDevice, outs: List<OutputConfiguration>, surf: Surface, fps: Int): Double {
        val b = dev.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
            addTarget(surf)
            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fps, fps))
        }
        val s = session(dev, outs, b.build())
        try {
            val stamps = ArrayList<Long>()
            val done = kotlinx.coroutines.CompletableDeferred<Unit>()
            s.setRepeatingRequest(b.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(ss: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) {
                    res.get(CaptureResult.SENSOR_TIMESTAMP)?.let { stamps += it }
                    if (stamps.size >= 45) done.complete(Unit)
                }
            }, handler)
            withTimeoutOrNull(3500) { done.await() }
            s.stopRepeating()
            val st = stamps.drop(10) // skip warm-up
            if (st.size < 5) return 0.0
            return (st.size - 1) * 1e9 / (st.last() - st.first())
        } finally {
            s.close()
        }
    }

    private suspend fun rawTest(dev: CameraDevice, caps: CameraCaps, maxRes: Boolean, progress: (String) -> Unit): TestResult {
        val raw = (if (maxRes) caps.maxResRawSizes.firstOrNull() ?: caps.maxResJpegSizes.firstOrNull() else caps.rawSizes.firstOrNull()) ?: listOf(0, 0)
        val fmt = if (maxRes && caps.maxResRawSizes.isEmpty()) ImageFormat.JPEG else ImageFormat.RAW_SENSOR
        val kind = if (maxRes) (if (fmt == ImageFormat.JPEG) "maxres-jpeg" else "maxres-raw") else "raw"
        progress("câmera ${caps.id}: $kind ${raw[0]}x${raw[1]}")
        val reader = ImageReader.newInstance(raw[0], raw[1], fmt, 2)
        return try {
            val oc = OutputConfiguration(reader.surface).apply {
                if (maxRes) addSensorPixelModeUsed(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
            }
            val decl = declared(dev, listOf(oc))
            val got = runCatching {
                withTimeout(8000) {
                    val s = session(dev, listOf(oc))
                    try {
                        val img = kotlinx.coroutines.CompletableDeferred<String>()
                        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.use { img.complete("${it.width}x${it.height} fmt=${it.format}") } }, handler)
                        val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                            addTarget(reader.surface)
                            if (maxRes) set(CaptureRequest.SENSOR_PIXEL_MODE, CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                        }
                        s.capture(req.build(), null, handler)
                        img.await()
                    } finally { s.close() }
                }
            }
            TestResult(caps.id, kind, raw[0], raw[1], 0, if (fmt == ImageFormat.JPEG) "JPEG" else "RAW_SENSOR", decl, got.isSuccess, detail = got.getOrElse { it.message ?: "falhou" })
        } finally {
            reader.close()
        }
    }

    /** ISO sweep reading SENSOR_NOISE_PROFILE (S·x + O per CFA channel, normalized units). */
    suspend fun noiseSweep(caps: CameraCaps, progress: (String) -> Unit): Pair<List<NoisePoint>, IsoAdvice?> {
        if (!caps.has("MANUAL_SENSOR") || caps.isoRange.size < 2) return emptyList<NoisePoint>() to null
        val dev = runCatching { withTimeout(5000) { open(caps.id) } }.getOrElse { return emptyList<NoisePoint>() to null }
        val pts = ArrayList<NoisePoint>()
        try {
            val st = SurfaceTexture(false).apply { setDefaultBufferSize(640, 480) }
            val surf = Surface(st)
            try {
                val s = withTimeout(5000) { session(dev, listOf(OutputConfiguration(surf))) }
                try {
                    val (lo, hi) = caps.isoRange[0] to caps.isoRange[1]
                    val isos = (listOf(lo) + generateSequence(100) { it * 2 }.takeWhile { it <= hi }.filter { it > lo } + listOf(hi)).distinct().sorted()
                    for (iso in isos) {
                        progress("ruído: ISO $iso")
                        val res = withTimeoutOrNull(3000) {
                            val d = kotlinx.coroutines.CompletableDeferred<TotalCaptureResult>()
                            val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_MANUAL).apply {
                                addTarget(surf)
                                set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_OFF)
                                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                                set(CaptureRequest.SENSOR_SENSITIVITY, iso)
                                set(CaptureRequest.SENSOR_EXPOSURE_TIME, 16_666_666L)
                                set(CaptureRequest.SENSOR_FRAME_DURATION, 33_333_333L)
                            }.build()
                            // a few frames so the sensor settles on the new gain
                            repeat(3) { s.capture(req, null, handler) }
                            s.capture(req, object : CameraCaptureSession.CaptureCallback() {
                                override fun onCaptureCompleted(ss: CameraCaptureSession, r: CaptureRequest, t: TotalCaptureResult) { d.complete(t) }
                            }, handler)
                            d.await()
                        } ?: continue
                        val np = res.get(CaptureResult.SENSOR_NOISE_PROFILE) ?: continue
                        val sAvg = np.map { it.first }.average(); val oAvg = np.map { it.second }.average()
                        val realIso = res.get(CaptureResult.SENSOR_SENSITIVITY) ?: iso
                        val dr = log2(1.0 / sqrt(oAvg.coerceAtLeast(1e-12)))
                        val rn = sqrt(oAvg) * lo / realIso.toDouble()
                        val snr = 20 * log10(0.18 / sqrt(sAvg * 0.18 + oAvg))
                        pts += NoisePoint(caps.id, realIso, sAvg, oAvg, dr, rn, snr)
                    }
                } finally { s.close() }
            } finally { surf.release(); st.release() }
        } finally { dev.close() }
        if (pts.isEmpty()) return pts to null
        val minRn = pts.minOf { it.readNoiseInput }
        val inv = pts.sortedBy { it.iso }.first { it.readNoiseInput <= minRn * 1.10 }
        val base = pts.maxBy { it.drStops }
        val adv = IsoAdvice(caps.id, base.iso, inv.iso,
            "ISO ${base.iso} dá a maior faixa dinâmica medida (%.1f stops até o ruído de leitura). ".format(base.drStops) +
                "A partir de ISO ${inv.iso} o ruído de leitura referido à cena quase não cai mais: subir o ISO acima disso só reduz a folga de realce. " +
                "Para Log/ETTR, trave em ISO ${base.iso} com luz boa e use até ISO ${inv.iso} no escuro.")
        return pts to adv
    }

    /** Encoder configure/start tests (no camera). */
    fun encoderTests(codecs: List<CodecCaps>, progress: (String) -> Unit): List<TestResult> {
        val out = ArrayList<TestResult>()
        data class C(val mime: String, val w: Int, val h: Int, val fps: Int, val tenBit: Boolean, val allIntra: Boolean)
        val tests = listOf(
            C("video/hevc", 3840, 2160, 30, true, false), C("video/hevc", 3840, 2160, 60, true, false),
            C("video/hevc", 3840, 2160, 120, true, false), C("video/hevc", 3840, 2160, 30, true, true),
            C("video/hevc", 7680, 4320, 30, true, false), C("video/hevc", 3840, 2160, 30, false, false),
            C("video/apv", 3840, 2160, 30, true, false), C("video/av01", 3840, 2160, 30, true, false),
        )
        for (t in tests) {
            val caps = codecs.firstOrNull { it.encoder && it.mime == t.mime && it.hardware } ?: codecs.firstOrNull { it.encoder && it.mime == t.mime } ?: continue
            val prof = (if (t.tenBit) "10-bit" else "8-bit") + if (t.allIntra) " all-intra" else ""
            progress("codificador ${t.mime} ${t.w}x${t.h}@${t.fps} $prof")
            val r = runCatching {
                val f = MediaFormat.createVideoFormat(t.mime, t.w, t.h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, minOf(caps.bitrateMax.takeIf { it > 0 } ?: 100_000_000, 200_000_000))
                    setInteger(MediaFormat.KEY_FRAME_RATE, t.fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, if (t.allIntra) 0 else 1)
                    if (t.tenBit && t.mime == "video/hevc") setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
                    if (t.tenBit && t.mime == "video/av01") setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10)
                }
                val codec = MediaCodec.createByCodecName(caps.name)
                try {
                    codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    val s = codec.createInputSurface()
                    codec.start()
                    val outFmt = codec.outputFormat
                    codec.stop(); s.release()
                    "ok ${caps.name} perfil=${outFmt.getInteger(MediaFormat.KEY_PROFILE, -1)}"
                } finally { codec.release() }
            }
            out += TestResult("-", "encoder", t.w, t.h, t.fps, "${t.mime} $prof", null, r.isSuccess, detail = r.getOrElse { it.message ?: "falhou" })
        }
        return out
    }

    fun openable(): Set<String> = runCatching { cm.cameraIdList.toSet() }.getOrDefault(emptySet())

    companion object {
        fun hasNoiseKey(cm: CameraManager, id: String) = runCatching {
            cm.getCameraCharacteristics(id).availableCaptureResultKeys.contains(CaptureResult.SENSOR_NOISE_PROFILE)
        }.getOrDefault(false)
    }
}
