package br.com.projetocamera.probe

import android.content.Context
import android.hardware.camera2.CameraManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Runs the whole probe and writes capabilities.json + sondagem.txt (full report). */
object ProbeRunner {

    enum class Mode { RAPIDA, COMPLETA }

    suspend fun run(ctx: Context, mode: Mode, progress: (String) -> Unit): Pair<Capabilities, File> = withContext(Dispatchers.Default) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val log = StringBuilder()
        fun p(s: String) { progress(s); log.append("# ").append(s).append('\n') }

        p("aparelho e térmica")
        val device = StaticProbe.device()
        val thermal = runCatching { StaticProbe.thermal(ctx) }.getOrDefault(Thermal())
        p("câmeras (inventário)")
        val ids = StaticProbe.cameraIds(cm)
        val cams = ids.mapNotNull { (id, parent) -> runCatching { StaticProbe.camera(cm, id, parent) }.onFailure { p("câmera $id: ${it.message}") }.getOrNull() }
        p("codificadores")
        val codecs = runCatching { StaticProbe.codecs() }.getOrDefault(emptyList())
        p("GPU")
        val gl = StaticProbe.gl()

        val tests = ArrayList<TestResult>()
        var noise: List<NoisePoint> = emptyList()
        var advice: IsoAdvice? = null
        val at = AutoTest(cm) { p(it) }
        try {
            tests += runCatching { at.encoderTests(codecs, ::p) }.getOrDefault(emptyList())
            val openable = at.openable()
            val back = cams.firstOrNull { it.id in openable && it.facing == "traseira" }
            for (c in cams.filter { it.id in openable }) {
                tests += runCatching { at.videoTests(c, full = mode == Mode.COMPLETA && c == back, progress = ::p) }
                    .getOrElse { listOf(TestResult(c.id, "video", 0, 0, 0, "-", ok = false, detail = it.message ?: "erro")) }
            }
            if (back != null) {
                val r = runCatching { at.noiseSweep(back, ::p) }.getOrNull()
                if (r != null) { noise = r.first; advice = r.second }
            }
        } finally {
            at.close()
        }

        val caps = Capabilities(
            geradoEm = System.currentTimeMillis(), aparelho = device, cameras = cams, codecs = codecs, gl = gl,
            termico = thermal, autoTeste = tests, ruido = noise, isoRecomendado = advice,
        )
        CapabilityStore.save(ctx, caps)

        p("relatório")
        val report = File(ctx.cacheDir, "relatorios").apply { mkdirs() }.let { File(it, "sondagem.txt") }
        report.writeText(buildString {
            append(ReportText.summary(caps)).append("\n\n")
            append("==================== JSON (capabilities.json) ====================\n")
            append(CapabilityStore.toJson(caps)).append("\n\n")
            append("==================== TODAS AS CHAVES ====================\n")
            for ((id, _) in ids) {
                append("\n######## câmera ").append(id).append(" ########\n")
                append(runCatching { StaticProbe.dumpAllKeys(cm, id) }.getOrElse { "erro: ${it.message}\n" })
            }
            append("\n==================== EXTENSÕES GL ====================\n").append(gl.extensions.replace(' ', '\n'))
            append("\n\n==================== LOG ====================\n").append(log)
        })
        caps to report
    }
}

/** Human-readable summary in pt-BR (what goes in the "Compartilhar" text). */
object ReportText {
    fun summary(c: Capabilities): String = buildString {
        append("SONDAGEM ProjetoCamera\n")
        append("Aparelho: ${c.aparelho.fabricante} ${c.aparelho.modelo} | Android SDK ${c.aparelho.sdk} | ${c.aparelho.build} | SoC ${c.aparelho.soc}\n")
        append("GPU: ${c.gl.renderer} | ${c.gl.version} | YUV_target=${c.gl.y2y} | EGL 10-bit=${c.gl.tenBitEgl}\n")
        append("Térmico: status=${c.termico.status} headroom10s=${c.termico.headroom10s}\n")
        append("Samsung Log por API pública: ${if (c.samsungLogPublicApi) "sim" else "não (use o app Câmera da Samsung + Estúdio)"}\n\n")
        append("CÂMERAS (${c.cameras.size})\n")
        for (k in c.cameras) {
            append("- ${k.label} nível=${k.hardwareLevel} sensor=${k.pixelArray} maxRes=${k.pixelArrayMaxRes}\n")
            append("  caps: ${k.capabilities.joinToString(",")}\n")
            append("  ISO ${k.isoRange} exp(ns) ${k.exposureRangeNs} fps ${k.fpsRanges.joinToString { "${it[0]}-${it[1]}" }}\n")
            append("  vídeo máx ${k.videoSizes.firstOrNull()} RAW ${k.rawSizes.firstOrNull()} RAW maxRes ${k.maxResRawSizes.firstOrNull()} JPEG ${k.jpegSizes.firstOrNull()}\n")
            append("  faixa dinâmica: ${k.dynamicRangeProfiles} (recomendado 10-bit: ${k.recommendedTenBit})\n")
            if (k.highSpeed.isNotEmpty()) append("  alta velocidade: ${k.highSpeed.take(8)}\n")
            if (k.physicalIds.isNotEmpty()) append("  físicas: ${k.physicalIds}\n")
            if (k.vendorKeys.isNotEmpty()) append("  chaves de fabricante: ${k.vendorKeys.size}\n")
        }
        append("\nCODIFICADORES DE VÍDEO\n")
        for (e in c.codecs.filter { it.encoder && it.mime.startsWith("video") }) {
            append("- ${e.name} ${e.mime} hw=${e.hardware} 10bit=${e.main10} máx ${e.maxWidth}x${e.maxHeight} ${e.bitrateMax / 1_000_000} Mbps 4K@${"%.0f".format(e.fps4k)} 8K@${"%.0f".format(e.fps8k)} ${e.bitrateModes}\n")
        }
        append("\nAUTO-TESTE (${c.autoTeste.count { it.ok }}/${c.autoTeste.size} ok)\n")
        for (t in c.autoTeste) {
            append(if (t.ok) "  OK   " else "  FALHA ")
            append("cam ${t.cameraId} ${t.kind} ${t.width}x${t.height}")
            if (t.fps > 0) append("@${t.fps}")
            append(" ${t.profile}")
            if (t.measuredFps > 0) append(" medido %.2f fps".format(t.measuredFps))
            if (t.declared != null) append(" declarado=${t.declared}")
            if (t.detail.isNotEmpty()) append(" (${t.detail.take(90)})")
            append('\n')
        }
        if (c.ruido.isNotEmpty()) {
            append("\nRUÍDO POR ISO (SENSOR_NOISE_PROFILE, câmera ${c.ruido.first().cameraId})\n")
            append("  ISO     S          O          FD(stops)  ruído leitura (ref. cena)  SNR 18% (dB)\n")
            for (n in c.ruido) append("  %-6d  %.3e  %.3e  %5.1f      %.2e                  %.1f\n".format(n.iso, n.s, n.o, n.drStops, n.readNoiseInput, n.snr18Db))
            c.isoRecomendado?.let { append("  → ${it.explicacao}\n") }
        } else append("\nRUÍDO POR ISO: SENSOR_NOISE_PROFILE não disponível.\n")
    }
}
