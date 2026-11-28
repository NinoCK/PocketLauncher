package io.github.ninock.pocketlauncher.core.layout

/** The rows to write to turn one stored layout into another: only what changed. */
data class LayoutDiff(
    val upsertPages: List<Page>,
    val deletePageIds: List<String>,
    val upsertItems: List<LayoutItem>,
    val deleteItemIds: List<String>,
) {
    val isEmpty: Boolean
        get() = upsertPages.isEmpty() && deletePageIds.isEmpty() && upsertItems.isEmpty() && deleteItemIds.isEmpty()
}

/** Pages and items that are new or changed in [new], and the ids of those gone from it, compared by id. */
fun diff(old: Layout, new: Layout): LayoutDiff {
    val oldPages = old.pages.associateBy { it.id }
    val newPageIds = new.pages.mapTo(HashSet()) { it.id }
    val oldItems = old.items.associateBy { it.id }
    val newItemIds = new.items.mapTo(HashSet()) { it.id }
    return LayoutDiff(
        upsertPages = new.pages.filter { oldPages[it.id] != it },
        deletePageIds = old.pages.filter { it.id !in newPageIds }.map { it.id },
        upsertItems = new.items.filter { oldItems[it.id] != it },
        deleteItemIds = old.items.filter { it.id !in newItemIds }.map { it.id },
    )
}
