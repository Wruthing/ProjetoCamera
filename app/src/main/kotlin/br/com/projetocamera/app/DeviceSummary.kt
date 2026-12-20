package br.com.projetocamera.app

import android.os.Build
import br.com.projetocamera.probe.Capabilities
import br.com.projetocamera.ui.br

/** Short device line for Home ("4K60 · HLG10 · RAW 12,5 MP"), built only from what the probe proved. */
object DeviceSummary {
    fun line(c: Capabilities): String? {
        val parts = ArrayList<String>()
        val video = c.autoTeste.filter { it.kind == "video" && it.ok }
        video.maxWithOrNull(compareBy({ it.width.toLong() * it.height }, { it.fps }))?.let { best ->
            val res = when {
                best.width >= 7680 -> "8K"
                best.width >= 3840 -> "4K"
                best.width >= 1920 -> "1080p"
                else -> "${best.height}p"
            }
            val fps = video.filter { it.width == best.width && it.height == best.height }.maxOf { it.fps }
            parts += "$res$fps"
        }
        if (c.cameras.any { "HLG10" in it.dynamicRangeProfiles }) parts += "HLG10"
        c.cameras.flatMap { it.rawSizes }.filter { it.size == 2 }.maxByOrNull { it[0].toLong() * it[1] }?.let {
            parts += "RAW ${(it[0].toLong() * it[1] / 1e6).br(1)} MP"
        }
        if (c.hevcMain10Encoder != null) parts += "HEVC 10 bits"
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}

enum class FeatureState { OK, DEVICE_TEST, OFF }

data class Feature(val nameRes: Int, val state: FeatureState, val reasonRes: Int? = null)

/** Feature list for Diagnostics: what is on, what needs a device test, what the device hides and why. */
object Features {
    fun list(c: Capabilities?): List<Feature> {
        val out = ArrayList<Feature>()
        out += Feature(R.string.feat_probe, if (c != null) FeatureState.OK else FeatureState.OFF, if (c == null) R.string.feat_probe_off else null)
        out += Feature(R.string.feat_export, if (Build.VERSION.SDK_INT >= 35) FeatureState.DEVICE_TEST else FeatureState.OFF, if (Build.VERSION.SDK_INT < 35) R.string.feat_export_off else null)
        if (c != null) {
            out += Feature(R.string.feat_main10, if (c.hevcMain10Encoder != null) FeatureState.DEVICE_TEST else FeatureState.OFF, if (c.hevcMain10Encoder == null) R.string.feat_main10_off else null)
            out += Feature(R.string.feat_y2y, if (c.gl.y2y) FeatureState.DEVICE_TEST else FeatureState.OFF, if (!c.gl.y2y) R.string.feat_y2y_off else null)
            val hlg = c.cameras.any { "HLG10" in it.dynamicRangeProfiles }
            out += Feature(R.string.feat_hlg, if (hlg) FeatureState.DEVICE_TEST else FeatureState.OFF, if (!hlg) R.string.feat_hlg_off else null)
            val raw = c.cameras.any { it.rawSizes.isNotEmpty() }
            out += Feature(R.string.feat_raw, if (raw) FeatureState.DEVICE_TEST else FeatureState.OFF, if (!raw) R.string.feat_raw_off else null)
            out += Feature(R.string.feat_fusion, if (raw) FeatureState.DEVICE_TEST else FeatureState.OFF, if (!raw) R.string.feat_raw_off else null)
            val maxRes = c.cameras.any { it.maxResJpegSizes.isNotEmpty() }
            out += Feature(R.string.feat_maxres, if (maxRes) FeatureState.DEVICE_TEST else FeatureState.OFF, if (!maxRes) R.string.feat_maxres_off else null)
            val ettr = c.isoRecomendado != null
            out += Feature(R.string.feat_ettr, if (ettr) FeatureState.DEVICE_TEST else FeatureState.OFF, if (!ettr) R.string.feat_ettr_off else null)
        }
        out += Feature(R.string.feat_cct, if (Build.VERSION.SDK_INT >= 36) FeatureState.DEVICE_TEST else FeatureState.OK, if (Build.VERSION.SDK_INT < 36) R.string.feat_cct_off else null)
        out += Feature(R.string.feat_luts, FeatureState.OK)
        out += Feature(R.string.feat_photolog, FeatureState.OK)
        out += Feature(R.string.feat_uhdr, FeatureState.DEVICE_TEST)
        out += Feature(R.string.feat_gallery, FeatureState.OK)
        return out
    }
}
