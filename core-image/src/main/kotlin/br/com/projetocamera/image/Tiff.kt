package br.com.projetocamera.image

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.Deflater
import java.util.zip.Inflater

/** TIFF/DNG tag numbers used by the app. */
object TiffTag {
    const val NEW_SUBFILE_TYPE = 254
    const val IMAGE_WIDTH = 256
    const val IMAGE_LENGTH = 257
    const val BITS_PER_SAMPLE = 258
    const val COMPRESSION = 259
    const val PHOTOMETRIC = 262
    const val IMAGE_DESCRIPTION = 270
    const val MAKE = 271
    const val MODEL = 272
    const val STRIP_OFFSETS = 273
    const val ORIENTATION = 274
    const val SAMPLES_PER_PIXEL = 277
    const val ROWS_PER_STRIP = 278
    const val STRIP_BYTE_COUNTS = 279
    const val X_RESOLUTION = 282
    const val Y_RESOLUTION = 283
    const val PLANAR_CONFIG = 284
    const val RESOLUTION_UNIT = 296
    const val SOFTWARE = 305
    const val PREDICTOR = 317
    const val TILE_WIDTH = 322
    const val TILE_LENGTH = 323
    const val TILE_OFFSETS = 324
    const val TILE_BYTE_COUNTS = 325
    const val SUB_IFDS = 330
    const val SAMPLE_FORMAT = 339
    const val CFA_REPEAT_PATTERN_DIM = 33421
    const val CFA_PATTERN = 33422
    const val EXPOSURE_TIME = 33434
    const val ISO = 34855
    const val DNG_VERSION = 50706
    const val UNIQUE_CAMERA_MODEL = 50708
    const val LINEARIZATION_TABLE = 50712
    const val BLACK_LEVEL_REPEAT_DIM = 50713
    const val BLACK_LEVEL = 50714
    const val BLACK_LEVEL_DELTA_H = 50715
    const val BLACK_LEVEL_DELTA_V = 50716
    const val WHITE_LEVEL = 50717
    const val DEFAULT_SCALE = 50718
    const val DEFAULT_CROP_ORIGIN = 50719
    const val DEFAULT_CROP_SIZE = 50720
    const val COLOR_MATRIX_1 = 50721
    const val COLOR_MATRIX_2 = 50722
    const val CAMERA_CALIBRATION_1 = 50723
    const val CAMERA_CALIBRATION_2 = 50724
    const val ANALOG_BALANCE = 50727
    const val AS_SHOT_NEUTRAL = 50728
    const val AS_SHOT_WHITE_XY = 50729
    const val BASELINE_EXPOSURE = 50730
    const val CALIBRATION_ILLUMINANT_1 = 50778
    const val CALIBRATION_ILLUMINANT_2 = 50779
    const val ACTIVE_AREA = 50829
    const val FORWARD_MATRIX_1 = 50964
    const val FORWARD_MATRIX_2 = 50965
    const val OPCODE_LIST_1 = 51008
    const val OPCODE_LIST_2 = 51009
    const val OPCODE_LIST_3 = 51022
    const val NOISE_PROFILE = 51041
}

object TiffType {
    const val BYTE = 1; const val ASCII = 2; const val SHORT = 3; const val LONG = 4; const val RATIONAL = 5
    const val SBYTE = 6; const val UNDEFINED = 7; const val SSHORT = 8; const val SLONG = 9; const val SRATIONAL = 10
    const val FLOAT = 11; const val DOUBLE = 12

    fun size(t: Int) = when (t) { BYTE, ASCII, SBYTE, UNDEFINED -> 1; SHORT, SSHORT -> 2; LONG, SLONG, FLOAT -> 4; RATIONAL, SRATIONAL, DOUBLE -> 8; else -> 1 }
}

