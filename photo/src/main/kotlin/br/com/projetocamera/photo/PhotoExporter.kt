package br.com.projetocamera.photo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.gallery.ItemMeta
import br.com.projetocamera.gallery.ItemType
import br.com.projetocamera.gallery.MediaRegistry
import br.com.projetocamera.image.PhotoRenderer
import br.com.projetocamera.image.orientationCode
import br.com.projetocamera.image.OutputSpace
import br.com.projetocamera.image.PhotoLog
import br.com.projetocamera.image.SceneStrip
import br.com.projetocamera.image.ThumbCollector
import br.com.projetocamera.image.Tiff16Writer
import br.com.projetocamera.ui.ErrorLog
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.ln
import kotlin.math.pow

/** One develop job (from the Revelar screen or from a capture). */
data class DevelopJob(
    val source: Uri,
    val settings: DevelopSettings,
    val groupId: String = UUID.randomUUID().toString(),
    /** the source already lives in Pictures/ProjetoCamera (no DNG copy needed) */
    val sourceIsOurs: Boolean = false,
    val baseName: String? = null,
    val lens: String? = null,
    /** the source type to register in the gallery (when it is ours) */
    val captureExtra: ItemMeta? = null,
)

data class DevelopResult(val outputs: List<Uri>, val warnings: List<String>)

/**
 * Writes every selected output in one or two passes over scene-linear strips (bounded memory):
 * Foto Log TIFF 16 / JPEG 8, revealed JPEG Display P3, Ultra HDR (gain map), TIFF 16 with the look
 * (sRGB / Display P3 / Rec.2020) and a copy of the DNG. All go to Pictures/ProjetoCamera and the
 * Gallery, linked by the group id.
 */
/** Cancel flag shared by the queue and a running export (no Context in a static field, P5.3). */
class PhotoCancel { @Volatile var cancelled = false }

class PhotoExporter(private val ctx: Context, private val token: PhotoCancel = PhotoCancel()) {
    var cancelled: Boolean
        get() = token.cancelled
        set(v) { token.cancelled = v }

    private fun create(name: String, mime: String): Uri {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ProjetoCamera")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        return ctx.contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: error(ctx.getString(R.string.dev_err_create, name))
    }

