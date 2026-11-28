package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun defaultsThenSet_andIntClamped() = runBlocking {
        val s = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") })
        assertEquals(5, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.DrawerColumns, 99); assertEquals(7, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.HomeRoleAsked, true); assertTrue(s.flow(Prefs.HomeRoleAsked).first())
    }
}
