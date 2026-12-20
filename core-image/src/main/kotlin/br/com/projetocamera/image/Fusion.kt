package br.com.projetocamera.image

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Burst fusion in the RAW domain ("Máxima qualidade"), own implementation of the ideas in
 * Hasinoff et al. 2016 (HDR+) and Monod, Delon, Veit (IPOL 2021): tile alignment on a coarse-to-fine
 * pyramid of the half-resolution grey image (2×2 CFA quads, so shifts stay CFA aligned), then a
 * robust per-quad merge weighted by the noise model σ² = S·x + O. No code from the AGPL reference.
 */
object BurstFusion {
    const val TILE = 32 // half-res pixels (64 raw pixels)

    class Pyramid(val levels: List<Level>) { class Level(val g: FloatArray, val w: Int, val h: Int) }

    class Result(val raw: RawImage, /** per frame: tile motions (dx,dy) in half-res units */ val motions: List<IntArray>, val tilesX: Int, val tilesY: Int)

    fun halfGray(r: RawImage): Pyramid.Level {
        val w = r.width / 2; val h = r.height / 2
        val g = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            g[y * w + x] = (r.norm(2 * x, 2 * y) + r.norm(2 * x + 1, 2 * y) + r.norm(2 * x, 2 * y + 1) + r.norm(2 * x + 1, 2 * y + 1)) * 0.25f
        }
        return Pyramid.Level(g, w, h)
    }

    fun pyramid(l0: Pyramid.Level, levels: Int = 3): Pyramid {
        val out = arrayListOf(l0)
        repeat(levels - 1) {
            val p = out.last(); val w = p.w / 2; val h = p.h / 2
            val g = FloatArray(w * h) { i -> val x = i % w; val y = i / w
                (p.g[(2 * y) * p.w + 2 * x] + p.g[(2 * y) * p.w + 2 * x + 1] + p.g[(2 * y + 1) * p.w + 2 * x] + p.g[(2 * y + 1) * p.w + 2 * x + 1]) * 0.25f }
            out += Pyramid.Level(g, w, h)
        }
        return Pyramid(out)
    }

    private fun sad(ref: Pyramid.Level, alt: Pyramid.Level, x0: Int, y0: Int, ts: Int, dx: Int, dy: Int): Float {
        var s = 0f
        val step = if (ts >= 16) 2 else 1
        var y = y0
        while (y < y0 + ts) {
            if (y >= ref.h) break
            val ay = (y + dy).coerceIn(0, alt.h - 1)
            var x = x0
            while (x < x0 + ts) {
                if (x >= ref.w) break
                val ax = (x + dx).coerceIn(0, alt.w - 1)
                s += abs(ref.g[y * ref.w + x] - alt.g[ay * alt.w + ax])
                x += step
            }
            y += step
        }
        return s
    }

    /** Coarse-to-fine tile alignment. Returns (dx,dy) per level-0 tile, in half-res pixels. */
    fun align(ref: Pyramid, alt: Pyramid): IntArray {
        val l0 = ref.levels[0]
        val tx = (l0.w + TILE - 1) / TILE; val ty = (l0.h + TILE - 1) / TILE
        val mv = IntArray(tx * ty * 2)
        for (t in 0 until tx * ty) {
            var dx = 0; var dy = 0
            for (lv in ref.levels.indices.reversed()) {
                val f = 1 shl lv
                val r = ref.levels[lv]; val a = alt.levels[lv]
                val ts = (TILE / f).coerceAtLeast(4)
                val x0 = (t % tx) * TILE / f; val y0 = (t / tx) * TILE / f
                val radius = if (lv == ref.levels.lastIndex) 4 else 1
                var best = Float.MAX_VALUE; var bx = dx; var by = dy
                for (sy in -radius..radius) for (sx in -radius..radius) {
                    val c = sad(r, a, x0, y0, ts, dx + sx, dy + sy)
                    if (c < best) { best = c; bx = dx + sx; by = dy + sy }
                }
                dx = bx; dy = by
                if (lv > 0) { dx *= 2; dy *= 2 }
            }
            mv[t * 2] = dx; mv[t * 2 + 1] = dy
        }
        return mv
    }

    /**
     * Merges [frames] (frame 0 is the reference). [noiseS]/[noiseO]: σ² = S·x + O in normalized raw
     * units (DNG NoiseProfile / Camera2 SENSOR_NOISE_PROFILE); [robustness] scales the rejection.
     */
    fun fuse(frames: List<RawImage>, noiseS: Double = 2e-4, noiseO: Double = 2e-6, robustness: Double = 3.0, threads: Int = Runtime.getRuntime().availableProcessors()): Result {
        require(frames.isNotEmpty() && frames.all { it.isBayer && it.width == frames[0].width && it.height == frames[0].height })
        val ref = frames[0]
        val g0 = halfGray(ref)
        val pyr0 = pyramid(g0)
        val grays = ArrayList<Pyramid.Level>()
        val motions = ArrayList<IntArray>()
        for (f in frames.drop(1)) {
            val g = halfGray(f); grays += g
            motions += align(pyr0, pyramid(g))
        }
        val w = ref.width; val h = ref.height
        val hw = w / 2; val hh = h / 2
        val tx = (hw + TILE - 1) / TILE
        val out = ShortArray(w * h)
        val pool = Executors.newFixedThreadPool(threads.coerceAtLeast(1))
        try {
            (0 until hh).chunked(64).map { rows ->
                pool.submit(Callable {
                    for (y in rows) for (x in 0 until hw) {
                        val t = (y / TILE) * tx + (x / TILE)
                        val gr = g0.g[y * hw + x]
                        val sigma = sqrt((noiseS * gr + noiseO) / 4.0 * 2.0).toFloat()
                        val thr = (robustness * sigma).toFloat().coerceAtLeast(1e-5f)
                        var acc0 = 0f; var acc1 = 0f; var acc2 = 0f; var acc3 = 0f; var wsum = 1f
                        acc0 += ref.norm(2 * x, 2 * y); acc1 += ref.norm(2 * x + 1, 2 * y); acc2 += ref.norm(2 * x, 2 * y + 1); acc3 += ref.norm(2 * x + 1, 2 * y + 1)
                        for (k in motions.indices) {
                            val ax = (x + motions[k][t * 2]).coerceIn(0, hw - 1); val ay = (y + motions[k][t * 2 + 1]).coerceIn(0, hh - 1)
                            val d = abs(grays[k].g[ay * hw + ax] - gr)
                            val q = d / thr
                            if (q >= 1f) continue
                            val wt = (1 - q * q) * (1 - q * q)
                            val f = frames[k + 1]
                            acc0 += wt * f.norm(2 * ax, 2 * ay); acc1 += wt * f.norm(2 * ax + 1, 2 * ay)
                            acc2 += wt * f.norm(2 * ax, 2 * ay + 1); acc3 += wt * f.norm(2 * ax + 1, 2 * ay + 1)
                            wsum += wt
                        }
                        fun q16(v: Float) = (v / wsum * 65535f + 0.5f).toInt().coerceIn(0, 65535).toShort()
                        out[(2 * y) * w + 2 * x] = q16(acc0); out[(2 * y) * w + 2 * x + 1] = q16(acc1)
                        out[(2 * y + 1) * w + 2 * x] = q16(acc2); out[(2 * y + 1) * w + 2 * x + 1] = q16(acc3)
                    }
                })
            }.forEach { it.get() }
        } finally {
            pool.shutdown()
        }
        val n = frames.size.toDouble()
        val merged = RawImage(
            w, h, out, 1, ref.cfa, DoubleArray(4), 65535.0, ref.color, ref.orientation,
            noise = doubleArrayOf(noiseS / n, noiseO / n), make = ref.make, model = ref.model, iso = ref.iso, exposureNs = ref.exposureNs,
        )
        return Result(merged, motions, tx, (hh + TILE - 1) / TILE)
    }
}

