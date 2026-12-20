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
import br.com.projetocamera.image.DngReader
import br.com.projetocamera.image.DngUnsupported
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
enum class InputKind { DNG, LOG_TIFF, DISPLAY }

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
)

/** An opened input. Scene-linear BT.2020 strips come from [scene]. */
sealed class LoadedPhoto(val uri: Uri, val name: String, val width: Int, val height: Int, val orientation: Int) {
    abstract val kind: InputKind
    val warnings = ArrayList<String>()

    class Raw(uri: Uri, name: String, val raw: RawImage) : LoadedPhoto(uri, name, raw.width, raw.height, raw.orientation) { override val kind = InputKind.DNG }
    class LogTiff(uri: Uri, name: String, w: Int, h: Int, val samples: ShortArray, o: Int) : LoadedPhoto(uri, name, w, h, o) { override val kind = InputKind.LOG_TIFF }
    class Display(uri: Uri, name: String, w: Int, h: Int, val p3: Boolean, o: Int, val systemRaw: Boolean = false) : LoadedPhoto(uri, name, w, h, o) { override val kind = InputKind.DISPLAY }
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
                    return LoadedPhoto.LogTiff(uri, name, ifd.width, ifd.height, t.readSamples(ifd), ifd.int(TiffTag.ORIENTATION, 1))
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
        return LoadedPhoto.Display(uri, name, w, h, p3, orient, systemRaw)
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
            is LoadedPhoto.LogTiff -> {
                val w = p.width / scale; val h = p.height / scale
                val band = 128
                var y = 0
                while (y < h) {
                    val rows = minOf(band, h - y)
                    val sub = ShortArray(w * rows * 3)
                    for (r in 0 until rows) for (x in 0 until w) for (c in 0..2) sub[(r * w + x) * 3 + c] = p.samples[(((y + r) * scale) * p.width + x * scale) * 3 + c]
                    sink(DisplayInput.fromLog16(sub, w, rows, y, s.ev))
                    y += rows
                }
            }
            is LoadedPhoto.Display -> {
                val input = ctx.contentResolver.openInputStream(p.uri) ?: error("sem arquivo")
                val dec = input.use { runCatching { BitmapRegionDecoder.newInstance(it) }.getOrNull() }
                if (dec == null) {
                    // formats without region decoding: one decode at the target scale
                    val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, p.uri)) { d, _, _ ->
                        d.setTargetSampleSize(scale); d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }.copy(Bitmap.Config.ARGB_8888, false)
                    val px = IntArray(bmp.width * bmp.height); bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    sink(DisplayInput.fromArgb(px, bmp.width, bmp.height, 0, p.p3, s.ev))
                    return
                }
                try {
                    val w = p.width / scale; val h = p.height / scale
                    val band = maxOf(64, 512 / scale) * scale
                    var y = 0
                    val opts = BitmapFactory.Options().apply { inSampleSize = scale; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                    while (y < p.height) {
                        val rows = minOf(band, p.height - y)
                        val b = dec.decodeRegion(Rect(0, y, p.width, y + rows), opts)
                        val bw = minOf(b.width, w); val bh = b.height
                        val px = IntArray(bw * bh); b.getPixels(px, 0, bw, 0, 0, bw, bh)
                        b.recycle()
                        sink(DisplayInput.fromArgb(px, bw, bh, y / scale, p.p3, s.ev))
                        y += rows
                    }
                    if (h <= 0) Unit
                } finally { dec.recycle() }
            }
        }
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
    fun orientationCode(deg: Int) = when (((deg % 360) + 360) % 360) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }

    /** Max megapixels for JPEG / Ultra HDR outputs (N4: 64 MP; above that the JPEG is reduced). */
    const val JPEG_MAX_MP = 64.0

    fun jpegScale(w: Int, h: Int): Int = maxOf(1, ceil(sqrt(w.toDouble() * h / (JPEG_MAX_MP * 1e6))).toInt())
}
