package io.github.ninock.pocketlauncher.core.layout

/**
 * Puts [item] (new, or already in the layout) into dock slot [slot]. When the slot is taken, the items between it and
 * the nearest empty slot shift one step toward that empty slot (ties shift right). Null for widgets and large folders
 * (2×2 items, like widgets, don't go in the dock), a slot outside [dock], or a full dock.
 */
fun dockPlace(layout: Layout, item: LayoutItem, slot: Int, dock: DockSpec): Layout? {
    if (item.kind == ItemKind.WIDGET || item.folderStyle.isLarge || slot !in 0 until dock.slots) return null
    val base = detach(layout, item.id)
    val bySlot = arrayOfNulls<String>(dock.slots)
    for (docked in base.dockItems()) {
        if (docked.cell.x in 0 until dock.slots && bySlot[docked.cell.x] == null) bySlot[docked.cell.x] = docked.id
    }
    val newSlots = HashMap<String, Int>()
    if (bySlot[slot] != null) {
        val empty = nearestEmptySlot(bySlot, slot) ?: return null
        val step = if (empty > slot) 1 else -1
        var s = empty
        while (s != slot) {
            val from = s - step
            bySlot[from]?.let { newSlots[it] = s }
            s = from
        }
    }
    val items = base.items.map { other -> newSlots[other.id]?.let { other.copy(cell = Cell(it, 0)) } ?: other }
    return base.copy(items = items + item.copy(container = Container.Dock, cell = Cell(slot, 0), span = Span.ONE, rank = 0))
}

/** Moves the docked or placed item [itemId] to dock slot [slot]; see [dockPlace]. Null when the item is missing. */
fun dockMove(layout: Layout, itemId: String, slot: Int, dock: DockSpec): Layout? {
    val item = layout.item(itemId) ?: return null
    return dockPlace(layout, item, slot, dock)
}

/** Deletes [itemId] from the dock; anything not in the dock is left alone. */
fun dockRemove(layout: Layout, itemId: String): Layout =
    if (layout.item(itemId)?.container == Container.Dock) removeItem(layout, itemId) else layout

private fun nearestEmptySlot(bySlot: Array<String?>, from: Int): Int? {
    for (distance in 1 until bySlot.size) {
        val right = from + distance
        if (right < bySlot.size && bySlot[right] == null) return right
        val left = from - distance
        if (left >= 0 && bySlot[left] == null) return left
    }
    return null
}
