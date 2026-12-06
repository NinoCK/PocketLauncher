package io.github.ninock.pocketlauncher.home.folder

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.drag.Box as PixelBox
import io.github.ninock.pocketlauncher.core.home.FOLDER_PULL_RANGE
import io.github.ninock.pocketlauncher.core.home.FOLDER_SCREEN_COLUMNS
import io.github.ninock.pocketlauncher.core.home.folderScreenLayout
import io.github.ninock.pocketlauncher.core.home.largeFolderIconBox
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.home.CellPage
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeFolder
import io.github.ninock.pocketlauncher.home.HomeInsets
import io.github.ninock.pocketlauncher.home.HomeLabelStyle
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.HomeTileView
import io.github.ninock.pocketlauncher.home.LocalLabelScale
import io.github.ninock.pocketlauncher.home.OpenFolder
import io.github.ninock.pocketlauncher.home.drag.DragPageClearance
import io.github.ninock.pocketlauncher.home.labelHeight
import kotlin.math.roundToInt

/** Test tags of the full-screen folder (the whole screen, where a tap on empty space closes it), and of its grid. */
const val FOLDER_SCREEN_TAG = "folder_screen"
const val FOLDER_SCREEN_GRID_TAG = "folder_screen_grid"

/**
 * A large folder open full screen (the owner's reference, batch J): over the wallpaper blurred, no surface or card, its
 * name in large light type and under it its apps three across, low on the screen where the thumb reaches them. An
 * in-tree layer over the whole window, never the pop-up card; moved by [progress].
 *
 * - **Under it** ([FolderBackdrop]): the wallpaper alone; home fades out as the folder opens. By default the wallpaper
 *   is blurred behind the window (HomeActivity) under a soft dim, where the system allows it, and dimmed more
 *   elsewhere; Settings › Home can leave it as it is or lay a colour over it.
 * - **Where things go** (`:core` folderScreenLayout): the grid from 40 % of the height, the name above it, aligned with
 *   the first column's icons. More rows than fit keep the grid's bottom low and grow it upward; more than that stop the
 *   name under the status bar, and the grid scrolls.
 * - **The apps**: home tiles at home's icon size (its labels at Settings › App name size): a tap launches, a long press
 *   shows the app's menu, and moving on drags it, to reorder it in the grid (as in the card) or out to home: a drag that
 *   stays outside the name and the grid for a moment closes the folder and carries on over home.
 * - **Motion**: opening, the apps fly out of the card on home, each from where the card draws it (`:core`
 *   largeFolderIconBox; the apps it doesn't draw grow out of its overflow slot), to their places, the labels and the
 *   name fading in as they land; closing (or a pull) flies them back. All by the folder's one progress, on the app's
 *   calm folder springs (Motion.folderOpen and folderClose), read while drawing.
 * - **Closing**: a tap anywhere but on an app (its icon and label) or the name, Back, HOME, or a pull down, which the
 *   apps follow back toward the card ([PullToClose] on the grid, [RootPull] anywhere else).
 * - **The name**: a tap renames it (unless home is locked: then it does nothing, and still doesn't close the folder).
 *
 * [style] is the folder's on home, for where its apps fly from (none: they grow in place); [iconSize] is home's icon
 * size. The name and labels are dark or light as the backdrop ([LocalFolderBackdrop]) says.
 */
