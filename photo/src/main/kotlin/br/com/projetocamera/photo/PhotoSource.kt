package br.com.projetocamera.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.image.DisplayInput
import br.com.projetocamera.image.GainmapData
import br.com.projetocamera.image.SdrToLog
import br.com.projetocamera.image.fromArgbHdr
import br.com.projetocamera.image.DngReader
import br.com.projetocamera.image.DirectApplier
import br.com.projetocamera.image.DngUnsupported
import br.com.projetocamera.image.LookApplier
import br.com.projetocamera.image.PhotoRenderer
import br.com.projetocamera.image.RawDeveloper
import br.com.projetocamera.image.RawImage
import br.com.projetocamera.image.SceneStrip
import br.com.projetocamera.image.TiffReader
import br.com.projetocamera.image.TiffTag
import br.com.projetocamera.ui.Incoming
import kotlinx.serialization.Serializable
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.math.ceil
import kotlin.math.sqrt

/** How the developer reads the input signal. */
@Serializable
enum class InputKind { DNG, LOG_TIFF, DISPLAY, ULTRA_HDR, TIFF_RGB }

/** "Modo" (v3 N3): Log + LUT (look and every LUT over Samsung Log) or Direto (no Log, only Rec.709 LUTs). */
@Serializable
enum class PhotoMode { LOG_LUT, DIRECT }

@Serializable
enum class CropAspect(val w: Int, val h: Int) { ORIGINAL(0, 0), QUADRADO(1, 1), RETRATO_4_5(4, 5), FOTO_3_2(3, 2), WIDE_16_9(16, 9) }

/** Everything the user set in "Revelar" (also restored by "Revelar de novo"). */
@Serializable
data class DevelopSettings(
    val ev: Double = 0.0,
    /** null = as shot (DNG) */
    val kelvin: Double? = null,
    val tint: Double = 0.0,
    val picked: List<Double>? = null,
    val lookId: String = "01_CORINGA_iPhone_Vivo_70pct",
    val intensity: Double = 0.7,
    val adjust: LookAdjust = LookAdjust(),
    val gamma: Double = 2.2,
    val stack: List<StackEntry> = emptyList(),
    val sharpen: Double = 0.2,
    val noise: Double = 0.2,
    /** extra rotation in 90° steps (clockwise) */
    val rotation: Int = 0,
    val crop: CropAspect = CropAspect.ORIGINAL,
    val outJpegP3: Boolean = true,
    val outUltraHdr: Boolean = false,
    val outTiffLog: Boolean = true,
    val outJpegLog: Boolean = false,
    val outTiffLook: Boolean = false,
    val tiffSpace: br.com.projetocamera.image.OutputSpace = br.com.projetocamera.image.OutputSpace.DISPLAY_P3,
    val outDngCopy: Boolean = true,
    val mode: PhotoMode = PhotoMode.LOG_LUT,
    /** "Recuperar realces" strength 0..1; null = automatic (0.5 for JPEG/HEIC SDR, 0 otherwise) */
    val recover: Double? = null,
    /** horizontal mirror of the displayed picture, after the rotation */
    val flip: Boolean = false,
    /** size, quality, watermark and metadata of the exported JPEGs (P2.6) */
    val export: ExportOptions = ExportOptions(),
)

/** How the JPEG / Ultra HDR outputs are finished (v4 P2.6, D23). TIFFs always keep the full size. */
@Serializable
data class ExportOptions(
    /** longest side in pixels; null = original (up to the 64 MP JPEG limit) */
    val longSide: Int? = null,
    /** exact size (e.g. 1080 × 1350 for social networks): centred crop to this aspect, then resize */
    val exactW: Int? = null,
    val exactH: Int? = null,
    val jpegQuality: Int = 95,
    /** optional text drawn in the bottom-right corner; empty = none */
    val watermark: String = "",
    /** the DNG copy loses its GPS block; the app itself never writes location */
    val stripLocation: Boolean = true,
)

/** An opened input. Scene-linear BT.2020 strips come from [scene]. */
sealed class LoadedPhoto(val uri: Uri, val name: String, val width: Int, val height: Int, val orientation: Int) {
    abstract val kind: InputKind
    val warnings = ArrayList<String>()
    /** scene light really came from the file (DNG, Ultra HDR, our Foto Log); false = pseudo-Log from SDR */
    open val realLog: Boolean get() = true
    /** "Direto" only makes sense for display-referred SDR pictures */
    open val directAllowed: Boolean get() = false
    /** default of "Recuperar realces" (JPEG/HEIC SDR only) */
    open val autoRecover: Double get() = 0.0

