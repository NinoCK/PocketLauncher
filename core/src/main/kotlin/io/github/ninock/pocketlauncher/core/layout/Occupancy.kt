package io.github.ninock.pocketlauncher.core.layout

/** A rectangle of cells; [right] and [bottom] are exclusive. */
internal data class CellRect(val x: Int, val y: Int, val w: Int, val h: Int) {
    val right: Int get() = x + w
    val bottom: Int get() = y + h

    fun overlaps(o: CellRect): Boolean = x < o.right && o.x < right && y < o.bottom && o.y < bottom

    fun within(grid: Grid): Boolean = x >= 0 && y >= 0 && right <= grid.columns && bottom <= grid.rows

    val cell: Cell get() = Cell(x, y)

    companion object {
        fun of(cell: Cell, span: Span) = CellRect(cell.x, cell.y, span.w, span.h)
    }
}

internal fun LayoutItem.rect(): CellRect = CellRect.of(cell, span)

/**
 * Which cells of one page are taken, and by whom. Items mark every cell of their span, so widgets block all the cells
 * they cover. Cells outside the grid are ignored: an item that pokes out of a smaller grid only blocks what it covers.
 */
class Occupancy(val grid: Grid) {
    private val owners = arrayOfNulls<String>(grid.columns * grid.rows)

    /** The id of the item covering [cell], or null when it is free or outside the grid. */
    fun ownerAt(cell: Cell): String? =
        if (cell.x in 0 until grid.columns && cell.y in 0 until grid.rows) owners[cell.y * grid.columns + cell.x] else null

    /** True when [span] at [cell] lies inside the grid and covers only free cells. */
    fun isFree(cell: Cell, span: Span = Span.ONE): Boolean {
        if (!CellRect.of(cell, span).within(grid)) return false
        for (y in cell.y until cell.y + span.h) {
            for (x in cell.x until cell.x + span.w) {
                if (owners[y * grid.columns + x] != null) return false
            }
        }
        return true
    }

    /** Marks the cells of [span] at [cell] that lie inside the grid as owned by [id]. */
    fun mark(id: String, cell: Cell, span: Span) {
        for (y in cell.y until cell.y + span.h) {
            for (x in cell.x until cell.x + span.w) {
                if (x in 0 until grid.columns && y in 0 until grid.rows) owners[y * grid.columns + x] = id
            }
        }
    }

    val freeCells: Int get() = owners.count { it == null }

    companion object {
        /** The occupancy of page [pageId], leaving out the items in [ignoring]. */
        fun of(layout: Layout, pageId: String, grid: Grid, ignoring: Set<String> = emptySet()): Occupancy =
            Occupancy(grid).apply {
                for (item in layout.itemsOnPage(pageId)) {
                    if (item.id !in ignoring) mark(item.id, item.cell, item.span)
                }
            }
    }
}

/** The first cell, in reading order (row by row, left to right), where [span] fits; null when none. */
fun firstFreeCell(occupancy: Occupancy, span: Span = Span.ONE): Cell? {
    val grid = occupancy.grid
    for (y in 0..grid.rows - span.h) {
        for (x in 0..grid.columns - span.w) {
            val cell = Cell(x, y)
            if (occupancy.isFree(cell, span)) return cell
        }
    }
    return null
}

/**
 * The free top-left cell for [span] closest to [target] (straight-line distance between top-left corners; ties go to
 * the earlier cell in reading order). Null when [span] fits nowhere.
 */
fun nearestFreeCell(occupancy: Occupancy, target: Cell, span: Span = Span.ONE): Cell? {
    val grid = occupancy.grid
    var best: Cell? = null
    var bestDistance = Long.MAX_VALUE
    for (y in 0..grid.rows - span.h) {
        for (x in 0..grid.columns - span.w) {
            val cell = Cell(x, y)
            val dx = (x - target.x).toLong()
            val dy = (y - target.y).toLong()
            val distance = dx * dx + dy * dy
            if (distance < bestDistance && occupancy.isFree(cell, span)) {
                best = cell
                bestDistance = distance
            }
        }
    }
    return best
}
