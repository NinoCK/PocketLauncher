package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Occupancy
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.applyMove
import io.github.ninock.pocketlauncher.core.layout.normalizeStack
import io.github.ninock.pocketlauncher.core.layout.planMove

/** One of a widget's four edges, each with a resize handle. */
enum class ResizeEdge { LEFT, TOP, RIGHT, BOTTOM }

/** Where a widget stands: its top-left [cell] and its [span]. */
data class CellBounds(val cell: Cell, val span: Span)

/**
 * The edges of a widget that get resize handles: both of an axis along which it may change size, that is when
 * [minSpan] and [maxSpan] differ along it. Along an axis of one size (its provider doesn't resize it that way) the
 * widget keeps whatever span it has there, even one that differs from that size (I fix wave: a widget placed before
 * the Padding's inset, whose default is now a cell larger, never grows along such an axis). Empty for a widget that
 * can't be resized at all.
 */
fun resizeEdges(minSpan: Span, maxSpan: Span): List<ResizeEdge> = buildList {
    if (minSpan.w < maxSpan.w) {
        add(ResizeEdge.LEFT)
        add(ResizeEdge.RIGHT)
    }
    if (minSpan.h < maxSpan.h) {
        add(ResizeEdge.TOP)
        add(ResizeEdge.BOTTOM)
    }
}

/**
 * Where the widget [itemId] ends up when its [edge] is dragged [delta] whole cells (positive is right or down; the
 * opposite edge stays put). The result snaps to cells and is limited by:
 * - [minSpan] and [maxSpan] (a span the widget already exceeds is allowed, so it is never forced to grow or shrink);
 *   along an axis where they are equal (one size: its provider doesn't resize it that way) it keeps its span;
 * - the grid;
 * - the other items on its page: growing over them pushes them aside ([resizeWidget], the drop's push logic), one
 *   column or row at a time, and growth stops where nothing more can be made room for.
 *
 * The widget's current bounds when it isn't on a page.
 */
fun resizeBounds(layout: Layout, itemId: String, edge: ResizeEdge, delta: Int, minSpan: Span, maxSpan: Span, grid: Grid): CellBounds? {
    val item = layout.item(itemId) ?: return null
    if (item.container !is Container.Page) return CellBounds(item.cell, item.span)
    val x = item.cell.x
    val y = item.cell.y
    val w = item.span.w
    val h = item.span.h
    val horizontal = edge == ResizeEdge.LEFT || edge == ResizeEdge.RIGHT
    val current = if (horizontal) w else h
    val least = if (horizontal) minSpan.w else minSpan.h
    val most = if (horizontal) maxSpan.w else maxSpan.h
    // One size along this axis: nothing to resize there, whatever the span is now.
    if (least >= most) return CellBounds(item.cell, item.span)
    val low = minOf(least, current).coerceAtLeast(1)
    val high = maxOf(most, current)
    val growing = edge == ResizeEdge.RIGHT || edge == ResizeEdge.BOTTOM
    val wanted = (if (growing) current + delta else current - delta).coerceIn(low, high)
    fun bounds(size: Int) = when (edge) {
        ResizeEdge.RIGHT -> CellBounds(item.cell, Span(size, h))
        ResizeEdge.BOTTOM -> CellBounds(item.cell, Span(w, size))
        ResizeEdge.LEFT -> CellBounds(Cell(x + w - size, y), Span(size, h))
        ResizeEdge.TOP -> CellBounds(Cell(x, y + h - size), Span(w, size))
    }
    var size = current
    if (wanted < current) {
        size = wanted
    } else {
        // One column or row at a time, while it stays inside the grid and the page can make room for it.
        while (size < wanted && resizeWidget(layout, itemId, bounds(size + 1), grid) != null) size++
    }
    return bounds(size)
}

/**
 * The widget [itemId] resized to [bounds] on its page, through the same push logic a drop uses (`:core`'s
 * [planMove]): items the new bounds cover are pushed aside, cascading, or else moved to their nearest free cells. The
 * widget itself always ends exactly at [bounds]; a stack resizes as a whole, its widgets taking its new span. Null
 * when it isn't a widget or a stack on a page, the bounds leave [grid], or the page can't make room.
 */
fun resizeWidget(layout: Layout, itemId: String, bounds: CellBounds, grid: Grid): Layout? {
    val item = layout.item(itemId)?.takeIf { it.showsWidget } ?: return null
    val pageId = (item.container as? Container.Page)?.pageId ?: return null
    val (cell, span) = bounds
    if (cell.x < 0 || cell.y < 0 || cell.x + span.w > grid.columns || cell.y + span.h > grid.rows) return null
    if (item.cell == cell && item.span == span) return layout
    val resized = item.copy(cell = cell, span = span)
    if (Occupancy.of(layout, pageId, grid, ignoring = setOf(itemId)).isFree(cell, span)) {
        return withMembersSized(layout.copy(items = layout.items.map { if (it.id == itemId) resized else it }), item)
    }
    val plan = planMove(layout, resized, pageId, cell, grid)?.takeIf { it.cell == cell } ?: return null
    val moved = applyMove(layout, resized, plan, grid) ?: return null
    val placed = moved.item(itemId) ?: return null
    // Keep the widget's place in the list (a plan writes the moved item last) and make sure it is where the frame is.
    if (placed.cell != cell || placed.span != span) return null
    val byId = moved.items.associateBy { it.id }
    return withMembersSized(moved.copy(items = layout.items.mapNotNull { byId[it.id] }), item)
}

/** [layout] with the widgets of [item], when it is a stack, given its new span. */
private fun withMembersSized(layout: Layout, item: LayoutItem): Layout =
    if (item.kind == ItemKind.STACK) normalizeStack(layout, item.id) else layout

/**
 * The widget or stack [itemId] with its Padding on (inset in its cells) or off (edge to edge); a stack's applies to
 * all its widgets. Null when it isn't a widget or a stack.
 */
fun setWidgetPadding(layout: Layout, itemId: String, padding: Boolean): Layout? {
    val item = layout.item(itemId)?.takeIf { it.showsWidget } ?: return null
    if (item.widgetPadding == padding) return layout
    return layout.copy(items = layout.items.map { if (it.id == itemId) it.copy(widgetPadding = padding) else it })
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

/** The widget ids the layout's widget items hold, the members of stacks included (shown or not). */
fun widgetIds(layout: Layout): Set<Int> = layout.items.mapNotNullTo(HashSet()) { item ->
    item.target.widgetId?.takeIf { item.kind == ItemKind.WIDGET }
}

/** The widget ids an edit from [before] to [after] took off the layout. */
fun widgetIdsRemoved(before: Layout, after: Layout): Set<Int> = widgetIds(before) - widgetIds(after)
