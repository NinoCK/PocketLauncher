package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OccupancyTest {
    @Test fun widgetMarksEveryCellOfItsSpan() {
        val l = layout(widget("w", x = 1, y = 1, w = 2, h = 2))
        val occ = Occupancy.of(l, "p1", G4x4)
        for (x in 1..2) for (y in 1..2) assertEquals("w", occ.ownerAt(Cell(x, y)))
        assertNull(occ.ownerAt(Cell(0, 0)))
        assertNull(occ.ownerAt(Cell(3, 1)))
        assertEquals(12, occ.freeCells)
    }

    @Test fun isFree_checksBoundsAndEveryCell() {
        val occ = Occupancy.of(layout(app("a", x = 2, y = 2)), "p1", G4x4)
        assertTrue(occ.isFree(Cell(0, 0), Span(2, 2)))
        assertFalse(occ.isFree(Cell(1, 1), Span(2, 2)))
        assertFalse(occ.isFree(Cell(3, 3), Span(2, 1)))
        assertFalse(occ.isFree(Cell(-1, 0)))
    }

    @Test fun itemPokingOutMarksOnlyCellsInside() {
        val occ = Occupancy.of(layout(widget("w", x = 3, y = 3, w = 2, h = 2)), "p1", G4x4)
        assertEquals("w", occ.ownerAt(Cell(3, 3)))
        assertEquals(15, occ.freeCells)
    }

    @Test fun ignoringLeavesItemsOut() {
        val occ = Occupancy.of(layout(app("a"), app("b", x = 1)), "p1", G4x4, ignoring = setOf("a"))
        assertTrue(occ.isFree(Cell(0, 0)))
        assertFalse(occ.isFree(Cell(1, 0)))
    }

    @Test fun firstFreeCell_isReadingOrder() {
        val occ = Occupancy.of(layout(app("a"), app("b", x = 1), app("c", x = 3)), "p1", G4x4)
        assertEquals(Cell(2, 0), firstFreeCell(occ))
        assertEquals(Cell(0, 1), firstFreeCell(occ, Span(2, 1)))
    }

    @Test fun firstFreeCell_fullPageIsNull() {
        val occ = Occupancy.of(Layout(pages("p1"), fullPage(G4x4)), "p1", G4x4)
        assertNull(firstFreeCell(occ))
    }

    @Test fun nearestFreeCell_picksClosestThenReadingOrder() {
        // Row 0 full except (3,0); row 1 free.
        val occ = Occupancy.of(layout(app("a"), app("b", x = 1), app("c", x = 2)), "p1", G4x4)
        assertEquals(Cell(1, 1), nearestFreeCell(occ, Cell(1, 0)))
        // A free target is its own nearest cell.
        assertEquals(Cell(1, 1), nearestFreeCell(occ, Cell(1, 1)))
        // From (0,0): (0,1) is 1 away, (3,0) is 3 away.
        assertEquals(Cell(0, 1), nearestFreeCell(occ, Cell(0, 0)))
    }

    @Test fun nearestFreeCell_tieGoesToReadingOrder() {
        val occ = Occupancy.of(layout(app("m", x = 1, y = 1)), "p1", G4x4)
        // (1,0), (0,1), (2,1), (1,2) are all 1 away; (1,0) comes first in reading order.
        assertEquals(Cell(1, 0), nearestFreeCell(occ, Cell(1, 1)))
    }

    @Test fun nearestFreeCell_respectsSpan() {
        val occ = Occupancy.of(layout(app("a", x = 1), app("b", x = 1, y = 2)), "p1", G4x4)
        assertEquals(Cell(2, 0), nearestFreeCell(occ, Cell(1, 0), Span(2, 2)))
        assertNull(nearestFreeCell(Occupancy.of(Layout(pages("p1"), fullPage(G4x4)), "p1", G4x4), Cell(0, 0)))
    }

    @Test fun ownerAt_outsideTheGrid_isNobody() {
        val occ = Occupancy.of(layout(app("a")), "p1", G4x4)
        assertNull(occ.ownerAt(Cell(-1, 0)))
        assertNull(occ.ownerAt(Cell(0, -1)))
        assertNull(occ.ownerAt(Cell(4, 0)))
        assertNull(occ.ownerAt(Cell(0, 4)))
        assertEquals("a", occ.ownerAt(Cell(0, 0)))
    }

    @Test fun mark_onlyKeepsTheCellsInsideTheGrid_onEverySide() {
        val occ = Occupancy(G4x4)
        occ.mark("w", Cell(-1, -1), Span(2, 2))
        assertEquals(15, occ.freeCells)
        assertEquals("w", occ.ownerAt(Cell(0, 0)))
        occ.mark("v", Cell(3, 3), Span(3, 3))
        assertEquals(14, occ.freeCells)
        assertEquals("v", occ.ownerAt(Cell(3, 3)))
    }

    @Test fun isFree_aSpanThatPokesOutOnAnyEdge_isNotFree() {
        val occ = Occupancy(G4x4)
        assertFalse(occ.isFree(Cell(-1, 0)))
        assertFalse(occ.isFree(Cell(0, -1)))
        assertFalse(occ.isFree(Cell(3, 0), Span(2, 1)))
        assertFalse(occ.isFree(Cell(0, 3), Span(1, 2)))
        assertTrue(occ.isFree(Cell(2, 2), Span(2, 2)))
    }

    @Test fun aSpanLargerThanTheGrid_fitsNowhere() {
        val occ = Occupancy(G4x4)
        assertNull(firstFreeCell(occ, Span(5, 1)))
        assertNull(firstFreeCell(occ, Span(1, 5)))
        assertNull(nearestFreeCell(occ, Cell(0, 0), Span(5, 1)))
        assertNull(nearestFreeCell(occ, Cell(0, 0), Span(1, 5)))
        assertEquals("exactly the grid fits", Cell(0, 0), firstFreeCell(occ, Span(4, 4)))
    }

    @Test fun nearestFreeCell_onAFullGrid_isNull() {
        val occ = Occupancy.of(layout(*fullPage(G4x4).toTypedArray()), "p1", G4x4)
        assertNull(nearestFreeCell(occ, Cell(2, 2)))
    }

    @Test fun nearestFreeCell_aTargetOutsideTheGrid_findsTheNearestInsideCell() {
        val occ = Occupancy(G4x4)
        assertEquals(Cell(3, 0), nearestFreeCell(occ, Cell(9, -4)))
        assertEquals(Cell(0, 3), nearestFreeCell(occ, Cell(-9, 12)))
    }
}
