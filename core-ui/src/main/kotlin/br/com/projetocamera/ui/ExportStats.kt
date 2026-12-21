package br.com.projetocamera.ui

import android.content.Context
import kotlinx.serialization.Serializable
import java.io.File

/** Last export of each kind, for the Diagnostics report (P5.6). */
@Serializable
data class ExportStat(val tipo: String, val quando: Long, val segundos: Double, val detalhes: List<String>)

object ExportStats {
    /** "GL" when the photo editor drew with the GPU proxy in this process, or "CPU (motivo)" (P2.1). */
    @Volatile var photoPreviewPath: String? = null

    fun record(ctx: Context, s: ExportStat) {
        val f = File(Io.filesDir(ctx), "ultima_exportacao_${s.tipo}.json")
        Io.writer.execute { runCatching { f.writeText(AppJson.encodeToString(ExportStat.serializer(), s)) } }
    }

    /** Call off the main thread. */
    fun read(ctx: Context, tipo: String): ExportStat? = runCatching {
        File(Io.filesDir(ctx), "ultima_exportacao_$tipo.json").takeIf { it.exists() }?.let { AppJson.decodeFromString(ExportStat.serializer(), it.readText()) }
    }.getOrNull()
}

/**
 * Removes personal data from log lines before they leave the phone in the Diagnostics report (P5.6):
 * content/file URIs, paths and file names become placeholders.
 */
object Redact {
    private val uri = Regex("""(content|file)://\S+""")
    private val path = Regex("""(/[\w.\-]+){2,}""")
    private val fileName = Regex("""[\w\-]+\.(mp4|mov|jpg|jpeg|heic|heif|png|webp|dng|tif|tiff|cube|zip|json)\b""", RegexOption.IGNORE_CASE)

    fun line(s: String): String = s.replace(uri, "<uri>").replace(path, "<caminho>").replace(fileName) { m -> "<arquivo>." + m.groupValues[1].lowercase() }
}