/** A tag to write. Values are stored as given; helpers build the common types. */
class TagValue(val tag: Int, val type: Int, val count: Int, val bytes: ByteArray) {
    companion object {
        private fun le(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
        fun shorts(tag: Int, vararg v: Int) = TagValue(tag, TiffType.SHORT, v.size, le(v.size * 2).apply { v.forEach { putShort(it.toShort()) } }.array())
        fun longs(tag: Int, vararg v: Long) = TagValue(tag, TiffType.LONG, v.size, le(v.size * 4).apply { v.forEach { putInt(it.toInt()) } }.array())
        fun bytes(tag: Int, vararg v: Int) = TagValue(tag, TiffType.BYTE, v.size, ByteArray(v.size) { v[it].toByte() })
        fun ascii(tag: Int, s: String): TagValue { val b = (s + "\u0000").toByteArray(Charsets.UTF_8); return TagValue(tag, TiffType.ASCII, b.size, b) }
        fun rationals(tag: Int, vararg v: Double) = TagValue(tag, TiffType.RATIONAL, v.size, le(v.size * 8).apply {
            v.forEach { x -> val d = 1_000_000L; putInt((x * d).toLong().coerceIn(0, 0xFFFFFFFFL).toInt()); putInt(d.toInt()) }
        }.array())
        fun srationals(tag: Int, vararg v: Double) = TagValue(tag, TiffType.SRATIONAL, v.size, le(v.size * 8).apply {
            v.forEach { x -> val d = 1_000_000; putInt((x * d).toLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()); putInt(d) }
        }.array())
        fun doubles(tag: Int, vararg v: Double) = TagValue(tag, TiffType.DOUBLE, v.size, le(v.size * 8).apply { v.forEach { putDouble(it) } }.array())
    }
}

/**
 * Streaming TIFF writer (little endian). Image data goes out strip by strip as it is produced, so
 * any size fits in memory; IFDs are written at the end and the header is patched (needs a
 * seekable channel: a file, or a MediaStore descriptor opened "rw").
 */
class TiffWriter(private val ch: FileChannel) {
    private var pos = 8L

    init {
        ch.position(0)
        val h = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        h.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(0)
        h.flip(); ch.write(h, 0)
    }

    /** One image (strips) being written. */
    inner class Image(
        val width: Int, val height: Int, val samples: Int, val bits: Int,
        val compression: Int = 8, val rowsPerStrip: Int = 64, val predictor: Int = 1,
    ) {
        internal val offsets = ArrayList<Long>()
        internal val counts = ArrayList<Long>()
        private val deflater = Deflater(6)

        /** [raw]: uncompressed samples (little endian for 16 bit), one strip of [rows] rows. */
        fun writeStrip(raw: ByteArray) {
            val data = when (compression) {
                1 -> raw
                8 -> {
                    if (predictor == 2) horizontalDiff(raw)
                    deflater.reset(); deflater.setInput(raw); deflater.finish()
                    val out = ByteArrayOutputStream(raw.size / 2 + 64)
                    val buf = ByteArray(1 shl 16)
                    while (!deflater.finished()) { val n = deflater.deflate(buf); out.write(buf, 0, n) }
                    out.toByteArray()
                }
                else -> error("compressão $compression não suportada na escrita")
            }
            offsets += pos; counts += data.size.toLong()
            ch.write(ByteBuffer.wrap(data), pos)
            pos += data.size
            if (pos % 2 == 1L) { ch.write(ByteBuffer.wrap(byteArrayOf(0)), pos); pos++ }
        }

        /** Writes an already-encoded strip (e.g. Lossless JPEG, compression 7). */
        fun writeEncoded(data: ByteArray) {
            offsets += pos; counts += data.size.toLong()
            ch.write(ByteBuffer.wrap(data), pos)
            pos += data.size
            if (pos % 2 == 1L) { ch.write(ByteBuffer.wrap(byteArrayOf(0)), pos); pos++ }
        }

        private fun horizontalDiff(raw: ByteArray) {
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val rowSamples = width * samples
            if (bits == 16) {
                val rows = raw.size / (rowSamples * 2)
                for (r in 0 until rows) for (i in rowSamples - 1 downTo samples) {
                    val p = (r * rowSamples + i) * 2; val q = p - samples * 2
                    bb.putShort(p, (bb.getShort(p) - bb.getShort(q)).toShort())
                }
            } else {
                val rows = raw.size / rowSamples
                for (r in 0 until rows) for (i in rowSamples - 1 downTo samples) {
                    val p = r * rowSamples + i; raw[p] = (raw[p] - raw[p - samples]).toByte()
                }
            }
        }

        fun close() = deflater.end()

        fun baseTags(): List<TagValue> = buildList {
            add(TagValue.longs(TiffTag.IMAGE_WIDTH, width.toLong()))
            add(TagValue.longs(TiffTag.IMAGE_LENGTH, height.toLong()))
            add(TagValue.shorts(TiffTag.BITS_PER_SAMPLE, *IntArray(samples) { bits }))
            add(TagValue.shorts(TiffTag.COMPRESSION, compression))
            add(TagValue.shorts(TiffTag.SAMPLES_PER_PIXEL, samples))
            add(TagValue.longs(TiffTag.ROWS_PER_STRIP, rowsPerStrip.toLong()))
            add(TagValue.longs(TiffTag.STRIP_OFFSETS, *offsets.toLongArray()))
            add(TagValue.longs(TiffTag.STRIP_BYTE_COUNTS, *counts.toLongArray()))
            add(TagValue.shorts(TiffTag.PLANAR_CONFIG, 1))
            if (predictor != 1) add(TagValue.shorts(TiffTag.PREDICTOR, predictor))
        }
    }

