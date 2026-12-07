package io.github.ninock.pocketlauncher.core.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsJsonTest {
    private fun entry(type: String, value: JsonElement) =
        JsonObject(mapOf("type" to JsonPrimitive(type), "value" to value))

    private fun decode1(type: String, value: JsonElement): Any =
        SettingsJson.decode(JsonObject(mapOf("k" to entry(type, value)))).getValue("k")

    private fun roundTrip(settings: Map<String, Any>) = SettingsJson.decode(Json.parseToJsonElement(SettingsJson.encode(settings).toString()))

    @Test fun encode_writesEachValueWithItsType() {
        val json = SettingsJson.encode(mapOf("b" to true, "i" to 3, "s" to "x", "set" to setOf("a")))
        assertEquals("""{"b":{"type":"boolean","value":true},"i":{"type":"int","value":3},"s":{"type":"string","value":"x"},"set":{"type":"strings","value":["a"]}}""", json.toString())
    }

    @Test fun encode_sortsTheKeys() {
        assertEquals(listOf("a", "b", "c"), SettingsJson.encode(mapOf("c" to 1, "a" to 2, "b" to 3)).keys.toList())
    }

    @Test fun encode_bytesAreBase64() {
        val json = SettingsJson.encode(mapOf("k" to byteArrayOf(1, 2, 3)))
        assertEquals("AQID", ((json.getValue("k") as JsonObject).getValue("value") as JsonPrimitive).content)
    }

    @Test fun nothing_roundTripsAsNothing() {
        assertEquals("{}", SettingsJson.encode(emptyMap()).toString())
        assertEquals(emptyMap<String, Any>(), roundTrip(emptyMap()))
    }

    @Test fun emptyValues_roundTrip() {
        val back = roundTrip(mapOf("s" to "", "set" to emptySet<String>(), "bytes" to ByteArray(0)))
        assertEquals("", back["s"])
        assertEquals(emptySet<String>(), back["set"])
        assertArrayEquals(ByteArray(0), back["bytes"] as ByteArray)
    }

    @Test fun limits_roundTripExactly() {
        val settings = mapOf(
            "intMax" to Int.MAX_VALUE,
            "intMin" to Int.MIN_VALUE,
            "longMax" to Long.MAX_VALUE,
            "longMin" to Long.MIN_VALUE,
            "float" to Float.MIN_VALUE,
            "double" to Double.MAX_VALUE,
            "inexact" to 0.1,
        )
        assertEquals(settings, roundTrip(settings))
    }

    @Test fun aLongThatFitsAnInt_staysALong() {
        assertEquals(Long::class.javaObjectType, roundTrip(mapOf("k" to 5L)).getValue("k")::class.javaObjectType)
        assertEquals(Double::class.javaObjectType, roundTrip(mapOf("k" to 5.0)).getValue("k")::class.javaObjectType)
    }

    @Test fun textThatLooksLikeOtherTypes_staysText() {
        val settings = mapOf("a" to "true", "b" to "12", "c" to "{\"type\":\"int\"}", "d" to "line\nbreak \"quoted\" \u001F")
        assertEquals(settings, roundTrip(settings))
    }

    @Test fun aSetKeepsItsEntries_andDropsDuplicatesAsASetDoes() {
        assertEquals(setOf("b", "a", ""), roundTrip(mapOf("k" to setOf("b", "a", ""))).getValue("k"))
        assertEquals(setOf("a", "b"), decode1("strings", JsonArray(listOf("a", "b", "a").map(::JsonPrimitive))))
    }

    @Test fun encode_refusesAValueOfAnotherType_andNamesTheKey() {
        val e = assertThrows(IllegalArgumentException::class.java) { SettingsJson.encode(mapOf("ok" to 1, "bad" to listOf("a"))) }
        assertEquals("Setting bad has a value of an unknown type", e.message)
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.encode(mapOf("k" to Unit)) }
    }

    @Test fun encode_aSetOfAnythingButStrings_isRefused() {
        assertThrows(ClassCastException::class.java) { SettingsJson.encode(mapOf("k" to setOf(1, 2))) }
    }

    @Test fun decode_anUnknownType_namesTheKeyAndTheType() {
        val e = assertThrows(IllegalArgumentException::class.java) { decode1("date", JsonPrimitive(1)) }
        assertEquals("Setting k has an unknown type date", e.message)
        // Type names are exact: not case-folded, not trimmed.
        assertThrows(IllegalArgumentException::class.java) { decode1("Int", JsonPrimitive(1)) }
        assertThrows(IllegalArgumentException::class.java) { decode1("", JsonPrimitive(1)) }
    }

    @Test fun decode_aValueOfTheWrongShapeForItsType_isRefused() {
        assertThrows(IllegalArgumentException::class.java) { decode1("int", JsonPrimitive(2.5)) }
        assertThrows(IllegalArgumentException::class.java) { decode1("int", JsonPrimitive(Int.MAX_VALUE.toLong() + 1)) }
        assertThrows(IllegalArgumentException::class.java) { decode1("long", JsonPrimitive("many")) }
        assertThrows(IllegalArgumentException::class.java) { decode1("float", JsonPrimitive("x")) }
        assertThrows(IllegalArgumentException::class.java) { decode1("double", JsonPrimitive("x")) }
        assertThrows(IllegalArgumentException::class.java) { decode1("bytes", JsonPrimitive("not base64!")) }
        assertThrows(IllegalArgumentException::class.java) { decode1("int", JsonArray(emptyList())) }
        assertThrows(IllegalArgumentException::class.java) { decode1("strings", JsonPrimitive("a")) }
        assertThrows(IllegalArgumentException::class.java) { decode1("strings", JsonArray(listOf(JsonArray(emptyList())))) }
    }

    @Test fun decode_aBooleanThatIsNeitherTrueNorFalse_isRefusedWithAnIllegalState() {
        // kotlinx reports this one as an IllegalStateException, not the IllegalArgumentException decode's KDoc names;
        // the backup reader catches every Exception, so both end as a damaged file.
        assertThrows(IllegalStateException::class.java) { decode1("boolean", JsonPrimitive("maybe")) }
        assertEquals(false, decode1("boolean", JsonPrimitive(false)))
    }

    @Test fun decode_anEntryMissingItsTypeOrItsValue_isRefused() {
        assertThrows(NoSuchElementException::class.java) { SettingsJson.decode(JsonObject(mapOf("k" to JsonObject(mapOf("value" to JsonPrimitive(1)))))) }
        assertThrows(NoSuchElementException::class.java) { SettingsJson.decode(JsonObject(mapOf("k" to JsonObject(mapOf("type" to JsonPrimitive("int")))))) }
    }

    @Test fun decode_somethingThatIsNoSettingsObject_isRefused() {
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.decode(JsonArray(emptyList())) }
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.decode(JsonPrimitive("x")) }
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.decode(JsonObject(mapOf("k" to JsonPrimitive(1)))) }
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.decode(JsonObject(mapOf("k" to entry("int", JsonPrimitive(1)).let { JsonObject(it + ("type" to JsonArray(emptyList()))) }))) }
    }

    @Test fun decode_oneBadEntryFailsTheWholeFile() {
        val json = JsonObject(mapOf("good" to entry("int", JsonPrimitive(1)), "bad" to entry("int", JsonPrimitive("x"))))
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.decode(json) }
    }
}
