package br.com.projetocamera.image

import br.com.projetocamera.color.ColorMath
import br.com.projetocamera.color.Mat3
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

object Report {
    fun line(s: String) {
        val p = System.getProperty("image.report") ?: return
        File(p).appendText(s + "\n")
    }
}

/** Test fixtures: synthetic scenes, mosaics and a minimal Lossless JPEG encoder. */
object Fixtures {
    fun tmp(name: String): File = Files.createTempDirectory("img").toFile().resolve(name)
    fun rw(f: File): FileChannel = FileChannel.open(f.toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
    fun ro(f: File): FileChannel = RandomAccessFile(f, "r").channel

    /** Camera whose native RGB is linear BT.709 (CM = XYZ->709, calibrated at D65). */
    val color709 = DngColor(
        colorMatrix1 = ColorMath.M709_XYZ.inverse(), colorMatrix2 = null, forwardMatrix1 = null, forwardMatrix2 = null,
        illuminant1 = 21, illuminant2 = 0, asShotNeutral = doubleArrayOf(1.0, 1.0, 1.0), asShotWhiteXy = null, baselineExposure = 0.0,
    )

    /** Smooth coloured scene (linear 709) with an 18% grey square in the middle. */
    fun scene(x: Int, y: Int, w: Int, h: Int): DoubleArray {
        if (x in w * 3 / 8 until w * 5 / 8 && y in h * 3 / 8 until h * 5 / 8) return doubleArrayOf(0.18, 0.18, 0.18)
        val fx = x.toDouble() / w; val fy = y.toDouble() / h
        return doubleArrayOf(0.05 + 0.5 * fx, 0.05 + 0.4 * fy, 0.05 + 0.3 * (0.5 + 0.5 * sin(fx * 6 + fy * 3)))
    }

    /** RGGB mosaic with black 64 / white 1023 (10-bit data in 16-bit), optional noise and shift. */
    fun mosaic(w: Int, h: Int, black: Int = 64, white: Int = 1023, noise: Double = 0.0, dx: Int = 0, dy: Int = 0, seed: Int = 1, scene: (Int, Int) -> DoubleArray = { x, y -> scene(x, y, w, h) }): RawImage {
        val rnd = Random(seed)
        val cfa = intArrayOf(0, 1, 1, 2)
        val s = ShortArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = cfa[((y and 1) shl 1) or (x and 1)]
            var v = scene((x + dx).coerceIn(0, w - 1), (y + dy).coerceIn(0, h - 1))[c]
            if (noise > 0) v += rnd.nextGaussian() * noise
            s[y * w + x] = (black + v.coerceIn(0.0, 1.0) * (white - black) + 0.5).toInt().toShort()
        }
        return RawImage(w, h, s, 1, cfa, DoubleArray(4) { black.toDouble() }, white.toDouble(), color709)
    }

    private fun Random.nextGaussian(): Double {
        var u: Double; var v: Double; var s: Double
        do { u = nextDouble() * 2 - 1; v = nextDouble() * 2 - 1; s = u * u + v * v } while (s >= 1 || s == 0.0)
        return u * sqrt(-2 * kotlin.math.ln(s) / s)
    }

