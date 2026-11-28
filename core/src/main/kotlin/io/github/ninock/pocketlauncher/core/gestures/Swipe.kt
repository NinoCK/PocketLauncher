package io.github.ninock.pocketlauncher.core.gestures

import kotlin.math.abs
import kotlin.math.hypot

enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }

/** null until the finger has moved [slop] px; then the dominant axis wins (ties go vertical). */
fun classifySwipe(dx: Float, dy: Float, slop: Float): SwipeDirection? {
    if (hypot(dx, dy) < slop) return null
    return if (abs(dy) >= abs(dx)) {
        if (dy < 0f) SwipeDirection.UP else SwipeDirection.DOWN
    } else {
        if (dx < 0f) SwipeDirection.LEFT else SwipeDirection.RIGHT
    }
}
