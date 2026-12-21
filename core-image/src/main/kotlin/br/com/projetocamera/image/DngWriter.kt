package br.com.projetocamera.image

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Minimal DNG 1.4 writer for CFA (Bayer) 16-bit data: used by tests to build synthetic DNG files. */
object DngWriter {
    fun write(ch: FileChannel, raw: RawImage, description: String = "ProjetoCamera", compression: Int = 8) {
        require(raw.isBayer)
        val w = TiffWriter(ch)
        val rps = 64
        val img = w.image(raw.width, raw.height, 1, 16, compression = compression, rowsPerStrip = rps)
        val bb = ByteBuffer.allocate(raw.width * rps * 2).order(ByteOrder.LITTLE_ENDIAN)
        var y = 0
        while (y < raw.height) {
            val rows = minOf(rps, raw.height - y)
            bb.clear()
            for (i in y * raw.width until (y + rows) * raw.width) bb.putShort(raw.samples[i])
            img.writeStrip(bb.array().copyOf(rows * raw.width * 2))
            y += rows
        }
        img.close()
        val c = raw.color
        val uniformBlack = raw.black.all { it == raw.black[0] }
        fun m(tag: Int, mm: br.com.projetocamera.color.Mat3?) = mm?.let { TagValue.srationals(tag, *it.toList().flatten().toDoubleArray()) }
        val tags = img.baseTags() + listOfNotNull(
            TagValue.longs(TiffTag.NEW_SUBFILE_TYPE, 0),
            TagValue.shorts(TiffTag.PHOTOMETRIC, 32803),
            TagValue.ascii(TiffTag.MAKE, raw.make.ifBlank { "ProjetoCamera" }),
            TagValue.ascii(TiffTag.MODEL, raw.model.ifBlank { "ProjetoCamera" }),
            TagValue.ascii(TiffTag.IMAGE_DESCRIPTION, description),
            TagValue.ascii(TiffTag.SOFTWARE, "ProjetoCamera"),
            TagValue.shorts(TiffTag.ORIENTATION, raw.orientation),
            TagValue.shorts(TiffTag.CFA_REPEAT_PATTERN_DIM, 2, 2),
            TagValue.bytes(TiffTag.CFA_PATTERN, *raw.cfa),
            TagValue.bytes(TiffTag.DNG_VERSION, 1, 4, 0, 0),
            TagValue.ascii(TiffTag.UNIQUE_CAMERA_MODEL, (raw.make + " " + raw.model).trim().ifBlank { "ProjetoCamera" }),
            if (uniformBlack) TagValue.longs(TiffTag.BLACK_LEVEL, raw.black[0].toLong()) else TagValue.rationals(TiffTag.BLACK_LEVEL, *raw.black),
            if (uniformBlack) null else TagValue.shorts(TiffTag.BLACK_LEVEL_REPEAT_DIM, 2, 2),
            TagValue.longs(TiffTag.WHITE_LEVEL, raw.white.toLong()),
            m(TiffTag.COLOR_MATRIX_1, c.colorMatrix1), m(TiffTag.COLOR_MATRIX_2, c.colorMatrix2),
            m(TiffTag.FORWARD_MATRIX_1, c.forwardMatrix1), m(TiffTag.FORWARD_MATRIX_2, c.forwardMatrix2),
            TagValue.shorts(TiffTag.CALIBRATION_ILLUMINANT_1, c.illuminant1),
            if (c.colorMatrix2 != null && c.illuminant2 != 0) TagValue.shorts(TiffTag.CALIBRATION_ILLUMINANT_2, c.illuminant2) else null,
            c.asShotNeutral?.let { TagValue.rationals(TiffTag.AS_SHOT_NEUTRAL, *it) },
            TagValue.srationals(TiffTag.BASELINE_EXPOSURE, c.baselineExposure),
            raw.noise?.let { TagValue.doubles(TiffTag.NOISE_PROFILE, *it) },
        )
        w.finish(tags)
    }
}