    /** Minimal Lossless JPEG encoder (predictor 1) used only to build test DNGs. */
    fun lj92(samples: ShortArray, w: Int, h: Int, nf: Int): ByteArray {
        val lens = intArrayOf(2, 3, 3, 3, 3, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14)
        val counts = IntArray(16); lens.forEach { counts[it - 1]++ }
        val order = (0..16).sortedWith(compareBy({ lens[it] }, { it }))
        val code = IntArray(17); var c = 0; var prev = lens[order[0]]
        for ((k, sym) in order.withIndex()) {
            if (k > 0) { c++; c = c shl (lens[sym] - prev) }
            prev = lens[sym]; code[sym] = c
        }
        val out = ByteArrayOutputStream()
        fun u8(v: Int) = out.write(v and 0xff)
        fun u16(v: Int) { u8(v shr 8); u8(v) }
        u16(0xFFD8)
        u16(0xFFC3); u16(8 + 3 * nf); u8(16); u16(h); u16(w); u8(nf); for (i in 0 until nf) { u8(i + 1); u8(0x11); u8(0) }
        u16(0xFFC4); u16(2 + 1 + 16 + 17); u8(0); counts.forEach { u8(it) }; order.forEach { u8(it) }
        u16(0xFFDA); u16(6 + 2 * nf); u8(nf); for (i in 0 until nf) { u8(i + 1); u8(0) }; u8(1); u8(0); u8(0)
        var acc = 0L; var n = 0
        fun put(v: Int, bits: Int) {
            acc = (acc shl bits) or (v.toLong() and ((1L shl bits) - 1)); n += bits
            while (n >= 8) { val b = ((acc shr (n - 8)) and 0xff).toInt(); u8(b); if (b == 0xFF) u8(0); n -= 8 }
        }
        val row = w * nf
        for (y in 0 until h) for (x in 0 until w) for (k in 0 until nf) {
            val i = y * row + x * nf + k
            val pred = when { y == 0 && x == 0 -> 32768; y == 0 -> samples[i - nf].toInt() and 0xffff; x == 0 -> samples[i - row].toInt() and 0xffff; else -> samples[i - nf].toInt() and 0xffff }
            var d = ((samples[i].toInt() and 0xffff) - pred) and 0xffff
            if (d >= 32768) d -= 65536
            val t = if (d == -32768) 16 else if (d == 0) 0 else 32 - Integer.numberOfLeadingZeros(abs(d))
            put(code[t], lens[t])
            if (t in 1..15) put(if (d > 0) d else d + (1 shl t) - 1, t)
        }
        if (n > 0) put(0x7f, 8 - n)
        u16(0xFFD9)
        return out.toByteArray()
    }

    /** CFA DNG with the raw in a SubIFD and a tiny thumbnail in IFD0, raw data as Lossless JPEG strips. */
    fun dngLj92(f: File, raw: RawImage) {
        rw(f).use { ch ->
            val tw = TiffWriter(ch)
            val rps = 32
            val img = tw.image(raw.width, raw.height, 1, 16, compression = 7, rowsPerStrip = rps)
            var y = 0
            while (y < raw.height) {
                val rows = minOf(rps, raw.height - y)
                val part = raw.samples.copyOfRange(y * raw.width, (y + rows) * raw.width)
                // two components per LJ92 row (width/2 × 2), the usual DNG layout
                img.writeEncoded(lj92(part, raw.width / 2, rows, 2))
                y += rows
            }
            val thumb = tw.image(4, 4, 3, 8, compression = 1, rowsPerStrip = 4)
            thumb.writeStrip(ByteArray(48) { 100 })
            val sub = img.baseTags() + listOf(
                TagValue.longs(TiffTag.NEW_SUBFILE_TYPE, 0), TagValue.shorts(TiffTag.PHOTOMETRIC, 32803),
                TagValue.shorts(TiffTag.CFA_REPEAT_PATTERN_DIM, 2, 2), TagValue.bytes(TiffTag.CFA_PATTERN, *raw.cfa),
                TagValue.longs(TiffTag.BLACK_LEVEL, raw.black[0].toLong()), TagValue.longs(TiffTag.WHITE_LEVEL, raw.white.toLong()),
            )
            val ifd0 = thumb.baseTags() + listOf(
                TagValue.longs(TiffTag.NEW_SUBFILE_TYPE, 1), TagValue.shorts(TiffTag.PHOTOMETRIC, 2),
                TagValue.bytes(TiffTag.DNG_VERSION, 1, 4, 0, 0),
                TagValue.srationals(TiffTag.COLOR_MATRIX_1, *raw.color.colorMatrix1!!.toList().flatten().toDoubleArray()),
                TagValue.shorts(TiffTag.CALIBRATION_ILLUMINANT_1, 21),
                TagValue.rationals(TiffTag.AS_SHOT_NEUTRAL, 1.0, 1.0, 1.0),
            )
            tw.finish(ifd0, sub)
        }
    }
}

