package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // The widget picker sheet and the resize frame (Milestone D).

    @Test fun widgetPicker_isInTheStackExactlyWhileUp_andBackClosesIt() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openWidgetPicker() }
        rule.waitForIdle()
        assertEquals(1f, s.pickerProgress)
        assertEquals(Layer.WIDGET_PICKER, s.layers.top)
        rule.runOnIdle { s.onBack() }
        rule.waitForIdle()
        assertEquals(0f, s.pickerProgress)
        assertTrue(Layer.WIDGET_PICKER !in s.layers.layers)
    }

    @Test fun widgetPicker_followsADrag_andAStaleOneCantReopenIt() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openWidgetPicker(PickerTarget.PanelCard(position = 2)) }
        rule.waitForIdle()
        assertEquals(PickerTarget.PanelCard(2), s.pickerTarget)
        var gesture = 0
        rule.runOnIdle { gesture = s.beginDrag(); s.dragPickerBy(-0.4f, gesture) }
        rule.waitForIdle()
        assertEquals(0.6f, s.pickerProgress, 0.001f)
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.runOnIdle { s.dragPickerBy(0.4f, gesture); s.settlePicker(5f, gesture) }
        rule.waitForIdle()
        assertEquals(0f, s.pickerProgress)
        assertNull(s.layers.top)
    }

    @Test fun returnedToHome_closesThePickerAndTheResizeFrame() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle {
            s.startResize(WidgetResize("w", "p1"))
            s.openWidgetPicker()
        }
        rule.waitForIdle()
        rule.runOnIdle { s.onHome(HomeEvent.RETURNED_TO_HOME) }
        rule.waitForIdle()
        assertNull(s.resize)
        assertEquals(0f, s.pickerProgress)
        assertNull(s.layers.top)
    }

    @Test fun backClosesTheResizeFrame() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.startResize(WidgetResize("w", "p1")) }
        assertEquals(Layer.WIDGET_RESIZE, s.layers.top)
        rule.runOnIdle { s.onBack() }
        assertNull(s.resize)
        assertNull(s.layers.top)
    }

    // The built-in search layer (Milestone E).

    @Test fun search_isInTheStackExactlyWhileOpen_andBackClosesIt_emptyingItsField() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openSearch("ma") }
        rule.waitForIdle()
        assertEquals(1f, s.searchProgress)
        assertEquals(Layer.SEARCH, s.layers.top)
        assertTrue(s.searchOpen)
        assertEquals("ma", s.searchField.text.toString())
        rule.runOnIdle { s.onBack() }
        rule.waitForIdle()
        assertEquals(0f, s.searchProgress)
        assertTrue(Layer.SEARCH !in s.layers.layers)
        assertEquals("", s.searchField.text.toString())
    }

    @Test fun search_opensOverTheDrawer_andBackLeavesTheDrawer() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openDrawer() }
        rule.waitForIdle()
        rule.runOnIdle { s.openSearch() }
        rule.waitForIdle()
        assertEquals(listOf(Layer.DRAWER, Layer.SEARCH), s.layers.layers)
        rule.runOnIdle { s.onBack() }
        rule.waitForIdle()
        assertEquals(Layer.DRAWER, s.layers.top)
        assertEquals(1f, s.drawerProgress)
    }

    @Test fun openingSearch_closesAMenuAndAFolderFirst() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle {
            s.openFolder(OpenFolder("f", androidx.compose.ui.geometry.Rect.Zero))
            s.openMenu(io.github.ninock.pocketlauncher.home.menu.MenuRequest(androidx.compose.ui.geometry.Rect.Zero) {})
        }
        rule.runOnIdle { s.openSearch() }
        rule.waitForIdle()
        assertNull(s.menu)
        assertNull(s.folder)
        assertEquals(listOf(Layer.SEARCH), s.layers.layers)
    }

    @Test fun keysTypedWhileSearchOpens_addToTheQuery_andAFreshSearchStartsEmpty() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openSearch("c") }
        rule.runOnIdle { s.openSearch("a") }
        rule.runOnIdle { s.openSearch("m") }
        assertEquals("cam", s.searchField.text.toString())
        assertEquals(3, s.searchField.selection.start)
        rule.runOnIdle { s.closeSearch(animate = false) }
        rule.runOnIdle { s.openSearch() }
        assertEquals("", s.searchField.text.toString())
    }

    @Test fun reopeningSearchWhileItCloses_startsAfresh() {
        lateinit var s: HomeState
        rule.mainClock.autoAdvance = false
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openSearch("old") }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { s.closeSearch() }
        rule.mainClock.advanceTimeBy(16)
        rule.runOnIdle {
            assertTrue("still closing", Layer.SEARCH in s.layers.layers && !s.searchOpen)
            s.openSearch("n")
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("n", s.searchField.text.toString())
        assertEquals(1f, s.searchProgress)
    }

    @Test fun aStaleGesture_cantOpenSearch() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        var gesture = 0
        rule.runOnIdle { gesture = s.beginDrag() }
        rule.runOnIdle { s.onBack() }
        rule.runOnIdle {
            assertTrue(!s.isCurrent(gesture))
            s.openSearch(gesture = gesture)
        }
        rule.waitForIdle()
        assertEquals(0f, s.searchProgress)
        assertNull(s.layers.top)
    }

    @Test fun homeWithSearchOpen_closesIt_withoutChangingPage_andAReturnClosesItQuietly() = runBlocking {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openSearch("x") }
        rule.waitForIdle()
        val requests = mutableListOf<PageRequest>()
        val collector = launch(Dispatchers.Main, start = CoroutineStart.UNDISPATCHED) { s.pageRequests.collect { requests += it } }
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.waitForIdle()
        collector.cancel()
        assertEquals(0f, s.searchProgress)
        assertNull(s.layers.top)
        assertTrue("only the layer closed", requests.isEmpty())
        rule.runOnIdle { s.openSearch("y") }
        rule.waitForIdle()
        rule.runOnIdle { s.onHome(HomeEvent.RETURNED_TO_HOME) }
        rule.waitForIdle()
        assertEquals(0f, s.searchProgress)
        assertEquals("", s.searchField.text.toString())
        assertNull(s.layers.top)
    }

    // The left panel (Milestone F).

    @Test fun panel_isInTheStackExactlyWhileOpen_andBackClosesIt() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        assertFalse(s.panelShown)
        rule.runOnIdle { s.openPanel() }
        rule.waitForIdle()
        assertEquals(1f, s.panelProgress)
        assertEquals(Layer.PANEL, s.layers.top)
        assertTrue(s.panelShown)
        rule.runOnIdle { s.onBack() }
        rule.waitForIdle()
        assertEquals(0f, s.panelProgress)
        assertTrue(Layer.PANEL !in s.layers.layers)
        assertFalse(s.panelShown)
    }

    @Test fun panel_followsTheFinger_andSettlesByDistanceOrFling() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        var gesture = 0
        rule.runOnIdle { gesture = s.beginDrag(); s.dragPanelBy(0.3f, gesture) }
        rule.waitForIdle()
        assertEquals(0.3f, s.panelProgress, 0.001f)
        assertEquals("in the stack as soon as it moves", Layer.PANEL, s.layers.top)
        // Let go short of halfway, without a fling: it closes, and leaves the stack.
        rule.runOnIdle { s.settlePanel(0f, gesture) }
        rule.waitForIdle()
        assertEquals(0f, s.panelProgress)
        assertNull(s.layers.top)
        // A short swipe flung right opens it.
        rule.runOnIdle { gesture = s.beginDrag(); s.dragPanelBy(0.2f, gesture); s.settlePanel(3f, gesture) }
        rule.waitForIdle()
        assertEquals(1f, s.panelProgress)
        // The close swipe: left past halfway.
        rule.runOnIdle { gesture = s.beginDrag(); s.dragPanelBy(-0.7f, gesture); s.settlePanel(0f, gesture) }
        rule.waitForIdle()
        assertEquals(0f, s.panelProgress)
        assertNull(s.layers.top)
    }

    @Test fun aStaleSwipe_cantMoveThePanel() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        var gesture = 0
        rule.runOnIdle { gesture = s.beginDrag(); s.dragPanelBy(0.6f, gesture) }
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.runOnIdle { s.dragPanelBy(0.3f, gesture); s.settlePanel(5f, gesture) }
        rule.waitForIdle()
        assertEquals(0f, s.panelProgress)
        assertNull(s.layers.top)
    }

    @Test fun homeOnHome_closesOnlyThePanel_andAReturnClosesItQuietly() = runBlocking {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openPanel() }
        rule.waitForIdle()
        val requests = mutableListOf<PageRequest>()
        val collector = launch(Dispatchers.Main, start = CoroutineStart.UNDISPATCHED) { s.pageRequests.collect { requests += it } }
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.waitForIdle()
        collector.cancel()
        assertEquals(0f, s.panelProgress)
        assertTrue("only the panel closed", requests.isEmpty())
        rule.runOnIdle { s.openPanel() }
        rule.waitForIdle()
        rule.runOnIdle { s.onHome(HomeEvent.RETURNED_TO_HOME) }
        rule.waitForIdle()
        assertEquals(0f, s.panelProgress)
        assertNull(s.layers.top)
    }

    @Test fun aMenuOverThePanel_closesFirst_andHomeStoppingKeepsThePanel() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openPanel() }
        rule.waitForIdle()
        rule.runOnIdle { s.openMenu(MenuRequest(Rect(0f, 0f, 10f, 10f)) { }) }
        assertEquals(listOf(Layer.PANEL, Layer.MENU), s.layers.layers)
        rule.runOnIdle { s.onBack() }
        rule.waitForIdle()
        assertEquals(Layer.PANEL, s.layers.top)
        // An app opened from the panel (an article, an event): Back from it comes back to the panel.
        rule.runOnIdle { s.onStopped() }
        rule.waitForIdle()
        assertEquals(1f, s.panelProgress)
        rule.runOnIdle { s.onBack() }
        rule.waitForIdle()
        assertNull(s.layers.top)
    }

    @Test fun homeStopping_putsSearchAway() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openSearch("maps") }
        rule.waitForIdle()
        rule.runOnIdle { s.onStopped() }
        rule.waitForIdle()
        assertEquals(0f, s.searchProgress)
        assertEquals("", s.searchField.text.toString())
        assertNull(s.layers.top)
    }

    @Test fun openingThePicker_closesTheResizeFrame() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.startResize(WidgetResize("w", "p1")) }
        // The edit bar's Widgets button, reached by an accessibility action while the frame shows.
        rule.runOnIdle { s.openWidgetPicker() }
        rule.waitForIdle()
        assertNull(s.resize)
        assertEquals(listOf(Layer.WIDGET_PICKER), s.layers.layers)
    }

    @Test fun theFirstRunFlow_isALayer_backStepsBack_andHomeLeavesIt() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.showOnboarding() }
        rule.waitForIdle()
        assertEquals(Layer.ONBOARDING, s.layers.top)
        assertEquals(1f, s.onboardingProgress)
        rule.runOnIdle { s.onboardingNext() }
        assertEquals(OnboardingStep.HOME_APP, s.onboardingStep)
        rule.runOnIdle { s.onBack() }
        assertEquals(OnboardingStep.WELCOME, s.onboardingStep)
        // Back on the first step, HOME pressed, and a return to home all leave the flow showing.
        rule.runOnIdle {
            s.onBack()
            s.onHome(HomeEvent.PRESSED_ON_HOME)
            s.onHome(HomeEvent.RETURNED_TO_HOME)
        }
        rule.waitForIdle()
        assertEquals(listOf(Layer.ONBOARDING), s.layers.layers)
        assertEquals(1f, s.onboardingProgress)
        // Finished or skipped: it goes, and showing it again in this window does nothing.
        rule.runOnIdle { s.dismissOnboarding() }
        rule.waitForIdle()
        assertNull(s.layers.top)
        assertEquals(0f, s.onboardingProgress)
        rule.runOnIdle { s.showOnboarding() }
        rule.waitForIdle()
        assertNull(s.layers.top)
    }
}
