package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Velocity
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.gestures.classifySwipe

/**
 * Claims a gesture only once classifySwipe returns non-null; observes in PointerEventPass.Initial.
 * Until then nothing is consumed, so taps and child scrolls are untouched. [onClaim] gets the direction and where the
 * finger went down (in this node's coordinates); when it declines, the rest of that gesture is ignored. After a claim
 * every change is consumed: [onDrag] gets the movement so far on the first call and each delta after, [onRelease] the
 * final velocity (from every sample, the historical ones between frames included). A claimed gesture that ends any
 * other way (its pointer vanishes, or the input is cancelled) is still released, with no velocity, so whatever it
 * moved settles. [onStart] is told of every new gesture at its down, before anything below the root sees it.
 */
fun Modifier.homeGestures(
    onClaim: (SwipeDirection, Offset) -> Boolean,
    onDrag: (Offset) -> Unit,
    onRelease: (Velocity) -> Unit,
    onStart: () -> Unit = {},
): Modifier = composed {
    val claim by rememberUpdatedState(onClaim)
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    val start by rememberUpdatedState(onStart)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            start()
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            var total = Offset.Zero
            var claimed = false
            var released = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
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
                        total += delta
                        val direction = classifySwipe(total.x, total.y, viewConfiguration.touchSlop) ?: continue
                        if (!claim(direction, down.position)) break
                        claimed = true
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