    fun recover(s: DevelopSettings): Double = if (!realLog && s.mode == PhotoMode.LOG_LUT) (s.recover ?: autoRecover) else 0.0
    fun direct(s: DevelopSettings): Boolean = directAllowed && s.mode == PhotoMode.DIRECT

    class Raw(uri: Uri, name: String, val raw: RawImage) : LoadedPhoto(uri, name, raw.width, raw.height, raw.orientation) { override val kind = InputKind.DNG }
    /** Our Foto Log TIFF: read band by band from the file in [PhotoSource.scene] (never whole, P1.5). */
    class LogTiff(uri: Uri, name: String, w: Int, h: Int, o: Int) : LoadedPhoto(uri, name, w, h, o) { override val kind = InputKind.LOG_TIFF }
    class Display(uri: Uri, name: String, w: Int, h: Int, val p3: Boolean, o: Int, val systemRaw: Boolean = false,
                  val gainmap: GainmapData? = null, private val jpegLike: Boolean = false) : LoadedPhoto(uri, name, w, h, o) {
        override val kind = if (gainmap != null) InputKind.ULTRA_HDR else InputKind.DISPLAY
        override val realLog get() = gainmap != null
        override val directAllowed get() = gainmap == null && !systemRaw
        override val autoRecover get() = if (jpegLike && gainmap == null && !systemRaw) 0.5 else 0.0
    }
    /** RGB TIFF 8/16 bits (sRGB encoded), not our Foto Log */
    class TiffRgb(uri: Uri, name: String, w: Int, h: Int, val spp: Int, val bits: Int, o: Int) : LoadedPhoto(uri, name, w, h, o) {
        override val kind = InputKind.TIFF_RGB
        override val realLog get() = false
        override val directAllowed get() = true
    }
}

object PhotoSource {
    fun channel(ctx: Context, uri: Uri): Pair<FileChannel, () -> Unit> {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: error("sem descritor")
        val fis = FileInputStream(pfd.fileDescriptor)
        return fis.channel to { runCatching { fis.close() }; runCatching { pfd.close() } }
    }

    /**
     * Opens DNG with our reader (falls back to the system decoder, 8 bits, with a warning), our
     * Log TIFF, or a JPEG/HEIC/PNG (decoded later in strips).
     */
    fun open(ctx: Context, uri: Uri, fallbackWarning: String): LoadedPhoto {
        val name = Incoming.displayName(ctx.contentResolver, uri) ?: uri.lastPathSegment ?: "foto"
        val lower = name.lowercase()
        val mime = ctx.contentResolver.getType(uri) ?: ""
        if (lower.endsWith(".dng") || mime.contains("dng")) {
            try {
                val (ch, close) = channel(ctx, uri)
                try { return DngReader.read(ch).let { r -> LoadedPhoto.Raw(uri, name, r.raw).also { it.warnings += r.warnings } } } finally { close() }
            } catch (e: DngUnsupported) {
                return display(ctx, uri, name, systemRaw = true).also { it.warnings += "$fallbackWarning (${e.message})" }
            } catch (e: Exception) {
                return display(ctx, uri, name, systemRaw = true).also { it.warnings += "$fallbackWarning (${e.message})" }
            }
        }
        if (lower.endsWith(".tif") || lower.endsWith(".tiff")) {
            val (ch, close) = channel(ctx, uri)
            try {
                val t = TiffReader(ch)
                val ifd = t.ifds.first()
                val desc = ifd[TiffTag.IMAGE_DESCRIPTION]?.string() ?: ""
                if (ifd.samplesPerPixel == 3 && ifd.bitsPerSample == 16 && desc.contains("Foto Log")) {
                    return LoadedPhoto.LogTiff(uri, name, ifd.width, ifd.height, ifd.int(TiffTag.ORIENTATION, 1))
                }
                val photometric = ifd.int(TiffTag.PHOTOMETRIC, 2)
                if (ifd.samplesPerPixel >= 3 && photometric == 2 && ifd.int(TiffTag.PLANAR_CONFIG, 1) == 1 && ifd.int(TiffTag.SAMPLE_FORMAT, 1) == 1 && (ifd.bitsPerSample == 8 || ifd.bitsPerSample == 16)) {
                    return LoadedPhoto.TiffRgb(uri, name, ifd.width, ifd.height, ifd.samplesPerPixel, ifd.bitsPerSample, ifd.int(TiffTag.ORIENTATION, 1))
                }
            } finally { close() }
        }
        return display(ctx, uri, name)
    }

