package io.github.ninock.pocketlauncher.core.drag

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Span
import kotlin.math.floor

/** A point in the home window's root coordinates, in pixels. */
data class Point(val x: Float, val y: Float)

/** A rectangle in root pixels; [right] and [bottom] are exclusive. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val center: Point get() = Point((left + right) / 2f, (top + bottom) / 2f)

    operator fun contains(p: Point): Boolean = p.x >= left && p.x < right && p.y >= top && p.y < bottom
}

/**
 * Somewhere a dragged item can be dropped. The home screen registers one [TargetArea] per target it currently shows
 * (with its bounds in root pixels, edit-mode zoom included), and the drag controller hit-tests them with [hitTest].
 */
sealed interface DropTarget {
    /** The *Remove* target at the top of the screen. */
    data object Remove : DropTarget

    /** The *Uninstall* target at the top of the screen, shown only for apps that can be uninstalled. */
    data object Uninstall : DropTarget

    /**
     * The grid of the open folder [folderId]: [columns] slots across, each [slotWidth] × [slotHeight], the first one's
     * top left at ([originX], [originY]) (above the area's top when the grid is scrolled).
     */
    data class FolderGrid(
        val folderId: String,
        val columns: Int,
        val slotWidth: Float,
        val slotHeight: Float,
        val originX: Float,
        val originY: Float,
    ) : DropTarget

    /** The dock: one row of [slots]. */
    data class Dock(val slots: Int) : DropTarget

    /** Home page [pageId], laid out on [grid]. The area is the grid itself, inside the page padding. */
    data class Page(val pageId: String, val grid: Grid) : DropTarget

    /** The empty page after the last one, shown while dragging (and as the add-page slot in edit mode). */
    data class NewPage(val grid: Grid) : DropTarget
}

/** A [target] and where it is on screen. */
data class TargetArea(val target: DropTarget, val bounds: Box)

/**
 * The target a drop at this moment would use, or null. Remove and Uninstall are tested with the [finger] (the targets
 * sit at the top edge, where the picture's centre may never reach), and take everything above their bottom edge too,
 * up to the screen's top; the rest are tested with the dragged picture's [centre], so an icon lands where its picture
 * is, not where it was grabbed. Priority when areas overlap: the top targets, the open folder, the dock, then pages.
 */
fun hitTest(areas: List<TargetArea>, finger: Point, centre: Point): TargetArea? {
    areas.firstOrNull { area ->
        (area.target == DropTarget.Remove || area.target == DropTarget.Uninstall) &&
            finger.x >= area.bounds.left && finger.x < area.bounds.right && finger.y < area.bounds.bottom
    }?.let { return it }
    areas.firstOrNull { it.target is DropTarget.FolderGrid && centre in it.bounds }?.let { return it }
    areas.firstOrNull { it.target is DropTarget.Dock && centre in it.bounds }?.let { return it }
    return areas.firstOrNull { (it.target is DropTarget.Page || it.target is DropTarget.NewPage) && centre in it.bounds }
}

/** The cell of [grid], laid over [bounds], that contains [p] (clamped to the grid). */
fun cellAt(bounds: Box, grid: Grid, p: Point): Cell = Cell(
    column(p.x - bounds.left, bounds.width / grid.columns, grid.columns),
    column(p.y - bounds.top, bounds.height / grid.rows, grid.rows),
)

/**
 * The top-left cell for an item of [span] whose centre is at [p]: the span's centre lands on the cell edge or centre
 * nearest [p], kept inside [grid]. For a 1×1 item this is [cellAt].
 */
fun cellForSpan(bounds: Box, grid: Grid, span: Span, p: Point): Cell {
    val cellW = bounds.width / grid.columns
    val cellH = bounds.height / grid.rows
    if (cellW <= 0f || cellH <= 0f) return Cell.ORIGIN
    val x = Math.round((p.x - bounds.left) / cellW - span.w / 2f)
    val y = Math.round((p.y - bounds.top) / cellH - span.h / 2f)
    return Cell(x.coerceIn(0, (grid.columns - span.w).coerceAtLeast(0)), y.coerceIn(0, (grid.rows - span.h).coerceAtLeast(0)))
}

/** The bounds of [cell] (one cell) of [grid] laid over [bounds]. */
fun cellBox(bounds: Box, grid: Grid, cell: Cell, span: Span = Span.ONE): Box {
    val cellW = bounds.width / grid.columns
    val cellH = bounds.height / grid.rows
    return Box(
        bounds.left + cell.x * cellW,
        bounds.top + cell.y * cellH,
        bounds.left + (cell.x + span.w) * cellW,
        bounds.top + (cell.y + span.h) * cellH,
    )
}

/**
 * True when [p] is within [radius] cells (a fraction of the cell's width and height) of the centre of [cell]: close
 * enough to an icon that a drop means "make a folder" rather than "push it aside".
 */
fun nearCentre(bounds: Box, grid: Grid, cell: Cell, p: Point, radius: Float): Boolean {
    val box = cellBox(bounds, grid, cell)
    if (box.width <= 0f || box.height <= 0f) return false
    val dx = (p.x - box.center.x) / box.width
    val dy = (p.y - box.center.y) / box.height
    return dx * dx + dy * dy <= radius * radius
}

/** Which way a point near a side edge flips the page: -1 (previous) within [edge] of the left, 1 of the right, else 0. */
fun edgeSide(x: Float, width: Float, edge: Float): Int = when {
    width <= 0f -> 0
    x < edge -> -1
    x >= width - edge -> 1
    else -> 0
}

private fun column(offset: Float, size: Float, count: Int): Int =
    if (size <= 0f) 0 else floor(offset / size).toInt().coerceIn(0, count - 1)
