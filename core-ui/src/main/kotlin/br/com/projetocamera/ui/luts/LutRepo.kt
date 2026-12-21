package br.com.projetocamera.ui.luts

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import br.com.projetocamera.color.CubeError
import br.com.projetocamera.color.ImportResult
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.Lut3D
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.LutLibrary
import br.com.projetocamera.color.LutSpace
import br.com.projetocamera.color.LutThumbs
import br.com.projetocamera.color.PresetStore
import br.com.projetocamera.color.SkipReason
import br.com.projetocamera.color.StackEntry
import br.com.projetocamera.color.StackStep
import br.com.projetocamera.color.SyntheticChart
import br.com.projetocamera.color.UserLut
import br.com.projetocamera.color.UserPreset
import br.com.projetocamera.ui.ErrorLog
import br.com.projetocamera.ui.Incoming
import br.com.projetocamera.ui.R
import br.com.projetocamera.ui.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * App-wide access to the LUT library and user presets (N2). Initialized once in Application.
 * Shared by Studio, Photo, Camera and More > LUT library.
 */
object LutRepo {
    private lateinit var lib: LutLibrary
    private lateinit var presetStore: PresetStore
    private val _items = MutableStateFlow<List<UserLut>>(emptyList())
    val items: StateFlow<List<UserLut>> = _items
    private val _presets = MutableStateFlow<List<UserPreset>>(emptyList())
    val presets: StateFlow<List<UserPreset>> = _presets
    private val thumbCache = ConcurrentHashMap<String, ImageBitmap>()
    @Volatile private var chartSlog: FloatArray? = null
    @Volatile private var thumbBase: Lut3D? = null

