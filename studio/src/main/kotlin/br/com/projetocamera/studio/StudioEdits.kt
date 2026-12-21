package br.com.projetocamera.studio

import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.ui.br
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/** Start/end of the part of a clip that is exported (v4 P3.1). Pure; tested on the JVM. */
object TrimMath {
    /** shortest piece the UI allows */
    const val MIN_US = 100_000L

    /** Keeps start < end inside [0, duration] and at least [MIN_US] apart. end = null means "to the end". */
    fun clamp(startUs: Long, endUs: Long?, durationUs: Long): Pair<Long, Long?> {
        val d = max(durationUs, MIN_US)
        val s = startUs.coerceIn(0, d - MIN_US)
        val e = endUs?.coerceIn(s + MIN_US, d)?.takeIf { it < d }
        return s to e
    }

    fun durationUs(startUs: Long, endUs: Long?, durationUs: Long): Long = (endUs ?: durationUs) - startUs

    /** A decoded frame at [ptsUs] belongs to the export. */
    fun keep(ptsUs: Long, startUs: Long, endUs: Long?): Boolean = ptsUs >= startUs && (endUs == null || ptsUs < endUs)

    /** Output timestamp: the export starts at zero. */
    fun outUs(ptsUs: Long, startUs: Long): Long = ptsUs - startUs

    /** Frames of a constant-fps export of the piece. */
    fun frames(startUs: Long, endUs: Long?, durationUs: Long, fps: Double): Int = ceil(durationUs(startUs, endUs, durationUs) * fps / 1e6 - 1e-9).toInt()

    /** Estimated file size: video bitrate + audio (AAC ~256 kbit/s when present). */
    fun estimatedBytes(startUs: Long, endUs: Long?, durationUs: Long, videoBps: Long, audio: Boolean): Long =
        (durationUs(startUs, endUs, durationUs) / 1e6 * (videoBps + if (audio) 256_000 else 0) / 8).toLong()
}

/** File name of an export: {nome}, {look}, {data} (v4 P3.3). Pure; tested on the JVM. */
object NamePattern {
    const val DEFAULT = "{nome}_{look}_{data}"

    fun apply(pattern: String, name: String, look: String, date: Date = Date()): String {
        val d = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(date)
        val raw = pattern.ifBlank { DEFAULT }.replace("{nome}", name.substringBeforeLast('.')).replace("{look}", look).replace("{data}", d)
        val clean = raw.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(120)
        return (clean.ifBlank { "video" }) + ".mp4"
    }
}

/** The look of ONE clip (v4 P3.2): each clip of the batch can have its own. */
@Serializable
data class ClipEdit(
    val lookId: String,
    val intensity: Float,
    val adjust: LookAdjust,
    val exposure: Float,
    val stack: List<StackEntry> = emptyList(),
    val trimStartUs: Long = 0,
    val trimEndUs: Long? = null,
) {
    fun lookOnly() = copy(trimStartUs = 0, trimEndUs = null)

    companion object {
        fun from(p: StudioPrefs, trimStartUs: Long = 0, trimEndUs: Long? = null) = ClipEdit(p.lookId, p.intensity, p.adjust, p.exposure, p.stack, trimStartUs, trimEndUs)
    }
}

/** A named export setting (v4 P3.3). Built-ins have an id and a label; the owner's have a name. */
@Serializable
data class VideoPreset(
    val id: String,
    val nome: String = "",
    val fps: Double? = null,
    val bitrate: Int? = null,
    val allIntra: Boolean = false,
    val tenBit: Boolean = true,
    /** longest side of the output; null = like the source */
    val maxSide: Int? = null,
) {
    fun applyTo(p: StudioPrefs) = p.copy(fps = fps, bitrate = bitrate, allIntra = allIntra, tenBit = tenBit, maxSide = maxSide)
    fun matches(p: StudioPrefs) = applyTo(p) == p

    companion object {
        val BUILT_IN = listOf(
            VideoPreset("mestre", bitrate = 200, allIntra = true, tenBit = true),
            VideoPreset("compartilhar", fps = 30.0, bitrate = 60, tenBit = true, maxSide = 3840),
            VideoPreset("leve", fps = 30.0, bitrate = 16, tenBit = false, maxSide = 1920),
        )
        fun from(nome: String, p: StudioPrefs) = VideoPreset("meu_" + System.currentTimeMillis(), nome, p.fps, p.bitrate, p.allIntra, p.tenBit, p.maxSide)
        fun label(id: String): Int? = when (id) { "mestre" -> R.string.vpreset_master; "compartilhar" -> R.string.vpreset_share; "leve" -> R.string.vpreset_light; else -> null }
    }
}

