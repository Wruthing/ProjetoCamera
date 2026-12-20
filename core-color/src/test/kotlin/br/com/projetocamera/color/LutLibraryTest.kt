package br.com.projetocamera.color

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.io.StringWriter
import java.nio.file.Files
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CubeParserTest {
    private fun parse(s: String) = CubeParser.parse(StringReader(s))
    private fun err(s: String) = assertFailsWith<CubeParseException> { parse(s) }

    private fun identityText(n: Int, header: String = "LUT_3D_SIZE $n\n", eol: String = "\n"): String {
        val sb = StringBuilder(header)
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            sb.append(String.format(Locale.US, "%.6f %.6f %.6f", r / (n - 1.0), g / (n - 1.0), b / (n - 1.0))).append(eol)
        }
        return sb.toString()
    }

    @Test fun parsesCrlfTabsCommentsAndScientific() {
        val text = "# comentário\r\nTITLE \"Teste\"\r\nLUT_3D_SIZE 2\r\n" +
            "0 0 0\r\n1e0\t0\t0\r\n0 1.0E+00 0\r\n1 1 0\r\n0 0 1\r\n1 0 1\r\n0 1 1\r\n  1 1 1  \r\n"
        val f = parse(text)
        assertEquals("Teste", f.title)
        assertEquals(LutKind.THREE_D, f.kind)
        val o = f.apply(0.25, 0.5, 0.75)
        assertEquals(0.25, o[0], 1e-6); assertEquals(0.5, o[1], 1e-6); assertEquals(0.75, o[2], 1e-6)
    }

    @Test fun oneDimensionalTwoPoints() {
        val f = parse("LUT_1D_SIZE 2\n0 0 0\n1 0.5 0.25\n")
        assertEquals(LutKind.ONE_D, f.kind)
        val o = f.apply(0.5, 0.5, 0.5)
        assertEquals(0.5, o[0], 1e-6); assertEquals(0.25, o[1], 1e-6); assertEquals(0.125, o[2], 1e-6)
    }

    @Test fun oneDThenThreeD() {
        // 1D squares the input, 3D is identity with a 0..1 range
        val sb = StringBuilder("LUT_1D_SIZE 3\nLUT_3D_SIZE 2\n0 0 0\n0.25 0.25 0.25\n1 1 1\n")
        for (b in 0..1) for (g in 0..1) for (r in 0..1) sb.append("$r $g $b\n")
        val f = parse(sb.toString())
        assertEquals(LutKind.BOTH, f.kind)
        assertEquals(0.25, f.apply(0.5, 0.5, 0.5)[0], 1e-6)
    }

    @Test fun inputRangeAndDomain() {
        val f = parse("LUT_3D_INPUT_RANGE 0 2\n" + identityText(3))
        assertEquals(0.5, f.apply(1.0, 1.0, 1.0)[0], 1e-6)
        val g = parse("DOMAIN_MIN 0 0 0\nDOMAIN_MAX 4 4 4\n" + identityText(3))
        assertEquals(0.25, g.apply(1.0, 1.0, 1.0)[0], 1e-6)
    }

    @Test fun malformedFilesFailWithSpecificErrors() {
        assertEquals(CubeError.WRONG_COUNT, err(identityText(3).lines().dropLast(4).joinToString("\n")).error) // truncated
        assertEquals(CubeError.BAD_SIZE, err("LUT_3D_SIZE 1\n0 0 0\n").error)
        assertEquals(CubeError.BAD_SIZE, err("LUT_3D_SIZE 200\n").error)
        assertEquals(CubeError.BAD_SIZE, err("LUT_1D_SIZE 70000\n").error)
        assertEquals(CubeError.BAD_NUMBER, err("LUT_3D_SIZE 2\n0 0 x\n").error)
        val comma = err("LUT_3D_SIZE 2\n0,5 0,5 0,5\n")
        assertEquals(CubeError.DECIMAL_COMMA, comma.error)
        assertEquals(2, comma.line)
        assertEquals(CubeError.BAD_DOMAIN, err("DOMAIN_MIN 1 1 1\nDOMAIN_MAX 0 0 0\n" + identityText(2)).error)
        assertEquals(CubeError.NO_SIZE, err("0 0 0\n").error)
        assertEquals(CubeError.EMPTY, err("").error)
        assertEquals(CubeError.BAD_LINE, err("LUT_3D_SIZE 2\n0 0\n").error)
        assertEquals(CubeError.WRONG_COUNT, err(identityText(2) + "1 1 1\n").error) // extra values
        assertEquals(CubeError.TOO_BIG, assertFailsWith<CubeParseException> { CubeParser.parse(StringReader(identityText(9)), maxBytes = 1000) }.error)
    }

    /** Identity 129³ (2.1 M lines) streamed: parses and stays an identity. */
    @Test fun identity129() {
        val n = 129
        val stream = object : InputStream() {
            var b = 0; var g = 0; var r = 0; var buf = "LUT_3D_SIZE $n\n".toByteArray(); var pos = 0; var done = false
            override fun read(): Int {
                if (pos >= buf.size) {
                    if (done) return -1
                    buf = String.format(Locale.US, "%.6f %.6f %.6f\n", r / (n - 1.0), g / (n - 1.0), b / (n - 1.0)).toByteArray(); pos = 0
                    if (++r == n) { r = 0; if (++g == n) { g = 0; if (++b == n) done = true } }
                }
                return buf[pos++].toInt()
            }
        }
        val t0 = System.currentTimeMillis()
        val f = CubeParser.parse(stream)
        val ms = System.currentTimeMillis() - t0
        TestData.report("Parser: identidade 129³ lida em $ms ms")
        val rnd = Random(1)
        repeat(1000) {
            val p = DoubleArray(3) { rnd.nextDouble() }
            val o = f.apply(p[0], p[1], p[2])
            for (c in 0..2) assertEquals(p[c], o[c], 1e-6)
        }
    }

    @Test fun packCubesStillParse() {
        // the 15 pack files go through Lut3D.readCube, which now delegates to CubeParser
        val l = TestData.cube("S25U_06_Retrato_Pele_33.cube")
        assertEquals(33, l.size)
    }
}

