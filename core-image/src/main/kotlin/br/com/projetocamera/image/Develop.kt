package br.com.projetocamera.image

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.pow

/** Crop in raw (sensor) coordinates; x/y/width/height even for Bayer data. */
data class CropRect(val x: Int, val y: Int, val width: Int, val height: Int)

data class DevelopParams(
    val ev: Double = 0.0,
    /** null = as shot */
    val kelvin: Double? = null,
    val tint: Double = 0.0,
    /** eyedropper: camera RGB of a grey (overrides kelvin) */
    val pickedNeutral: DoubleArray? = null,
    /** 0..1 */
    val sharpen: Double = 0.0,
    /** 0..1 chroma (and a little luma) noise reduction */
    val noise: Double = 0.0,
    val crop: CropRect? = null,
    /** applies the DNG BaselineExposure (camera's own exposure offset) */
    val useBaselineExposure: Boolean = true,
)

/** Scene-linear BT.2020 (D65) rows: [rgb] interleaved, [rows] × [width]. */
class SceneStrip(val y0: Int, val rows: Int, val width: Int, val rgb: FloatArray)

/**
 * RAW developer: black/white -> white balance (clip to neutral) -> demosaic -> camera matrix ->
 * BT.2020 linear × 2^EV -> optional chroma NR and sharpening. Works in strips (bounded memory at
 * any resolution) on all cores; strips are delivered to the sink in order.
 */
class RawDeveloper(val raw: RawImage, val p: DevelopParams = DevelopParams()) {
    val solution = CameraColor.solve(raw.color, p.kelvin, p.tint, p.pickedNeutral)
    val crop: CropRect = p.crop?.let {
        if (raw.isBayer) CropRect(it.x and 1.inv(), it.y and 1.inv(), it.width and 1.inv(), it.height and 1.inv()) else it
    }?.takeIf { it.width > 0 && it.height > 0 && it.x + it.width <= raw.width && it.y + it.height <= raw.height }
        ?: CropRect(0, 0, raw.width, raw.height)
    private val gain = 2.0.pow(p.ev + if (p.useBaselineExposure) raw.color.baselineExposure else 0.0)
    private val m = solution.wbTo2020.toList().flatten().map { (it * gain).toFloat() }.toFloatArray()
    private val inv = FloatArray(3) { (1.0 / solution.neutral[it]).toFloat() }

    fun outputWidth(scale: Int) = crop.width / scale
    fun outputHeight(scale: Int) = crop.height / scale

    /**
     * Develops the crop at 1:[scale] (1 = full demosaic; 2, 4... = binned quads, for previews).
     * [sink] receives strips in order on the calling thread.
     */
    fun develop(scale: Int = 1, stripRows: Int = 128, threads: Int = Runtime.getRuntime().availableProcessors(), sink: (SceneStrip) -> Unit) {
        val w = outputWidth(scale); val h = outputHeight(scale)
        val strips = (0 until h step stripRows).toList()
        val pool = Executors.newFixedThreadPool(threads.coerceAtLeast(1))
        try {
            for (batch in strips.chunked(threads.coerceAtLeast(1) * 2)) {
                val futures = batch.map { y0 -> pool.submit(Callable { strip(scale, y0, minOf(stripRows, h - y0), w, h) }) }
                futures.forEach { sink(it.get()) }
            }
        } finally {
            pool.shutdown()
        }
    }

    /** Convenience: the whole image at 1:[scale] in memory (previews only). */
    fun developAll(scale: Int): SceneStrip {
        val w = outputWidth(scale); val h = outputHeight(scale)
        val out = FloatArray(w * h * 3)
        develop(scale) { s -> System.arraycopy(s.rgb, 0, out, s.y0 * w * 3, s.rows * w * 3) }
        return SceneStrip(0, h, w, out)
    }

    private val margin = 2

    private fun strip(scale: Int, y0: Int, rows: Int, w: Int, h: Int): SceneStrip {
        // camera RGB (white balanced, clipped to neutral) with a margin for the filters
        val my = margin
        val ext = rows + 2 * my
        val wb = FloatArray(w * ext * 3)
        when {
            raw.isBayer && scale == 1 -> demosaicRows(y0 - my, ext, wb)
            raw.isBayer -> binnedRows(scale, y0 - my, ext, w, h, wb)
            else -> linearRows(scale, y0 - my, ext, w, h, wb)
        }
        // camera -> BT.2020 × gain
        val out = FloatArray(w * ext * 3)
        var i = 0
        while (i < wb.size) {
            val r = wb[i]; val g = wb[i + 1]; val b = wb[i + 2]
            out[i] = m[0] * r + m[1] * g + m[2] * b
            out[i + 1] = m[3] * r + m[4] * g + m[5] * b
            out[i + 2] = m[6] * r + m[7] * g + m[8] * b
            i += 3
        }
        if (p.noise > 0) chromaNr(out, w, ext, p.noise.toFloat())
        if (p.sharpen > 0) sharpen(out, w, ext, (p.sharpen * 1.2).toFloat())
        val core = FloatArray(w * rows * 3)
        System.arraycopy(out, my * w * 3, core, 0, core.size)
        return SceneStrip(y0, rows, w, core)
    }

