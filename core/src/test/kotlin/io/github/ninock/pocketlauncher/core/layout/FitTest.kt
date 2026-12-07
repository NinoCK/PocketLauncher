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

    /**
     * I4 (change 9): the owner lowers home from 5 columns to 4 (Auto's dock follows: 5 slots to 4). A full first page,
     * a 5-wide widget that may shrink, one that may not, a large folder in the last two columns, a small folder with
     * its apps, and a full dock: whatever no longer fits takes the nearest free cell on its page, or flows onto new
     * pages at the end, and nothing is lost.
     */
    @Test fun fiveColumnsLoweredToFour_refitsEverything_andLosesNothing() {
        val five = Grid(5, 6)
        val four = Grid(4, 6)
        val firstPage = (0 until 4).flatMap { y -> (0 until 5).map { x -> app("a$x,$y", "p1", x, y) } }
        val large = folder("big", page = "p2", x = 3, y = 0).copy(span = Span(2, 2), folderStyle = FolderStyle.LARGE_4)
        val l = Layout(
            pages("p1", "p2"),
            firstPage + listOf(
                widget("shrinks", page = "p1", x = 0, y = 4, w = 5, h = 2, min = Span(3, 1)),
                large,
                member("m1", "big", 0), member("m2", "big", 1),
                widget("stiff", page = "p2", x = 0, y = 2, w = 5, h = 1, min = Span(5, 1)),
                folder("small", page = "p2", x = 4, y = 4),
                member("s1", "small", 0), member("s2", "small", 1),
            ) + (0 until 5).map { docked("d$it", it) },
        )
        five.let { l.assertValidOn(it) }
        val fitted = fit(l, four, DockSpec(4))
        val out = fitted.layout

        // Nothing is lost, and everything placed on a page is inside the 4 columns without overlapping.
        assertEquals(l.ids(), out.ids())
        out.assertValidOn(four)
        out.items.filter { it.container is Container.Page }.forEach { assertTrue("${it.id} inside", it.cell.x + it.span.w <= 4) }
        // The first page keeps its first four columns where they were; the fifth column's apps take the page's free
        // cells (the two bottom rows), so the widget there, 4 wide now, has no room left and flows onto a new page.
        (0 until 4).forEach { y -> (0 until 4).forEach { x -> assertEquals(Cell(x, y), out.cellOf("a$x,$y")) } }
        (0 until 4).forEach { y ->
            assertEquals("a4,$y stays on its page", "p1", out.pageOf("a4,$y"))
            assertTrue("a4,$y in the free rows", out.cellOf("a4,$y").y >= 4)
        }
        val overflowPages = out.pages.drop(2).map { it.id }.toSet()
        assertTrue(out.pageOf("shrinks") in overflowPages)
        assertEquals("the widget shrinks to the 4 columns, as its minimum allows", Span(4, 2), out.item("shrinks")!!.span)
        // The large folder pulls back inside its page, still 2×2 and large, with its apps.
        assertEquals("p2", out.pageOf("big"))
        assertEquals(Cell(2, 0), out.cellOf("big"))
        assertEquals(FolderStyle.LARGE_4, out.item("big")!!.folderStyle)
        assertEquals(listOf("m1", "m2"), out.folderMembers("big").map { it.id })
        assertEquals("p2", out.pageOf("small"))
        assertEquals(listOf("s1", "s2"), out.folderMembers("small").map { it.id })
        // The widget that can't shrink gets a page of its own, drawn clamped to the grid.
        assertTrue(out.pageOf("stiff") in overflowPages)
        assertEquals(Span(4, 1), out.item("stiff")!!.span)
        // Four dock slots: the fifth app flows onto a new page too.
        assertEquals((0 until 4).map { "d$it" }, out.dockItems().map { it.id })
        assertTrue(out.pageOf("d4") in overflowPages)
        // Until the first edit the stored layout is untouched, and going back to 5 columns gives it back exactly.
        assertEquals(l, fit(fitted.source, five, dock5).layout)
        // The first edit stores the fitted positions; from then on 4 columns are exact.
        assertTrue(fit(commitFitted(l, fitted), four, DockSpec(4)).isExact)
    }

    // Dock items that don't sit in a slot of their own.

    private val dock4 = DockSpec(4)

    private fun Layout.dockSlots() = dockItems().associate { it.id to it.cell.x }

    @Test fun aDockItemBeyondTheSlots_takesTheLastFreeSlot() {
        val out = fit(Layout(pages("p1"), listOf(docked("a", 9))), G4x4, dock4).layout
        assertEquals(mapOf("a" to 3), out.dockSlots())
    }

    @Test fun aDockItemWithANegativeSlot_takesTheFirstFreeSlot() {
        val out = fit(Layout(pages("p1"), listOf(docked("a", -2))), G4x4, dock4).layout
        assertEquals(mapOf("a" to 0), out.dockSlots())
    }

    @Test fun twoDockItemsInOneSlot_theLaterTakesTheNearestFreeOne_rightBeforeLeft() {
        val atLeftEdge = Layout(pages("p1"), listOf(docked("a", 0), docked("b", 0), docked("c", 1)))
        assertEquals(mapOf("a" to 0, "c" to 1, "b" to 2), fit(atLeftEdge, G4x4, dock4).layout.dockSlots())
        val atRightEdge = Layout(pages("p1"), listOf(docked("a", 3), docked("b", 3)))
        assertEquals(mapOf("b" to 2, "a" to 3), fit(atRightEdge, G4x4, dock4).layout.dockSlots())
        val inTheMiddle = Layout(pages("p1"), listOf(docked("a", 1), docked("b", 1)))
        assertEquals("a tie goes right", mapOf("a" to 1, "b" to 2), fit(inTheMiddle, G4x4, dock4).layout.dockSlots())
    }

    @Test fun aDockItemWithARowOrASpan_isPutBackInItsSlotAsOneByOne() {
        val skewed = docked("a", 1).copy(cell = Cell(1, 2))
        val big = docked("b", 3).copy(span = Span(2, 1))
        val out = fit(Layout(pages("p1"), listOf(skewed, big)), G4x4, dock4).layout
        assertEquals(mapOf("a" to 1, "b" to 3), out.dockSlots())
        assertEquals(listOf(Cell(1, 0), Cell(3, 0)), out.dockItems().map { it.cell })
        assertEquals(listOf(Span.ONE, Span.ONE), out.dockItems().map { it.span })
    }

    @Test fun aWidgetInTheDock_goesToANewPage_insideTheGrid() {
        val inDock = widget("w", w = 2, h = 1).copy(container = Container.Dock, cell = Cell(0, 0))
        val out = fit(Layout(pages("p1"), listOf(inDock)), G4x4, dock4).layout
        assertEquals(2, out.pages.size)
        assertEquals(out.pages.last().id, out.pageOf("w"))
        assertEquals(Span(2, 1), out.item("w")!!.span)
    }

    // Containers that can't be owners.

    @Test fun aFolderInsideAFolder_isNoOwner_soItsMembersFlowOntoANewPage() {
        val nested = folder("g").copy(container = Container.Folder("f"), rank = 2)
        val l = layout(folder("f"), member("m1", "f", 0), member("m2", "f", 1), nested, member("x", "g", 0))
        val out = fit(l, G4x4, dock4).layout
        assertEquals("the nested folder stays in its folder", Container.Folder("f"), out.item("g")!!.container)
        assertEquals(2, out.pages.size)
        assertEquals(out.pages.last().id, out.pageOf("x"))
    }

    @Test fun aStackInsideAStack_isNoOwner_soItsWidgetsFlowOntoANewPage() {
        val outer = LayoutItem("s", ItemKind.STACK, Container.Page("p1"), span = Span(2, 2))
        val inner = LayoutItem("s2", ItemKind.STACK, Container.Stack("s"), span = Span(2, 2))
        val inside = widget("w", w = 2, h = 2).copy(container = Container.Stack("s2"))
        val out = fit(layout(outer, inner, inside), G4x4, dock4).layout
        assertEquals(Container.Stack("s"), out.item("s2")!!.container)
        assertEquals(out.pages.last().id, out.pageOf("w"))
        assertEquals(2, out.pages.size)
    }

    @Test fun aStackWhoseWidgetsAlreadyHaveItsSpan_isExact() {
        val l = layout(
            LayoutItem("s", ItemKind.STACK, Container.Page("p1"), Cell(1, 1), Span(2, 2)),
            widget("a", w = 2, h = 2).copy(container = Container.Stack("s"), cell = Cell.ORIGIN, rank = 0),
            widget("b", w = 2, h = 2).copy(container = Container.Stack("s"), cell = Cell.ORIGIN, rank = 1),
        )
        assertTrue(fit(l, G4x4, dock4).isExact)
    }

    // New page ids.

    @Test fun aLayoutWithoutPages_putsItsOrphansOnOneNewPage() {
        val out = fit(Layout(emptyList(), listOf(app("a", page = "gone"), app("b", page = "gone", x = 1))), G4x4, dock4).layout
        assertEquals(1, out.pages.size)
        assertEquals(0, out.pages.single().position)
        assertEquals(out.pages.single().id, out.pageOf("a"))
        assertEquals(Cell(0, 0), out.cellOf("a"))
        assertEquals(Cell(1, 0), out.cellOf("b"))
    }

    @Test fun aNewPageIdThatAlreadyExists_isSteppedOverNotReused() {
        // The first id fit would pick for a layout ending in page "last" is already a page of the layout.
        val taken = java.util.UUID.nameUUIDFromBytes("pocketlauncher-fit:last:0".toByteArray()).toString()
        val l = layout(app("a", page = "gone"), pageIds = listOf(taken, "last"))
        val out = fit(l, G4x4, dock4).layout
        assertEquals(3, out.pages.size)
        assertEquals(out.pages.size, out.pages.map { it.id }.toSet().size)
        assertEquals(java.util.UUID.nameUUIDFromBytes("pocketlauncher-fit:last:1000".toByteArray()).toString(), out.pageOf("a"))
    }
}
