package io.github.ninock.pocketlauncher.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.drag.DropTarget
import io.github.ninock.pocketlauncher.core.drag.pageScale
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.doubleTapRuns
import io.github.ninock.pocketlauncher.core.home.EDIT_DIM
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.home.PagePoint
import io.github.ninock.pocketlauncher.core.home.editFade
import io.github.ninock.pocketlauncher.core.home.pageOrigin
import io.github.ninock.pocketlauncher.core.home.pagesRaise
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.look.PageTransition
import io.github.ninock.pocketlauncher.core.look.effectiveTransition
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition
import io.github.ninock.pocketlauncher.core.searchbar.barSlots
import io.github.ninock.pocketlauncher.core.searchbar.dragClearance
import io.github.ninock.pocketlauncher.core.searchbar.editBarPosition
import io.github.ninock.pocketlauncher.core.searchbar.editBarRoom
import io.github.ninock.pocketlauncher.core.searchbar.pagesDrop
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
 * counted even while the pill is hidden, so toggling the pill never changes the grid, and wherever the pill is (with
 * the bar at the top its slot is above the pages instead, the same height), so moving it never does either.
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
 * A double tap on empty space runs [doubleTap] (spec §5.5; L6: any action) unless it is Nothing. Only empty space
 * listens for it, and only while it has an action, so a tap on an icon is never held back waiting for a second one.
 *
 * The search pill sits at [barPosition] (batch I): below the dock, or under the status bar above the pages, in a slot
 * of the same height either way, so the grid is the same wherever it is. Edit mode's bar takes its place. [barItems]
 * are the bar's buttons and chips, drawn at its end.
 *
 * Pages move as [pageTransition] says (L17), drawn from the pager's offset ([pageEffect]), except where the system's
 * animations are off, and while pages are being edited (edit mode's shrunken pages) or an item is being dragged across
 * them: there drop targets and the pages' drawn bounds must stay where the pager puts them, so they slide.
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
    doubleTap: GestureAction = GestureAction.None,
    barPosition: SearchBarPosition = SearchBarPosition.BOTTOM,
    barItems: (@Composable RowScope.(bar: () -> Rect) -> Unit)? = null,
    pageTransition: PageTransition = PageTransition.SLIDE,
) {
    val runner = LocalActionRunner.current
    val controller = LocalHomeController.current
    val reportArea by rememberUpdatedState(onGridArea)
    val insets = HomeInsets
    val lastArea = remember { arrayOfNulls<GridArea>(1) }
    Box(
        modifier
            .fillMaxSize()
            // Edit mode dims the wallpaper slightly, with the one progress.
            .drawBehind {
                val dim = EDIT_DIM * editFade(state.editProgress)
                if (dim > 0f) drawRect(Color.Black, alpha = dim)
            }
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
        // Edit mode's parts are here from the moment it starts coming in until it has gone; this changes only then, so
        // the transition itself, read from state.editProgress while drawing, never recomposes.
        val editShown = Layer.EDIT in state.layers.layers
        // How far the edit bar stands out of the search pill's slot, in px: at the bottom the dock and the indicator rise
        // by it, at the top it hangs over the pages.
        val barRise = remember { mutableFloatStateOf(0f) }
        // The search bar's slot (the same height wherever it is, so the grid never changes), and where edit mode's bar
        // stands: in the search bar's place, or at the bottom while it is hidden.
        val slotHeight = PillTopPadding + SearchPillHeight + PillBottomPadding
        val barSlot = barSlots(barPosition, look.searchPillVisible, slotHeight.value)
        // The long press below reads the slot above the pages as it is now (the bar may move while home stays composed).
        val slotAbove by rememberUpdatedState(barSlot.above.dp)
        val editAt = editBarPosition(barPosition, look.searchPillVisible)
        val haptics = LocalHapticFeedback.current
        val slideDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
        // The page after the last: something to drop onto while dragging, the add-page slot in edit mode. It is shown
        // under the key the page made from it will have, so that page takes its place without the pager moving.
        val newPageKey = controller?.newPageKey ?: NEW_PAGE_KEY
        val madeReal = model.pages.any { it.id == newPageKey }
        if (controller != null && madeReal) LaunchedEffect(newPageKey) { controller.renewNewPageKey() }
        val newPage = controller != null && !madeReal && (editShown || controller.drag.session != null)
        val pages by rememberUpdatedState(model.pages)
        val extra by rememberUpdatedState(if (newPage) 1 else 0)
        val ghostKey by rememberUpdatedState(newPageKey)
        val defaultPage = look.defaultPage.coerceIn(0, (model.pages.size - 1).coerceAtLeast(0))
        val pagerState = rememberPagerState(initialPage = defaultPage) { pages.size + extra }
        SideEffect {
            state.defaultPage = defaultPage
            controller?.pager = pagerState
        }
        val pageEffectNow = effectiveTransition(pageTransition, rememberAnimationsOn(), rearranging = editShown || controller?.drag?.session != null)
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
                ItemKind.FOLDER, ItemKind.WIDGET, ItemKind.STACK -> true
            }
            if (!started) onLaunchFailed()
        }
        val iconDp = look.iconSizeDp.dp
        val grid = model.geometry.grid
        // Read only in graphics layers, like edit mode's progress: neither transition recomposes the pages.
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
                // runs its action when set. Tiles, widgets and the pill take their own presses first, so none of this
                // sees them.
                .then(
                    if (controller == null) {
                        Modifier
                    } else {
                        Modifier.pointerInput(controller, doubleTap) {
                            detectTapGestures(
                                onDoubleTap = if (doubleTap != GestureAction.None) {
                                    { if (doubleTapRuns(doubleTap, layerOpen = state.layers.top != null)) controller.runGesture(doubleTap) }
                                } else {
                                    null
                                },
                                // Felt at once; edit mode grows out of the pressed point, in the pages' own pixels:
                                // the pager starts where this area does, or below the search bar's slot when the bar
                                // is at the top.
                                onLongPress = { at ->
                                    if (!state.editMode) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        state.enterEditMode(at - Offset(0f, slotAbove.toPx()))
                                    }
                                },
                                onTap = { if (state.editMode) state.exitEditMode() },
                            )
                        }
                    },
                ),
        ) {
            if (barSlot.above > 0f) {
                BarSlot(barSlot.above.dp, top = true, editAt, look, state, editShown, barRise, onLaunchFailed, barItems)
            }
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                key = { index -> pages.getOrNull(index)?.id ?: ghostKey },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(HOME_PAGER_TAG)
                    .graphicsLayer {
                        // Edit mode shrinks the pages to 85 %, growing out of the long press and settling in its own
                        // place; a drag shrinks them from the top just enough that the first row clears the Remove
                        // and Uninstall targets (spring-loaded, as in Launcher3).
                        val edit = state.editProgress
                        val drag = dragProgress.value
                        // A search bar at the top already keeps the first row clear of the drag's targets.
                        val clearance = dragClearance(barPosition, look.searchPillVisible, slotHeight.toPx(), DragPageClearance.toPx())
                        val scale = pageScale(size.height, edit, drag, clearance)
                        val pressed = state.editPressedAt?.takeIf { size.width > 0f && size.height > 0f }?.let { PagePoint(it.x / size.width, it.y / size.height) }
                        val origin = pageOrigin(scale, edit, drag, pressed)
                        scaleX = scale.scale
                        scaleY = scale.scale
                        transformOrigin = TransformOrigin(origin.x, origin.y)
                        // Clear of the indicator, should the edit bar lift it further than the pages shrink; or, at the
                        // top, of the edit bar hanging down over them.
                        val room = editBarRoom(editAt, barRise.floatValue, edit)
                        translationY = if (editAt == SearchBarPosition.TOP) {
                            pagesDrop(scale.scale, origin, size.height, room.hang)
                        } else {
                            -pagesRaise(scale.scale, origin, size.height, room.dockLift)
                        }
                    }
                    // After the layer: the drag controller sees the pager as drawn, zoom included.
                    .then(if (controller != null) Modifier.onPlaced { controller.drag.trackPager(it) } else Modifier),
            ) { index ->
                val page = pages.getOrNull(index)
                BoxWithConstraints(
                    Modifier
                        .fillMaxSize()
                        .then(if (pageEffectNow == PageTransition.SLIDE) Modifier else Modifier.pageEffect(pagerState, index, pageEffectNow, slideDirection < 0f))
                        .padding(start = PageSidePadding, end = PageSidePadding, top = PageTopPadding),
                ) {
                    val iconSize = fittedIconSize(iconDp, maxWidth / grid.columns, maxHeight / grid.rows, look.showLabels, look.labelScale)
                    when {
                        page != null -> {
                            // Each page's outline, fading in and rounding its corners as edit mode comes in.
                            if (controller != null) EditOutline(labelStyle.color, MaterialTheme.shapes.extraLarge, state)
                            CellPage(
                                page.tiles,
                                grid,
                                Modifier
                                    .fillMaxSize()
                                    .testTag(HOME_PAGE_TAG_PREFIX + page.id)
                                    // The cell area in whole pixels, for the size a new widget's bind carries.
                                    .then(if (controller != null) Modifier.onSizeChanged { controller.widgets.host.onHomePageLaidOut(it.width, it.height) } else Modifier)
                                    .then(if (controller != null) Modifier.dropTarget(controller.drag, "page:${page.id}", DropTarget.Page(page.id, grid)) else Modifier),
                                effects = controller?.drag,
                            ) { tile ->
                                HomeTileView(tile, iconSize, look.showLabels, labelStyle, onTileClick)
                            }
                        }
                        controller != null -> {
                            val target = Modifier.dropTarget(controller.drag, "page:new", DropTarget.NewPage(grid))
                            if (editShown) {
                                // Fading and sliding with edit mode, in and out, from the side the pages go on to. After the
                                // drop target, which keeps the slot's place.
                                val slide = target.graphicsLayer {
                                    val shown = editFade(state.editProgress)
                                    alpha = shown
                                    translationX = (1f - shown) * SlotSlide.toPx() * slideDirection
                                }
                                AddPageSlot(onAdd = controller::addPage, color = labelStyle.color, modifier = slide)
                            } else {
                                NewPageOutline(color = labelStyle.color, modifier = target)
                            }
                        }
                    }
                }
            }
            // The indicator and the dock rise over a tall edit bar at the bottom, with edit mode's progress.
            val lift = Modifier.graphicsLayer { translationY = -editBarRoom(editAt, barRise.floatValue, state.editProgress).dockLift }
            // The page after the last has its dot: there at once while dragging, fading and sliding in with edit mode.
            val ghost = controller != null && !madeReal
            PageIndicator(
                pagerState,
                model.pages.size,
                labelStyle.color,
                modifier = lift,
                extra = {
                    when {
                        !ghost -> 0f
                        controller.drag.session != null -> 1f
                        else -> editFade(state.editProgress)
                    }
                },
            )
            val slots = model.geometry.dock.slots
            BoxWithConstraints(Modifier.then(lift).fillMaxWidth().height(DockHeight).padding(horizontal = PageSidePadding)) {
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
            // The search pill's slot below the dock (none while the bar is at the top or hidden; edit mode's bar still
            // stands here then).
            BarSlot(barSlot.below.dp, top = false, editAt, look, state, editShown, barRise, onLaunchFailed, barItems)
        }
    }
}

