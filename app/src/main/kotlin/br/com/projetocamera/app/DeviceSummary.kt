package br.com.projetocamera.app

import android.os.Build
import br.com.projetocamera.probe.Capabilities

/** Short device line for Home ("4K60 · HLG10 · RAW 12,5 MP"), built only from what the probe proved. */
object DeviceSummary {
    fun line(c: Capabilities): String? {
        val parts = ArrayList<String>()
        c.hevcMain10Encoder?.let { e ->
            parts += "HEVC 10 bits"
            if (e.fps4k >= 100) parts += "4K${e.fps4k.toInt().coerceAtMost(120)}"
            parts += "${e.bitrateMax / 1_000_000} Mb/s"
        }
        if (c.gl.y2y) parts += "GPU 10 bits"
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
        }
        out += Feature(R.string.feat_luts, FeatureState.OK)
        out += Feature(R.string.feat_photolog, FeatureState.OK)
        out += Feature(R.string.feat_uhdr, FeatureState.DEVICE_TEST)
        out += Feature(R.string.feat_gallery, FeatureState.OK)
        return out
    }
}
