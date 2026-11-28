package io.github.ninock.pocketlauncher.core.layout

/**
 * Makes a folder where [targetId] stands, holding the target first and [dropped] second.
 * [dropped] may be a new item or one already in the layout (it is moved). The folder takes the target's container
 * and cell. Null when either item isn't an app or shortcut, the target is missing or already inside a folder, or
 * both are the same item.
 */
fun createFolder(layout: Layout, targetId: String, dropped: LayoutItem, folderId: String, label: String? = null): Layout? {
    if (dropped.id == targetId || !dropped.isIcon) return null
    val base = detach(layout, dropped.id)
    val target = base.item(targetId) ?: return null
    if (!target.isIcon || target.container is Container.Folder) return null
    val inside = Container.Folder(folderId)
    val folder = LayoutItem(
        id = folderId,
        kind = ItemKind.FOLDER,
        container = target.container,
        cell = target.cell,
        span = Span.ONE,
        z = target.z,
        label = label,
    )
    val items = base.items.map { if (it.id == targetId) it.copy(container = inside, cell = Cell.ORIGIN, span = Span.ONE, rank = 0) else it }
    return base.copy(items = items + folder + dropped.copy(container = inside, cell = Cell.ORIGIN, span = Span.ONE, rank = 1))
}

/**
 * Puts [item] into folder [folderId] at [rank] (the end when null). [item] may be new, elsewhere in the layout, or
 * already in this folder (then this is a reorder). Null when the folder is missing or [item] isn't an app or shortcut.
 */
fun addToFolder(layout: Layout, folderId: String, item: LayoutItem, rank: Int? = null): Layout? {
    val folder = layout.item(folderId)
    if (folder == null || folder.kind != ItemKind.FOLDER || !item.isIcon) return null
    val existing = layout.item(item.id)
    if ((existing?.container as? Container.Folder)?.folderId == folderId) {
        return reorderInFolder(layout, folderId, item.id, rank ?: Int.MAX_VALUE)
    }
    val base = detach(layout, item.id)
    if (base.item(folderId) == null) return null
    val members = base.folderMembers(folderId)
    val at = (rank ?: members.size).coerceIn(0, members.size)
    val placed = item.copy(container = Container.Folder(folderId), cell = Cell.ORIGIN, span = Span.ONE)
    val ordered = members.toMutableList().apply { add(at, placed) }
    return withRanks(base.copy(items = base.items + placed), ordered)
}

/** Deletes [itemId] from folder [folderId]. A folder left with one item turns back into that item; an empty one goes. */
fun removeFromFolder(layout: Layout, folderId: String, itemId: String): Layout {
    val item = layout.item(itemId) ?: return layout
    if ((item.container as? Container.Folder)?.folderId != folderId) return layout
    return normalizeFolder(layout.copy(items = layout.items.filter { it.id != itemId }), folderId)
}

/** Moves member [itemId] to [toRank] inside folder [folderId] (clamped to the member count). */
fun reorderInFolder(layout: Layout, folderId: String, itemId: String, toRank: Int): Layout {
    val members = layout.folderMembers(folderId).toMutableList()
    val from = members.indexOfFirst { it.id == itemId }
    if (from < 0) return layout
    val moving = members.removeAt(from)
    members.add(toRank.coerceIn(0, members.size), moving)
    return withRanks(layout, members)
}

/**
 * Enforces the folder rules everywhere: a folder with one member turns into that member (at the folder's place), an
 * empty folder is removed, and member ranks run 0, 1, 2…
 */
fun normalizeFolders(layout: Layout): Layout =
    layout.items.filter { it.kind == ItemKind.FOLDER }.fold(layout) { acc, folder -> normalizeFolder(acc, folder.id) }

internal fun normalizeFolder(layout: Layout, folderId: String): Layout {
    val folder = layout.item(folderId) ?: return layout
    if (folder.kind != ItemKind.FOLDER) return layout
    val members = layout.folderMembers(folderId)
    return when (members.size) {
        0 -> layout.copy(items = layout.items.filter { it.id != folderId })
        1 -> {
            val last = members.single()
            val promoted = last.copy(container = folder.container, cell = folder.cell, span = Span.ONE, rank = 0, z = folder.z)
            layout.copy(items = layout.items.mapNotNull { if (it.id == folderId) null else if (it.id == last.id) promoted else it })
        }
        else -> withRanks(layout, members)
    }
}

/** Gives [ordered] (all members of one folder) ranks 0, 1, 2… in that order. */
private fun withRanks(layout: Layout, ordered: List<LayoutItem>): Layout {
    val ranks = ordered.withIndex().associate { (i, item) -> item.id to i }
    return layout.copy(
        items = layout.items.map { item ->
            val rank = ranks[item.id]
            if (rank == null || rank == item.rank) item else item.copy(rank = rank)
        },
    )
}