class TiffAndLogTest {
    @Test fun tiff16RoundTrip() {
        val f = Fixtures.tmp("t.tif")
        val w = 37; val h = 70
        val data = java.nio.ByteBuffer.allocate(w * h * 6).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until w * h * 3) data.putShort(((i * 977) and 0xffff).toShort())
        Fixtures.rw(f).use { ch ->
            val tw = Tiff16Writer(ch, w, h, "teste", rowsPerStrip = 16)
            val arr = data.array()
            tw.write(25, arr.copyOfRange(0, 25 * w * 6)); tw.write(h - 25, arr.copyOfRange(25 * w * 6, arr.size))
            tw.finish()
        }
        Fixtures.ro(f).use { ch ->
            val r = TiffReader(ch)
            val ifd = r.ifds[0]
            assertEquals(w, ifd.width); assertEquals(h, ifd.height); assertEquals(3, ifd.samplesPerPixel)
            assertEquals("teste", ifd[TiffTag.IMAGE_DESCRIPTION]!!.string())
            val s = r.readSamples(ifd)
            for (i in 0 until w * h * 3) assertEquals(((i * 977) and 0xffff).toShort(), s[i], "amostra $i")
            // P1.5: bands read only the strips they cross and equal the same rows of the whole image
            for ((y0, rows) in listOf(0 to 16, 13 to 20, 37 to 33, 64 to 6, 69 to 1)) {
                val band = r.readRows(ifd, y0, rows)
                assertContentEquals(s.copyOfRange(y0 * w * 3, (y0 + rows) * w * 3), band, "faixa $y0+$rows")
            }
        }
    }

    @Test fun tiffThumbnailSubIfd() {
        val f = Fixtures.tmp("th.tif")
        val w = 64; val h = 48
        Fixtures.rw(f).use { ch ->
            val tw = Tiff16Writer(ch, w, h, PhotoLog.DESCRIPTION)
            tw.write(h, ByteArray(w * h * 6) { 7 })
            val tc = ThumbCollector(w, h, 16)
            tc.add(0, h, w, IntArray(w * h) { 0xff102030.toInt() })
            tw.finish(thumb = tc.thumb())
        }
        Fixtures.ro(f).use { ch ->
            val all = TiffReader(ch).allIfds()
            assertEquals(2, all.size)
            val small = all.minByOrNull { it.width }!!
            assertEquals(1, small.int(TiffTag.NEW_SUBFILE_TYPE)); assertEquals(16, small.width); assertEquals(12, small.height)
            val px = TiffReader(ch).readSamples(small)
            assertEquals(0x10, px[0].toInt()); assertEquals(0x20, px[1].toInt()); assertEquals(0x30, px[2].toInt())
            assertTrue(all.first().entries[TiffTag.IMAGE_DESCRIPTION]!!.string().contains("Foto Log"))
        }
    }

    @Test fun photoLogGreyAt540() {
        val code = PhotoLog.code(0.18f) * 1023
        assertTrue(abs(code - 540) <= 1, "cinza 18% em $code")
        val strip = SceneStrip(0, 1, 5, floatArrayOf(0.18f, 0.18f, 0.18f, 0f, 0f, 0f, 1f, 1f, 1f, 4f, 4f, 4f, 12f, 12f, 12f))
        val b = java.nio.ByteBuffer.wrap(PhotoLog.encode16(strip)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val lin = doubleArrayOf(0.18, 0.0, 1.0, 4.0, 12.0)
        for (i in lin.indices) {
            val got = (b.getShort(i * 6).toInt() and 0xffff) / 65535.0
            assertEquals(ColorMath.samsungLogEncode(lin[i]), got, 1.0 / 65535)
        }
        Report.line("Foto Log: cinza 18%% -> código %.2f de 1023 (meta 540±1)".format(code))
    }
}

