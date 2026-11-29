package io.github.ninock.pocketlauncher.home.searchbar

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.fit
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition
import io.github.ninock.pocketlauncher.home.HOME_DOCK_TAG
import io.github.ninock.pocketlauncher.home.HOME_PAGER_TAG
import io.github.ninock.pocketlauncher.home.HomeLabelStyle
import io.github.ninock.pocketlauncher.home.HomeLook
import io.github.ninock.pocketlauncher.home.HomeModel
import io.github.ninock.pocketlauncher.home.HomeWorkspace
import io.github.ninock.pocketlauncher.home.SEARCH_PILL_TAG
import io.github.ninock.pocketlauncher.home.buildHomeModel
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The search bar's position (batch I, change 2), on home's real workspace with the real first-run layout: at the top
 * the bar is above the pages (the grid's first row starts below it); at the bottom it is below the dock, as in 1.0.0;
 * and the pages are the same height either way, so moving the bar never changes the grid. Nothing is stored: the
 * workspace is drawn on its own, so no setting or layout of the owner's changes.
 */
class SearchBarPositionTest {
    @get:Rule val rule = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph
    private val geometry = HomeGeometry(Grid(5, 6), DockSpec(5))

    private fun firstRunModel(): HomeModel = runBlocking {
        withTimeout(10_000) {
            val layout = graph.firstRun.build(geometry)
            val catalog = graph.catalog.state.first { it.loaded }
            buildHomeModel(fit(layout, geometry), catalog)
        }
    }

    private fun bounds(tag: String): Rect = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test fun top_putsTheBarAboveTheGrid_andBottomBelowTheDock_withTheSameGrid() {
        val model = firstRunModel()
        var position by mutableStateOf(SearchBarPosition.TOP)
        rule.setContent {
            PocketLauncherTheme {
                CompositionLocalProvider(LocalActionRunner provides ActionRunner { true }) {
                    HomeWorkspace(
                        model = model,
                        look = HomeLook(),
                        state = rememberHomeState(),
                        labelStyle = HomeLabelStyle.forWallpaper(darkText = false),
                        onGridArea = {},
                        onLaunchFailed = {},
                        barPosition = position,
                    )
                }
            }
        }
        rule.waitForIdle()
        val pill = bounds(SEARCH_PILL_TAG)
        val pagesAtTop = bounds(HOME_PAGER_TAG)
        assertTrue("the bar ($pill) is above the grid ($pagesAtTop)", pill.bottom <= pagesAtTop.top)
        assertTrue("and above the dock", pill.bottom <= bounds(HOME_DOCK_TAG).top)

        position = SearchBarPosition.BOTTOM
        rule.waitForIdle()
        val pillAtBottom = bounds(SEARCH_PILL_TAG)
        val pagesAtBottom = bounds(HOME_PAGER_TAG)
        assertTrue("the bar ($pillAtBottom) is below the dock", pillAtBottom.top >= bounds(HOME_DOCK_TAG).bottom)
        assertTrue("and below the grid", pillAtBottom.top >= pagesAtBottom.bottom)
        // The grid is as tall wherever the bar is: only where it starts changes.
        assertEquals(pagesAtTop.height, pagesAtBottom.height, 1f)
        assertTrue(pagesAtBottom.top < pagesAtTop.top)
    }
}
