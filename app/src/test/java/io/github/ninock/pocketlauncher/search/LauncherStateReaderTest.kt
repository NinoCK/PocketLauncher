package io.github.ninock.pocketlauncher.search

import io.github.ninock.pocketlauncher.core.sharing.LauncherStateContract
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherStateReaderTest {
    /** L5: the launcher's state is shared with the PocketSearch the search bar opens, and no other app. */
    @Test fun readerPackages_arePocketSearchs() {
        assertEquals(PocketSearch.PACKAGES, LauncherStateContract.READER_PACKAGES)
    }
}
