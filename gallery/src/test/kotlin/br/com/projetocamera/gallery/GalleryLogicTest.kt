package br.com.projetocamera.gallery

import br.com.projetocamera.color.StackEntry
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class GalleryLogicTest {
    private val day = 86_400_000L
    private fun row(id: Int, name: String, mime: String, path: String, date: Long, size: Long = 100) =
        StoreRow("content://media/external/file/$id", name, mime, path, size, date)

    private val rows = listOf(
        row(1, "clipe_01_CORINGA.mp4", "video/mp4", "Movies/ProjetoCamera/", 10 * day + 5),
        row(2, "IMG_0001.dng", "image/x-adobe-dng", "Pictures/ProjetoCamera/", 11 * day + 1),
        row(3, "IMG_0001_log.tif", "image/tiff", "Pictures/ProjetoCamera/", 11 * day + 2),
        row(4, "IMG_0001.jpg", "image/jpeg", "Pictures/ProjetoCamera/", 11 * day + 3),
        row(5, "look.cube", "application/octet-stream", "Download/ProjetoCamera/", 9 * day, 5000),
    )

    @Test fun mergeReindexesAndDropsOrphans() {
        val index = listOf(
            ItemMeta(rows[1].uri, ItemType.DNG, grupoId = "g1"),
            ItemMeta(rows[2].uri, ItemType.FOTO_LOG, grupoId = "g1"),
            ItemMeta(rows[3].uri, ItemType.FOTO_REVELADA, grupoId = "g1", lookId = "05_Retrato_Pele", favorito = true),
            ItemMeta("content://media/external/file/99", ItemType.VIDEO_EXPORTADO),
        )
        val m = GalleryLogic.merge(rows, index)
        assertEquals(5, m.items.size)
        assertEquals(2, m.newMeta.size) // video + cube from older versions
        assertEquals(ItemType.VIDEO_EXPORTADO, m.newMeta.first { it.uri == rows[0].uri }.tipo)
        assertEquals(ItemType.CUBE, m.newMeta.first { it.uri == rows[4].uri }.tipo)
        assertEquals(listOf("content://media/external/file/99"), m.orphans.map { it.uri })
    }

    @Test fun filtersSearchAndSort() {
        val items = GalleryLogic.merge(rows, listOf(ItemMeta(rows[3].uri, ItemType.FOTO_REVELADA, lookId = "05_Retrato_Pele", favorito = true))).items
        assertEquals(1, GalleryLogic.filter(items, GalleryFilter.VIDEOS).size)
        assertEquals(1, GalleryLogic.filter(items, GalleryFilter.RAW).size)
        assertEquals(1, GalleryLogic.filter(items, GalleryFilter.LOG).size)
        assertEquals(1, GalleryLogic.filter(items, GalleryFilter.LUTS).size)
        assertEquals(1, GalleryLogic.filter(items, GalleryFilter.FAVORITOS).size)
        assertEquals(3, GalleryLogic.filter(items, GalleryFilter.FOTOS).size)
        assertEquals(1, GalleryLogic.filter(items, GalleryFilter.TUDO, "retrato").size)
        assertEquals("IMG_0001.jpg", GalleryLogic.sort(items, GallerySort.DATA_DESC).first().row.name)
        assertEquals("look.cube", GalleryLogic.sort(items, GallerySort.TAMANHO_DESC).first().row.name)
        val days = GalleryLogic.groupByDay(GalleryLogic.sort(items, GallerySort.DATA_DESC), ZoneOffset.UTC)
        assertEquals(listOf(3, 1, 1), days.map { it.second.size })
    }

    @Test fun groupsAndBeforeAfter() {
        val index = listOf(
            ItemMeta(rows[1].uri, ItemType.DNG, grupoId = "g1"),
            ItemMeta(rows[2].uri, ItemType.FOTO_LOG, grupoId = "g1"),
            ItemMeta(rows[3].uri, ItemType.FOTO_REVELADA, grupoId = "g1"),
        )
        val items = GalleryLogic.merge(rows, index).items
        val revealed = items.first { it.type == ItemType.FOTO_REVELADA }
        assertEquals(3, GalleryLogic.group(items, revealed).size)
        assertEquals(rows[2].uri, GalleryLogic.compareOriginal(items, revealed)!!.uri)
        assertNull(GalleryLogic.compareOriginal(items, items.first { it.type == ItemType.CUBE }))
    }

    @Test fun indexSerializationRoundTrip() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val list = listOf(ItemMeta("u", ItemType.VIDEO_EXPORTADO, lookId = "x", pilha = listOf(StackEntry("l1", 0.5)), fps = 23.976, bits = 10))
        val back = json.decodeFromString(ListSerializer(ItemMeta.serializer()), json.encodeToString(ListSerializer(ItemMeta.serializer()), list))
        assertEquals(list, back)
        assertTrue(json.decodeFromString(ListSerializer(ItemMeta.serializer()), """[{"uri":"u","tipo":"CUBE","novo":1}]""").single().tipo == ItemType.CUBE)
    }
}
