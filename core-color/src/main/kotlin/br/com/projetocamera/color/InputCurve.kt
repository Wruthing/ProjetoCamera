package br.com.projetocamera.color

/**
 * Input signals the app can feed into the look LUTs. Every LUT is built for Samsung Log code
 * (BT.2020); other inputs are converted to that domain first (in the shader or on the CPU):
 * input code -> scene linear BT.2020 (18% grey = 0.18) -> Samsung Log encode -> LUT.
 * Samsung Log reaches code 1.0 at 12.0 linear (+6 stops over grey), so it holds every input here.
 */
enum class InputCurve(val id: Int, val label: String) {
    SAMSUNG_LOG(0, "Samsung Log (BT.2020)"),
    HLG(1, "HLG (BT.2100, BT.2020)"),
    APPLE_LOG(2, "Apple Log (BT.2020)"),
    REC709(3, "Rec.709 SDR (gama 2.4)"),
    LINEAR_2020(4, "Linear de cena BT.2020"),
    LINEAR_709(5, "Linear de cena BT.709"),
    PQ(6, "PQ HDR10 (BT.2100, BT.2020)");

    /** Input code (one channel) -> scene linear (primaries of the curve). */
    fun toSceneLinear(v: Double): Double = when (this) {
        SAMSUNG_LOG -> ColorMath.samsungLogDecode(v)
        HLG -> ColorMath.hlgInverseOetf(v) / ColorMath.HLG_REF_WHITE_E
        APPLE_LOG -> ColorMath.appleLogDecode(v)
        // Rec.709 SDR: display gamma 2.4 with diffuse white = 1.0 (approximation; no inverse tone map)
        REC709 -> ColorMath.bt1886(v, 2.4)
        LINEAR_2020, LINEAR_709 -> v
        PQ -> ColorMath.pqEotf(v) / ColorMath.PQ_NITS_PER_SCENE
    }

    val isBt709Primaries: Boolean get() = this == REC709 || this == LINEAR_709

    /** Converts an RGB triple of this input to Samsung Log code (in place). */
    fun toSamsungLog(rgb: DoubleArray) {
        if (this == SAMSUNG_LOG) return
        for (i in 0..2) rgb[i] = toSceneLinear(rgb[i])
        if (isBt709Primaries) ColorMath.M709_TO_2020.applyInPlace(rgb)
        for (i in 0..2) rgb[i] = ColorMath.samsungLogEncode(rgb[i])
    }

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id } ?: SAMSUNG_LOG
    }
}

/** Helpers to build the LUTs the app uses (preview 33³, export 65³). */
object LutFactory {
    const val PREVIEW_SIZE = 33
    const val EXPORT_SIZE = 65

    fun look(params: LookParams, n: Int, intensity: Double = 1.0, base: BaseParams = BaseParams(), title: String = ""): Lut3D {
        val r = LookRenderer(params, intensity, base)
        return Lut3D.generate(n, title) { a, b, c, o -> r.renderLog(a, b, c, o) }
    }

    fun base(n: Int, gamma: Double = 2.4, base: BaseParams = BaseParams()): Lut3D {
        val e = BaseEngine(base, gamma)
        return Lut3D.generate(n, "S25U 00 Base Neutra") { a, b, c, o -> e.renderLog(a, b, c, o) }
    }

    fun lookOnlyFromBase709(params: LookParams, n: Int, intensity: Double = 1.0, base: BaseParams = BaseParams()): Lut3D {
        val r = LookRenderer(params, intensity, base)
        return Lut3D.generate(n) { a, b, c, o -> r.renderFromBase709(a, b, c, o) }
    }
}