/**
 * The search pill's slot, its height ([height]) fixed whatever shows in it, so the pages never change size: the pill,
 * and over it in edit mode the edit bar, which comes in as the pill gives way (sinking at the bottom, rising at the top)
 * and fades. The bar stands as tall as its labels need, out of the slot if it must: above it at the bottom, where the
 * indicator and the dock rise by that much, and hanging below it at the top ([top]), over the pages. [editAt] is where
 * edit mode's bar stands; a slot shows it only when that is this slot.
 */
@Composable
private fun BarSlot(
    height: Dp,
    top: Boolean,
    editAt: SearchBarPosition,
    look: HomeLook,
    state: HomeState,
    editShown: Boolean,
    barRise: MutableFloatState,
    onLaunchFailed: () -> Unit,
    items: (@Composable RowScope.(bar: () -> Rect) -> Unit)?,
) {
    val runner = LocalActionRunner.current
    val controller = LocalHomeController.current
    val atTop = editAt == SearchBarPosition.TOP
    if (height <= 0.dp && (top || atTop)) return
    // At the top, the larger gap is the status bar's side; the pages add their own below.
    val padding = Modifier.padding(
        start = PillSidePadding,
        end = PillSidePadding,
        top = if (top) PillBottomPadding else PillTopPadding,
        bottom = if (top) PillTopPadding else PillBottomPadding,
    )
    val pillHere = look.searchPillVisible && height > 0.dp
    Box(Modifier.fillMaxWidth().height(height)) {
        if (pillHere) {
            SearchPill(
                // In edit mode (the bar's gaps reach it) it is empty space: a tap leaves edit mode.
                onClick = { if (state.editMode) state.exitEditMode() else runner.run(Action.OpenSearch()) },
                onLongClick = { if (!state.editMode) runner.run(Action.OpenSettings()) },
                modifier = padding
                    .graphicsLayer {
                        val gone = editFade(state.editProgress)
                        alpha = 1f - gone
                        translationY = gone * PillSink.toPx() * if (top) -1f else 1f
                    }
                    .then(if (editShown) Modifier.clearAndSetSemantics {} else Modifier),
                items = items,
            )
        }
        if (editShown && controller != null && atTop == top) {
            EditModeBar(
                runner,
                onFailed = onLaunchFailed,
                modifier = Modifier.standingIn(barRise, hanging = top).then(padding),
                progress = { state.editProgress },
                fromTop = top,
            )
        }
    }
}

