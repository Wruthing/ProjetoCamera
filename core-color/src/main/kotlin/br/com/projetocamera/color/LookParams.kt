package br.com.projetocamera.color

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Skin "magnet" (lookengine DEFAULT['skin']). */
@Serializable
data class SkinParams(
    val strength: Double = 0.0,
    val target: Double = 58.0,
    val width: Double = 14.0,
    val sat: Double = 1.0,
)

/** Split toning in Oklab a/b (lookengine DEFAULT['split']). */
@Serializable
data class SplitParams(
    @SerialName("shadow_ab") val shadowAb: List<Double> = listOf(0.0, 0.0),
    @SerialName("high_ab") val highAb: List<Double> = listOf(0.0, 0.0),
    val amount: Double = 0.0,
)

/** All look parameters; defaults are lookengine.DEFAULT. Names follow the Python/JSON keys. */
@Serializable
data class LookParams(
    val exposure: Double = 0.0,
    val warm: Double = 0.0,
    val tint: Double = 0.0,
    val g: Double = 1.12,
    val t: Double = 0.012,
    @SerialName("mid_out") val midOut: Double = 0.14,
    val xw: Double = 16.0,
    @SerialName("pc_mix") val pcMix: Double = 0.3,
    @SerialName("hl_desat") val hlDesat: Double = 0.5,
    @SerialName("hl_start") val hlStart: Double = 0.75,
    @SerialName("shadow_sat") val shadowSat: Double = 1.0,
    val sat: Double = 1.0,
    @SerialName("vib_knee") val vibKnee: List<Double> = listOf(0.10, 0.28),
    @SerialName("hue_gain") val hueGain: Map<String, Double> = emptyMap(),
    @SerialName("hue_shift") val hueShift: Map<String, Double> = emptyMap(),
    @SerialName("hue_light") val hueLight: Map<String, Double> = emptyMap(),
    val skin: SkinParams = SkinParams(),
    val split: SplitParams = SplitParams(),
    val fade: Double = 0.0,
    @SerialName("white_cap") val whiteCap: Double = 1.0,
    @SerialName("out_gamma") val outGamma: Double = 2.4,
)

@Serializable
data class BaseParams(val g: Double = 1.10, val t: Double = 0.010, @SerialName("mid_out") val midOut: Double = 0.12, val xw: Double = 12.0)

@Serializable
data class LookPreset(
    val id: String,
    val nome: String,
    val desc: String,
    val params: LookParams,
)

@Serializable
data class PresetFile(
    val versao: Int,
    val fonte: String = "",
    val default: LookParams = LookParams(),
    val base: BaseParams = BaseParams(),
    @SerialName("intensidades_coringa") val intensidadesCoringa: List<Double> = listOf(1.0, 0.7, 0.4),
    @SerialName("hue_centers") val hueCenters: Map<String, Double> = emptyMap(),
    val looks: List<LookPreset>,
)

object Presets {
    val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    fun parse(text: String): PresetFile = json.decodeFromString(PresetFile.serializer(), text)

    fun toJson(file: PresetFile): String = json.encodeToString(PresetFile.serializer(), file)

    /** Presets bundled with core-color (generated from referencia/codigo/presets.py). */
    fun bundled(): PresetFile {
        val stream = Presets::class.java.getResourceAsStream("/presets/presets.json")
            ?: error("presets.json not found on classpath")
        return parse(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }
}
