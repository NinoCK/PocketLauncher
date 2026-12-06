package io.github.ninock.pocketlauncher.core.layout

import java.util.UUID

/**
 * The stored layout [source] as shown on [grid] and [dock] (spec §5.1). Fitting never changes stored positions: the
 * home screen draws [layout], and [source] stays the truth until the first edit calls [commitFitted]. Fitting the
 * same source to its original grid again gives back the source exactly.
 */
data class FittedLayout(val source: Layout, val grid: Grid, val dock: DockSpec, val layout: Layout) {
    /** True when the source already fits [grid] and [dock] as it is. */
    val isExact: Boolean get() = layout == source

    val geometry: HomeGeometry get() = HomeGeometry(grid, dock)
}

fun fit(layout: Layout, geometry: HomeGeometry): FittedLayout = fit(layout, geometry.grid, geometry.dock)

/**
 * Computes where every item goes on [grid] and [dock] without changing [layout]:
 * - an item whose stored cell still fits (inside the grid, not overlapping an earlier item) stays there;
 * - one that pokes out or collides takes the free cell nearest its stored cell; a widget or stack too big for the grid
 *   shrinks to fit when its declared minimum span allows, and a stack's widgets take its span;
 * - whatever finds no room (icons that run out of cells, widgets that can't shrink, dock items beyond the slot count
 *   when the dock is full, items whose page, folder or stack is missing) flows onto new pages added at the end, in
 *   reading order. A widget that can't shrink gets a new page and is drawn clamped to the grid there.
 *
 * Nothing is ever dropped. New pages get ids derived from [layout], so fitting the same layout twice gives equal
 * results and the pager keys stay stable.
 */
fun fit(layout: Layout, grid: Grid, dock: DockSpec): FittedLayout {
    val fitted = HashMap<String, LayoutItem>()
    val overflow = ArrayList<LayoutItem>()

    for (page in layout.pages) {
        val occupancy = Occupancy(grid)
        val later = ArrayList<LayoutItem>()
        for (item in layout.itemsOnPage(page.id).sortedWith(READING_ORDER)) {
            if (item.rect().within(grid) && occupancy.isFree(item.cell, item.span)) {
                occupancy.mark(item.id, item.cell, item.span)
                fitted[item.id] = item
            } else {
                later += item
            }
        }
        for (item in later) {
            val span = spanFor(item, grid)
            val cell = span?.let { nearestFreeCell(occupancy, clampInto(item.cell, it, grid), it) }
            if (span == null || cell == null) {
                overflow += item
            } else {
                occupancy.mark(item.id, cell, span)
                fitted[item.id] = item.copy(cell = cell, span = span)
            }
        }
    }

    val taken = BooleanArray(dock.slots)
    val dockLater = ArrayList<LayoutItem>()
    for (item in layout.dockItems()) {
        val slot = item.cell.x
        if (!item.showsWidget && slot in 0 until dock.slots && !taken[slot] && item.cell.y == 0 && item.span == Span.ONE) {
            taken[slot] = true
            fitted[item.id] = item
        } else {
            dockLater += item
        }
    }
    for (item in dockLater) {
        val slot = if (item.showsWidget) null else nearestFreeSlot(taken, item.cell.x)
        if (slot == null) {
            overflow += item
        } else {
            taken[slot] = true
            fitted[item.id] = item.copy(cell = Cell(slot, 0), span = Span.ONE)
        }
    }

    val pageIds = layout.pages.mapTo(HashSet()) { it.id }
    val folderIds = layout.items.filter { it.kind == ItemKind.FOLDER && it.container !is Container.Folder }.mapTo(HashSet()) { it.id }
    val stackIds = layout.items.filter { it.kind == ItemKind.STACK && it.container !is Container.Stack }.mapTo(HashSet()) { it.id }
    overflow += layout.items.filter {
        when (val c = it.container) {
            is Container.Page -> c.pageId !in pageIds
            is Container.Folder -> c.folderId !in folderIds
            is Container.Stack -> c.stackId !in stackIds
            Container.Dock -> false
        }
    }.sortedWith(READING_ORDER)

    val newPages = ArrayList<Page>()
    var occupancy: Occupancy? = null
    for (item in overflow) {
        val span = spanFor(item, grid) ?: Span(minOf(item.span.w, grid.columns), minOf(item.span.h, grid.rows))
        var cell = occupancy?.let { firstFreeCell(it, span) }
        if (cell == null) {
            val id = overflowPageId(layout, newPages.size, pageIds)
            newPages += Page(id, layout.pages.size + newPages.size)
            occupancy = Occupancy(grid)
            cell = Cell.ORIGIN
        }
        occupancy!!.mark(item.id, cell, span)
        fitted[item.id] = item.copy(container = Container.Page(newPages.last().id), cell = cell, span = span, rank = 0)
    }

    // A stack's widgets take the span it was fitted to.
    for (item in layout.items) {
        val stackId = (item.container as? Container.Stack)?.stackId ?: continue
        val span = fitted[stackId]?.span ?: continue
        if (item.id !in fitted && item.span != span) fitted[item.id] = item.copy(span = span)
    }

    val items = layout.items.map { fitted[it.id] ?: it }
    val pages = if (newPages.isEmpty()) layout.pages else layout.pages + newPages
    return FittedLayout(layout, grid, dock, Layout(pages, items))
}

/**
 * The layout to store on the first edit after a grid change: the fitted positions of every item, including any new
 * pages. If [stored] changed since [fitted] was computed, it is fitted again first.
 */
fun commitFitted(stored: Layout, fitted: FittedLayout): Layout =
    if (fitted.source == stored) fitted.layout else fit(stored, fitted.grid, fitted.dock).layout

/** Reading order of stored positions: row, then column; z and id break ties so the result is deterministic. */
private val READING_ORDER: Comparator<LayoutItem> = compareBy({ it.cell.y }, { it.cell.x }, { it.z }, { it.id })

private fun clampInto(cell: Cell, span: Span, grid: Grid): Cell =
    Cell(cell.x.coerceIn(0, grid.columns - span.w), cell.y.coerceIn(0, grid.rows - span.h))

private fun nearestFreeSlot(taken: BooleanArray, from: Int): Int? {
    val start = from.coerceIn(0, taken.size - 1)
    for (distance in 0 until taken.size) {
        val right = start + distance
        if (right < taken.size && !taken[right]) return right
        val left = start - distance
        if (left >= 0 && !taken[left]) return left
    }
    return null
}

private fun overflowPageId(source: Layout, index: Int, existing: Set<String>): String {
    val seed = source.pages.lastOrNull()?.id.orEmpty()
    var n = index
    while (true) {
        val id = UUID.nameUUIDFromBytes("pocketlauncher-fit:$seed:$n".toByteArray()).toString()
        if (id !in existing) return id
        n += 1000
    }
}
