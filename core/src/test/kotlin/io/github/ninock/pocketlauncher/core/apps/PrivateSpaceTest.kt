package io.github.ninock.pocketlauncher.core.apps

import io.github.ninock.pocketlauncher.core.drawer.drawerModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateSpaceTest {
    private val notes = AppEntry(AppKey("com.notes", "com.notes.Main", 11), "Notes", ProfileKind.PRIVATE, suspended = false)
    private val bank = AppEntry(AppKey("com.bank", "com.bank.Main", 11), "Bank", ProfileKind.PRIVATE, suspended = false)
    private val maps = AppEntry(AppKey("com.maps", "com.maps.Main", 0), "Maps", ProfileKind.PERSONAL, suspended = false)
    private val order = Comparator<String> { a, b -> a.compareTo(b, ignoreCase = true) }

    private fun space(locked: Boolean, apps: List<AppEntry> = emptyList(), hidden: Boolean = false, install: Boolean = true) =
        PrivateSpace(userSerial = 11, locked = locked, apps = apps, hiddenWhileLocked = hidden, canInstall = install)

    @Test fun noPrivateSpace_noContainer() {
        assertEquals(PrivatePlace.Absent, privatePlace(null, order))
    }

    @Test fun locked_showsTheClosedContainer() {
        assertEquals(PrivatePlace.Locked, privatePlace(space(locked = true), order))
    }

    @Test fun lockedAndHiddenWhileLocked_noWayInAtAll() {
        assertEquals(PrivatePlace.Absent, privatePlace(space(locked = true, hidden = true), order))
    }

    @Test fun unlocked_showsItsApps_byLabel_evenIfHiddenWhileLocked() {
        val place = privatePlace(space(locked = false, apps = listOf(notes, bank), hidden = true, install = false), order)
        assertEquals(PrivatePlace.Open(listOf(bank, notes), canInstall = false), place)
    }

    @Test fun unlocked_listsOnlyPrivateApps() {
        val place = privatePlace(space(locked = false, apps = listOf(notes, maps)), order)
        assertEquals(PrivatePlace.Open(listOf(notes), canInstall = true), place)
    }

    @Test fun privateApps_neverReachTheDrawerTabs() {
        val model = drawerModel(listOf(maps, notes), hasWorkProfile = true, workPaused = false, labelOrder = order)
        assertEquals(listOf(maps), model.all)
        assertEquals(emptyList<AppEntry>(), model.work)
    }

    @Test fun privateLaunches_areNeverRecorded() {
        assertFalse(recordsLaunch(notes.key, privateSerial = 11))
        assertTrue(recordsLaunch(maps.key, privateSerial = 11))
        assertTrue(recordsLaunch(maps.key, privateSerial = null))
    }
}
