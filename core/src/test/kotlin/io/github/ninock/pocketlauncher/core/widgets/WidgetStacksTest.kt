package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStacksTest {
    @Test fun aStacksSpans_areWhatEveryWidgetAllows() {
        val a = WidgetSpans(Span(2, 2), Span(2, 1), Span(4, 3))
        val b = WidgetSpans(Span(3, 2), Span(1, 2), Span(3, 4))
        assertEquals(WidgetSpans(Span(2, 2), Span(2, 2), Span(3, 3)), stackSpans(Span(2, 2), listOf(a, b)))
        assertNull(stackSpans(Span(2, 2), emptyList()))
    }

    @Test fun aStacksLargest_isNeverBelowItsSmallest() {
        val small = WidgetSpans(Span(2, 2), Span(2, 2), Span(2, 2))
        val big = WidgetSpans(Span(3, 2), Span(3, 2), Span(4, 2))
        assertEquals(WidgetSpans(Span(3, 2), Span(3, 2), Span(3, 2)), stackSpans(Span(3, 2), listOf(small, big)))
    }

    @Test fun aWidgetJoins_whenItsMinimumFits() {
        assertTrue(joinsStack(WidgetSpans(Span(4, 2), Span(2, 2), Span(4, 2)), Span(2, 2)))
        assertFalse(joinsStack(WidgetSpans(Span(4, 2), Span(3, 2), Span(4, 2)), Span(2, 2)))
        assertFalse(joinsStack(WidgetSpans(Span(2, 3), Span(2, 3), Span(2, 3)), Span(2, 2)))
    }

    @Test fun aSwipe_settlesPastAThird_orOnAFlick_andStopsAtTheEnds() {
        assertEquals(1, stackSettle(count = 3, index = 0, fraction = 0.4f, velocity = 0f))
        assertEquals(0, stackSettle(count = 3, index = 0, fraction = 0.2f, velocity = 0f))
        assertEquals(2, stackSettle(count = 3, index = 1, fraction = 0.1f, velocity = 2f))
        assertEquals(0, stackSettle(count = 3, index = 1, fraction = 0.1f, velocity = -2f))
        assertEquals("a flick back wins over the distance", 0, stackSettle(count = 3, index = 1, fraction = 0.5f, velocity = -2f))
        assertEquals("no wrapping past the last", 2, stackSettle(count = 3, index = 2, fraction = 0.9f, velocity = 3f))
        assertEquals("nor before the first", 0, stackSettle(count = 3, index = 0, fraction = -0.9f, velocity = -3f))
        assertEquals(0, stackSettle(count = 0, index = 0, fraction = 1f, velocity = 0f))
    }
}