@Composable
internal fun FolderScreen(
    controller: HomeController,
    open: OpenFolder,
    folder: HomeFolder,
    style: FolderStyle?,
    progress: () -> Float,
    closing: Boolean,
    iconSize: Dp,
) {
    val state = controller.state
    val density = LocalDensity.current
    val backdrop = LocalFolderBackdrop.current
    val labels = HomeLabelStyle.forWallpaper(darkText = backdrop.darkText)
    val labelScale = LocalLabelScale.current
    var renaming by remember(open) { mutableStateOf(false) }
    val name = folder.title.ifEmpty { stringResource(R.string.folder_unnamed) }
    val closeLabel = stringResource(R.string.folder_close)
    val rows = (folder.members.size.coerceAtLeast(1) + FOLDER_SCREEN_COLUMNS - 1) / FOLDER_SCREEN_COLUMNS
    val scroll = remember(open) { GridScroll() }
    val heightPx = remember { intArrayOf(1) }
    val pull = remember(state, scroll) { PullToClose(state, scroll) { heightPx[0] } }
    val rootPull = remember(state) { RootPull(state) { heightPx[0] } }
    val dragState = rememberDraggableState { rootPull.drag(it) }
    val close = {
        // A rename in progress keeps what was typed (FolderTitle saves as its field goes).
        renaming = false
        state.closeFolder()
    }
    val insets = HomeInsets
    val base = MaterialTheme.typography.displaySmall
    val titleStyle = base.copy(color = labels.color, shadow = labels.shadow, fontWeight = FontWeight.Light, textAlign = TextAlign.Start)
    val titleLine = with(density) { (if (base.lineHeight.isSp) base.lineHeight else base.fontSize * TITLE_LINE).toDp() }
    val titleHeight = titleLine + TitleVerticalPadding * 2
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onSizeChanged { heightPx[0] = it.height.coerceAtLeast(1) }
            .testTag(FOLDER_SCREEN_TAG)
            .semantics {
                paneTitle = name
                // Screen readers have no empty space to tap: closing is an action of the folder.
                customActions = listOf(
                    CustomAccessibilityAction(closeLabel) {
                        close()
                        true
                    },
                )
            }
            // The dim or colour as far as the folder is open, over the wallpaper; home under it has faded out.
            .drawBehind { if (backdrop.scrim.alpha > 0f) drawRect(backdrop.scrim, alpha = progress().coerceIn(0f, 1f)) }
            .then(
                if (closing) {
                    Modifier
                } else {
                    Modifier
                        // A tap that no app or the name took: empty space, between and around the icons too. It is
                        // the folder's, never home's underneath.
                        .pointerInput(open) { detectTapGestures { close() } }
                        // A pull down anywhere the grid doesn't scroll.
                        .draggable(
                            state = dragState,
                            orientation = Orientation.Vertical,
                            onDragStarted = { rootPull.start() },
                            onDragStopped = { rootPull.stop(it) },
                        )
                },
            ),
    ) {
        // Columns of home's icons with room between them, three across, as the reference; narrower on a narrow screen.
        val across = (maxWidth - SideMargin * 2) / FOLDER_SCREEN_COLUMNS
        val icon = min(iconSize, across - MinColumnGap).coerceAtLeast(MinIcon)
        val column = min(icon + ColumnGap, across)
        val row = icon + labelHeight(labelScale) + RowGap
        val layout = with(density) {
            folderScreenLayout(
                width = constraints.maxWidth.toFloat(),
                height = constraints.maxHeight.toFloat(),
                // Under the status bar, and below the Remove and Uninstall pills a drag shows there.
                top = insets.getTop(this) + (DragPageClearance + TopMargin).toPx(),
                bottom = constraints.maxHeight - insets.getBottom(this) - BottomMargin.toPx(),
                rows = rows,
                columnWidth = column.toPx(),
                rowHeight = row.toPx(),
                titleHeight = titleHeight.toPx(),
                titleGap = TitleGap.toPx(),
            )
        }
        SideEffect { scroll.limit(layout.maxScroll) }

        val gridWidth = column * FOLDER_SCREEN_COLUMNS
        // The name starts where the first column's icons do.
        val titleLeftPx = layout.gridLeft + with(density) { ((column - icon) / 2).toPx() }
        val titleMaxWidth = maxWidth - with(density) { titleLeftPx.toDp() } - SideMargin
        val flight = remember(open, style, folder.members, iconSize, density) {
            val card = open.iconBounds.let { PixelBox(it.left, it.top, it.right, it.bottom) }
            val cap = with(density) { iconSize.toPx() }
            val count = folder.members.size
            Flight(
                starts = folder.members.mapIndexedNotNull { index, member ->
                    style?.let { member.id to largeFolderIconBox(card, it, count, index, cap, density.density) }
                }.toMap(),
                progress = progress,
                scroll = scroll,
            )
        }
        SideEffect {
            with(density) {
                flight.place(
                    gridLeft = layout.gridLeft,
                    gridTop = layout.gridTop,
                    viewport = layout.viewportHeight,
                    column = column.toPx(),
                    row = row.toPx(),
                    icon = icon.toPx(),
                    rowGap = RowGap.toPx(),
                )
            }
        }

        // Where a drag of one of its apps is still inside it: the name and the grid. Outside them for a moment, the
        // folder closes and the drag goes on over home.
        Box(
            Modifier
                .offset { IntOffset(layout.gridLeft.roundToInt(), layout.titleTop.roundToInt()) }
                .size(gridWidth, with(density) { (layout.gridBottom - layout.titleTop).toDp() })
                .onGloballyPositioned { controller.drag.trackFolderCard(it) },
        )
        ScreenGrid(
            controller = controller,
            folder = folder,
            rows = rows,
            column = column,
            row = row,
            icon = icon,
            labels = labels,
            scroll = scroll,
            scrolls = layout.scrolls,
            pull = pull,
            progress = progress,
            flight = flight,
            modifier = Modifier
                .offset { IntOffset(layout.gridLeft.roundToInt(), layout.gridTop.roundToInt()) }
                .size(gridWidth, with(density) { layout.viewportHeight.toDp() }),
        )
        val risePx = with(density) { TitleRise.toPx() }
        FolderTitle(
            controller = controller,
            folder = folder,
            renaming = renaming,
            onRenaming = { renaming = it },
            modifier = Modifier
                .offset { IntOffset(titleLeftPx.roundToInt(), layout.titleTop.roundToInt()) }
                .widthIn(max = titleMaxWidth.coerceAtLeast(0.dp))
                .graphicsLayer {
                    // The name fades in, rising a little, as the apps land.
                    val shown = titleAlpha(progress())
                    alpha = shown
                    translationY = (1f - shown) * risePx
                },
            style = titleStyle,
            placeholder = labels.color.copy(alpha = PLACEHOLDER_ALPHA),
            cursor = labels.color,
            alignment = Alignment.CenterStart,
            textPadding = PaddingValues(vertical = TitleVerticalPadding),
            height = titleHeight,
            holdsTaps = true,
        )
    }
}