    private fun publish(uri: Uri) = ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)

    fun run(job: DevelopJob, progress: (Float, String) -> Unit): DevelopResult {
        val t0 = System.nanoTime()
        val s = job.settings
        val warnings = ArrayList<String>()
        val photo = PhotoSource.open(ctx, job.source, ctx.getString(R.string.dev_system_decoder))
        warnings += photo.warnings
        val base = (job.baseName ?: photo.name.substringBeforeLast('.')).replace(Regex("[^A-Za-z0-9_-]"), "_")
        val stamp = System.currentTimeMillis() % 100000
        val created = ArrayList<Pair<Uri, ItemMeta>>()
        val choice = LookCatalog.byId(s.lookId)
        progress(0.02f, ctx.getString(R.string.dev_lut))
        val applier = PhotoSource.renderer(photo, s, LutFactory.EXPORT_SIZE)
        val rotation = (PhotoSource.orientationDegrees(photo.orientation) + s.rotation * 90) % 360
        val orientCode = orientationCode(rotation, s.flip)
        val lookName = if (photo.direct(s)) ctx.getString(R.string.dev_mode_direct) else "${choice.nome} ${(s.intensity * 100).toInt()}%"
        val raw = (photo as? LoadedPhoto.Raw)?.raw
        fun meta(t: ItemType, w: Int, h: Int, bits: Int, withLook: Boolean) = ItemMeta(
            uri = "", tipo = t, grupoId = job.groupId,
            lookId = if (withLook) s.lookId else null, intensidade = if (withLook) s.intensity else null,
            ajustes = if (withLook) s.adjust else null, gama = if (withLook) s.gamma else null, pilha = if (withLook) s.stack else emptyList(),
            origemUri = job.source.toString(), origemNome = photo.name, largura = w, altura = h, bits = bits,
            lente = job.lens, iso = raw?.iso?.takeIf { it > 0 }, velocidadeNs = raw?.exposureNs?.takeIf { it > 0 },
            wbK = s.kelvin?.toInt(), ev = s.ev,
        )

        try {
            // ---------------- pass 1: full resolution (TIFFs; JPEGs too when ≤ 64 MP)
            val full = fullSize(photo, s)
            val jScale = PhotoSource.jpegScale(full.first, full.second)
            if (jScale > 1 && (s.outJpegP3 || s.outUltraHdr || s.outJpegLog)) warnings += ctx.getString(R.string.dev_jpeg_reduced, PhotoSource.JPEG_MAX_MP.toInt())
            val tiffLog = if (s.outTiffLog) TiffOut("${base}_${stamp}_log.tif", full, PhotoLog.DESCRIPTION, orientCode) else null
            val tiffLook = if (s.outTiffLook) TiffOut("${base}_${stamp}_${s.tiffSpace.name.lowercase()}.tif", full,
                "ProjetoCamera: $lookName, ${s.tiffSpace.label}", orientCode) else null
            val jpegs = if (jScale == 1) JpegAcc(full.first, full.second, s, applier) else null
            var done = 0
            PhotoSource.scene(ctx, photo, s, 1) { st0 ->
                if (cancelled) throw DevelopCancelled()
                val st = cropStrip(photo, s, st0) ?: return@scene
                tiffLog?.let { t -> val b = PhotoLog.encode16(st); t.write(st, b) { PhotoLog.encode8(st) } }
                tiffLook?.let { t -> t.write(st, applier.rgb16(st, s.tiffSpace)) { applier.argb(st, OutputSpace.SRGB) } }
                jpegs?.add(st)
                done += st.rows
                progress(0.05f + 0.8f * done / full.second, ctx.getString(R.string.dev_progress, (100f * done / full.second).toInt()))
            }
            tiffLog?.finish()?.let { created += it to meta(ItemType.FOTO_LOG, full.first, full.second, 16, false) }
            tiffLook?.finish()?.let { created += it to meta(ItemType.FOTO_REVELADA, full.first, full.second, 16, true) }

            // ---------------- pass 2: reduced JPEGs for > 64 MP
            val acc = jpegs ?: if (s.outJpegP3 || s.outUltraHdr || s.outJpegLog) {
                val small = JpegAcc(full.first / jScale, full.second / jScale, s, applier)
                PhotoSource.scene(ctx, photo, s, jScale) { st0 -> if (cancelled) throw DevelopCancelled(); cropStrip(photo, s, st0, jScale)?.let(small::add) }
                small
            } else null
            if (acc != null) {
                progress(0.9f, ctx.getString(R.string.dev_jpeg))
                if (s.outJpegP3) created += writeJpeg("${base}_${stamp}.jpg", acc.sdr, null, rotation, s.flip, s.export) to meta(ItemType.FOTO_REVELADA, acc.w, acc.h, 8, true)
                if (s.outUltraHdr) created += writeJpeg("${base}_${stamp}_hdr.jpg", acc.sdr, acc.gainmap(), rotation, s.flip, s.export) to meta(ItemType.FOTO_REVELADA, acc.w, acc.h, 8, true)
                if (s.outJpegLog) created += writeJpeg("${base}_${stamp}_log.jpg", acc.log!!, null, rotation, s.flip, s.export.copy(watermark = "")) to meta(ItemType.FOTO_LOG, acc.w, acc.h, 8, false)
            }
            // ---------------- DNG copy
            if (s.outDngCopy && photo is LoadedPhoto.Raw && !job.sourceIsOurs) {
                val u = create("${base}_${stamp}.dng", "image/x-adobe-dng")
                ctx.contentResolver.openInputStream(job.source)!!.use { i -> ctx.contentResolver.openOutputStream(u)!!.use { o -> i.copyTo(o) } }
                // P2.6: no location in what we save (the app itself never writes GPS)
                if (s.export.stripLocation) runCatching {
                    ctx.contentResolver.openFileDescriptor(u, "rw")!!.use { pfd ->
                        java.io.FileOutputStream(pfd.fileDescriptor).channel.use { ch -> br.com.projetocamera.image.TiffEdit.stripGps(ch) }
                    }
                }.onFailure { ErrorLog.record("photo.gps", it) }
                publish(u)
                created += u to meta(ItemType.DNG, photo.width, photo.height, 16, false)
            }
            MediaRegistry.init(ctx)
            for ((u, m) in created) MediaRegistry.register(u, m)
            job.captureExtra?.let { MediaRegistry.register(job.source, it.copy(grupoId = job.groupId)) }
            progress(1f, ctx.getString(R.string.dev_done))
            br.com.projetocamera.ui.ExportStats.record(ctx, br.com.projetocamera.ui.ExportStat("foto", System.currentTimeMillis(), (System.nanoTime() - t0) / 1e9,
                listOf("${full.first}x${full.second}", "${created.size} arquivos", photo.kind.name, "avisos: ${warnings.size}", "exportação na CPU (D20)")))
            return DevelopResult(created.map { it.first }, warnings)
        } catch (e: Throwable) {
            ErrorLog.record("photo.export", e)
            for ((u, _) in created) runCatching { ctx.contentResolver.delete(u, null, null) }
            pendingTiffs.forEach { runCatching { ctx.contentResolver.delete(it, null, null) } }
            throw e
        }
    }

    private val pendingTiffs = ArrayList<Uri>()

    /** Output size after crop (for display inputs the crop is applied on the strips). */
    private fun fullSize(p: LoadedPhoto, s: DevelopSettings): Pair<Int, Int> = when (p) {
        is LoadedPhoto.Raw -> PhotoSource.rawCrop(p.raw, s)?.let { it.width to it.height } ?: (p.width to p.height)
        else -> displayCrop(p, s, 1).let { it[2] to it[3] }
    }

    /** [x, y, w, h] crop of a non-raw input at 1:[scale]. */
    private fun displayCrop(p: LoadedPhoto, s: DevelopSettings, scale: Int): IntArray {
        val W = p.width / scale; val H = p.height / scale
        if (s.crop == CropAspect.ORIGINAL) return intArrayOf(0, 0, W, H)
        val rotated = (PhotoSource.orientationDegrees(p.orientation) + s.rotation * 90) % 180 != 0
        val aw = if (rotated) s.crop.h else s.crop.w; val ah = if (rotated) s.crop.w else s.crop.h
        var w = W; var h = W * ah / aw
        if (h > H) { h = H; w = H * aw / ah }
        return intArrayOf((W - w) / 2, (H - h) / 2, w, h)
    }

    private fun cropStrip(p: LoadedPhoto, s: DevelopSettings, st: SceneStrip, scale: Int = 1): SceneStrip? {
        if (p is LoadedPhoto.Raw || s.crop == CropAspect.ORIGINAL) return st
        val c = displayCrop(p, s, scale)
        val y0 = maxOf(st.y0, c[1]); val y1 = minOf(st.y0 + st.rows, c[1] + c[3])
        if (y1 <= y0) return null
        val out = FloatArray((y1 - y0) * c[2] * 3)
        for (y in y0 until y1) System.arraycopy(st.rgb, ((y - st.y0) * st.width + c[0]) * 3, out, (y - y0) * c[2] * 3, c[2] * 3)
        return SceneStrip(y0 - c[1], y1 - y0, c[2], out)
    }

    private inner class TiffOut(name: String, size: Pair<Int, Int>, desc: String, orient: Int) {
        val uri = create(name, "image/tiff").also { pendingTiffs += it }
        private val pfd = ctx.contentResolver.openFileDescriptor(uri, "rw")!!
        private val ch = FileOutputStream(pfd.fileDescriptor).channel
        private val w = Tiff16Writer(ch, size.first, size.second, desc, orient)
        private val thumb = ThumbCollector(size.first, size.second)

        fun write(st: SceneStrip, data: ByteArray, preview: () -> IntArray) {
            w.write(st.rows, data)
            if (st.rows > 0) thumb.add(st.y0, st.rows, st.width, preview())
        }

        fun finish(): Uri {
            w.finish(thumb = thumb.thumb())
            runCatching { ch.close() }; runCatching { pfd.close() }
            publish(uri); pendingTiffs -= uri
            return uri
        }
    }

    /** SDR (Display P3), flat Log and HDR-gain rows for the JPEG outputs. */
    private class JpegAcc(val w: Int, val h: Int, val s: DevelopSettings, val applier: PhotoRenderer) {
        val sdr: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
        val log: Bitmap? = if (s.outJpegLog) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) else null
        private val gw = maxOf(1, w / 4); private val gh = maxOf(1, h / 4)
        private val gain = if (s.outUltraHdr) ByteArray(gw * gh) else null

        fun add(st: SceneStrip) {
            val rows = minOf(st.rows, h - st.y0); if (rows <= 0) return
            val cw = minOf(st.width, w)
            val px = applier.argb(st, OutputSpace.DISPLAY_P3)
            sdr.setPixels(px, 0, st.width, 0, st.y0, cw, rows)
            log?.setPixels(PhotoLog.encode8(st), 0, st.width, 0, st.y0, cw, rows)
            if (gain != null) {
                // HDR rendition: scene luminance scaled so 18% grey sits where the SDR puts it;
                // the gain is log2(HDR/SDR), 0..2 stops, sampled every 4 pixels.
                for (r in 0 until rows) {
                    val y = st.y0 + r; if (y % 4 != 0 || y / 4 >= gh) continue
                    for (gx in 0 until gw) {
                        val x = gx * 4; if (x >= cw) break
                        val i = (r * st.width + x) * 3
                        val sdrY = applier.sdrLuminance(st.rgb[i], st.rgb[i + 1], st.rgb[i + 2])
                        val sceneY = 0.2627 * st.rgb[i] + 0.678 * st.rgb[i + 1] + 0.0593 * st.rgb[i + 2]
                        val hdrY = sceneY * GREY_SDR / 0.18
                        val g = if (hdrY <= sdrY) 0.0 else (ln((hdrY + EPS) / (sdrY + EPS)) / ln(2.0)).coerceIn(0.0, MAX_STOPS)
                        gain[(y / 4) * gw + gx] = (g / MAX_STOPS * 255 + 0.5).toInt().toByte()
                    }
                }
            }
        }

        fun gainmap(): Gainmap {
            val b = Bitmap.createBitmap(gw, gh, Bitmap.Config.ALPHA_8)
            b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(gain!!))
            val boost = 2.0.pow(MAX_STOPS).toFloat()
            return Gainmap(b).apply {
                setRatioMin(1f, 1f, 1f); setRatioMax(boost, boost, boost); setGamma(1f, 1f, 1f)
                setEpsilonSdr(EPS.toFloat(), EPS.toFloat(), EPS.toFloat()); setEpsilonHdr(EPS.toFloat(), EPS.toFloat(), EPS.toFloat())
                minDisplayRatioForHdrTransition = 1f; displayRatioForFullHdr = boost
            }
        }

        companion object {
            const val MAX_STOPS = 2.0
            const val EPS = 1.0 / 64
            /** linear SDR luminance of 18% grey after a typical look (~0.44 code at gamma 2.2) */
            const val GREY_SDR = 0.14
        }
    }

    private fun writeJpeg(name: String, bmp0: Bitmap, gainmap: Gainmap?, rotation: Int, flip: Boolean, o: ExportOptions): Uri {
        var bmp = bmp0
        val turn = rotation != 0 || flip
        if (turn) bmp = Bitmap.createBitmap(bmp0, 0, 0, bmp0.width, bmp0.height, PhotoSource.displayMatrix(rotation, flip), true)
        if (gainmap != null) {
            val gm = if (turn) Gainmap(Bitmap.createBitmap(gainmap.gainmapContents, 0, 0, gainmap.gainmapContents.width, gainmap.gainmapContents.height,
                PhotoSource.displayMatrix(rotation, flip), true)).also { g ->
                g.setRatioMin(1f, 1f, 1f); val r = gainmap.ratioMax; g.setRatioMax(r[0], r[1], r[2]); g.setGamma(1f, 1f, 1f)
                val e = gainmap.epsilonSdr; g.setEpsilonSdr(e[0], e[1], e[2]); g.setEpsilonHdr(e[0], e[1], e[2])
                g.minDisplayRatioForHdrTransition = 1f; g.displayRatioForFullHdr = gainmap.displayRatioForFullHdr
            } else gainmap
            if (bmp === bmp0) bmp = bmp0.copy(Bitmap.Config.ARGB_8888, true)
            bmp.gainmap = gm
        }
        val fin = JpegFinish.apply(bmp, o)
        val u = create(name, "image/jpeg")
        // Bitmap.compress writes no EXIF at all: never a location (P2.6)
        ctx.contentResolver.openOutputStream(u)!!.use { fin.compress(Bitmap.CompressFormat.JPEG, o.jpegQuality.coerceIn(50, 100), it) }
        publish(u)
        if (fin !== bmp && fin !== bmp0) fin.recycle()
        if (bmp !== bmp0) bmp.recycle()
        return u
    }
}

class DevelopCancelled : Exception()
