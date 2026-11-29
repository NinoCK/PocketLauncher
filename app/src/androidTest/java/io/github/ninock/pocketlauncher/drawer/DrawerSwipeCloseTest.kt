package io.github.ninock.pocketlauncher.drawer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.home.search.imeShowing
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * With the keyboard up, one swipe down at the top of the drawer's grid closes the drawer (batch I, change 6, over
 * H1's keyboard-first swipe), and the keyboard goes as it starts closing. The keyboard is brought up the way the
 * owner gets it, with Settings › Drawer's keyboard on; on a test device without an on-screen keyboard the field still
 * has focus, and the swipe must close the drawer all the same. Inside [OwnerHomeGuard], which puts the setting back.
 */
class DrawerSwipeCloseTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph
    private val store = ViewModelStore()
    private lateinit var vm: HomeViewModel

    private object NoActions : ActionRunner {
        override fun run(action: Action): Boolean = true
    }

    @Before fun setUp() = runBlocking {
        vm = ViewModelProvider.create(store, viewModelFactory { initializer { HomeViewModel(graph, SavedStateHandle()) } })[HomeViewModel::class]
        withTimeout(15_000) { check(vm.drawer.first { it != null }!!.all.isNotEmpty()) { "needs apps in the drawer" } }
    }

    @After fun tearDown() {
        store.clear()
    }

    private fun fieldFocused(): Boolean =
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

    @Test fun withTheKeyboardUp_oneSwipeDownAtTheTopOfTheGrid_closesTheDrawer() {
        runBlocking { withTimeout(5_000) { check(graph.settings.set(Prefs.DrawerKeyboard, true)) { "the setting couldn't be stored" } } }
        rule.waitUntil(5_000) { vm.drawerKeyboard.value }
        lateinit var state: HomeState
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                CompositionLocalProvider(LocalActionRunner provides NoActions) { DrawerLayer(state, vm) }
            }
        }
        rule.runOnIdle { state.openDrawer() }
        rule.waitUntil(5_000) { state.drawerSettledOpen }
        rule.waitUntil(5_000) { fieldFocused() }
        val view = rule.activity.window.decorView
        // The keyboard, where the device has one, comes up after E's second ask (350 ms after the window has focus).
        runCatching { rule.waitUntil(3_000) { imeShowing(view) } }

        rule.onNodeWithTag(DRAWER_GRID_TAG).performTouchInput { swipeDown(startY = top + 8f, endY = bottom, durationMillis = 250) }

        // That one swipe closes the drawer; the field lets go and the keyboard goes.
        rule.waitUntil(5_000) { Layer.DRAWER !in state.layers.layers }
        assertEquals(0f, state.drawerProgress)
        rule.waitUntil(5_000) { !fieldFocused() }
        rule.waitUntil(5_000) { !imeShowing(view) }
        assertFalse(state.drawerSettledOpen)
    }
}