/**
 * The full-screen folder's grid: [FOLDER_SCREEN_COLUMNS] columns of [column], [rows] rows of [row], in a viewport the
 * size [modifier] gives. When its rows are taller ([scrolls]) they scroll there, and a pull down at the top goes to
 * [pull] first. At rest that viewport clips them (drawing and touches); while the apps fly it doesn't, so they can come
 * from the card wherever it is, and the ones that won't show stay hidden ([Flight]). Registered with the drag
 * controller, so a drag reorders in it as in the card.
 */
@Composable
private fun ScreenGrid(
    controller: HomeController,
    folder: HomeFolder,
    rows: Int,
    column: Dp,
    row: Dp,
    icon: Dp,
    labels: HomeLabelStyle,
    scroll: GridScroll,
    scrolls: Boolean,
    pull: NestedScrollConnection,
    progress: () -> Float,
    flight: Flight,
    modifier: Modifier,
) {
    val spots = rememberFolderGridSpots(controller, folder, FOLDER_SCREEN_COLUMNS, rows)
    val tiles = remember(folder) { folderTiles(folder, FOLDER_SCREEN_COLUMNS) }
    val fling = ScrollableDefaults.flingBehavior()
    Box(
        modifier
            .onPlaced(spots::onViewport)
            .testTag(FOLDER_SCREEN_GRID_TAG)
            .graphicsLayer { clip = scrolls && progress() >= 1f }
            .nestedScroll(pull)
            .scrollable(scroll.state, Orientation.Vertical, overscrollEffect = null, enabled = scrolls, flingBehavior = fling)
            .then(
                if (scrolls) {
                    Modifier.semantics {
                        verticalScrollAxisRange = ScrollAxisRange(value = { scroll.offset }, maxValue = { scroll.max })
                        scrollBy { _, y ->
                            scroll.state.dispatchRawDelta(-y)
                            true
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        CellPage(
            tiles = tiles,
            grid = Grid(FOLDER_SCREEN_COLUMNS, rows),
            effects = controller.drag,
            modifier = Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .size(column * FOLDER_SCREEN_COLUMNS, row * rows)
                .offset { IntOffset(0, -scroll.offset.roundToInt()) }
                .onPlaced(spots::onContent),
        ) { tile ->
            // The cell around the app is empty space (a tap there closes the folder): the tile is as wide as its icon,
            // half a row's gap down from the cell's top, and its label, as wide as the column allows, hangs past its
            // sides. So a tap is the app's only on its icon or its label.
            Box(Modifier.fillMaxSize().graphicsLayer { flight.fly(this, tile) }, contentAlignment = Alignment.TopCenter) {
                HomeTileView(
                    tile = tile,
                    iconSize = icon,
                    showLabel = true,
                    labelStyle = labels,
                    onClick = { _, _ -> },
                    modifier = Modifier.padding(top = RowGap / 2).width(icon),
                    labelAlpha = { labelAlpha(progress()) },
                    labelWidth = column - LabelSideRoom,
                )
            }
        }
    }
}

/**
 * How the full-screen folder's apps fly between the card on home and their places in the grid: each from its box in
 * the card ([starts], window pixels, by member id; none: it grows in place), at the folder's [progress], read while
 * drawing. [place] gives the grid's geometry, in window pixels, once it is laid out.
 */
@Stable
private class Flight(private val starts: Map<String, PixelBox>, private val progress: () -> Float, private val scroll: GridScroll) {
    private var gridLeft = 0f
    private var gridTop = 0f
    private var viewport = 0f
    private var column = 1f
    private var row = 1f
    private var icon = 1f
    private var rowGap = 0f

    fun place(gridLeft: Float, gridTop: Float, viewport: Float, column: Float, row: Float, icon: Float, rowGap: Float) {
        this.gridLeft = gridLeft
        this.gridTop = gridTop
        this.viewport = viewport
        this.column = column
        this.row = row
        this.icon = icon.coerceAtLeast(1f)
        this.rowGap = rowGap
    }

    /** [tile]'s cell layer: where its icon is on the way, how large, and whether it shows. */
    fun fly(layer: GraphicsLayerScope, tile: HomeTile) = with(layer) {
        val p = progress().coerceIn(0f, 1f)
        if (p >= 1f) {
            translationX = 0f
            translationY = 0f
            scaleX = 1f
            scaleY = 1f
            alpha = 1f
            return@with
        }
        // Its icon's centre at rest, scrolled as the grid is.
        val restTop = gridTop + tile.cell.y * row - scroll.offset
        val restX = gridLeft + (tile.cell.x + 0.5f) * column
        val restY = restTop + rowGap / 2f + icon / 2f
        val from = starts[tile.id] ?: PixelBox(restX, restY, restX, restY)
        val left = 1f - p
        translationX = (from.center.x - restX) * left
        translationY = (from.center.y - restY) * left
        val scale = lerp(from.width / icon, 1f, p)
        scaleX = scale
        scaleY = scale
        if (size.height > 0f) transformOrigin = TransformOrigin(0.5f, (rowGap / 2f + icon / 2f) / size.height)
        // A row that won't show in the viewport doesn't fly; an app the card didn't draw grows in out of nothing.
        val shows = restTop + row > gridTop && restTop < gridTop + viewport
        alpha = when {
            !shows -> 0f
            from.width <= 0f -> (p * APPEAR_SPEED).coerceAtMost(1f)
            else -> 1f
        }
    }
}

/**
 * The full-screen folder grid's scroll: [offset] pixels down its rows, at most [max]. Its own state (not a
 * ScrollState), so the viewport clips only at rest and the apps can fly in from outside it.
 */
@Stable
private class GridScroll {
    var offset by mutableFloatStateOf(0f)
        private set

    var max by mutableFloatStateOf(0f)
        private set

    val atTop: Boolean get() = offset <= 0f

    /** Finger deltas (down positive) move the rows with the finger, within 0 and [max]. */
    val state = ScrollableState { delta ->
        val before = offset
        offset = (offset - delta).coerceIn(0f, max)
        before - offset
    }

    fun limit(maxScroll: Float) {
        max = maxScroll.coerceAtLeast(0f)
        if (offset > max) offset = max
    }
}

/**
 * A pull down on the full-screen folder's grid while it is scrolled to its top: the folder follows the finger back
 * toward its card (a pull of [FOLDER_PULL_RANGE] of the screen's height all the way), and up again until it is fully
 * open, when the grid scrolls once more. On release it closes or springs back open (HomeState.settleFolder). A pull
 * that began before the last Back or HOME, or after the folder started closing, moves nothing.
 */
private class PullToClose(
    private val state: HomeState,
    private val scroll: GridScroll,
    private val heightPx: () -> Int,
) : NestedScrollConnection {
    private var token: Int? = null

    private val range: Float get() = heightPx().coerceAtLeast(1) * FOLDER_PULL_RANGE

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        val dy = available.y
        val current = token
        if (current != null) {
            if (state.folder == null || !state.isCurrent(current)) {
                token = null
                return Offset.Zero
            }
            // Back up to fully open: the pull is over, and the grid scrolls again.
            if (dy < 0f && state.folderProgress >= 1f) {
                token = null
                return Offset.Zero
            }
            state.dragFolderBy(-dy / range, current)
            return Offset(0f, dy)
        }
        if (dy <= 0f || !scroll.atTop || state.folder == null) return Offset.Zero
        val gesture = state.beginDrag().also { token = it }
        state.dragFolderBy(-dy / range, gesture)
        return Offset(0f, dy)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val gesture = token ?: return Velocity.Zero
        token = null
        state.settleFolder(-available.y / range, gesture)
        return available
    }
}

/**
 * A pull on the full-screen folder anywhere its grid doesn't take it (above the name, beside or below the grid, or on
 * a grid that fits): down, the folder follows the finger back toward its card as [PullToClose]'s does, and settles on
 * release; up from fully open, nothing moves.
 */
private class RootPull(private val state: HomeState, private val heightPx: () -> Int) {
    private var token: Int? = null

    private val range: Float get() = heightPx().coerceAtLeast(1) * FOLDER_PULL_RANGE

    fun start() {
        token = if (state.folder != null) state.beginDrag() else null
    }

    fun drag(dy: Float) {
        val current = token ?: return
        if (state.folder == null || !state.isCurrent(current)) {
            token = null
            return
        }
        state.dragFolderBy(-dy / range, current)
    }

    fun stop(velocity: Float) {
        val current = token ?: return
        token = null
        if (state.folder != null) state.settleFolder(-velocity / range, current)
    }
}

/** How visible the name is at [progress]: it fades in over the last part of the open, as the apps land. */
private fun titleAlpha(progress: Float): Float = ((progress - TITLE_FADE_START) / (1f - TITLE_FADE_START)).coerceIn(0f, 1f)

/** How visible the labels are at [progress]: they come as their icons land. */
private fun labelAlpha(progress: Float): Float = ((progress - LABEL_FADE_START) / (1f - LABEL_FADE_START)).coerceIn(0f, 1f)

private const val TITLE_FADE_START = 0.3f
private const val LABEL_FADE_START = 0.55f

/** An app the card didn't draw is fully there by half the way. */
private const val APPEAR_SPEED = 2f

/** A title style without a line height: its line, as a share of its size. */
private const val TITLE_LINE = 1.25f
private const val PLACEHOLDER_ALPHA = 0.6f

/** Room between the icons across: columns of home's icon plus this (96 dp at the default 56, as the reference). */
private val ColumnGap = 40.dp

/** The least room between icons across, on a narrow screen. */
private val MinColumnGap = 16.dp

/** Room between one row's labels and the next row's icons (rows of 104 dp at the defaults, as the reference). */
private val RowGap = 28.dp
private val MinIcon = 32.dp

/** What a label leaves free of its column, so neighbouring labels never touch. */
private val LabelSideRoom = 8.dp
private val SideMargin = 16.dp
private val TitleGap = 12.dp
private val TitleVerticalPadding = 8.dp
private val TitleRise = 12.dp
private val TopMargin = 8.dp
private val BottomMargin = 24.dp
