package br.com.projetocamera.color

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Index files with a version (P5.7): luts/index.json and galeria.json are written as
 * {"versao": 2, "itens": [...]}. Version 1 (up to v2.5.0) was the bare list; it is still read, so
 * updating the app never loses the library or the gallery. A newer version than this app knows
 * is read too (unknown fields are ignored) instead of being thrown away.
 */
object VersionedJson {
    const val CURRENT = 2

    class Decoded<T>(val version: Int, val items: List<T>)

    fun <T> decode(json: Json, ser: KSerializer<T>, text: String): Decoded<T> {
        val el = json.parseToJsonElement(text)
        return when (el) {
            is JsonArray -> Decoded(1, json.decodeFromJsonElement(ListSerializer(ser), el))
            is JsonObject -> {
                val v = (el["versao"] as? JsonPrimitive)?.intOrNull ?: 1
                val items = el["itens"]?.let { json.decodeFromJsonElement(ListSerializer(ser), it) } ?: emptyList()
                Decoded(v, items)
            }
            else -> throw IllegalArgumentException("índice inválido")
        }
    }

    fun <T> encode(json: Json, ser: KSerializer<T>, items: List<T>): String = json.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("versao", JsonPrimitive(CURRENT))
        put("itens", json.encodeToJsonElement(ListSerializer(ser), items))
    })

    @Suppress("unused") private fun keep(p: JsonPrimitive) = p.jsonPrimitive
}
