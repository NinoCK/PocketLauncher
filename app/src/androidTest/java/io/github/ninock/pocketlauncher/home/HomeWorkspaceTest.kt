package io.github.ninock.pocketlauncher.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.fit
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeWorkspaceTest {
    @get:Rule val rule = createComposeRule()

    /** Records every action instead of running it. */
    private class FakeRunner : ActionRunner {
        val actions = mutableListOf<Action>()
        override fun run(action: Action): Boolean {
            actions += action
            return true
        }
    }

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph
    private val geometry = HomeGeometry(Grid(5, 6), DockSpec(5))

    /** The real first-run layout for this device, as home would draw it. */
    private fun firstRunModel(): HomeModel = runBlocking {
        withTimeout(10_000) {
            val layout = graph.firstRun.build(geometry)
            val catalog = graph.catalog.state.first { it.loaded }
            buildHomeModel(fit(layout, geometry), catalog)
        }
    }

    @Test fun firstRunLayout_rendersAnAppTile_andTapRunsTheRunner() {
        val model = firstRunModel()
        val tile = model.pages.first().tiles.firstOrNull { it.kind == ItemKind.APP }
            ?: model.dock.first { it.kind == ItemKind.APP }
        val runner = FakeRunner()
        rule.setContent {
            PocketLauncherTheme {
                CompositionLocalProvider(LocalActionRunner provides runner) {
                    HomeWorkspace(
                        model = model,
                        look = HomeLook(),
                        state = rememberHomeState(),
                        labelStyle = HomeLabelStyle.forWallpaper(darkText = false),
                        onGridArea = {},
                        onLaunchFailed = {},
                    )
                }
            }
        }
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + tile.id).assertIsDisplayed().performClick()
        rule.runOnIdle {
            val launch = runner.actions.single() as Action.LaunchApp
            assertEquals(tile.app, launch.key)
            val bounds = launch.bounds
            assertTrue("launch bounds come from the tile", bounds != null && bounds.width > 0)
        }
    }

    @Test fun firstRunLayout_hasAPageAndOnlyResolvedApps() {
        val model = firstRunModel()
        assertEquals(1, model.pages.size)
        val catalog = runBlocking { graph.catalog.state.first { it.loaded } }
        val known = catalog.apps.map { it.key }.toSet()
        (model.pages.first().tiles + model.dock).forEach { assertTrue("${it.app} is installed", it.app in known) }
    }

    @Test fun searchPill_tapSearches_longPressOpensSettings() {
        val runner = FakeRunner()
        val model = firstRunModel()
        rule.setContent {
            PocketLauncherTheme {
                CompositionLocalProvider(LocalActionRunner provides runner) {
                    HomeWorkspace(model, HomeLook(), rememberHomeState(), HomeLabelStyle.forWallpaper(false), {}, {})
                }
            }
        }
        rule.onNodeWithTag(SEARCH_PILL_TAG).performClick()
        rule.onNodeWithTag(SEARCH_PILL_TAG).performTouchInput { longClick() }
        rule.runOnIdle { assertEquals(listOf(Action.OpenSearch(), Action.OpenSettings()), runner.actions) }
    }
}
