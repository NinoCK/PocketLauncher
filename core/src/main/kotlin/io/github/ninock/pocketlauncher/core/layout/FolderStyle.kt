package io.github.ninock.pocketlauncher.core.layout

/**
 * How a folder is drawn on a home page:
 * - [SMALL]: one cell, an icon-sized 2×2 preview of its first apps; tapping it opens the folder's card;
 * - [LARGE_4] and [LARGE_9]: 2×2 cells, a card holding a [columns] × [columns] grid of its apps, which launch straight
 *   from it. When the folder holds more apps than that, the last slot shows the rest instead (see
 *   [largeFolderSlots]); tapping it, or the card around the apps, opens the folder full screen.
 *
 * A folder's span always matches its style ([span]); in the dock and inside other containers a folder is always SMALL.
 */
enum class FolderStyle(val columns: Int) {
    SMALL(2),
    LARGE_4(2),
    LARGE_9(3),
    ;

    val isLarge: Boolean get() = this != SMALL

    /** The cells a folder of this style takes on a page. */
    val span: Span get() = if (isLarge) LARGE_FOLDER_SPAN else Span.ONE

    /** Slots in a large folder's grid. */
    val slots: Int get() = columns * columns

    /** The most columns (and rows) the overflow slot's mini grid has: 2×2 in Large · 4, up to 3×3 in Large · 9. */
    val overflowColumns: Int get() = when (this) {
        SMALL -> 0
        LARGE_4 -> 2
        LARGE_9 -> 3
    }

    /** How many of its apps a large folder draws at most: its grid's direct apps and a full overflow slot. */
    val drawnApps: Int get() = if (isLarge) slots - 1 + overflowColumns * overflowColumns else 0
}

/** The span of a large folder. */
val LARGE_FOLDER_SPAN = Span(2, 2)

/**
 * Folder [folderId] made [style]: its style and its span change together. What the folder menu's size choice (Small /
 * Large · 4 / Large · 9) writes.
 * - Between the two large styles, and down to small, it stays where it stands (shrinking keeps its top-left cell).
 * - Growing to 2×2 on its page: the first free 2×2 square that keeps the folder's own cell (growing right and down
 *   first, then left, then up); when none is free, it grows from its own cell with the same push and fit logic as a
 *   drop ([moveTo]): what is in the way is pushed aside, or moves to its nearest free cell, or, failing both, the
 *   folder takes the nearest free 2×2 spot on its page.
 * - In the dock a folder can only be small.
 *
 * The folder's members are never touched. The layout itself when nothing changes. Null, with nothing changed, when
 * [folderId] isn't a folder, it is inside another container, a large style is asked for in the dock, or its page has
 * no room for a 2×2 item at all.
 */
fun resizeFolder(layout: Layout, folderId: String, style: FolderStyle, grid: Grid): Layout? {
    val folder = layout.item(folderId)?.takeIf { it.kind == ItemKind.FOLDER } ?: return null
    val span = style.span
    if (folder.folderStyle == style && folder.span == span) return layout
    val restyled = folder.copy(folderStyle = style, span = span)
    val pageId = when (val container = folder.container) {
        is Container.Page -> container.pageId
        Container.Dock -> return if (style.isLarge) null else replaced(layout, restyled)
        is Container.Folder -> return null
    }
    if (span.w > grid.columns || span.h > grid.rows) return null
    // Not growing: it keeps its top-left cell.
    if (span.w <= folder.span.w && span.h <= folder.span.h) return replaced(layout, restyled)
    val free = Occupancy.of(layout, pageId, grid, ignoring = setOf(folderId))
    growthCells(folder.cell, span, grid).firstOrNull { free.isFree(it, span) }?.let { return replaced(layout, restyled.copy(cell = it)) }
    return moveTo(layout, restyled, pageId, folder.cell, grid)
}

/**
 * The top-left cells of the squares of [span] that cover [cell] and lie inside [grid], in order of preference: growing
 * right and down first, then left (and down), then up.
 */
private fun growthCells(cell: Cell, span: Span, grid: Grid): List<Cell> = buildList {
    for (dy in 0 until span.h) {
        for (dx in 0 until span.w) {
            val at = Cell(cell.x - dx, cell.y - dy)
            if (CellRect.of(at, span).within(grid)) add(at)
        }
    }
}

private fun replaced(layout: Layout, item: LayoutItem): Layout =
    layout.copy(items = layout.items.map { if (it.id == item.id) item else it })

/** What one slot of a large folder's grid shows. */
sealed interface FolderSlot {
    /** The folder's member at [index] (in rank order): it launches straight from the folder. */
    data class App(val index: Int) : FolderSlot

    /** Nothing: the folder holds fewer apps than its grid shows. */
    data object Empty : FolderSlot

    /**
     * The last slot of a folder holding more apps than its grid: the apps that didn't fit, as a mini grid of tiny
     * icons, [columns] across and as many rows. [apps] are their member indexes in rank order, as many as the mini grid
     * holds; [remaining] is how many apps the slot stands for (all of them, drawn or not). It never launches an app: a
     * tap opens the folder full screen.
     */
    data class Overflow(val apps: List<Int>, val remaining: Int, val columns: Int) : FolderSlot
}

/**
 * The slots of a large folder of [style] holding [members] apps, in reading order:
 * - **all fit** (no more apps than slots, 4 or 9): every app in a slot of its own, then empty slots; no overflow slot;
 * - **more**: the first `slots - 1` apps, and an [FolderSlot.Overflow] last for the rest, a mini grid of 2×2 in
 *   *Large · 4*, and in *Large · 9* 2×2 for up to four apps, else 3×3 (see [overflowColumns]).
 *
 * Empty for [FolderStyle.SMALL], which draws a preview instead.
 */
fun largeFolderSlots(style: FolderStyle, members: Int): List<FolderSlot> {
    if (!style.isLarge) return emptyList()
    val count = members.coerceAtLeast(0)
    if (count <= style.slots) return List(style.slots) { if (it < count) FolderSlot.App(it) else FolderSlot.Empty }
    val direct = style.slots - 1
    val remaining = count - direct
    val columns = overflowColumns(style, remaining)
    val drawn = minOf(remaining, columns * columns)
    return List(direct) { FolderSlot.App(it) } + FolderSlot.Overflow(List(drawn) { direct + it }, remaining, columns)
}

/**
 * The columns of the overflow slot's mini grid for [remaining] apps: as few as hold them, 2 or 3, never more than
 * [style] allows ([FolderStyle.overflowColumns]).
 */
fun overflowColumns(style: FolderStyle, remaining: Int): Int =
    if (remaining > 4) style.overflowColumns else minOf(2, style.overflowColumns)
