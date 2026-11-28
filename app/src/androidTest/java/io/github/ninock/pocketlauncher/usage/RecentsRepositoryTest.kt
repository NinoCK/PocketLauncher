package io.github.ninock.pocketlauncher.usage

import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Test

class RecentsRepositoryTest {
    @Test fun noAccess_usesOwnRecordOnly() = runBlocking {
        // On a fresh test device usage access is not granted.
        val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph
        assumeFalse(graph.systemUsage.hasAccess())
        val settingsKey = withTimeout(10_000) { graph.catalog.state.first { it.loaded } }
            .apps.first { it.key.packageName == "com.android.settings" }.key
        graph.launchLog.record(settingsKey, System.currentTimeMillis())
        graph.recents.refreshSystem()
        assertEquals(settingsKey, withTimeout(5_000) { graph.recents.recents.first { it.isNotEmpty() } }.first())
    }
}
