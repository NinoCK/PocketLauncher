package io.github.ninock.pocketlauncher.core.layout

/*
 * Widget stacks (L7): one spot on a page holding several widgets of the same span, one shown at a time. The stack is
 * an item of its own ([ItemKind.STACK]) with the spot's cell, span, stacking order and Padding; its widgets live in
 * [Container.Stack], ordered by rank, and the one it shows is named in its extras ([STACK_SHOWN]). A stack is never
 * in the dock or a folder and never joins anything; one left with a single widget turns back into that widget.
 */

/** The extras key of the member a stack shows, by id. Missing, or naming no member, shows the first one. */
const val STACK_SHOWN = "stack.shown"

/**
 * Whether the widget [dropped] can join [target] in a stack: [target] is a widget or a stack on a page, [dropped] a
 * widget other than it (and not one of its members), and [dropped]'s minimum (its declared minimum, else its span)
 * fits the target's span on both axes, since every member takes the stack's span. Stacks and icons never join.
 */
fun canStack(target: LayoutItem, dropped: LayoutItem): Boolean {
    if (dropped.kind != ItemKind.WIDGET || dropped.id == target.id || !target.showsWidget) return false
    if (target.container !is Container.Page || dropped.container == Container.Stack(target.id)) return false
    val min = dropped.target.minSpan ?: dropped.span
    return min.w <= target.span.w && min.h <= target.span.h
}

/**
 * Puts [widget] into the stack at [targetId], last, and shows it. [widget] may be new or a widget elsewhere in the
 * layout (it is moved). When [targetId] is a plain widget, a stack [stackId] is made where it stands (its cell, span,
 * stacking order and Padding) with the target first. A member takes the stack's span and keeps its own minimum (its
 * span when it declared none), for when the stack is resized or turns back into it. Null when [canStack] says no.
 */
fun addToStack(layout: Layout, targetId: String, widget: LayoutItem, stackId: String): Layout? {
    val base = detach(layout, widget.id)
    val target = base.item(targetId) ?: return null
    if (!canStack(target, widget)) return null
    val id = if (target.kind == ItemKind.STACK) target.id else stackId
    val inside = Container.Stack(id)
    val items = if (target.kind == ItemKind.STACK) {
        base.items
    } else {
        val stack = LayoutItem(
            id = stackId,
            kind = ItemKind.STACK,
            container = target.container,
            cell = target.cell,
            span = target.span,
            z = target.z,
            widgetPadding = target.widgetPadding,
        )
        base.items.map { if (it.id == targetId) it.asMember(inside, target.span, 0) else it } + stack
    }
    val joined = base.copy(items = items + widget.asMember(inside, target.span, Int.MAX_VALUE))
    return normalizeStack(showInStack(joined, id, widget.id), id)
}

/**
 * Deletes the widget [itemId] from stack [stackId]. When it was the one shown, its neighbour (the next one, else the
 * one before) is shown instead. A stack left with one widget turns back into that widget; an empty one goes.
 */
fun removeFromStack(layout: Layout, stackId: String, itemId: String): Layout {
    val members = layout.stackMembers(stackId)
    val index = members.indexOfFirst { it.id == itemId }
    if (index < 0) return layout
    val shown = shownMember(layout, stackId)?.id == itemId
    var out = layout.copy(items = layout.items.filter { it.id != itemId })
    if (shown) (members.getOrNull(index + 1) ?: members.getOrNull(index - 1))?.let { out = showInStack(out, stackId, it.id) }
    return normalizeStack(out, stackId)
}

/** Moves member [itemId] to [toRank] inside stack [stackId] (clamped to the member count). */
fun reorderInStack(layout: Layout, stackId: String, itemId: String, toRank: Int): Layout {
    val members = layout.stackMembers(stackId).toMutableList()
    val from = members.indexOfFirst { it.id == itemId }
    if (from < 0) return layout
    val moving = members.removeAt(from)
    members.add(toRank.coerceIn(0, members.size), moving)
    val ranks = members.withIndex().associate { (i, item) -> item.id to i }
    return layout.copy(items = layout.items.map { item -> ranks[item.id]?.takeIf { it != item.rank }?.let { item.copy(rank = it) } ?: item })
}

/** Stack [stackId] showing its member [memberId]. The layout itself when it already does, or [memberId] isn't one. */
fun showInStack(layout: Layout, stackId: String, memberId: String): Layout {
    val stack = layout.item(stackId)?.takeIf { it.kind == ItemKind.STACK } ?: return layout
    if (stack.extras[STACK_SHOWN] == memberId || layout.item(memberId)?.container != Container.Stack(stackId)) return layout
    val shown = stack.copy(extras = stack.extras + (STACK_SHOWN to memberId))
    return layout.copy(items = layout.items.map { if (it.id == stackId) shown else it })
}

/** The member stack [stackId] shows: the one its extras name, else its first. Null when it has none. */
fun shownMember(layout: Layout, stackId: String): LayoutItem? {
    val members = layout.stackMembers(stackId)
    val named = layout.item(stackId)?.extras?.get(STACK_SHOWN)
    return members.firstOrNull { it.id == named } ?: members.firstOrNull()
}

/**
 * Enforces the stack rules everywhere: a stack with one widget turns into that widget (at the stack's place, with its
 * span, stacking order and Padding), an empty stack is removed, member ranks run 0, 1, 2…, every member has the
 * stack's span, and the stack's minimum is the largest of its members' (see [normalizeStack]).
 */
fun normalizeStacks(layout: Layout): Layout =
    layout.items.filter { it.kind == ItemKind.STACK }.fold(layout) { acc, stack -> normalizeStack(acc, stack.id) }

internal fun normalizeStack(layout: Layout, stackId: String): Layout {
    val stack = layout.item(stackId)?.takeIf { it.kind == ItemKind.STACK } ?: return layout
    val members = layout.stackMembers(stackId)
    return when (members.size) {
        0 -> layout.copy(items = layout.items.filter { it.id != stackId })
        1 -> {
            val last = members.single()
            val promoted = last.copy(
                container = stack.container,
                cell = stack.cell,
                span = stack.span,
                rank = 0,
                z = stack.z,
                widgetPadding = stack.widgetPadding,
            )
            layout.copy(items = layout.items.mapNotNull { if (it.id == stackId) null else if (it.id == last.id) promoted else it })
        }
        else -> {
            val ranks = members.withIndex().associate { (i, item) -> item.id to i }
            val span = stack.span
            val least = Span(
                members.maxOf { (it.target.minSpan ?: it.span).w }.coerceAtMost(span.w),
                members.maxOf { (it.target.minSpan ?: it.span).h }.coerceAtMost(span.h),
            )
            val minSpan = least.takeIf { it != span }
            layout.copy(
                items = layout.items.map { item ->
                    when {
                        item.id == stackId -> if (item.target.minSpan == minSpan) item else item.copy(target = item.target.copy(minSpan = minSpan))
                        item.id in ranks -> {
                            val rank = ranks.getValue(item.id)
                            if (item.rank == rank && item.span == span && item.cell == Cell.ORIGIN) item else item.copy(rank = rank, span = span, cell = Cell.ORIGIN)
                        }
                        else -> item
                    }
                },
            )
        }
    }
}

/** This widget as a member of [stack] at [rank], with the stack's [span] and its own minimum kept. */
private fun LayoutItem.asMember(stack: Container.Stack, span: Span, rank: Int): LayoutItem = copy(
    container = stack,
    cell = Cell.ORIGIN,
    span = span,
    rank = rank,
    z = 0,
    target = target.copy(minSpan = target.minSpan ?: this.span),
)
