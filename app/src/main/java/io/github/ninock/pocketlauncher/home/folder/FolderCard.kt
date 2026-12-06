package io.github.ninock.pocketlauncher.home.folder

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.drag.folderColumns
import io.github.ninock.pocketlauncher.core.drag.folderRows
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.home.CellPage
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeFolder
import io.github.ninock.pocketlauncher.home.HomeInsets
import io.github.ninock.pocketlauncher.home.drag.DragPageClearance
import io.github.ninock.pocketlauncher.home.HomeLabelStyle
import io.github.ninock.pocketlauncher.home.HomeModel
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.HomeTileView
import io.github.ninock.pocketlauncher.home.LocalLabelScale
import io.github.ninock.pocketlauncher.home.labelHeight
import io.github.ninock.pocketlauncher.home.OpenFolder
import kotlin.math.roundToInt

/** Test tag of the open folder card, and of its title. */
const val FOLDER_CARD_TAG = "folder_card"
const val FOLDER_TITLE_TAG = "folder_title"

/**
 * The open folder (spec §5.1), over home and in the same window, drawn while [HomeState.folderShown] is set and moved by
 * [HomeState.folderProgress]:
 * - **a small folder** opens as a card that grows out of its icon (its outline and size morph from the icon's rounded
 *   square into the card) and shrinks back into it on close. Inside: the title (tap to rename), and a grid of the
 *   folder's apps, which open on tap, reorder by drag, and drag out to home. A tap outside, Back and HOME close it;
 * - **a large folder** opens full screen over the wallpaper blurred (home fades out), its apps flying out of its card
 *   ([FolderScreen]); its labels follow the wallpaper ([wallpaperDarkText]) where it shows through, blurred.
 *
 * A folder that dissolves (one app left) closes by itself.
 */
@Composable
fun FolderLayer(controller: HomeController, model: HomeModel?, iconSize: Dp, showLabels: Boolean, wallpaperDarkText: Boolean = false) {
    val state = controller.state
    val current = state.folderShown ?: return
    val folder = model?.folders?.get(current.folderId)
    if (folder == null) {
        // Dissolved or removed while open.
        LaunchedEffect(current) { if (state.folder?.folderId == current.folderId) state.closeFolder() }
        return
    }
    val closing = state.folder != current
    val progress = remember(state) { { state.folderProgress } }
    key(current) {
        if (current.fullScreen) {
            // Its style on home: where its apps fly from.
            val style = remember(model, current.folderId) { model.tile(current.folderId)?.folderStyle }
            FolderScreen(controller, current, folder, style, progress, closing, iconSize, wallpaperDarkText)
        } else {
            FolderCard(controller, current, folder, progress, closing, iconSize, showLabels)
        }
    }
}

@Composable
private fun FolderCard(
    controller: HomeController,
    open: OpenFolder,
    folder: HomeFolder,
    progress: () -> Float,
    closing: Boolean,
    iconSize: Dp,
    showLabels: Boolean,
) {
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    val count = folder.members.size.coerceAtLeast(1)
    val columns = folderColumns(count)
    val rows = folderRows(count)
    var renaming by remember(open) { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            // A tap outside closes the folder (only that: it never reaches home underneath).
            .then(if (closing) Modifier else Modifier.pointerInput(open) { detectTapGestures { controller.state.closeFolder() } }),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
                .background(scheme.scrim.copy(alpha = SCRIM_ALPHA)),
        )
        // The card stays inside home's insets, and below the Remove and Uninstall pills, so a drag inside it never
        // reaches them by accident (only a finger on a pill drops there).
        val insets = HomeInsets
        val topMarginPx = with(density) { insets.getTop(this) + (DragPageClearance + CardMargin).toPx() }
        val bottomMarginPx = with(density) { insets.getBottom(this) + CardMargin.toPx() }
        // The keyboard (a rename) lifts the card by the part of it above the navigation bar: the bar itself is in
        // the bottom margin already, and counting it twice left a gap.
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.exclude(insets))) {
            val margin = CardMargin
            val usableHeight = with(density) { (constraints.maxHeight - topMarginPx - bottomMarginPx).coerceAtLeast(0f).toDp() }
            // Slots fit the screen's width: with large icons and four columns, the icons shrink to fit.
            val slotWidth = min(iconSize + SlotPadding * 2, (maxWidth - margin * 2 - CardPadding * 2) / columns)
            val icon = (slotWidth - SlotPadding * 2).coerceAtLeast(24.dp)
            val slotHeight = icon + SlotPadding * 2 + (if (showLabels) labelHeight(LocalLabelScale.current) else 0.dp)
            val cardWidth = slotWidth * columns + CardPadding * 2
            val gridHeight = slotHeight * rows
            val maxGrid = (min(maxHeight * MAX_HEIGHT_FRACTION, usableHeight) - TitleHeight - CardPadding * 2).coerceAtLeast(slotHeight)
            val shownGrid = min(gridHeight, maxGrid)
            val cardHeight = shownGrid + TitleHeight + CardPadding * 2
            val anchor = open.iconBounds
            val cardSize = with(density) { Size(cardWidth.toPx(), cardHeight.toPx()) }
            val bounds = with(density) {
                val m = margin.toPx()
                val x = (anchor.center.x - cardSize.width / 2f).coerceIn(m, (constraints.maxWidth - m - cardSize.width).coerceAtLeast(m))
                val y = (anchor.center.y - cardSize.height / 2f)
                    .coerceIn(topMarginPx, (constraints.maxHeight - bottomMarginPx - cardSize.height).coerceAtLeast(topMarginPx))
                Rect(Offset(x, y), cardSize)
            }
            val iconInCard = anchor.translate(-bounds.topLeft)
            val cornerPx = with(density) { CardCorner.toPx() }
            // The plate it grows from: a small folder's icon, or a large folder's card, both with the large shape's
            // corners (a fraction of a small icon, capped for a large card).
            val fromCornerPx = minOf(anchor.width * ICON_CORNER_FRACTION, with(density) { PlateCorner.toPx() })
            Box(
                Modifier
                    .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                    .size(cardWidth, cardHeight)
                    .testTag(FOLDER_CARD_TAG)
                    .onGloballyPositioned { controller.drag.trackFolderCard(it) }
                    .graphicsLayer {
                        val p = progress()
                        shape = GrowShape(iconInCard, fromCornerPx, cornerPx, p)
                        clip = true
                        shadowElevation = CardElevation.toPx() * p.coerceIn(0f, 1f)
                    }
                    .background(scheme.surfaceContainerHigh)
                    // Taps inside the card are the card's, never the scrim's.
                    .pointerInput(Unit) { detectTapGestures { if (renaming) renaming = false } },
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(CardPadding)
                        .graphicsLayer { alpha = contentAlpha(progress()) },
                ) {
                    FolderTitle(controller, folder, renaming, onRenaming = { renaming = it }, modifier = Modifier.fillMaxWidth())
                    FolderGrid(controller, folder, columns, rows, slotWidth, slotHeight, icon, showLabels, Modifier.fillMaxWidth().heightIn(max = shownGrid))
                }
            }
        }
    }
}

