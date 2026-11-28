package io.github.ninock.pocketlauncher.core.layout

import io.github.ninock.pocketlauncher.core.apps.AppKey
import kotlin.math.roundToInt

/**
 * The first-run layout: one page holding [pageApps] in reading order from the top left, and [dockApps] spread evenly
 * across the dock (4 apps in 5 slots take slots 0, 1, 3, 4). Each app appears once, dock first; extras that don't
 * fit are left out.
 */
fun defaultLayout(dockApps: List<AppKey>, pageApps: List<AppKey>, geometry: HomeGeometry, newId: () -> String): Layout {
    val seen = HashSet<AppKey>()
    val dock = dockApps.filter { seen.add(it) }.take(geometry.dock.slots)
    val page = pageApps.filter { seen.add(it) }.take(geometry.grid.columns * geometry.grid.rows)
    val pageId = newId()
    val items = ArrayList<LayoutItem>()
    dock.forEachIndexed { i, key ->
        items += LayoutItem(newId(), ItemKind.APP, Container.Dock, Cell(spreadSlot(i, dock.size, geometry.dock.slots), 0), target = ItemTarget.app(key))
    }
    page.forEachIndexed { i, key ->
        val cell = Cell(i % geometry.grid.columns, i / geometry.grid.columns)
        items += LayoutItem(newId(), ItemKind.APP, Container.Page(pageId), cell, target = ItemTarget.app(key))
    }
    return Layout(listOf(Page(pageId, 0)), items)
}

/** Slot for item [index] of [count] spread across [slots]: ends first, one item in the middle. */
internal fun spreadSlot(index: Int, count: Int, slots: Int): Int = when {
    count >= slots -> index
    count == 1 -> (slots - 1) / 2
    else -> (index * (slots - 1).toDouble() / (count - 1)).roundToInt()
}