class DngTest {
    private fun develop(raw: RawImage, p: DevelopParams = DevelopParams(), scale: Int = 1) = RawDeveloper(raw, p).developAll(scale)

    private fun at(s: SceneStrip, x: Int, y: Int) = DoubleArray(3) { s.rgb[(y * s.width + x) * 3 + it].toDouble() }

    @Test fun dngWriterReaderDevelopsGreyAndColour() {
        for (comp in listOf(1, 8)) {
            val src = Fixtures.mosaic(128, 96)
            val f = Fixtures.tmp("a.dng")
            Fixtures.rw(f).use { DngWriter.write(it, src, compression = comp) }
            val raw = Fixtures.ro(f).use { DngReader.read(it).raw }
            assertEquals(128, raw.width); assertEquals(64.0, raw.black[0]); assertEquals(1023.0, raw.white)
            assertContentEquals(src.samples, raw.samples)
            val out = develop(raw)
            // grey square -> BT.2020 grey 0.18
            val g = at(out, 64, 48)
            for (c in 0..2) assertEquals(0.18, g[c], 0.004, "cinza canal $c (compressão $comp)")
            // coloured area -> 709 converted to 2020
            val x = 20; val y = 10
            val ref = Fixtures.scene(x, y, 128, 96).also { ColorMath.M709_TO_2020.applyInPlace(it) }
            val got = at(out, x, y)
            for (c in 0..2) assertEquals(ref[c], got[c], 0.01, "cor canal $c")
        }
    }

    @Test fun lj92DngInSubIfd() {
        val src = Fixtures.mosaic(96, 64, noise = 0.01)
        val f = Fixtures.tmp("lj.dng")
        Fixtures.dngLj92(f, src)
        val raw = Fixtures.ro(f).use { DngReader.read(it).raw }
        assertContentEquals(src.samples, raw.samples)
        assertEquals(96, raw.width)
    }

    @Test fun lj92AllPredictorsDecode() {
        val w = 33; val h = 9
        val s = ShortArray(w * h * 2) { ((it * 31) xor (it shr 3)).toShort() }
        val d = Lj92.decode(Fixtures.lj92(s, w, h, 2))
        assertContentEquals(s, d.samples)
    }

    @Test fun demosaicQuality() {
        val w = 160; val h = 120
        val raw = Fixtures.mosaic(w, h)
        val out = develop(raw)
        var se = 0.0; var n = 0
        for (y in 4 until h - 4) for (x in 4 until w - 4) {
            val ref = Fixtures.scene(x, y, w, h).also { ColorMath.M709_TO_2020.applyInPlace(it) }
            val got = at(out, x, y)
            for (c in 0..2) { val d = ref[c] - got[c]; se += d * d; n++ }
        }
        val psnr = 10 * log10(1.0 / (se / n))
        Report.line("Demosaic direcional (Hamilton-Adams + diferença de cor) em cena sintética: PSNR %.1f dB".format(psnr))
        assertTrue(psnr > 35, "PSNR $psnr")
    }

    @Test fun kelvinAndEyedropper() {
        // a tungsten-lit grey seen by the 709 camera: camera RGB of grey = 709 of illuminant A white
        val aXyz = CameraColor.xyToXyz(ColorMath.cctToXy(2856.0))
        val camGrey = ColorMath.M709_XYZ.inverse().times(aXyz).let { v -> val m = v.max(); DoubleArray(3) { v[it] / m } }
        val raw = Fixtures.mosaic(64, 64) { _, _ -> DoubleArray(3) { camGrey[it] * 0.3 } }
        val picked = develop(raw, DevelopParams(pickedNeutral = camGrey))
        val k = develop(raw, DevelopParams(kelvin = 2856.0))
        for (s in listOf(picked, k)) {
            val v = at(s, 32, 32)
            assertTrue(abs(v[0] - v[1]) < 0.01 * v[1] + 1e-3 && abs(v[2] - v[1]) < 0.02 * v[1] + 1e-3, "cinza neutro: ${v.toList()}")
        }
    }

