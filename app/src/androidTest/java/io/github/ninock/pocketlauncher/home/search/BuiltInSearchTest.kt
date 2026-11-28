package io.github.ninock.pocketlauncher.home.search

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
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
import io.github.ninock.pocketlauncher.actions.HomeActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.fit
import io.github.ninock.pocketlauncher.core.search.EnterAction
import io.github.ninock.pocketlauncher.core.search.matchLabel
import io.github.ninock.pocketlauncher.drawer.APP_TILE_TAG_PREFIX
import io.github.ninock.pocketlauncher.drawer.DRAWER_SEARCH_TAG
import io.github.ninock.pocketlauncher.drawer.DrawerLayer
import io.github.ninock.pocketlauncher.home.HomeLabelStyle
import io.github.ninock.pocketlauncher.home.HomeLook
import io.github.ninock.pocketlauncher.home.HomeModel
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.HomeWorkspace
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.home.SEARCH_PILL_TAG
import io.github.ninock.pocketlauncher.home.buildHomeModel
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * The built-in search (spec §5.3) when PocketSearch is off: the pill opens the search layer, typing filters the apps,
 * Enter launches the top hit, Back closes the layer; and the drawer's field filters the drawer in place. Launches go to
 * a recording runner; everything else runs through the window's real runner.
 *
 * Nothing of the owner's is changed: "Search with" is left as it is. PocketSearch is off for this test's own view
 * model (it has never resolved the overlay, and is told it is gone), so search takes the built-in path whatever the
 * setting says. [OwnerHomeGuard] still wraps the tests, for anything the view model's start-up writes.
 */
class BuiltInSearchTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph

    /** Owns the test's view model, so its collectors stop when the test ends. */
    private val store = ViewModelStore()
    private lateinit var vm: HomeViewModel
    private lateinit var apps: List<AppEntry>

    /** Records launches and web searches instead of starting anything; the rest goes to the real runner. */
    private class Recording(private val real: ActionRunner) : ActionRunner {
        val actions = mutableListOf<Action>()

        override fun run(action: Action): Boolean {
            actions += action
            return when (action) {
                is Action.LaunchApp, is Action.SearchWeb -> true
                else -> real.run(action)
            }
        }

        override fun supports(action: Action): Boolean = real.supports(action)
    }

    @Before fun setUp() = runBlocking {
        vm = ViewModelProvider.create(store, viewModelFactory { initializer { HomeViewModel(graph, SavedStateHandle()) } })[HomeViewModel::class]
        // PocketSearch off: the overlay is gone for this view model (it never checked for it on a resume either).
        vm.pocketSearchGone()
        assertNull("search takes the built-in path", vm.pocketSearchTarget())
        withTimeout(15_000) {
            apps = vm.drawer.first { it != null }!!.all
            check(apps.size >= 2) { "needs two apps in the drawer" }
        }
    }

    @After fun tearDown() {
        // Cancels the view model's scope: its collectors on the real graph stop with the test.
        store.clear()
    }

    /** A query matching [target], and an app it doesn't match, to check the filtering. */
    private fun queryAndMiss(): Pair<String, AppEntry> {
        for (target in apps) {
            val query = target.label.trim()
            if (query.length < 3) continue
            val miss = apps.firstOrNull { matchLabel(query, it.label) == null } ?: continue
            return query to miss
        }
        error("no app label to search for")
    }

    private fun homeModel(): HomeModel = runBlocking {
        withTimeout(10_000) {
            val geometry = HomeGeometry(Grid(5, 6), DockSpec(5))
            buildHomeModel(fit(graph.firstRun.build(geometry), geometry), graph.catalog.state.first { it.loaded })
        }
    }

    @Test fun thePill_opensBuiltInSearch_whichFilters_launchesTheTopHitOnEnter_andClosesOnBack() {
        val model = homeModel()
        lateinit var state: HomeState
        lateinit var runner: Recording
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                val context = LocalContext.current
                val view = LocalView.current
                runner = remember { Recording(HomeActionRunner(context, view, state, vm)) }
                // As HomeActivity does: Back goes to the layer stack.
                BackHandler { state.onBack() }
                CompositionLocalProvider(LocalActionRunner provides runner) {
                    Box(Modifier.fillMaxSize()) {
                        HomeWorkspace(model, HomeLook(), state, HomeLabelStyle.forWallpaper(false), {}, {})
                        SearchLayer(state, vm)
                    }
                }
            }
        }
        rule.onNodeWithTag(SEARCH_PILL_TAG).performClick()
        rule.onNodeWithTag(SEARCH_LAYER_TAG).assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf<Action>(Action.OpenSearch()), runner.actions)
            assertEquals(Layer.SEARCH, state.layers.top)
        }

        val (query, miss) = queryAndMiss()
        rule.onNodeWithTag(SEARCH_FIELD_TAG).performTextInput(query)
        rule.waitUntil(5_000) { vm.layerResults.value.query == query && vm.layerResults.value.apps.isNotEmpty() }
        val top = (vm.enterFor(query, tab = null) as EnterAction.Launch).item
        assertEquals("the list and Enter agree on the top hit", top, vm.layerResults.value.apps.first().item)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(SEARCH_APP_TAG_PREFIX + top.key.flatten()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(SEARCH_APP_TAG_PREFIX + top.key.flatten()).assertIsDisplayed()
        assertTrue("an app that doesn't match is filtered out", rule.onAllNodesWithTag(SEARCH_APP_TAG_PREFIX + miss.key.flatten()).fetchSemanticsNodes().isEmpty())

        rule.onNodeWithTag(SEARCH_FIELD_TAG).performImeAction()
        rule.runOnIdle {
            val launch = runner.actions.last() as Action.LaunchApp
            assertEquals(top.key, launch.key)
        }

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(SEARCH_LAYER_TAG).fetchSemanticsNodes().isEmpty() }
        rule.runOnIdle {
            assertTrue(Layer.SEARCH !in state.layers.layers)
            assertEquals("", state.searchField.text.toString())
        }
    }

    @Test fun theDrawersField_filtersTheDrawerInPlace_andEnterLaunchesTheTopHit() {
        lateinit var state: HomeState
        val runner = Recording { true }
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                CompositionLocalProvider(LocalActionRunner provides runner) { DrawerLayer(state, vm) }
            }
        }
        rule.runOnIdle { state.openDrawer() }
        val (query, miss) = queryAndMiss()
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).performTextInput(query)
        rule.waitUntil(5_000) { vm.drawerResults.value.query == query && vm.drawerResults.value.apps.isNotEmpty() }
        val top = vm.drawerResults.value.apps.first().item
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(APP_TILE_TAG_PREFIX + top.key.flatten()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("the drawer shows only matches", rule.onAllNodesWithTag(APP_TILE_TAG_PREFIX + miss.key.flatten()).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag(DRAWER_SEARCH_TAG).performImeAction()
        rule.runOnIdle { assertEquals(top.key, (runner.actions.last() as Action.LaunchApp).key) }
    }
}
