package io.github.ninock.pocketlauncher.core.drag

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.addPage
import io.github.ninock.pocketlauncher.core.layout.addToFolder
import io.github.ninock.pocketlauncher.core.layout.addToStack
import io.github.ninock.pocketlauncher.core.layout.canStack
import io.github.ninock.pocketlauncher.core.layout.createFolder
import io.github.ninock.pocketlauncher.core.layout.dockPlace
import io.github.ninock.pocketlauncher.core.layout.moveTo
import io.github.ninock.pocketlauncher.core.layout.planMove
import io.github.ninock.pocketlauncher.core.layout.removeEmptyPages
import io.github.ninock.pocketlauncher.core.layout.removeItem
import kotlin.math.ceil
import kotlin.math.floor

/** How close to an icon's centre (in cells) a drop makes a folder instead of pushing the icon aside. */
const val MERGE_RADIUS = 0.35f

/**
 * How close to a large folder's centre, as a fraction of its width and height, an icon dropped on it joins it instead
 * of pushing it aside: most of its card, all but the rim and the corners.
 */
const val LARGE_FOLDER_JOIN_RADIUS = 0.4f

/**
 * How close to a widget's or a stack's centre, as a fraction of its width and height, a widget held over it for a
 * moment joins it in a stack instead of pushing it aside: its middle, away from the edges (L7).
 */
const val STACK_RADIUS = 0.3f

/** What dropping the dragged item right now would do (spec §5.1). */
sealed interface Drop {
    /** Make a folder of the icon [targetId] and the dragged one, where the icon stands. */
    data class Merge(val targetId: String) : Drop

    /** Add the dragged icon to folder [folderId]. */
    data class Join(val folderId: String) : Drop

    /** Add the dragged widget to the stack [targetId], or make a stack of it and the widget [targetId], where it stands. */
    data class Stack(val targetId: String) : Drop

    /** Move to [cell] of page [pageId]; whatever is in the way is pushed aside. */
    data class OnPage(val pageId: String, val cell: Cell) : Drop

    /** Onto a new page after the last one, at [cell]. */
    data class OnNewPage(val cell: Cell) : Drop

    /** Into dock slot [slot]; a taken slot shifts its neighbours toward the nearest gap. */
    data class InDock(val slot: Int) : Drop

    /** Into folder [folderId] at [rank] (a reorder when the item is already a member). */
    data class InFolder(val folderId: String, val rank: Int) : Drop

    /** Off home (the Remove target). */
    data object Remove : Drop

    /** Ask the system to uninstall the app (the Uninstall target); the layout is left alone. */
    data object Uninstall : Drop

    /** Nowhere it fits: the item goes back where it came from. */
    data object Nowhere : Drop
}

/**
 * Decides what dropping [dragged] (an item of [layout], or a new one, say from the drawer) at [centre] over [area]
 * would do:
 * - over an icon, within [mergeRadius] of its centre: make a folder ([Drop.Merge]), or over a folder, join it
 *   ([Drop.Join]); only apps and shortcuts merge, and only into 1×1 icons and folders; a large folder (2×2) is
 *   joined anywhere within [LARGE_FOLDER_JOIN_RADIUS] of its centre, and one of its own apps dropped back there keeps
 *   its place ([Drop.InFolder] at its own rank, which changes nothing);
 * - a widget held over the middle of a widget or a stack it can join ([held], timed by the caller from
 *   [stackCandidate]): add it to the stack, or make one ([Drop.Stack]);
 * - elsewhere on a page: move there, pushing ([Drop.OnPage]), when the page has room for it;
 * - in the dock: merge or join likewise, else take the slot ([Drop.InDock]) when the dock has room;
 * - in an open folder: the slot under the point ([Drop.InFolder]);
 * - the Remove and Uninstall targets; and [Drop.Nowhere] when nothing fits.
 */
