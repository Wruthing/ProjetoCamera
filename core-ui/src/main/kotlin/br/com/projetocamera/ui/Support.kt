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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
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
/**
 * Disk work that must never run on the main thread (P1.6): one background writer for every
 * preference/log file, plus small files read ahead at startup (App) so a ViewModel created on
 * the main thread finds its preferences already in memory.
 */
object Io {
    val writer: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "io-gravacao").apply { isDaemon = true } }
    private const val NONE = "\u0000sem-arquivo"
    private val preloaded = ConcurrentHashMap<String, String>()
    @Volatile private var filesDirCache: File? = null

    /** filesDir without touching the disk on the caller's thread (getFilesDir stats/creates it). */
    fun filesDir(ctx: Context): File = filesDirCache ?: ctx.filesDir.also { filesDirCache = it }

    /** Reads these files now (call it off the main thread) and resolves filesDir once. */
    fun preload(ctx: Context, vararg names: String) {
        val dir = filesDir(ctx)
        for (n in names) { val f = File(dir, n); preloaded[f.path] = runCatching { if (f.exists()) f.readText() else NONE }.getOrDefault(NONE) }
    }

    /** Text of [f]: the cached copy (kept current by [remember]) when there is one, else read now. */
    fun readText(f: File): String? {
        preloaded[f.path]?.let { return it.takeIf { t -> t != NONE } }
        return if (f.exists()) f.readText() else null
    }

    /** Keeps the cached copy of a preloaded file equal to what was just written. */
    fun remember(f: File, text: String) { if (preloaded.containsKey(f.path)) preloaded[f.path] = text }

    /** Waits until every queued write reached the disk (tests, process shutdown). */
    fun flush() { writer.submit {}.get() }
}

class JsonStore<T>(private val file: File, private val serializer: KSerializer<T>, default: T) {
    private val _state = MutableStateFlow(read() ?: default)
    val state: StateFlow<T> = _state
    val value: T get() = _state.value
    private val pending = AtomicBoolean(false)

    private fun read(): T? = runCatching {
        Io.readText(file)?.let { AppJson.decodeFromString(serializer, it) }
    }.onFailure { ErrorLog.record("JsonStore ${file.name}", it) }.getOrNull()

    /** Changes the value now; the file is written on [Io.writer] (coalesced: only the latest value). */
    fun update(f: (T) -> T) {
        while (true) {
            val old = _state.value
            val n = f(old)
            if (n == old) return
            if (_state.compareAndSet(old, n)) break
        }
        if (pending.compareAndSet(false, true)) Io.writer.execute {
            pending.set(false)
            runCatching {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, file.name + ".tmp")
                val text = AppJson.encodeToString(serializer, _state.value)
                Io.remember(file, text)
                tmp.writeText(text)
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            }.onFailure { ErrorLog.record("JsonStore ${file.name}", it) }
        }
    }

    fun flush() = Io.flush()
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

    /** Appends on [Io.writer] (never blocks the caller's thread, P1.6). */
    fun record(where: String, message: String) {
        val f = file ?: return
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = "$ts [$where] ${message.replace('\n', ' ').take(500)}"
        Io.writer.execute { runCatching {
            val lines = (if (f.exists()) f.readLines() else emptyList()) + line
            f.writeText(lines.takeLast(MAX).joinToString("\n") + "\n")
        } }
    }

    fun recent(n: Int = 50): List<String> = runCatching { file?.takeIf { it.exists() }?.readLines()?.takeLast(n) }.getOrNull() ?: emptyList()

    fun clear() { val f = file ?: return; Io.writer.execute { f.delete() } }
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
