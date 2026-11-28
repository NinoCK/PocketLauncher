package io.github.ninock.pocketlauncher.core.layout

/**
 * How a folder is drawn on a home page:
 * - [SMALL]: one cell, an icon-sized 2×2 preview of its first apps; tapping it opens the folder;
 * - [LARGE_4] and [LARGE_9]: 2×2 cells, a card holding a [columns] × [columns] grid of its apps, which launch straight
 *   from it. The grid's last slot is always the folder's expand button (see [largeFolderSlots]).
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

    /** Slots in a large folder's grid, the expand button included. */
    val slots: Int get() = columns * columns
}

/** The span of a large folder. */
val LARGE_FOLDER_SPAN = Span(2, 2)

/** How many of the remaining apps a large folder's expand button previews. */
const val EXPAND_PREVIEW = 4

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
     * The expand button, always the last slot: it opens the folder. [preview] holds the member indexes it previews
     * (up to [EXPAND_PREVIEW] of the apps the grid can't show); empty when every app is shown, and the button then
     * draws an expand glyph. [remaining] is how many apps the grid doesn't show.
     */
    data class Expand(val preview: List<Int>, val remaining: Int) : FolderSlot
}

/**
 * The slots of a large folder of [style] holding [members] apps, in reading order: the first `slots - 1` apps, empty
 * slots when there are fewer, and the expand button last. So *Large · 4* shows 3 apps and the button, *Large · 9* 8
 * apps and the button. Empty for [FolderStyle.SMALL], which draws a preview instead.
 */
fun largeFolderSlots(style: FolderStyle, members: Int): List<FolderSlot> {
    if (!style.isLarge) return emptyList()
    val direct = style.slots - 1
    val shown = members.coerceIn(0, direct)
    val remaining = (members - shown).coerceAtLeast(0)
    return buildList {
        repeat(shown) { add(FolderSlot.App(it)) }
        repeat(direct - shown) { add(FolderSlot.Empty) }
        add(FolderSlot.Expand(List(minOf(remaining, EXPAND_PREVIEW)) { shown + it }, remaining))
    }
}
