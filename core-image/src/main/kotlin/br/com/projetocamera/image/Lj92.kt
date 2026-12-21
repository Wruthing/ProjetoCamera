package br.com.projetocamera.image

/**
 * Lossless JPEG (ITU T.81 process 14, "LJ92") decoder, as used inside DNG strips/tiles.
 * Own implementation from the standard: SOF3, DHT, SOS with predictors 1..7, any number of
 * interleaved components (H=V=1), point transform, restart markers, byte stuffing.
 * Output: samples in raster order, components interleaved (width × components per row).
 */
object Lj92 {
    class Image(val width: Int, val height: Int, val components: Int, val precision: Int, val samples: ShortArray)

    private class Huff {
        // lookup by (length, code) -> value; maxcode/valptr/mincode per JPEG Annex C
        val mincode = IntArray(17); val maxcode = IntArray(18) { -1 }; val valptr = IntArray(17)
        var values = IntArray(0)
        fun build(counts: IntArray, vals: IntArray) {
            values = vals
            var code = 0; var k = 0
            for (l in 1..16) {
                valptr[l] = k
                mincode[l] = code
                code += counts[l - 1]; k += counts[l - 1]
                maxcode[l] = if (counts[l - 1] == 0) -1 else code - 1
                code = code shl 1
            }
            maxcode[17] = Int.MAX_VALUE
        }
    }

    private class Bits(val d: ByteArray, var p: Int) {
        var acc = 0L; var n = 0; var marker = false
        fun fill() {
            while (n <= 48) {
                var b = 0
                if (!marker && p < d.size) {
                    b = d[p].toInt() and 0xff
                    if (b == 0xFF) {
                        val nx = if (p + 1 < d.size) d[p + 1].toInt() and 0xff else 0
                        if (nx == 0x00) { p += 2 } else { marker = true; b = 0 }
                    } else p++
                }
                acc = (acc shl 8) or b.toLong(); n += 8
            }
        }
        fun bit(): Int { if (n == 0) fill(); n--; return ((acc ushr n) and 1L).toInt() }
        fun bits(k: Int): Int { if (k == 0) return 0; if (n < k) fill(); n -= k; return ((acc ushr n) and ((1L shl k) - 1)).toInt() }
        /** Restart: drop remaining bits and skip the RSTn marker. */
        fun restart() {
            n = 0; acc = 0; marker = false
            while (p + 1 < d.size && !((d[p].toInt() and 0xff) == 0xFF && (d[p + 1].toInt() and 0xff) in 0xD0..0xD7)) p++
            p += 2
        }
    }

    private fun decodeHuff(b: Bits, h: Huff): Int {
        var code = b.bit(); var l = 1
        while (l <= 16 && code > h.maxcode[l]) { code = (code shl 1) or b.bit(); l++ }
        if (l > 16) throw TiffFormatException("JPEG sem perdas: código Huffman inválido")
        return h.values[h.valptr[l] + code - h.mincode[l]]
    }

    fun decode(d: ByteArray): Image = guarded("JPEG sem perdas") { decodeUnguarded(d) }

