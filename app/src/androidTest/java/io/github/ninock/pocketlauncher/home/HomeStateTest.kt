package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class HomeStateTest {
    @get:Rule val rule = createComposeRule()

    @Test fun homeWhileDragging_endsClosed() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.dragDrawerBy(0.5f) }
        rule.runOnIdle { s.onHome(HomeEvent.RETURNED_TO_HOME) }
        rule.waitForIdle()
        assertEquals(0f, s.drawerProgress)
        assertNull(s.layers.top)
    }

    @Test fun backClosesOpenDrawer() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openDrawer() }
        rule.waitForIdle()
        rule.runOnIdle { s.onBack() }
        rule.waitForIdle()
        assertEquals(0f, s.drawerProgress)
    }

    @Test fun pressedOnHome_whileSettling_closes() {
        lateinit var s: HomeState
        rule.mainClock.autoAdvance = false
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.dragDrawerBy(0.7f); s.settleDrawer(0f) }
        rule.mainClock.advanceTimeBy(50)
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(0f, s.drawerProgress)
    }

    @Test fun staleGestureAfterHome_cannotReopen() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        var gesture = 0
        rule.runOnIdle { gesture = s.beginDrag(); s.dragDrawerBy(0.5f, gesture) }
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.runOnIdle { s.dragDrawerBy(0.2f, gesture); s.settleDrawer(5f, gesture) }
        rule.waitForIdle()
        assertEquals(0f, s.drawerProgress)
        assertNull(s.layers.top)
    }
}