/** What may surprise in an input file (v4 P3.6): shown before the export. */
fun inputWarnings(c: MediaInfo): List<Int> = buildList {
    if (c.hasAudio && c.audioMime != null && c.audioMime !in MP4_AUDIO) add(R.string.warn_audio_mp4)
    if (c.vfr) add(R.string.warn_vfr)
    if (c.rotation != 0) add(R.string.warn_rotation)
    if (c.colorTransfer == android.media.MediaFormat.COLOR_TRANSFER_ST2084) add(R.string.warn_pq)
}

/** Audio formats MediaMuxer can put in an MP4 as they are (no re-encode). [oficial: MediaMuxer] */
val MP4_AUDIO = setOf("audio/mp4a-latm", "audio/3gpp", "audio/amr-wb", "audio/opus")

/** Readable name of one step of the Studio history (P3.7). */
object StudioLabels {
    fun describe(o: ClipEdit, n: ClipEdit): br.com.projetocamera.ui.UiText {
        val steps = ArrayList<br.com.projetocamera.ui.UiText>()
        if (o.lookId != n.lookId || o.intensity != n.intensity)
            steps += br.com.projetocamera.ui.UiText.of(R.string.hist_s_look, br.com.projetocamera.color.LookCatalog.byId(n.lookId).nome, (n.intensity * 100).toInt())
        if (o.exposure != n.exposure) steps += br.com.projetocamera.ui.UiText.of(R.string.hist_s_ev, (if (n.exposure > 0) "+" else "") + n.exposure.toDouble().br(1))
        if (o.adjust != n.adjust) steps += br.com.projetocamera.ui.UiText.of(R.string.hist_s_adjust)
        if (o.stack != n.stack) steps += br.com.projetocamera.ui.UiText.of(R.string.hist_s_luts, n.stack.size)
        return when (steps.size) { 0 -> br.com.projetocamera.ui.UiText.of(R.string.hist_s_other); 1 -> steps[0]; else -> br.com.projetocamera.ui.UiText.of(R.string.hist_s_many, steps.size) }
    }
}

/** What each clip of the batch is exported with (P3.2). Pure (LUT steps are resolved by the caller). */
object StudioExport {
    fun <C> settingsFor(
        clips: List<C>, current: Int, p: StudioPrefs, perClip: Map<String, ClipEdit>, trimStartUs: Long, trimEndUs: Long?,
        key: (C) -> String, fullRange: (C) -> Boolean, input: (C) -> br.com.projetocamera.color.InputCurve,
    ): List<Pair<C, ExportSettings>> = clips.mapIndexed { i, c ->
        // the clip on screen uses the live controls; the others their own saved look (or the live one if never edited)
        val e = if (i == current) ClipEdit.from(p, trimStartUs, trimEndUs) else perClip[key(c)] ?: ClipEdit.from(p)
        c to ExportSettings(
            lookId = e.lookId, intensity = e.intensity.toDouble(), adjust = e.adjust,
            input = input(c), exposureEv = e.exposure.toDouble(),
            fullRangeYuv = fullRange(c),
            gamma = p.gamma, targetFps = p.fps, bitrateMbps = p.bitrate, allIntra = p.allIntra, tenBit = p.tenBit,
            stackEntries = e.stack, trimStartUs = e.trimStartUs, trimEndUs = e.trimEndUs,
            maxSide = p.maxSide, outputTree = p.outputTree, namePattern = p.namePattern,
        )
    }
}
