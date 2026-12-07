package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Velocity
import io.github.ninock.pocketlauncher.core.drag.Point
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.gestures.TwoFingerMove
import io.github.ninock.pocketlauncher.core.gestures.classifySwipe
import io.github.ninock.pocketlauncher.core.gestures.classifyTwoFingers

/**
 * Claims a gesture only once classifySwipe returns non-null; observes in PointerEventPass.Initial.
 * Until then nothing is consumed, so taps and child scrolls are untouched. [onClaim] gets the direction and where the
 * finger went down (in this node's coordinates); when it declines, the rest of that gesture is ignored. After a claim
 * every change is consumed: [onDrag] gets the movement so far on the first call and each delta after, [onRelease] the
 * final velocity (from every sample, the historical ones between frames included). A claimed gesture that ends any
 * other way (its pointer vanishes, or the input is cancelled) is still released, with no velocity, so whatever it
 * moved settles. [onStart] is told of every new gesture at its down, with its first pointer, before anything below the
 * root sees it.
 *
 * L6: a second finger that goes down before the first one's swipe is classified is offered at the next event, by when
 * everything under it has seen it go down: when [onSecondFinger] takes it, every change is consumed until all fingers
 * are up (the pager, a tap or a long press below never see the rest), and [onTwoFingers] is told once what the two did
 * (`:core`'s classifyTwoFingers). Declined, the gesture goes on as the first finger's alone. A second finger after the
 * first one's swipe was classified (claimed or not) is never offered.
 */
fun Modifier.homeGestures(
    onClaim: (SwipeDirection, Offset) -> Boolean,
    onDrag: (Offset) -> Unit,
    onRelease: (Velocity) -> Unit,
    onStart: (PointerId) -> Unit = {},
    onSecondFinger: () -> Boolean = { false },
    onTwoFingers: (TwoFingerMove) -> Unit = {},
): Modifier = composed {
    val claim by rememberUpdatedState(onClaim)
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    val start by rememberUpdatedState(onStart)
    val secondFinger by rememberUpdatedState(onSecondFinger)
    val twoFingers by rememberUpdatedState(onTwoFingers)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            start(down.id)
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            var total = Offset.Zero
            var claimed = false
            var released = false
            // The second finger, from its down until the next event offers it; where both were then.
            var second: PointerInputChange? = null
            var firstAt = Offset.Zero
            var secondOffered = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val waiting = second
                    if (waiting != null) {
                        second = null
                        if (secondFinger()) {
                            val slop = viewConfiguration.touchSlop
                            followTwoFingers(event, down.id, firstAt, waiting.id, waiting.position, slop, twoFingers)
                            break
                        }
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPointerInputChange(change)
                    if (!change.pressed) {
                        if (claimed) {
                            change.consume()
                            released = true
                            release(tracker.calculateVelocity())
                        }
                        break
                    }
                    val delta = change.positionChange()
                    if (!claimed) {
                        if (!secondOffered) {
                            event.changes.firstOrNull { it.id != down.id && it.changedToDownIgnoreConsumed() }?.let {
                                secondOffered = true
                                second = it
                                firstAt = change.position
                            }
                        }
                        total += delta
                        val direction = classifySwipe(total.x, total.y, viewConfiguration.touchSlop) ?: continue
                        if (!claim(direction, down.position)) break
                        claimed = true
                        second = null
                        change.consume()
                        drag(total)
                    } else {
                        change.consume()
                        drag(delta)
                    }
                }
            } finally {
                // The pointer went missing or the gesture was cancelled after a claim: settle where it is.
                if (claimed && !released) release(Velocity.Zero)
            }
        }
    }
}

/**
 * Follows two fingers, [first] and [second], from [event] on, consuming every change until all fingers are up: once
 * [classifyTwoFingers] can tell what they did from where they were when the second went down ([firstAt], [secondAt]),
 * [onMove] is told, once. A finger lifted before then ends it with nothing told.
 */
private suspend fun AwaitPointerEventScope.followTwoFingers(
    event: PointerEvent,
    first: PointerId,
    firstAt: Offset,
    second: PointerId,
    secondAt: Offset,
    touchSlop: Float,
    onMove: (TwoFingerMove) -> Unit,
) {
    var current = event
    var decided = false
    while (true) {
        current.changes.forEach { it.consume() }
        if (current.changes.none { it.pressed }) return
        if (!decided) {
            val a = current.changes.firstOrNull { it.id == first }?.takeIf { it.pressed }
            val b = current.changes.firstOrNull { it.id == second }?.takeIf { it.pressed }
            if (a == null || b == null) {
                decided = true
            } else {
                classifyTwoFingers(firstAt.toPoint(), secondAt.toPoint(), a.position.toPoint(), b.position.toPoint(), touchSlop)?.let {
                    decided = true
                    onMove(it)
                }
            }
        }
        current = awaitPointerEvent(PointerEventPass.Initial)
    }
}

private fun Offset.toPoint() = Point(x, y)