    private fun reflect(v: Int, n: Int): Int {
        var x = v
        while (x < 0 || x >= n) { x = if (x < 0) -x else 2 * (n - 1) - x }
        return x
    }

    /** White-balanced, clipped CFA value at crop coordinates (reflected at the borders, CFA phase kept). */
    private fun cfaVal(x: Int, y: Int): Float {
        val xx = reflect(x, crop.width) + crop.x; val yy = reflect(y, crop.height) + crop.y
        val c = raw.cfaAt(xx, yy)
        return (raw.norm(xx, yy) * inv[c]).coerceIn(0f, 1f)
    }

    private fun colorAt(x: Int, y: Int): Int = raw.cfaAt(reflect(x, crop.width) + crop.x, reflect(y, crop.height) + crop.y)

    /**
     * Directional Hamilton–Adams green + colour-difference R/B (the core of AHD), on a local plane
     * with 4 extra pixels around the requested rows.
     */
    private fun demosaicRows(yStart: Int, rows: Int, dst: FloatArray) {
        val w = crop.width
        val pad = 4
        val pw = w + 2 * pad; val ph = rows + 2 * pad
        val cfa = FloatArray(pw * ph)
        val col = ByteArray(pw * ph)
        for (py in 0 until ph) for (px in 0 until pw) {
            val x = px - pad; val y = yStart + py - pad
            cfa[py * pw + px] = cfaVal(x, y); col[py * pw + px] = colorAt(x, y).toByte()
        }
        val g = FloatArray(pw * ph)
        for (py in 2 until ph - 2) for (px in 2 until pw - 2) {
            val i = py * pw + px
            if (col[i].toInt() == 1) { g[i] = cfa[i]; continue }
            val c0 = cfa[i]
            val gh = (cfa[i - 1] + cfa[i + 1]) * 0.5f + (2 * c0 - cfa[i - 2] - cfa[i + 2]) * 0.25f
            val gv = (cfa[i - pw] + cfa[i + pw]) * 0.5f + (2 * c0 - cfa[i - 2 * pw] - cfa[i + 2 * pw]) * 0.25f
            val dh = abs(cfa[i - 1] - cfa[i + 1]) + abs(2 * c0 - cfa[i - 2] - cfa[i + 2])
            val dv = abs(cfa[i - pw] - cfa[i + pw]) + abs(2 * c0 - cfa[i - 2 * pw] - cfa[i + 2 * pw])
            g[i] = when { dh < dv -> gh; dv < dh -> gv; else -> (gh + gv) * 0.5f }.coerceIn(0f, 1f)
        }
        // R and B by colour difference
        for (py in 0 until rows) {
            val qy = py + pad
            for (x in 0 until w) {
                val qx = x + pad
                val i = qy * pw + qx
                val c = col[i].toInt()
                val gg = g[i]
                var r: Float; var b: Float
                fun diff(j: Int) = cfa[j] - g[j]
                when (c) {
                    0 -> { r = cfa[i]; b = gg + (diff(i - pw - 1) + diff(i - pw + 1) + diff(i + pw - 1) + diff(i + pw + 1)) * 0.25f }
                    2 -> { b = cfa[i]; r = gg + (diff(i - pw - 1) + diff(i - pw + 1) + diff(i + pw - 1) + diff(i + pw + 1)) * 0.25f }
                    else -> {
                        // green site: horizontal neighbours are one colour, vertical the other
                        val hc = col[i - 1].toInt()
                        val hd = (diff(i - 1) + diff(i + 1)) * 0.5f
                        val vd = (diff(i - pw) + diff(i + pw)) * 0.5f
                        if (hc == 0) { r = gg + hd; b = gg + vd } else { b = gg + hd; r = gg + vd }
                    }
                }
                val o = (py * w + x) * 3
                dst[o] = r.coerceIn(0f, 1f); dst[o + 1] = gg; dst[o + 2] = b.coerceIn(0f, 1f)
            }
        }
    }

