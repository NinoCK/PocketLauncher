package io.github.ninock.pocketlauncher.feed

import androidx.compose.ui.test.junit4.createComposeRule
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.home.ExternalPanel
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.rememberHomeState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** L19: with an external panel (Google's), home's panel swipe, Open panel and HOME go to it, not to our panel. */
class GoogleRoutingTest {
    @get:Rule val rule = createComposeRule()

    /** Records what home asks of it; [progress] is what the overlay last reported. */
    private class FakePanel : ExternalPanel {
        val calls = mutableListOf<String>()
        override var progress: Float = 0f

        override fun startScroll() {
            calls += "start"
        }

        override fun scroll(progress: Float) {
            calls += "scroll $progress"
        }

        override fun endScroll() {
            calls += "end"
        }

        override fun open() {
            calls += "open"
        }

        override fun close() {
            calls += "close"
        }
    }

    private fun home(): HomeState {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.waitForIdle()
        return s
    }

    @Test fun aSwipe_scrollsGoogles_andNotOurs() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            s.dragPanelBy(0.1f)
            s.dragPanelBy(0.1f)
            s.settlePanel(0f)
        }
        rule.waitForIdle()
        assertEquals(listOf("start", "scroll 0.1", "scroll 0.2", "end"), google.calls)
        assertEquals(0f, s.panelProgress)
    }

    @Test fun aSwipe_isClampedToOpen() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            s.dragPanelBy(-0.3f)
            s.dragPanelBy(1.6f)
        }
        assertEquals(listOf("start", "scroll 0.0", "scroll 1.0"), google.calls)
    }

    @Test fun openPanel_opensGoogles() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            s.openPanel()
        }
        rule.waitForIdle()
        assertEquals(listOf("open"), google.calls)
        assertEquals(0f, s.panelProgress)
    }

    @Test fun homeMidSwipe_endsScroll_thenCloses() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            s.dragPanelBy(0.3f)
            google.progress = 0.3f
            s.onHome(HomeEvent.PRESSED_ON_HOME)
        }
        assertEquals(listOf("start", "scroll 0.3", "end", "close"), google.calls)
        // The swipe is over: a stale settle sends nothing more.
        rule.runOnIdle { s.settlePanel(0f) }
        assertEquals(listOf("start", "scroll 0.3", "end", "close"), google.calls)
    }

    @Test fun backMidSwipe_endsScroll_andTheNextSwipeStartsAgain() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            s.dragPanelBy(0.3f)
            s.onBack()
            s.dragPanelBy(0.1f)
        }
        assertEquals(listOf("start", "scroll 0.3", "end", "start", "scroll 0.1"), google.calls)
    }

    @Test fun back_withGooglesOpen_closesIt() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            google.progress = 1f
            s.onBack()
        }
        assertEquals(listOf("close"), google.calls)
    }

    @Test fun googleGoneMidSwipe_leavesOurPanelClosed() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            s.dragPanelBy(0.2f)
            s.externalPanel = null
            s.dragPanelBy(0.3f)
            s.settlePanel(0f)
        }
        rule.waitForIdle()
        assertEquals(0f, s.panelProgress)
        assertEquals(listOf("start", "scroll 0.2"), google.calls)
        // The next swipe is ours.
        rule.runOnIdle { s.dragPanelBy(0.1f) }
        assertEquals(0.1f, s.panelProgress, 0.001f)
    }

    @Test fun home_withGooglesClosed_sendsNothing() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            s.onHome(HomeEvent.RETURNED_TO_HOME)
        }
        assertEquals(emptyList<String>(), google.calls)
    }

    @Test fun homeContent_followsGooglesProgress() {
        val s = home()
        val google = FakePanel()
        rule.runOnIdle {
            s.externalPanel = google
            google.progress = 0.6f
        }
        assertEquals(0.6f, s.homePanelProgress)
    }

    @Test fun withoutGoogle_ourPanelMovesAsBefore() {
        val s = home()
        rule.runOnIdle { s.openPanel() }
        rule.waitForIdle()
        assertEquals(1f, s.panelProgress)
        assertEquals(1f, s.homePanelProgress)
    }
}
