package io.github.ninock.pocketlauncher.core.layout

/**
 * Undoes a removal: the edit took the layout from [before] to [after], and the layout is now [current].
 * - When nothing happened in between ([current] is [after]), this is exactly [before].
 * - Otherwise the removed items are put back into [current] as well as they fit: a page or dock item where it stood
 *   if that is still free, else the first free spot from its page on (a new page [newPageId] when every page is
 *   full); a removed folder with its members; a folder member into its folder when that still exists, else on a page.
 *   Items still in [current] are left alone.
 *
 * Null when there is nothing to put back.
 */
fun undoRemoval(before: Layout, after: Layout, current: Layout, grid: Grid, dock: DockSpec, newPageId: () -> String): Layout? {
    if (current == after) return before.takeIf { it != after }
    val gone = before.items.filter { after.item(it.id) == null && current.item(it.id) == null }
    if (gone.isEmpty()) return null
    val goneIds = gone.mapTo(HashSet()) { it.id }
    var out = current
    // Top-level items first (a folder before its members), in reading order.
    for (item in gone.filter { it.container !is Container.Folder }) {
        out = putBack(out, item, before, grid, dock, newPageId) ?: continue
        if (item.kind == ItemKind.FOLDER) {
            out = out.copy(items = out.items + before.folderMembers(item.id).filter { it.id in goneIds && out.item(it.id) == null })
        }
    }
    for (member in gone.filter { it.container is Container.Folder }) {
        if (out.item(member.id) != null) continue
        val folderId = (member.container as Container.Folder).folderId
        out = if (out.item(folderId)?.kind == ItemKind.FOLDER) {
            addToFolder(out, folderId, member, member.rank) ?: out
        } else {
            placeFirstFree(out, member.copy(container = Container.Page(""), rank = 0), grid, newPageId = newPageId) ?: out
        }
    }
    return out.takeIf { it != current }
}

private fun putBack(layout: Layout, item: LayoutItem, before: Layout, grid: Grid, dock: DockSpec, newPageId: () -> String): Layout? {
    when (val container = item.container) {
        is Container.Page -> {
            placeAt(layout, item, container.pageId, item.cell, grid)?.let { return it }
            val from = layout.pageIndex(container.pageId).takeIf { it >= 0 } ?: before.pageIndex(container.pageId).coerceAtLeast(0)
            return placeFirstFree(layout, item, grid, from, newPageId)
        }
        Container.Dock -> {
            val taken = layout.dockItems().mapTo(HashSet()) { it.cell.x }
            val slot = if (item.cell.x in 0 until dock.slots && item.cell.x !in taken) item.cell.x else (0 until dock.slots).firstOrNull { it !in taken }
            if (slot != null) return dockPlace(layout, item, slot, dock)
            return placeFirstFree(layout, item.copy(container = Container.Page("")), grid, newPageId = newPageId)
        }
        is Container.Folder -> return null
    }
}