    val ready: Boolean get() = ::lib.isInitialized

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        lib = LutLibrary(File(ctx.filesDir, "luts"))
        br.com.projetocamera.ui.MemoryPressure.register { level ->
            thumbCache.clear()
            if (level == br.com.projetocamera.ui.MemoryPressure.Level.BACKGROUND) lib.clearCache()
        }
        lib.purgeTrash()
        presetStore = PresetStore(File(ctx.filesDir, "presets/index.json"))
        refresh()
    }

    fun library(): LutLibrary = lib

    private fun refresh() {
        _items.value = lib.all()
        _presets.value = presetStore.items
    }

    fun byId(id: String): UserLut? = lib.byId(id)

    /** Loads the stack entries that still exist (a deleted LUT just drops out of the stack). */
    fun steps(stack: List<StackEntry>): List<StackStep> = stack.mapNotNull { e ->
        val l = lib.byId(e.lutId) ?: return@mapNotNull null
        runCatching { StackStep(lib.load(l.id), l.espacoEntrada, e.intensity) }.onFailure { ErrorLog.record("lut.load", it) }.getOrNull()
    }

    /** Imports .cube, .zip and .projetocamera.json from SAF/Share URIs. Returns a user-facing summary. */
    suspend fun importUris(ctx: Context, uris: List<Uri>): List<UiText> = withContext(Dispatchers.IO) {
        val results = ArrayList<ImportResult>()
        val messages = ArrayList<UiText>()
        for (u in uris) {
            val name = Incoming.displayName(ctx.contentResolver, u) ?: u.lastPathSegment ?: "arquivo"
            try {
                val input = ctx.contentResolver.openInputStream(u) ?: throw IllegalStateException(name)
                when {
                    name.lowercase().endsWith(".zip") -> input.use { results += lib.importZip(it) }
                    name.lowercase().endsWith(".json") -> {
                        val text = input.use { it.readBytes().decodeToString() }
                        val p = presetStore.import(text, lib)
                        messages += UiText.of(R.string.preset_imported, p.nome)
                    }
                    else -> results += lib.importCube(name, input)
                }
            } catch (e: Exception) {
                ErrorLog.record("lut.import", e)
                if (name.lowercase().endsWith(".json")) messages += UiText.of(R.string.preset_import_failed, e.message ?: "")
                else results += ImportResult.Failed(name, CubeError.IO, 0, e.message ?: "")
            }
        }
        refresh()
        messages + summarize(results)
    }

    fun summarize(results: List<ImportResult>): List<UiText> {
        val out = ArrayList<UiText>()
        val added = results.count { it is ImportResult.Added }
        val dup = results.count { it is ImportResult.Duplicate }
        val failed = results.filterIsInstance<ImportResult.Failed>()
        if (added > 0) out += UiText.Plural(R.plurals.lut_import_added, added)
        if (dup > 0) out += UiText.Plural(R.plurals.lut_import_dupes, dup)
        failed.take(3).forEach { out += errorText(it) }
        if (failed.size > 3) out += UiText.Plural(R.plurals.lut_import_failed, failed.size)
        results.filterIsInstance<ImportResult.Skipped>().forEach { s ->
            when (s.reason) {
                SkipReason.ZIP_SLIP -> out += UiText.of(R.string.lut_skip_slip, s.name)
                SkipReason.TOO_MANY_FILES -> out += UiText.of(R.string.lut_skip_many)
                SkipReason.TOO_BIG -> out += UiText.of(R.string.lut_skip_big)
                SkipReason.NOT_CUBE -> Unit
            }
        }
        if (results.isNotEmpty() && added + dup + failed.size == 0) out += UiText.of(R.string.lut_import_none)
        return out
    }

    fun errorText(f: ImportResult.Failed): UiText = when (f.error) {
        CubeError.TOO_BIG -> UiText.of(R.string.lut_err_too_big, f.name)
        CubeError.TIMEOUT -> UiText.of(R.string.lut_err_timeout, f.name)
        CubeError.EMPTY -> UiText.of(R.string.lut_err_empty, f.name)
        CubeError.NO_SIZE -> UiText.of(R.string.lut_err_no_size, f.name, f.line)
        CubeError.BAD_SIZE -> UiText.of(R.string.lut_err_bad_size, f.name, f.line, f.detail)
        CubeError.BAD_NUMBER -> UiText.of(R.string.lut_err_bad_number, f.name, f.line, f.detail)
        CubeError.DECIMAL_COMMA -> UiText.of(R.string.lut_err_decimal_comma, f.name, f.line, f.detail)
        CubeError.WRONG_COUNT -> UiText.of(R.string.lut_err_wrong_count, f.name, f.line, f.detail)
        CubeError.BAD_DOMAIN -> UiText.of(R.string.lut_err_bad_domain, f.name, f.line, f.detail)
        CubeError.BAD_LINE -> UiText.of(R.string.lut_err_bad_line, f.name, f.line, f.detail.take(40))
        CubeError.IO -> UiText.of(R.string.lut_err_io, f.name, f.detail)
    }

    fun rename(id: String, nome: String) { lib.rename(id, nome); thumbCache.keys.removeIf { it.startsWith(id) }; refresh() }
    fun setFavorite(id: String, fav: Boolean) { lib.setFavorite(id, fav); refresh() }
    fun setSpace(id: String, space: LutSpace) { lib.setSpace(id, space); thumbCache.keys.removeIf { it.startsWith(id) }; refresh() }
    fun setDefaultIntensity(id: String, k: Double) { lib.setDefaultIntensity(id, k); refresh() }
    fun delete(id: String): UserLut? = lib.delete(id).also { refresh() }
    fun undoDelete(l: UserLut) { lib.undoDelete(l); refresh() }

    fun savePreset(p: UserPreset): UserPreset = presetStore.add(p).also { refresh() }
    fun deletePreset(id: String) { presetStore.delete(id); refresh() }
    fun renamePreset(id: String, nome: String) { presetStore.rename(id, nome); refresh() }

    /** Writes a preset (+ its user LUTs) to cache/exports and returns a share Intent. */
    fun sharePresetIntent(ctx: Context, p: UserPreset): Intent {
        val f = File(File(ctx.cacheDir, "exports").apply { mkdirs() }, p.nome.replace(Regex("[^A-Za-z0-9_ -]"), "_") + ".projetocamera.json")
        f.writeText(presetStore.export(p, lib))
        return shareIntent(ctx, f, "application/json")
    }

    /** Share Intent for one LUT's .cube (pack LUTs are written to cache first). */
    fun shareLutIntent(ctx: Context, id: String): Intent? {
        val l = lib.byId(id) ?: return null
        val f = lib.fileOf(id)?.takeIf { it.exists() }?.let { src ->
            File(File(ctx.cacheDir, "exports").apply { mkdirs() }, l.nome.replace(Regex("[^A-Za-z0-9_ -]"), "_") + ".cube").also { src.copyTo(it, overwrite = true) }
        } ?: File(File(ctx.cacheDir, "exports").apply { mkdirs() }, l.arquivo).also { it.writeText(lib.cubeText(id)) }
        return shareIntent(ctx, f, "application/octet-stream")
    }

    private fun shareIntent(ctx: Context, f: File, mime: String): Intent {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            f.name,
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * 160×90 thumbnail of a LUT. [frameSlog] is the current frame in Samsung Log (or null for the
     * synthetic chart); [frameKey] identifies it for the cache.
     */
    fun thumbnail(lut: UserLut, frameSlog: FloatArray? = null, frameKey: String = "chart"): ImageBitmap? {
        val key = "${lut.id}|${lut.espacoEntrada}|$frameKey"
        thumbCache[key]?.let { return it }
        return runCatching {
            val slog = frameSlog ?: chartSlog ?: SyntheticChart.render(160, 90).also { chartSlog = it }
            val base = thumbBase ?: LutFactory.base(17, 2.4, LookCatalog.presets.base).also { thumbBase = it }
            val px = LutThumbs.render(slog, lib.load(lut.id), lut.espacoEntrada, base)
            Bitmap.createBitmap(px, 160, 90, Bitmap.Config.ARGB_8888).asImageBitmap().also { thumbCache[key] = it }
        }.onFailure { ErrorLog.record("lut.thumb", it) }.getOrNull()
    }
}
