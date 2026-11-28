package io.github.ninock.pocketlauncher.core.layout

/**
 * The outcome of planning a move: the moved item lands at [cell] on [pageId], and each item in [displaced] moves to
 * its new cell. [cell] differs from the asked-for cell only when nothing could be pushed aside and the item took the
 * nearest free cell instead. A drag preview can animate [displaced] without touching the layout.
 */
data class MovePlan(
    val pageId: String,
    val cell: Cell,
    val displaced: Map<String, Cell>,
    /** Where each displaced item stood when the plan was made, so a plan gone stale can be told apart. */
    val from: Map<String, Cell> = emptyMap(),
)

/** One of the four directions a push cascade moves blockers in. */
enum class PushDirection(internal val dx: Int, internal val dy: Int) { RIGHT(1, 0), LEFT(-1, 0), DOWN(0, 1), UP(0, -1) }

/**
 * Plans moving [item] (new, or already in the layout) to [cell] on page [pageId]:
 * 1. if the target is free, it just goes there;
 * 2. otherwise the items in the way are pushed aside in one direction, cascading through whatever they hit — tried in
 *    the direction the blockers already sit (ties: right, left, down, up);
 * 3. if no direction works, each blocker moves to its own nearest free cell;
 * 4. if that fails too, [item] takes the free cell nearest the target instead.
 *
 * A target that pokes out of [grid] is pulled back inside first. Null when the page is missing, [item] is bigger than
 * the grid, or the page has no room at all.
 */
fun planMove(layout: Layout, item: LayoutItem, pageId: String, cell: Cell, grid: Grid): MovePlan? {
    val base = detach(layout, item.id)
    if (base.page(pageId) == null) return null
    val span = item.span
    if (span.w > grid.columns || span.h > grid.rows) return null
    val target = CellRect(
        cell.x.coerceIn(0, grid.columns - span.w),
        cell.y.coerceIn(0, grid.rows - span.h),
        span.w,
        span.h,
    )
    val others = base.itemsOnPage(pageId)
    val blockers = others.filter { it.rect().overlaps(target) }
    if (blockers.isEmpty()) return MovePlan(pageId, target.cell, emptyMap())

    for (direction in pushOrder(target, blockers)) {
        val pushed = push(others, target, blockers, direction, grid) ?: continue
        return MovePlan(pageId, target.cell, pushed, origins(others, pushed))
    }
    relocate(others, target, blockers, grid)?.let { return MovePlan(pageId, target.cell, it, origins(others, it)) }

    val occupancy = Occupancy(grid).apply { others.forEach { mark(it.id, it.cell, it.span) } }
    val nearest = nearestFreeCell(occupancy, target.cell, span) ?: return null
    return MovePlan(pageId, nearest, emptyMap())
}

/** Applies [planMove]: [item] lands as planned and the displaced items move. Null when the plan is null. */
fun moveTo(layout: Layout, item: LayoutItem, pageId: String, cell: Cell, grid: Grid): Layout? {
    val plan = planMove(layout, item, pageId, cell, grid) ?: return null
    return writePlan(layout, item, plan)
}

/**
 * Writes [plan] (for example the one a drag preview showed) into [layout]. A plan is only valid for the layout it was
 * made from; when [layout] has moved on (a displaced item is gone or elsewhere, or the result would overlap or poke
 * out of [grid]), the move is planned again with [moveTo] instead. Null when even that finds no room.
 */
fun applyMove(layout: Layout, item: LayoutItem, plan: MovePlan, grid: Grid): Layout? {
    val result = writePlan(layout, item, plan)
    return if (planStillFits(layout, result, item, plan, grid)) result else moveTo(layout, item, plan.pageId, plan.cell, grid)
}

private fun writePlan(layout: Layout, item: LayoutItem, plan: MovePlan): Layout {
    val base = detach(layout, item.id)
    val moved = base.items.map { other -> plan.displaced[other.id]?.let { other.copy(cell = it) } ?: other }
    return base.copy(items = moved + item.copy(container = Container.Page(plan.pageId), cell = plan.cell, rank = 0))
}

/**
 * True when every displaced item is still on the plan's page, in the cell it stood in when the plan was made, and the
 * page holds no overlap involving what moved.
 */
private fun planStillFits(before: Layout, after: Layout, item: LayoutItem, plan: MovePlan, grid: Grid): Boolean {
    if (before.page(plan.pageId) == null) return false
    val page = Container.Page(plan.pageId)
    if (plan.displaced.keys.any { before.item(it)?.container != page }) return false
    // A displaced item that moved to another cell of the same page since: the plan no longer describes this page.
    if (plan.displaced.keys.any { before.item(it)?.cell != plan.from[it] }) return false
    val moved = plan.displaced.keys + item.id
    val onPage = after.itemsOnPage(plan.pageId)
    for (a in onPage.filter { it.id in moved }) {
        if (!a.rect().within(grid)) return false
        if (onPage.any { b -> b.id != a.id && b.rect().overlaps(a.rect()) }) return false
    }
    return true
}

