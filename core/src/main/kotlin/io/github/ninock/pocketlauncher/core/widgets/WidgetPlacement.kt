package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.addPage
import io.github.ninock.pocketlauncher.core.layout.moveTo
import io.github.ninock.pocketlauncher.core.layout.placeOnPage
import io.github.ninock.pocketlauncher.core.layout.planMove

/** Where on home a new widget goes (the add flow's target; spec §6.6). */
sealed interface HomeSpot {
    /** Home page index [pageIndex]: its first spot that fits, else a later page, else a new page (a tap in the picker). */
    data class OnPage(val pageIndex: Int) : HomeSpot

    /** Exactly at [cell] of page [pageId], whatever is there pushed aside (a drag from the picker). */
    data class AtCell(val pageId: String, val cell: Cell) : HomeSpot

    /** At [cell] of a new page [pageId] after the last (a drag onto the page after the last). */
    data class OnNewPage(val pageId: String, val cell: Cell) : HomeSpot
}

/** A new widget item [id] for the bound widget [widgetId] of [provider] in profile [userSerial]. */
fun newWidgetItem(id: String, widgetId: Int, provider: String, userSerial: Long, span: Span, minSpan: Span?): LayoutItem = LayoutItem(
    id = id,
    kind = ItemKind.WIDGET,
    container = Container.Page(""),
    span = span,
    target = ItemTarget.widget(widgetId, provider, userSerial, minSpan?.takeIf { it != span }),
)

/**
 * Step 1 of the add flow: is there room for a widget of [span] (shrinkable to [minSpan]) at [spot]? Checked before a
 * widget id is allocated, so a full spot never costs one.
 * - [HomeSpot.OnPage]: it fits the grid (shrunk if need be); a new page is made when every page is full;
 * - [HomeSpot.AtCell]: the page exists and room can be made there (others pushed aside, or the nearest free cell);
 * - [HomeSpot.OnNewPage]: it fits an empty page.
 */
fun hasRoomFor(layout: Layout, span: Span, minSpan: Span?, spot: HomeSpot, grid: Grid): Boolean {
    val min = minSpan ?: span
    val fitsGrid = minOf(span.w, grid.columns) >= min.w && minOf(span.h, grid.rows) >= min.h
    return when (spot) {
        is HomeSpot.OnPage -> fitsGrid
        is HomeSpot.OnNewPage -> span.w <= grid.columns && span.h <= grid.rows
        is HomeSpot.AtCell -> layout.page(spot.pageId) != null &&
            planMove(layout, newWidgetItem(PROBE_ID, 0, "", 0, span, minSpan), spot.pageId, spot.cell, grid) != null
    }
}

/**
 * Step 5 of the add flow: [item] (a new widget) placed at [spot]. A cell whose page has gone meanwhile (the user took
 * a while in the configure screen) falls back to the first fitting spot anywhere. Null when there is
 * no room after all.
 */
fun placeWidget(layout: Layout, item: LayoutItem, spot: HomeSpot, grid: Grid, newId: () -> String): Layout? = when (spot) {
    is HomeSpot.OnPage -> placeOnPage(layout, item, spot.pageIndex, grid, newId)
    is HomeSpot.AtCell -> if (layout.page(spot.pageId) != null) {
        moveTo(layout, item, spot.pageId, spot.cell, grid) ?: placeOnPage(layout, item, layout.pageIndex(spot.pageId), grid, newId)
    } else {
        placeOnPage(layout, item, 0, grid, newId)
    }
    is HomeSpot.OnNewPage -> {
        val pageId = spot.pageId.takeIf { layout.page(it) == null } ?: newId()
        moveTo(addPage(layout, pageId), item, pageId, spot.cell, grid)
    }
}

/**
 * Where a new widget of [span] (shrinkable to [minSpan]) added at [spot] is expected to land on [layout]: where
 * [placeWidget] would put it now (the cell asked for, or a page's first spot that fits), and the span it would take
 * there. Null when there is no room. The size a bind carries is worked out for it (I fix wave), so it is the size the
 * widget's first layout reports.
 */
fun expectedPlacement(layout: Layout, span: Span, minSpan: Span?, spot: HomeSpot, grid: Grid): CellBounds? {
    val placed = placeWidget(layout, newWidgetItem(PROBE_ID, 0, "", 0, span, minSpan), spot, grid) { PROBE_PAGE_ID } ?: return null
    return placed.item(PROBE_ID)?.let { CellBounds(it.cell, it.span) }
}

private const val PROBE_ID = "\u0000probe"

private const val PROBE_PAGE_ID = "\u0000probe-page"
