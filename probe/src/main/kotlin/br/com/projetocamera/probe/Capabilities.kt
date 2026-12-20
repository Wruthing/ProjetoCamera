package br.com.projetocamera.probe

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Capability matrix produced by the probe and read by every module at runtime. */
@Serializable
data class Capabilities(
    val versao: Int = 1,
    val geradoEm: Long = 0,
    val aparelho: Device = Device(),
    val cameras: List<CameraCaps> = emptyList(),
    val codecs: List<CodecCaps> = emptyList(),
    val gl: GlCaps = GlCaps(),
    val termico: Thermal = Thermal(),
    val autoTeste: List<TestResult> = emptyList(),
    val ruido: List<NoisePoint> = emptyList(),
    val isoRecomendado: IsoAdvice? = null,
    /** D3: no public API exists to record Samsung Log in third-party apps (ramo B). */
    val samsungLogPublicApi: Boolean = false,
) {
    fun camera(id: String) = cameras.firstOrNull { it.id == id }
    fun passed(cameraId: String, kind: String, w: Int, h: Int, fps: Int, profile: String): Boolean? =
        autoTeste.firstOrNull { it.cameraId == cameraId && it.kind == kind && it.width == w && it.height == h && it.fps == fps && it.profile == profile }?.ok
    val hevcMain10Encoder: CodecCaps? get() = codecs.firstOrNull { it.encoder && it.mime == "video/hevc" && it.main10 && it.hardware }
        ?: codecs.firstOrNull { it.encoder && it.mime == "video/hevc" && it.main10 }
}

@Serializable data class Device(val fabricante: String = "", val modelo: String = "", val sdk: Int = 0, val build: String = "", val soc: String = "")

@Serializable
data class CameraCaps(
    val id: String,
    val logical: Boolean,
    val parentId: String? = null,
    val physicalIds: List<String> = emptyList(),
    val facing: String = "",
    val hardwareLevel: String = "",
    val focalLengths: List<Float> = emptyList(),
    val apertures: List<Float> = emptyList(),
    val sensorSizeMm: List<Float> = emptyList(),
    val pixelArray: List<Int> = emptyList(),
    val pixelArrayMaxRes: List<Int> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val isoRange: List<Int> = emptyList(),
    val exposureRangeNs: List<Long> = emptyList(),
    val maxFrameDurationNs: Long = 0,
    val fpsRanges: List<List<Int>> = emptyList(),
    val videoSizes: List<List<Int>> = emptyList(),
    val yuvSizes: List<List<Int>> = emptyList(),
    val jpegSizes: List<List<Int>> = emptyList(),
    val rawSizes: List<List<Int>> = emptyList(),
    val maxResRawSizes: List<List<Int>> = emptyList(),
    val maxResJpegSizes: List<List<Int>> = emptyList(),
    val highSpeed: List<String> = emptyList(),
    val dynamicRangeProfiles: List<String> = emptyList(),
    val recommendedTenBit: String = "",
    val stabilizationModes: List<String> = emptyList(),
    val oisModes: List<String> = emptyList(),
    val afModes: List<String> = emptyList(),
    val awbModes: List<String> = emptyList(),
    val minFocusDistance: Float = 0f,
    val whiteLevel: Int = 0,
    val blackLevel: List<Int> = emptyList(),
    val cfa: String = "",
    val sensorOrientation: Int = 0,
    val zoomRatioRange: List<Float> = emptyList(),
    val requestKeys: Int = 0,
    val resultKeys: Int = 0,
    val vendorKeys: List<String> = emptyList(),
) {
    fun has(cap: String) = cap in capabilities
    val label: String get() {
        val f = focalLengths.firstOrNull()
        val kind = if (logical) "lógica" else if (parentId != null) "física de $parentId" else ""
        return "Câmera $id ($facing${if (f != null) ", %.1f mm".format(f) else ""}${if (kind.isNotEmpty()) ", $kind" else ""})"
    }
}

@Serializable
data class CodecCaps(
    val name: String,
    val mime: String,
    val encoder: Boolean,
    val hardware: Boolean,
    val profiles: List<String> = emptyList(),
    val main10: Boolean = false,
    val bitrateMax: Int = 0,
    val maxWidth: Int = 0,
    val maxHeight: Int = 0,
    val fps4k: Double = 0.0,
    val fps8k: Double = 0.0,
    val bitrateModes: List<String> = emptyList(),
    val surfaceInput: Boolean = false,
    val p010: Boolean = false,
)

@Serializable data class GlCaps(val renderer: String = "", val version: String = "", val y2y: Boolean = false, val floatTex: Boolean = false, val tenBitEgl: Boolean = false, val extensions: String = "")
@Serializable data class Thermal(val status: Int = -1, val headroom10s: Float = Float.NaN)

@Serializable
data class TestResult(
    val cameraId: String,
    /** "video", "raw", "maxres-raw", "maxres-jpeg", "encoder" */
    val kind: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    /** "STANDARD", "HLG10", "RAW_SENSOR", "HEVC-Main10", ... */
    val profile: String,
    /** isSessionConfigurationSupported answer (null = API refused) */
    val declared: Boolean? = null,
    val ok: Boolean = false,
    val measuredFps: Double = 0.0,
    val detail: String = "",
)

@Serializable
data class NoisePoint(val cameraId: String, val iso: Int, val s: Double, val o: Double, val drStops: Double, val readNoiseInput: Double, val snr18Db: Double)

@Serializable data class IsoAdvice(val cameraId: String, val baseIso: Int, val invariantIso: Int, val explicacao: String)

object CapabilityStore {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private fun file(ctx: Context) = File(ctx.filesDir, "capabilities.json")

    @Volatile private var cache: Capabilities? = null

    fun load(ctx: Context): Capabilities? = cache ?: runCatching {
        file(ctx).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(Capabilities.serializer(), it) }
    }.getOrNull()?.also { cache = it }

    fun save(ctx: Context, c: Capabilities) {
        file(ctx).writeText(json.encodeToString(Capabilities.serializer(), c))
        cache = c
    }

    fun toJson(c: Capabilities) = json.encodeToString(Capabilities.serializer(), c)
}
