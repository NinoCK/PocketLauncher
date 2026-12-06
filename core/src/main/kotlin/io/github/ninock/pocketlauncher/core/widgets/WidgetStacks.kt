package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Span
import kotlin.math.max

/**
 * The spans a widget stack of [span] may be resized to, from its widgets' own ([members], each counted with the
 * stack's Padding): at least the largest of their minimums, at most the smallest of their maximums, but never less
 * than that minimum. Null for a stack without widgets.
 */
fun stackSpans(span: Span, members: List<WidgetSpans>): WidgetSpans? {
    if (members.isEmpty()) return null
    val least = Span(members.maxOf { it.minSpan.w }, members.maxOf { it.minSpan.h })
    val most = Span(max(members.minOf { it.maxSpan.w }, least.w), max(members.minOf { it.maxSpan.h }, least.h))
    return WidgetSpans(span, least, most)
}

/** Whether a widget of [spans] can join a stack of [span], every member taking the stack's span: its minimum fits it. */
fun joinsStack(spans: WidgetSpans, span: Span): Boolean = spans.minSpan.w <= span.w && spans.minSpan.h <= span.h

/**
 * The member a vertical swipe on a stack of [count] widgets settles on, from the one at [index], given how far the
 * swipe went ([fraction] of the stack's height, positive upward: the next one) and its speed at release ([velocity],
 * stack heights per second, positive upward): the next or previous one past a third of the height or after a flick,
 * otherwise the same. The first and last are the ends: a stack doesn't wrap around.
 */
fun stackSettle(count: Int, index: Int, fraction: Float, velocity: Float): Int {
    if (count <= 0) return 0
    val step = when {
        velocity >= STACK_FLICK -> 1
        velocity <= -STACK_FLICK -> -1
        fraction >= STACK_SWITCH -> 1
        fraction <= -STACK_SWITCH -> -1
        else -> 0
    }
    return (index + step).coerceIn(0, count - 1)
}

/** How far (a fraction of the stack's height) a slow swipe must go to show the next or previous widget. */
const val STACK_SWITCH = 1f / 3f

/** How fast (stack heights per second) a flick must be to show the next or previous widget however short it was. */
const val STACK_FLICK = 1.5f
