package io.github.ninock.pocketlauncher.core.layout

/**
 * Puts [item] on page [pageId] with its top-left at [cell], without moving anything else. [item] may be new or
 * already in the layout (it is moved; if it leaves a folder, the folder rules apply). Null when the page is missing,
 * the span pokes out of [grid], or the cells are taken.
 */
fun placeAt(layout: Layout, item: LayoutItem, pageId: String, cell: Cell, grid: Grid): Layout? {
    val base = detach(layout, item.id)
    if (base.page(pageId) == null) return null
    if (!Occupancy.of(base, pageId, grid).isFree(cell, item.span)) return null
    return base.copy(items = base.items + item.copy(container = Container.Page(pageId), cell = cell, rank = 0))
}

/**
 * Puts [item] in the first free spot in reading order, searching from page index [fromPage] to the last page, and on
 * a new page [newPageId] at the end when none has room. A widget wider or taller than the grid shrinks to fit when its
 * declared minimum allows. Null only when [item] can't fit even an empty page.
 */
fun placeFirstFree(layout: Layout, item: LayoutItem, grid: Grid, fromPage: Int = 0, newPageId: () -> String): Layout? {
    val span = spanFor(item, grid) ?: return null
    val sized = item.copy(span = span)
    val base = detach(layout, item.id)
    for (page in base.pages.drop(fromPage.coerceAtLeast(0))) {
        val cell = firstFreeCell(Occupancy.of(base, page.id, grid), span) ?: continue
        return base.copy(items = base.items + sized.copy(container = Container.Page(page.id), cell = cell, rank = 0))
    }
    val pageId = newPageId()
    val withPage = addPage(base, pageId)
    return withPage.copy(items = withPage.items + sized.copy(container = Container.Page(pageId), cell = Cell.ORIGIN, rank = 0))
}

/**
 * The span [item] takes on [grid]: its own when it fits, otherwise (widgets and stacks only) shrunk to the grid if its
 * declared minimum allows. Null when it can't fit.
 */
internal fun spanFor(item: LayoutItem, grid: Grid): Span? {
    val span = item.span
    if (span.w <= grid.columns && span.h <= grid.rows) return span
    if (!item.showsWidget) return null
    val min = item.target.minSpan ?: span
    val w = minOf(span.w, grid.columns)
    val h = minOf(span.h, grid.rows)
    return if (w >= min.w && h >= min.h) Span(w, h) else null
}