    fun image(width: Int, height: Int, samples: Int, bits: Int, compression: Int = 8, rowsPerStrip: Int = 64, predictor: Int = 1) =
        Image(width, height, samples, bits, compression, rowsPerStrip, predictor)

    /** Writes IFD0 (with [ifd0Tags]) and optionally one SubIFD; patches the header. */
    fun finish(ifd0Tags: List<TagValue>, subIfdTags: List<TagValue>? = null) {
        var subOffset = 0L
        if (subIfdTags != null) subOffset = writeIfd(subIfdTags, 0)
        val tags = if (subIfdTags != null) ifd0Tags + TagValue.longs(TiffTag.SUB_IFDS, subOffset) else ifd0Tags
        // the SubIFD offset is known now; IFD0 goes last
        val ifd0 = writeIfd(tags, 0)
        val h = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(ifd0.toInt()); h.flip()
        ch.write(h, 4)
        ch.force(false)
    }

    private fun writeIfd(tags0: List<TagValue>, next: Long): Long {
        val tags = tags0.sortedBy { it.tag }
        val ifdPos = pos
        val ifdSize = 2 + tags.size * 12 + 4
        var extra = ifdPos + ifdSize
        val head = ByteBuffer.allocate(ifdSize).order(ByteOrder.LITTLE_ENDIAN)
        val extras = ArrayList<Pair<Long, ByteArray>>()
        head.putShort(tags.size.toShort())
        for (t in tags) {
            head.putShort(t.tag.toShort()).putShort(t.type.toShort()).putInt(t.count)
            if (t.bytes.size <= 4) {
                val v = t.bytes.copyOf(4); head.put(v)
            } else {
                if (extra % 2 == 1L) extra++
                head.putInt(extra.toInt())
                extras += extra to t.bytes
                extra += t.bytes.size
            }
        }
        head.putInt(next.toInt())
        head.flip()
        ch.write(head, ifdPos)
        for ((p, b) in extras) ch.write(ByteBuffer.wrap(b), p)
        pos = extra + (extra % 2)
        return ifdPos
    }
}

/** One tag as read from a file. */
class TiffEntry(val tag: Int, val type: Int, val count: Int, private val raw: ByteBuffer) {
    private fun at(i: Int): Double = when (type) {
        TiffType.BYTE, TiffType.UNDEFINED -> (raw.get(i).toInt() and 0xff).toDouble()
        TiffType.SBYTE -> raw.get(i).toDouble()
        TiffType.SHORT -> (raw.getShort(i * 2).toInt() and 0xffff).toDouble()
        TiffType.SSHORT -> raw.getShort(i * 2).toDouble()
        TiffType.LONG -> (raw.getInt(i * 4).toLong() and 0xFFFFFFFFL).toDouble()
        TiffType.SLONG -> raw.getInt(i * 4).toDouble()
        TiffType.RATIONAL -> { val n = raw.getInt(i * 8).toLong() and 0xFFFFFFFFL; val d = raw.getInt(i * 8 + 4).toLong() and 0xFFFFFFFFL; if (d == 0L) 0.0 else n.toDouble() / d }
        TiffType.SRATIONAL -> { val n = raw.getInt(i * 8); val d = raw.getInt(i * 8 + 4); if (d == 0) 0.0 else n.toDouble() / d }
        TiffType.FLOAT -> raw.getFloat(i * 4).toDouble()
        TiffType.DOUBLE -> raw.getDouble(i * 8)
        else -> 0.0
    }