    /** 1:[scale] preview: each output pixel averages the R, G, B sites of a scale×scale block. */
    private fun binnedRows(scale: Int, yStart: Int, rows: Int, w: Int, h: Int, dst: FloatArray) {
        for (r in 0 until rows) {
            val oy = reflect(yStart + r, h)
            for (ox in 0 until w) {
                var sr = 0f; var sg = 0f; var sb = 0f; var nr = 0; var ng = 0; var nb = 0
                for (dy in 0 until scale) for (dx in 0 until scale) {
                    val x = ox * scale + dx; val y = oy * scale + dy
                    val v = cfaVal(x, y)
                    when (colorAt(x, y)) { 0 -> { sr += v; nr++ }; 1 -> { sg += v; ng++ }; else -> { sb += v; nb++ } }
                }
                val o = (r * w + ox) * 3
                dst[o] = if (nr > 0) sr / nr else 0f; dst[o + 1] = if (ng > 0) sg / ng else 0f; dst[o + 2] = if (nb > 0) sb / nb else 0f
            }
        }
    }

    private fun linearRows(scale: Int, yStart: Int, rows: Int, w: Int, h: Int, dst: FloatArray) {
        for (r in 0 until rows) {
            val oy = reflect(yStart + r, h)
            for (ox in 0 until w) {
                val x = crop.x + ox * scale; val y = crop.y + oy * scale
                val o = (r * w + ox) * 3
                for (c in 0..2) dst[o + c] = (raw.norm(x, y, c) * inv[c]).coerceIn(0f, 1f)
            }
        }
    }

    companion object {
        private const val KR = 0.2627f; private const val KG = 0.6780f; private const val KB = 0.0593f

        /** Chroma blur (5×5 box) mixed by [s]; luma gets a light 3×3 blend. Rows at the edges are left as is. */
        fun chromaNr(img: FloatArray, w: Int, h: Int, s: Float) {
            val n = w * h
            val y = FloatArray(n); val cb = FloatArray(n); val cr = FloatArray(n)
            for (i in 0 until n) {
                val r = img[i * 3]; val g = img[i * 3 + 1]; val b = img[i * 3 + 2]
                val l = KR * r + KG * g + KB * b
                y[i] = l; cb[i] = b - l; cr[i] = r - l
            }
            val bcb = box(cb, w, h, 2); val bcr = box(cr, w, h, 2); val by = box(y, w, h, 1)
            for (i in 0 until n) {
                val l = y[i] + 0.3f * s * (by[i] - y[i])
                val b2 = cb[i] + s * (bcb[i] - cb[i]); val r2 = cr[i] + s * (bcr[i] - cr[i])
                val r = l + r2; val b = l + b2
                img[i * 3] = r; img[i * 3 + 2] = b; img[i * 3 + 1] = (l - KR * r - KB * b) / KG
            }
        }

        /** Unsharp mask on luma (3×3), applied as a ratio so colours keep their hue. */
        fun sharpen(img: FloatArray, w: Int, h: Int, amount: Float) {
            val n = w * h
            val y = FloatArray(n) { KR * img[it * 3] + KG * img[it * 3 + 1] + KB * img[it * 3 + 2] }
            val b = box(y, w, h, 1)
            for (i in 0 until n) {
                val l = y[i]
                if (l <= 1e-6f) continue
                val l2 = (l + amount * (l - b[i])).coerceAtLeast(0f)
                val k = (l2 / l).coerceIn(0.5f, 2f)
                img[i * 3] *= k; img[i * 3 + 1] *= k; img[i * 3 + 2] *= k
            }
        }

        private fun box(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val tmp = FloatArray(src.size); val out = FloatArray(src.size)
            for (y in 0 until h) {
                var acc = 0f; var cnt = 0
                for (x in -r..r) { val xx = x.coerceIn(0, w - 1); acc += src[y * w + xx]; cnt++ }
                for (x in 0 until w) {
                    tmp[y * w + x] = acc / cnt
                    val add = (x + r + 1).coerceIn(0, w - 1); val sub = (x - r).coerceIn(0, w - 1)
                    acc += src[y * w + add] - src[y * w + sub]
                }
            }
            for (x in 0 until w) {
                var acc = 0f; var cnt = 0
                for (y in -r..r) { val yy = y.coerceIn(0, h - 1); acc += tmp[yy * w + x]; cnt++ }
                for (y in 0 until h) {
                    out[y * w + x] = acc / cnt
                    val add = (y + r + 1).coerceIn(0, h - 1); val sub = (y - r).coerceIn(0, h - 1)
                    acc += tmp[add * w + x] - tmp[sub * w + x]
                }
            }
            return out
        }
    }
}
