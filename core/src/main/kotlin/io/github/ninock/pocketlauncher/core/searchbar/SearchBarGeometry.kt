package io.github.ninock.pocketlauncher.core.searchbar

import io.github.ninock.pocketlauncher.core.home.PagePoint

/*
 * Where home's column puts the search bar's slot (batch I, change 2). The slot is the same height wherever it is, and
 * home's grid already counts it (with the page dots and the dock) whether the bar is at the top, at the bottom or
 * hidden, so moving the bar never changes the grid: the pages only move down by the slot's height, or up into it.
 * Edit mode's bar takes the search bar's place, so what makes room for a tall edit bar follows the bar too.
 */

/** The search bar's slot above the pages and below the dock, in px: one of them is the slot, the other 0. */
data class BarSlots(val above: Float, val below: Float)

/** The slot ([slot] px tall) at [position], or nowhere while the bar isn't [shown]. */
fun barSlots(position: SearchBarPosition, shown: Boolean, slot: Float): BarSlots = when {
    !shown -> BarSlots(0f, 0f)
    position == SearchBarPosition.TOP -> BarSlots(above = slot, below = 0f)
    else -> BarSlots(above = 0f, below = slot)
}

/**
 * Where edit mode's bar stands: in the search bar's place, at the top or the bottom; at the bottom, below the dock,
 * while the search bar is hidden.
 */
fun editBarPosition(position: SearchBarPosition, shown: Boolean): SearchBarPosition = if (shown) position else SearchBarPosition.BOTTOM

/**
 * How far a drag moves the pages' top edge down so the Remove and Uninstall targets at the top never cover the first
 * row: [clearance] px below the top inset, less what the search bar's slot already puts between them (at the top,
 * [slot] px tall, the slot alone is usually enough).
 */
fun dragClearance(position: SearchBarPosition, shown: Boolean, slot: Float, clearance: Float): Float =
    (clearance - barSlots(position, shown, slot).above).coerceAtLeast(0f)

/**
 * What makes room for edit mode's bar when it stands [overflow] px taller than its slot, at edit progress [progress]:
 * at the bottom the page dots and the dock rise by it ([dockLift]); at the top the bar hangs down by it ([hang]),
 * over the pages' top. Both grow with the progress (never past it, nor below 0).
 */
data class EditBarRoom(val dockLift: Float, val hang: Float)

fun editBarRoom(at: SearchBarPosition, overflow: Float, progress: Float): EditBarRoom {
    val room = overflow.coerceAtLeast(0f) * progress.coerceAtLeast(0f)
    return if (at == SearchBarPosition.TOP) EditBarRoom(dockLift = 0f, hang = room) else EditBarRoom(dockLift = room, hang = 0f)
}

/**
 * How far down the pages move, [height] px tall and drawn at [scale] about [origin], so that an edit bar hanging [hang]
 * px below its slot at the top never reaches their top edge: the mirror of `pagesRaise`. Zero while their own shrink
 * leaves room enough, as it does on most phones.
 */
fun pagesDrop(scale: Float, origin: PagePoint, height: Float, hang: Float): Float {
    val topShift = (1f - scale) * origin.y.coerceIn(0f, 1f) * height
    return (hang - topShift).coerceAtLeast(0f)
}
