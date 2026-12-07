package io.github.ninock.pocketlauncher.core.layout

/**
 * Deletes [itemId]. Deleting a folder or a stack deletes its members too; deleting a folder or stack member applies
 * the folder or stack rules (a folder left with one app turns back into that app, a stack likewise).
 */
fun removeItem(layout: Layout, itemId: String): Layout {
    val item = layout.item(itemId) ?: return layout
    if (item.kind == ItemKind.FOLDER || item.kind == ItemKind.STACK) {
        return layout.copy(items = layout.items.filter { it.id != itemId && it.container.ownerId != itemId })
    }
    return detach(layout, itemId)
}

/**
 * Deletes every app, shortcut and widget of [packageName] in the profile [userSerial] (stack members included), then
 * applies the folder and stack rules.
 * Call this only once the package is confirmed uninstalled for that profile (spec §6.4).
 */
fun removePackage(layout: Layout, packageName: String, userSerial: Long): Layout {
    val gone = layout.items.filter {
        it.kind != ItemKind.FOLDER && it.target.ownerPackage == packageName && it.target.userSerial == userSerial
    }
    if (gone.isEmpty()) return layout
    val ids = gone.mapTo(HashSet()) { it.id }
    val folders = gone.mapNotNullTo(HashSet()) { (it.container as? Container.Folder)?.folderId }
    val stacks = gone.mapNotNullTo(HashSet()) { (it.container as? Container.Stack)?.stackId }
    val folded = folders.fold(layout.copy(items = layout.items.filter { it.id !in ids })) { acc, folderId -> normalizeFolder(acc, folderId) }
    return stacks.fold(folded) { acc, stackId -> normalizeStack(acc, stackId) }
}

/**
 * Takes the row [id] out of the layout, without its members if it is a folder or a stack (they keep pointing at it, so
 * it can be put back), and applies the folder or stack rules to the folder or stack it left, if any. The first step of
 * every move.
 */
internal fun detach(layout: Layout, id: String): Layout {
    val item = layout.item(id) ?: return layout
    val without = layout.copy(items = layout.items.filter { it.id != id })
    return when (val c = item.container) {
        is Container.Folder -> normalizeFolder(without, c.folderId)
        is Container.Stack -> normalizeStack(without, c.stackId)
        is Container.Page, Container.Dock -> without
    }
}

/** The folder or stack this container is inside of, by id; null on a page or in the dock. */
internal val Container.ownerId: String?
    get() = when (this) {
        is Container.Folder -> folderId
        is Container.Stack -> stackId
        is Container.Page, Container.Dock -> null
    }