/** Minimal DNG 1.4 writer for CFA (Bayer) 16-bit data: used for the fused DNG and test fixtures. */
object DngWriter {
    fun write(ch: FileChannel, raw: RawImage, description: String = "ProjetoCamera", compression: Int = 8) {
        require(raw.isBayer)
        val w = TiffWriter(ch)
        val rps = 64
        val img = w.image(raw.width, raw.height, 1, 16, compression = compression, rowsPerStrip = rps)
        val bb = ByteBuffer.allocate(raw.width * rps * 2).order(ByteOrder.LITTLE_ENDIAN)
        var y = 0
        while (y < raw.height) {
            val rows = minOf(rps, raw.height - y)
            bb.clear()
            for (i in y * raw.width until (y + rows) * raw.width) bb.putShort(raw.samples[i])
            img.writeStrip(bb.array().copyOf(rows * raw.width * 2))
            y += rows
        }
        img.close()
        val c = raw.color
        val uniformBlack = raw.black.all { it == raw.black[0] }
        fun m(tag: Int, mm: br.com.projetocamera.color.Mat3?) = mm?.let { TagValue.srationals(tag, *it.toList().flatten().toDoubleArray()) }
        val tags = img.baseTags() + listOfNotNull(
            TagValue.longs(TiffTag.NEW_SUBFILE_TYPE, 0),
            TagValue.shorts(TiffTag.PHOTOMETRIC, 32803),
            TagValue.ascii(TiffTag.MAKE, raw.make.ifBlank { "ProjetoCamera" }),
            TagValue.ascii(TiffTag.MODEL, raw.model.ifBlank { "ProjetoCamera" }),
            TagValue.ascii(TiffTag.IMAGE_DESCRIPTION, description),
            TagValue.ascii(TiffTag.SOFTWARE, "ProjetoCamera"),
            TagValue.shorts(TiffTag.ORIENTATION, raw.orientation),
            TagValue.shorts(TiffTag.CFA_REPEAT_PATTERN_DIM, 2, 2),
            TagValue.bytes(TiffTag.CFA_PATTERN, *raw.cfa),
            TagValue.bytes(TiffTag.DNG_VERSION, 1, 4, 0, 0),
            TagValue.ascii(TiffTag.UNIQUE_CAMERA_MODEL, (raw.make + " " + raw.model).trim().ifBlank { "ProjetoCamera" }),
            if (uniformBlack) TagValue.longs(TiffTag.BLACK_LEVEL, raw.black[0].toLong()) else TagValue.rationals(TiffTag.BLACK_LEVEL, *raw.black),
            if (uniformBlack) null else TagValue.shorts(TiffTag.BLACK_LEVEL_REPEAT_DIM, 2, 2),
            TagValue.longs(TiffTag.WHITE_LEVEL, raw.white.toLong()),
            m(TiffTag.COLOR_MATRIX_1, c.colorMatrix1), m(TiffTag.COLOR_MATRIX_2, c.colorMatrix2),
            m(TiffTag.FORWARD_MATRIX_1, c.forwardMatrix1), m(TiffTag.FORWARD_MATRIX_2, c.forwardMatrix2),
            TagValue.shorts(TiffTag.CALIBRATION_ILLUMINANT_1, c.illuminant1),
            if (c.colorMatrix2 != null && c.illuminant2 != 0) TagValue.shorts(TiffTag.CALIBRATION_ILLUMINANT_2, c.illuminant2) else null,
            c.asShotNeutral?.let { TagValue.rationals(TiffTag.AS_SHOT_NEUTRAL, *it) },
            TagValue.srationals(TiffTag.BASELINE_EXPOSURE, c.baselineExposure),
            raw.noise?.let { TagValue.doubles(TiffTag.NOISE_PROFILE, *it) },
        )
        w.finish(tags)
    }
}
