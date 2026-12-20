package br.com.projetocamera.gl

import java.nio.ByteBuffer

/**
 * Scopes computed from the analysis frame (LookSettings.View.ANALYSIS):
 * R = scene stops relative to 18% grey mapped from [-8, +8], G = output luma, B = max source code.
 */
class ScopeData(
    /** 64 bins over -8..+8 stops (0.25 stop each), normalized to the max bin. */
    val stopsHistogram: FloatArray,
    /** waveform: [columns][64 levels] of output luma, normalized. */
    val waveform: Array<FloatArray>,
    /** fraction of pixels whose source code is >= 0.995 (clipping on the recorded signal). */
    val clipFraction: Float,
    /** median scene stops (exposure readout). */
    val medianStops: Float,
) {
    companion object {
        const val BINS = 64
        const val WAVE_COLS = 96
        const val WAVE_LEVELS = 64

        fun compute(buf: ByteBuffer, w: Int, h: Int): ScopeData {
            val hist = IntArray(BINS)
            val wave = Array(WAVE_COLS) { IntArray(WAVE_LEVELS) }
            var clip = 0
            val stopsAll = IntArray(256)
            buf.position(0)
            for (y in 0 until h) for (x in 0 until w) {
                val i = (y * w + x) * 4
                val r = buf.get(i).toInt() and 0xff
                val g = buf.get(i + 1).toInt() and 0xff
                val b = buf.get(i + 2).toInt() and 0xff
                hist[(r * BINS / 256).coerceIn(0, BINS - 1)]++
                stopsAll[r]++
                wave[x * WAVE_COLS / w][(g * WAVE_LEVELS / 256).coerceIn(0, WAVE_LEVELS - 1)]++
                if (b >= 254) clip++
            }
            val hmax = (hist.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
            var wmax = 1
            for (c in wave) for (v in c) if (v > wmax) wmax = v
            var acc = 0; var med = 128; val half = w * h / 2
            for (k in 0 until 256) { acc += stopsAll[k]; if (acc >= half) { med = k; break } }
            return ScopeData(
                FloatArray(BINS) { hist[it] / hmax },
                Array(WAVE_COLS) { c -> FloatArray(WAVE_LEVELS) { (wave[c][it].toFloat() / wmax).coerceAtMost(1f) } },
                clip.toFloat() / (w * h),
                med / 255f * 16f - 8f,
            )
        }
    }
}
