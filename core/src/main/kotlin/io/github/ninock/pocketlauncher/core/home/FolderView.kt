package io.github.ninock.pocketlauncher.core.home

import io.github.ninock.pocketlauncher.core.drag.Box
import io.github.ninock.pocketlauncher.core.layout.FolderSlot
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.largeFolderSlots

/**
 * Whether a folder of [style] opens full screen: a large folder (Large · 4 or Large · 9) opens over the whole screen,
 * its apps flying out of its card; a small one keeps its pop-up card, growing out of its icon.
 */
fun opensFullScreen(style: FolderStyle): Boolean = style.isLarge

/**
 * How much of the screen's height a pull down on the full-screen folder takes to bring it all the way back into its
 * card: the folder follows the finger, a pull of this fraction of the height at full speed.
 */
const val FOLDER_PULL_RANGE = 0.6f

/** How far a pull must take the folder back (its progress below 1 minus this) for letting go to close it. */
const val FOLDER_PULL_CLOSE = 0.25f

/** How fast a fling (progress per second) decides on its own, whatever the distance. */
const val FOLDER_PULL_FLING = 1f

/**
 * After a pull on the full-screen folder lets go at [progress] (1 = open) with [velocity] (progress per second, opening
 * positive): true when the folder closes. A fling down closes it and a fling up keeps it; otherwise it closes once
 * pulled past [FOLDER_PULL_CLOSE].
 */
fun folderPullCloses(progress: Float, velocity: Float): Boolean = when {
    velocity < -FOLDER_PULL_FLING -> true
    velocity > FOLDER_PULL_FLING -> false
    else -> progress < 1f - FOLDER_PULL_CLOSE
}

// The full-screen folder (the owner's reference, batch J): the folder's name in large light type, and under it its
// apps three across, low on the screen, within the thumb's reach, over home blurred.

/** The full-screen folder's columns, whatever the drawer's or home's. */
const val FOLDER_SCREEN_COLUMNS = 3

/**
 * Where the full-screen folder's grid starts when it fits, as a share of the window's height (the reference: the first
 * row's cells at about 40 %, its icons at about 42 %, the name above them at about a third).
 */
const val FOLDER_GRID_TOP = 0.40f

/**
 * Where the full-screen folder puts its name and its grid, in window pixels (y down).
 * - [gridLeft]: the grid's left edge; it is [FOLDER_SCREEN_COLUMNS] columns wide and centred.
 * - [titleTop]: the name's top; the name ends a gap above [gridTop].
 * - [gridTop] and [viewportHeight]: the part of the grid that shows; [contentHeight] is all of its rows, which scroll
 *   inside the viewport when they are taller ([scrolls]).
 */
data class FolderScreenLayout(
    val gridLeft: Float,
    val titleTop: Float,
    val gridTop: Float,
    val viewportHeight: Float,
    val contentHeight: Float,
) {
    val gridBottom: Float get() = gridTop + viewportHeight
    val scrolls: Boolean get() = contentHeight > viewportHeight + 0.5f
    val maxScroll: Float get() = (contentHeight - viewportHeight).coerceAtLeast(0f)
}

/**
 * Lays out the full-screen folder in a [width] × [height] window: [rows] rows of [rowHeight], [FOLDER_SCREEN_COLUMNS]
 * columns of [columnWidth] centred, under a name [titleHeight] tall and [titleGap] above the grid.
 * - **Few rows**: the grid starts at [FOLDER_GRID_TOP] of the height, low on the screen, and the name sits above it.
 * - **More than fit above [bottom]** (the lowest the grid may reach: above the navigation bar): the grid's bottom stays
 *   on [bottom] and it grows upward, the name going up with it, so the thumb's zone keeps the most apps.
 * - **More than fit even then**: the name stops at [top] (under the status bar, clear of a drag's Remove and Uninstall
 *   pills), and the grid takes everything from under it to [bottom], and scrolls.
 *
 * At least one row shows, even on a window too short for it.
 */
