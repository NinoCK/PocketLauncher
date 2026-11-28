package io.github.ninock.pocketlauncher.usage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ninock.pocketlauncher.core.apps.AppKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LaunchLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun keepsNewest50() = runBlocking {
        val log = LaunchLog(PreferenceDataStoreFactory.create { tmp.newFile("u.preferences_pb") })
        repeat(60) { log.record(AppKey("p$it", "p$it.Main", 0), it.toLong()) }
        val r = log.records.first()
        assertEquals(50, r.size); assertEquals("p59", r.last().key.packageName)
    }

    @Test fun survivesMalformedLines() = runBlocking {
        val store = PreferenceDataStoreFactory.create { tmp.newFile("m.preferences_pb") }
        store.edit { it[stringPreferencesKey("launches")] = "garbage\nbad#x\ta\na/A#0\tnope\na/A#0\t5" }
        val r = LaunchLog(store).records.first()
        assertEquals(1, r.size); assertEquals(5L, r.single().atMillis)
    }
}
