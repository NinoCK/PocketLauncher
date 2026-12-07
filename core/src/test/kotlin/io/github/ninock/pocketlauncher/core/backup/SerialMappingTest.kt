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
}
