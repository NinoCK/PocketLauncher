package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FitTest {
    private val g5x5 = Grid(5, 5)
    private val dock5 = DockSpec(5)

    private fun Layout.ids() = items.map { it.id }.toSet()

    @Test fun fittingToTheOriginalGridIsExact() {
        val l = Layout(
            pages("p1", "p2"),
            listOf(app("a", x = 4, y = 4), widget("w", x = 0, y = 0, w = 3, h = 2), app("b", page = "p2", x = 2), docked("d", 4), folder("f", x = 1, y = 3), member("m1", "f", 0), member("m2", "f", 1)),
        )
        val fitted = fit(l, g5x5, dock5)
        assertTrue(fitted.isExact)
        assertEquals(l, fitted.layout)
    }

    @Test fun smallerGrid_movesWhatPokesOutToTheNearestFreeCell() {
        val l = layout(app("a"), app("b", x = 4, y = 0), app("c", x = 4, y = 4))
        val fitted = fit(l, G4x4, dock5)
        assertFalse(fitted.isExact)
        assertEquals(Cell(0, 0), fitted.layout.cellOf("a"))
        assertEquals(Cell(3, 0), fitted.layout.cellOf("b"))
        assertEquals(Cell(3, 3), fitted.layout.cellOf("c"))
        fitted.layout.assertValidOn(G4x4)
    }

    @Test fun fittingNeverChangesTheStoredLayout_andBackIsTheOriginal() {
        val l = layout(app("a", x = 4, y = 4), widget("w", x = 2, y = 0, w = 3, h = 3))
        val copy = l.copy()
        val small = fit(l, Grid(3, 3), DockSpec(3))
        assertNotEquals(l, small.layout)
        assertEquals(copy, l)
        // Going back to the old grid before any edit restores the original exactly.
        assertEquals(l, fit(small.source, g5x5, dock5).layout)
    }

    @Test fun tooBigWidget_shrinksWhenItsMinimumAllows() {
        val l = layout(widget("w", w = 5, h = 2, min = Span(2, 1)))
        val fitted = fit(l, G4x4, dock5).layout
        assertEquals(Span(4, 2), fitted.item("w")!!.span)
        assertEquals("p1", fitted.pageOf("w"))
    }

    @Test fun tooBigWidget_thatCantShrinkMovesToANewPage() {
        val l = layout(app("a"), widget("w", x = 0, y = 1, w = 5, h = 2, min = Span(5, 1)))
        val fitted = fit(l, G4x4, dock5).layout
        assertEquals(2, fitted.pages.size)
        assertEquals(fitted.pages[1].id, fitted.pageOf("w"))
        assertEquals(Cell(0, 0), fitted.cellOf("w"))
        // Drawn clamped to the grid on its own page; its stored span is untouched in the source.
        assertEquals(Span(4, 2), fitted.item("w")!!.span)
        assertEquals("p1", fitted.pageOf("a"))
    }

    @Test fun iconsThatRunOutOfCells_flowOntoNewPagesInReadingOrder() {
        // 25 icons on 5×5, shown on 4×4: 9 don't fit and go to a new page, in reading order of their stored cells.
        val items = fullPage(g5x5)
        val fitted = fit(Layout(pages("p1"), items), G4x4, dock5)
        val out = fitted.layout
        assertEquals(items.map { it.id }.toSet(), out.ids())
        assertEquals(2, out.pages.size)
        out.assertValidOn(G4x4)
        assertEquals(16, out.itemsOnPage("p1").size)
        val overflow = out.itemsOnPage(out.pages[1].id).sortedWith(compareBy({ it.cell.y }, { it.cell.x })).map { it.id }
        assertEquals(listOf("f4,0", "f4,1", "f4,2", "f4,3", "f0,4", "f1,4", "f2,4", "f3,4", "f4,4"), overflow)
    }

    @Test fun manyOverflowsAddSeveralPages_andNothingIsDropped() {
        val items = (0 until 3).flatMap { p -> fullPage(g5x5, page = "p$p", prefix = "p$p-") }
        val l = Layout(pages("p0", "p1", "p2"), items)
        val out = fit(l, Grid(3, 3), DockSpec(3)).layout
        assertEquals(l.ids(), out.ids())
        assertEquals(75, out.items.size)
        assertEquals(9, out.pages.size) // 75 icons need 9 pages of 9
        out.assertValidOn(Grid(3, 3))
        assertEquals((0 until 9).toList(), out.pages.map { it.position })
    }

    @Test fun fitIsDeterministic_forStablePagerKeys() {
        val l = Layout(pages("p1"), fullPage(g5x5))
        assertEquals(fit(l, G4x4, dock5), fit(l, G4x4, dock5))
    }

    @Test fun fewerDockSlots_fillGapsThenOverflow() {
        val l = Layout(pages("p1"), listOf(docked("a", 0), docked("b", 2), docked("c", 4), docked("d", 6)))
        val out = fit(l, G4x4, DockSpec(3)).layout
        assertEquals(mapOf("a" to 0, "b" to 2, "c" to 1), out.dockItems().associate { it.id to it.cell.x })
        // What finds no slot flows onto a new page, like icons that run out of cells.
        assertEquals(2, out.pages.size)
        assertEquals(out.pages[1].id, out.pageOf("d"))
        assertEquals(Cell(0, 0), out.cellOf("d"))
    }

    @Test fun dockOverflowGoesToANewPageWhenPagesAreFull() {
        val l = Layout(pages("p1"), fullPage(G4x4) + listOf(docked("a", 0), docked("b", 1)))
        val out = fit(l, G4x4, DockSpec(1)).layout
        assertEquals(2, out.pages.size)
        assertEquals(out.pages[1].id, out.pageOf("b"))
    }

    @Test fun orphans_areShownOnANewPage() {
        val l = Layout(pages("p1"), listOf(app("a"), app("lost", page = "gone", x = 2), member("m", "nofolder", 0)))
        val out = fit(l, G4x4, dock5).layout
        assertEquals(2, out.pages.size)
        assertEquals(out.pages[1].id, out.pageOf("lost"))
        assertEquals(out.pages[1].id, out.pageOf("m"))
    }

    @Test fun collidingStoredItemsAreSeparated() {
        val l = layout(app("a", x = 1, y = 1), app("b", x = 1, y = 1))
        val out = fit(l, G4x4, dock5).layout
        assertNotEquals(out.cellOf("a"), out.cellOf("b"))
        out.assertValidOn(G4x4)
    }

    @Test fun commitFitted_returnsTheFittedPositions() {
        val l = layout(app("a", x = 4, y = 4))
        val fitted = fit(l, G4x4, dock5)
        assertSame(fitted.layout, commitFitted(l, fitted))
    }

    @Test fun commitFitted_refitsWhenTheStoredLayoutMovedOn() {
        val l = layout(app("a", x = 4, y = 4))
        val fitted = fit(l, G4x4, dock5)
        val newer = l.copy(items = l.items + app("b", x = 4, y = 0))
        val committed = commitFitted(newer, fitted)
        assertEquals(Cell(3, 0), committed.cellOf("b"))
        assertEquals(Cell(3, 3), committed.cellOf("a"))
    }

    @Test fun afterCommit_theNewGridIsExact() {
        val l = Layout(pages("p1"), fullPage(g5x5))
        val committed = commitFitted(l, fit(l, G4x4, dock5))
        assertTrue(fit(committed, G4x4, dock5).isExact)
    }
}
