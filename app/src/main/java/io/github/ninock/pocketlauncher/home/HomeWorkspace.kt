package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.layout.ItemKind

const val HOME_PAGER_TAG = "home_pager"
const val HOME_DOCK_TAG = "home_dock"

private val PageTopPadding = 8.dp
private val PageSidePadding = 8.dp
private val DockMinHeight = 80.dp
private val PillTopPadding = 8.dp
private val PillBottomPadding = 12.dp

/**
 * Space below the grid that the Auto rows count on: indicator, dock at the default icon size, and the search pill.
 * It is counted even while the pill is hidden, so toggling the pill never changes the grid.
 */
private val ReservedBelowGrid = PageTopPadding + PageIndicatorHeight + DockMinHeight + PillTopPadding + SearchPillHeight + PillBottomPadding

/**
 * The home screen proper: pages of icons in a pager, the page indicator, the dock and the search pill, inside the
 * system bars. It reports the space its grid gets through [onGridArea], follows [HomeState.pageRequests], and runs
 * every tap through [LocalActionRunner]. [onLaunchFailed] is told when an app could not be opened.
 */
@Composable
fun HomeWorkspace(
    model: HomeModel?,
    look: HomeLook,
    state: HomeState,
    labelStyle: HomeLabelStyle,
    onGridArea: (GridArea) -> Unit,
    onLaunchFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val runner = LocalActionRunner.current
    val reportArea by rememberUpdatedState(onGridArea)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val insets = WindowInsets.safeDrawing
        val usableHeight = with(density) { (constraints.maxHeight - insets.getTop(density) - insets.getBottom(density)).toDp() }
        val gridArea = GridArea(maxWidth.value, (usableHeight - ReservedBelowGrid).value)
        LaunchedEffect(gridArea) { reportArea(gridArea) }

        model ?: return@BoxWithConstraints
        val pages by rememberUpdatedState(model.pages)
        val defaultPage = look.defaultPage.coerceIn(0, (model.pages.size - 1).coerceAtLeast(0))
        val pagerState = rememberPagerState(initialPage = defaultPage) { pages.size }
        SideEffect { state.defaultPage = defaultPage }
        val pageSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        LaunchedEffect(pagerState, state) {
            state.pageRequests.collect { request ->
                val last = pagerState.pageCount - 1
                if (last < 0) return@collect
                val target = request.index.coerceIn(0, last)
                if (request.animate) pagerState.animateScrollToPage(target, animationSpec = pageSpec) else pagerState.scrollToPage(target)
            }
        }

        val onTileClick: (HomeTile, IntRect) -> Unit = { tile, bounds ->
            val rect = bounds.takeIf { it != IntRect.Zero }
            val started = when (tile.kind) {
                ItemKind.APP -> tile.app?.let { runner.run(Action.LaunchApp(it, rect)) } ?: false
                ItemKind.SHORTCUT -> tile.shortcut?.let {
                    runner.run(Action.LaunchShortcut(it.packageName, it.shortcutId, it.userSerial, rect))
                } ?: false
                ItemKind.FOLDER, ItemKind.WIDGET -> true
            }
            if (!started) onLaunchFailed()
        }
        val iconDp = look.iconSizeDp.dp

        Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                key = { index -> pages.getOrNull(index)?.id ?: index },
                modifier = Modifier.weight(1f).fillMaxWidth().testTag(HOME_PAGER_TAG),
            ) { index ->
                val page = pages.getOrNull(index) ?: return@HorizontalPager
                BoxWithConstraints(Modifier.fillMaxSize().padding(start = PageSidePadding, end = PageSidePadding, top = PageTopPadding)) {
                    val grid = model.geometry.grid
                    val iconSize = fittedIconSize(iconDp, maxWidth / grid.columns, maxHeight / grid.rows, look.showLabels)
                    CellPage(page.tiles, grid, Modifier.fillMaxSize()) { tile ->
                        HomeTileView(tile, iconSize, look.showLabels, labelStyle, onTileClick)
                    }
                }
            }
            PageIndicator(pagerState, model.pages.size, labelStyle.color)
            val dockHeight = max(DockMinHeight, iconDp + 24.dp)
            val slots = model.geometry.dock.slots
            BoxWithConstraints(Modifier.fillMaxWidth().height(dockHeight).padding(horizontal = PageSidePadding)) {
                val iconSize = fittedIconSize(iconDp, maxWidth / slots, maxHeight, showLabel = false)
                DockRow(model.dock, slots, Modifier.fillMaxSize().testTag(HOME_DOCK_TAG)) { tile ->
                    HomeTileView(tile, iconSize, showLabel = false, labelStyle = labelStyle, onClick = onTileClick)
                }
            }
            if (look.searchPillVisible) {
                SearchPill(
                    onClick = { runner.run(Action.OpenSearch()) },
                    onLongClick = { runner.run(Action.OpenSettings()) },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = PillTopPadding, bottom = PillBottomPadding),
                )
            }
        }
    }
}
