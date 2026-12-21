package br.com.projetocamera.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Gainmap
import android.graphics.Paint
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * Last step of the JPEG / Ultra HDR outputs (v4 P2.6): exact size (centred crop + resize), longest
 * side, optional text watermark. The gain map of an Ultra HDR follows the same crop and scale.
 */
object JpegFinish {
    /** Crop rectangle in source pixels. */
    data class Box(val left: Int, val top: Int, val width: Int, val height: Int)

    /** Target size for [w]×[h] under [o]: null = unchanged. Pure, tested on the JVM. */
    fun target(w: Int, h: Int, o: ExportOptions): Pair<Box, Pair<Int, Int>>? {
        val ew = o.exactW; val eh = o.exactH
        if (ew != null && eh != null && ew > 0 && eh > 0) {
            // centred crop to the target aspect, then resize to exactly ew × eh
            var cw = w; var ch = (w.toLong() * eh / ew).toInt()
            if (ch > h) { ch = h; cw = (h.toLong() * ew / eh).toInt() }
            return Box((w - cw) / 2, (h - ch) / 2, cw, ch) to (ew to eh)
        }
        val ls = o.longSide ?: return null
        val m = maxOf(w, h)
        if (ls <= 0 || m <= ls) return null
        val k = ls.toDouble() / m
        return Box(0, 0, w, h) to ((w * k).roundToInt().coerceAtLeast(1) to (h * k).roundToInt().coerceAtLeast(1))
    }

    fun apply(src: Bitmap, o: ExportOptions): Bitmap {
        var out = src
        target(src.width, src.height, o)?.let { (crop, size) ->
            val cropped = Bitmap.createBitmap(src, crop.left, crop.top, crop.width, crop.height)
            val scaled = Bitmap.createScaledBitmap(cropped, size.first, size.second, true)
            if (cropped !== src && cropped !== scaled) cropped.recycle()
            src.gainmap?.let { g ->
                val c = g.gainmapContents
                val fx = c.width.toFloat() / src.width; val fy = c.height.toFloat() / src.height
                val gc = Bitmap.createBitmap(c, (crop.left * fx).toInt(), (crop.top * fy).toInt(),
                    (crop.width * fx).toInt().coerceIn(1, c.width), (crop.height * fy).toInt().coerceIn(1, c.height))
                val gs = Bitmap.createScaledBitmap(gc, maxOf(1, (size.first * fx).roundToInt()), maxOf(1, (size.second * fy).roundToInt()), true)
                scaled.gainmap = Gainmap(gs).also { n ->
                    val r = g.ratioMin; n.setRatioMin(r[0], r[1], r[2]); val x = g.ratioMax; n.setRatioMax(x[0], x[1], x[2])
                    val ga = g.gamma; n.setGamma(ga[0], ga[1], ga[2]); val e = g.epsilonSdr; n.setEpsilonSdr(e[0], e[1], e[2])
                    val eh = g.epsilonHdr; n.setEpsilonHdr(eh[0], eh[1], eh[2])
                    n.minDisplayRatioForHdrTransition = g.minDisplayRatioForHdrTransition; n.displayRatioForFullHdr = g.displayRatioForFullHdr
                }
            }
            out = scaled
        }
        if (o.watermark.isNotBlank()) {
            if (!out.isMutable) out = out.copy(Bitmap.Config.ARGB_8888, true).also { c -> out.gainmap?.let { c.gainmap = it } }
            val cv = Canvas(out)
            val size = minOf(out.width, out.height) * 0.028f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = 0xE6FFFFFF.toInt(); setShadowLayer(size * 0.15f, 0f, 0f, 0x99000000.toInt()) }
            val tw = p.measureText(o.watermark)
            cv.drawText(o.watermark, out.width - tw - size, out.height - size, p)
        }
        return out
    }
}

/** A named set of outputs + finishing (v4 P2.6). Built-ins have an id; the owner's have a name. */
@Serializable
data class PhotoExportPreset(
    val id: String,
    val nome: String = "",
    val outJpegP3: Boolean = false, val outUltraHdr: Boolean = false, val outTiffLog: Boolean = false, val outJpegLog: Boolean = false,
    val outTiffLook: Boolean = false, val tiffSpace: br.com.projetocamera.image.OutputSpace = br.com.projetocamera.image.OutputSpace.DISPLAY_P3,
    val outDngCopy: Boolean = false, val export: ExportOptions = ExportOptions(),
) {
    fun applyTo(s: DevelopSettings) = s.copy(outJpegP3 = outJpegP3, outUltraHdr = outUltraHdr, outTiffLog = outTiffLog, outJpegLog = outJpegLog,
        outTiffLook = outTiffLook, tiffSpace = tiffSpace, outDngCopy = outDngCopy, export = export)

    fun matches(s: DevelopSettings) = applyTo(s) == s

    companion object {
        fun from(nome: String, s: DevelopSettings) = PhotoExportPreset("meu_" + System.currentTimeMillis(), nome, s.outJpegP3, s.outUltraHdr, s.outTiffLog,
            s.outJpegLog, s.outTiffLook, s.tiffSpace, s.outDngCopy, s.export)

        val BUILT_IN = listOf(
            PhotoExportPreset("mestre", outTiffLog = true, outDngCopy = true),
            PhotoExportPreset("compartilhar", outJpegP3 = true, export = ExportOptions(longSide = 2560)),
            PhotoExportPreset("uhdr", outUltraHdr = true),
            PhotoExportPreset("redes", outJpegP3 = true, export = ExportOptions(exactW = 1080, exactH = 1350, jpegQuality = 92)),
        )

        fun label(id: String): Int? = when (id) {
            "mestre" -> R.string.preset_master; "compartilhar" -> R.string.preset_share; "uhdr" -> R.string.preset_uhdr; "redes" -> R.string.preset_social
            else -> null
        }
    }
}