fun resolveDrop(
    layout: Layout,
    dragged: LayoutItem,
    area: TargetArea?,
    centre: Point,
    mergeRadius: Float = MERGE_RADIUS,
    held: String? = null,
): Drop {
    area ?: return Drop.Nowhere
    val bounds = area.bounds
    return when (val target = area.target) {
        DropTarget.Remove -> if (layout.item(dragged.id) != null) Drop.Remove else Drop.Nowhere
        DropTarget.Uninstall -> Drop.Uninstall
        is DropTarget.FolderGrid -> {
            if (!dragged.isIcon || layout.item(target.folderId) == null) return Drop.Nowhere
            val members = layout.folderMembers(target.folderId)
            val slots = if (members.any { it.id == dragged.id }) members.size else members.size + 1
            Drop.InFolder(target.folderId, folderSlotAt(target, slots, centre))
        }
        is DropTarget.Dock -> {
            val dock = Grid(target.slots.coerceAtLeast(1), 1)
            val slot = cellAt(bounds, dock, centre).x
            val occupant = layout.dockItems().firstOrNull { it.cell.x == slot && it.id != dragged.id }
            mergeWith(dragged, occupant)?.takeIf { nearCentre(bounds, dock, Cell(slot, 0), centre, mergeRadius) }?.let { return it }
            if (dockPlace(layout, dragged, slot, DockSpec(target.slots)) != null) Drop.InDock(slot) else Drop.Nowhere
        }
        is DropTarget.Page -> {
            if (layout.page(target.pageId) == null) return Drop.Nowhere
            if (held != null && stackCandidate(layout, dragged, area, centre) == held) return Drop.Stack(held)
            val under = cellAt(bounds, target.grid, centre)
            if (dragged.span == Span.ONE) {
                val occupant = layout.itemsOnPage(target.pageId).firstOrNull { it.id != dragged.id && it.cell == under && it.span == Span.ONE }
                mergeWith(dragged, occupant)?.takeIf { nearCentre(bounds, target.grid, under, centre, mergeRadius) }?.let { return it }
                val large = layout.itemsOnPage(target.pageId).firstOrNull { it.id != dragged.id && it.kind == ItemKind.FOLDER && it.span != Span.ONE && it.covers(under) }
                if (large != null && dragged.isIcon && nearCentre(bounds, target.grid, large.cell, centre, LARGE_FOLDER_JOIN_RADIUS, large.span)) {
                    // One of its own apps dragged out of the card and dropped back on it stays where it was.
                    val own = layout.item(dragged.id)?.takeIf { it.container == Container.Folder(large.id) }
                    return if (own != null) Drop.InFolder(large.id, own.rank) else Drop.Join(large.id)
                }
            }
            val cell = cellForSpan(bounds, target.grid, dragged.span, centre)
            if (planMove(layout, dragged, target.pageId, cell, target.grid) != null) Drop.OnPage(target.pageId, cell) else Drop.Nowhere
        }
        is DropTarget.NewPage -> {
            if (dragged.span.w > target.grid.columns || dragged.span.h > target.grid.rows) return Drop.Nowhere
            Drop.OnNewPage(cellForSpan(bounds, target.grid, dragged.span, centre))
        }
    }
}

/**
 * The widget or stack under [centre] on a page that the widget [dragged] could join in a stack ([canStack]), when
 * [centre] is within [STACK_RADIUS] of its middle; null anywhere else. Where items overlap, the one drawn on top. The
 * caller times how long it stays the same, and passes it to [resolveDrop] as `held` once the hold is long enough.
 */
fun stackCandidate(layout: Layout, dragged: LayoutItem, area: TargetArea?, centre: Point): String? {
    val target = area?.target as? DropTarget.Page ?: return null
    if (dragged.kind != ItemKind.WIDGET) return null
    val under = cellAt(area.bounds, target.grid, centre)
    val item = layout.itemsOnPage(target.pageId).filter { it.id != dragged.id && it.showsWidget && it.covers(under) }.maxByOrNull { it.z }
    if (item == null || !canStack(item, dragged)) return null
    return item.id.takeIf { nearCentre(area.bounds, target.grid, item.cell, centre, STACK_RADIUS, item.span) }
}

private fun LayoutItem.covers(c: Cell): Boolean = c.x in cell.x until cell.x + span.w && c.y in cell.y until cell.y + span.h

/** Merge into [occupant] when both are icons, join it when it is a folder and the dragged item an icon; else null. */
private fun mergeWith(dragged: LayoutItem, occupant: LayoutItem?): Drop? = when {
    occupant == null || !dragged.isIcon -> null
    occupant.isIcon -> Drop.Merge(occupant.id)
    occupant.kind == ItemKind.FOLDER -> Drop.Join(occupant.id)
    else -> null
}

/**
 * The layout after dropping [dragged] as [drop] decides, written once, on drop: the transform the drag controller
 * passes to the layout store. Empty pages are removed afterwards, except those in [keepPages] (pages added in edit
 * mode) and never the last one. Null when the drop changes nothing or can't be done any more (the layout moved on);
 * the item then goes back where it came from. [newId] names a new folder, stack or page.
 *
 * [isNew] says [dragged] is a new item (an app from the drawer). A placed item that is no longer in [layout] (its app
 * was uninstalled while it was being dragged, say) is not written back: the drop is refused.
 */
