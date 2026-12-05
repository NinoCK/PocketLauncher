package io.github.ninock.pocketlauncher.panel

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex

/** What a row of a [ReorderColumn] needs: [handle] goes on its drag handle, [row] on its clickable row (TalkBack's moves). */
class ReorderRow(val handle: Modifier, val row: Modifier, val lifted: Boolean)

/**
 * A column whose rows are dragged by their handles into another order; the others make way. [onReorder] gets the new
 * order of [ids] when a row is let go elsewhere. TalkBack moves a row with the actions [moveUp] and [moveDown].
 */
@Composable
fun ReorderColumn(
    ids: List<String>,
    moveUp: String,
    moveDown: String,
    onReorder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (id: String, row: ReorderRow) -> Unit,
) {
    val heights = remember { mutableStateMapOf<String, Int>() }
    val state = remember(ids) { ReorderState(ids, heights) }
    val reorder by rememberUpdatedState(onReorder)
    val haptics = LocalHapticFeedback.current
    Column(modifier) {
        state.order.forEachIndexed { index, id ->
            key(id) {
                val lifted = state.dragged == id
                val shift by animateFloatAsState(state.shiftOf(index).toFloat(), label = "shift")
                val drag = rememberDraggableState { state.offset += it }
                val actions = listOfNotNull(
                    (moveUp to index - 1).takeIf { index > 0 },
                    (moveDown to index + 1).takeIf { index < state.order.lastIndex },
                ).map { (label, to) ->
                    CustomAccessibilityAction(label) {
                        reorder(moved(state.order, index, to))
                        true
                    }
                }
                Box(
                    Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .onSizeChanged { heights[id] = it.height }
                        .graphicsLayer {
                            translationY = when {
                                lifted -> state.offset
                                state.dragged == null -> 0f
                                else -> shift
                            }
                        },
                ) {
                    content(
                        id,
                        ReorderRow(
                            handle = Modifier.draggable(
                                drag,
                                Orientation.Vertical,
                                enabled = state.dragged == null || lifted,
                                onDragStarted = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    state.lift(id)
                                },
                                onDragStopped = { state.drop()?.let(reorder) },
                            ),
                            row = Modifier.semantics { customActions = actions },
                            lifted = lifted,
                        ),
                    )
                }
            }
        }
    }
}

@Stable
private class ReorderState(ids: List<String>, private val heights: Map<String, Int>) {
    var order by mutableStateOf(ids)
        private set
    var dragged by mutableStateOf<String?>(null)
        private set
    var offset by mutableFloatStateOf(0f)

    private val from: Int get() = order.indexOf(dragged)
    private val sizes: List<Int> get() = order.map { heights[it] ?: 0 }
    private val to: Int by derivedStateOf { if (from < 0) -1 else dropIndex(from, offset, sizes) }

    fun lift(id: String) {
        offset = 0f
        dragged = id
    }

    /** How far the row at [index] makes way for the dragged one, in pixels. */
    fun shiftOf(index: Int): Int = when {
        from < 0 || index == from -> 0
        index in (from + 1)..to -> -sizes[from]
        index in to until from -> sizes[from]
        else -> 0
    }

    /** Settles the dragged row where it is let go; the new order, or null when it stayed in place. */
    suspend fun drop(): List<String>? {
        if (from < 0) return null
        val start = from
        val end = to
        val rest = if (end >= start) sizes.subList(start + 1, end + 1).sum() else -sizes.subList(end, start).sum()
        try {
            animate(offset, rest.toFloat()) { value, _ -> offset = value }
        } finally {
            order = moved(order, start, end)
            dragged = null
            offset = 0f
        }
        return order.takeIf { start != end }
    }
}

/** Where row [from] lands when it is let go [offset] pixels from its place: past each row it covers by more than half. */
internal fun dropIndex(from: Int, offset: Float, heights: List<Int>): Int {
    var to = from
    var left = offset
    while (to < heights.lastIndex && left > heights[to + 1] / 2f) left -= heights[++to]
    if (to == from) while (to > 0 && -left > heights[to - 1] / 2f) left += heights[--to]
    return to
}

/** [list] with the element at [from] moved to [to]. */
internal fun <T> moved(list: List<T>, from: Int, to: Int): List<T> =
    if (from == to) list else list.toMutableList().apply { add(to, removeAt(from)) }
