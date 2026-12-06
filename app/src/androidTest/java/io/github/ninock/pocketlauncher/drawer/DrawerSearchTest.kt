package io.github.ninock.pocketlauncher.drawer

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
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
import io.github.ninock.pocketlauncher.core.drawer.DrawerSearchPosition
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.search.matchLabel
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.home.search.SEARCH_POCKETSEARCH_TAG
import io.github.ninock.pocketlauncher.home.search.SEARCH_WEB_TAG
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SearchProvider
import io.github.ninock.pocketlauncher.search.PocketSearch
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * The drawer's own search (H1, spec §5.2): its field always filters the drawer in place, PocketSearch chosen or not,
 * and reaches PocketSearch only through the row at the end of its results; Back empties it before closing the drawer;
 * with Settings › Drawer's keyboard on, the field takes focus once the drawer has settled open; and with its search bar
 * at the bottom, the field sits under the grid and the best match on the grid's lowest row, next to it.
 *
 * Inside [OwnerHomeGuard], which puts the owner's settings back: the tests set "Search with" and the keyboard setting.
 * Every action goes to a recording runner, so nothing is launched, PocketSearch least of all.
 */
class DrawerSearchTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph

    /** Owns the test's view model, so its collectors stop when the test ends. */
    private val store = ViewModelStore()
    private lateinit var vm: HomeViewModel
    private lateinit var apps: List<AppEntry>

    /** Records every action and runs none. */
    private class Recording : ActionRunner {
        val actions = mutableListOf<Action>()

        override fun run(action: Action): Boolean {
            actions += action
            return true
        }
    }

    @Before fun setUp() = runBlocking {
        vm = ViewModelProvider.create(store, viewModelFactory { initializer { HomeViewModel(graph, SavedStateHandle()) } })[HomeViewModel::class]
        withTimeout(15_000) {
            apps = vm.drawer.first { it != null }!!.all
            check(apps.size >= 2) { "needs two apps in the drawer" }
        }
    }

    @After fun tearDown() {
        store.clear()
    }

    private fun set(block: suspend () -> Boolean) = runBlocking { withTimeout(5_000) { check(block()) { "a setting couldn't be stored" } } }

    /** A query matching some app, and an app it doesn't match. */
    private fun queryAndMiss(): Pair<String, AppEntry> {
        for (target in apps) {
            val query = target.label.trim()
            if (query.length < 3) continue
            val miss = apps.firstOrNull { matchLabel(query, it.label) == null } ?: continue
            return query to miss
        }
        error("no app label to search for")
    }

    private fun showDrawer(runner: ActionRunner): HomeState {
        lateinit var state: HomeState
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                // As HomeActivity does: Back goes to the layer stack.
                BackHandler { state.onBack() }
                CompositionLocalProvider(LocalActionRunner provides runner) { DrawerLayer(state, vm) }
            }
        }
        rule.runOnIdle { state.openDrawer() }
        rule.waitUntil(5_000) { state.drawerSettledOpen }
        return state
    }

    private fun fieldFocused(): Boolean =
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

    @Test fun withPocketSearchChosen_typingFiltersTheGrid_PocketSearchIsNotLaunched_andItsRowHandsTheTextOn() {
        set { graph.settings.set(Prefs.SearchProvider, SearchProvider.POCKET_SEARCH) }
        rule.waitUntil(5_000) { vm.searchProvider.value == SearchProvider.POCKET_SEARCH }
        // As if the resume check had found PocketSearch installed.
        vm.pocketSearchFound(ComponentName(PocketSearch.PACKAGES.first(), "${PocketSearch.PACKAGES.first()}.AssistActivity"))
        val runner = Recording()
        val state = showDrawer(runner)

        val (query, miss) = queryAndMiss()
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).performTextInput(query)
        rule.waitUntil(5_000) { vm.drawerResults.value.query == query && vm.drawerResults.value.apps.isNotEmpty() }
        val top = vm.drawerResults.value.apps.first().item
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(APP_TILE_TAG_PREFIX + top.key.flatten()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("the grid shows only matches", rule.onAllNodesWithTag(APP_TILE_TAG_PREFIX + miss.key.flatten()).fetchSemanticsNodes().isEmpty())
        rule.runOnIdle { assertTrue("typing never reaches PocketSearch", runner.actions.none { it is Action.OpenSearch }) }

        // The results end in PocketSearch's row, not the web's.
        rule.onNodeWithTag(DRAWER_GRID_TAG).performScrollToNode(hasTestTag(SEARCH_POCKETSEARCH_TAG))
        rule.onNodeWithTag(SEARCH_POCKETSEARCH_TAG).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithTag(SEARCH_WEB_TAG).fetchSemanticsNodes().isEmpty())

        // Enter launches the top match, and still not PocketSearch.
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).performImeAction()
        rule.runOnIdle {
            assertEquals(top.key, (runner.actions.last() as Action.LaunchApp).key)
            assertTrue(runner.actions.none { it is Action.OpenSearch })
        }

        // The row is the one way in: it passes the typed text on.
        rule.onNodeWithTag(SEARCH_POCKETSEARCH_TAG).performClick()
        rule.runOnIdle { assertEquals(Action.OpenSearch(query), runner.actions.last()) }

        // Back empties the field first, and closes the drawer the next time.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle {
            assertEquals("", state.drawerField.text.toString())
            assertEquals(Layer.DRAWER, state.layers.top)
        }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { Layer.DRAWER !in state.layers.layers }
    }

    @Test fun withTheSearchBarAtTheBottom_theFieldIsUnderTheGrid_andTheBestMatchIsOnItsLowestRow() {
        set { graph.settings.set(Prefs.DrawerSearchPosition, DrawerSearchPosition.BOTTOM) }
        rule.waitUntil(5_000) { vm.drawerSearchPosition.value == DrawerSearchPosition.BOTTOM }
        showDrawer(Recording())

        val (query, _) = queryAndMiss()
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).performTextInput(query)
        rule.waitUntil(5_000) { vm.drawerResults.value.query == query && vm.drawerResults.value.apps.isNotEmpty() }
        val top = vm.drawerResults.value.apps.first().item
        val tag = APP_TILE_TAG_PREFIX + top.key.flatten()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        val field = rule.onNodeWithTag(DRAWER_SEARCH_TAG).fetchSemanticsNode().boundsInRoot
        val grid = rule.onNodeWithTag(DRAWER_GRID_TAG).fetchSemanticsNode().boundsInRoot
        val best = rule.onAllNodesWithTag(tag).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("the field ($field) is under the grid ($grid)", field.top >= grid.bottom - 1f)
        assertTrue("the best match ($best) is on the grid's lowest row ($grid)", grid.bottom - best.bottom < best.height)

        // Back at the top, the field is over the grid again.
        set { graph.settings.set(Prefs.DrawerSearchPosition, DrawerSearchPosition.TOP) }
        rule.waitUntil(5_000) { vm.drawerSearchPosition.value == DrawerSearchPosition.TOP }
        rule.waitForIdle()
        val fieldAtTop = rule.onNodeWithTag(DRAWER_SEARCH_TAG).fetchSemanticsNode().boundsInRoot
        val gridUnder = rule.onNodeWithTag(DRAWER_GRID_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("the field ($fieldAtTop) is over the grid ($gridUnder)", fieldAtTop.bottom <= gridUnder.top + 1f)
    }

    @Test fun withTheKeyboardSettingOn_theFieldIsFocusedOnceTheDrawerSettlesOpen_andLetGoWhenItCloses() {
        set { graph.settings.set(Prefs.DrawerKeyboard, true) }
        rule.waitUntil(5_000) { vm.drawerKeyboard.value }
        val state = showDrawer(Recording())
        rule.waitUntil(5_000) { fieldFocused() }
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).assertIsFocused()

        // As soon as the drawer starts to close, the field lets go (and the keyboard goes with it).
        rule.runOnIdle { state.closeDrawer() }
        rule.waitUntil(5_000) { !fieldFocused() }
        rule.waitUntil(5_000) { Layer.DRAWER !in state.layers.layers }
    }

    @Test fun withTheKeyboardSettingOff_openingTheDrawerLeavesTheFieldAlone() {
        set { graph.settings.set(Prefs.DrawerKeyboard, false) }
        rule.waitUntil(5_000) { !vm.drawerKeyboard.value }
        showDrawer(Recording())
        rule.waitForIdle()
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).assertIsNotFocused()
    }

    @Test fun theDrawerIsSettledOpen_onlyOnceItsOpeningEnds_andNotWhileItIsDragged() {
        lateinit var state: HomeState
        rule.setContent { PocketLauncherTheme { state = rememberHomeState() } }
        rule.runOnIdle {
            state.dragDrawerBy(1f)
            assertFalse("dragged all the way up, but still held", state.drawerSettledOpen)
            state.settleDrawer(0f)
        }
        rule.waitUntil(5_000) { state.drawerSettledOpen }
        rule.runOnIdle {
            // Opened again while open: it stays settled.
            state.openDrawer()
            assertTrue(state.drawerSettledOpen)
            // A close drag, or a close, ends it at once.
            state.dragDrawerBy(-0.1f)
            assertFalse(state.drawerSettledOpen)
            state.openDrawer()
        }
        rule.waitUntil(5_000) { state.drawerSettledOpen }
        rule.runOnIdle {
            state.closeDrawer()
            assertFalse(state.drawerSettledOpen)
        }
    }
}
