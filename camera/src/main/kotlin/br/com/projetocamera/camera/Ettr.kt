package br.com.projetocamera.camera

import kotlin.math.pow

/**
 * Auto-ETTR step (pure, tested): keep ISO at the probe's base ISO (max dynamic range) and move the
 * shutter by 1/3 stop toward "just below clipping" on the recorded signal. Never slower than 1/fps;
 * beyond that the ISO rises, and it comes back down first when there is too much light.
 * Returns the new (iso, exposureNs) or null when nothing should change.
 */
object Ettr {
    const val CLIP_HIGH = 0.004f
    const val CLIP_LOW = 0.0005f

    fun next(iso: Int, exposureNs: Long, clipFraction: Float, topBins: Float, baseIso: Int, fps: Int, isoRange: IntRange?, expRange: LongRange?): Pair<Int, Long>? {
        val maxExp = 1_000_000_000L / fps
        val factor = when {
            clipFraction > CLIP_HIGH -> 2.0.pow(-1.0 / 3)
            clipFraction < CLIP_LOW && topBins < 0.02f -> 2.0.pow(1.0 / 3)
            else -> return null
        }
        var i = iso.coerceAtLeast(baseIso)
        var e = exposureNs
        if (factor < 1 && i > baseIso) {
            i = maxOf(baseIso, (i * factor).toInt())
        } else {
            e = (exposureNs * factor).toLong()
            if (e > maxExp) { i = (i * e.toDouble() / maxExp).toInt(); e = maxExp }
        }
        isoRange?.let { i = i.coerceIn(it.first, it.last) }
        expRange?.let { e = e.coerceIn(it.first, it.last) }
        return if (i == iso && e == exposureNs) null else i to e
    }
}