/** How far the search pill sinks (or, at the top, rises) as edit mode's bar takes its place. */
private val PillSink = 16.dp

/** How far the add-page slot slides in from as edit mode comes in. */
private val SlotSlide = 48.dp

/** The width of a page's edit-mode outline. */
private val OutlineWidth = 1.5.dp

/**
 * Lays the edit bar out at its own height in the pill's slot, its bottom on the slot's (or, [hanging] from a slot at
 * the top, its top on the slot's): what it stands out of the slot, in px, goes to [rise]. The slot itself keeps its
 * height, so nothing else is laid out again.
 */
private fun Modifier.standingIn(rise: MutableFloatState, hanging: Boolean = false): Modifier = layout { measurable, constraints ->
    val bar = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val slot = if (constraints.hasBoundedHeight) constraints.maxHeight else bar.height
    rise.floatValue = (bar.height - slot).coerceAtLeast(0).toFloat()
    layout(bar.width, slot) { bar.place(0, if (hanging) 0 else slot - bar.height) }
}

/**
 * A page's outline in edit mode, drawn from the one progress: it fades in, and its corners round from the screen's
 * square ones to [shape]'s as the page shrinks.
 */
@Composable
private fun EditOutline(color: Color, shape: CornerBasedShape, state: HomeState) {
    val stroke = color.copy(alpha = 0.45f)
    Box(
        Modifier.fillMaxSize().drawBehind {
            val shown = editFade(state.editProgress)
            if (shown <= 0f) return@drawBehind
            val width = OutlineWidth.toPx()
            val radius = shape.topStart.toPx(size, this) * shown
            drawRoundRect(
                color = stroke,
                topLeft = Offset(width / 2f, width / 2f),
                size = Size(size.width - width, size.height - width),
                cornerRadius = CornerRadius(radius),
                alpha = shown,
                style = Stroke(width),
            )
        },
    )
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