    fun doubles(): DoubleArray = DoubleArray(count) { at(it) }
    fun ints(): IntArray = IntArray(count) { at(it).toInt() }
    fun longs(): LongArray = LongArray(count) { at(it).toLong() }
    fun int(): Int = at(0).toInt()
    fun double(): Double = at(0)
    fun string(): String { val b = ByteArray(count) { raw.get(it) }; return String(b, Charsets.UTF_8).trimEnd('\u0000').trim() }
    fun bytes(): ByteArray = ByteArray(count * TiffType.size(type)) { raw.get(it) }
}

class TiffIfd(val entries: Map<Int, TiffEntry>, val subIfds: List<TiffIfd>) {
    operator fun get(tag: Int): TiffEntry? = entries[tag]
    fun int(tag: Int, def: Int = 0) = entries[tag]?.int() ?: def
    val width get() = int(TiffTag.IMAGE_WIDTH)
    val height get() = int(TiffTag.IMAGE_LENGTH)
    val compression get() = int(TiffTag.COMPRESSION, 1)
    val photometric get() = int(TiffTag.PHOTOMETRIC, -1)
    val samplesPerPixel get() = int(TiffTag.SAMPLES_PER_PIXEL, 1)
    val bitsPerSample get() = entries[TiffTag.BITS_PER_SAMPLE]?.ints()?.firstOrNull() ?: 1
    val isPrimary get() = int(TiffTag.NEW_SUBFILE_TYPE, 0) == 0
}

class TiffFormatException(msg: String) : Exception(msg)

/** Largest image the readers accept: 600 M samples (a 200 MP RGB file), above that the file is treated as corrupt (P5.1). */
const val MAX_SAMPLES = 600_000_000L

/**
 * Runs a reader step and turns any unexpected failure of a corrupt file (overflow, index, bad
 * Deflate data...) into a [TiffFormatException] with a message (P5.1, found by FuzzImageTest).
 */
internal inline fun <T> guarded(what: String, block: () -> T): T = try {
    block()
} catch (e: TiffFormatException) { throw e } catch (e: DngUnsupported) { throw e } catch (e: java.util.zip.DataFormatException) {
    throw TiffFormatException("$what: dados comprimidos corrompidos")
} catch (e: RuntimeException) {
    throw TiffFormatException("$what: arquivo corrompido (${e.javaClass.simpleName})")
}

/** TIFF reader over a seekable channel (file or content descriptor). Handles II and MM. */
class TiffReader(private val ch: FileChannel) {
    private lateinit var order: ByteOrder
    lateinit var ifds: List<TiffIfd>
        private set

    init { guarded("TIFF") { parseHeader() } }

    private fun parseHeader() {
        val h = read(0, 8)
        order = when {
            h.get(0) == 'I'.code.toByte() && h.get(1) == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
            h.get(0) == 'M'.code.toByte() && h.get(1) == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
            else -> throw TiffFormatException("não é TIFF/DNG")
        }
        h.order(order)
        if (h.getShort(2).toInt() != 42) throw TiffFormatException("não é TIFF/DNG (42)")
        val list = ArrayList<TiffIfd>()
        var off = h.getInt(4).toLong() and 0xFFFFFFFFL
        var guard = 0
        while (off != 0L && guard++ < 64) {
            val (ifd, next) = readIfd(off, 0)
            list += ifd
            off = next
        }
        ifds = list
    }

