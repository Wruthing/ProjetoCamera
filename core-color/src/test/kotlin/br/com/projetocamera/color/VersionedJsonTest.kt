package br.com.projetocamera.color

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** P5.7: the index files of older versions are read by this one (migrations tested). */
class VersionedJsonTest {
    @Serializable data class Item(val id: String, val nome: String = "")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun readsV1BareListAndWritesV2() {
        val v1 = """[{"id":"a","nome":"A"},{"id":"b"}]"""
        val d = VersionedJson.decode(json, Item.serializer(), v1)
        assertEquals(1, d.version); assertEquals(listOf(Item("a", "A"), Item("b")), d.items)
        val v2 = VersionedJson.encode(json, Item.serializer(), d.items)
        val back = VersionedJson.decode(json, Item.serializer(), v2)
        assertEquals(2, back.version); assertEquals(d.items, back.items)
    }

    @Test fun aNewerVersionIsStillRead() {
        val v9 = """{"versao":9,"itens":[{"id":"x","nome":"X","campoNovo":true}],"outro":1}"""
        val d = VersionedJson.decode(json, Item.serializer(), v9)
        assertEquals(9, d.version); assertEquals(listOf(Item("x", "X")), d.items)
    }

    @Test fun lutLibraryFromV250KeepsItsLuts() {
        // the library as v2.5.0 left it: index.json as a bare list
        val dir = Files.createTempDirectory("libv1").toFile()
        val lib0 = LutLibrary(dir)
        val r = lib0.importCube("meu.cube", StringBuilder().also { sb -> java.io.StringWriter().also { Lut3D.generate(3) { r, g, b, o -> o[0] = r; o[1] = g; o[2] = b }.writeCube(it); sb.append(it) } }.toString().byteInputStream())
        val id = (r as ImportResult.Added).lut.id
        val idx = dir.resolve("index.json")
        val asV1 = Json { encodeDefaults = true }.encodeToString(kotlinx.serialization.builtins.ListSerializer(UserLut.serializer()), lib0.items)
        idx.writeText(asV1)
        val lib = LutLibrary(dir)
        assertEquals(listOf(id), lib.items.filter { !it.incluido }.map { it.id })
        assertEquals(3, lib.load(id).size)
    }
}
