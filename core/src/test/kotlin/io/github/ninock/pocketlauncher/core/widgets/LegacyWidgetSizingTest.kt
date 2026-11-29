package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.app
import io.github.ninock.pocketlauncher.core.layout.fit
import io.github.ninock.pocketlauncher.core.layout.layout
import io.github.ninock.pocketlauncher.core.layout.widget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * I fix wave (review M9, M12): widgets placed before the Padding's inset existed, the panel cards' default height, and
 * the size a widget's bind carries.
 */
class LegacyWidgetSizingTest {
    // A 5×6 grid on a 393 dp wide phone: 75.4 × 90 dp cells, an 8 dp inset (16 dp a side pair).
    private val grid = Grid(5, 6)
    private val cell = cellSizeOf(areaWidthDp = 393f, areaHeightDp = 540f, sidePaddingDp = 8f, grid = grid)

    // Drawing.

    @Test fun smallestSize_isTheMinimumResizeSize_alongAResizableAxisOnly() {
        val spec = WidgetSizeSpec(minWidthDp = 140f, minHeightDp = 80f, minResizeWidthDp = 70f, minResizeHeightDp = 40f, resizeHorizontally = true)
        assertEquals(70f to 80f, smallestSizeDp(spec))
        assertEquals("never above the minimum size", 140f to 80f, smallestSizeDp(spec.copy(minResizeWidthDp = 200f)))
        assertEquals(140f to 40f, smallestSizeDp(spec.copy(resizeHorizontally = false, resizeVertically = true)))
    }

    @Test fun aWidgetPlacedBeforeTheInset_whoseSpanCantHoldItsPaddedMinimum_isDrawnEdgeToEdge() {
        // 140 × 80 dp: 2 × 1 cells counted without the inset (1.0), 3 × 2 with it.
        val spec = WidgetSizeSpec(minWidthDp = 140f, minHeightDp = 80f)
        assertEquals(Span(2, 1), widgetSpans(spec, cell, grid).span)
        assertEquals(Span(3, 2), widgetSpans(spec, cell, grid, widgetInsetDp(cell, padding = true)).span)
        // Padded, its 2 × 1 cells would draw it at 134.8 × 74 dp, below 140 × 80: it is drawn without the inset.
        assertFalse(drawsPadded(spec, Span(2, 1), cell, padding = true))
        // A span that holds it, and any widget whose span was counted with the inset, keep the Padding.
        assertTrue(drawsPadded(spec, Span(3, 2), cell, padding = true))
        assertFalse("Padding off is off", drawsPadded(spec, Span(3, 2), cell, padding = false))
        assertTrue("its provider not known yet: as set", drawsPadded(null, Span(2, 1), cell, padding = true))
    }

