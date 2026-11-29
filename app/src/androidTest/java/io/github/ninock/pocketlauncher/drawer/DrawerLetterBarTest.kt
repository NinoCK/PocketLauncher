package io.github.ninock.pocketlauncher.drawer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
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
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * Settings › Drawer › Show the letter bar (batch I, change 4): on, the letter strip runs down the drawer's right
 * edge; off, it isn't composed at all and the grid takes the whole width (its tiles grow). Inside [OwnerHomeGuard],
 * which puts the owner's settings back.
 */
class DrawerLetterBarTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph
    private val store = ViewModelStore()
    private lateinit var vm: HomeViewModel
    private lateinit var first: AppEntry

    private object NoActions : ActionRunner {
        override fun run(action: Action): Boolean = true
    }

    @Before fun setUp() = runBlocking {
        vm = ViewModelProvider.create(store, viewModelFactory { initializer { HomeViewModel(graph, SavedStateHandle()) } })[HomeViewModel::class]
        withTimeout(15_000) {
            val model = vm.drawer.first { it != null }!!
            check(model.allSections.isNotEmpty()) { "needs apps with letters in the drawer" }
            first = model.all.first()
        }
    }

    @After fun tearDown() {
        store.clear()
    }

    private fun setLetterBar(on: Boolean) {
        runBlocking { withTimeout(5_000) { check(graph.settings.set(Prefs.DrawerLetterBar, on)) { "the setting couldn't be stored" } } }
        rule.waitUntil(5_000) { vm.drawerLetterBar.value == on }
    }

    private fun barShown(): Boolean = rule.onAllNodesWithTag(DRAWER_LETTER_BAR_TAG).fetchSemanticsNodes().isNotEmpty()

    private fun tileWidth(): Float = rule.onAllNodesWithTag(APP_TILE_TAG_PREFIX + first.key.flatten()).onFirst().fetchSemanticsNode().boundsInRoot.width

    @Test fun theLetterBar_showsWhenOn_andOffTheGridTakesTheWholeWidth() {
        setLetterBar(true)
        lateinit var state: HomeState
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                CompositionLocalProvider(LocalActionRunner provides NoActions) { DrawerLayer(state, vm) }
            }
        }
        rule.runOnIdle { state.openDrawer() }
        rule.waitUntil(5_000) { state.drawerSettledOpen }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(APP_TILE_TAG_PREFIX + first.key.flatten()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("on (the default): the letter bar is there", barShown())
        val withBar = tileWidth()

        setLetterBar(false)
        rule.waitUntil(5_000) { !barShown() }
        rule.waitForIdle()
        assertTrue("off: the tiles share the room the bar had (${tileWidth()} > $withBar)", tileWidth() > withBar)

        setLetterBar(true)
        rule.waitUntil(5_000) { barShown() }
    }
}
