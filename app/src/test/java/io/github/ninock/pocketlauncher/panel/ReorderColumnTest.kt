package io.github.ninock.pocketlauncher.panel

import org.junit.Assert.assertEquals
import org.junit.Test

class ReorderColumnTest {
    private val heights = listOf(100, 100, 100, 100)

    @Test fun aRowLandsPastEachRowItMostlyCovers() {
        assertEquals(1, dropIndex(1, 0f, heights))
        assertEquals(1, dropIndex(1, 49f, heights))
        assertEquals(2, dropIndex(1, 51f, heights))
        assertEquals(3, dropIndex(1, 500f, heights))
        assertEquals(1, dropIndex(1, -49f, heights))
        assertEquals(0, dropIndex(1, -51f, heights))
        assertEquals(0, dropIndex(3, -900f, heights))
    }

    /** A short row dragged past a tall one doesn't come back over it. */
    @Test fun rowsOfDifferentHeights() {
        assertEquals(1, dropIndex(0, 101f, listOf(50, 200, 50)))
        assertEquals(1, dropIndex(2, -101f, listOf(50, 200, 50)))
    }

    @Test fun movedKeepsTheOthersInOrder() {
        assertEquals(listOf("b", "c", "a", "d"), moved(listOf("a", "b", "c", "d"), 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), moved(listOf("a", "b", "c", "d"), 3, 0))
    }
}