fun folderScreenLayout(
    width: Float,
    height: Float,
    top: Float,
    bottom: Float,
    rows: Int,
    columnWidth: Float,
    rowHeight: Float,
    titleHeight: Float,
    titleGap: Float,
): FolderScreenLayout {
    val content = rows.coerceAtLeast(1) * rowHeight
    val head = titleHeight + titleGap
    val gridTop = minOf(height * FOLDER_GRID_TOP, bottom - content).coerceAtLeast(top + head)
    val viewport = minOf(content, bottom - gridTop).coerceAtLeast(minOf(content, rowHeight))
    val gridLeft = ((width - FOLDER_SCREEN_COLUMNS * columnWidth) / 2f).coerceAtLeast(0f)
    return FolderScreenLayout(gridLeft, gridTop - head, gridTop, viewport, content)
}

// A large folder's card, as `LargeFolderCard` draws it: these numbers are its layout's, shared so the full-screen
// folder's apps fly out of exactly where the card shows them.

/** A large folder card's padding around its grid, as a share of its side. */
const val LARGE_FOLDER_PADDING = 0.05f

/** An app's icon in a large folder card's slot, as a share of the slot. */
const val LARGE_FOLDER_ICON = 0.8f

/** The inset of the overflow slot's mini grid in its plate, as a share of the plate. */
const val OVERFLOW_PADDING = 0.12f

/** The gap between the overflow slot's tiny icons, in dp: 1 in a 3×3 mini grid, 2 in a 2×2. */
fun overflowGapDp(columns: Int): Float = if (columns > 2) 1f else 2f

/**
 * Where a large folder's card at [card] (window pixels) draws its member [index] (rank order, of [count]) as the card
 * lays it out (`:core`'s [largeFolderSlots]): a slot's icon, centred in its cell, [LARGE_FOLDER_ICON] of the slot and
 * at most [iconCap] pixels; or, for an app in the overflow slot, its tiny icon in the mini grid ([dp] pixels per dp for
 * the gaps). An app the card doesn't draw at all (past the mini grid) gets an empty box at the overflow slot's centre:
 * it grows out of there. What the full-screen folder's apps fly from as it opens, and back to as it closes.
 */
fun largeFolderIconBox(card: Box, style: FolderStyle, count: Int, index: Int, iconCap: Float, dp: Float): Box {
    val columns = style.columns.coerceAtLeast(1)
    val side = minOf(card.width, card.height)
    val padding = side * LARGE_FOLDER_PADDING
    val cellWidth = (card.width - 2f * padding) / columns
    val cellHeight = (card.height - 2f * padding) / columns
    val icon = minOf((side - 2f * padding) / columns * LARGE_FOLDER_ICON, iconCap)

    fun slotIcon(slot: Int): Box {
        val x = card.left + padding + (slot % columns + 0.5f) * cellWidth
        val y = card.top + padding + (slot / columns + 0.5f) * cellHeight
        return Box(x - icon / 2f, y - icon / 2f, x + icon / 2f, y + icon / 2f)
    }

    largeFolderSlots(style, count).forEachIndexed { slot, shown ->
        when (shown) {
            is FolderSlot.App -> if (shown.index == index) return slotIcon(slot)
            is FolderSlot.Overflow -> {
                val plate = slotIcon(slot)
                val at = shown.apps.indexOf(index)
                if (at < 0) return point(plate)
                val mini = shown.columns.coerceAtLeast(1)
                val inset = icon * OVERFLOW_PADDING
                val gap = overflowGapDp(mini) * dp
                val tiny = (icon - 2f * inset - gap * (mini - 1)) / mini
                val left = plate.left + inset + (at % mini) * (tiny + gap)
                val top = plate.top + inset + (at / mini) * (tiny + gap)
                return Box(left, top, left + tiny, top + tiny)
            }
            FolderSlot.Empty -> Unit
        }
    }
    return point(card)
}

/** An empty box at [box]'s centre. */
private fun point(box: Box): Box {
    val c = box.center
    return Box(c.x, c.y, c.x, c.y)
}
