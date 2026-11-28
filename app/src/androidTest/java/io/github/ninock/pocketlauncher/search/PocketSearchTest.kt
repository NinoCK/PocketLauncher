package io.github.ninock.pocketlauncher.search

import android.app.SearchManager
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The PocketSearch seam on the device: only PocketSearch's own package counts, and the intent carries the text. */
class PocketSearchTest {
    private val app = ApplicationProvider.getApplicationContext<PocketLauncherApp>()

    @Test fun resolve_findsPocketSearchsOwnOverlay_orNothing() {
        val overlay = PocketSearch.resolve(app)
        // Whatever else on the phone declares the action, it is PocketSearch's activity or none.
        if (overlay != null) assertTrue("${overlay.packageName} is PocketSearch", overlay.packageName in PocketSearch.PACKAGES)
        assertEquals(overlay != null, PocketSearch.isInstalled(app))
    }

    @Test fun theIntent_isExplicit_andCarriesTheQueryOnlyWhenThereIsText() {
        val component = ComponentName(PocketSearch.PACKAGES.first(), "com.fastsearch.assist.AssistActivity")
        val typed = PocketSearch.intent(component, "m")
        assertEquals(PocketSearch.ACTION_SEARCH, typed.action)
        assertEquals(component, typed.component)
        assertEquals("m", typed.getStringExtra(SearchManager.QUERY))
        assertFalse(PocketSearch.intent(component, null).hasExtra(SearchManager.QUERY))
        assertFalse(PocketSearch.intent(component, "").hasExtra(SearchManager.QUERY))
    }
}