    private fun display(ctx: Context, uri: Uri, name: String, systemRaw: Boolean = false): LoadedPhoto.Display {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var w = o.outWidth; var h = o.outHeight
        var p3 = o.outColorSpace?.let { it == ColorSpace.get(ColorSpace.Named.DISPLAY_P3) } ?: false
        if (w <= 0 || h <= 0) {
            // HEIF/DNG via ImageDecoder
            val src = ImageDecoder.createSource(ctx.contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { d, info, _ -> w = info.size.width; h = info.size.height; p3 = info.colorSpace == ColorSpace.get(ColorSpace.Named.DISPLAY_P3); d.setTargetSize(1, 1) }
        }
        val orient = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } ?: 1
        }.getOrDefault(1)
        val mime = (o.outMimeType ?: ctx.contentResolver.getType(uri) ?: "").lowercase()
        val jpegLike = mime.contains("jpeg") || mime.contains("jpg") || mime.contains("heic") || mime.contains("heif")
        val gm = if (systemRaw) null else runCatching { readGainmap(ctx, uri, w, h) }.getOrNull()
        return LoadedPhoto.Display(uri, name, w, h, p3, orient, systemRaw, gm, jpegLike)
    }

    /**
     * Ultra HDR: decodes the picture once at a small size just to take its gain map (the map
     * covers the whole frame, so a reduced copy keeps its shape) and copies it to floats.
     */
    private fun readGainmap(ctx: Context, uri: Uri, w: Int, h: Int): GainmapData? {
        val sample = maxOf(1, maxOf(w, h) / 2048)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        try {
            if (!bmp.hasGainmap()) return null
            val g = bmp.gainmap ?: return null
            val c = g.gainmapContents
            val gw = c.width; val gh = c.height
            val alpha = c.config == Bitmap.Config.ALPHA_8
            val ch = if (alpha) 1 else 3
            val values = FloatArray(gw * gh * ch)
            if (alpha) {
                val buf = java.nio.ByteBuffer.allocate(c.rowBytes * gh); c.copyPixelsToBuffer(buf)
                val a = buf.array()
                for (y in 0 until gh) for (x in 0 until gw) values[y * gw + x] = (a[y * c.rowBytes + x].toInt() and 0xff) / 255f
            } else {
                val px = IntArray(gw * gh); c.getPixels(px, 0, gw, 0, 0, gw, gh)
                for (i in px.indices) { values[i * 3] = ((px[i] shr 16) and 0xff) / 255f; values[i * 3 + 1] = ((px[i] shr 8) and 0xff) / 255f; values[i * 3 + 2] = (px[i] and 0xff) / 255f }
            }
            return GainmapData(gw, gh, ch, values, g.ratioMin, g.ratioMax, g.gamma, g.epsilonSdr, g.epsilonHdr)
        } finally { bmp.recycle() }
    }

    /** Smallest binning factor that keeps the preview under [maxSide] pixels. */
    fun previewScale(p: LoadedPhoto, maxSide: Int): Int = maxOf(1, ceil(maxOf(p.width, p.height).toDouble() / maxSide).toInt())

    /**
     * Scene-linear strips of the whole (cropped) image at 1:[scale].
     * Display inputs are decoded with BitmapRegionDecoder in bands, never as one huge bitmap.
     */
    fun scene(ctx: Context, p: LoadedPhoto, s: DevelopSettings, scale: Int, sink: (SceneStrip) -> Unit) {
        when (p) {
            is LoadedPhoto.Raw -> RawDeveloper(p.raw, devParams(p, s)).develop(scale, sink = sink)
            is LoadedPhoto.LogTiff -> tiffBands(ctx, p, scale, 3) { sub, w, rows, y -> sink(DisplayInput.fromLog16(sub, w, rows, y, s.ev)) }
            is LoadedPhoto.TiffRgb -> {
                val rec = p.recover(s)
                tiffBands(ctx, p, scale, p.spp) { sub, w, rows, y -> sink(SdrToLog.fromTiffRgb(sub, 3, p.bits, w, rows, y, s.ev, rec)) }
            }
            is LoadedPhoto.Display -> {
                val rec = p.recover(s)
                val gm = p.gainmap
                fun strip(px: IntArray, bw: Int, bh: Int, y0: Int, imgW: Int, imgH: Int): SceneStrip =
                    if (gm != null) fromArgbHdr(px, bw, bh, y0, imgW, imgH, p.p3, s.ev, gm) else SdrToLog.fromArgb(px, bw, bh, y0, p.p3, s.ev, rec)
                val space = ColorSpace.get(if (p.p3) ColorSpace.Named.DISPLAY_P3 else ColorSpace.Named.SRGB)
                val input = ctx.contentResolver.openInputStream(p.uri) ?: error("sem arquivo")
                val dec = input.use { runCatching { BitmapRegionDecoder.newInstance(it) }.getOrNull() }
                if (dec == null) {
                    // formats without region decoding: one decode at the target scale
                    val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, p.uri)) { d, _, _ ->
                        d.setTargetSampleSize(scale); d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetColorSpace(space)
                    }.copy(Bitmap.Config.ARGB_8888, false)
                    val px = IntArray(bmp.width * bmp.height); bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    sink(strip(px, bmp.width, bmp.height, 0, bmp.width, bmp.height))
                    return
                }
                try {
                    val w = p.width / scale; val h = p.height / scale
                    val band = maxOf(64, 512 / scale) * scale
                    var y = 0
                    // the platform applies the file's ICC profile into the colour space we read (sRGB or Display P3)
                    val opts = BitmapFactory.Options().apply { inSampleSize = scale; inPreferredConfig = Bitmap.Config.ARGB_8888; inPreferredColorSpace = space }
                    while (y < p.height) {
                        val rows = minOf(band, p.height - y)
                        val b = dec.decodeRegion(Rect(0, y, p.width, y + rows), opts)
                        val bw = minOf(b.width, w); val bh = b.height
                        val px = IntArray(bw * bh); b.getPixels(px, 0, bw, 0, 0, bw, bh)
                        b.recycle()
                        sink(strip(px, bw, bh, y / scale, w, h))
                        y += rows
                    }
                    if (h <= 0) Unit
                } finally { dec.recycle() }
            }
        }
    }

    /**
     * Zoom detail (v4 P2.1): only [region] (file pixels; raw sensor coordinates for DNG) at 1:[scale],
     * as one strip. null when the format has no region access (the proxy stays on screen).
     */
    fun sceneRegion(ctx: Context, p: LoadedPhoto, s: DevelopSettings, region: br.com.projetocamera.image.CropRect, scale: Int): SceneStrip? {
        val w = region.width / scale; val h = region.height / scale
        if (w < 2 || h < 2) return null
        return when (p) {
            is LoadedPhoto.Raw -> {
                val parts = ArrayList<SceneStrip>()
                RawDeveloper(p.raw, devParams(p, s).copy(crop = region)).develop(scale) { parts += it }
                mergeStrips(parts)
            }
            is LoadedPhoto.Display -> {
                val space = ColorSpace.get(if (p.p3) ColorSpace.Named.DISPLAY_P3 else ColorSpace.Named.SRGB)
                val dec = ctx.contentResolver.openInputStream(p.uri)?.use { runCatching { BitmapRegionDecoder.newInstance(it) }.getOrNull() } ?: return null
                try {
                    val opts = BitmapFactory.Options().apply { inSampleSize = scale; inPreferredConfig = Bitmap.Config.ARGB_8888; inPreferredColorSpace = space }
                    val b = dec.decodeRegion(Rect(region.x, region.y, region.x + region.width, region.y + region.height), opts)
                    val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                    val gm = p.gainmap
                    val st = if (gm != null) fromArgbHdr(px, b.width, b.height, region.y / scale, p.width / scale, p.height / scale, p.p3, s.ev, gm, region.x / scale)
                    else SdrToLog.fromArgb(px, b.width, b.height, 0, p.p3, s.ev, p.recover(s))
                    b.recycle()
                    SceneStrip(0, st.rows, st.width, st.rgb)
                } finally { dec.recycle() }
            }
            is LoadedPhoto.TiffRgb, is LoadedPhoto.LogTiff -> {
                val spp = (p as? LoadedPhoto.TiffRgb)?.spp ?: 3
                val (ch, close) = channel(ctx, p.uri)
                try {
                    val t = TiffReader(ch); val ifd = t.ifds.first()
                    val src = t.readRows(ifd, region.y, region.height)
                    val sub = ShortArray(w * h * 3)
                    for (r in 0 until h) for (x in 0 until w) for (c in 0..2) sub[(r * w + x) * 3 + c] = src[((r * scale) * p.width + region.x + x * scale) * spp + c]
                    if (p is LoadedPhoto.TiffRgb) SdrToLog.fromTiffRgb(sub, 3, p.bits, w, h, 0, s.ev, p.recover(s)) else DisplayInput.fromLog16(sub, w, h, 0, s.ev)
                } finally { close() }
            }
        }
    }

    fun mergeStrips(parts: List<SceneStrip>): SceneStrip {
        val w = parts.maxOf { it.width }
        val h = parts.sumOf { it.rows }
        val out = FloatArray(w * h * 3)
        var y = 0
        for (p in parts) {
            for (r in 0 until p.rows) System.arraycopy(p.rgb, r * p.width * 3, out, (y + r) * w * 3, minOf(p.width, w) * 3)
            y += p.rows
        }
        return SceneStrip(0, h, w, out)
    }

    /**
     * Reads a TIFF in bands of 128 output rows at 1:[scale] straight from the file (only the strips
     * that cross each band), handing RGB samples (3 per pixel) to [band]. Memory stays bounded for 100+ MP.
     */
    private fun tiffBands(ctx: Context, p: LoadedPhoto, scale: Int, spp: Int, band: (ShortArray, Int, Int, Int) -> Unit) {
        val (ch, close) = channel(ctx, p.uri)
        try {
            val t = TiffReader(ch)
            val ifd = t.ifds.first()
            val w = p.width / scale; val h = p.height / scale
            var y = 0
            while (y < h) {
                val rows = minOf(128, h - y)
                val src = t.readRows(ifd, y * scale, rows * scale)
                val sub = ShortArray(w * rows * 3)
                for (r in 0 until rows) {
                    val sr = r * scale
                    for (x in 0 until w) for (c in 0..2) sub[(r * w + x) * 3 + c] = src[(sr * p.width + x * scale) * spp + c]
                }
                band(sub, w, rows, y)
                y += rows
            }
        } finally { close() }
    }

    fun devParams(p: LoadedPhoto.Raw, s: DevelopSettings) = br.com.projetocamera.image.DevelopParams(
        ev = s.ev, kelvin = s.kelvin, tint = s.tint, pickedNeutral = s.picked?.toDoubleArray(),
        sharpen = s.sharpen, noise = s.noise, crop = rawCrop(p.raw, s),
    )

    /** Centered crop for [CropAspect] in raw coordinates (the aspect is meant for the displayed orientation). */
    fun rawCrop(raw: RawImage, s: DevelopSettings): br.com.projetocamera.image.CropRect? {
        if (s.crop == CropAspect.ORIGINAL) return null
        val rotated = (orientationDegrees(raw.orientation) + s.rotation * 90) % 180 != 0
        val aw = if (rotated) s.crop.h else s.crop.w; val ah = if (rotated) s.crop.w else s.crop.h
        var w = raw.width; var h = raw.width * ah / aw
        if (h > raw.height) { h = raw.height; w = raw.height * aw / ah }
        return br.com.projetocamera.image.CropRect((raw.width - w) / 2, (raw.height - h) / 2, w, h)
    }

    fun orientationDegrees(o: Int) = when (o) { 6 -> 90; 3 -> 180; 8 -> 270; else -> 0 }

    /**
     * What turns scene strips into the picture: the look over Samsung Log, or "Direto" (only
     * Rec.709 LUTs over the original encoding) when the mode and the input allow it.
     */
    fun renderer(p: LoadedPhoto, s: DevelopSettings, lutSize: Int): PhotoRenderer {
        val steps = br.com.projetocamera.ui.luts.LutRepo.steps(s.stack)
        if (p.direct(s)) return DirectApplier(steps).renderer()
        val (look, base) = br.com.projetocamera.color.LutStack.build(br.com.projetocamera.color.LookCatalog.byId(s.lookId), lutSize, s.gamma, s.adjust, steps)
        return LookApplier(look, base, s.intensity, s.gamma).renderer()
    }

    /** Matrix for the displayed picture: rotation (clockwise) then optional mirror. */
    fun displayMatrix(rotation: Int, flip: Boolean) = android.graphics.Matrix().apply { postRotate(rotation.toFloat()); if (flip) postScale(-1f, 1f) }
    fun orientationCode(deg: Int) = when (((deg % 360) + 360) % 360) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }

    /** Max megapixels for JPEG / Ultra HDR outputs (N4: 64 MP; above that the JPEG is reduced). */
    const val JPEG_MAX_MP = 64.0

    fun jpegScale(w: Int, h: Int): Int = maxOf(1, ceil(sqrt(w.toDouble() * h / (JPEG_MAX_MP * 1e6))).toInt())
}
