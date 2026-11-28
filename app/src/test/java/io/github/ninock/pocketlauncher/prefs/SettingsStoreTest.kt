package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.ninock.pocketlauncher.core.layout.AUTO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store() = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") })

    @Test fun defaultsThenSet_andIntClamped() = runBlocking {
        val s = store()
        assertEquals(5, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.DrawerColumns, 99); assertEquals(7, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.HomeRoleAsked, true); assertTrue(s.flow(Prefs.HomeRoleAsked).first())
    }

    @Test fun gridSettings_defaultToAuto_andAutoSurvivesClamping() = runBlocking {
        val s = store()
        assertEquals(AUTO, s.flow(Prefs.HomeColumns).first())
        assertEquals(AUTO, s.flow(Prefs.HomeRows).first())
        assertEquals(AUTO, s.flow(Prefs.DockSlots).first())
        s.set(Prefs.HomeColumns, 6); assertEquals(6, s.flow(Prefs.HomeColumns).first())
        s.set(Prefs.HomeColumns, 42); assertEquals(8, s.flow(Prefs.HomeColumns).first())
        s.set(Prefs.HomeRows, 1); assertEquals(3, s.flow(Prefs.HomeRows).first())
        s.set(Prefs.HomeColumns, AUTO); assertEquals(AUTO, s.flow(Prefs.HomeColumns).first())
    }

    @Test fun homeLookDefaults() = runBlocking {
        val s = store()
        assertEquals(100, s.flow(Prefs.IconSizePercent).first())
        assertTrue(s.flow(Prefs.ShowLabels).first())
        assertTrue(s.flow(Prefs.SearchPillVisible).first())
        assertEquals(0, s.flow(Prefs.DefaultPage).first())
        s.set(Prefs.IconSizePercent, 500); assertEquals(130, s.flow(Prefs.IconSizePercent).first())
        s.set(Prefs.ShowLabels, false); assertFalse(s.flow(Prefs.ShowLabels).first())
    }
}