/**
 * The folder's name; a tap turns it into a text field, and Done (or a tap elsewhere in the folder) saves it. The card's
 * by default; the full-screen folder's (J1) passes its own [style] (large, light, starting at the grid's first column),
 * [placeholder] and [cursor] colours, [alignment], [textPadding] around the name (its tap target) and [height]. With
 * [holdsTaps], a tap on the name is never the folder's, even while home is locked and it can't rename: the full-screen
 * folder closes on a tap anywhere else.
 */
@Composable
internal fun FolderTitle(
    controller: HomeController,
    folder: HomeFolder,
    renaming: Boolean,
    onRenaming: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
    placeholder: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    cursor: Color = MaterialTheme.colorScheme.primary,
    alignment: Alignment = Alignment.Center,
    textPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    height: Dp? = TitleHeight,
    holdsTaps: Boolean = false,
) {
    val unnamed = stringResource(R.string.folder_unnamed)
    val canRename = controller.state.allows(HomeAction.FOLDER_RENAME)
    Box(if (height != null) modifier.height(height) else modifier, contentAlignment = alignment) {
        if (renaming) {
            val text = rememberTextFieldState(folder.title, TextRange(0, folder.title.length))
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            val saved = remember { booleanArrayOf(false) }
            val save = {
                if (!saved[0]) {
                    saved[0] = true
                    controller.rename(folder.id, text.text.toString(), null)
                }
                onRenaming(false)
            }
            // Leaving rename (a tap elsewhere in the card, closing the folder) keeps what was typed.
            DisposableEffect(Unit) { onDispose { if (!saved[0]) controller.rename(folder.id, text.text.toString(), null) } }
            BasicTextField(
                state = text,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = style,
                cursorBrush = SolidColor(cursor),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                onKeyboardAction = { save() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(FOLDER_TITLE_TAG),
                decorator = { inner ->
                    Box(contentAlignment = alignment) {
                        if (text.text.isEmpty()) Text(unnamed, style = style.copy(color = placeholder))
                        inner()
                    }
                },
            )
        } else {
            Text(
                folder.title.ifEmpty { unnamed },
                style = style,
                maxLines = 1,
                modifier = Modifier
                    .testTag(FOLDER_TITLE_TAG)
                    // J1: locked, the full-screen folder's name still keeps its taps (it never closes the folder).
                    .then(if (holdsTaps && !canRename) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)
                    // I4: no renaming while home is locked.
                    .clickable(
                        enabled = canRename,
                        onClickLabel = stringResource(R.string.menu_rename_folder),
                    ) { onRenaming(true) }
                    .padding(textPadding),
            )
        }
    }
}

/**
 * The folder's apps in rank order, [columns] across, as home tiles: tap opens, long press shows the app's menu, and a
 * drag reorders them (the others move aside as it hovers) or, once it leaves the folder, carries the app out to home.
 * Registered as the drag controller's folder grid ([DragController.registerFolderGrid]: measured as drawn, scrolled
 * position included). [modifier] sizes the viewport; [nestedScroll], when given, sees the scroll first (the full-screen
 * folder's pull to close), and [scroll] is the grid's own scroll state.
 */
@Composable
internal fun FolderGrid(
    controller: HomeController,
    folder: HomeFolder,
    columns: Int,
    rows: Int,
    slotWidth: Dp,
    slotHeight: Dp,
    iconSize: Dp,
    showLabels: Boolean,
    modifier: Modifier,
    scroll: ScrollState = rememberScrollState(),
    nestedScroll: NestedScrollConnection? = null,
) {
    val spots = rememberFolderGridSpots(controller, folder, columns, rows)
    val labelStyle = HomeLabelStyle.onSurface(MaterialTheme.colorScheme.onSurface)
    val tiles = remember(folder, columns) { folderTiles(folder, columns) }
    Box(
        modifier
            .onPlaced(spots::onViewport)
            .then(if (nestedScroll != null) Modifier.nestedScroll(nestedScroll) else Modifier)
            .verticalScroll(scroll),
        contentAlignment = Alignment.TopCenter,
    ) {
        CellPage(
            tiles = tiles,
            grid = Grid(columns, rows),
            effects = controller.drag,
            modifier = Modifier
                .size(slotWidth * columns, slotHeight * rows)
                .onPlaced(spots::onContent),
        ) { tile ->
            HomeTileView(tile, iconSize, showLabels, labelStyle, onClick = { _, _ -> })
        }
    }
}

/** [folder]'s apps as tiles of a grid [columns] across, each in the cell of its rank. */
internal fun folderTiles(folder: HomeFolder, columns: Int): List<HomeTile> =
    folder.members.map { it.copy(cell = Cell(it.rank % columns, it.rank / columns)) }

/**
 * An open folder's grid as the drag controller sees it ([DragController.registerFolderGrid]): its viewport (where it
 * takes drops) and its content (the slots, scrolled position included), registered once both are placed, again on
 * every new size (an app joined or left), and forgotten when the folder goes.
 */
@Stable
internal class FolderGridSpots(private val controller: HomeController, private val folderId: String) {
    private var viewport: LayoutCoordinates? = null
    private var content: LayoutCoordinates? = null
    var columns = 1
    var rows = 1

    fun onViewport(coordinates: LayoutCoordinates) {
        viewport = coordinates
        register()
    }

    fun onContent(coordinates: LayoutCoordinates) {
        content = coordinates
        register()
    }

    fun register() {
        val area = viewport
        val grid = content
        if (area != null && grid != null) controller.drag.registerFolderGrid(FOLDER_TARGET, folderId, columns, rows, area, grid)
    }

    fun unregister() = controller.drag.unregister(FOLDER_TARGET, viewport)
}

/** The [FolderGridSpots] of [folder]'s open grid, [columns] × [rows] now. */
@Composable
internal fun rememberFolderGridSpots(controller: HomeController, folder: HomeFolder, columns: Int, rows: Int): FolderGridSpots {
    val spots = remember(controller, folder.id) { FolderGridSpots(controller, folder.id) }
    spots.columns = columns
    spots.rows = rows
    // A new size (an app joined or left) re-registers the grid with its columns and rows.
    SideEffect { spots.register() }
    DisposableEffect(spots) { onDispose { spots.unregister() } }
    return spots
}

/** How visible an open folder's content is at [progress]: it fades in over the last two thirds of the grow. */
internal fun contentAlpha(progress: Float): Float = ((progress - CONTENT_FADE_START) / (1f - CONTENT_FADE_START)).coerceIn(0f, 1f)

/**
 * The card's outline while it grows: a rounded rectangle from the folder icon's ([from], with [fromCorner]) to the
 * whole card's ([corner]).
 */
internal class GrowShape(private val from: Rect, private val fromCorner: Float, private val corner: Float, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = progress.coerceIn(0f, 1f)
        val rect = Rect(
            lerp(from.left, 0f, p),
            lerp(from.top, 0f, p),
            lerp(from.right, size.width, p),
            lerp(from.bottom, size.height, p),
        )
        // The icon's plate is a large rounded square; the card ends with its own corner.
        val r = lerp(fromCorner, corner, p)
        return Outline.Rounded(RoundRect(rect, CornerRadius(r)))
    }
}

private const val FOLDER_TARGET = "folder"
private const val SCRIM_ALPHA = 0.32f
private const val MAX_HEIGHT_FRACTION = 0.6f
private const val CONTENT_FADE_START = 0.35f
private const val ICON_CORNER_FRACTION = 0.28f
internal val SlotPadding = 12.dp
private val CardPadding = 16.dp
internal val CardMargin = 16.dp
internal val CardCorner = 28.dp
internal val PlateCorner = 16.dp
private val TitleHeight = 56.dp
private val CardElevation = 8.dp