    private fun decodeUnguarded(d: ByteArray): Image {
        var p = 0
        fun u8() = d[p++].toInt() and 0xff
        fun u16() = (u8() shl 8) or u8()
        if (u16() != 0xFFD8) throw TiffFormatException("JPEG sem perdas: sem SOI")
        val tables = arrayOfNulls<Huff>(4)
        var w = 0; var h = 0; var nf = 0; var prec = 0
        var compIds = IntArray(0)
        var restartInterval = 0
        while (p < d.size) {
            if (u8() != 0xFF) continue
            var m = u8()
            while (m == 0xFF) m = u8()
            when (m) {
                0xC3 -> { // SOF3
                    val len = u16(); val end = p + len - 2
                    prec = u8(); h = u16(); w = u16(); nf = u8()
                    compIds = IntArray(nf)
                    for (i in 0 until nf) { compIds[i] = u8(); u8(); u8() }
                    p = end
                }
                0xC4 -> { // DHT
                    val len = u16(); val end = p + len - 2
                    while (p < end) {
                        val tc = u8(); val id = tc and 0x0f
                        val counts = IntArray(16) { u8() }
                        val vals = IntArray(counts.sum()) { u8() }
                        tables[id and 3] = Huff().also { it.build(counts, vals) }
                    }
                    p = end
                }
                0xDD -> { u16(); restartInterval = u16() }
                0xDA -> { // SOS
                    val len = u16()
                    val ns = u8()
                    val tdOf = IntArray(nf)
                    for (i in 0 until ns) {
                        val cs = u8(); val t = u8()
                        val idx = compIds.indexOf(cs).let { if (it < 0) i else it }
                        tdOf[idx] = t shr 4
                    }
                    val pred = u8(); u8(); val al = u8() and 0x0f
                    if (len != 6 + 2 * ns) p = p // tolerate
                    if (w == 0 || h == 0 || nf == 0) throw TiffFormatException("JPEG sem perdas: SOS antes de SOF3")
                    // every sample needs at least one bit: a header that promises more is corrupt (P5.1)
                    val samples = w.toLong() * h * nf
                    if (samples > MAX_SAMPLES || samples > (d.size - p).toLong() * 8) throw TiffFormatException("JPEG sem perdas: tamanho incompatível com os dados")
                    return Image(w, h, nf, prec, scan(d, p, w, h, nf, prec, pred, al, tdOf.map { tables[it] ?: throw TiffFormatException("tabela Huffman ausente") }, restartInterval))
                }
                0xD8, in 0xD0..0xD7, 0x01 -> Unit
                0xD9 -> break
                else -> { val len = u16(); p += len - 2 }
            }
        }
        throw TiffFormatException("JPEG sem perdas: sem SOS")
    }

    private fun scan(d: ByteArray, start: Int, w: Int, h: Int, nf: Int, prec: Int, pred: Int, al: Int, huff: List<Huff>, restart: Int): ShortArray {
        val out = ShortArray(w * h * nf)
        val b = Bits(d, start)
        val rowLen = w * nf
        val initial = 1 shl (prec - al - 1)
        var mcu = 0
        // T.81 H.1.1: at the start of the scan and after each restart the first sample uses
        // 2^(P-Pt-1); the rest of that first line uses Ra; first column of later lines uses Rb.
        var resetRow = 0; var resetX = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (restart > 0 && mcu > 0 && mcu % restart == 0) { b.restart(); resetRow = y; resetX = x }
                for (c in 0 until nf) {
                    val t = decodeHuff(b, huff[c])
                    val diff = when (t) {
                        0 -> 0
                        16 -> 32768
                        else -> { val v = b.bits(t); if (v < (1 shl (t - 1))) v - (1 shl t) + 1 else v }
                    }
                    val i = y * rowLen + x * nf + c
                    val px: Int = when {
                        y == resetRow && x == resetX -> initial
                        y == resetRow -> out[i - nf].toInt() and 0xffff
                        x == 0 -> out[i - rowLen].toInt() and 0xffff
                        else -> {
                            val ra = out[i - nf].toInt() and 0xffff
                            val rb = out[i - rowLen].toInt() and 0xffff
                            val rc = out[i - rowLen - nf].toInt() and 0xffff
                            when (pred) {
                                1 -> ra; 2 -> rb; 3 -> rc
                                4 -> ra + rb - rc
                                5 -> ra + ((rb - rc) shr 1)
                                6 -> rb + ((ra - rc) shr 1)
                                7 -> (ra + rb) shr 1
                                else -> ra
                            }
                        }
                    }
                    out[i] = ((px + diff) and 0xffff).toShort()
                }
                mcu++
            }
        }
        if (al > 0) for (i in out.indices) out[i] = ((out[i].toInt() and 0xffff) shl al).toShort()
        return out
    }
}
