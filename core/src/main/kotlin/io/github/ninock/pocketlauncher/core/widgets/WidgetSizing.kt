package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Span
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** One home cell's size, in dp. */
data class CellSize(val widthDp: Float, val heightDp: Float)

/**
 * The size of one cell of [grid] laid over a grid area [areaWidthDp] × [areaHeightDp] (home's measured grid area,
 * which is the full window width; the pages leave [sidePaddingDp] on each side and the area's height is the grid's).
 */
fun cellSizeOf(areaWidthDp: Float, areaHeightDp: Float, sidePaddingDp: Float, grid: Grid): CellSize = CellSize(
    widthDp = ((areaWidthDp - 2f * sidePaddingDp) / grid.columns).coerceAtLeast(1f),
    heightDp = (areaHeightDp / grid.rows).coerceAtLeast(1f),
)

/**
 * What a widget provider declares about its size, in dp (the provider info gives pixels; the caller converts with the
 * display density). A minimum resize size of 0 means "not declared": the minimum size is used.
 *
 * @property maxResizeWidthDp the largest it may be resized to (API 31+); 0 means no limit.
 * @property targetColumns the default width in cells it asks for (API 31+ `targetCellWidth`); 0 when not declared.
 */
data class WidgetSizeSpec(
    val minWidthDp: Float,
    val minHeightDp: Float,
    val minResizeWidthDp: Float = 0f,
    val minResizeHeightDp: Float = 0f,
    val maxResizeWidthDp: Float = 0f,
    val maxResizeHeightDp: Float = 0f,
    val targetColumns: Int = 0,
    val targetRows: Int = 0,
    val resizeHorizontally: Boolean = false,
    val resizeVertically: Boolean = false,
)

/**
 * The spans a widget takes on a grid: [span] when it is added, and the smallest ([minSpan]) and largest ([maxSpan])
 * it may be resized to. `minSpan ≤ span ≤ maxSpan` on both sides, and all fit the grid.
 */
data class WidgetSpans(val span: Span, val minSpan: Span, val maxSpan: Span) {
    val resizable: Boolean get() = minSpan != maxSpan
}

/**
 * How many cells of [cellDp] a size of [sizeDp] needs: at least 1, rounding up, but a size within a twentieth of a
 * cell of a whole number of cells takes that number (so 2 cells' worth plus a rounding error stays 2).
 */
fun cellsFor(sizeDp: Float, cellDp: Float): Int {
    if (cellDp <= 0f || sizeDp <= 0f) return 1
    return max(1, ceil(sizeDp / cellDp - CELL_TOLERANCE).toInt())
}

/** How many whole cells of [cellDp] fit in [sizeDp] (a limit, so rounding down, with the same tolerance); at least 1. */
fun cellsWithin(sizeDp: Float, cellDp: Float): Int {
    if (cellDp <= 0f || sizeDp <= 0f) return 1
    return max(1, floor(sizeDp / cellDp + CELL_TOLERANCE).toInt())
}

/**
 * The spans of a widget declaring [spec] on [grid], whose cells are [cell]:
 * - the default span is the provider's target cells (API 31+) when declared, else its minimum size in cells;
 * - the minimum span is its minimum resize size in cells (never above the default) along the axes it can be resized
 *   on, else the default span on that axis;
 * - the maximum span is its maximum resize size in cells (API 31+; never below the default), else the grid, along
 *   the axes it can be resized on, else the default span on that axis.
 *
 * Everything is clamped to the grid.
 */
fun widgetSpans(spec: WidgetSizeSpec, cell: CellSize, grid: Grid): WidgetSpans {
    val columns = (if (spec.targetColumns > 0) spec.targetColumns else cellsFor(spec.minWidthDp, cell.widthDp)).coerceIn(1, grid.columns)
    val rows = (if (spec.targetRows > 0) spec.targetRows else cellsFor(spec.minHeightDp, cell.heightDp)).coerceIn(1, grid.rows)
    fun minOn(resizable: Boolean, minResize: Float, minSize: Float, cellDp: Float, default: Int): Int {
        if (!resizable) return default
        val declared = if (minResize > 0f) min(minResize, minSize.takeIf { it > 0f } ?: minResize) else minSize
        return cellsFor(declared, cellDp).coerceIn(1, default)
    }
    fun maxOn(resizable: Boolean, maxResize: Float, cellDp: Float, default: Int, limit: Int): Int {
        if (!resizable) return default
        val declared = if (maxResize > 0f) cellsWithin(maxResize, cellDp) else limit
        return declared.coerceIn(default, limit)
    }
    val span = Span(columns, rows)
    return WidgetSpans(
        span = span,
        minSpan = Span(
            minOn(spec.resizeHorizontally, spec.minResizeWidthDp, spec.minWidthDp, cell.widthDp, columns),
            minOn(spec.resizeVertically, spec.minResizeHeightDp, spec.minHeightDp, cell.heightDp, rows),
        ),
        maxSpan = Span(
            maxOn(spec.resizeHorizontally, spec.maxResizeWidthDp, cell.widthDp, columns, grid.columns),
            maxOn(spec.resizeVertically, spec.maxResizeHeightDp, cell.heightDp, rows, grid.rows),
        ),
    )
}

/** A typical phone's grid (5 × 6 on a 393 dp wide screen): what span maths use until home has measured itself. */
val FALLBACK_GRID = Grid(5, 6)

/** A typical phone's cell, in dp, for the same purpose. */
val FALLBACK_CELL = CellSize(75f, 90f)

/**
 * The spans of a widget declaring [spec] on home's grid now: [grid] with cells of [cell], or, until home has measured
 * itself (either is null), [FALLBACK_GRID] and [FALLBACK_CELL]. What the picker shows, an add uses and a pin request
 * places with.
 */
fun widgetSpansNow(spec: WidgetSizeSpec, cell: CellSize?, grid: Grid?): WidgetSpans =
    widgetSpans(spec, cell ?: FALLBACK_CELL, grid ?: FALLBACK_GRID)

/** The size in dp a widget of [span] gets on cells of [cell]: what is reported to its provider. */
fun spanSizeDp(span: Span, cell: CellSize): Pair<Float, Float> = span.w * cell.widthDp to span.h * cell.heightDp

/** A size within this fraction of a cell of a whole number of cells counts as that number. */
private const val CELL_TOLERANCE = 0.05f
