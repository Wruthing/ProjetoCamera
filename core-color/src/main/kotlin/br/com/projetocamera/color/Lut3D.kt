package br.com.projetocamera.color

import java.io.Reader
import java.io.Writer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.floor
import kotlin.math.min

/**
 * 3D LUT stored in .cube order (R varies fastest, then G, then B), RGB interleaved, float32.
 * Index of node (r, g, b) = ((b * n + g) * n + r) * 3. This is also the layout expected by
 * glTexImage3D(GL_RGB32F/RGBA16F) with width=r, height=g, depth=b.
 */
class Lut3D(val size: Int, val data: FloatArray, val title: String = "", val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f), val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f)) {

    init {
        require(data.size == size * size * size * 3) { "LUT data size mismatch" }
    }

    fun node(r: Int, g: Int, b: Int, c: Int): Float = data[((b * size + g) * size + r) * 3 + c]

    /** RGBA float array (alpha = 1) for RGBA16F/RGBA32F textures. */
    fun toRgba(): FloatArray {
        val n3 = size * size * size
        val out = FloatArray(n3 * 4)
        for (i in 0 until n3) {
            out[i * 4] = data[i * 3]; out[i * 4 + 1] = data[i * 3 + 1]; out[i * 4 + 2] = data[i * 3 + 2]; out[i * 4 + 3] = 1f
        }
        return out
    }

    /**
     * Tetrahedral interpolation, identical to colorlib.apply_lut3d (DaVinci Resolve style).
     * The GLSL in core-gl mirrors this exactly.
     */
    fun apply(r0: Double, g0: Double, b0: Double, out: DoubleArray = DoubleArray(3)): DoubleArray {
        val n = size
        val x = DoubleArray(3)
        val inp = doubleArrayOf(r0, g0, b0)
        for (c in 0..2) {
            val v = (inp[c] - domainMin[c]) / (domainMax[c] - domainMin[c])
            x[c] = v.coerceIn(0.0, 1.0) * (n - 1)
        }
        val ir = min(floor(x[0]).toInt(), n - 2)
        val ig = min(floor(x[1]).toInt(), n - 2)
        val ib = min(floor(x[2]).toInt(), n - 2)
        val r = x[0] - ir; val g = x[1] - ig; val b = x[2] - ib
        fun t(dr: Int, dg: Int, db: Int, c: Int) = node(ir + dr, ig + dg, ib + db, c).toDouble()
        for (c in 0..2) {
            val c000 = t(0, 0, 0, c); val c111 = t(1, 1, 1, c)
            out[c] = when {
                r > g && g > b -> (1 - r) * c000 + (r - g) * t(1, 0, 0, c) + (g - b) * t(1, 1, 0, c) + b * c111
                r > b && b >= g -> (1 - r) * c000 + (r - b) * t(1, 0, 0, c) + (b - g) * t(1, 0, 1, c) + g * c111
                b >= r && r > g -> (1 - b) * c000 + (b - r) * t(0, 0, 1, c) + (r - g) * t(1, 0, 1, c) + g * c111
                g >= r && r > b -> (1 - g) * c000 + (g - r) * t(0, 1, 0, c) + (r - b) * t(1, 1, 0, c) + b * c111
                g > b && b >= r -> (1 - g) * c000 + (g - b) * t(0, 1, 0, c) + (b - r) * t(0, 1, 1, c) + r * c111
                b >= g && g >= r -> (1 - b) * c000 + (b - g) * t(0, 0, 1, c) + (g - r) * t(0, 1, 1, c) + r * c111
                else -> (1 - r) * c000 + (r - g) * t(1, 0, 0, c) + (g - b) * t(1, 1, 0, c) + b * c111
            }
        }
        return out
    }

    fun writeCube(w: Writer, comments: List<String> = emptyList(), decimals: Int = 6) {
        val fmt = "%.${decimals}f %.${decimals}f %.${decimals}f\n"
        w.write("TITLE \"$title\"\n")
        comments.forEach { w.write("# $it\n") }
        w.write("LUT_3D_SIZE $size\n")
        w.write("DOMAIN_MIN 0.0 0.0 0.0\nDOMAIN_MAX 1.0 1.0 1.0\n")
        val n3 = size * size * size
        for (i in 0 until n3) {
            w.write(String.format(Locale.US, fmt,
                data[i * 3].coerceIn(0f, 1f), data[i * 3 + 1].coerceIn(0f, 1f), data[i * 3 + 2].coerceIn(0f, 1f)))
        }
        w.flush()
    }

    companion object {
        /** Builds an n³ LUT from a per-node function (input code r,g,b in 0..1), multi-threaded. */
        fun generate(n: Int, title: String = "", threads: Int = Runtime.getRuntime().availableProcessors(), fn: (Double, Double, Double, DoubleArray) -> Unit): Lut3D {
            val data = FloatArray(n * n * n * 3)
            val step = 1.0 / (n - 1)
            val pool = Executors.newFixedThreadPool(threads.coerceAtLeast(1))
            try {
                val jobs = ArrayList<Future<*>>()
                for (b in 0 until n) {
                    jobs += pool.submit {
                        val out = DoubleArray(3)
                        for (g in 0 until n) for (r in 0 until n) {
                            fn(r * step, g * step, b * step, out)
                            val i = ((b * n + g) * n + r) * 3
                            data[i] = out[0].toFloat(); data[i + 1] = out[1].toFloat(); data[i + 2] = out[2].toFloat()
                        }
                    }
                }
                jobs.forEach { it.get() }
            } finally {
                pool.shutdown()
            }
            return Lut3D(n, data, title)
        }

        fun identity(n: Int) = generate(n, "identity", 1) { r, g, b, o -> o[0] = r; o[1] = g; o[2] = b }

        /** Parses a 3D .cube (Resolve/Adobe). 1D LUTs are rejected. */
        fun readCube(reader: Reader): Lut3D {
            var n = -1
            var title = ""
            val dmin = floatArrayOf(0f, 0f, 0f); val dmax = floatArrayOf(1f, 1f, 1f)
            var values: FloatArray? = null
            var count = 0
            reader.buffered().useLines { lines ->
                for (raw in lines) {
                    val s = raw.trim()
                    if (s.isEmpty() || s.startsWith("#")) continue
                    val k = s.split(Regex("\\s+"))
                    when (k[0]) {
                        "TITLE" -> title = s.removePrefix("TITLE").trim().trim('"')
                        "LUT_3D_SIZE" -> { n = k[1].toInt(); values = FloatArray(n * n * n * 3) }
                        "LUT_1D_SIZE" -> throw IllegalArgumentException("1D LUT não suportado")
                        "DOMAIN_MIN" -> for (i in 0..2) dmin[i] = k[i + 1].toFloat()
                        "DOMAIN_MAX" -> for (i in 0..2) dmax[i] = k[i + 1].toFloat()
                        "LUT_3D_INPUT_RANGE" -> { dmin.fill(k[1].toFloat()); dmax.fill(k[2].toFloat()) }
                        else -> {
                            val v = values ?: continue
                            val a = k[0].toFloatOrNull() ?: continue
                            if (k.size < 3 || count + 3 > v.size) continue
                            v[count] = a; v[count + 1] = k[1].toFloat(); v[count + 2] = k[2].toFloat()
                            count += 3
                        }
                    }
                }
            }
            val v = values ?: throw IllegalArgumentException("LUT_3D_SIZE ausente")
            require(count == v.size) { "LUT incompleta: $count de ${v.size} valores" }
            return Lut3D(n, v, title, dmin, dmax)
        }
    }
}
