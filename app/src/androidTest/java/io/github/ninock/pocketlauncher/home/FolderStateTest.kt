package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The open folder's progress in [HomeState] (batch I): FOLDER is in the stack exactly while the folder's progress is
 * above 0; the folder counts as gone (for drops and taps) from the moment it starts closing; a pull on the full-screen
 * folder springs back or closes it; a return to home snaps it away.
 */
class FolderStateTest {
    @get:Rule val rule = createComposeRule()

    private val large = OpenFolder("f", Rect(0f, 0f, 200f, 200f), fullScreen = true)

    private fun state(): HomeState {
        lateinit var s: HomeState
        rule.setContent { PocketLauncherTheme { s = rememberHomeState() } }
        return s
    }

    @Test fun closing_keepsTheLayerUntilTheProgressIsBackAtZero() {
        val s = state()
        rule.runOnIdle { s.openFolder(large) }
        rule.waitForIdle()
        assertEquals(1f, s.folderProgress)
        assertEquals(large, s.folder)
        assertEquals(Layer.FOLDER, s.layers.top)

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { s.closeFolder() }
        rule.mainClock.advanceTimeBy(32)
        rule.runOnIdle {
            assertNull("gone for drops and taps at once", s.folder)
            assertEquals("still drawn while it closes", large, s.folderShown)
            assertTrue(s.folderProgress > 0f)
            assertTrue("the layer stays while its progress is above 0", Layer.FOLDER in s.layers.layers)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(0f, s.folderProgress)
        assertNull(s.folderShown)
        assertTrue(Layer.FOLDER !in s.layers.layers)
    }

    @Test fun aShortPull_springsBackOpen_andALongOneCloses() {
        val s = state()
        rule.runOnIdle { s.openFolder(large) }
        rule.waitForIdle()
        rule.runOnIdle {
            val pull = s.beginDrag()
            s.dragFolderBy(-0.1f, pull)
            assertEquals(0.9f, s.folderProgress, 1e-4f)
            s.settleFolder(0f, pull)
        }
        rule.waitForIdle()
        assertEquals(1f, s.folderProgress)
        assertNotNull(s.folder)

        rule.runOnIdle {
            val pull = s.beginDrag()
            s.dragFolderBy(-0.4f, pull)
            s.settleFolder(0f, pull)
        }
        rule.waitForIdle()
        assertNull(s.folder)
        assertTrue(Layer.FOLDER !in s.layers.layers)
    }

    @Test fun aPullBeforeBack_movesNothingAfterIt() {
        val s = state()
        rule.runOnIdle { s.openFolder(large) }
        rule.waitForIdle()
        rule.runOnIdle {
            val pull = s.beginDrag()
            s.onBack()
            s.dragFolderBy(-0.3f, pull)
        }
        rule.waitForIdle()
        assertNull("Back closed it", s.folderShown)
        assertEquals(0f, s.folderProgress)
    }

    @Test fun aReturnToHome_snapsItAway() {
        val s = state()
        rule.runOnIdle { s.openFolder(large) }
        rule.waitForIdle()
        rule.runOnIdle { s.onHome(HomeEvent.RETURNED_TO_HOME) }
        rule.waitForIdle()
        assertNull(s.folder)
        assertNull(s.folderShown)
        assertEquals(0f, s.folderProgress)
        assertTrue(s.layers.layers.isEmpty())
    }
}
