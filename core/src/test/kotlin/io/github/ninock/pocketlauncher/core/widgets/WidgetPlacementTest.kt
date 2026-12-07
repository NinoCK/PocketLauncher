package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Ids
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.app
import io.github.ninock.pocketlauncher.core.layout.assertValidOn
import io.github.ninock.pocketlauncher.core.layout.fullPage
import io.github.ninock.pocketlauncher.core.layout.layout
import io.github.ninock.pocketlauncher.core.layout.pageOf
import io.github.ninock.pocketlauncher.core.layout.pages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPlacementTest {
    private val grid = Grid(4, 4)
    private fun item(span: Span = Span(2, 2), min: Span? = null) = newWidgetItem("w", 42, "pkg/pkg.W", 0, span, min)

    @Test fun newWidgetItem_carriesItsIdProviderAndMinimum() {
        val item = item(Span(3, 2), Span(2, 1))
        assertEquals(42, item.target.widgetId)
        assertEquals("pkg/pkg.W", item.target.widgetProvider)
        assertEquals(Span(2, 1), item.target.minSpan)
        assertNull("a minimum equal to the span isn't stored", item(Span(2, 2), Span(2, 2)).target.minSpan)
    }

    @Test fun room_onAPage_meansItFitsTheGrid_shrinkingIfAllowed() {
        val full = Layout(pages("p1"), fullPage(grid))
        assertTrue("a new page takes it", hasRoomFor(full, Span(2, 2), null, HomeSpot.OnPage(0), grid))
        assertFalse(hasRoomFor(full, Span(5, 2), null, HomeSpot.OnPage(0), grid))
        assertTrue("shrinks to 4 wide", hasRoomFor(full, Span(5, 2), Span(3, 2), HomeSpot.OnPage(0), grid))
    }

    @Test fun room_atACell_needsThePageAndSpaceToPush() {
        val l = layout(app("a", x = 0, y = 0))
        assertTrue(hasRoomFor(l, Span(2, 2), null, HomeSpot.AtCell("p1", Cell(0, 0)), grid))
        assertFalse("no such page", hasRoomFor(l, Span(2, 2), null, HomeSpot.AtCell("gone", Cell(0, 0)), grid))
        val full = Layout(pages("p1"), fullPage(grid))
        assertFalse(hasRoomFor(full, Span(2, 2), null, HomeSpot.AtCell("p1", Cell(0, 0)), grid))
        assertTrue(hasRoomFor(full, Span(2, 2), null, HomeSpot.OnNewPage("new", Cell(0, 0)), grid))
    }

    @Test fun onPage_takesTheFirstSpotThatFits() {
        val l = layout(app("a", x = 0, y = 0), app("b", x = 1, y = 0))
        val placed = placeWidget(l, item(), HomeSpot.OnPage(0), grid, Ids())!!
        assertEquals(Cell(2, 0), placed.item("w")!!.cell)
        placed.assertValidOn(grid)
    }

    @Test fun atCell_pushesOthersAside() {
        val l = layout(app("a", x = 0, y = 0), app("b", x = 1, y = 1))
        val placed = placeWidget(l, item(), HomeSpot.AtCell("p1", Cell(0, 0)), grid, Ids())!!
        assertEquals(Cell(0, 0), placed.item("w")!!.cell)
        assertEquals(setOf("a", "b", "w"), placed.items.map { it.id }.toSet())
        placed.assertValidOn(grid)
    }

    @Test fun atCell_onAPageThatWentMeanwhile_fallsBackToTheFirstFittingSpot() {
        val l = layout(app("a", x = 0, y = 0))
        val placed = placeWidget(l, item(), HomeSpot.AtCell("gone", Cell(2, 2)), grid, Ids())!!
        assertEquals("p1", placed.pageOf("w"))
        placed.assertValidOn(grid)
    }

    @Test fun onNewPage_makesThePageUnderItsKey() {
        val l = layout(app("a"))
        val placed = placeWidget(l, item(), HomeSpot.OnNewPage("ghost", Cell(1, 1)), grid, Ids())!!
        assertEquals(listOf("p1", "ghost"), placed.pages.map { it.id })
        assertEquals(Container.Page("ghost"), placed.item("w")!!.container)
        assertEquals(Cell(1, 1), placed.item("w")!!.cell)
        // The key already taken (a second widget dropped there before the first landed): a fresh page.
        val again = placeWidget(placed, newWidgetItem("w2", 43, "pkg/pkg.W", 0, Span(2, 2), null), HomeSpot.OnNewPage("ghost", Cell(0, 0)), grid, Ids())
        assertNotNull(again)
        assertEquals(3, again!!.pages.size)
    }

    @Test fun room_onAPage_needsBothAxesToFit_orShrink() {
        val l = layout(app("a"))
        assertFalse("too tall", hasRoomFor(l, Span(2, 5), null, HomeSpot.OnPage(0), grid))
        assertFalse("too wide", hasRoomFor(l, Span(5, 2), null, HomeSpot.OnPage(0), grid))
        assertTrue("shrinks to 4 tall", hasRoomFor(l, Span(2, 5), Span(2, 4), HomeSpot.OnPage(0), grid))
        assertFalse("its minimum is taller than the grid", hasRoomFor(l, Span(2, 6), Span(2, 5), HomeSpot.OnPage(0), grid))
    }

    @Test fun room_onANewPage_isTheWholeGrid_neverShrunk() {
        val l = layout(app("a"))
        assertTrue(hasRoomFor(l, Span(4, 4), null, HomeSpot.OnNewPage("n", Cell(0, 0)), grid))
        assertFalse("too wide", hasRoomFor(l, Span(5, 1), Span(1, 1), HomeSpot.OnNewPage("n", Cell(0, 0)), grid))
        assertFalse("too tall", hasRoomFor(l, Span(1, 5), Span(1, 1), HomeSpot.OnNewPage("n", Cell(0, 0)), grid))
    }

    @Test fun atCell_onAFullPage_goesToANewPageInstead() {
        val full = Layout(pages("p1"), fullPage(grid))
        val placed = placeWidget(full, item(), HomeSpot.AtCell("p1", Cell(0, 0)), grid, Ids("new"))!!
        assertEquals("new0", placed.pageOf("w"))
        assertEquals(Cell(0, 0), placed.item("w")!!.cell)
        assertEquals("nothing was lost", 17, placed.items.size)
        placed.assertValidOn(grid)
    }

    @Test fun onPage_aWidgetThatCantFitAtAll_isNull() {
        assertNull(placeWidget(layout(app("a")), item(Span(5, 5)), HomeSpot.OnPage(0), grid, Ids()))
    }

    @Test fun expectedPlacement_isWhereAndHowBigThePlacementWouldPutIt() {
        val l = layout(app("a"), app("b", x = 1))
        assertEquals(CellBounds(Cell(2, 0), Span(2, 2)), expectedPlacement(l, Span(2, 2), null, HomeSpot.OnPage(0), grid))
        assertEquals("shrunk to the grid", CellBounds(Cell(0, 1), Span(4, 2)), expectedPlacement(l, Span(6, 2), Span(3, 2), HomeSpot.OnPage(0), grid))
        assertEquals(CellBounds(Cell(1, 1), Span(2, 2)), expectedPlacement(l, Span(2, 2), null, HomeSpot.OnNewPage("n", Cell(1, 1)), grid))
    }

    @Test fun expectedPlacement_whenThereIsNoRoom_isNull() {
        assertNull(expectedPlacement(layout(app("a")), Span(6, 6), null, HomeSpot.OnPage(0), grid))
        assertNull("a minimum the grid can't hold", expectedPlacement(layout(app("a")), Span(6, 2), Span(5, 2), HomeSpot.OnPage(0), grid))
    }
}
