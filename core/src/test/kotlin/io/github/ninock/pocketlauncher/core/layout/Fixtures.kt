package io.github.ninock.pocketlauncher.core.layout

import io.github.ninock.pocketlauncher.core.apps.AppKey

internal fun key(name: String, serial: Long = 0) = AppKey("pkg.$name", "pkg.$name.Main", serial)

internal fun app(id: String, page: String = "p1", x: Int = 0, y: Int = 0, serial: Long = 0) =
    LayoutItem(id, ItemKind.APP, Container.Page(page), Cell(x, y), target = ItemTarget.app(key(id, serial)))

internal fun docked(id: String, slot: Int) =
    LayoutItem(id, ItemKind.APP, Container.Dock, Cell(slot, 0), target = ItemTarget.app(key(id)))

internal fun member(id: String, folder: String, rank: Int) =
    LayoutItem(id, ItemKind.APP, Container.Folder(folder), rank = rank, target = ItemTarget.app(key(id)))

internal fun folder(id: String, page: String = "p1", x: Int = 0, y: Int = 0, label: String? = null) =
    LayoutItem(id, ItemKind.FOLDER, Container.Page(page), Cell(x, y), label = label)

internal fun widget(id: String, page: String = "p1", x: Int = 0, y: Int = 0, w: Int, h: Int, min: Span? = null) =
    LayoutItem(
        id,
        ItemKind.WIDGET,
        Container.Page(page),
        Cell(x, y),
        Span(w, h),
        target = ItemTarget.widget(7, "pkg.$id/pkg.$id.Provider", 0, min),
    )

internal fun pages(vararg ids: String) = ids.mapIndexed { i, id -> Page(id, i) }

internal fun layout(vararg items: LayoutItem, pageIds: List<String> = listOf("p1")) = Layout(pages(*pageIds.toTypedArray()), items.toList())

/** The cell of [id] in [layout]; fails when it is missing. */
internal fun Layout.cellOf(id: String): Cell = requireNotNull(item(id)) { "no item $id" }.cell

internal fun Layout.pageOf(id: String): String? = (item(id)?.container as? Container.Page)?.pageId

internal val G4x4 = Grid(4, 4)

/** A page [page] completely filled with 1×1 apps named "<prefix>x,y". */
internal fun fullPage(grid: Grid, page: String = "p1", prefix: String = "f"): List<LayoutItem> =
    (0 until grid.rows).flatMap { y -> (0 until grid.columns).map { x -> app("$prefix$x,$y", page, x, y) } }

/** Every item placed on a page lies inside [grid] and no two overlap. */
internal fun Layout.assertValidOn(grid: Grid) {
    for (page in pages) {
        val occupancy = Occupancy(grid)
        for (item in itemsOnPage(page.id)) {
            check(occupancy.isFree(item.cell, item.span)) { "$item overlaps or pokes out on page ${page.id}" }
            occupancy.mark(item.id, item.cell, item.span)
        }
    }
}

internal class Ids(private val prefix: String = "n") : () -> String {
    private var next = 0
    override fun invoke(): String = "$prefix${next++}"
}