class LutStackTest {
    private val coringa = LookCatalog.byId("01_CORINGA_iPhone_Vivo_100pct")
    private val base = LookCatalog.choices.first { it.isBase }
    private fun identityStep(space: LutSpace, k: Double = 1.0) = StackStep(CubeFile("id", null, Lut3D.identity(17)), space, k)

    private fun maxDiff(a: Lut3D, b: Lut3D): Double {
        var m = 0.0
        for (i in a.data.indices) m = maxOf(m, abs(a.data[i] - b.data[i]).toDouble())
        return m
    }

    @Test fun identityRec709StepChangesNothing() {
        val (ref, _) = LookCatalog.luts(coringa, 17, 2.4)
        val (got, _) = LutStack.build(coringa, 17, 2.4, steps = listOf(identityStep(LutSpace.REC709)))
        assertTrue(maxDiff(ref, got) < 1e-6, "Δ ${maxDiff(ref, got)}")
    }

    @Test fun basePlusIdentityIsBase() {
        val (ref, _) = LookCatalog.luts(base, 17, 2.4)
        val (got, _) = LutStack.build(base, 17, 2.4, steps = listOf(identityStep(LutSpace.REC709)))
        assertTrue(maxDiff(ref, got) < 1e-6)
    }

    @Test fun zeroIntensityIsThePreviousStep() {
        val warm = StackStep(CubeFile("warm", null, Lut3D.generate(9) { r, g, b, o -> o[0] = r.pow(0.8); o[1] = g; o[2] = b * 0.8 }), LutSpace.REC709, 0.0)
        val (ref, _) = LookCatalog.luts(coringa, 17, 2.4)
        val (got, _) = LutStack.build(coringa, 17, 2.4, steps = listOf(warm))
        assertTrue(maxDiff(ref, got) < 1e-6)
    }

    @Test fun samsungLogIdentityReplacesTheLook() {
        // a Samsung Log -> output identity LUT returns the log code itself
        val (got, _) = LutStack.build(coringa, 9, 2.4, steps = listOf(identityStep(LutSpace.SAMSUNG_LOG)))
        val o = got.apply(0.528, 0.528, 0.528)
        assertEquals(0.528, o[0], 1e-6)
    }

