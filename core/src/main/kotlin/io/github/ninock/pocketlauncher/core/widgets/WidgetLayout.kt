package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Occupancy
import io.github.ninock.pocketlauncher.core.layout.Span

/** One of a widget's four edges, each with a resize handle. */
enum class ResizeEdge { LEFT, TOP, RIGHT, BOTTOM }

/** Where a widget stands: its top-left [cell] and its [span]. */
data class CellBounds(val cell: Cell, val span: Span)

/**
 * The edges of a widget of [span] that get resize handles: both of an axis along which it may change size, that is
 * when [minSpan] and [maxSpan] differ along it, or when [span] lies outside them there (a fitted widget may). Empty for
 * a widget that can't be resized at all.
 */
fun resizeEdges(span: Span, minSpan: Span, maxSpan: Span): List<ResizeEdge> = buildList {
    if (minSpan.w < maxSpan.w || span.w !in minSpan.w..maxSpan.w) {
        add(ResizeEdge.LEFT)
        add(ResizeEdge.RIGHT)
    }
    if (minSpan.h < maxSpan.h || span.h !in minSpan.h..maxSpan.h) {
        add(ResizeEdge.TOP)
        add(ResizeEdge.BOTTOM)
    }
}

/**
 * Where the widget [itemId] ends up when its [edge] is dragged [delta] whole cells (positive is right or down; the
 * opposite edge stays put). The result snaps to cells and is limited by:
 * - [minSpan] and [maxSpan] (a span the widget already exceeds is allowed, so it is never forced to grow or shrink);
 * - the grid;
 * - the other items on its page: growth stops at the first column or row that isn't free.
 *
 * The widget's current bounds when it isn't on a page.
 */
fun resizeBounds(layout: Layout, itemId: String, edge: ResizeEdge, delta: Int, minSpan: Span, maxSpan: Span, grid: Grid): CellBounds? {
    val item = layout.item(itemId) ?: return null
    val pageId = (item.container as? Container.Page)?.pageId ?: return CellBounds(item.cell, item.span)
    val others = Occupancy.of(layout, pageId, grid, ignoring = setOf(itemId))
    val x = item.cell.x
    val y = item.cell.y
    val w = item.span.w
    val h = item.span.h
    val horizontal = edge == ResizeEdge.LEFT || edge == ResizeEdge.RIGHT
    val current = if (horizontal) w else h
    val low = minOf(if (horizontal) minSpan.w else minSpan.h, current).coerceAtLeast(1)
    val high = maxOf(if (horizontal) maxSpan.w else maxSpan.h, current)
    val growing = edge == ResizeEdge.RIGHT || edge == ResizeEdge.BOTTOM
    val wanted = (if (growing) current + delta else current - delta).coerceIn(low, high)
    var size = current
    if (wanted < current) {
        size = wanted
    } else {
        // One column or row at a time, while it is inside the grid and free.
        while (size < wanted && lineFree(others, edge, x, y, w, h, size, grid)) size++
    }
    return when (edge) {
        ResizeEdge.RIGHT -> CellBounds(item.cell, Span(size, h))
        ResizeEdge.BOTTOM -> CellBounds(item.cell, Span(w, size))
        ResizeEdge.LEFT -> CellBounds(Cell(x + w - size, y), Span(size, h))
        ResizeEdge.TOP -> CellBounds(Cell(x, y + h - size), Span(w, size))
    }
}

/** True when the next column or row beyond a widget grown to [size] along [edge] lies inside the grid and is free. */
private fun lineFree(others: Occupancy, edge: ResizeEdge, x: Int, y: Int, w: Int, h: Int, size: Int, grid: Grid): Boolean = when (edge) {
    ResizeEdge.RIGHT -> x + size < grid.columns && (y until y + h).all { others.ownerAt(Cell(x + size, it)) == null }
    ResizeEdge.LEFT -> x + w - size - 1 >= 0 && (y until y + h).all { others.ownerAt(Cell(x + w - size - 1, it)) == null }
    ResizeEdge.BOTTOM -> y + size < grid.rows && (x until x + w).all { others.ownerAt(Cell(it, y + size)) == null }
    ResizeEdge.TOP -> y + h - size - 1 >= 0 && (x until x + w).all { others.ownerAt(Cell(it, y + h - size - 1)) == null }
}

/**
 * The widget [itemId] resized to [bounds] on its page. Null when it isn't a widget on a page, the bounds leave [grid],
 * or they cover another item.
 */
fun resizeWidget(layout: Layout, itemId: String, bounds: CellBounds, grid: Grid): Layout? {
    val item = layout.item(itemId)?.takeIf { it.kind == ItemKind.WIDGET } ?: return null
    val pageId = (item.container as? Container.Page)?.pageId ?: return null
    if (!Occupancy.of(layout, pageId, grid, ignoring = setOf(itemId)).isFree(bounds.cell, bounds.span)) return null
    if (item.cell == bounds.cell && item.span == bounds.span) return layout
    return layout.copy(items = layout.items.map { if (it.id == itemId) it.copy(cell = bounds.cell, span = bounds.span) else it })
}

/** True when the item [itemId] on a page overlaps another item there (only then does stacking order matter). */
fun overlapsAnother(layout: Layout, itemId: String): Boolean {
    val item = layout.item(itemId) ?: return false
    val pageId = (item.container as? Container.Page)?.pageId ?: return false
    return layout.itemsOnPage(pageId).any { it.id != itemId && it.overlaps(item) }
}

/** The item [itemId] drawn above everything it overlaps on its page. The layout itself when it already is. */
fun bringToFront(layout: Layout, itemId: String): Layout {
    val item = layout.item(itemId) ?: return layout
    val top = overlapping(layout, item).maxOfOrNull { it.z } ?: return layout
    if (item.z > top) return layout
    return withZ(layout, itemId, top + 1)
}

/** The item [itemId] drawn below everything it overlaps on its page. The layout itself when it already is. */
fun sendToBack(layout: Layout, itemId: String): Layout {
    val item = layout.item(itemId) ?: return layout
    val bottom = overlapping(layout, item).minOfOrNull { it.z } ?: return layout
    if (item.z < bottom) return layout
    return withZ(layout, itemId, bottom - 1)
}

private fun overlapping(layout: Layout, item: LayoutItem): List<LayoutItem> {
    val pageId = (item.container as? Container.Page)?.pageId ?: return emptyList()
    return layout.itemsOnPage(pageId).filter { it.id != item.id && it.overlaps(item) }
}

private fun LayoutItem.overlaps(o: LayoutItem): Boolean =
    cell.x < o.cell.x + o.span.w && o.cell.x < cell.x + span.w && cell.y < o.cell.y + o.span.h && o.cell.y < cell.y + span.h

private fun withZ(layout: Layout, itemId: String, z: Int): Layout =
    layout.copy(items = layout.items.map { if (it.id == itemId) it.copy(z = z) else it })

/** The widget ids the layout's widget items hold. */
fun widgetIds(layout: Layout): Set<Int> = layout.items.mapNotNullTo(HashSet()) { item ->
    item.target.widgetId?.takeIf { item.kind == ItemKind.WIDGET }
}

/** The widget ids an edit from [before] to [after] took off the layout. */
fun widgetIdsRemoved(before: Layout, after: Layout): Set<Int> = widgetIds(before) - widgetIds(after)
