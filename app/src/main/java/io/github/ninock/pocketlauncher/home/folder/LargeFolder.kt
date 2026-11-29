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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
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

/** Test tag of a large folder's expand button: this prefix plus the folder id. */
const val FOLDER_EXPAND_TAG_PREFIX = "folder_expand:"

/**
 * A large folder's card (Large · 4 or Large · 9, the owner's reference): a rounded translucent plate holding a 2×2 or
 * 3×3 grid of the folder's apps at near their normal size, laid out by `:core`'s [largeFolderSlots]. The last slot is
 * always the expand button: a small 2×2 preview of the apps the grid can't show, or an expand glyph when it shows
 * them all. The folder's label is drawn under the card by the tile.
 *
 * With [interactive] (the tile on home), each app is a home tile of its own: a tap launches it straight away, and a
 * long press shows its menu and can drag it out, as inside an open folder; a tap on the expand button runs [onExpand],
 * which opens the folder card, and a long press there is the folder's own ([onLongPress], root pixels), as anywhere
 * else on the card. Without it (the drag picture), the same card is only drawn. Inner icons are at most [iconCap],
 * the icon size home uses, when given.
 */
@Composable
fun LargeFolderCard(
    folder: HomeTile,
    modifier: Modifier,
    labelStyle: HomeLabelStyle = HomeLabelStyle.onSurface(MaterialTheme.colorScheme.onSurface),
    iconCap: Dp? = null,
    interactive: Boolean = false,
    onExpand: () -> Unit = {},
    onLongPress: ((Offset) -> Unit)? = null,
) {
    val style = folder.folderStyle
    val columns = style.columns
    val members = folder.folderMembers
    val slots = remember(style, members.size) { largeFolderSlots(style, members.size) }
    val expandId = EXPAND_ID_PREFIX + folder.id
    // The apps in their slots, and the expand button in the last one, as tiles of a small cell page.
    val tiles = remember(folder, slots) {
        slots.mapIndexedNotNull { index, slot ->
            val cell = Cell(index % columns, index / columns)
            when (slot) {
                is FolderSlot.App -> members.getOrNull(slot.index)?.copy(cell = cell, span = Span.ONE)
                is FolderSlot.Expand -> HomeTile(id = expandId, kind = ItemKind.FOLDER, cell = cell, span = Span.ONE, label = folder.label)
                FolderSlot.Empty -> null
            }
        }
    }
    val expand = slots.lastOrNull() as? FolderSlot.Expand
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
                tile.id == expandId -> ExpandButton(folder, expand, icon, interactive, onExpand, onLongPress)
                interactive -> HomeTileView(tile, icon, showLabel = false, labelStyle = labelStyle, onClick = { _, _ -> })
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ItemIcon(tile, Modifier.size(icon)) }
            }
        }
    }
}

/**
 * The last slot: a 2×2 preview of the next apps on a plate (or the expand glyph when there are none), which opens the
 * folder. It names the folder and how many apps the grid doesn't show, for screen readers.
 */
@Composable
private fun ExpandButton(
    folder: HomeTile,
    slot: FolderSlot.Expand?,
    icon: Dp,
    interactive: Boolean,
    onExpand: () -> Unit,
    onLongPress: ((Offset) -> Unit)?,
) {
    val name = folder.label.ifEmpty { stringResource(R.string.folder_unnamed) }
    val remaining = slot?.remaining ?: 0
    val description = if (remaining > 0) {
        pluralStringResource(R.plurals.folder_expand_more, remaining, name, remaining)
    } else {
        stringResource(R.string.folder_expand, name)
    }
    val openLabel = stringResource(R.string.a11y_open)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) PRESSED_SCALE else 1f,
        animationSpec = Motion.press(),
        label = "expandPress",
    )
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (interactive) {
                    Modifier
                        .testTag(FOLDER_EXPAND_TAG_PREFIX + folder.id)
                        .itemGestures(interaction, onTap = onExpand, onLongPress = onLongPress)
                        .semantics(mergeDescendants = true) {
                            contentDescription = description
                            role = Role.Button
                            onClick(label = openLabel) {
                                onExpand()
                                true
                            }
                        }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val preview = slot?.preview.orEmpty().mapNotNull { folder.folderMembers.getOrNull(it) }
        Box(
            Modifier
                .size(icon)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = EXPAND_PLATE_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            if (preview.isEmpty()) {
                Icon(
                    painterResource(R.drawable.ic_resize),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(icon * GLYPH_FRACTION),
                )
            } else {
                MiniGrid(preview, Modifier.fillMaxSize().padding(icon * MINI_PADDING_FRACTION))
            }
        }
    }
}

/** Up to four icons, 2×2. */
@Composable
private fun MiniGrid(tiles: List<HomeTile>, modifier: Modifier) {
    val gap = 2.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in 0 until 2) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (column in 0 until 2) {
                    Box(Modifier.weight(1f).fillMaxSize()) {
                        tiles.getOrNull(row * 2 + column)?.let { ItemIcon(it, Modifier.fillMaxSize()) }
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

private const val EXPAND_ID_PREFIX = "\u0000expand:"
private const val PLATE_ALPHA = 0.7f
private const val EXPAND_PLATE_ALPHA = 0.9f
private const val PADDING_FRACTION = 0.05f
private const val ICON_FRACTION = 0.8f
private const val GLYPH_FRACTION = 0.45f
private const val MINI_PADDING_FRACTION = 0.14f
private const val PRESSED_SCALE = 0.88f
