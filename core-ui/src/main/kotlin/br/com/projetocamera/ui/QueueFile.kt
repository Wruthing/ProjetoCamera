package br.com.projetocamera.ui

import android.content.Context
import kotlinx.serialization.Serializable
import java.io.File

/** Contents of filesDir/fila.json: per section ("videos", "fotos") the JSON of each pending job. */
@Serializable
data class QueueFileData(val versao: Int = 1, val secoes: Map<String, List<String>> = emptyMap())

/**
 * Export queues that survive the process (P1.7): each queue saves the jobs still Waiting or
 * Running; after the process dies they come back as Waiting when the owner taps "Retomar".
 * Written on [Io.writer], and only when the set of pending jobs changes (not on progress).
 */
object QueueFile {
    const val VERSION = 1
    @Volatile private var file: File? = null
    @Volatile private var data = QueueFileData()

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.filesDir, "fila.json")
        data = runCatching { Io.readText(f)?.let { AppJson.decodeFromString(QueueFileData.serializer(), it) } }
            .onFailure { ErrorLog.record("fila.json", it) }.getOrNull() ?: QueueFileData()
        file = f
    }

    fun pending(section: String): List<String> = data.secoes[section].orEmpty()
    fun pendingCount(): Int = data.secoes.values.sumOf { it.size }

    @Synchronized
    fun save(section: String, records: List<String>) {
        if (data.secoes[section].orEmpty() == records) return
        data = data.copy(versao = VERSION, secoes = data.secoes + (section to records))
        write()
    }

    @Synchronized
    fun clear() { data = QueueFileData(); write() }

    private fun write() {
        val f = file ?: return
        val snapshot = data
        Io.writer.execute {
            runCatching {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(AppJson.encodeToString(QueueFileData.serializer(), snapshot))
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }.onFailure { ErrorLog.record("fila.json", it) }
        }
    }
}
