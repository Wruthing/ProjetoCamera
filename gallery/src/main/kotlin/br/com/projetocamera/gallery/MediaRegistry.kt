package br.com.projetocamera.gallery

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import br.com.projetocamera.color.CubeParser
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.color.LutFactory
import br.com.projetocamera.color.LutSpace
import br.com.projetocamera.color.LutThumbs
import br.com.projetocamera.color.SyntheticChart
import br.com.projetocamera.ui.AppJson
import br.com.projetocamera.ui.ErrorLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * The gallery index (filesDir/galeria.json) plus MediaStore access. Every output of the app
 * calls [register] right after its MediaStore insert, so the gallery shows it with metadata.
 */
object MediaRegistry {
    private var file: File? = null
    private val lock = Any()
    @Volatile private var index: List<ItemMeta> = emptyList()
    private val _version = MutableStateFlow(0L)
    /** bumps on every change; the gallery reloads when it changes */
    val version: StateFlow<Long> = _version

    /** LRU of thumbnails: 1/8 of the app's memory class (P1.5; was a fixed 64 MB). */
    private var thumbs = newCache(32 * 1024 * 1024)
    private fun newCache(bytes: Int) = object : LruCache<String, Bitmap>(bytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        thumbs = newCache(br.com.projetocamera.ui.MemoryPressure.budgetBytes(ctx, 1.0 / 8))
        br.com.projetocamera.ui.MemoryPressure.register { level ->
            if (level == br.com.projetocamera.ui.MemoryPressure.Level.BACKGROUND) thumbs.evictAll() else thumbs.trimToSize(thumbs.maxSize() / 2)
        }
        file = File(ctx.filesDir, "galeria.json")
        index = runCatching { br.com.projetocamera.color.VersionedJson.decode(AppJson, ItemMeta.serializer(), file!!.readText()).items }.getOrDefault(emptyList())
    }

    fun keyOf(uri: Uri): String = runCatching { "ms:${ContentUris.parseId(uri)}" }.getOrDefault(uri.toString())

    fun meta(key: String): ItemMeta? = index.firstOrNull { it.uri == key }

    private fun persist() {
        val f = file ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(br.com.projetocamera.color.VersionedJson.encode(AppJson, ItemMeta.serializer(), index))
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }.onFailure { ErrorLog.record("gallery.index", it) }
        _version.value = _version.value + 1
    }

    /** Records metadata for a file the app just wrote. [meta].uri is replaced by the MediaStore key. */
    fun register(uri: Uri, meta: ItemMeta) {
        val m = meta.copy(uri = keyOf(uri), criadoEm = if (meta.criadoEm == 0L) System.currentTimeMillis() else meta.criadoEm)
        synchronized(lock) { index = index.filter { it.uri != m.uri } + m; persist() }
    }

    fun update(key: String, f: (ItemMeta) -> ItemMeta) {
        synchronized(lock) { index = index.map { if (it.uri == key) f(it) else it }; persist() }
    }

    fun forget(keys: Collection<String>) {
        synchronized(lock) { index = index.filter { it.uri !in keys }; persist() }
        keys.forEach { k -> thumbs.snapshot().keys.filter { it.startsWith("$k|") }.forEach { thumbs.remove(it) } }
    }

    /** Reads our folders from the MediaStore, merges with the index and fixes it (new/orphans). */
    suspend fun load(ctx: Context): List<GalleryItem> = withContext(Dispatchers.IO) {
        val rows = queryRows(ctx)
        val m = synchronized(lock) { GalleryLogic.merge(rows, index) }
        if (m.newMeta.isNotEmpty() || m.orphans.isNotEmpty()) synchronized(lock) {
            val gone = m.orphans.mapTo(HashSet()) { it.uri }
            index = index.filter { it.uri !in gone } + m.newMeta
            persist()
        }
        m.items
    }

    private fun queryRows(ctx: Context): List<StoreRow> {
        val col = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val proj = arrayOf(
            MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.RELATIVE_PATH, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT,
            MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.IS_PENDING,
        )
        val sel = GalleryLogic.FOLDERS.joinToString(" OR ", "(", ")") { "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?" } +
            " AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
        val args = GalleryLogic.FOLDERS.map { "$it%" }.toTypedArray()
        val out = ArrayList<StoreRow>()
        runCatching {
            ctx.contentResolver.query(col, proj, sel, args, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val type = c.getInt(10)
                    val uri = when (type) {
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        else -> ContentUris.withAppendedId(col, id)
                    }
                    val taken = c.getLong(6)
                    out += StoreRow(
                        uri = uri.toString(), name = c.getString(1) ?: "", mime = c.getString(2) ?: "", relativePath = c.getString(3) ?: "",
                        sizeBytes = c.getLong(4), dateMs = if (taken > 0) taken else c.getLong(5) * 1000, durationMs = c.getLong(7),
                        width = c.getInt(8), height = c.getInt(9), key = "ms:$id",
                    )
                }
            }
        }.onFailure { ErrorLog.record("gallery.query", it) }
        return out
    }

    /**
     * Preview of our 16-bit TIFFs (Android cannot decode them): the 8-bit reduced image the app
     * stores in a SubIFD (NewSubFileType 1), or the main image read and subsampled.
     */
    fun tiffPreview(ctx: Context, uri: Uri): Bitmap? = runCatching {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return null
        pfd.use {
            java.io.FileInputStream(it.fileDescriptor).channel.use { ch ->
                val t = br.com.projetocamera.image.TiffReader(ch)
                val small = t.allIfds().filter { i -> i.samplesPerPixel >= 3 }.minByOrNull { i -> i.width.toLong() * i.height } ?: return null
                val s = t.readSamples(small)
                val w = small.width; val h = small.height; val spp = small.samplesPerPixel
                val shift = if (small.bitsPerSample == 16) 8 else 0
                val px = IntArray(w * h) { p ->
                    fun c(k: Int) = ((s[p * spp + k].toInt() and 0xffff) shr shift).coerceIn(0, 255)
                    (0xff shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2)
                }
                Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            }
        }
    }.onFailure { ErrorLog.record("gallery.tiff", it) }.getOrNull()

    /** Thumbnail (cached). Media uses the system thumbnailer; .cube renders the chart through the LUT. */
    suspend fun thumbnail(ctx: Context, item: GalleryItem, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${item.key}|$px"
        thumbs.get(key)?.let { return@withContext it }
        val bmp = runCatching {
            if (item.row.name.lowercase().let { it.endsWith(".tif") || it.endsWith(".tiff") }) {
                tiffPreview(ctx, Uri.parse(item.uri))
            } else if (item.type == ItemType.CUBE) {
                val cube = ctx.contentResolver.openInputStream(Uri.parse(item.uri))!!.use { CubeParser.parse(it) }
                val base = LutFactory.base(17, 2.4, LookCatalog.presets.base)
                Bitmap.createBitmap(LutThumbs.render(SyntheticChart.render(160, 90), cube, LutSpace.SAMSUNG_LOG, base), 160, 90, Bitmap.Config.ARGB_8888)
            } else {
                ctx.contentResolver.loadThumbnail(Uri.parse(item.uri), Size(px, px), null)
            }
        }.onFailure { ErrorLog.record("gallery.thumb ${item.row.name}", it) }.getOrNull()
        bmp?.also { thumbs.put(key, it) }
    }
}
