package br.com.projetocamera.color

import java.io.InputStream
import java.io.Reader
import kotlin.math.floor

/** Why a .cube was rejected. The UI maps each code to a pt-BR message (with [CubeParseException.line]). */
enum class CubeError {
    TOO_BIG, TIMEOUT, EMPTY, NO_SIZE, BAD_SIZE, BAD_NUMBER, DECIMAL_COMMA, WRONG_COUNT, BAD_DOMAIN, BAD_LINE, IO,
}

class CubeParseException(val error: CubeError, val line: Int, val detail: String) :
    Exception("${error.name} (linha $line): $detail")

enum class LutKind { ONE_D, THREE_D, BOTH }

/** Per-channel 1D LUT with linear interpolation, `.cube` LUT_1D_SIZE semantics. */
class Lut1D(val size: Int, val data: FloatArray, val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f), val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f)) {
    init { require(data.size == size * 3) }

    fun apply(r: Double, g: Double, b: Double, out: DoubleArray = DoubleArray(3)): DoubleArray {
        val inp = doubleArrayOf(r, g, b)
        for (c in 0..2) {
            val x = ((inp[c] - domainMin[c]) / (domainMax[c] - domainMin[c])).coerceIn(0.0, 1.0) * (size - 1)
            val i = floor(x).toInt().coerceAtMost(size - 2)
            val f = x - i
            out[c] = data[i * 3 + c] * (1 - f) + data[(i + 1) * 3 + c] * f
        }
        return out
    }
}

/** A parsed .cube: 1D, 3D or a 1D shaper followed by a 3D LUT (Resolve style). */
class CubeFile(val title: String, val lut1d: Lut1D?, val lut3d: Lut3D?) {
    val kind: LutKind get() = when {
        lut1d != null && lut3d != null -> LutKind.BOTH
        lut3d != null -> LutKind.THREE_D
        else -> LutKind.ONE_D
    }
    /** Size shown to the user: 3D grid size, or the 1D length. */
    val size: Int get() = lut3d?.size ?: lut1d?.size ?: 0

    /** Applies 1D then 3D. */
    fun apply(r: Double, g: Double, b: Double, out: DoubleArray = DoubleArray(3)): DoubleArray {
        var x = r; var y = g; var z = b
        lut1d?.let { it.apply(x, y, z, out); x = out[0]; y = out[1]; z = out[2] }
        if (lut3d != null) lut3d.apply(x, y, z, out) else { out[0] = x; out[1] = y; out[2] = z }
        return out
    }
}

/**
 * Robust .cube reader (Adobe Cube LUT spec 1.0 + Resolve extensions):
 * TITLE, LUT_1D_SIZE (2..65536), LUT_3D_SIZE (2..129), DOMAIN_MIN/MAX, LUT_1D_INPUT_RANGE,
 * LUT_3D_INPUT_RANGE, '#' comments, CRLF/LF, spaces/tabs, scientific notation.
 * With both sizes the 1D table comes first and is applied before the 3D one.
 * Decimal commas are rejected with a clear error instead of being misread.
 */
object CubeParser {
    const val MAX_BYTES = 96L * 1024 * 1024
    const val MAX_MILLIS = 20_000L

    fun parse(input: InputStream, maxBytes: Long = MAX_BYTES, maxMillis: Long = MAX_MILLIS): CubeFile =
        parse(input.reader(Charsets.UTF_8), maxBytes, maxMillis)

