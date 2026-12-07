package io.github.ninock.pocketlauncher.core.backup

import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupSettingsTest {
    private val mapping = SerialMapping(
        listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(10, ProfileKind.WORK)),
        listOf(BackupProfile(0, ProfileKind.PERSONAL)),
    )

    @Test fun settingsJson_roundTripsEveryType() {
        val settings = mapOf(
            "b" to true,
            "i" to 3,
            "l" to (1L shl 40),
            "f" to 1.5f,
            "d" to 2.25,
            "s" to "text",
            "bytes" to byteArrayOf(1, 2, 3),
            "set" to setOf("a", "b"),
        )
        val back = SettingsJson.decode(Json.parseToJsonElement(SettingsJson.encode(settings).toString()))
        assertEquals(settings.keys, back.keys)
        assertEquals(settings - "bytes", back - "bytes")
        assertArrayEquals(byteArrayOf(1, 2, 3), back["bytes"] as ByteArray)
        // Types survive: an Int stays an Int, a Long a Long, a Float a Float.
        assertEquals(Int::class.javaObjectType, back.getValue("i")::class.javaObjectType)
        assertEquals(Long::class.javaObjectType, back.getValue("l")::class.javaObjectType)
        assertEquals(Float::class.javaObjectType, back.getValue("f")::class.javaObjectType)
    }

    @Test fun settingsJson_refusesWhatItCannotRead() {
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.encode(mapOf("x" to listOf(1))) }
        val unknownType = JsonObject(mapOf("x" to JsonObject(mapOf("type" to JsonPrimitive("date"), "value" to JsonPrimitive(1)))))
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.decode(unknownType) }
        val badInt = JsonObject(mapOf("x" to JsonObject(mapOf("type" to JsonPrimitive("int"), "value" to JsonPrimitive("many")))))
        assertThrows(IllegalArgumentException::class.java) { SettingsJson.decode(badInt) }
        assertThrows(NoSuchElementException::class.java) { SettingsJson.decode(JsonObject(mapOf("x" to JsonObject(emptyMap())))) }
    }

    @Test fun settingsToBackUp_leavesOutTheExcludedKeys() {
        val stored = mapOf("home_columns" to 5, "onboarding_done" to true, "newer_feature" to "x")
        assertEquals(mapOf("home_columns" to 5, "newer_feature" to "x"), settingsToBackUp(stored, setOf("onboarding_done")))
    }

    @Test fun settingsToRestore_replacesAllButKeepsThisPhonesExcludedValues() {
        val restored = mapOf("home_columns" to 5, "onboarding_done" to false, "theme_mode" to "DARK")
        val current = mapOf("home_columns" to 4, "onboarding_done" to true, "drawer_columns" to 6, "panel_last_tab" to "NEWS")
        val out = settingsToRestore(restored, current, setOf("onboarding_done", "panel_last_tab", "home_role_asked"), mapping)
        assertEquals(mapOf("home_columns" to 5, "theme_mode" to "DARK", "onboarding_done" to true, "panel_last_tab" to "NEWS"), out)
    }

    @Test fun settingsToRestore_movesTheAppsSettingsName() {
        val sep = SerialMapping.PART_SEPARATOR
        val restored = mapOf(
            "hidden_apps" to setOf("com.a/com.a.Main#0", "com.b/com.b.Main#10"),
            "app_labels" to setOf("com.a/com.a.Main#0${sep}Mail", "com.b/com.b.Main#10${sep}Work mail"),
            "gesture_app" to "com.b/com.b.Main#10",
            "search_bar_items" to "VOICE:1,LENS:0",
        )
        val out = settingsToRestore(restored, emptyMap(), emptySet(), mapping)
        assertEquals(
            mapOf(
                "hidden_apps" to setOf("com.a/com.a.Main#0"),
                "app_labels" to setOf("com.a/com.a.Main#0${sep}Mail"),
                "search_bar_items" to "VOICE:1,LENS:0",
            ),
            out,
        )
    }

    @Test fun settingsToBackUp_ofNothing_orWithNothingExcluded() {
        assertEquals(emptyMap<String, Any>(), settingsToBackUp(emptyMap(), setOf("a")))
        val stored = mapOf("a" to 1, "b" to "two")
        assertEquals(stored, settingsToBackUp(stored, emptySet()))
        assertEquals(emptyMap<String, Any>(), settingsToBackUp(stored, setOf("a", "b", "c")))
    }

    @Test fun settingsToRestore_ofNothing_isOnlyThisPhonesExcludedValues() {
        assertEquals(emptyMap<String, Any>(), settingsToRestore(emptyMap(), emptyMap(), setOf("x"), mapping))
        assertEquals(mapOf("x" to 1), settingsToRestore(emptyMap(), mapOf("x" to 1, "y" to 2), setOf("x"), mapping))
    }

    @Test fun settingsToRestore_anExcludedKeyThisPhoneNeverSet_staysUnset() {
        assertEquals(mapOf("a" to 1), settingsToRestore(mapOf("a" to 1, "x" to 9), mapOf("a" to 0), setOf("x"), mapping))
    }

    @Test fun settingsToRestore_anExcludedValueIsNotMovedByTheMapping() {
        // This phone's own value is written back as it is, even when it looks like an app of an unmapped profile.
        val current = mapOf("x" to "com.a/com.a.Main#10")
        assertEquals(current, settingsToRestore(emptyMap(), current, setOf("x"), mapping))
    }

    @Test fun settingsToRestore_passesOtherTypesThroughUntouched() {
        val bytes = byteArrayOf(1, 2)
        val restored = mapOf("b" to true, "i" to 3, "l" to 4L, "f" to 1.5f, "d" to 2.5, "bytes" to bytes)
        val out = settingsToRestore(restored, emptyMap(), emptySet(), mapping)
        assertEquals(restored.keys, out.keys)
        assertEquals(true, out["b"])
        assertEquals(4L, out["l"])
        assertEquals(1.5f, out["f"])
        assertEquals(2.5, out["d"])
        assertSame(bytes, out["bytes"])
    }

    @Test fun settingsToRestore_aSetLosingEveryEntry_staysAsAnEmptySet() {
        // The key remains (a set that is empty), unlike a string naming an unmappable app, whose key goes.
        val restored = mapOf("hidden_apps" to setOf("com.b/com.b.Main#10"), "gesture_app" to "com.b/com.b.Main#10")
        assertEquals(mapOf("hidden_apps" to emptySet<String>()), settingsToRestore(restored, emptyMap(), emptySet(), mapping))
    }

    @Test fun settingsToRestore_dropsSetEntriesThatAreNotStrings() {
        val out = settingsToRestore(mapOf("odd" to setOf("keep", 7, "com.a/com.a.Main#0")), emptyMap(), emptySet(), mapping)
        assertEquals(mapOf("odd" to setOf("keep", "com.a/com.a.Main#0")), out)
    }

    @Test fun settingsToRestore_aSetOfTextMovedToTheSameValueAsAnother_collapses() {
        val twoProfiles = SerialMapping(
            listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(5, ProfileKind.PERSONAL)),
            listOf(BackupProfile(0, ProfileKind.PERSONAL)),
        )
        val out = settingsToRestore(mapOf("apps" to setOf("com.a/com.a.Main#0", "com.a/com.a.Main#5")), emptyMap(), emptySet(), twoProfiles)
        assertEquals(mapOf("apps" to setOf("com.a/com.a.Main#0")), out)
    }
}
