package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.icons.IconCache
import io.github.ninock.pocketlauncher.prefs.Prefs

const val HOME_PAGER_TAG = "home_pager"
const val HOME_DOCK_TAG = "home_dock"

internal val PageTopPadding = 8.dp
internal val PageSidePadding = 8.dp
internal val PillTopPadding = 8.dp
internal val PillBottomPadding = 12.dp
internal val PillSidePadding = 16.dp

/**
 * The dock's height: room for the largest icon the icon-size setting allows, plus padding. Fixed, so the Auto rows
 * (which reserve exactly this) never change with the icon size.
 */
val DockHeight: Dp = (IconCache.BASE_DP * Prefs.IconSizePercent.range.last / 100f).dp + 24.dp

/**
 * Space below the grid that the Auto rows count on: the page padding, indicator, dock and search pill. It is
 * counted even while the pill is hidden, so toggling the pill never changes the grid.
 */
internal val ReservedBelowGrid = PageTopPadding + PageIndicatorHeight + DockHeight + PillTopPadding + SearchPillHeight + PillBottomPadding

/**
 * The insets home lays out in: the system bars, whether or not they are showing at the moment, and the display
 * cutout. Not the IME, so a keyboard over home never re-measures the grid, and not the bars' current visibility, so
 * an app that hid them on its way out never changes it either.
 */
internal val HomeInsets: WindowInsets
    @Composable get() = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)

/**
 * The [GridArea] of a window [widthPx] × [heightPx] whose [HomeInsets] are [topPx] and [bottomPx]: the full width, and
 * the height between the bars less what the indicator, dock and pill reserve.
 */
fun Density.gridAreaFor(widthPx: Int, heightPx: Int, topPx: Int, bottomPx: Int): GridArea {
    val usable = (heightPx - topPx - bottomPx).toDp()
    return GridArea(
        widthDp = widthPx.toDp().value,
        heightDp = (usable - ReservedBelowGrid).value,
        insetsKnown = topPx > 0 || bottomPx > 0,
    )
}

/**
 * The home screen proper: pages of icons in a pager, the page indicator, the dock and the search pill, inside the
 * system bars. It reports the space its grid gets through [onGridArea] from the layout pass (not composition),
 * follows [HomeState.pageRequests], and runs every tap through [LocalActionRunner]. [onLaunchFailed] is told when an
 * app could not be opened.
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
    val insets = HomeInsets
    val lastArea = remember { arrayOfNulls<GridArea>(1) }
    Box(
        modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                // Insets are read here, in the layout pass: a change re-runs layout only, never composition.
                val area = gridAreaFor(constraints.maxWidth, constraints.maxHeight, insets.getTop(this), insets.getBottom(this))
                if (constraints.hasBoundedHeight && constraints.maxWidth > 0 && area != lastArea[0]) {
                    lastArea[0] = area
                    reportArea(area)
                }
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
    ) {
        model ?: return@Box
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
            val slots = model.geometry.dock.slots
            BoxWithConstraints(Modifier.fillMaxWidth().height(DockHeight).padding(horizontal = PageSidePadding)) {
                val iconSize = fittedIconSize(iconDp, maxWidth / slots, maxHeight, showLabel = false)
                DockRow(model.dock, slots, Modifier.fillMaxSize().testTag(HOME_DOCK_TAG)) { tile ->
                    HomeTileView(tile, iconSize, showLabel = false, labelStyle = labelStyle, onClick = onTileClick)
                }
            }
            if (look.searchPillVisible) {
                SearchPill(
                    onClick = { runner.run(Action.OpenSearch()) },
                    onLongClick = { runner.run(Action.OpenSettings()) },
                    modifier = Modifier.padding(start = PillSidePadding, end = PillSidePadding, top = PillTopPadding, bottom = PillBottomPadding),
                )
            }
        }
    }
}