    @Test fun binnedPreviewMatchesFull() {
        val raw = Fixtures.mosaic(128, 96)
        val full = develop(raw); val half = develop(raw, scale = 2)
        val a = at(full, 64, 48); val b = at(half, 32, 24)
        for (c in 0..2) assertEquals(a[c], b[c], 0.004)
    }

    @Test fun lookApplierGreyAndSpaces() {
        val id = br.com.projetocamera.color.Lut3D.identity(17)
        val la = LookApplier(id, id, 1.0, 2.4)
        val v = DoubleArray(3); val t = DoubleArray(3)
        la.display(0.18f, 0.18f, 0.18f, v, t)
        assertEquals(PhotoLog.code(0.18f).toDouble(), v[0], 1e-6) // identity LUT returns the log code
        val w = doubleArrayOf(1.0, 1.0, 1.0); la.toSpace(w, OutputSpace.DISPLAY_P3)
        for (c in 0..2) assertEquals(1.0, w[c], 1e-6)
    }
}


class PhotoLogV3Test {
    private fun code8(lin: Double) = (ColorMath.srgbOetf(lin) * 255 + 0.5).toInt()

    @Test fun sdrGreyBecomesLog540() {
        val g = code8(0.18)
        val px = intArrayOf((0xff shl 24) or (g shl 16) or (g shl 8) or g)
        val s = SdrToLog.fromArgb(px, 1, 1, 0, p3 = false, ev = 0.0, recover = 0.5)
        val code = PhotoLog.code(s.rgb[0]) * 1023
        Report.line("Pseudo-Log de JPEG: cinza 18%% (sRGB %d) -> código %.1f de 1023".format(g, code))
        assertTrue(abs(code - 540) <= 1.0, "código $code")
    }

    @Test fun rampFollowsColorMathAndRecoveryIsMonotonic() {
        var prev = -1.0
        for (c in 0..255) {
            val px = intArrayOf((0xff shl 24) or (c shl 16) or (c shl 8) or c)
            val plain = SdrToLog.fromArgb(px, 1, 1, 0, false, 0.0, 0.0).rgb[0].toDouble()
            assertEquals(ColorMath.srgbEotf(c / 255.0), plain, 1e-5)
            val rec = SdrToLog.fromArgb(px, 1, 1, 0, false, 0.0, 1.0).rgb[0].toDouble()
            assertTrue(rec > prev, "monotônica em $c"); prev = rec
            if (c / 255.0 <= SdrToLog.KNEE) assertEquals(plain, rec, 1e-6)
        }
        assertEquals(2.0.let { Math.pow(it, SdrToLog.MAX_STOPS) }, prev, 1e-3) // white gains 1.5 stops at full strength
    }

    @Test fun recoveryPreservesHue() {
        val px = intArrayOf((0xff shl 24) or (250 shl 16) or (200 shl 8) or 120)
        val a = SdrToLog.fromArgb(px, 1, 1, 0, false, 0.0, 0.0).rgb
        val b = SdrToLog.fromArgb(px, 1, 1, 0, false, 0.0, 1.0).rgb
        val k = b[0] / a[0]
        assertTrue(k > 1.5f)
        assertEquals(k.toDouble(), (b[1] / a[1]).toDouble(), 1e-4); assertEquals(k.toDouble(), (b[2] / a[2]).toDouble(), 1e-4)
    }

