package io.github.ninock.pocketlauncher.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.drag.DropTarget
import io.github.ninock.pocketlauncher.core.drag.pageScale
import io.github.ninock.pocketlauncher.core.gestures.DoubleTapAction
import io.github.ninock.pocketlauncher.core.gestures.doubleTapLocks as locksOnDoubleTap
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.home.drag.DragPageClearance
import io.github.ninock.pocketlauncher.home.drag.dropTarget
import io.github.ninock.pocketlauncher.home.edit.AddPageSlot
import io.github.ninock.pocketlauncher.home.edit.EditModeBar
import io.github.ninock.pocketlauncher.home.edit.NewPageOutline
import io.github.ninock.pocketlauncher.icons.IconCache
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.flow.distinctUntilChanged

const val HOME_PAGER_TAG = "home_pager"
const val HOME_DOCK_TAG = "home_dock"

/** Test tag of a home page's grid: this prefix plus the page id. */
const val HOME_PAGE_TAG_PREFIX = "page:"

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

/** The key of the page after the last one, shown while dragging and in edit mode. */
private const val NEW_PAGE_KEY = "\u0000new-page"

/**
 * The home screen proper: pages of icons in a pager, the page indicator, the dock and the search pill, inside the
 * system bars. It reports the space its grid gets through [onGridArea] from the layout pass (not composition),
 * follows [HomeState.pageRequests], and runs every tap through [LocalActionRunner]. [onLaunchFailed] is told when an
 * app could not be opened.
 *
 * Inside the home window (a [LocalHomeController] is provided) it also takes part in dragging and edit mode: each
 * page, the dock and the page after the last register as drop targets; a long press on empty space enters edit mode,
 * where the pages shrink, an add-page slot follows the last page, and the search pill gives way to the edit bar.
 * With [doubleTapLocks], a double tap on empty space locks the screen (spec §5.5). Only empty space listens for it,
 * so a tap on an icon is never held back waiting for a second one.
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
    doubleTapLocks: Boolean = false,
) {
    val runner = LocalActionRunner.current
    val controller = LocalHomeController.current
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
        val editMode = state.editMode
        // The page after the last: something to drop onto while dragging, the add-page slot in edit mode. It is shown
        // under the key the page made from it will have, so that page takes its place without the pager moving.
        val newPageKey = controller?.newPageKey ?: NEW_PAGE_KEY
        val madeReal = model.pages.any { it.id == newPageKey }
        if (controller != null && madeReal) LaunchedEffect(newPageKey) { controller.renewNewPageKey() }
        val newPage = controller != null && !madeReal && (editMode || controller.drag.session != null)
        val pages by rememberUpdatedState(model.pages)
        val extra by rememberUpdatedState(if (newPage) 1 else 0)
        val ghostKey by rememberUpdatedState(newPageKey)
        val defaultPage = look.defaultPage.coerceIn(0, (model.pages.size - 1).coerceAtLeast(0))
        val pagerState = rememberPagerState(initialPage = defaultPage) { pages.size + extra }
        SideEffect {
            state.defaultPage = defaultPage
            controller?.pager = pagerState
        }
        val pageSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        LaunchedEffect(pagerState, state) {
            state.pageRequests.collect { request ->
                val last = pagerState.pageCount - 1
                if (last < 0) return@collect
                val target = request.index.coerceIn(0, last)
                if (request.animate) pagerState.animateScrollToPage(target, animationSpec = pageSpec) else pagerState.scrollToPage(target)
            }
        }
        if (controller != null) ReportShownPage(pagerState) { index -> pages.getOrNull(index)?.id }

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
        val grid = model.geometry.grid
        // Read only in graphics layers: the edit-mode transition never recomposes the pages.
        val editProgress = animateFloatAsState(if (editMode) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "edit")
        val dragProgress = animateFloatAsState(
            if (controller?.drag?.session != null) 1f else 0f,
            MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "springLoaded",
        )

        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(insets)
                // Empty space: a long press enters edit mode; in edit mode, a tap on a page leaves it; a double tap
                // locks when set. Tiles, widgets and the pill take their own presses first, so none of this sees them.
                .then(
                    if (controller == null) {
                        Modifier
                    } else {
                        Modifier.pointerInput(controller, doubleTapLocks) {
                            detectTapGestures(
                                onDoubleTap = if (doubleTapLocks) {
                                    { if (locksOnDoubleTap(DoubleTapAction.LOCK_SCREEN, layerOpen = state.layers.top != null)) runner.run(Action.LockScreen) }
                                } else {
                                    null
                                },
                                onLongPress = { if (!state.editMode) state.enterEditMode() },
                                onTap = { if (state.editMode) state.exitEditMode() },
                            )
                        }
                    },
                ),
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                key = { index -> pages.getOrNull(index)?.id ?: ghostKey },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(HOME_PAGER_TAG)
                    .graphicsLayer {
                        // Edit mode shrinks the pages to 85 %; a drag shrinks them from the top just enough that the
                        // first row clears the Remove and Uninstall targets (spring-loaded, as in Launcher3).
                        val scale = pageScale(size.height, editProgress.value, dragProgress.value, DragPageClearance.toPx())
                        scaleX = scale.scale
                        scaleY = scale.scale
                        transformOrigin = TransformOrigin(0.5f, scale.pivotY)
                    }
                    // After the layer: the drag controller sees the pager as drawn, zoom included.
                    .then(if (controller != null) Modifier.onPlaced { controller.drag.trackPager(it) } else Modifier),
            ) { index ->
                val page = pages.getOrNull(index)
                BoxWithConstraints(Modifier.fillMaxSize().padding(start = PageSidePadding, end = PageSidePadding, top = PageTopPadding)) {
                    val iconSize = fittedIconSize(iconDp, maxWidth / grid.columns, maxHeight / grid.rows, look.showLabels, look.labelScale)
                    val outline = Modifier.graphicsLayer { alpha = editProgress.value }.border(1.5.dp, labelStyle.color.copy(alpha = 0.45f), MaterialTheme.shapes.extraLarge)
                    when {
                        page != null -> {
                            // Each page's outline, shown as edit mode comes in.
                            if (controller != null) Box(Modifier.fillMaxSize().then(outline))
                            CellPage(
                                page.tiles,
                                grid,
                                Modifier
                                    .fillMaxSize()
                                    .testTag(HOME_PAGE_TAG_PREFIX + page.id)
                                    .then(if (controller != null) Modifier.dropTarget(controller.drag, "page:${page.id}", DropTarget.Page(page.id, grid)) else Modifier),
                                effects = controller?.drag,
                            ) { tile ->
                                HomeTileView(tile, iconSize, look.showLabels, labelStyle, onTileClick)
                            }
                        }
                        controller != null -> {
                            val target = Modifier.dropTarget(controller.drag, "page:new", DropTarget.NewPage(grid))
                            if (editMode) {
                                AddPageSlot(onAdd = controller::addPage, color = labelStyle.color, modifier = target)
                            } else {
                                NewPageOutline(color = labelStyle.color, modifier = target)
                            }
                        }
                    }
                }
            }
            PageIndicator(pagerState, model.pages.size + extra, labelStyle.color)
            val slots = model.geometry.dock.slots
            BoxWithConstraints(Modifier.fillMaxWidth().height(DockHeight).padding(horizontal = PageSidePadding)) {
                val iconSize = fittedIconSize(iconDp, maxWidth / slots, maxHeight, showLabel = false)
                DockRow(
                    model.dock,
                    slots,
                    Modifier
                        .fillMaxSize()
                        .testTag(HOME_DOCK_TAG)
                        .then(if (controller != null) Modifier.dropTarget(controller.drag, "dock", DropTarget.Dock(slots)) else Modifier),
                    effects = controller?.drag,
                ) { tile ->
                    HomeTileView(tile, iconSize, showLabel = false, labelStyle = labelStyle, onClick = onTileClick)
                }
            }
            val barIn = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            val barOut = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            AnimatedContent(
                targetState = editMode && controller != null,
                transitionSpec = { fadeIn(barIn) togetherWith fadeOut(barOut) },
                label = "bottomBar",
            ) { editing ->
                val padding = Modifier.padding(start = PillSidePadding, end = PillSidePadding, top = PillTopPadding, bottom = PillBottomPadding)
                when {
                    editing -> EditModeBar(runner, onFailed = onLaunchFailed, modifier = padding.height(SearchPillHeight))
                    look.searchPillVisible -> SearchPill(
                        onClick = { runner.run(Action.OpenSearch()) },
                        onLongClick = { runner.run(Action.OpenSettings()) },
                        modifier = padding,
                    )
                    else -> Box(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Tells the controller which page is in view once paging settles, so a pin request lands on it. */
@Composable
private fun ReportShownPage(pagerState: PagerState, idAt: (Int) -> String?) {
    val controller = LocalHomeController.current ?: return
    val latest by rememberUpdatedState(idAt)
    LaunchedEffect(pagerState, controller) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { controller.onPageShown(latest(it)) }
    }
}

