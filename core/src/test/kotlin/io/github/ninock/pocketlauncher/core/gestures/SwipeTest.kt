package io.github.ninock.pocketlauncher.core.gestures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeTest {
    @Test fun belowSlop_isNull() = assertNull(classifySwipe(3f, 4f, 10f))
    @Test fun directions() {
        assertEquals(SwipeDirection.UP, classifySwipe(2f, -20f, 10f))
        assertEquals(SwipeDirection.DOWN, classifySwipe(-2f, 20f, 10f))
        assertEquals(SwipeDirection.LEFT, classifySwipe(-20f, 2f, 10f))
        assertEquals(SwipeDirection.RIGHT, classifySwipe(20f, -2f, 10f))
    }
    @Test fun exactDiagonal_goesVertical() = assertEquals(SwipeDirection.UP, classifySwipe(10f, -10f, 10f))
    @Test fun exactlyAtSlop_counts() = assertEquals(SwipeDirection.RIGHT, classifySwipe(10f, 0f, 10f))
    @Test fun diagonalBelowSlopOnEachAxis_butHypotAbove_counts() = assertEquals(SwipeDirection.DOWN, classifySwipe(7f, 8f, 10f))
}
