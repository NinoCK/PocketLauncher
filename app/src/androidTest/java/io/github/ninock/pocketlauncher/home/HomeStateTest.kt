package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun pressedOnHome_withNothingOpen_goesToTheDefaultPage() = runBlocking {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        val request = async(Dispatchers.Main, start = CoroutineStart.UNDISPATCHED) { s.pageRequests.first() }
        rule.runOnIdle {
            s.defaultPage = 2
            s.onHome(HomeEvent.PRESSED_ON_HOME)
        }
        assertEquals(PageRequest(2, animate = true), withTimeout(5_000) { request.await() })
    }

    @Test fun pressedOnHome_withTheDrawerOpen_onlyClosesIt() = runBlocking {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openDrawer() }
        rule.waitForIdle()
        val requests = mutableListOf<PageRequest>()
        val collector = launch(Dispatchers.Main, start = CoroutineStart.UNDISPATCHED) { s.pageRequests.collect { requests += it } }
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.waitForIdle()
        collector.cancel()
        assertEquals(0f, s.drawerProgress)
        assertTrue(requests.isEmpty())
    }

    @Test fun returnedToHome_snapsToTheDefaultPage() = runBlocking {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        val request = async(Dispatchers.Main, start = CoroutineStart.UNDISPATCHED) { s.pageRequests.first() }
        rule.runOnIdle {
            s.defaultPage = 1
            s.onHome(HomeEvent.RETURNED_TO_HOME)
        }
        assertEquals(PageRequest(1, animate = false), withTimeout(5_000) { request.await() })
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