    @Test fun everySpanCountedWithTheInset_isDrawnPadded() {
        val specs = listOf(
            WidgetSizeSpec(minWidthDp = 40f, minHeightDp = 40f),
            WidgetSizeSpec(minWidthDp = 120f, minHeightDp = 60f),
            WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 110f, minResizeWidthDp = 180f, minResizeHeightDp = 70f, resizeHorizontally = true, resizeVertically = true),
            WidgetSizeSpec(minWidthDp = 360f, minHeightDp = 170f),
        )
        for (spec in specs) {
            val spans = widgetSpansNow(spec, cell, grid, padding = true)
            assertTrue("$spec at its default", drawsPadded(spec, spans.span, cell, padding = true))
            assertTrue("$spec at its smallest", drawsPadded(spec, spans.minSpan, cell, padding = true))
        }
    }

    // The stored minimum and fit.

    @Test fun aLegacyMinimum_isRaisedToThePaddedOne_whereTheSpanHoldsIt() {
        // Resizable across: 220 dp at the least is 3 cells without the inset, 4 with it.
        val spec = WidgetSizeSpec(minWidthDp = 300f, minHeightDp = 100f, minResizeWidthDp = 220f, resizeHorizontally = true)
        val padded = widgetSpansNow(spec, cell, grid, padding = true).minSpan
        assertEquals(Span(4, 2), padded)
        val legacy = widget("w", w = 5, h = 2, min = Span(3, 2))
        assertEquals(Span(4, 2), paddedMinSpan(legacy, padded))
        val raised = withPaddedMinSpans(layout(legacy), mapOf("w" to padded))
        assertEquals(Span(4, 2), raised.item("w")!!.target.minSpan)
        // So lowering the columns to 3 no longer shrinks it to 3 cells, below what it needs drawn padded.
        val onThree = fit(raised, Grid(3, 6), DockSpec(4)).layout.item("w")!!
        assertTrue("not shrunk in place below its padded minimum", onThree.container != legacy.container || onThree.span.w >= 4)
        val before = fit(layout(legacy), Grid(4, 6), DockSpec(4)).layout.item("w")!!
        val after = fit(raised, Grid(4, 6), DockSpec(4)).layout.item("w")!!
        assertEquals("4 columns still hold it", Span(4, 2), after.span)
        assertEquals(Span(4, 2), before.span)
    }

    @Test fun aMinimumIsNeverLowered_norRaisedPastTheSpan_norTouchedWithPaddingOff() {
        val legacy = widget("w", w = 3, h = 2, min = Span(2, 2))
        assertNull("already high enough", paddedMinSpan(legacy, Span(2, 1)))
        assertNull("the span can't hold it: drawn edge to edge, its own minimum stays", paddedMinSpan(legacy, Span(4, 2)))
        assertNull("Padding off", paddedMinSpan(legacy.copy(widgetPadding = false), Span(3, 2)))
        assertNull("not a widget", paddedMinSpan(app("a"), Span(1, 1)))
        assertEquals("one axis at a time", Span(3, 2), paddedMinSpan(legacy, Span(3, 1)))
        // Raised to the span itself, it is stored as none, as a new widget's is.
        val l = layout(legacy)
        assertNull(withPaddedMinSpans(l, mapOf("w" to Span(3, 2))).item("w")!!.target.minSpan)
        assertSame("nothing to raise", l, withPaddedMinSpans(l, mapOf("w" to Span(1, 1))))
    }

    // Panel cards.

    @Test fun aPanelCardsDefaultHeight_followsItsOwnPadding() {
        val spec = WidgetSizeSpec(minWidthDp = 200f, minHeightDp = 80f, resizeVertically = true)
        assertEquals("inset: two rows, as on home", 180, defaultPanelCardHeightDp(spec, cell, grid, padding = true))
        assertEquals("edge to edge: one row", 90, defaultPanelCardHeightDp(spec, cell, grid, padding = false))
        // Declared target rows too short for the inset: never below its minimum height plus the inset.
        assertEquals(101, defaultPanelCardHeightDp(spec.copy(minHeightDp = 85f, targetRows = 1), cell, grid, padding = true))
        // Within what the provider allows when it resizes, and the panel's own limits.
        assertEquals(150, defaultPanelCardHeightDp(spec.copy(maxResizeHeightDp = 134f), cell, grid, padding = true))
        assertEquals(72, defaultPanelCardHeightDp(WidgetSizeSpec(minWidthDp = 40f, minHeightDp = 20f), Grid(5, 10).let { cellSizeOf(393f, 400f, 8f, it) }, Grid(5, 10), padding = false))
    }

    @Test fun aPanelCardsWidget_isDrawnPaddedOnlyWhenTheCardHoldsItsMinimumInset() {
        val spec = WidgetSizeSpec(minWidthDp = 200f, minHeightDp = 110f)
        assertTrue(panelDrawsPadded(spec, widthDp = 360f, heightDp = 126f, padding = true))
        assertFalse("a card made 120 dp tall before the inset", panelDrawsPadded(spec, widthDp = 360f, heightDp = 120f, padding = true))
        assertFalse(panelDrawsPadded(spec, widthDp = 360f, heightDp = 200f, padding = false))
        assertTrue(panelDrawsPadded(null, widthDp = 360f, heightDp = 50f, padding = true))
    }

    // The size a bind carries.

    @Test fun theBindSize_isWhatTheLayoutReports_toThePixel() {
        // A 1036 × 1485 px page at 2.75: cell edges at whole pixels (x(1) = 207, x(3) = 621; y(1) = 247), the 8 dp
        // inset is 22 px, and the view's 370 × 203 px is 134.5 × 73.8 dp, reported as 135 × 74.
        assertEquals(207, cellEdgePx(1, 5, 1036))
        assertEquals(621, cellEdgePx(3, 5, 1036))
        assertEquals(247, cellEdgePx(1, 6, 1485))
        assertEquals(22, widgetInsetPx(414, 247, Span(2, 1), 2.75f, padding = true, spec = null))
        assertEquals(135 to 74, homeWidgetReportDp(Cell(1, 0), Span(2, 1), grid, 1036, 1485, 2.75f, padding = true, spec = null))
        // Drawn edge to edge (its span too small for the inset), the bind says so too.
        val legacy = WidgetSizeSpec(minWidthDp = 140f, minHeightDp = 80f)
        assertEquals(0, widgetInsetPx(414, 247, Span(2, 1), 2.75f, padding = true, spec = legacy))
        assertEquals(151 to 90, homeWidgetReportDp(Cell(1, 0), Span(2, 1), grid, 1036, 1485, 2.75f, padding = true, spec = legacy))
        // The panel: its card's widget area as laid out, the inset and the height each rounded to pixels.
        assertEquals(348 to 164, panelWidgetReportDp(boxWidthPx = 1001, heightDp = 180, density = 2.75f, padded = true))
        assertEquals(364 to 180, panelWidgetReportDp(boxWidthPx = 1001, heightDp = 180, density = 2.75f, padded = false))
    }

    @Test fun theExpectedPlacement_isWherePlacingWouldPutIt() {
        val l = layout(app("a", x = 0, y = 0), app("b", x = 1, y = 0))
        assertEquals(CellBounds(Cell(2, 0), Span(2, 2)), expectedPlacement(l, Span(2, 2), null, HomeSpot.OnPage(0), grid))
        assertEquals(CellBounds(Cell(3, 2), Span(2, 2)), expectedPlacement(l, Span(2, 2), null, HomeSpot.AtCell("p1", Cell(3, 2)), grid))
        assertEquals(CellBounds(Cell(1, 1), Span(2, 2)), expectedPlacement(l, Span(2, 2), null, HomeSpot.OnNewPage("p2", Cell(1, 1)), grid))
        assertEquals("shrunk to fit the grid", CellBounds(Cell(0, 1), Span(5, 2)), expectedPlacement(l, Span(6, 2), Span(4, 2), HomeSpot.OnPage(0), grid))
    }
}