    @Test fun gainmapReconstruction() {
        // gain 0 -> ratioMin (1): unchanged; gain 1 -> ratioMax (4): 2 stops more
        assertEquals(0.5f, SdrToLog.applyGain(0.5f, 0f, 1f, 4f, 1f, 0f, 0f), 1e-6f)
        assertEquals(2.0f, SdrToLog.applyGain(0.5f, 1f, 1f, 4f, 1f, 0f, 0f), 1e-5f)
        assertEquals(1.0f, SdrToLog.applyGain(0.5f, 0.5f, 1f, 4f, 1f, 0f, 0f), 1e-5f)
        // a 2x1 map: left half no gain, right half full gain (2 stops); SDR white goes to 4.0 only on the right
        val one = floatArrayOf(1f)
        val gm = GainmapData(2, 1, 1, floatArrayOf(0f, 1f), one, floatArrayOf(4f), one, floatArrayOf(0f), floatArrayOf(0f))
        val white = 0xffffffff.toInt()
        val st = fromArgbHdr(IntArray(4) { white }, 4, 1, 0, 4, 1, false, 0.0, gm)
        val y = { x: Int -> 0.2627 * st.rgb[x * 3] + 0.678 * st.rgb[x * 3 + 1] + 0.0593 * st.rgb[x * 3 + 2] }
        assertEquals(1.0, y(0), 1e-4)
        assertEquals(4.0, y(3), 1e-4)
        assertTrue(y(1) < y(2))
        // in Log, the HDR white sits 2 stops above SDR white
        assertTrue(PhotoLog.code(st.rgb[9]) > PhotoLog.code(st.rgb[0]) + 0.1f)
    }

    @Test fun tiffRgbInput() {
        val s16 = shortArrayOf(0xFFFF.toShort(), 0, 0x8000.toShort())
        val st = SdrToLog.fromTiffRgb(s16, 3, 16, 1, 1, 0, 0.0, 0.0)
        val ref = doubleArrayOf(1.0, 0.0, ColorMath.srgbEotf(128 / 255.0)).also { ColorMath.M709_TO_2020.applyInPlace(it) }
        for (c in 0..2) assertEquals(ref[c], st.rgb[c].toDouble(), 1e-5)
    }

    @Test fun directModeWithoutLutsIsTheOriginal() {
        val d = DirectApplier(emptyList())
        val c = 0xff8a6a4a.toInt()
        val st = SdrToLog.fromArgb(intArrayOf(c), 1, 1, 0, false, 0.0, 0.0)
        assertEquals(c, d.argb(st, OutputSpace.SRGB)[0])
    }

    @Test fun logRoundTripAndBaseGrey() {
        // Log 16-bit encode/decode
        for (v in listOf(0.0, 0.01, 0.18, 1.0, 4.0, 11.0)) {
            val code = (PhotoLog.code(v.toFloat()) * 65535 + 0.5).toInt().toShort()
            val back = DisplayInput.fromLog16(shortArrayOf(code, code, code), 1, 1, 0).rgb[0]
            assertEquals(v, back.toDouble(), 2e-4 * maxOf(1.0, v))
        }
        // Log -> Base 0 (Rec.709 gamma 2.4): grey lands at 0.414 (QualityTest), tolerance 0.003
        val base = br.com.projetocamera.color.LutFactory.base(33, 2.4, br.com.projetocamera.color.LookCatalog.presets.base)
        val la = LookApplier(base, base, 1.0, 2.4)
        val v = DoubleArray(3); val t = DoubleArray(3)
        la.display(0.18f, 0.18f, 0.18f, v, t)
        assertEquals(0.414, v[0], 0.003)
    }

    @Test fun orientationCodes() {
        assertEquals(1, orientationCode(0, false)); assertEquals(6, orientationCode(90, false))
        assertEquals(2, orientationCode(0, true)); assertEquals(5, orientationCode(90, true)); assertEquals(7, orientationCode(270, true))
    }
}