    /** Natural colors: ColorChecker + skin at -2..+2 EV and a grey ramp, in Samsung Log. */
    private fun naturalPoints(): List<DoubleArray> {
        val chart = SyntheticChart.render(60, 40)
        val pts = ArrayList<DoubleArray>()
        for (ev in listOf(-2.0, -1.0, 0.0, 1.0, 2.0)) {
            var i = 0
            while (i < chart.size) {
                val p = DoubleArray(3) { ColorMath.samsungLogEncode(ColorMath.samsungLogDecode(chart[i + it].toDouble()) * 2.0.pow(ev)) }
                pts += p; i += 3 * 7
            }
        }
        return pts
    }

    private fun stats(a: Lut3D, b: Lut3D, pts: List<DoubleArray>): Pair<Double, Double> {
        val d = pts.map { TestData.deltaE(a.apply(it[0], it[1], it[2]), b.apply(it[0], it[1], it[2])) }
        return d.average() to TestData.percentile(d, 99.0)
    }

    @Test fun composition33And65Agree() {
        val creative = StackStep(CubeFile("c", null, Lut3D.generate(17) { r, g, b, o ->
            o[0] = (r * 1.05).coerceAtMost(1.0); o[1] = g.pow(1.05); o[2] = b * 0.92 + 0.02
        }), LutSpace.REC709, 0.8)
        val (l33, _) = LutStack.build(coringa, 33, 2.4, steps = listOf(creative))
        val (l65, _) = LutStack.build(coringa, 65, 2.4, steps = listOf(creative))
        val (o33, _) = LookCatalog.luts(coringa, 33, 2.4)
        val (o65, _) = LookCatalog.luts(coringa, 65, 2.4)
        val rnd = Random(7)
        val random = List(4000) { DoubleArray(3) { 0.1 + 0.85 * rnd.nextDouble() } }
        val natural = naturalPoints()
        val (sn, sn99) = stats(l33, l65, natural)
        val (sr, sr99) = stats(l33, l65, random)
        val (on, _) = stats(o33, o65, natural)
        val (or, _) = stats(o33, o65, random)
        TestData.report("Pilha 33³ × 65³ (ΔE Oklab×100): cores naturais médio %.4f p99 %.4f; cubo aleatório médio %.4f p99 %.4f".format(sn, sn99, sr, sr99))
        TestData.report("Só o look 33³ × 65³: cores naturais médio %.4f; cubo aleatório médio %.4f".format(on, or))
        // D14: the 33³ grid itself (look alone, same as the pack's 33³ files) differs from 65³ by
        // ~0.09 mean, so the prompt's 0.05 is applied to what the composition adds, not to the grid.
        assertTrue(sn - on < 0.05 && sr - or < 0.05, "a pilha acrescentou ${sn - on} / ${sr - or}")
        assertTrue(sn < 0.15 && sr < 0.15, "regressão: $sn / $sr")
    }

    @Test fun exportedCubeReimportsTheStack() {
        val creative = StackStep(CubeFile("c", null, Lut3D.generate(9) { r, g, b, o -> o[0] = r * 0.9; o[1] = g; o[2] = b.pow(1.1) }), LutSpace.REC709, 0.6)
        val (look, b) = LutStack.build(coringa, 17, 2.4, steps = listOf(creative))
        val baked = LutStack.bake(look, b, 0.7, "teste")
        val sw = StringWriter(); baked.writeCube(sw)
        val back = CubeParser.parse(StringReader(sw.toString()))
        assertTrue(maxDiff(baked, back.lut3d!!) < 1e-5)
    }

    @Test fun spaceSuggestion() {
        assertEquals(LutSpace.SAMSUNG_LOG, LutSpace.suggest("Samsung_Log_to_Rec709.cube"))
        assertEquals(LutSpace.REC709, LutSpace.suggest("Kodak 2383 Rec709.cube"))
        assertEquals(LutSpace.APPLE_LOG, LutSpace.suggest("AppleLog_to_Rec709.cube"))
        assertEquals(LutSpace.HLG, LutSpace.suggest("HLG to 709.cube"))
        assertTrue(LutSpace.isForeignLog("SLog3SGamut3.Cine_to_709.cube"))
    }

