package io.github.ninock.pocketlauncher.core.backup

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.util.Base64

/**
 * Settings as JSON, each value with its type, so it reads back exactly as it was stored (an Int stays an Int, a set a
 * set): `{"key": {"type": "int", "value": 3}, …}`. The types are those a DataStore of preferences holds: boolean, int,
 * long, float, double, string, bytes (Base64) and strings (a set). A backup file (L2) and the instrumented tests' guard
 * of the owner's settings both write settings this way.
 */
object SettingsJson {
    /** [settings] as JSON, keys sorted. Throws [IllegalArgumentException] on a value of any other type. */
    fun encode(settings: Map<String, Any>): JsonObject = JsonObject(
        settings.toSortedMap().mapValues { (key, value) ->
            val (type, json) = when (value) {
                is Boolean -> "boolean" to JsonPrimitive(value)
                is Int -> "int" to JsonPrimitive(value)
                is Long -> "long" to JsonPrimitive(value)
                is Float -> "float" to JsonPrimitive(value)
                is Double -> "double" to JsonPrimitive(value)
                is String -> "string" to JsonPrimitive(value)
                is ByteArray -> "bytes" to JsonPrimitive(Base64.getEncoder().encodeToString(value))
                is Set<*> -> "strings" to JsonArray(value.map { JsonPrimitive(it as String) })
                else -> throw IllegalArgumentException("Setting $key has a value of an unknown type")
            }
            JsonObject(mapOf("type" to JsonPrimitive(type), "value" to json))
        },
    )

    /** The inverse of [encode]. Throws (an [IllegalArgumentException] or a [NoSuchElementException]) on anything it can't read. */
    fun decode(json: JsonElement): Map<String, Any> = json.jsonObject.mapValues { (key, entry) ->
        val value = entry.jsonObject.getValue("value")
        when (val type = entry.jsonObject.getValue("type").jsonPrimitive.content) {
            "boolean" -> value.jsonPrimitive.boolean
            "int" -> value.jsonPrimitive.int
            "long" -> value.jsonPrimitive.long
            "float" -> value.jsonPrimitive.float
            "double" -> value.jsonPrimitive.double
            "string" -> value.jsonPrimitive.content
            "bytes" -> Base64.getDecoder().decode(value.jsonPrimitive.content)
            "strings" -> value.jsonArray.mapTo(LinkedHashSet()) { it.jsonPrimitive.content }
            else -> throw IllegalArgumentException("Setting $key has an unknown type $type")
        }
    }
}
