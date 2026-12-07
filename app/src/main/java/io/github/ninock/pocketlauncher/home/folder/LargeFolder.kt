package io.github.ninock.pocketlauncher.home.folder

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.home.LARGE_FOLDER_ICON
import io.github.ninock.pocketlauncher.core.home.LARGE_FOLDER_PADDING
import io.github.ninock.pocketlauncher.core.home.OVERFLOW_GAP_DP
import io.github.ninock.pocketlauncher.core.home.OVERFLOW_PADDING
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.FolderSlot
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.MINI_GRID_COLUMNS
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.largeFolderSlots
import io.github.ninock.pocketlauncher.home.CellPage
import io.github.ninock.pocketlauncher.home.HomeLabelStyle
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.HomeTileView
import io.github.ninock.pocketlauncher.home.ItemIcon
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.home.TileEffects
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.notifications.notificationDot
import io.github.ninock.pocketlauncher.notifications.rememberNotificationDot
import io.github.ninock.pocketlauncher.ui.theme.Motion

/** Test tag of a large folder's card: this prefix plus the folder id. */
const val LARGE_FOLDER_TAG_PREFIX = "large_folder:"

/** Test tag of a large folder's overflow slot (the apps that didn't fit): this prefix plus the folder id. */
const val FOLDER_OVERFLOW_TAG_PREFIX = "folder_overflow:"

/**
 * A large folder's card (Large · 4 or Large · 9, the owner's reference): a rounded translucent plate holding a 2×2 or
 * 3×3 grid laid out by `:core`'s [largeFolderSlots]: the folder's first apps at near their normal size (3 or 8), and
 * in the last slot, always (K1), a mini 2×2 grid of the apps that didn't fit on a soft plate of its own (the overflow
 * slot), its unused cells faint placeholders; it opens the folder full screen. The folder's label is drawn under the
 * card by the tile.
 *
 * With [interactive] (the tile on home), each app is a home tile of its own: a tap launches it straight away, and a
 * long press shows its menu and can drag it out, as inside an open folder; a tap on the overflow slot runs [onOpen]
 * (the full-screen folder), never an app, and a long press there is the folder's own ([onLongPress], root pixels), as
 * anywhere else on the card. Without it (the drag picture), the same card is only drawn. Inner icons are at most
 * [iconCap], the icon size home uses, when given.
 */
@Composable
fun LargeFolderCard(
    folder: HomeTile,
    modifier: Modifier,
    labelStyle: HomeLabelStyle = HomeLabelStyle.onSurface(MaterialTheme.colorScheme.onSurface),
    iconCap: Dp? = null,
    interactive: Boolean = false,
    onOpen: () -> Unit = {},
    onLongPress: ((Offset) -> Unit)? = null,
) {
    val style = folder.folderStyle
    val columns = style.columns
    val members = folder.folderMembers
    val slots = remember(style, members.size) { largeFolderSlots(style, members.size) }
    val overflowId = OVERFLOW_ID_PREFIX + folder.id
    // The apps in their slots, and the overflow slot (the mini grid) in the last one, as tiles of a small cell page.
    val tiles = remember(folder, slots) {
        slots.mapIndexedNotNull { index, slot ->
            val cell = Cell(index % columns, index / columns)
            when (slot) {
                is FolderSlot.App -> members.getOrNull(slot.index)?.copy(cell = cell, span = Span.ONE)
                is FolderSlot.Overflow -> HomeTile(id = overflowId, kind = ItemKind.FOLDER, cell = cell, span = Span.ONE, label = folder.label)
                FolderSlot.Empty -> null
            }
        }
    }
    val overflow = slots.lastOrNull() as? FolderSlot.Overflow
    val controller = LocalHomeController.current?.takeIf { interactive }
    val effects = remember(controller, folder.id) { controller?.let { MemberEffects(it.drag, it.state, folder.id) } }
    // J1: while this folder is open full screen its apps are out there (they flew out of these slots, and fly back).
    val out: () -> Boolean = remember(controller, folder.id) { { controller?.state?.isOutFullScreen(folder.id) == true } }
    BoxWithConstraints(
        modifier
            .then(if (interactive) Modifier.testTag(LARGE_FOLDER_TAG_PREFIX + folder.id) else Modifier)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = PLATE_ALPHA)),
    ) {
        val side = min(maxWidth, maxHeight)
        val padding = side * LARGE_FOLDER_PADDING
        val slot = (side - padding * 2) / columns
        val fitted = slot * LARGE_FOLDER_ICON
        val icon = if (iconCap != null) min(fitted, iconCap) else fitted
        CellPage(tiles, Grid(columns, columns), Modifier.fillMaxSize().padding(padding), effects) { tile ->
            when {
                tile.id == overflowId && overflow != null -> OverflowSlot(folder, overflow, icon, interactive, onOpen, onLongPress, out)
                interactive -> HomeTileView(tile, icon, showLabel = false, labelStyle = labelStyle, onClick = { _, _ -> })
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ItemIcon(tile, Modifier.size(icon)) }
            }
        }
    }
}