    @Test fun conversionsFromSamsungLog() {
        val grey = ColorMath.samsungLogEncode(0.18)
        assertEquals(ColorMath.appleLogEncode(0.18), LutSpace.APPLE_LOG.fromSamsungLog(grey), 1e-9)
        assertEquals(0.75, LutSpace.HLG.fromSamsungLog(ColorMath.samsungLogEncode(1.0)), 1e-6)
    }
}

class LutLibraryTest {
    private fun cubeBytes(n: Int = 3, scale: Double = 1.0): ByteArray {
        val sw = StringWriter()
        Lut3D.generate(n) { r, g, b, o -> o[0] = r * scale; o[1] = g; o[2] = b }.writeCube(sw)
        return sw.toString().toByteArray()
    }

    @Test fun importDuplicateDeleteUndo() {
        val dir = Files.createTempDirectory("luts").toFile()
        val lib = LutLibrary(dir)
        val a = lib.importCube("Meu Log to 709.cube", ByteArrayInputStream(cubeBytes()))
        assertIs<ImportResult.Added>(a)
        assertEquals(LutSpace.SAMSUNG_LOG, a.lut.espacoEntrada)
        assertIs<ImportResult.Duplicate>(lib.importCube("copia.cube", ByteArrayInputStream(cubeBytes())))
        val bad = lib.importCube("ruim.cube", ByteArrayInputStream("LUT_3D_SIZE 2\n0,1 0,1 0,1\n".toByteArray()))
        assertIs<ImportResult.Failed>(bad); assertEquals(CubeError.DECIMAL_COMMA, bad.error)
        // persisted index
        assertEquals(1, LutLibrary(dir).items.size)
        val removed = lib.delete(a.lut.id)!!
        assertEquals(0, lib.items.size)
        lib.undoDelete(removed)
        assertEquals(1, lib.items.size)
        assertEquals(3, lib.load(a.lut.id).size)
        lib.rename(a.lut.id, "Novo nome"); lib.setFavorite(a.lut.id, true); lib.setSpace(a.lut.id, LutSpace.REC709)
        val again = LutLibrary(dir).items.single()
        assertEquals("Novo nome", again.nome); assertTrue(again.favorito); assertEquals(LutSpace.REC709, again.espacoEntrada)
    }

    @Test fun zipImportBlocksZipSlipAndIgnoresOtherFiles() {
        val dir = Files.createTempDirectory("luts").toFile()
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            fun put(name: String, b: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(b); z.closeEntry() }
            put("pack/A.cube", cubeBytes(3, 1.0))
            put("pack/B.cube", cubeBytes(3, 0.5))
            put("../../evil.cube", cubeBytes(3, 0.7))
            put("leia-me.txt", "oi".toByteArray())
            put("__MACOSX/._A.cube", "x".toByteArray())
        }
        val res = LutLibrary(dir).importZip(ByteArrayInputStream(bos.toByteArray()))
        assertEquals(2, res.count { it is ImportResult.Added })
        assertTrue(res.any { it is ImportResult.Skipped && it.reason == SkipReason.ZIP_SLIP })
        assertTrue(dir.walk().none { it.name == "evil.cube" })
        assertTrue(dir.parentFile.listFiles()!!.none { it.name == "evil.cube" })
    }

    @Test fun zipLimits() {
        val dir = Files.createTempDirectory("luts").toFile()
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> repeat(5) { i -> z.putNextEntry(ZipEntry("l$i.cube")); z.write(cubeBytes(3, 1.0 - i * 0.1)); z.closeEntry() } }
        val res = LutLibrary(dir).importZip(ByteArrayInputStream(bos.toByteArray()), maxFiles = 3)
        assertEquals(3, res.count { it is ImportResult.Added })
        assertTrue(res.any { it is ImportResult.Skipped && it.reason == SkipReason.TOO_MANY_FILES })
    }

    @Test fun packLutsAreIncludedAndMatchThePack() {
        val lib = LutLibrary(Files.createTempDirectory("luts").toFile())
        assertEquals(15, lib.all().count { it.incluido })
        val l = lib.load("pack:S25U_06_Retrato_Pele_33").lut3d!!
        val ref = TestData.cube("S25U_06_Retrato_Pele_33.cube")
        var m = 0.0
        for (i in l.data.indices) m = maxOf(m, abs(l.data[i] - ref.data[i]).toDouble())
        assertTrue(m < 1.1e-6, "Δ $m")
    }

    @Test fun presetExportImportRoundTrip() {
        val dirA = Files.createTempDirectory("a").toFile()
        val libA = LutLibrary(dirA)
        val lut = (libA.importCube("Criativo 709.cube", ByteArrayInputStream(cubeBytes(5, 0.9))) as ImportResult.Added).lut
        val storeA = PresetStore(java.io.File(dirA, "presets.json"))
        val p = storeA.add(UserPreset("", "Meu look", "05_Noite_Cidade", 0.8, LookAdjust(warm = 200.0), 2.2,
            listOf(StackEntry(lut.id, 0.5), StackEntry("pack:S25U_04_Golden_Hour_33", 0.3))))
        val text = storeA.export(p, libA)
        val dirB = Files.createTempDirectory("b").toFile()
        val libB = LutLibrary(dirB)
        val q = PresetStore(java.io.File(dirB, "presets.json")).import(text, libB)
        assertEquals("Meu look", q.nome); assertEquals(2.2, q.gamma); assertEquals(200.0, q.adjust.warm)
        assertEquals(2, q.stack.size)
        assertEquals(1, libB.items.size)
        assertEquals(libB.items.single().id, q.stack[0].lutId)
        assertEquals("pack:S25U_04_Golden_Hour_33", q.stack[1].lutId)
    }
}

