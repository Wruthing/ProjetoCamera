package br.com.projetocamera.studio

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import br.com.projetocamera.color.InputCurve
import br.com.projetocamera.ui.br

/** What we know about an imported clip (read with MediaExtractor; no decoding). */
data class MediaInfo(
    val uri: Uri,
    val name: String,
    val mime: String,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val durationUs: Long,
    val frameRate: Double,
    val colorStandard: Int,
    val colorTransfer: Int,
    val colorRange: Int,
    val profile: Int,
    val tenBit: Boolean,
    val hasAudio: Boolean,
    val audioMime: String?,
    /** average fps from sample timestamps and whether they are irregular (VFR) */
    val measuredFps: Double,
    val vfr: Boolean,
) {
    val displayWidth get() = if (rotation % 180 != 0) height else width
    val displayHeight get() = if (rotation % 180 != 0) width else height

    /** Best guess of the recorded curve (the user can override in the UI). */
    val guessedInput: InputCurve get() = when {
        colorTransfer == MediaFormat.COLOR_TRANSFER_HLG -> InputCurve.HLG
        colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084 -> InputCurve.PQ
        // Samsung Log: 10-bit BT.2020 HEVC whose transfer is not HLG/PQ. [hipótese: etiqueta real a confirmar]
        tenBit && colorStandard == MediaFormat.COLOR_STANDARD_BT2020 && colorTransfer != MediaFormat.COLOR_TRANSFER_ST2084 -> InputCurve.SAMSUNG_LOG
        tenBit && colorStandard != MediaFormat.COLOR_STANDARD_BT709 && colorTransfer != MediaFormat.COLOR_TRANSFER_ST2084 -> InputCurve.SAMSUNG_LOG
        else -> InputCurve.REC709
    }

    val isPq get() = colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084

    /** One-line technical summary (numbers and standard names only; units are universal). */
    fun describe(): String = buildString {
        append("${width}×$height")
        if (rotation != 0) append(" · $rotation°")
        append(" · ${(measuredFps.takeIf { it > 0 } ?: frameRate).br(3)} fps")
        if (vfr) append(" VFR")
        append(" · ${if (tenBit) "10" else "8"} bit ${mime.substringAfter('/').uppercase()}")
        append(" · ${std(colorStandard)}/${trc(colorTransfer)}")
        append(" · ${(durationUs / 1e6).br(1)} s")
    }

    companion object {
        fun std(v: Int) = when (v) { MediaFormat.COLOR_STANDARD_BT709 -> "BT.709"; MediaFormat.COLOR_STANDARD_BT2020 -> "BT.2020"; MediaFormat.COLOR_STANDARD_BT601_NTSC, MediaFormat.COLOR_STANDARD_BT601_PAL -> "BT.601"; 0 -> "?"; else -> "$v" }
        fun trc(v: Int) = when (v) { MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"; MediaFormat.COLOR_TRANSFER_HLG -> "HLG"; MediaFormat.COLOR_TRANSFER_ST2084 -> "PQ"; MediaFormat.COLOR_TRANSFER_LINEAR -> "Linear"; 0 -> "?"; else -> "$v" }

        fun read(ctx: Context, uri: Uri): MediaInfo {
            val name = runCatching {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: uri.lastPathSegment ?: "video"
            val ex = MediaExtractor()
            try {
                ex.setDataSource(ctx, uri, null)
                var v: MediaFormat? = null; var vi = -1; var a: MediaFormat? = null
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (m.startsWith("video/") && v == null) { v = f; vi = i }
                    if (m.startsWith("audio/") && a == null) a = f
                }
                val f = v ?: error(ctx.getString(R.string.tc_no_video))
                val mime = f.getString(MediaFormat.KEY_MIME)!!
                val profile = f.getInteger(MediaFormat.KEY_PROFILE, -1)
                val tenBit = profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                    profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                    profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus ||
                    mime == "video/apv" ||
                    (mime == MediaFormat.MIMETYPE_VIDEO_AV1 && profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10) ||
                    f.getInteger(MediaFormat.KEY_COLOR_TRANSFER, 0) == MediaFormat.COLOR_TRANSFER_HLG
                // sample timestamps (first ~240 frames) to measure fps and detect VFR
                ex.selectTrack(vi)
                val ts = ArrayList<Long>()
                while (ts.size < 240) {
                    val t = ex.sampleTime
                    if (t < 0) break
                    ts += t
                    if (!ex.advance()) break
                }
                ts.sort()
                val d = ts.zipWithNext { x, y -> y - x }.filter { it > 0 }
                val mean = if (d.isNotEmpty()) d.average() else 0.0
                val vfr = d.isNotEmpty() && d.any { kotlin.math.abs(it - mean) > mean * 0.12 }
                return MediaInfo(
                    uri = uri, name = name, mime = mime,
                    width = f.getInteger(MediaFormat.KEY_WIDTH), height = f.getInteger(MediaFormat.KEY_HEIGHT),
                    rotation = f.getInteger(MediaFormat.KEY_ROTATION, 0),
                    durationUs = f.getLong(MediaFormat.KEY_DURATION, 0),
                    frameRate = runCatching { f.getNumber(MediaFormat.KEY_FRAME_RATE)?.toDouble() }.getOrNull() ?: 0.0,
                    colorStandard = f.getInteger(MediaFormat.KEY_COLOR_STANDARD, 0),
                    colorTransfer = f.getInteger(MediaFormat.KEY_COLOR_TRANSFER, 0),
                    colorRange = f.getInteger(MediaFormat.KEY_COLOR_RANGE, 0),
                    profile = profile, tenBit = tenBit,
                    hasAudio = a != null, audioMime = a?.getString(MediaFormat.KEY_MIME),
                    measuredFps = if (mean > 0) 1e6 / mean else 0.0, vfr = vfr,
                )
            } finally {
                ex.release()
            }
        }
    }
}
