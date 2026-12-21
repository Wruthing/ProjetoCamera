package br.com.projetocamera.image

import br.com.projetocamera.color.Mat3
import java.nio.channels.FileChannel

/** Colour metadata of a DNG (DNG spec 1.6, chapter 6). */
data class DngColor(
    val colorMatrix1: Mat3?,
    val colorMatrix2: Mat3?,
    val forwardMatrix1: Mat3?,
    val forwardMatrix2: Mat3?,
    val illuminant1: Int,
    val illuminant2: Int,
    /** camera neutral (camera RGB of a neutral surface under the shot light) */
    val asShotNeutral: DoubleArray?,
    val asShotWhiteXy: DoubleArray?,
    val baselineExposure: Double,
)

/**
 * Raw data ready to develop. Bayer: [samples] has 1 value per pixel and [cfa] gives the colour
 * (0 R, 1 G, 2 B) of the 2×2 pattern starting at (0,0) of the cropped area. LinearRaw: 3 per pixel.
 * Values are already linearized (LinearizationTable) but not black/white scaled: use [norm].
 */
class RawImage(
    val width: Int,
    val height: Int,
    val samples: ShortArray,
    val channels: Int,
    val cfa: IntArray,
    /** black level per 2×2 position (Bayer) or per channel (linear) */
    val black: DoubleArray,
    val white: Double,
    val color: DngColor,
    val orientation: Int = 1,
    /** NoiseProfile S·x + O per channel, normalized units (DNG 51041), if present */
    val noise: DoubleArray? = null,
    val make: String = "",
    val model: String = "",
    val iso: Int = 0,
    val exposureNs: Long = 0,
) {
    val isBayer get() = channels == 1

    /** Normalized value (0 = black, 1 = white) of sample index [i] at pixel (x,y). */
    fun norm(x: Int, y: Int, c: Int = 0): Float {
        val v = samples[(y * width + x) * channels + c].toInt() and 0xffff
        val b = if (channels == 1) black[((y and 1) shl 1) or (x and 1)] else black[c]
        return ((v - b) / (white - b)).toFloat()
    }

    /** Colour of the CFA site (x,y): 0 R, 1 G, 2 B. */
    fun cfaAt(x: Int, y: Int): Int = cfa[((y and 1) shl 1) or (x and 1)]
}

class DngUnsupported(msg: String) : Exception(msg)

/**
 * Own DNG reader (TIFF/EP structure, IFDs and SubIFDs). Supports CFA 2×2 Bayer and LinearRaw,
 * uncompressed / Deflate / Lossless JPEG, strips and tiles, BlackLevel (+repeat dim and deltas),
 * WhiteLevel, LinearizationTable, ActiveArea, DefaultCrop, colour matrices, illuminants,
 * AsShotNeutral/WhiteXY, BaselineExposure and NoiseProfile. Opcode lists are ignored (reported
 * in [DngReader.Result.warnings]). Anything else throws [DngUnsupported], so the app can fall
 * back to the system decoder.
 */
object DngReader {
    class Result(val raw: RawImage, val warnings: List<String>)

    fun read(ch: FileChannel): Result = guarded("DNG") { readUnguarded(ch) }