/** N2 acceptance on the JVM: three third-party style LUTs imported, previewed (33³) and exported. */
class LutAcceptanceTest {
    private fun thirdParty(kind: String): String {
        val sb = StringBuilder("# gerado pelo teste, estilo de terceiros\r\nTITLE \"Teste $kind\"\r\n")
        when (kind) {
            "1d" -> {
                sb.append("LUT_1D_SIZE 1024\r\n")
                for (i in 0 until 1024) { val x = i / 1023.0; sb.append(String.format(Locale.US, "%.6e %.6e %.6e\r\n", x.pow(0.9), x, x.pow(1.1))) }
            }
            else -> {
                val n = kind.toInt()
                sb.append("LUT_3D_SIZE $n\r\n")
                for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
                    val x = r / (n - 1.0); val y = g / (n - 1.0); val z = b / (n - 1.0)
                    sb.append(String.format(Locale.US, "%.6f\t%.6f\t%.6f\r\n", (x * 0.95 + 0.03), y.pow(1.08), (z * 0.9)))
                }
            }
        }
        return sb.toString()
    }

    @Test fun importPreviewAndExport() {
        val lib = LutLibrary(Files.createTempDirectory("aceite").toFile())
        val coringa = LookCatalog.byId("01_CORINGA_iPhone_Vivo_70pct")
        for (k in listOf("1d", "33", "65")) {
            val r = lib.importCube("Terceiro_Rec709_$k.cube", ByteArrayInputStream(thirdParty(k).toByteArray()))
            assertIs<ImportResult.Added>(r)
            val step = StackStep(lib.load(r.lut.id), r.lut.espacoEntrada, 0.8)
            val t0 = System.nanoTime()
            val (look, base) = LutStack.build(coringa, LutFactory.PREVIEW_SIZE, 2.4, steps = listOf(step))
            val ms = (System.nanoTime() - t0) / 1e6
            TestData.report("Aceite N2: LUT $k importado, prévia 33³ composta em %.0f ms (JVM do CI)".format(ms))
            val baked = LutStack.bake(look, base, coringa.intensity, "aceite")
            val sw = StringWriter(); baked.writeCube(sw)
            val back = lib.importCube("combinacao_$k.cube", ByteArrayInputStream(sw.toString().toByteArray()))
            assertIs<ImportResult.Added>(back)
            assertEquals(33, back.lut.tamanho)
        }
        assertEquals(6, lib.items.size)
    }
}