/**
 * The last slot of every large folder (K1): the apps that didn't fit, as a 2×2 mini grid of tiny icons on a soft
 * translucent plate the size of an app icon, with no glyph; cells with no app left for them are faint rounded
 * placeholders (all four when every app has a slot of its own). It opens the folder full screen, never an app; it names
 * the folder, and how many apps it stands for when there are any, for screen readers.
 */
@Composable
private fun OverflowSlot(
    folder: HomeTile,
    slot: FolderSlot.Overflow,
    icon: Dp,
    interactive: Boolean,
    onOpen: () -> Unit,
    onLongPress: ((Offset) -> Unit)?,
    out: () -> Boolean,
) {
    val name = folder.label.ifEmpty { stringResource(R.string.folder_unnamed) }
    val description = if (slot.remaining > 0) {
        pluralStringResource(R.plurals.folder_expand_more, slot.remaining, name, slot.remaining)
    } else {
        stringResource(R.string.folder_expand, name)
    }
    val openLabel = stringResource(R.string.a11y_open)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) PRESSED_SCALE else 1f,
        animationSpec = Motion.press(),
        label = "overflowPress",
    )
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (interactive) {
                    Modifier
                        .testTag(FOLDER_OVERFLOW_TAG_PREFIX + folder.id)
                        .itemGestures(interaction, onTap = onOpen, onLongPress = onLongPress)
                        .semantics(mergeDescendants = true) {
                            contentDescription = description
                            role = Role.Button
                            onClick(label = openLabel) {
                                onOpen()
                                true
                            }
                        }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val apps = slot.apps.mapNotNull { folder.folderMembers.getOrNull(it) }
        // L1: the apps without a slot of their own (in the mini grid, or past it) dot the slot; a drag picture has no dots.
        val hidden = if (interactive) folder.folderMembers.drop(folder.folderStyle.directApps).mapNotNull { it.app } else emptyList()
        val dot = rememberNotificationDot(hidden)
        Box(
            Modifier
                .size(icon)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .notificationDot(dot)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = OVERFLOW_PLATE_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            // While the folder is open full screen its tiny apps are out there; the plate and its placeholders stay,
            // as part of the card.
            MiniGrid(apps, Modifier.fillMaxSize().padding(icon * OVERFLOW_PADDING), out)
        }
    }
}

/**
 * Tiny icons, 2×2 ([MINI_GRID_COLUMNS]), in reading order; a cell with no app is a faint rounded placeholder. The
 * icons are hidden while [out] (the folder is open full screen).
 */
@Composable
private fun MiniGrid(tiles: List<HomeTile>, modifier: Modifier, out: () -> Boolean) {
    val gap = OVERFLOW_GAP_DP.dp
    val placeholder = MaterialTheme.colorScheme.surfaceBright.copy(alpha = PLACEHOLDER_ALPHA)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in 0 until MINI_GRID_COLUMNS) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (column in 0 until MINI_GRID_COLUMNS) {
                    Box(Modifier.weight(1f).fillMaxSize()) {
                        val tile = tiles.getOrNull(row * MINI_GRID_COLUMNS + column)
                        if (tile != null) {
                            ItemIcon(tile, Modifier.fillMaxSize().graphicsLayer { alpha = if (out()) 0f else 1f })
                        } else {
                            Box(Modifier.fillMaxSize().clip(PlaceholderShape).background(placeholder))
                        }
                    }
                }
            }
        }
    }
}

/**
 * The drag controller's effects for the apps inside a large folder: the app being dragged out is hidden while its
 * picture follows the finger, and every app is while the folder is open full screen (J1: they flew out of the card,
 * and fly back into it as it closes). They never shift (that preview is for page and open-folder slots) nor grow (only
 * a page item or a folder takes a drop). Read while drawing.
 */
@Stable
private class MemberEffects(private val drag: TileEffects, private val state: HomeState, private val folderId: String) : TileEffects {
    override fun shiftOf(id: String, cell: Cell): Offset = Offset.Zero

    override fun isHidden(id: String): Boolean = drag.isHidden(id) || state.isOutFullScreen(folderId)

    override fun scaleOf(id: String): Float = 1f
}

private const val OVERFLOW_ID_PREFIX = "\u0000overflow:"
private const val PLATE_ALPHA = 0.7f

// K1: a soft translucent plate under the mini grid, and placeholders fainter still (the owner's reference).
private const val OVERFLOW_PLATE_ALPHA = 0.55f
private const val PLACEHOLDER_ALPHA = 0.45f
private val PlaceholderShape = RoundedCornerShape(percent = 30)
private const val PRESSED_SCALE = 0.88f

/** True while large folder [folderId] is open full screen, or closing (J1): its apps are drawn there, not in its card. */
internal fun HomeState.isOutFullScreen(folderId: String): Boolean = folderShown?.let { it.folderId == folderId && it.fullScreen } == true
