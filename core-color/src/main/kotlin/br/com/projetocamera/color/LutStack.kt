package br.com.projetocamera.color

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Input domain of a user LUT (N2 item 3).
 * - [SAMSUNG_LOG], [APPLE_LOG], [HLG]: technical / all-in-one LUTs ("log → output"). They read the
 *   camera signal (converted from our Samsung Log domain when needed) and REPLACE the look.
 * - [REC709]: creative LUT, Rec.709 display code in and out, applied AFTER the Base/look.
 */
@Serializable
enum class LutSpace {
    @SerialName("samsung_log") SAMSUNG_LOG,
    @SerialName("rec709") REC709,
    @SerialName("apple_log") APPLE_LOG,
    @SerialName("hlg") HLG;

    val replacesLook: Boolean get() = this != REC709

    /** Samsung Log code (BT.2020) -> this LUT's input code. Not used for [REC709]. */
    fun fromSamsungLog(x: Double): Double = when (this) {
        SAMSUNG_LOG -> x
        APPLE_LOG -> ColorMath.appleLogEncode(ColorMath.samsungLogDecode(x))
        HLG -> ColorMath.hlgOetf((ColorMath.samsungLogDecode(x) * ColorMath.HLG_REF_WHITE_E).coerceAtLeast(0.0))
        REC709 -> x
    }

    companion object {
        private val FOREIGN = listOf("slog", "s-log", "s_log", "vlog", "v-log", "clog", "c-log", "logc", "log-c", "flog", "f-log", "nlog", "n-log", "dlog", "d-log", "hlog", "blackmagic", "bmd film", "redlog", "log3g10", "arri")

        /** Suggests the input domain from file name, TITLE and comments (user can change it). */
        fun suggest(name: String, title: String = ""): LutSpace {
            val s = (name + " " + title).lowercase()
            return when {
                "apple" in s && "log" in s -> APPLE_LOG
                "hlg" in s -> HLG
                // any "log" LUT (Samsung's official Log->Rec.709, our pack, other vendors) reads a log signal
                "log" in s || isForeignLog(s) -> SAMSUNG_LOG
                else -> REC709
            }
        }

        /** True when the name mentions another vendor's log curve (S-Log3, V-Log, LogC...). */
        fun isForeignLog(text: String): Boolean {
            val s = text.lowercase()
            return FOREIGN.any { it in s }
        }
    }
}

/** One user LUT in the stack, already loaded. */
class StackStep(val cube: CubeFile, val space: LutSpace, val intensity: Double)

/**
 * Composes Base/look (+ adjustments) and up to [MAX] user LUTs into ONE 3D LUT on the CPU
 * (double precision, tetrahedral for every step). The shader stays the same: it still mixes the
 * result with Base 0 by the global intensity.
 *
 * Evaluation for a Samsung Log node x:
 *   y = look100(x)
 *   for each step: z = step(prev or x converted to its log), y = y + k·(z − y)
 * Each stage output is limited to [0, 1] in display code, as the engine limits its final code
 * (and as a grading app applies LUTs in sequence without extended range) (D14).
 */
object LutStack {
    const val MAX = 3

    fun build(
        choice: LookChoice,
        n: Int,
        gamma: Double,
        adjust: LookAdjust = LookAdjust(),
        steps: List<StackStep> = emptyList(),
        title: String = "",
    ): Pair<Lut3D, Lut3D> {
        if (steps.isEmpty()) return LookCatalog.luts(choice, n, gamma, adjust)
        val base = LutFactory.base(n, gamma, LookCatalog.presets.base)
        val look = LookCatalog.renderer(choice, gamma, adjust)
        val lut = Lut3D.generate(n, title) { r, g, b, out -> evaluate(look, steps, r, g, b, out) }
        return lut to base
    }

    /** Applies look + steps to one Samsung Log code triple. */
    fun evaluate(look: (Double, Double, Double, DoubleArray) -> Unit, steps: List<StackStep>, r: Double, g: Double, b: Double, out: DoubleArray) {
        look(r, g, b, out)
        clamp(out)
        val z = DoubleArray(3)
        for (s in steps.take(MAX)) {
            if (s.intensity <= 0.0) continue
            if (s.space == LutSpace.REC709) {
                s.cube.apply(out[0], out[1], out[2], z)
            } else {
                s.cube.apply(s.space.fromSamsungLog(r), s.space.fromSamsungLog(g), s.space.fromSamsungLog(b), z)
            }
            clamp(z)
            val k = s.intensity.coerceIn(0.0, 1.0)
            for (c in 0..2) out[c] += k * (z[c] - out[c])
        }
    }

    private fun clamp(v: DoubleArray) { for (c in 0..2) v[c] = v[c].coerceIn(0.0, 1.0) }

    /**
     * The final .cube the user exports: composed LUT mixed with Base 0 by [intensity], exactly
     * what the shader shows (intensity mixes in output code space).
     */
    fun bake(look: Lut3D, base: Lut3D, intensity: Double, title: String): Lut3D {
        val k = intensity.toFloat()
        return Lut3D(look.size, FloatArray(look.data.size) { base.data[it] + k * (look.data[it] - base.data[it]) }, title)
    }
}