    fun parse(reader: Reader, maxBytes: Long = MAX_BYTES, maxMillis: Long = MAX_MILLIS): CubeFile {
        val t0 = System.currentTimeMillis()
        var title = ""
        var n1 = -1; var n3 = -1
        val dmin = floatArrayOf(0f, 0f, 0f); val dmax = floatArrayOf(1f, 1f, 1f)
        var r1min: Float? = null; var r1max: Float? = null
        var r3min: Float? = null; var r3max: Float? = null
        var d1: FloatArray? = null; var d3: FloatArray? = null
        var c1 = 0; var c3 = 0
        var bytes = 0L
        var lineNo = 0
        val br = reader.buffered(1 shl 16)
        val tok = FloatArray(3)
        while (true) {
            val raw = try { br.readLine() } catch (e: Exception) { throw CubeParseException(CubeError.IO, lineNo, e.message ?: "") } ?: break
            lineNo++
            bytes += raw.length + 1
            if (bytes > maxBytes) throw CubeParseException(CubeError.TOO_BIG, lineNo, "> ${maxBytes / (1024 * 1024)} MB")
            if ((lineNo and 0xFFF) == 0 && System.currentTimeMillis() - t0 > maxMillis) throw CubeParseException(CubeError.TIMEOUT, lineNo, "> ${maxMillis / 1000} s")
            val s = raw.trim()
            if (s.isEmpty() || s[0] == '#') continue
            val c0 = s[0]
            if (c0.isLetter()) {
                val parts = s.split(' ', '\t').filter { it.isNotEmpty() }
                val key = parts[0].uppercase()
                fun num(i: Int): Float {
                    val t = parts.getOrNull(i) ?: throw CubeParseException(CubeError.BAD_LINE, lineNo, s)
                    return t.toFloatOrNull()?.takeIf { it.isFinite() } ?: throw CubeParseException(if (',' in t) CubeError.DECIMAL_COMMA else CubeError.BAD_NUMBER, lineNo, t)
                }
                when (key) {
                    "TITLE" -> title = s.substring(5).trim().trim('"')
                    "LUT_3D_SIZE" -> {
                        n3 = parts.getOrNull(1)?.toIntOrNull() ?: throw CubeParseException(CubeError.BAD_SIZE, lineNo, s)
                        if (n3 !in 2..129) throw CubeParseException(CubeError.BAD_SIZE, lineNo, "LUT_3D_SIZE $n3")
                        d3 = FloatArray(n3 * n3 * n3 * 3)
                    }
                    "LUT_1D_SIZE" -> {
                        n1 = parts.getOrNull(1)?.toIntOrNull() ?: throw CubeParseException(CubeError.BAD_SIZE, lineNo, s)
                        if (n1 !in 2..65536) throw CubeParseException(CubeError.BAD_SIZE, lineNo, "LUT_1D_SIZE $n1")
                        d1 = FloatArray(n1 * 3)
                    }
                    "DOMAIN_MIN" -> for (i in 0..2) dmin[i] = num(i + 1)
                    "DOMAIN_MAX" -> for (i in 0..2) dmax[i] = num(i + 1)
                    "LUT_1D_INPUT_RANGE" -> { r1min = num(1); r1max = num(2) }
                    "LUT_3D_INPUT_RANGE" -> { r3min = num(1); r3max = num(2) }
                    else -> Unit // unknown keywords (LUT_IN_VIDEO_RANGE, ...) are ignored
                }
                continue
            }
            // data line: exactly 3 numbers
            var k = 0; var i = 0; val len = s.length
            while (i < len) {
                while (i < len && (s[i] == ' ' || s[i] == '\t')) i++
                if (i >= len) break
                val st = i
                while (i < len && s[i] != ' ' && s[i] != '\t') i++
                val t = s.substring(st, i)
                if (k >= 3) throw CubeParseException(CubeError.BAD_LINE, lineNo, s)
                val v = t.toFloatOrNull()
                if (v == null || !v.isFinite()) throw CubeParseException(if (',' in t) CubeError.DECIMAL_COMMA else CubeError.BAD_NUMBER, lineNo, t)
                tok[k++] = v
            }
            if (k != 3) {
                throw CubeParseException(if (k == 1 && ',' in s) CubeError.DECIMAL_COMMA else CubeError.BAD_LINE, lineNo, s)
            }
            val a1 = d1; val a3 = d3
            when {
                a1 != null && c1 < a1.size -> { a1[c1] = tok[0]; a1[c1 + 1] = tok[1]; a1[c1 + 2] = tok[2]; c1 += 3 }
                a3 != null && c3 < a3.size -> { a3[c3] = tok[0]; a3[c3 + 1] = tok[1]; a3[c3 + 2] = tok[2]; c3 += 3 }
                a1 == null && a3 == null -> throw CubeParseException(CubeError.NO_SIZE, lineNo, s)
                else -> throw CubeParseException(CubeError.WRONG_COUNT, lineNo, "valores além do esperado")
            }
        }
        if (d1 == null && d3 == null) throw CubeParseException(if (lineNo == 0) CubeError.EMPTY else CubeError.NO_SIZE, lineNo, "")
        d1?.let { if (c1 != it.size) throw CubeParseException(CubeError.WRONG_COUNT, lineNo, "1D: ${c1 / 3} de ${it.size / 3} linhas") }
        d3?.let { if (c3 != it.size) throw CubeParseException(CubeError.WRONG_COUNT, lineNo, "3D: ${c3 / 3} de ${it.size / 3} linhas") }
        val both = d1 != null && d3 != null
        // domains: explicit INPUT_RANGE wins; DOMAIN_MIN/MAX applies to the first table
        val dom1min = r1min?.let { floatArrayOf(it, it, it) } ?: dmin.copyOf()
        val dom1max = r1max?.let { floatArrayOf(it, it, it) } ?: dmax.copyOf()
        val dom3min = r3min?.let { floatArrayOf(it, it, it) } ?: if (both) floatArrayOf(0f, 0f, 0f) else dmin.copyOf()
        val dom3max = r3max?.let { floatArrayOf(it, it, it) } ?: if (both) floatArrayOf(1f, 1f, 1f) else dmax.copyOf()
        for (c in 0..2) {
            if (d1 != null && dom1min[c] >= dom1max[c]) throw CubeParseException(CubeError.BAD_DOMAIN, lineNo, "1D ${dom1min[c]} >= ${dom1max[c]}")
            if (d3 != null && dom3min[c] >= dom3max[c]) throw CubeParseException(CubeError.BAD_DOMAIN, lineNo, "3D ${dom3min[c]} >= ${dom3max[c]}")
        }
        return CubeFile(
            title,
            d1?.let { Lut1D(n1, it, dom1min, dom1max) },
            d3?.let { Lut3D(n3, it, title, dom3min, dom3max) },
        )
    }
}