    // assigned once by parseHeader()
    final override fun toString() = "TiffReader(${ifds.size} IFD)"

    private fun read(pos: Long, n: Int): ByteBuffer {
        if (n < 0 || pos < 0 || pos + n > ch.size()) throw TiffFormatException("dados fora do arquivo")
        val b = ByteBuffer.allocate(n)
        var p = pos
        while (b.hasRemaining()) { val r = ch.read(b, p); if (r <= 0) throw TiffFormatException("arquivo truncado"); p += r }
        b.flip()
        return b
    }

    private fun readIfd(off: Long, depth: Int): Pair<TiffIfd, Long> {
        val n = read(off, 2).order(order).getShort(0).toInt() and 0xffff
        if (n == 0 || n > 4096) throw TiffFormatException("IFD inválido")
        val b = read(off + 2, n * 12 + 4).order(order)
        val entries = HashMap<Int, TiffEntry>()
        for (i in 0 until n) {
            val p = i * 12
            val tag = b.getShort(p).toInt() and 0xffff
            val type = b.getShort(p + 2).toInt() and 0xffff
            val count = b.getInt(p + 4)
            val size = TiffType.size(type).toLong() * (count.toLong() and 0xFFFFFFFFL)
            if (size > 64L * 1024 * 1024 || count < 0) continue
            val data = if (size <= 4) {
                val v = ByteBuffer.allocate(4); for (k in 0 until 4) v.put(b.get(p + 8 + k)); v.flip(); v
            } else read(b.getInt(p + 8).toLong() and 0xFFFFFFFFL, size.toInt())
            entries[tag] = TiffEntry(tag, type, count, data.order(order))
        }
        val next = b.getInt(n * 12).toLong() and 0xFFFFFFFFL
        val subs = if (depth < 2) entries[TiffTag.SUB_IFDS]?.longs()?.toList()?.mapNotNull { runCatching { readIfd(it, depth + 1).first }.getOrNull() } ?: emptyList() else emptyList()
        return TiffIfd(entries, subs) to next
    }

    val byteOrder: ByteOrder get() = order

    fun allIfds(): List<TiffIfd> {
        val out = ArrayList<TiffIfd>()
        fun walk(i: TiffIfd) { out += i; i.subIfds.forEach(::walk) }
        ifds.forEach(::walk)
        return out
    }

    /**
     * Decodes the whole image of [ifd] into 16-bit samples (row-major, interleaved), handling strips
     * or tiles, uncompressed (8/16/packed bits), Deflate (+predictor 2) and Lossless JPEG.
     */
    fun readSamples(ifd: TiffIfd): ShortArray = readRows(ifd, 0, ifd.height)

    /**
     * Decodes only rows [y0, y0 + rows) (P1.5): just the strips or tiles that cross the band are
     * read, so a 100 MP TIFF is processed in bands with bounded memory.
     */
    fun readRows(ifd: TiffIfd, y0: Int, rows: Int): ShortArray = guarded("TIFF") { readRowsUnguarded(ifd, y0, rows) }

