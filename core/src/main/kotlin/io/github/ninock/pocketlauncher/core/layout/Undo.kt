package io.github.ninock.pocketlauncher.core.layout

/**
 * Undoes a removal: the edit took the layout from [before] to [after], and the layout is now [current].
 * - When nothing happened in between ([current] is [after]), this is exactly [before].
 * - Otherwise the removed items are put back into [current] as well as they fit: a page or dock item where it stood
 *   if that is still free, else the first free spot from its page on (a new page [newPageId] when every page is
 *   full); a removed folder or stack with its members; a folder or stack member into its folder or stack when that
 *   still exists, else on a page. A folder or stack that dissolved because of the removal (its last other app or
 *   widget took its place) is made again around it, if it hasn't been moved since. Other items in [current] are left
 *   alone, and the folder and stack rules hold after.
 *
 * Null when there is nothing to put back.
 */
fun undoRemoval(before: Layout, after: Layout, current: Layout, grid: Grid, dock: DockSpec, newPageId: () -> String): Layout? {
    if (current == after) return before.takeIf { it != after }
    val gone = before.items.filter { after.item(it.id) == null && current.item(it.id) == null }
    if (gone.isEmpty()) return null
    val goneIds = gone.mapTo(HashSet()) { it.id }
    var out = current
    // Top-level items first (a folder or stack before its members), in reading order.
    for (item in gone.filter { it.container.ownerId == null }) {
        // Members the removal pushed out of this folder or stack (it dissolved into them) and nobody moved since go back in.
        val members = membersOf(before, item)
        val promoted = members.filter { member ->
            val now = out.item(member.id)
            now != null && now == after.item(member.id) && now.container != member.container
        }
        val vacated = out.copy(items = out.items.filter { other -> promoted.none { it.id == other.id } })
        out = putBack(vacated, item, before, grid, dock, newPageId) ?: continue
        val back = members.filter { (it.id in goneIds || promoted.any { p -> p.id == it.id }) && out.item(it.id) == null }
        out = out.copy(items = out.items + back)
    }
    for (member in gone.filter { it.container.ownerId != null }) {
        if (out.item(member.id) != null) continue
        out = when (val c = member.container) {
            is Container.Folder -> if (out.item(c.folderId)?.kind == ItemKind.FOLDER) addToFolder(out, c.folderId, member, member.rank) else null
            is Container.Stack -> if (out.item(c.stackId)?.kind == ItemKind.STACK) inStack(out, c.stackId, member) else null
            is Container.Page, Container.Dock -> null
        } ?: placeFirstFree(out, member.copy(container = Container.Page(""), rank = 0), grid, newPageId = newPageId) ?: out
    }
    // Whatever could be put back, a folder or stack never ends with a single member (or none).
    return normalizeStacks(normalizeFolders(out)).takeIf { it != current }
}

/** The members of [item] in [layout] when it is a folder or a stack; none otherwise. */
private fun membersOf(layout: Layout, item: LayoutItem): List<LayoutItem> = when (item.kind) {
    ItemKind.FOLDER -> layout.folderMembers(item.id)
    ItemKind.STACK -> layout.stackMembers(item.id)
    ItemKind.APP, ItemKind.SHORTCUT, ItemKind.WIDGET -> emptyList()
}

/** [member] back in stack [stackId] at its old rank, with the stack's span. */
private fun inStack(layout: Layout, stackId: String, member: LayoutItem): Layout {
    val placed = layout.copy(items = layout.items + member)
    return normalizeStack(reorderInStack(placed, stackId, member.id, member.rank), stackId)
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
        is Container.Folder, is Container.Stack -> return null
    }
}
