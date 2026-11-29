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
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.FolderSlot
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.largeFolderSlots
import io.github.ninock.pocketlauncher.home.CellPage
import io.github.ninock.pocketlauncher.home.HomeLabelStyle
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.HomeTileView
import io.github.ninock.pocketlauncher.home.ItemIcon
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.home.TileEffects
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.ui.theme.Motion

/** Test tag of a large folder's card: this prefix plus the folder id. */
const val LARGE_FOLDER_TAG_PREFIX = "large_folder:"

/** Test tag of a large folder's overflow slot (the apps that didn't fit): this prefix plus the folder id. */
const val FOLDER_OVERFLOW_TAG_PREFIX = "folder_overflow:"

/**
 * A large folder's card (Large · 4 or Large · 9, the owner's reference): a rounded translucent plate holding a 2×2 or
 * 3×3 grid of the folder's apps at near their normal size, laid out by `:core`'s [largeFolderSlots]. When the folder
 * holds no more apps than the grid, every slot is an app; when it holds more, the last slot shows the apps that didn't
 * fit, as a mini grid of tiny icons on a plate of its own (the overflow slot), and opens the folder full screen. The
 * folder's label is drawn under the card by the tile.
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
    // The apps in their slots, and the overflow slot in the last one when there is one, as tiles of a small cell page.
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
    val drag = LocalHomeController.current?.drag?.takeIf { interactive }
    val effects = remember(drag) { drag?.let(::MemberEffects) }
    BoxWithConstraints(
        modifier
            .then(if (interactive) Modifier.testTag(LARGE_FOLDER_TAG_PREFIX + folder.id) else Modifier)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = PLATE_ALPHA)),
    ) {
        val side = min(maxWidth, maxHeight)
        val padding = side * PADDING_FRACTION
        val slot = (side - padding * 2) / columns
        val fitted = slot * ICON_FRACTION
        val icon = if (iconCap != null) min(fitted, iconCap) else fitted
        CellPage(tiles, Grid(columns, columns), Modifier.fillMaxSize().padding(padding), effects) { tile ->
            when {
                tile.id == overflowId && overflow != null -> OverflowSlot(folder, overflow, icon, interactive, onOpen, onLongPress)
                interactive -> HomeTileView(tile, icon, showLabel = false, labelStyle = labelStyle, onClick = { _, _ -> })
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ItemIcon(tile, Modifier.size(icon)) }
            }
        }
    }
}

/**
 * The last slot of a folder holding more apps than its grid: the apps that didn't fit, as a 2×2 or 3×3 mini grid of
 * tiny icons on a plate of a slightly different tone, so it reads as a group, with no glyph. It opens the folder full
 * screen; it names the folder and how many apps it stands for, for screen readers.
 */
@Composable
private fun OverflowSlot(
    folder: HomeTile,
    slot: FolderSlot.Overflow,
    icon: Dp,
    interactive: Boolean,
    onOpen: () -> Unit,
    onLongPress: ((Offset) -> Unit)?,
) {
    val name = folder.label.ifEmpty { stringResource(R.string.folder_unnamed) }
    val description = pluralStringResource(R.plurals.folder_expand_more, slot.remaining, name, slot.remaining)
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
        Box(
            Modifier
                .size(icon)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = OVERFLOW_PLATE_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            MiniGrid(apps, slot.columns, Modifier.fillMaxSize().padding(icon * MINI_PADDING_FRACTION))
        }
    }
}

/** Tiny icons, [columns] across and as many rows, in reading order; the rest of the grid stays empty. */
@Composable
private fun MiniGrid(tiles: List<HomeTile>, columns: Int, modifier: Modifier) {
    val gap = if (columns > 2) 1.dp else 2.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in 0 until columns) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (column in 0 until columns) {
                    Box(Modifier.weight(1f).fillMaxSize()) {
                        tiles.getOrNull(row * columns + column)?.let { ItemIcon(it, Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
}

/**
 * The drag controller's effects for the apps inside a large folder: the app being dragged out is hidden while its
 * picture follows the finger. They never shift (that preview is for page and open-folder slots) nor grow (only a page
 * item or a folder takes a drop).
 */
@Stable
private class MemberEffects(private val drag: TileEffects) : TileEffects {
    override fun shiftOf(id: String, cell: Cell): Offset = Offset.Zero

    override fun isHidden(id: String): Boolean = drag.isHidden(id)

    override fun scaleOf(id: String): Float = 1f
}

private const val OVERFLOW_ID_PREFIX = "\u0000overflow:"
private const val PLATE_ALPHA = 0.7f
private const val OVERFLOW_PLATE_ALPHA = 0.9f
private const val PADDING_FRACTION = 0.05f
private const val ICON_FRACTION = 0.8f
private const val MINI_PADDING_FRACTION = 0.12f
private const val PRESSED_SCALE = 0.88f
