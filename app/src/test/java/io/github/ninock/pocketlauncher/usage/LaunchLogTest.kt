package io.github.ninock.pocketlauncher.usage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ninock.pocketlauncher.core.apps.AppKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class LaunchLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun keepsNewest50() = runBlocking {
        val log = LaunchLog(PreferenceDataStoreFactory.create { tmp.newFile("u.preferences_pb") })
        repeat(60) { log.record(AppKey("p$it", "p$it.Main", 0), it.toLong()) }
        val r = log.records.first()
        assertEquals(50, r.size); assertEquals("p59", r.last().key.packageName)
    }

    @Test fun failedWrite_isDropped_neverThrown() = runBlocking {
        val failing = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("No space left on device")
        }
        assertFalse(LaunchLog(failing).record(AppKey("p", "p.Main", 0), 1L))
    }

    @Test fun survivesMalformedLines() = runBlocking {
        val store = PreferenceDataStoreFactory.create { tmp.newFile("m.preferences_pb") }
        store.edit { it[stringPreferencesKey("launches")] = "garbage\nbad#x\ta\na/A#0\tnope\na/A#0\t5" }
        val r = LaunchLog(store).records.first()
        assertEquals(1, r.size); assertEquals(5L, r.single().atMillis)
    }
}
