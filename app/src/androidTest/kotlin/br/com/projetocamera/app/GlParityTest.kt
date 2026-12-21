package br.com.projetocamera.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.LutStack
import br.com.projetocamera.gl.OffscreenLook
import br.com.projetocamera.image.LookApplier
import br.com.projetocamera.image.OutputSpace
import br.com.projetocamera.image.PhotoLog
import br.com.projetocamera.image.SceneStrip
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cbrt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * P2.1: the GL proxy of the photo editor and the CPU (LookApplier, the export's source of truth)
 * agree: mean ΔE Oklab × 100 < 0.3 on 3 synthetic pictures, gamma 2.2 and 2.4 (emulator GLES in software).
 */
@RunWith(AndroidJUnit4::class)
class GlParityTest {
    private fun oklab(c: Int): DoubleArray {
        val r = ColorMath.srgbEotf(((c shr 16) and 0xff) / 255.0); val g = ColorMath.srgbEotf(((c shr 8) and 0xff) / 255.0); val b = ColorMath.srgbEotf((c and 0xff) / 255.0)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s, 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
    }

    private fun scenes(w: Int, h: Int): List<Pair<String, SceneStrip>> {
        val rnd = Random(7)
        fun make(f: (Int, Int, FloatArray) -> Unit) = SceneStrip(0, h, w, FloatArray(w * h * 3).also { a -> val t = FloatArray(3); for (y in 0 until h) for (x in 0 until w) { f(x, y, t); for (c in 0..2) a[(y * w + x) * 3 + c] = t[c] } })
        return listOf(
            "rampa" to make { x, _, t -> val v = (0.002 * Math.pow(2.0, 12.0 * x / w)).toFloat(); t[0] = v; t[1] = v; t[2] = v },
            "cores" to make { x, y, t -> t[0] = 0.02f + 0.9f * x / w; t[1] = 0.02f + 0.9f * y / h; t[2] = 0.3f * (1 - x.toFloat() / w) },
            "ruido" to make { _, _, t -> for (c in 0..2) t[c] = (0.01 + 1.5 * rnd.nextDouble() * rnd.nextDouble()).toFloat() },
        )
    }

    @Test fun glProxyMatchesCpu() {
        val gl = OffscreenLook.create()
        assertNotNull("GLES 3 offscreen disponível no emulador", gl)
        try {
            for (gamma in listOf(2.2, 2.4)) {
                val (look, base) = LutStack.build(LookCatalog.default, LutFactory.PREVIEW_SIZE, gamma, LookAdjust(sat = 1.1))
                gl!!.setLuts(look, base)
                for ((name, st) in scenes(384, 256)) {
                    val cpu = LookApplier(look, base, 0.7, gamma).argb(st, OutputSpace.SRGB)
                    gl.setSource(FloatArray(st.rgb.size) { PhotoLog.code(st.rgb[it]) }, st.width, st.rows)
                    val gpu = gl.render(0.0, 0.7, gamma)
                    var sum = 0.0; var max = 0.0
                    for (i in cpu.indices) {
                        val a = oklab(cpu[i]); val b = oklab(gpu[i])
                        val d = 100 * sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
                        sum += d; max = maxOf(max, d)
                    }
                    val mean = sum / cpu.size
                    android.util.Log.i("ProjetoCameraTest", "paridade GL/CPU $name gama $gamma: ΔE Oklab×100 médio ${"%.3f".format(mean)}, máx ${"%.2f".format(max)}")
                    assertTrue("$name gama $gamma: ΔE médio $mean", mean < 0.3)
                }
            }
        } finally { gl?.release() }
    }
}