fun applyDrop(
    layout: Layout,
    dragged: LayoutItem,
    drop: Drop,
    geometry: HomeGeometry,
    newId: () -> String,
    keepPages: Set<String> = emptySet(),
    isNew: Boolean = false,
): Layout? {
    if (!isNew && layout.item(dragged.id) == null) return null
    val next = when (drop) {
        is Drop.Merge -> createFolder(layout, drop.targetId, dragged, newId())
        is Drop.Join -> addToFolder(layout, drop.folderId, dragged)
        is Drop.Stack -> addToStack(layout, drop.targetId, dragged, newId())
        is Drop.OnPage -> moveTo(layout, dragged, drop.pageId, drop.cell, geometry.grid)
        is Drop.OnNewPage -> {
            val pageId = newId()
            moveTo(addPage(layout, pageId), dragged, pageId, drop.cell, geometry.grid)
        }
        is Drop.InDock -> dockPlace(layout, dragged, drop.slot, geometry.dock)
        is Drop.InFolder -> addToFolder(layout, drop.folderId, dragged, drop.rank)
        Drop.Remove -> if (layout.item(dragged.id) != null) removeItem(layout, dragged.id) else null
        Drop.Uninstall, Drop.Nowhere -> null
    } ?: return null
    return removeEmptyPages(next, keepPages)
}

/**
 * What a drag preview shows while hovering: the items that would move aside and where to ([cells], by item id, for
 * page and dock items; [ranks] for the members of a folder), and the icon, folder, widget or stack that would take the
 * dragged item ([highlight]). Worked out from the very transform the drop writes, so the preview and the outcome agree. The
 * dragged item itself is left out.
 */
data class DropPreview(val cells: Map<String, Cell>, val ranks: Map<String, Int>, val highlight: String?) {
    companion object {
        val NONE = DropPreview(emptyMap(), emptyMap(), null)
    }
}

fun previewDrop(layout: Layout, dragged: LayoutItem, drop: Drop, geometry: HomeGeometry, isNew: Boolean = false): DropPreview {
    val highlight = when (drop) {
        is Drop.Merge -> drop.targetId
        is Drop.Join -> drop.folderId
        is Drop.Stack -> drop.targetId
        else -> null
    }
    if (highlight != null) return DropPreview(emptyMap(), emptyMap(), highlight)
    val after = when (drop) {
        is Drop.OnPage, is Drop.InDock, is Drop.InFolder -> applyDrop(layout, dragged, drop, geometry, { PREVIEW_ID }, keepAll(layout), isNew)
        else -> null
    } ?: return DropPreview.NONE
    val cells = HashMap<String, Cell>()
    val ranks = HashMap<String, Int>()
    for (item in after.items) {
        if (item.id == dragged.id) continue
        val was = layout.item(item.id) ?: continue
        if (was.container != item.container) continue
        when (item.container) {
            is Container.Folder -> if (was.rank != item.rank) ranks[item.id] = item.rank
            else -> if (was.cell != item.cell) cells[item.id] = item.cell
        }
    }
    // The members of the folder being reordered all get their rank, so the grid can draw the gap.
    if (drop is Drop.InFolder) {
        for (member in after.folderMembers(drop.folderId)) if (member.id != dragged.id) ranks[member.id] = member.rank
    }
    return DropPreview(cells, ranks, null)
}

private fun keepAll(layout: Layout): Set<String> = layout.pages.mapTo(HashSet()) { it.id }

private const val PREVIEW_ID = "\u0000preview"

/**
 * How many columns an open folder of [count] apps uses: 2 up to 4 apps, 3 up to 9, then 4. The card stays compact for
 * small folders and never gets wider than a phone allows.
 */
fun folderColumns(count: Int): Int = when {
    count <= 4 -> 2
    count <= 9 -> 3
    else -> 4
}

/** Rows of an open folder of [count] apps. */
fun folderRows(count: Int): Int = ceil(count.coerceAtLeast(1) / folderColumns(count).toFloat()).toInt()

/** The slot (0 until [slots]) of an open folder's grid under [p], in reading order; clamped to the last slot. */
fun folderSlotAt(grid: DropTarget.FolderGrid, slots: Int, p: Point): Int {
    if (slots <= 1 || grid.slotWidth <= 0f || grid.slotHeight <= 0f) return 0
    val column = floor((p.x - grid.originX) / grid.slotWidth).toInt().coerceIn(0, grid.columns - 1)
    val row = floor((p.y - grid.originY) / grid.slotHeight).toInt().coerceAtLeast(0)
    return (row * grid.columns + column).coerceIn(0, slots - 1)
}