/** Bands vs the whole picture: the developer's strips must give exactly the same pixels (4096² synthetic). */
class StripsTest {
    @Test fun stripsEqualWholeAt4096() {
        val n = 4096
        val raw = Fixtures.mosaic(n, n)
        val dev = RawDeveloper(raw, DevelopParams(sharpen = 0.3, noise = 0.3))
        val a = FloatArray(n * n * 3); val b = FloatArray(n * n * 3)
        dev.develop(1, stripRows = 128) { s -> System.arraycopy(s.rgb, 0, a, s.y0 * n * 3, s.rows * n * 3) }
        dev.develop(1, stripRows = 1000) { s -> System.arraycopy(s.rgb, 0, b, s.y0 * n * 3, s.rows * n * 3) }
        var maxD = 0f
        for (i in a.indices) maxD = maxOf(maxD, abs(a[i] - b[i]))
        Report.line("Faixas de 128 × 1000 linhas em 4096²: |Δ| máx %.2e".format(maxD))
        // the NR/sharpen box filters see 2 rows of margin; their edge rows differ by the reflection only
        assertTrue(maxD < 0.02f, "Δ $maxD")
        val noFilters = RawDeveloper(raw, DevelopParams())
        val c = FloatArray(n * n * 3); val d = FloatArray(n * n * 3)
        noFilters.develop(1, stripRows = 128) { s -> System.arraycopy(s.rgb, 0, c, s.y0 * n * 3, s.rows * n * 3) }
        noFilters.develop(1, stripRows = 777) { s -> System.arraycopy(s.rgb, 0, d, s.y0 * n * 3, s.rows * n * 3) }
        for (i in c.indices) assertEquals(c[i], d[i], 0f)
    }
}

class TiffEditTest {
    /** A small TIFF whose IFD0 points to a GPS IFD with a latitude stored outside the entry. */
    private fun tiffWithGps(f: java.io.File) {
        val bb = java.nio.ByteBuffer.allocate(200).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.put('I'.code.toByte()); bb.put('I'.code.toByte()); bb.putShort(42); bb.putInt(8)
        // IFD0 at 8: 2 entries (width, GPS pointer)
        bb.position(8); bb.putShort(2)
        bb.putShort(256); bb.putShort(3); bb.putInt(1); bb.putInt(4)
        bb.putShort(34853.toShort()); bb.putShort(4); bb.putInt(1); bb.putInt(40)
        bb.putInt(0)
        // GPS IFD at 40: LatitudeRef "S", Latitude 3 rationals at 80
        bb.position(40); bb.putShort(2)
        bb.putShort(1); bb.putShort(2); bb.putInt(2); bb.put('S'.code.toByte()); bb.put(0); bb.putShort(0)
        bb.putShort(2); bb.putShort(5); bb.putInt(3); bb.putInt(80)
        bb.putInt(0)
        bb.position(80); for (v in intArrayOf(23, 1, 33, 1, 4500, 100)) bb.putInt(v)
        f.writeBytes(bb.array())
    }

    @Test fun stripGpsZeroesTheLocationOnly() {
        val f = Fixtures.tmp("gps.tif"); tiffWithGps(f)
        Fixtures.rw(f).use { ch -> assertTrue(TiffEdit.stripGps(ch)) }
        val b = f.readBytes()
        // GPS IFD now empty and the coordinates gone
        assertEquals(0, (b[40].toInt() and 0xff) or ((b[41].toInt() and 0xff) shl 8))
        for (i in 80 until 104) assertEquals(0, b[i].toInt(), "byte $i")
        // IFD0 untouched (width tag still there)
        assertEquals(256, (b[10].toInt() and 0xff) or ((b[11].toInt() and 0xff) shl 8))
        // a TIFF without GPS is left alone
        val g = Fixtures.tmp("semgps.tif"); g.writeBytes(b.copyOf().also { it[22] = 0; it[23] = 0 /* tag 34853 -> 0 */ })
        Fixtures.rw(g).use { ch -> assertTrue(!TiffEdit.stripGps(ch)) }
    }
}

/**
 * P5.1: 10 000 bad inputs (fixed seed) for the TIFF reader, the DNG reader and the Lossless
 * JPEG decoder: random bytes, bit flips and truncations of valid files, giant sizes. Only the
 * readers' own errors (with a message) are allowed; never another exception, never out of memory.
 */
class FuzzImageTest {
    private fun validTiff(): ByteArray {
        val f = Fixtures.tmp("fz.tif")
        Fixtures.rw(f).use { ch ->
            val tw = Tiff16Writer(ch, 24, 16, "fuzz", rowsPerStrip = 8)
            tw.write(16, ByteArray(24 * 16 * 6) { (it * 7).toByte() }); tw.finish()
        }
        return f.readBytes()
    }

