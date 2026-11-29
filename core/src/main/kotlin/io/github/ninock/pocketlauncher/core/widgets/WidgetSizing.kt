package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PANEL_CARD_MAX_HEIGHT_DP
import io.github.ninock.pocketlauncher.core.panel.PANEL_CARD_MIN_HEIGHT_DP
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
 * A widget is drawn [insetDp] in from its cells' edges on every side ([widgetInsetDp], its padding), so the sizes the
 * provider declares, which are sizes it is drawn at, are counted with that inset added on both sides, as Launcher3
 * does. Everything is clamped to the grid.
 */
fun widgetSpans(spec: WidgetSizeSpec, cell: CellSize, grid: Grid, insetDp: Float = 0f): WidgetSpans {
    val pad = 2f * insetDp.coerceAtLeast(0f)
    fun cells(sizeDp: Float, cellDp: Float) = cellsFor(if (sizeDp > 0f) sizeDp + pad else sizeDp, cellDp)
    val columns = (if (spec.targetColumns > 0) spec.targetColumns else cells(spec.minWidthDp, cell.widthDp)).coerceIn(1, grid.columns)
    val rows = (if (spec.targetRows > 0) spec.targetRows else cells(spec.minHeightDp, cell.heightDp)).coerceIn(1, grid.rows)
    fun minOn(resizable: Boolean, minResize: Float, minSize: Float, cellDp: Float, default: Int): Int {
        if (!resizable) return default
        val declared = if (minResize > 0f) min(minResize, minSize.takeIf { it > 0f } ?: minResize) else minSize
        return cells(declared, cellDp).coerceIn(1, default)
    }
    fun maxOn(resizable: Boolean, maxResize: Float, cellDp: Float, default: Int, limit: Int): Int {
        if (!resizable) return default
        val declared = if (maxResize > 0f) cellsWithin(maxResize + pad, cellDp) else limit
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
 * itself (either is null), [FALLBACK_GRID] and [FALLBACK_CELL]; drawn with [padding] (a new widget's is on). What the
 * picker shows, an add uses, a pin request places with and a resize is limited by.
 */
fun widgetSpansNow(spec: WidgetSizeSpec, cell: CellSize?, grid: Grid?, padding: Boolean = true): WidgetSpans {
    val c = cell ?: FALLBACK_CELL
    return widgetSpans(spec, c, grid ?: FALLBACK_GRID, widgetInsetDp(c, padding))
}

/** The size in dp of the cells a widget of [span] covers, on cells of [cell]. */
fun spanSizeDp(span: Span, cell: CellSize): Pair<Float, Float> = span.w * cell.widthDp to span.h * cell.heightDp

/**
 * How far a widget is drawn in from its cells' edges, on every side, in dp (I4: a cell padding that matches the icon
 * tiles' visual margins): [WIDGET_CELL_PADDING_DP] with [padding] on, but never more than [MAX_INSET_FRACTION] of the
 * cell's shorter side (tiny cells); 0 with padding off, edge to edge. One inset for the whole widget, not per cell.
 */
fun widgetInsetDp(cell: CellSize, padding: Boolean): Float {
    if (!padding) return 0f
    return min(WIDGET_CELL_PADDING_DP, min(cell.widthDp, cell.heightDp) * MAX_INSET_FRACTION).coerceAtLeast(0f)
}

/**
 * The size in dp a widget of [span] is drawn at on cells of [cell], with [padding] on or off: its cells less the
 * inset on each side ([widgetInsetDp]). What its provider is told; the sizes `updateAppWidgetSize` takes are dp.
 */
fun widgetSizeDp(span: Span, cell: CellSize, padding: Boolean): Pair<Float, Float> {
    val inset = 2f * widgetInsetDp(cell, padding)
    val (w, h) = spanSizeDp(span, cell)
    return (w - inset).coerceAtLeast(1f) to (h - inset).coerceAtLeast(1f)
}

/**
 * The smallest size, in dp, [spec]'s provider says its widget may be drawn at: along an axis it can be resized on, its
 * minimum resize size (when declared, never above its minimum size), else its minimum size. 0 where it declares none.
 */
fun smallestSizeDp(spec: WidgetSizeSpec): Pair<Float, Float> {
    fun on(resizable: Boolean, minResize: Float, minSize: Float): Float =
        if (resizable && minResize > 0f) min(minResize, minSize.takeIf { it > 0f } ?: minResize) else minSize.coerceAtLeast(0f)
    return on(spec.resizeHorizontally, spec.minResizeWidthDp, spec.minWidthDp) to on(spec.resizeVertically, spec.minResizeHeightDp, spec.minHeightDp)
}

/**
 * Whether a placed widget of [span] on cells of [cell] is drawn with its Padding (I fix wave): only when [padding] is
 * on and, inset ([widgetInsetDp]), it still meets its provider's smallest size ([smallestSizeDp]) on both axes, with
 * the twentieth of a cell's give that a span's sum allows ([cellsFor]), so a widget whose span was worked out with the
 * inset always is. A widget placed before the inset existed (its span counted without it), or one whose provider's
 * declared target cells are too small for the inset, is drawn edge to edge instead: never below the size its provider
 * needs. With no [spec] (its provider not known yet) the Padding is as set.
 */
fun drawsPadded(spec: WidgetSizeSpec?, span: Span, cell: CellSize, padding: Boolean): Boolean {
    if (!padding) return false
    spec ?: return true
    val inset = 2f * widgetInsetDp(cell, padding = true)
    val (needW, needH) = smallestSizeDp(spec)
    fun fits(cells: Int, cellDp: Float, need: Float) = need <= 0f || cells * cellDp - inset >= need - CELL_TOLERANCE * cellDp
    return fits(span.w, cell.widthDp, needW) && fits(span.h, cell.heightDp, needH)
}

/**
 * A placed widget's stored minimum span with its Padding's inset counted (I fix wave): widgets placed before the inset
 * kept a minimum counted without it, which `fit` could shrink them to, below what they need drawn padded. [padded] is
 * the minimum counted with the inset (`widgetSpans(..., insetDp).minSpan`). Where the widget's span holds it on both
 * axes (so it is drawn padded, [drawsPadded]), the stored minimum is raised to it, axis by axis, never lowered and
 * never above the span. Otherwise the widget is drawn edge to edge, and its minimum without the inset is the right
 * one. Null when nothing changes: not a widget, Padding off, already high enough, or the span can't hold [padded].
 */
fun paddedMinSpan(item: LayoutItem, padded: Span): Span? {
    if (item.kind != ItemKind.WIDGET || !item.widgetPadding) return null
    val span = item.span
    if (padded.w > span.w || padded.h > span.h) return null
    val stored = item.target.minSpan ?: span
    val raised = Span(max(stored.w, padded.w).coerceAtMost(span.w), max(stored.h, padded.h).coerceAtMost(span.h))
    return raised.takeIf { it != stored }
}

/**
 * [layout] with each widget of [padded] (item id to its minimum counted with the inset) given [paddedMinSpan]'s
 * minimum, stored as `null` when it equals the span (as a new widget's is). The layout itself when nothing changes.
 */
fun withPaddedMinSpans(layout: Layout, padded: Map<String, Span>): Layout {
    var changed = false
    val items = layout.items.map { item ->
        val min = padded[item.id]?.let { paddedMinSpan(item, it) } ?: return@map item
        changed = true
        item.copy(target = item.target.copy(minSpan = min.takeIf { it != item.span }))
    }
    return if (changed) layout.copy(items = items) else layout
}

/**
 * A widget card's height before the user sets one, in dp: as tall as its widget is on home, [cell]s of the rows it
 * takes on [grid] counted with the card's own Padding ([padding]: inset [WIDGET_CELL_PADDING_DP] in the card, as on
 * home), and never less than its provider's smallest height plus that inset, so it is never drawn below it. Within
 * the heights its provider allows ([panelCardHeights]) when it can be resized, and the panel's 72–720 dp.
 */
fun defaultPanelCardHeightDp(spec: WidgetSizeSpec, cell: CellSize, grid: Grid, padding: Boolean): Int {
    val inset = if (padding) WIDGET_CELL_PADDING_DP else 0f
    val rows = widgetSpans(spec, cell, grid, inset).span.h
    val needed = ceil(smallestSizeDp(spec).second + 2f * inset - HEIGHT_EPSILON).toInt()
    val height = max((rows * cell.heightDp).roundToInt(), needed).coerceIn(PANEL_CARD_MIN_HEIGHT_DP, PANEL_CARD_MAX_HEIGHT_DP)
    return panelCardHeights(spec, inset)?.let { height.coerceIn(it) } ?: height
}

/**
 * The size in dp a widget card of the left panel draws its widget at: the card's widget area is [cardWidthDp] wide
 * (the panel's width less its side padding) and [cardHeightDp] tall, inset like a home widget when [padding] is on.
 */
fun panelWidgetSizeDp(cardWidthDp: Float, cardHeightDp: Float, padding: Boolean): Pair<Float, Float> {
    val inset = if (padding) 2f * WIDGET_CELL_PADDING_DP else 0f
    return (cardWidthDp - inset).coerceAtLeast(1f) to (cardHeightDp - inset).coerceAtLeast(1f)
}

/**
 * A widget's size as it is reported to its provider, in whole dp, from its view's size in pixels at [density]: the
 * size a widget hears is the one it is drawn at, and a view laid out again at the same size has nothing new to say.
 */
fun reportedDp(widthPx: Int, heightPx: Int, density: Float): Pair<Int, Int> {
    val d = if (density > 0f) density else 1f
    return (widthPx / d).roundToInt() to (heightPx / d).roundToInt()
}

/**
 * Where the edge before cell [index] of [count] falls on a home page [sizePx] long, in whole pixels: the page's own
 * rounding (its cells have whole-pixel edges, so neighbours never overlap or leave gaps).
 */
fun cellEdgePx(index: Int, count: Int, sizePx: Int): Int {
    val n = count.coerceAtLeast(1)
    return (index.coerceIn(0, n).toLong() * sizePx / n).toInt()
}

/**
 * The inset in whole pixels a home widget is drawn with inside the [boxWidthPx] × [boxHeightPx] box of the [span]
 * cells it covers, at [density], exactly as its layout works it out: its cells from that box, [widgetInsetDp] rounded
 * to pixels. 0 with [padding] off, or when the widget is drawn edge to edge to keep its provider's size ([drawsPadded],
 * [spec] its provider's sizes, null while not known).
 */
fun widgetInsetPx(boxWidthPx: Int, boxHeightPx: Int, span: Span, density: Float, padding: Boolean, spec: WidgetSizeSpec?): Int {
    val d = if (density > 0f) density else 1f
    val cell = CellSize(boxWidthPx / d / span.w.coerceAtLeast(1), boxHeightPx / d / span.h.coerceAtLeast(1))
    if (!drawsPadded(spec, span, cell, padding)) return 0
    return (widgetInsetDp(cell, padding = true) * d).roundToInt()
}

/**
 * The size in whole dp a home widget at [cell], [span] cells big on a [pageWidthPx] × [pageHeightPx] page of [grid],
 * reports at [density]: its box from the page's whole-pixel cell edges ([cellEdgePx]), less its inset in pixels
 * ([widgetInsetPx]), in dp ([reportedDp]). The very sum its layout and its view make, so the size its bind carries is
 * the one its first layout reports, and the widget hears it once.
 */
fun homeWidgetReportDp(
    cell: Cell,
    span: Span,
    grid: Grid,
    pageWidthPx: Int,
    pageHeightPx: Int,
    density: Float,
    padding: Boolean,
    spec: WidgetSizeSpec?,
): Pair<Int, Int> {
    val w = cellEdgePx(cell.x + span.w, grid.columns, pageWidthPx) - cellEdgePx(cell.x, grid.columns, pageWidthPx)
    val h = cellEdgePx(cell.y + span.h, grid.rows, pageHeightPx) - cellEdgePx(cell.y, grid.rows, pageHeightPx)
    val inset = widgetInsetPx(w, h, span, density, padding, spec)
    return reportedDp((w - 2 * inset).coerceAtLeast(0), (h - 2 * inset).coerceAtLeast(0), density)
}

/**
 * Whether a left panel widget card's widget is drawn inset ([padding] on): only when, inset [WIDGET_CELL_PADDING_DP]
 * on each side of the card's [widthDp] × [heightDp] widget area, it still meets its provider's smallest size
 * ([smallestSizeDp], [spec] null while not known). Otherwise it fills the card, never drawn below that size: a card
 * made shorter before the inset existed.
 */
fun panelDrawsPadded(spec: WidgetSizeSpec?, widthDp: Float, heightDp: Float, padding: Boolean): Boolean {
    if (!padding) return false
    spec ?: return true
    val inset = 2f * WIDGET_CELL_PADDING_DP
    val (needW, needH) = smallestSizeDp(spec)
    return (needW <= 0f || widthDp - inset >= needW - HEIGHT_EPSILON) && (needH <= 0f || heightDp - inset >= needH - HEIGHT_EPSILON)
}

/**
 * The size in whole dp a left panel widget card's widget reports at [density]: the card's widget area is [boxWidthPx]
 * wide (as laid out) and [heightDp] tall, inset [WIDGET_CELL_PADDING_DP] on each side when [padded], each length rounded
 * to pixels as its layout does.
 */
fun panelWidgetReportDp(boxWidthPx: Int, heightDp: Int, density: Float, padded: Boolean): Pair<Int, Int> {
    val d = if (density > 0f) density else 1f
    val height = (heightDp * d).roundToInt()
    val inset = if (padded) (WIDGET_CELL_PADDING_DP * d).roundToInt() else 0
    return reportedDp((boxWidthPx - 2 * inset).coerceAtLeast(0), (height - 2 * inset).coerceAtLeast(0), d)
}

/**
 * The heights a widget card of the left panel may be given (its width is the panel's), in dp: from the provider's
 * minimum resize height (else its minimum height) to its maximum resize height (API 31+, else no limit), each with
 * [insetDp] added on both sides, within [PANEL_CARD_MIN_HEIGHT_DP]..[PANEL_CARD_MAX_HEIGHT_DP]. Null when the
 * provider can't be resized vertically: its card keeps its height.
 */
fun panelCardHeights(spec: WidgetSizeSpec, insetDp: Float): IntRange? {
    if (!spec.resizeVertically) return null
    val pad = 2f * insetDp.coerceAtLeast(0f)
    val declared = if (spec.minResizeHeightDp > 0f) {
        min(spec.minResizeHeightDp, spec.minHeightDp.takeIf { it > 0f } ?: spec.minResizeHeightDp)
    } else {
        spec.minHeightDp
    }
    val low = max(PANEL_CARD_MIN_HEIGHT_DP, ceil(declared + pad - HEIGHT_EPSILON).toInt()).coerceAtMost(PANEL_CARD_MAX_HEIGHT_DP)
    val high = if (spec.maxResizeHeightDp > 0f) {
        floor(spec.maxResizeHeightDp + pad).toInt().coerceIn(low, PANEL_CARD_MAX_HEIGHT_DP)
    } else {
        PANEL_CARD_MAX_HEIGHT_DP
    }
    return low..high
}

/** A widget's inset on home and in the panel with Padding on, in dp: about the icon tiles' margin in their cells. */
const val WIDGET_CELL_PADDING_DP = 8f

/** The inset never takes more than this fraction of a cell's shorter side. */
const val MAX_INSET_FRACTION = 0.125f

/** A float error below a whole dp never needs one more. */
private const val HEIGHT_EPSILON = 0.001f

/** A size within this fraction of a cell of a whole number of cells counts as that number. */
private const val CELL_TOLERANCE = 0.05f
