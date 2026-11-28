package io.github.ninock.pocketlauncher.core.layout

/**
 * Deletes [itemId]. Deleting a folder deletes its members too; deleting a folder member applies the folder rules
 * (a folder left with one app turns back into that app).
 */
fun removeItem(layout: Layout, itemId: String): Layout {
    val item = layout.item(itemId) ?: return layout
    if (item.kind == ItemKind.FOLDER) {
        return layout.copy(items = layout.items.filter { it.id != itemId && (it.container as? Container.Folder)?.folderId != itemId })
    }
    return detach(layout, itemId)
}

/**
 * Deletes every app, shortcut and widget of [packageName] in the profile [userSerial], then applies the folder rules.
 * Call this only once the package is confirmed uninstalled for that profile (spec §6.4).
 */
fun removePackage(layout: Layout, packageName: String, userSerial: Long): Layout {
    val gone = layout.items.filter {
        it.kind != ItemKind.FOLDER && it.target.ownerPackage == packageName && it.target.userSerial == userSerial
    }
    if (gone.isEmpty()) return layout
    val ids = gone.mapTo(HashSet()) { it.id }
    val folders = gone.mapNotNullTo(HashSet()) { (it.container as? Container.Folder)?.folderId }
    return folders.fold(layout.copy(items = layout.items.filter { it.id !in ids })) { acc, folderId -> normalizeFolder(acc, folderId) }
}

/**
 * Takes the row [id] out of the layout, without its folder members if it is a folder (they keep pointing at it, so it
 * can be put back), and applies the folder rules to the folder it left, if any. The first step of every move.
 */
internal fun detach(layout: Layout, id: String): Layout {
    val item = layout.item(id) ?: return layout
    val without = layout.copy(items = layout.items.filter { it.id != id })
    val folderId = (item.container as? Container.Folder)?.folderId ?: return without
    return normalizeFolder(without, folderId)
}