    private fun readUnguarded(ch: FileChannel): Result {
        val t = TiffReader(ch)
        val all = t.allIfds()
        val ifd0 = t.ifds.firstOrNull() ?: throw DngUnsupported("sem IFD")
        if (ifd0[TiffTag.DNG_VERSION] == null && all.none { it[TiffTag.DNG_VERSION] != null }) throw DngUnsupported("não é DNG")
        val rawIfd = all.filter { it.isPrimary && (it.photometric == 32803 || it.photometric == 34892) }.maxByOrNull { it.width.toLong() * it.height }
            ?: throw DngUnsupported("sem imagem RAW principal")
        val warnings = ArrayList<String>()
        if (rawIfd[TiffTag.OPCODE_LIST_1] != null || rawIfd[TiffTag.OPCODE_LIST_2] != null || rawIfd[TiffTag.OPCODE_LIST_3] != null) {
            warnings += "OpcodeList ignorada (correções de lente/ganho do fabricante não aplicadas)"
        }
        val spp = rawIfd.samplesPerPixel
        val linear = rawIfd.photometric == 34892
        if (!linear) {
            val dim = rawIfd[TiffTag.CFA_REPEAT_PATTERN_DIM]?.ints() ?: intArrayOf(2, 2)
            if (dim[0] != 2 || dim[1] != 2 || spp != 1) throw DngUnsupported("padrão CFA ${dim.joinToString("x")} não suportado")
        } else if (spp != 3) throw DngUnsupported("LinearRaw com $spp canais")
        if (rawIfd.compression !in setOf(1, 7, 8, 32946)) throw DngUnsupported("compressão ${rawIfd.compression}")

        val full = t.readSamples(rawIfd)
        val fw = rawIfd.width; val fh = rawIfd.height
        // linearization table
        rawIfd[TiffTag.LINEARIZATION_TABLE]?.ints()?.let { lut ->
            if (lut.isNotEmpty()) for (i in full.indices) {
                val v = (full[i].toInt() and 0xffff).coerceAtMost(lut.size - 1)
                full[i] = lut[v].toShort()
            }
        }
        // active area (top, left, bottom, right) then default crop
        val aa = rawIfd[TiffTag.ACTIVE_AREA]?.ints() ?: intArrayOf(0, 0, fh, fw)
        var top = aa[0]; var left = aa[1]
        var cw = aa[3] - aa[1]; var chh = aa[2] - aa[0]
        rawIfd[TiffTag.DEFAULT_CROP_ORIGIN]?.doubles()?.let { o ->
            val sz = rawIfd[TiffTag.DEFAULT_CROP_SIZE]?.doubles()
            if (sz != null) {
                // keep the CFA phase: crop origin rounded down to even numbers for Bayer data
                var ox = o[0].toInt(); var oy = o[1].toInt()
                if (!linear) { ox = ox and 1.inv(); oy = oy and 1.inv() }
                left += ox; top += oy
                cw = minOf(sz[0].toInt() + (o[0].toInt() - ox), cw - ox); chh = minOf(sz[1].toInt() + (o[1].toInt() - oy), chh - oy)
            }
        }
        if (!linear) { cw = cw and 1.inv(); chh = chh and 1.inv() }
        val data = if (top == 0 && left == 0 && cw == fw && chh == fh) full else ShortArray(cw * chh * spp).also { d ->
            for (y in 0 until chh) System.arraycopy(full, ((y + top) * fw + left) * spp, d, y * cw * spp, cw * spp)
        }

        // CFA colours of the cropped origin
        val cfa = if (linear) intArrayOf(0, 1, 2, 1) else {
            val pat = rawIfd[TiffTag.CFA_PATTERN]?.ints() ?: intArrayOf(0, 1, 1, 2)
            IntArray(4) { k -> val y = (k shr 1) + top; val x = (k and 1) + left; pat[((y and 1) shl 1) or (x and 1)] }
        }
        // black level: repeat dim + deltas averaged per 2x2 site
        val white = rawIfd[TiffTag.WHITE_LEVEL]?.doubles()?.firstOrNull() ?: ((1 shl rawIfd.bitsPerSample) - 1).toDouble()
        val bl = rawIfd[TiffTag.BLACK_LEVEL]?.doubles() ?: doubleArrayOf(0.0)
        val rep = rawIfd[TiffTag.BLACK_LEVEL_REPEAT_DIM]?.ints() ?: intArrayOf(1, 1)
        val dh = rawIfd[TiffTag.BLACK_LEVEL_DELTA_H]?.doubles()?.average()?.takeIf { !it.isNaN() } ?: 0.0
        val dv = rawIfd[TiffTag.BLACK_LEVEL_DELTA_V]?.doubles()?.average()?.takeIf { !it.isNaN() } ?: 0.0
        val black = if (linear) DoubleArray(3) { c -> (if (bl.size >= 3 && rep[0] * rep[1] == 1) bl[c] else bl[0]) + dh + dv } else DoubleArray(4) { k ->
            val y = (k shr 1) + top; val x = (k and 1) + left
            val idx = if (rep[0] >= 2 && rep[1] >= 2 && bl.size >= 4) ((y % rep[0]) * rep[1] + (x % rep[1])) else 0
            bl.getOrElse(idx) { bl[0] } + dh + dv
        }
        fun mat(tag: Int): Mat3? = (rawIfd[tag] ?: ifd0[tag])?.doubles()?.takeIf { it.size >= 9 }?.let {
            Mat3(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8])
        }
        fun tagD(tag: Int) = (rawIfd[tag] ?: ifd0[tag])
        val color = DngColor(
            colorMatrix1 = mat(TiffTag.COLOR_MATRIX_1), colorMatrix2 = mat(TiffTag.COLOR_MATRIX_2),
            forwardMatrix1 = mat(TiffTag.FORWARD_MATRIX_1), forwardMatrix2 = mat(TiffTag.FORWARD_MATRIX_2),
            illuminant1 = tagD(TiffTag.CALIBRATION_ILLUMINANT_1)?.int() ?: 21,
            illuminant2 = tagD(TiffTag.CALIBRATION_ILLUMINANT_2)?.int() ?: 0,
            asShotNeutral = tagD(TiffTag.AS_SHOT_NEUTRAL)?.doubles()?.takeIf { it.size >= 3 },
            asShotWhiteXy = tagD(TiffTag.AS_SHOT_WHITE_XY)?.doubles()?.takeIf { it.size >= 2 },
            baselineExposure = tagD(TiffTag.BASELINE_EXPOSURE)?.double() ?: 0.0,
        )
        if (color.colorMatrix1 == null) throw DngUnsupported("sem ColorMatrix1")
        val raw = RawImage(
            cw, chh, data, spp, cfa, black, white, color,
            orientation = ifd0.int(TiffTag.ORIENTATION, rawIfd.int(TiffTag.ORIENTATION, 1)),
            noise = tagD(TiffTag.NOISE_PROFILE)?.doubles(),
            make = ifd0[TiffTag.MAKE]?.string() ?: "", model = ifd0[TiffTag.MODEL]?.string() ?: "",
            iso = (rawIfd[TiffTag.ISO] ?: ifd0[TiffTag.ISO])?.int() ?: 0,
            exposureNs = ((rawIfd[TiffTag.EXPOSURE_TIME] ?: ifd0[TiffTag.EXPOSURE_TIME])?.double()?.times(1e9))?.toLong() ?: 0,
        )
        return Result(raw, warnings)
    }
}
