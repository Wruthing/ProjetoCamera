package br.com.projetocamera.image

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** In-place edits of a TIFF/DNG file (v4 P2.6). */
object TiffEdit {
    const val GPS_INFO = 34853

    /**
     * Removes the location of a DNG/TIFF copy: every value of the GPS IFD (including the
     * coordinates stored outside the entries) is overwritten with zeros and the IFD becomes empty.
     * Returns true when there was a GPS block. Image data and every other tag are untouched.
     */
    fun stripGps(ch: FileChannel): Boolean {
        val head = read(ch, 0, 8)
        val order = when (head.getShort(0).toInt()) { 0x4949 -> ByteOrder.LITTLE_ENDIAN; 0x4D4D -> ByteOrder.BIG_ENDIAN; else -> throw TiffFormatException("não é TIFF") }
        head.order(order)
        var ifd = head.getInt(4).toLong() and 0xffffffffL
        val seen = HashSet<Long>()
        var found = false
        while (ifd != 0L && ifd < ch.size() && seen.add(ifd)) {
            val n = read(ch, ifd, 2).order(order).getShort(0).toInt() and 0xffff
            val entries = read(ch, ifd + 2, n * 12 + 4).order(order)
            for (k in 0 until n) {
                val tag = entries.getShort(k * 12).toInt() and 0xffff
                if (tag == GPS_INFO) {
                    val gps = entries.getInt(k * 12 + 8).toLong() and 0xffffffffL
                    clearIfd(ch, gps, order); found = true
                }
            }
            ifd = entries.getInt(n * 12).toLong() and 0xffffffffL
        }
        return found
    }

    private fun clearIfd(ch: FileChannel, at: Long, order: ByteOrder) {
        if (at <= 0 || at + 2 > ch.size()) return
        val n = read(ch, at, 2).order(order).getShort(0).toInt() and 0xffff
        if (at + 2 + n * 12L + 4 > ch.size()) throw TiffFormatException("IFD de GPS truncado")
        val e = read(ch, at + 2, n * 12).order(order)
        for (k in 0 until n) {
            val type = e.getShort(k * 12 + 2).toInt() and 0xffff
            val count = e.getInt(k * 12 + 4).toLong() and 0xffffffffL
            val bytes = count * TiffType.size(type)
            if (bytes > 4) {
                val off = e.getInt(k * 12 + 8).toLong() and 0xffffffffL
                if (off + bytes <= ch.size()) ch.write(ByteBuffer.allocate(bytes.toInt()), off)
            }
        }
        // entries (and the next-IFD pointer) to zero; count 0 = empty IFD
        ch.write(ByteBuffer.allocate(2 + n * 12 + 4), at)
    }

    private fun read(ch: FileChannel, at: Long, n: Int): ByteBuffer {
        val b = ByteBuffer.allocate(n)
        var p = 0
        while (p < n) { val r = ch.read(b, at + p); if (r <= 0) throw TiffFormatException("arquivo truncado"); p += r }
        b.flip(); return b
    }
}
