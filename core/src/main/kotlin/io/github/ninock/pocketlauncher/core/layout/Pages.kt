package io.github.ninock.pocketlauncher.core.layout

/** Inserts an empty page [pageId] at [index] (the end by default, clamped). Positions are renumbered. */
fun addPage(layout: Layout, pageId: String, index: Int = layout.pages.size): Layout {
    require(layout.page(pageId) == null) { "Page $pageId already exists" }
    val pages = layout.pages.toMutableList()
    pages.add(index.coerceIn(0, pages.size), Page(pageId, 0))
    return layout.copy(pages = pages.renumbered())
}

/**
 * Removes every page that holds no items, except those in [keep] (for example the page under a drag). The last
 * remaining page is never removed: if every page is empty, the first one stays.
 */
fun removeEmptyPages(layout: Layout, keep: Set<String> = emptySet()): Layout {
    val used = layout.items.mapNotNullTo(HashSet()) { (it.container as? Container.Page)?.pageId }
    var pages = layout.pages.filter { it.id in used || it.id in keep }
    if (pages.isEmpty() && layout.pages.isNotEmpty()) pages = listOf(layout.pages.first())
    if (pages.size == layout.pages.size) return layout
    return layout.copy(pages = pages.renumbered())
}

/** Removes page [pageId] with everything on it, folder members included. The last page is never removed. */
fun removePage(layout: Layout, pageId: String): Layout {
    if (layout.page(pageId) == null || layout.pages.size <= 1) return layout
    val onPage = layout.itemsOnPage(pageId)
    val folders = onPage.filter { it.kind == ItemKind.FOLDER }.mapTo(HashSet()) { it.id }
    val gone = onPage.mapTo(HashSet()) { it.id }
    val items = layout.items.filter { it.id !in gone && (it.container as? Container.Folder)?.folderId !in folders }
    return Layout(layout.pages.filter { it.id != pageId }.renumbered(), items)
}

/** Sets positions to 0, 1, 2… in list order. */
internal fun List<Page>.renumbered(): List<Page> =
    mapIndexed { i, page -> if (page.position == i) page else page.copy(position = i) }
