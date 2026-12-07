package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.widget
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    // I4: padding.

    @Test fun inset_isEightDpWithPaddingOn_noneWithItOff() {
        assertEquals(8f, widgetInsetDp(cell, padding = true), 0.001f)
        assertEquals(0f, widgetInsetDp(cell, padding = false), 0.001f)
        // About an icon's margin in its cell: a 56 dp icon in a 75.4 dp cell sits 9.7 dp in from each side.
        assertTrue(widgetInsetDp(cell, padding = true) <= (cell.widthDp - 56f) / 2f)
    }

    @Test fun inset_neverTakesMoreThanAnEighthOfATinyCell() {
        assertEquals(5f, widgetInsetDp(CellSize(40f, 60f), padding = true), 0.001f)
        assertEquals(8f, widgetInsetDp(CellSize(64f, 64f), padding = true), 0.001f)
        assertEquals(0f, widgetInsetDp(CellSize(40f, 60f), padding = false), 0.001f)
    }

    @Test fun drawnSize_isTheCellsLessTheInsetOnEachSide() {
        val (w, h) = widgetSizeDp(Span(2, 3), cell, padding = true)
        assertEquals(150.8f - 16f, w, 0.001f)
        assertEquals(270f - 16f, h, 0.001f)
        val (ew, eh) = widgetSizeDp(Span(2, 3), cell, padding = false)
        assertEquals("edge to edge: the cells", 150.8f, ew, 0.001f)
        assertEquals(270f, eh, 0.001f)
        // One inset for the whole widget, not one per cell: a 4×1 is 16 dp narrower than its cells, not 64.
        assertEquals(4 * 75.4f - 16f, widgetSizeDp(Span(4, 1), cell, padding = true).first, 0.001f)
    }

    @Test fun reportedSize_isTheDrawnSizeInWholeDp_neverPixels() {
        // A 2×2 widget with padding on the Poco F5 (density 2.75): drawn 134.8 × 164 dp, laid out as 371 × 451 px.
        val (w, h) = widgetSizeDp(Span(2, 2), cell, padding = true)
        val px = (w * 2.75f).roundToInt() to (h * 2.75f).roundToInt()
        assertEquals(371 to 451, px)
        assertEquals(135 to 164, reportedDp(px.first, px.second, 2.75f))
        // A pixel either way (whole-pixel cell edges) still reports the same dp: one size per layout.
        assertEquals(reportedDp(371, 451, 2.75f), reportedDp(370, 452, 2.75f))
        // Density 1 is pixels as dp; a bad density never divides by zero.
        assertEquals(200 to 100, reportedDp(200, 100, 1f))
        assertEquals(200 to 100, reportedDp(200, 100, 0f))
    }

    @Test fun spans_countTheInsetOnTopOfTheDeclaredSize() {
        // 140 dp drawn needs 156 dp of cells with the inset: two 75.4 dp cells (150.8) aren't enough, three are.
        val spec = WidgetSizeSpec(minWidthDp = 140f, minHeightDp = 70f)
        assertEquals(Span(2, 1), widgetSpans(spec, cell, grid).span)
        assertEquals(Span(3, 1), widgetSpans(spec, cell, grid, insetDp = 8f).span)
        // The classic 70n − 30 sizes leave room for it: a 4×1 (250 × 40 dp) stays 4×1.
        assertEquals(Span(4, 1), widgetSpans(WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 40f), cell, grid, insetDp = 8f).span)
        // Declared target cells are taken as they are.
        assertEquals(Span(2, 2), widgetSpans(spec.copy(targetColumns = 2, targetRows = 2), cell, grid, insetDp = 8f).span)
        // widgetSpansNow counts a new widget's padding (on).
        assertEquals(widgetSpans(spec, cell, grid, insetDp = 8f), widgetSpansNow(spec, cell, grid))
        assertEquals(widgetSpans(spec, cell, grid), widgetSpansNow(spec, cell, grid, padding = false))
    }

    @Test fun maxResize_countsTheInsetToo() {
        val spec = WidgetSizeSpec(minWidthDp = 100f, minHeightDp = 60f, maxResizeWidthDp = 210f, resizeHorizontally = true)
        // 210 + 16 = 226 dp: three cells' worth (226.2), within the tolerance.
        assertEquals(Span(3, 1), widgetSpans(spec, cell, grid, insetDp = 8f).maxSpan)
        assertEquals(Span(2, 1), widgetSpans(spec, cell, grid).maxSpan)
    }

    @Test fun panelWidget_isTheCardLessTheSameInset() {
        assertEquals(361f - 16f to 200f - 16f, panelWidgetSizeDp(361f, 200f, padding = true))
        assertEquals(361f to 200f, panelWidgetSizeDp(361f, 200f, padding = false))
    }

    @Test fun panelCardHeights_followTheProvidersVerticalLimits() {
        val spec = WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 110f, minResizeHeightDp = 60f, maxResizeHeightDp = 300f, resizeVertically = true)
        assertEquals(76..316, panelCardHeights(spec, insetDp = 8f))
        assertEquals(72..300, panelCardHeights(spec, insetDp = 0f))
        assertEquals("no maximum: the panel's", 76..720, panelCardHeights(spec.copy(maxResizeHeightDp = 0f), insetDp = 8f))
        assertEquals("never past the panel's own limits", 72..720, panelCardHeights(spec.copy(minResizeHeightDp = 10f, maxResizeHeightDp = 5000f), insetDp = 0f))
        assertNull("not resizable vertically: the card keeps its height", panelCardHeights(spec.copy(resizeVertically = false), insetDp = 8f))
    }

    // Branches of the span and size maths.

    @Test fun cellsFor_andCellsWithin_withNoCellOrNoSize_areOneCell() {
        assertEquals(1, cellsFor(100f, 0f))
        assertEquals(1, cellsFor(100f, -5f))
        assertEquals(1, cellsFor(-5f, 75.4f))
        assertEquals(1, cellsWithin(100f, 0f))
        assertEquals(1, cellsWithin(100f, -5f))
        assertEquals(1, cellsWithin(0f, 75.4f))
        assertEquals(1, cellsWithin(-5f, 75.4f))
    }

    @Test fun anUndeclaredSize_isOneCell_whateverTheInset() {
        // The inset is only added to a size that was declared: nothing declared stays one cell, even on tiny cells.
        val tiny = CellSize(10f, 10f)
        assertEquals(Span(1, 1), widgetSpans(WidgetSizeSpec(minWidthDp = 0f, minHeightDp = 0f), tiny, grid, insetDp = 8f).span)
    }

    @Test fun aNegativeInset_countsAsNone() {
        val spec = WidgetSizeSpec(minWidthDp = 150f, minHeightDp = 80f)
        assertEquals(widgetSpans(spec, cell, grid, insetDp = 0f), widgetSpans(spec, cell, grid, insetDp = -8f))
    }

    @Test fun aMinimumResizeSize_withNoMinimumSize_isTheMinimumResizeSizeItself() {
        val spec = WidgetSizeSpec(minWidthDp = 0f, minHeightDp = 40f, minResizeWidthDp = 100f, targetColumns = 3, resizeHorizontally = true)
        assertEquals("100 dp is two cells of 75.4", 2, widgetSpans(spec, cell, grid).minSpan.w)
    }

    @Test fun aResizableAxisWithNoMinimumResizeSize_keepsTheMinimumSize() {
        val spec = WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 40f, resizeHorizontally = true)
        val spans = widgetSpans(spec, cell, grid)
        assertEquals("the 4 cells its minimum size needs", 4, spans.minSpan.w)
        assertEquals(spans.span.w, spans.minSpan.w)
    }

    @Test fun smallestSize_pickTheRightDeclaration() {
        assertEquals("minimum resize alone", 100f to 0f, smallestSizeDp(WidgetSizeSpec(minWidthDp = 0f, minHeightDp = 0f, minResizeWidthDp = 100f, resizeHorizontally = true)))
        assertEquals("resizable but none declared", 250f to 0f, smallestSizeDp(WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 0f, resizeHorizontally = true)))
        assertEquals("not resizable: the minimum size", 250f to 40f, smallestSizeDp(WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 40f, minResizeWidthDp = 100f, minResizeHeightDp = 10f)))
        assertEquals("never below zero", 0f to 0f, smallestSizeDp(WidgetSizeSpec(minWidthDp = -5f, minHeightDp = -1f)))
    }

    @Test fun drawsPadded_needsBothAxesToHoldTheProvidersSmallestSize() {
        // 250 × 100 dp at the least; the inset takes 16 dp on each axis: 4 cells wide are 285.6 dp, 2 rows 164 dp.
        val spec = WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 100f)
        assertTrue(drawsPadded(spec, Span(4, 2), cell, padding = true))
        assertFalse("too narrow: 3 cells are 210 dp inset", drawsPadded(spec, Span(3, 2), cell, padding = true))
        assertFalse("too short: one row is 74 dp inset", drawsPadded(spec, Span(4, 1), cell, padding = true))
        assertFalse("Padding off", drawsPadded(spec, Span(4, 2), cell, padding = false))
        assertTrue("a provider that declares no size is held to none", drawsPadded(WidgetSizeSpec(minWidthDp = 0f, minHeightDp = 0f), Span(1, 1), cell, padding = true))
    }

    @Test fun anInsetInPixels_atNoDensity_isWorkedOutAtOne() {
        assertEquals(widgetInsetPx(500, 500, Span(2, 2), 1f, padding = true, spec = null), widgetInsetPx(500, 500, Span(2, 2), 0f, padding = true, spec = null))
        assertEquals(8, widgetInsetPx(500, 500, Span(2, 2), 0f, padding = true, spec = null))
    }

    @Test fun aPanelWidgetsReport_atNoDensity_isWorkedOutAtOne() {
        assertEquals(panelWidgetReportDp(300, 100, 1f, padded = true), panelWidgetReportDp(300, 100, 0f, padded = true))
        assertEquals("without padding no inset", 300 to 100, panelWidgetReportDp(300, 100, 0f, padded = false))
        assertEquals(284 to 84, panelWidgetReportDp(300, 100, 1f, padded = true))
    }

    @Test fun aPanelCard_isDrawnPaddedOnlyWhenBothAxesHoldTheMinimumInset() {
        val spec = WidgetSizeSpec(minWidthDp = 200f, minHeightDp = 110f)
        assertFalse("too narrow", panelDrawsPadded(spec, widthDp = 200f, heightDp = 200f, padding = true))
        assertTrue("exactly the minimum plus the inset", panelDrawsPadded(spec, widthDp = 216f, heightDp = 126f, padding = true))
        assertTrue("no width needed", panelDrawsPadded(spec.copy(minWidthDp = 0f), widthDp = 1f, heightDp = 126f, padding = true))
        assertTrue("no height needed", panelDrawsPadded(spec.copy(minHeightDp = 0f), widthDp = 216f, heightDp = 1f, padding = true))
    }

    @Test fun panelCardHeights_startAtTheMinimumResizeHeight_orTheMinimumHeight_whicheverIsDeclared() {
        val noMinimum = WidgetSizeSpec(minWidthDp = 100f, minHeightDp = 0f, minResizeHeightDp = 100f, resizeVertically = true)
        assertEquals(100..720, panelCardHeights(noMinimum, insetDp = 0f))
        val noMinResize = WidgetSizeSpec(minWidthDp = 100f, minHeightDp = 110f, resizeVertically = true)
        assertEquals(110..720, panelCardHeights(noMinResize, insetDp = 0f))
    }

    @Test fun aPaddedMinimum_isNotRaisedPastWhatTheSpanHolds_orWhenNoneIsStored() {
        assertNull("taller than the span", paddedMinSpan(widget("w", w = 3, h = 2, min = Span(2, 2)), Span(2, 3)))
        assertNull("no stored minimum counts as the span, already as high", paddedMinSpan(widget("w", w = 3, h = 2), Span(2, 1)))
    }
}
