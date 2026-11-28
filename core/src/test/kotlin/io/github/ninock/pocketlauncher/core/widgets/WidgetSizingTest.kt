package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSizingTest {
    // A 5×6 grid on a 393 dp wide phone: (393 - 16) / 5 = 75.4 dp wide cells; 540 dp of grid height, 90 dp rows.
    private val grid = Grid(5, 6)
    private val cell = cellSizeOf(areaWidthDp = 393f, areaHeightDp = 540f, sidePaddingDp = 8f, grid = grid)

    @Test fun cellSize_comesFromTheGridArea_lessThePagePadding() {
        assertEquals(75.4f, cell.widthDp, 0.001f)
        assertEquals(90f, cell.heightDp, 0.001f)
    }

    @Test fun cellsFor_roundsUp_butForgivesARoundingError() {
        assertEquals(1, cellsFor(40f, 75.4f))
        assertEquals(1, cellsFor(75.4f, 75.4f))
        assertEquals("within a twentieth of a cell over: still one", 1, cellsFor(76.5f, 75.4f))
        assertEquals(2, cellsFor(80f, 75.4f))
        // Exactly two cells, give or take a float error, is two.
        assertEquals(2, cellsFor(150.8001f, 75.4f))
        assertEquals(2, cellsFor(152f, 75.4f))
        assertEquals(3, cellsFor(160f, 75.4f))
        assertEquals("nothing declared is still one cell", 1, cellsFor(0f, 75.4f))
    }

    @Test fun cellsWithin_roundsDown_atLeastOne() {
        assertEquals(2, cellsWithin(200f, 75.4f))
        assertEquals(3, cellsWithin(225f, 75.4f))
        assertEquals(1, cellsWithin(20f, 75.4f))
    }

    @Test fun defaultSpan_fromTheMinimumSize() {
        // The classic 4×1 search bar: 250 × 40 dp.
        val spans = widgetSpans(WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 40f), cell, grid)
        assertEquals(Span(4, 1), spans.span)
        assertFalse("not resizable: min = max = span", spans.resizable)
        assertEquals(spans.span, spans.minSpan)
        assertEquals(spans.span, spans.maxSpan)
    }

    @Test fun targetCells_winOverTheMinimumSize() {
        val spans = widgetSpans(WidgetSizeSpec(minWidthDp = 110f, minHeightDp = 40f, targetColumns = 3, targetRows = 2), cell, grid)
        assertEquals(Span(3, 2), spans.span)
    }

    @Test fun spans_areClampedToTheGrid() {
        val spans = widgetSpans(WidgetSizeSpec(minWidthDp = 900f, minHeightDp = 900f, targetColumns = 0), cell, grid)
        assertEquals(Span(5, 6), spans.span)
        val target = widgetSpans(WidgetSizeSpec(minWidthDp = 10f, minHeightDp = 10f, targetColumns = 9, targetRows = 9), cell, grid)
        assertEquals(Span(5, 6), target.span)
    }

    @Test fun minimumResizeSpan_comesFromMinResize_onResizableAxesOnly() {
        val both = WidgetSizeSpec(
            minWidthDp = 250f,
            minHeightDp = 180f,
            minResizeWidthDp = 110f,
            minResizeHeightDp = 40f,
            resizeHorizontally = true,
            resizeVertically = true,
        )
        val spans = widgetSpans(both, cell, grid)
        assertEquals(Span(4, 2), spans.span)
        assertEquals(Span(2, 1), spans.minSpan)
        assertEquals("no maximum declared: the grid", Span(5, 6), spans.maxSpan)
        assertTrue(spans.resizable)

        val widthOnly = widgetSpans(both.copy(resizeVertically = false), cell, grid)
        assertEquals(Span(2, 2), widthOnly.minSpan)
        assertEquals(Span(5, 2), widthOnly.maxSpan)
    }

    @Test fun minResizeLargerThanTheMinimumSize_isIgnored() {
        val spans = widgetSpans(
            WidgetSizeSpec(minWidthDp = 110f, minHeightDp = 40f, minResizeWidthDp = 300f, resizeHorizontally = true),
            cell,
            grid,
        )
        assertEquals(Span(2, 1), spans.span)
        assertEquals("never above the default", Span(2, 1), spans.minSpan)
    }

    @Test fun maximumResizeSpan_fromMaxResize_neverBelowTheDefault() {
        val spans = widgetSpans(
            WidgetSizeSpec(
                minWidthDp = 150f,
                minHeightDp = 90f,
                maxResizeWidthDp = 230f,
                maxResizeHeightDp = 60f,
                resizeHorizontally = true,
                resizeVertically = true,
            ),
            cell,
            grid,
        )
        assertEquals(Span(2, 1), spans.span)
        assertEquals(Span(3, 1), spans.maxSpan)
    }

    @Test fun spanSize_isTheCellsItCovers() {
        val (w, h) = spanSizeDp(Span(2, 3), cell)
        assertEquals(150.8f, w, 0.001f)
        assertEquals(270f, h, 0.001f)
    }
}
