package br.com.projetocamera.gallery

import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.StackEntry
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the app produced (N3 item 1). */
@Serializable
enum class ItemType { VIDEO_EXPORTADO, VIDEO_CAMERA, FOTO_REVELADA, FOTO_LOG, DNG, CUBE, OUTRO }

/**
 * Metadata the MediaStore does not keep, stored in filesDir/galeria.json, keyed by the MediaStore
 * content URI. Every output point of the app (Transcoder, Camera, Photo, CubeExport) writes one.
 */
@Serializable
data class ItemMeta(
    val uri: String,
    val tipo: ItemType,
    val grupoId: String? = null,
    val lookId: String? = null,
    val intensidade: Double? = null,
    val ajustes: LookAdjust? = null,
    val gama: Double? = null,
    val pilha: List<StackEntry> = emptyList(),
    val entrada: Int? = null,
    val origemUri: String? = null,
    val origemNome: String? = null,
    val fps: Double? = null,
    val largura: Int? = null,
    val altura: Int? = null,
    val bits: Int? = null,
    val bitrate: Int? = null,
    val lente: String? = null,
    val iso: Int? = null,
    val velocidadeNs: Long? = null,
    val wbK: Int? = null,
    val ev: Double? = null,
    val favorito: Boolean = false,
    val criadoEm: Long = 0,
    /** what the export changed or could not keep (P3.6): shown as a card in the detail */
    val relatorio: List<String> = emptyList(),
    /** exported piece of the source (P3.1), in µs */
    val corteInicioUs: Long? = null,
    val corteFimUs: Long? = null,
)

/** A row read from the MediaStore (only what the gallery needs). */
data class StoreRow(
    val uri: String,
    val name: String,
    val mime: String,
    val relativePath: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    /** stable key shared with [ItemMeta.uri]: "ms:<MediaStore _ID>" (the files table id is unique) */
    val key: String = uri,
)

/** MediaStore row + our metadata. */
data class GalleryItem(val row: StoreRow, val meta: ItemMeta) {
    val uri get() = row.uri
    val key get() = row.key
    val type get() = meta.tipo
    val isVideo get() = type == ItemType.VIDEO_CAMERA || type == ItemType.VIDEO_EXPORTADO || row.mime.startsWith("video/")
    val isRaw get() = type == ItemType.DNG
    val isLog get() = type == ItemType.FOTO_LOG || (type == ItemType.VIDEO_CAMERA && meta.entrada == 1)
}

enum class GalleryFilter { TUDO, VIDEOS, FOTOS, RAW, LOG, LUTS, FAVORITOS }
enum class GallerySort { DATA_DESC, DATA_ASC, TAMANHO_DESC, NOME }

object GalleryLogic {
    /** Folders the app writes to (RELATIVE_PATH prefixes). */
    val FOLDERS = listOf("Movies/ProjetoCamera/", "Pictures/ProjetoCamera/", "Documents/ProjetoCamera/", "Download/ProjetoCamera/")

    /** Type for files that have no metadata yet (made by v0.2.0 or copied into our folders). */
    fun guessType(r: StoreRow): ItemType {
        val n = r.name.lowercase()
        return when {
            n.endsWith(".cube") -> ItemType.CUBE
            n.endsWith(".dng") -> ItemType.DNG
            n.contains("_log") && (n.endsWith(".tif") || n.endsWith(".tiff") || n.endsWith(".jpg")) -> ItemType.FOTO_LOG
            r.mime.startsWith("video/") && r.relativePath.startsWith("Movies/ProjetoCamera") -> ItemType.VIDEO_EXPORTADO
            r.mime.startsWith("video/") -> ItemType.VIDEO_CAMERA
            r.mime.startsWith("image/") -> ItemType.FOTO_REVELADA
            else -> ItemType.OUTRO
        }
    }

    /**
     * Joins MediaStore rows with the index. Rows without metadata are re-indexed with a guessed
     * type; metadata whose file left the MediaStore is dropped (returned in [Merge.orphans]).
     */
    data class Merge(val items: List<GalleryItem>, val newMeta: List<ItemMeta>, val orphans: List<ItemMeta>)

    fun merge(rows: List<StoreRow>, index: List<ItemMeta>): Merge {
        val byUri = index.associateBy { it.uri }
        val newMeta = ArrayList<ItemMeta>()
        val items = rows.map { r ->
            val m = byUri[r.key] ?: ItemMeta(r.key, guessType(r), criadoEm = r.dateMs).also { newMeta += it }
            GalleryItem(r, m)
        }
        val present = rows.mapTo(HashSet()) { it.key }
        return Merge(items, newMeta, index.filter { it.uri !in present })
    }

    fun filter(items: List<GalleryItem>, f: GalleryFilter, query: String = ""): List<GalleryItem> {
        val q = query.trim().lowercase()
        return items.filter { i ->
            val okType = when (f) {
                GalleryFilter.TUDO -> true
                GalleryFilter.VIDEOS -> i.isVideo
                GalleryFilter.FOTOS -> i.type == ItemType.FOTO_REVELADA || i.type == ItemType.FOTO_LOG || i.type == ItemType.DNG
                GalleryFilter.RAW -> i.isRaw
                GalleryFilter.LOG -> i.isLog
                GalleryFilter.LUTS -> i.type == ItemType.CUBE
                GalleryFilter.FAVORITOS -> i.meta.favorito
            }
            okType && (q.isEmpty() || i.row.name.lowercase().contains(q) || (i.meta.lookId?.lowercase()?.contains(q) == true) ||
                (i.meta.origemNome?.lowercase()?.contains(q) == true))
        }
    }

    fun sort(items: List<GalleryItem>, s: GallerySort): List<GalleryItem> = when (s) {
        GallerySort.DATA_DESC -> items.sortedByDescending { it.row.dateMs }
        GallerySort.DATA_ASC -> items.sortedBy { it.row.dateMs }
        GallerySort.TAMANHO_DESC -> items.sortedByDescending { it.row.sizeBytes }
        GallerySort.NOME -> items.sortedBy { it.row.name.lowercase() }
    }

    /** Day sections in display order (by the sorted list's order). */
    fun groupByDay(items: List<GalleryItem>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<GalleryItem>>> {
        val out = LinkedHashMap<LocalDate, MutableList<GalleryItem>>()
        for (i in items) out.getOrPut(Instant.ofEpochMilli(i.row.dateMs).atZone(zone).toLocalDate()) { ArrayList() } += i
        return out.map { it.key to it.value }
    }

    /** Other files of the same shot/export (Log × revealed, DNG...). */
    fun group(items: List<GalleryItem>, item: GalleryItem): List<GalleryItem> =
        item.meta.grupoId?.let { g -> items.filter { it.meta.grupoId == g } } ?: listOf(item)

    /** Before/after pair: the Log/DNG original against the revealed photo of the same group. */
    fun compareOriginal(items: List<GalleryItem>, item: GalleryItem): GalleryItem? {
        val g = group(items, item).filter { it.key != item.key }
        return when (item.type) {
            ItemType.FOTO_REVELADA -> g.firstOrNull { it.type == ItemType.FOTO_LOG && !it.row.mime.contains("tiff") } ?: g.firstOrNull { it.type == ItemType.FOTO_LOG }
            ItemType.FOTO_LOG -> g.firstOrNull { it.type == ItemType.FOTO_REVELADA }
            else -> null
        }
    }
}
