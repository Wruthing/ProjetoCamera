package br.com.projetocamera.color

/** User adjustments on top of a preset (applied in the engine, so they are exact, not a second LUT). */
@kotlinx.serialization.Serializable
data class LookAdjust(
    /** extra warmth in kelvin (+ = warmer), added to the preset's `warm` */
    val warm: Double = 0.0,
    /** extra tint (+ = green, - = magenta), added to the preset's `tint` */
    val tint: Double = 0.0,
    /** saturation multiplier */
    val sat: Double = 1.0,
    /** skin magnet strength multiplier (0 = off, 1 = preset) */
    val skin: Double = 1.0,
    /** contrast: scales the tone curve exponent g */
    val contrast: Double = 1.0,
    /** highlight roll-off: scales xw (bigger = longer shoulder) */
    val highlight: Double = 1.0,
    /** blue/sky hue gain multiplier */
    val sky: Double = 1.0,
) {
    fun apply(p: LookParams): LookParams = p.copy(
        warm = p.warm + warm,
        tint = p.tint + tint,
        sat = p.sat * sat,
        g = p.g * contrast,
        xw = p.xw * highlight,
        skin = p.skin.copy(strength = (p.skin.strength * skin).coerceIn(0.0, 1.0)),
        hueGain = if (sky == 1.0) p.hueGain else p.hueGain + mapOf(
            "blue" to (p.hueGain["blue"] ?: 1.0) * sky, "cyan" to (p.hueGain["cyan"] ?: 1.0) * sky),
    )

    val isIdentity get() = this == LookAdjust()
}

/** A selectable look: a preset plus a default intensity (the CORINGA ships as 100/70/40%). */
data class LookChoice(val id: String, val nome: String, val desc: String, val params: LookParams?, val intensity: Double) {
    val isBase get() = params == null
}

object LookCatalog {
    val presets: PresetFile by lazy { Presets.bundled() }

    val choices: List<LookChoice> by lazy {
        val out = ArrayList<LookChoice>()
        out += LookChoice("00_Base_Neutra", "Base neutra (Log → Rec.709)", "Conversão técnica, sem look.", null, 1.0)
        for (l in presets.looks) {
            if (l.id.startsWith("01_CORINGA")) {
                for (k in presets.intensidadesCoringa) {
                    out += LookChoice("${l.id}_${(k * 100).toInt()}pct", "${l.nome} ${(k * 100).toInt()}%", l.desc, l.params, k)
                }
            } else out += LookChoice(l.id, l.nome, l.desc, l.params, 1.0)
        }
        out
    }

    /** Default: CORINGA 70% (report section 7.2). */
    val default: LookChoice get() = choices.first { it.id == "01_CORINGA_iPhone_Vivo_70pct" }

    fun byId(id: String?) = choices.firstOrNull { it.id == id } ?: default

    /**
     * Builds the (look, base) LUT pair for the GPU. Intensity is mixed in the shader, so the look LUT
     * is always the 100% render. [gamma] 2.4 = Rec.709/BT.1886, 2.2 = phone screens.
     */
    /** Per-node renderer at 100% (same engine choice as [luts]); thread-safe, used by [LutStack]. */
    fun renderer(choice: LookChoice, gamma: Double, adjust: LookAdjust = LookAdjust()): (Double, Double, Double, DoubleArray) -> Unit {
        val baseParams = presets.base
        return if (choice.params == null && adjust.isIdentity) {
            val e = BaseEngine(baseParams, gamma); { r, g, b, o -> e.renderLog(r, g, b, o) }
        } else {
            val p = if (choice.params == null) {
                adjust.apply(LookParams(g = baseParams.g, t = baseParams.t, midOut = baseParams.midOut, xw = baseParams.xw, pcMix = 1.0, hlDesat = 0.0, outGamma = gamma))
            } else adjust.apply(choice.params).copy(outGamma = gamma)
            val e = LookRenderer(p, 1.0, baseParams); { r, g, b, o -> e.renderLog(r, g, b, o) }
        }
    }

    fun luts(choice: LookChoice, n: Int, gamma: Double, adjust: LookAdjust = LookAdjust()): Pair<Lut3D, Lut3D> {
        val baseParams = presets.base
        val base = LutFactory.base(n, gamma, baseParams)
        val look = if (choice.params == null) {
            if (adjust.isIdentity) base else LutFactory.look(adjust.apply(LookParams(g = baseParams.g, t = baseParams.t, midOut = baseParams.midOut, xw = baseParams.xw, pcMix = 1.0, hlDesat = 0.0, outGamma = gamma)), n, 1.0, baseParams)
        } else {
            LutFactory.look(adjust.apply(choice.params).copy(outGamma = gamma), n, 1.0, baseParams)
        }
        return look to base
    }
}