/** The cells the items in [moved] stand in before the move. */
private fun origins(others: List<LayoutItem>, moved: Map<String, Cell>): Map<String, Cell> =
    others.filter { it.id in moved }.associate { it.id to it.cell }

/** Directions in which the blockers already lie relative to the target come first. */
private fun pushOrder(target: CellRect, blockers: List<LayoutItem>): List<PushDirection> {
    val cx = blockers.sumOf { it.cell.x * 2.0 + it.span.w } / blockers.size - (target.x * 2.0 + target.w)
    val cy = blockers.sumOf { it.cell.y * 2.0 + it.span.h } / blockers.size - (target.y * 2.0 + target.h)
    // "+ 0.0" turns -0.0 into 0.0: Double ordering puts -0.0 below 0.0, which would break the ties.
    val score = mapOf(
        PushDirection.RIGHT to cx + 0.0,
        PushDirection.LEFT to -cx + 0.0,
        PushDirection.DOWN to cy + 0.0,
        PushDirection.UP to -cy + 0.0,
    )
    // sortedByDescending is stable, so equal scores keep the declared order: right, left, down, up.
    return PushDirection.entries.sortedByDescending { score.getValue(it) }
}

/**
 * Pushes [blockers] out of [target] along [direction]; every item a pushed item lands on is pushed further the same
 * way. Shifts only grow, so this ends. Null when anything would leave the grid.
 * Returns the new cells of the items that moved.
 */
private fun push(
    others: List<LayoutItem>,
    target: CellRect,
    blockers: List<LayoutItem>,
    direction: PushDirection,
    grid: Grid,
): Map<String, Cell>? {
    val rects = others.associate { it.id to it.rect() }.toMutableMap()
    val queue = ArrayDeque<Pair<String, CellRect>>()
    blockers.forEach { queue.addLast(it.id to target) }
    val limit = (others.size + 1) * (grid.columns + grid.rows + 1)
    var steps = 0
    while (queue.isNotEmpty()) {
        if (++steps > limit) return null
        val (id, pusher) = queue.removeFirst()
        val rect = rects.getValue(id)
        if (!rect.overlaps(pusher)) continue
        val shifted = shiftClear(rect, pusher, direction)
        if (!shifted.within(grid)) return null
        rects[id] = shifted
        for ((otherId, otherRect) in rects) {
            if (otherId != id && otherRect.overlaps(shifted)) queue.addLast(otherId to shifted)
        }
    }
    val moved = others.filter { rects.getValue(it.id) != it.rect() }
    // Verify the result as a whole: nothing that moved may overlap the target or any other item.
    for (item in moved) {
        val rect = rects.getValue(item.id)
        if (rect.overlaps(target)) return null
        if (rects.any { (otherId, other) -> otherId != item.id && other.overlaps(rect) }) return null
    }
    return moved.associate { it.id to rects.getValue(it.id).cell }
}

/** [rect] moved along [direction] just far enough to stop overlapping [obstacle]. */
private fun shiftClear(rect: CellRect, obstacle: CellRect, direction: PushDirection): CellRect = when (direction) {
    PushDirection.RIGHT -> rect.copy(x = obstacle.right)
    PushDirection.LEFT -> rect.copy(x = obstacle.x - rect.w)
    PushDirection.DOWN -> rect.copy(y = obstacle.bottom)
    PushDirection.UP -> rect.copy(y = obstacle.y - rect.h)
}

/** Moves each blocker, in reading order, to its nearest free cell outside [target]. Null when one has nowhere to go. */
private fun relocate(others: List<LayoutItem>, target: CellRect, blockers: List<LayoutItem>, grid: Grid): Map<String, Cell>? {
    val blockerIds = blockers.mapTo(HashSet()) { it.id }
    val occupancy = Occupancy(grid).apply {
        mark(TARGET_OWNER, target.cell, Span(target.w, target.h))
        others.filter { it.id !in blockerIds }.forEach { mark(it.id, it.cell, it.span) }
    }
    val result = LinkedHashMap<String, Cell>()
    for (blocker in blockers.sortedWith(compareBy({ it.cell.y }, { it.cell.x }))) {
        if (blocker.span.w > grid.columns || blocker.span.h > grid.rows) return null
        val clamped = Cell(blocker.cell.x.coerceIn(0, grid.columns - blocker.span.w), blocker.cell.y.coerceIn(0, grid.rows - blocker.span.h))
        val cell = nearestFreeCell(occupancy, clamped, blocker.span) ?: return null
        occupancy.mark(blocker.id, cell, blocker.span)
        if (cell != blocker.cell) result[blocker.id] = cell
    }
    return result
}

private const val TARGET_OWNER = "\u0000target"
