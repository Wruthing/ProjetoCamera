package br.com.projetocamera.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** User-visible text that ViewModels can produce without holding a Context. */
sealed interface UiText {
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText
    data class Plural(@androidx.annotation.PluralsRes val id: Int, val count: Int, val args: List<Any> = emptyList()) : UiText
    /** Technical text that cannot be translated (file names, exception messages). */
    data class Plain(val text: String) : UiText

    fun resolve(ctx: Context): String = when (this) {
        is Res -> if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args.map { if (it is UiText) it.resolve(ctx) else it }.toTypedArray())
        is Plural -> ctx.resources.getQuantityString(id, count, *(listOf<Any>(count) + args).toTypedArray())
        is Plain -> text
    }

    companion object {
        fun of(@StringRes id: Int, vararg args: Any): UiText = Res(id, args.toList())
    }
}

@Composable
fun UiText.text(): String = resolve(LocalContext.current)

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false; explicitNulls = false }

/**
 * Small persisted state: a JSON file in filesDir (D10: no DataStore dependency).
 * Writes are atomic (temp file + rename) and synchronous; values are tiny.
 */
class JsonStore<T>(private val file: File, private val serializer: KSerializer<T>, default: T) {
    private val lock = Any()
    private val _state = MutableStateFlow(read() ?: default)
    val state: StateFlow<T> = _state
    val value: T get() = _state.value

    private fun read(): T? = runCatching {
        if (file.exists()) AppJson.decodeFromString(serializer, file.readText()) else null
    }.onFailure { ErrorLog.record("JsonStore ${file.name}", it) }.getOrNull()

    fun update(f: (T) -> T) {
        synchronized(lock) {
            val n = f(_state.value)
            if (n == _state.value) return
            _state.value = n
            runCatching {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(AppJson.encodeToString(serializer, n))
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            }.onFailure { ErrorLog.record("JsonStore ${file.name}", it) }
        }
    }
}

/**
 * Local error log (filesDir/erros.log, last 300 lines). Never leaves the phone unless the user
 * shares the Diagnostics report.
 */
object ErrorLog {
    @Volatile private var file: File? = null
    private const val MAX = 300

    fun init(ctx: Context) { file = File(ctx.filesDir, "erros.log") }

    fun record(where: String, t: Throwable?) = record(where, t?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "")

    @Synchronized
    fun record(where: String, message: String) {
        val f = file ?: return
        runCatching {
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val lines = (if (f.exists()) f.readLines() else emptyList()) + "$ts [$where] ${message.replace('\n', ' ').take(500)}"
            f.writeText(lines.takeLast(MAX).joinToString("\n") + "\n")
        }
    }

    fun recent(n: Int = 50): List<String> = runCatching { file?.takeIf { it.exists() }?.readLines()?.takeLast(n) }.getOrNull() ?: emptyList()

    fun clear() { file?.delete() }
}

/** Human-readable byte size (pt-BR decimal comma). */
fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format(Locale("pt", "BR"), "%.1f GB", b / (1024.0 * 1024 * 1024))
    b >= 1L shl 20 -> String.format(Locale("pt", "BR"), "%.1f MB", b / (1024.0 * 1024))
    b >= 1L shl 10 -> String.format(Locale("pt", "BR"), "%.0f KB", b / 1024.0)
    else -> "$b B"
}

/** Decimal formatting with the Brazilian comma. */
fun Double.br(decimals: Int = 1): String = String.format(Locale("pt", "BR"), "%.${decimals}f", this)
fun Float.br(decimals: Int = 1): String = toDouble().br(decimals)