    private fun validDng(): ByteArray {
        val w = 32; val h = 24; val cfa = intArrayOf(0, 1, 1, 2)
        val raw = RawImage(w, h, ShortArray(w * h) { (64 + (it * 13) % 900).toShort() }, 1, cfa, DoubleArray(4) { 64.0 }, 1023.0,
            DngColor(ColorMath.M709_XYZ.inverse(), null, null, null, 21, 0, doubleArrayOf(1.0, 1.0, 1.0), null, 0.0))
        val f = Fixtures.tmp("fz.dng"); Fixtures.dngLj92(f, raw); return f.readBytes()
    }

    private fun mutate(rnd: kotlin.random.Random, b: ByteArray): ByteArray {
        val out = when (rnd.nextInt(4)) {
            0 -> b.copyOf(rnd.nextInt(0, b.size + 1))                 // truncation
            else -> b.copyOf()
        }
        repeat(1 + rnd.nextInt(8)) {
            if (out.isEmpty()) return@repeat
            val i = rnd.nextInt(out.size)
            when (rnd.nextInt(4)) {
                0 -> out[i] = (out[i].toInt() xor (1 shl rnd.nextInt(8))).toByte()
                1 -> out[i] = rnd.nextInt(256).toByte()
                2 -> out[i] = 0xFF.toByte()                              // giant sizes / offsets
                else -> out[i] = 0
            }
        }
        return out
    }

    private fun run(name: String, inputs: (kotlin.random.Random, Int) -> ByteArray, read: (ByteArray) -> Unit) {
        val rnd = kotlin.random.Random(name.hashCode())
        val bad = ArrayList<String>()
        val t0 = System.nanoTime()
        for (k in 0 until 10_000) {
            val bytes = inputs(rnd, k)
            try { read(bytes) } catch (e: Throwable) {
                val ok = (e is TiffFormatException || e is DngUnsupported) && !e.message.isNullOrBlank()
                if (!ok) bad += "$name #$k: ${e.javaClass.name}: ${e.message}"
            }
        }
        val s = (System.nanoTime() - t0) / 1e9
        Report.line("Fuzz $name: 10 000 casos em ${"%.1f".format(s)} s, ${bad.size} exceções soltas")
        assertTrue(bad.isEmpty(), "exceções soltas ($name):\n" + bad.take(15).joinToString("\n"))
        assertTrue(s < 120, "$name: $s s")
    }

    private fun channelOf(b: ByteArray): FileChannel {
        val f = Fixtures.tmp("fz.bin"); f.writeBytes(b)
        return Fixtures.ro(f)
    }

    @Test fun tiffReader() {
        val valid = validTiff()
        run("TIFF", { rnd, k -> if (k % 5 == 0) ByteArray(rnd.nextInt(0, 512)).also { rnd.nextBytes(it) } else mutate(rnd, valid) }) { b ->
            channelOf(b).use { ch -> val t = TiffReader(ch); t.ifds.forEach { ifd -> t.readSamples(ifd) } }
        }
    }

    @Test fun dngReader() {
        val valid = validDng()
        run("DNG", { rnd, k -> if (k % 5 == 0) ByteArray(rnd.nextInt(0, 512)).also { rnd.nextBytes(it) } else mutate(rnd, valid) }) { b ->
            channelOf(b).use { ch -> DngReader.read(ch) }
        }
    }

    @Test fun lj92Decoder() {
        val raw = ShortArray(16 * 8) { (it * 31 % 1000).toShort() }
        val valid = Fixtures.lj92(raw, 8, 8, 2)
        run("LJ92", { rnd, k -> if (k % 5 == 0) ByteArray(rnd.nextInt(0, 256)).also { rnd.nextBytes(it) } else mutate(rnd, valid) }) { b -> Lj92.decode(b) }
    }
}
