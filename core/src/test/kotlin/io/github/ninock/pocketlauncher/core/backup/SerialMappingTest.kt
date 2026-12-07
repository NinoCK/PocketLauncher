package io.github.ninock.pocketlauncher.core.backup

import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SerialMappingTest {
    private val from = listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(10, ProfileKind.WORK))
    private val withWork = SerialMapping(from, listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(14, ProfileKind.WORK)))
    private val withoutWork = SerialMapping(from, listOf(BackupProfile(0, ProfileKind.PERSONAL)))

    @Test fun serials_mapPersonalToPersonalAndWorkToWork() {
        assertEquals(0L, withWork.serial(0))
        assertEquals(14L, withWork.serial(10))
        assertEquals(0L, withWork.personal)
    }

    @Test fun serials_workWithoutAWorkProfileHere_mapsToNothing() {
        assertNull(withoutWork.serial(10))
        assertNull(withoutWork.serial(99))
    }

    @Test fun serials_personalUserWithAnotherSerialHere_stillMaps() {
        val mapping = SerialMapping(listOf(BackupProfile(5, ProfileKind.PERSONAL)), listOf(BackupProfile(0, ProfileKind.PERSONAL)))
        assertEquals(0L, mapping.serial(5))
        assertEquals("com.app/com.app.Main#0", mapping.text("com.app/com.app.Main#5"))
    }

    @Test fun text_movesAFlattenedAppKey() {
        assertEquals("com.app/com.app.Main#14", withWork.text("com.app/com.app.Main#10"))
        assertEquals("com.app/com.app.Main#0", withWork.text("com.app/com.app.Main#0"))
    }

    @Test fun text_appInAProfileThisPhoneLacks_isDropped() {
        assertNull(withoutWork.text("com.app/com.app.Main#10"))
    }

    @Test fun text_keepsWhatIsNoAppKey() {
        val plain = "DOUBLE_TAP"
        assertSame(plain, withoutWork.text(plain))
        // Looks a little like a key, but "https:" is no package name.
        assertEquals("https://example.com/page#10", withoutWork.text("https://example.com/page#10"))
        assertEquals("{\"name\":\"Athens #10\"}", withoutWork.text("{\"name\":\"Athens #10\"}"))
    }

    @Test fun text_keyInAProfileTheBackupDidNotRecord_isKept() {
        // Private space, say: never mapped, and never guessed at.
        assertEquals("com.app/com.app.Main#77", withoutWork.text("com.app/com.app.Main#77"))
    }

    @Test fun text_mapsEachPartOfAMapEntry() {
        val sep = SerialMapping.PART_SEPARATOR
        assertEquals("com.app/com.app.Main#14${sep}My app", withWork.text("com.app/com.app.Main#10${sep}My app"))
        assertNull(withoutWork.text("com.app/com.app.Main#10${sep}My app"))
        assertEquals("com.app/com.app.Main#0${sep}My app", withoutWork.text("com.app/com.app.Main#0${sep}My app"))
    }

    @Test fun extras_moveAppsAndDropThoseWithoutAProfile() {
        val extras = mapOf("gesture.app" to "com.app/com.app.Main#10", "look.tint" to "#10", "stack.id" to "abc")
        assertEquals(mapOf("gesture.app" to "com.app/com.app.Main#14", "look.tint" to "#10", "stack.id" to "abc"), withWork.extras(extras))
        assertEquals(mapOf("look.tint" to "#10", "stack.id" to "abc"), withoutWork.extras(extras))
    }

    @Test fun extras_unchangedIsSameInstance() {
        val extras = mapOf("stack.id" to "abc", "gesture.app" to "com.app/com.app.Main#0")
        assertSame(extras, withWork.extras(extras))
    }

    @Test fun personal_isNullWhenTheBackupRecordedNoPersonalProfile() {
        val workOnly = SerialMapping(listOf(BackupProfile(10, ProfileKind.WORK)), listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(14, ProfileKind.WORK)))
        assertNull(workOnly.personal)
        assertEquals(14L, workOnly.serial(10))
    }

    @Test fun serials_ofSeveralProfilesOfOneKind_mapToTheFirstOnThisPhone() {
        val mapping = SerialMapping(
            listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(10, ProfileKind.WORK), BackupProfile(11, ProfileKind.WORK)),
            listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(14, ProfileKind.WORK), BackupProfile(15, ProfileKind.WORK)),
        )
        assertEquals(14L, mapping.serial(10))
        assertEquals(14L, mapping.serial(11))
    }

    @Test fun serials_ofABackupWithNoProfiles_mapToNothing() {
        val mapping = SerialMapping(emptyList(), listOf(BackupProfile(0, ProfileKind.PERSONAL)))
        assertNull(mapping.personal)
        assertNull(mapping.serial(0))
        assertEquals("com.app/com.app.Main#0", mapping.text("com.app/com.app.Main#0"))
    }

    @Test fun text_emptyAndHashFreeTextIsKept() {
        assertSame("", withoutWork.text(""))
        assertSame("a#b", withoutWork.text("a#b"))
    }

    @Test fun text_aMalformedKeyIsKept() {
        // No slash, a slash after the hash, a serial that is no number, an empty package or activity: AppKey.parse refuses all.
        for (text in listOf("com.app#10", "com.app#10/com.app.Main", "com.app/com.app.Main#ten", "/com.app.Main#10", "com.app/#10", "com.app/com.app.Main#")) {
            assertSame(text, withoutWork.text(text))
        }
    }

    @Test fun text_aKeyWithAnotherPackageOrClassShape_isNotMoved() {
        // One-segment package, a digit first, a space in the class: none is a name Android hands out.
        for (text in listOf("app/com.app.Main#10", "1com.app/com.app.Main#10", "com.app/com.app Main#10", "com./com.app.Main#10")) {
            assertEquals(text, withoutWork.text(text))
            assertEquals(text, withWork.text(text))
        }
    }

    @Test fun text_aClassWithInnerClassMarkerOrUnderscoresIsMoved() {
        assertEquals("com.my_app.x/com.my_app.Main\$Inner_1#14", withWork.text("com.my_app.x/com.my_app.Main\$Inner_1#10"))
    }

    @Test fun text_theSerialBoundary_onlyRecordedSerialsMove() {
        assertEquals("com.app/com.app.Main#14", withWork.text("com.app/com.app.Main#10"))
        assertEquals("com.app/com.app.Main#11", withWork.text("com.app/com.app.Main#11"))
        assertEquals("com.app/com.app.Main#9", withWork.text("com.app/com.app.Main#9"))
        assertEquals("com.app/com.app.Main#-1", withWork.text("com.app/com.app.Main#-1"))
    }

    @Test fun text_oneUnmappableAppDropsTheWholeValue_evenAfterAMovableOne() {
        val sep = SerialMapping.PART_SEPARATOR
        assertNull(withoutWork.text("com.a/com.a.Main#0${sep}com.b/com.b.Main#10"))
        assertNull(withoutWork.text("com.b/com.b.Main#10${sep}com.a/com.a.Main#0"))
    }

    @Test fun text_everyPartOfAValueIsMoved() {
        val sep = SerialMapping.PART_SEPARATOR
        assertEquals("com.a/com.a.Main#0${sep}com.b/com.b.Main#14", withWork.text("com.a/com.a.Main#0${sep}com.b/com.b.Main#10"))
        // An empty part (a trailing separator) is no key and stays as it is.
        assertEquals("com.b/com.b.Main#14${sep}", withWork.text("com.b/com.b.Main#10${sep}"))
    }

    @Test fun text_aValueUnchangedByTheMove_isTheSameInstance() {
        val sep = SerialMapping.PART_SEPARATOR
        val text = "com.a/com.a.Main#0${sep}note"
        assertSame(text, withWork.text(text))
    }

    @Test fun extras_aMapWithNothingInIt_isTheSameInstance() {
        val none = emptyMap<String, String>()
        assertSame(none, withoutWork.extras(none))
    }

    @Test fun extras_allDroppedLeavesAnEmptyMap() {
        assertEquals(emptyMap<String, String>(), withoutWork.extras(mapOf("a" to "com.app/com.app.Main#10")))
    }

    @Test fun extras_keepTheOrderOfTheKeysThatStay() {
        val moved = withWork.extras(linkedMapOf("z" to "1", "a" to "com.app/com.app.Main#10", "m" to "2"))
        assertEquals(listOf("z", "a", "m"), moved.keys.toList())
    }
}
