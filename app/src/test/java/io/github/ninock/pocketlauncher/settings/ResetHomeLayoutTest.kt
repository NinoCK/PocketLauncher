package io.github.ninock.pocketlauncher.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Settings › Home › Reset home layout: a reset that is done points the default page back at the first page. */
class ResetHomeLayoutTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store() = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") })

    @Test fun aDoneReset_setsTheDefaultPageToTheFirst() = runBlocking {
        val store = store()
        store.set(Prefs.DefaultPage, 3)
        var reset = 0
        assertTrue(resetToFirstPage(store) { reset++; true })
        assertEquals(1, reset)
        assertEquals(0, store.flow(Prefs.DefaultPage).first())
    }

    @Test fun aRefusedReset_leavesTheDefaultPage() = runBlocking {
        val store = store()
        store.set(Prefs.DefaultPage, 3)
        assertFalse(resetToFirstPage(store) { false })
        assertEquals(3, store.flow(Prefs.DefaultPage).first())
    }
}
