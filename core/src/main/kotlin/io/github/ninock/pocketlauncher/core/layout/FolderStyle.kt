package io.github.ninock.pocketlauncher.core.layout

/**
 * How a folder is drawn on a home page:
 * - [SMALL]: one cell, an icon-sized 2×2 preview of its first apps; tapping it opens the folder's card;
 * - [LARGE_4] and [LARGE_9]: 2×2 cells, a card holding a [columns] × [columns] grid: its first apps, which launch
 *   straight from it, and in the last slot, always, a mini 2×2 grid of the apps that didn't fit (see
 *   [largeFolderSlots]); tapping that slot, or the card around the apps, opens the folder full screen.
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

    /** Apps a large folder shows in slots of their own: every slot but the last, which is always the mini grid. */
    val directApps: Int get() = if (isLarge) slots - 1 else 0

    /** How many of its apps a large folder draws at most: its direct apps and a full mini grid. */
    val drawnApps: Int get() = if (isLarge) directApps + MINI_GRID_COLUMNS * MINI_GRID_COLUMNS else 0
}

/** The span of a large folder. */
val LARGE_FOLDER_SPAN = Span(2, 2)

/** The columns (and rows) of a large folder's mini grid, its last slot: 2×2 in both large sizes. */
const val MINI_GRID_COLUMNS = 2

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
        is Container.Folder, is Container.Stack -> return null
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

    /** Nothing: the folder holds fewer apps than its direct slots. */
    data object Empty : FolderSlot

    /**
     * The last slot of every large folder (K1, the owner's reference): a mini 2×2 grid ([MINI_GRID_COLUMNS]) of the
     * apps that didn't fit in the other slots. [apps] are their member indexes in rank order, as many as the mini grid
     * holds (0 to 4; its unused cells are drawn as faint placeholders); [remaining] is how many apps the slot stands
     * for (all of them, drawn or not, 0 when every app has a slot of its own). It never launches an app: a tap opens
     * the folder full screen.
     */
    data class Overflow(val apps: List<Int>, val remaining: Int) : FolderSlot
}

/**
 * The slots of a large folder of [style] holding [members] apps, in reading order: its first `slots - 1` apps in slots
 * of their own ([FolderStyle.directApps]: 3 in *Large · 4*, 8 in *Large · 9*), empty slots when it holds fewer, and
 * last, always, the [FolderSlot.Overflow] mini grid of the rest (none left: four placeholders). The last slot is never
 * an app, even when every app would fit in the grid.
 *
 * Empty for [FolderStyle.SMALL], which draws a preview instead.
 */
fun largeFolderSlots(style: FolderStyle, members: Int): List<FolderSlot> {
    if (!style.isLarge) return emptyList()
    val count = members.coerceAtLeast(0)
    val direct = style.directApps
    val remaining = (count - direct).coerceAtLeast(0)
    val drawn = minOf(remaining, MINI_GRID_COLUMNS * MINI_GRID_COLUMNS)
    return List(direct) { if (it < count) FolderSlot.App(it) else FolderSlot.Empty } +
        FolderSlot.Overflow(List(drawn) { direct + it }, remaining)
}
