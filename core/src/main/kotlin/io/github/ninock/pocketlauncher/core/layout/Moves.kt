package io.github.ninock.pocketlauncher.core.layout

/*
 * Moves without a drag: the accessible alternative to dragging (custom accessibility actions on each icon), and
 * placing things from a menu or a pin request. Each places the item in the first free spot, in reading order.
 */

/**
 * Moves the item [itemId] to page index [pageIndex]: the first free cell there, else on a later page, else on a new
 * page [newPageId] at the end. An index past the last page means a new page. Pages left empty go (never the last).
 * Null when the item is missing or can't fit even an empty page.
 */
fun moveToPage(layout: Layout, itemId: String, pageIndex: Int, grid: Grid, newPageId: () -> String): Layout? {
    val item = layout.item(itemId) ?: return null
    if (pageIndex in layout.pages.indices && layout.itemsOnPage(layout.pages[pageIndex].id).any { it.id == itemId }) return null
    val moved = placeFirstFree(layout, item, grid, pageIndex.coerceAtLeast(0), newPageId) ?: return null
    return removeEmptyPages(moved, keep = setOfNotNull(moved.item(itemId)?.let { (it.container as? Container.Page)?.pageId }))
}

/**
 * Moves the item [itemId] into the first free dock slot. Null when it is missing, a widget, a stack or a large folder,
 * or the dock is full.
 */
fun moveToDock(layout: Layout, itemId: String, dock: DockSpec): Layout? {
    val item = layout.item(itemId) ?: return null
    if (item.container == Container.Dock) return null
    val taken = layout.dockItems().mapTo(HashSet()) { it.cell.x }
    val slot = (0 until dock.slots).firstOrNull { it !in taken } ?: return null
    return dockPlace(layout, item, slot, dock)?.let { removeEmptyPages(it) }
}

/**
 * Places a new [item] on page index [pageIndex] at its first free cell, else a later page, else a new page: where a
 * shortcut pinned from a menu or a pin request goes. Null when it can't fit even an empty page.
 */
fun placeOnPage(layout: Layout, item: LayoutItem, pageIndex: Int, grid: Grid, newPageId: () -> String): Layout? =
    placeFirstFree(layout, item, grid, pageIndex.coerceIn(0, layout.pages.size), newPageId)