    private fun readRowsUnguarded(ifd: TiffIfd, y0: Int, rows: Int): ShortArray {
        val w = ifd.width; val h = ifd.height; val spp = ifd.samplesPerPixel; val bps = ifd.bitsPerSample
        if (w <= 0 || h <= 0) throw TiffFormatException("dimensões inválidas")
        val y1 = minOf(h, y0 + rows)
        if (y0 < 0 || y1 <= y0) throw TiffFormatException("faixa inválida $y0+$rows")
        if (spp !in 1..16 || bps !in 1..32 || w.toLong() * (y1 - y0) * spp > MAX_SAMPLES) throw TiffFormatException("imagem grande demais ou inválida")
        val out = ShortArray(Math.multiplyExact(Math.multiplyExact(w, y1 - y0), spp))
        val tiled = ifd[TiffTag.TILE_OFFSETS] != null
        val tw = if (tiled) ifd.int(TiffTag.TILE_WIDTH) else w
        val th = if (tiled) ifd.int(TiffTag.TILE_LENGTH) else ifd.int(TiffTag.ROWS_PER_STRIP, h).coerceAtMost(h)
        if (tw <= 0 || th <= 0) throw TiffFormatException("bloco inválido")
        val offsets = (if (tiled) ifd[TiffTag.TILE_OFFSETS] else ifd[TiffTag.STRIP_OFFSETS])?.longs() ?: throw TiffFormatException("sem dados")
        val counts = (if (tiled) ifd[TiffTag.TILE_BYTE_COUNTS] else ifd[TiffTag.STRIP_BYTE_COUNTS])?.longs() ?: throw TiffFormatException("sem tamanhos")
        if (counts.size < offsets.size) throw TiffFormatException("tamanhos incompletos")
        val across = (w + tw - 1) / tw
        val predictor = ifd.int(TiffTag.PREDICTOR, 1)
        for (k in offsets.indices) {
            val tx = (k % across) * tw; val ty = (k / across) * th
            if (ty >= y1 || ty + th <= y0) continue
            val bytes = read(offsets[k], counts[k].toInt()).array()
            val blockW = tw; val blockH = if (tiled) th else minOf(th, h - ty)
            val samples: ShortArray = when (ifd.compression) {
                1 -> unpack(bytes, blockW * spp, blockH, bps)
                8, 32946 -> {
                    val inf = Inflater(); inf.setInput(bytes)
                    val needL = blockW.toLong() * blockH * spp * ((bps + 7) / 8)
                    if (needL > MAX_SAMPLES * 2) throw TiffFormatException("bloco grande demais")
                    val need = needL.toInt()
                    val buf = ByteArray(need); var got = 0
                    while (got < need && !inf.finished()) { val r = inf.inflate(buf, got, need - got); if (r == 0 && inf.needsInput()) break; got += r }
                    inf.end()
                    val s = unpack(buf, blockW * spp, blockH, bps)
                    if (predictor == 2) for (r in 0 until blockH) for (i in spp until blockW * spp) {
                        val p = r * blockW * spp + i; s[p] = (s[p] + s[p - spp]).toShort()
                    }
                    s
                }
                7 -> Lj92.decode(bytes).let { j ->
                    if (j.samples.size < blockW * blockH * spp) throw TiffFormatException("JPEG sem perdas menor que o bloco")
                    j.samples
                }
                else -> throw TiffFormatException("compressão ${ifd.compression} não suportada")
            }
            // copy the block rows that fall inside the band (clip at the right/bottom edges)
            for (r in 0 until blockH) {
                val y = ty + r; if (y >= y1) break
                if (y < y0) continue
                val n = minOf(blockW, w - tx) * spp
                System.arraycopy(samples, r * blockW * spp, out, ((y - y0) * w + tx) * spp, n)
            }
        }
        return out
    }

    private fun unpack(b: ByteArray, rowSamples: Int, rows: Int, bps: Int): ShortArray {
        val s = ShortArray(rowSamples * rows)
        when (bps) {
            16 -> { val bb = ByteBuffer.wrap(b).order(order); for (i in s.indices) if (i * 2 + 1 < b.size) s[i] = bb.getShort(i * 2) }
            8 -> for (i in s.indices) if (i < b.size) s[i] = (b[i].toInt() and 0xff).toShort()
            else -> {
                // packed MSB-first bit fields (10/12/14 bit), each row starts on a byte boundary
                val rowBytes = (rowSamples * bps + 7) / 8
                for (r in 0 until rows) {
                    var bit = r.toLong() * rowBytes * 8
                    for (i in 0 until rowSamples) {
                        var v = 0
                        for (k in 0 until bps) {
                            val byte = (bit shr 3).toInt()
                            val bv = if (byte < b.size) (b[byte].toInt() shr (7 - (bit and 7).toInt())) and 1 else 0
                            v = (v shl 1) or bv; bit++
                        }
                        s[r * rowSamples + i] = v.toShort()
                    }
                }
            }
        }
        return s
    }
}
