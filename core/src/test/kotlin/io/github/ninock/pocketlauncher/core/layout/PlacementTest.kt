package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlacementTest {
    @Test fun placeAt_freeCell() {
        val out = placeAt(layout(app("a")), app("b", page = "x"), "p1", Cell(2, 1), G4x4)!!
        assertEquals(Cell(2, 1), out.cellOf("b"))
        assertEquals("p1", out.pageOf("b"))
        assertEquals(2, out.items.size)
    }

    @Test fun placeAt_refusesTakenOutOfBoundsAndMissingPage() {
        val l = layout(app("a", x = 1, y = 1))
        assertNull(placeAt(l, app("b"), "p1", Cell(1, 1), G4x4))
        assertNull(placeAt(l, widget("w", w = 2, h = 2), "p1", Cell(0, 0), G4x4))
        assertNull(placeAt(l, app("b"), "p1", Cell(4, 0), G4x4))
        assertNull(placeAt(l, app("b"), "nope", Cell(0, 0), G4x4))
    }

    @Test fun placeAt_movesExistingItem() {
        val l = layout(app("a"), app("b", x = 1))
        val out = placeAt(l, l.item("a")!!, "p1", Cell(3, 3), G4x4)!!
        assertEquals(Cell(3, 3), out.cellOf("a"))
        assertEquals(2, out.items.size)
    }

    @Test fun placeAt_canReuseItsOwnCells() {
        val l = layout(widget("w", w = 2, h = 2))
        val out = placeAt(l, l.item("w")!!, "p1", Cell(1, 0), G4x4)!!
        assertEquals(Cell(1, 0), out.cellOf("w"))
    }

    @Test fun placeAt_outOfATwoAppFolderDissolvesIt() {
        val l = layout(folder("f", x = 0, y = 0), member("a", "f", 0), member("b", "f", 1))
        val out = placeAt(l, l.item("b")!!, "p1", Cell(2, 2), G4x4)!!
        assertNull(out.item("f"))
        assertEquals(Container.Page("p1"), out.item("a")!!.container)
        assertEquals(Cell(0, 0), out.cellOf("a"))
        assertEquals(Cell(2, 2), out.cellOf("b"))
    }

    @Test fun placeFirstFree_readingOrderOnFirstPage() {
        val out = placeFirstFree(layout(app("a"), app("b", x = 1)), app("c", page = "?"), G4x4) { error("no page needed") }!!
        assertEquals(Cell(2, 0), out.cellOf("c"))
    }

    @Test fun placeFirstFree_fullPageGoesToNextPage() {
        val l = Layout(pages("p1", "p2"), fullPage(G4x4))
        val out = placeFirstFree(l, app("c"), G4x4) { error("no page needed") }!!
        assertEquals("p2", out.pageOf("c"))
        assertEquals(Cell(0, 0), out.cellOf("c"))
    }

    @Test fun placeFirstFree_allFullAddsPage() {
        val l = Layout(pages("p1"), fullPage(G4x4))
        val out = placeFirstFree(l, app("c"), G4x4) { "new" }!!
        assertEquals(listOf(Page("p1", 0), Page("new", 1)), out.pages)
        assertEquals("new", out.pageOf("c"))
    }

    @Test fun placeFirstFree_startsAtFromPage() {
        val l = Layout(pages("p1", "p2"), emptyList())
        val out = placeFirstFree(l, app("c"), G4x4, fromPage = 1) { error("no page needed") }!!
        assertEquals("p2", out.pageOf("c"))
    }

    @Test fun placeFirstFree_widgetSpansFindRoom() {
        val l = layout(app("a", x = 1))
        val out = placeFirstFree(l, widget("w", w = 2, h = 2), G4x4) { error("no page needed") }!!
        assertEquals(Cell(2, 0), out.cellOf("w"))
        out.assertValidOn(G4x4)
    }

    @Test fun placeFirstFree_tooBigWidgetShrinksWhenMinimumAllows() {
        val out = placeFirstFree(Layout(pages("p1"), emptyList()), widget("w", w = 6, h = 2, min = Span(3, 1)), G4x4) { "x" }!!
        assertEquals(Span(4, 2), out.item("w")!!.span)
    }

    @Test fun placeFirstFree_tooBigWidgetThatCantShrinkIsRefused() {
        assertNull(placeFirstFree(Layout(pages("p1"), emptyList()), widget("w", w = 6, h = 2), G4x4) { "x" })
        assertNull(placeFirstFree(Layout(pages("p1"), emptyList()), widget("w", w = 6, h = 2, min = Span(5, 1)), G4x4) { "x" })
    }

    @Test fun placeFirstFree_onEmptyLayoutCreatesFirstPage() {
        val out = placeFirstFree(Layout.EMPTY, app("a"), G4x4) { "first" }
        assertNotNull(out)
        assertEquals(listOf(Page("first", 0)), out!!.pages)
    }

    @Test fun placeFirstFree_aTooBigIcon_isRefused_whateverItsKind() {
        val wide = app("a").copy(span = Span(5, 1))
        assertNull(placeFirstFree(layout(app("b")), wide, G4x4, newPageId = Ids()))
    }

    @Test fun placeFirstFree_aWidgetTooTallButNotTooWide_shrinksOnlyTheHeight() {
        val tall = widget("w", w = 2, h = 6, min = Span(2, 3))
        val out = placeFirstFree(Layout(pages("p1"), emptyList()), tall, G4x4, newPageId = Ids())!!
        assertEquals(Span(2, 4), out.item("w")!!.span)
    }

    @Test fun placeFirstFree_aWidgetWhoseMinimumIsTallerThanTheGrid_isRefusedOnTheOtherAxisToo() {
        val tall = widget("w", w = 2, h = 6, min = Span(2, 5))
        assertNull(placeFirstFree(Layout(pages("p1"), emptyList()), tall, G4x4, newPageId = Ids()))
        val wide = widget("v", w = 6, h = 2, min = Span(5, 2))
        assertNull(placeFirstFree(Layout(pages("p1"), emptyList()), wide, G4x4, newPageId = Ids()))
    }

    @Test fun placeFirstFree_aFromPagePastTheEnd_andANegativeOne() {
        val l = layout(app("a"), pageIds = listOf("p1", "p2"))
        assertEquals("a new page when none is left to search", "n0", placeFirstFree(l, app("b", page = ""), G4x4, 5, Ids())!!.pageOf("b"))
        assertEquals("p1", placeFirstFree(l, app("b", page = ""), G4x4, -2, Ids())!!.pageOf("b"))
    }

    @Test fun placeAt_aWidgetPokingOutOfTheGrid_isRefused_andOneThatJustFitsIsPlaced() {
        val l = layout(app("a", x = 0, y = 0))
        val w = widget("w", w = 2, h = 2)
        assertNull(placeAt(l, w, "p1", Cell(3, 2), G4x4))
        assertNull(placeAt(l, w, "p1", Cell(2, 3), G4x4))
        assertEquals(Cell(2, 2), placeAt(l, w, "p1", Cell(2, 2), G4x4)!!.cellOf("w"))
    }
}
