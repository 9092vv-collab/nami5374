package space.sgu.next.core.storage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Shared JSON codec and safe accessors for legacy-compatible unknown-field-preserving documents. */
object JsonCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    fun parseObjectOrNull(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    }

    fun parseArrayOrNull(raw: String?): JsonArray? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
    }

    fun encode(element: JsonElement): String = json.encodeToString(JsonElement.serializer(), element)
}

fun JsonObject?.string(key: String): String = (this?.get(key) as? JsonPrimitive)?.contentOrNull ?: ""
fun JsonObject?.stringOrNull(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
fun JsonObject?.boolean(key: String, default: Boolean = false): Boolean = (this?.get(key) as? JsonPrimitive)?.booleanOrNull ?: default
fun JsonObject?.longOrNull(key: String): Long? = (this?.get(key) as? JsonPrimitive)?.longOrNull
fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject
fun JsonObject?.objList(key: String): List<JsonObject> = (this?.get(key) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
fun JsonObject?.stringList(key: String): List<String> = (this?.get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
