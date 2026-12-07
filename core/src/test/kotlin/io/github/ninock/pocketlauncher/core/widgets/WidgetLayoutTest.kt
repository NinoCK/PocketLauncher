package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.app
import io.github.ninock.pocketlauncher.core.layout.layout
import io.github.ninock.pocketlauncher.core.layout.pages
import io.github.ninock.pocketlauncher.core.layout.removeItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {
    private val grid = Grid(5, 5)
    private val any = Span(1, 1)
    private val big = Span(5, 5)

    private fun widget(id: String, x: Int, y: Int, w: Int, h: Int, widgetId: Int = 7, page: String = "p1", z: Int = 0) = LayoutItem(
        id,
        ItemKind.WIDGET,
        Container.Page(page),
        Cell(x, y),
        Span(w, h),
        z = z,
        target = ItemTarget.widget(widgetId, "pkg/pkg.W", 0),
    )

    // Resizing.

    @Test fun rightEdge_growsAndShrinks_snappingToCells() {
        val l = layout(widget("w", 1, 1, 2, 2))
        assertEquals(CellBounds(Cell(1, 1), Span(4, 2)), resizeBounds(l, "w", ResizeEdge.RIGHT, 2, any, big, grid))
        assertEquals(CellBounds(Cell(1, 1), Span(1, 2)), resizeBounds(l, "w", ResizeEdge.RIGHT, -1, any, big, grid))
    }

    @Test fun leftAndTopEdges_moveTheCorner_keepingTheOppositeEdge() {
        val l = layout(widget("w", 2, 2, 2, 2))
        assertEquals(CellBounds(Cell(0, 2), Span(4, 2)), resizeBounds(l, "w", ResizeEdge.LEFT, -2, any, big, grid))
        assertEquals(CellBounds(Cell(3, 2), Span(1, 2)), resizeBounds(l, "w", ResizeEdge.LEFT, 1, any, big, grid))
        assertEquals(CellBounds(Cell(2, 1), Span(2, 3)), resizeBounds(l, "w", ResizeEdge.TOP, -1, any, big, grid))
        assertEquals(CellBounds(Cell(2, 2), Span(2, 3)), resizeBounds(l, "w", ResizeEdge.BOTTOM, 1, any, big, grid))
    }

    @Test fun resizing_isLimitedByTheGrid() {
        val l = layout(widget("w", 3, 3, 2, 2))
        assertEquals(Span(2, 2), resizeBounds(l, "w", ResizeEdge.RIGHT, 3, any, big, grid)!!.span)
        assertEquals(Span(2, 2), resizeBounds(l, "w", ResizeEdge.BOTTOM, 4, any, big, grid)!!.span)
        val atOrigin = layout(widget("w", 0, 0, 2, 2))
        assertEquals(CellBounds(Cell(0, 0), Span(2, 2)), resizeBounds(atOrigin, "w", ResizeEdge.LEFT, -3, any, big, grid))
    }

    @Test fun resizing_isLimitedByTheMinimumAndMaximumSpans() {
        val l = layout(widget("w", 0, 0, 3, 2))
        assertEquals(Span(2, 2), resizeBounds(l, "w", ResizeEdge.RIGHT, -2, Span(2, 1), big, grid)!!.span)
        assertEquals(Span(4, 2), resizeBounds(l, "w", ResizeEdge.RIGHT, 2, any, Span(4, 3), grid)!!.span)
        assertEquals(Span(3, 3), resizeBounds(l, "w", ResizeEdge.BOTTOM, 3, any, Span(4, 3), grid)!!.span)
    }

    @Test fun aSpanOutsideTheLimits_isNeverForced() {
        // Fitted smaller than its declared minimum, or larger than its maximum: resizing the other axis leaves it be.
        val l = layout(widget("w", 0, 0, 1, 3))
        val bounds = resizeBounds(l, "w", ResizeEdge.RIGHT, 1, Span(2, 2), Span(4, 2), grid)!!
        assertEquals(Span(2, 3), bounds.span)
        assertEquals("shrinking stops at what it is", Span(1, 3), resizeBounds(l, "w", ResizeEdge.RIGHT, -1, Span(2, 2), Span(4, 2), grid)!!.span)
    }

    @Test fun growth_pushesNeighboursAside_insteadOfStoppingAtThem() {
        // I4: the owner found no resizing on a full home page, where every handle ran into an icon at once.
        val l = layout(widget("w", 0, 0, 2, 2), app("a", x = 3, y = 1), app("b", x = 0, y = 3))
        assertEquals("over a, which moves aside", Span(4, 2), resizeBounds(l, "w", ResizeEdge.RIGHT, 2, any, big, grid)!!.span)
        assertEquals("over b, which moves aside", Span(2, 4), resizeBounds(l, "w", ResizeEdge.BOTTOM, 2, any, big, grid)!!.span)
    }

    @Test fun growth_stopsWhereThePageCanMakeNoMoreRoom() {
        // A full 5×5 page but for the widget: growing has nowhere to push the icons, so it stays.
        val icons = (0 until 5).flatMap { y -> (0 until 5).map { x -> app("i$x,$y", x = x, y = y) } }.filterNot { it.cell.x < 2 && it.cell.y < 2 }
        val l = layout(widget("w", 0, 0, 2, 2), *icons.toTypedArray())
        assertEquals(Span(2, 2), resizeBounds(l, "w", ResizeEdge.RIGHT, 2, any, big, grid)!!.span)
        // With one free cell left, one more column fits only if the icons it covers can go somewhere: they can't.
        val roomy = layout(widget("w", 0, 0, 2, 2), *icons.filterNot { it.id == "i4,4" || it.id == "i4,3" }.toTypedArray())
        assertEquals("two free cells take the two icons of column 2", Span(3, 2), resizeBounds(roomy, "w", ResizeEdge.RIGHT, 2, any, big, grid)!!.span)
    }

    @Test fun resizeWidget_writesTheBounds_pushingWhatItCovers() {
        val l = layout(widget("w", 0, 0, 2, 2), app("a", x = 3, y = 0), app("c", x = 2, y = 1))
        val grown = resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(3, 2)), grid)!!
        assertEquals(Span(3, 2), grown.item("w")!!.span)
        assertEquals(Cell(0, 0), grown.item("w")!!.cell)
        // c stood in the new column: it moved aside, and nothing overlaps or is lost.
        assertTrue(grown.item("c")!!.cell.x >= 3 || grown.item("c")!!.cell.y >= 2)
        assertEquals(l.items.map { it.id }, grown.items.map { it.id })
        val wider = resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(4, 2)), grid)!!
        assertEquals("covers a too, which moves aside", Span(4, 2), wider.item("w")!!.span)
        listOf(grown, wider).forEach { out ->
            val cells = out.items.flatMap { item -> (0 until item.span.w).flatMap { dx -> (0 until item.span.h).map { dy -> Cell(item.cell.x + dx, item.cell.y + dy) } } }
            assertEquals("no overlap", cells.size, cells.toSet().size)
            assertTrue("inside", cells.all { it.x in 0 until 5 && it.y in 0 until 5 })
        }
        assertNull("leaves the grid", resizeWidget(l, "w", CellBounds(Cell(4, 0), Span(2, 2)), grid))
        assertNull("not a widget", resizeWidget(l, "a", CellBounds(Cell(3, 0), Span(2, 1)), grid))
        assertSame("unchanged", l, resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(2, 2)), grid))
    }

    @Test fun resizeWidget_refusesWhenThePageHasNoRoom() {
        val icons = (0 until 5).flatMap { y -> (0 until 5).map { x -> app("i$x,$y", x = x, y = y) } }.filterNot { it.cell.x < 2 && it.cell.y < 2 }
        val l = layout(widget("w", 0, 0, 2, 2), *icons.toTypedArray())
        assertNull(resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(3, 2)), grid))
        // Shrinking always fits.
        assertEquals(Span(1, 2), resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(1, 2)), grid)!!.item("w")!!.span)
    }

    // Padding.

    @Test fun padding_isOnByDefault_andSetPerWidget() {
        val l = layout(widget("w", 0, 0, 2, 2), widget("v", 2, 0, 2, 2, widgetId = 8), app("a", x = 4))
        assertTrue(l.item("w")!!.widgetPadding)
        val off = setWidgetPadding(l, "w", false)!!
        assertFalse(off.item("w")!!.widgetPadding)
        assertTrue("the other widget keeps its own", off.item("v")!!.widgetPadding)
        assertEquals("nothing else changes", l.items.map { it.copy(widgetPadding = true) }, off.items.map { it.copy(widgetPadding = true) })
        assertSame("already off", off, setWidgetPadding(off, "w", false))
        assertTrue(setWidgetPadding(off, "w", true)!!.item("w")!!.widgetPadding)
        assertNull("not a widget", setWidgetPadding(l, "a", false))
        assertNull("no such item", setWidgetPadding(l, "nope", false))
    }

    @Test fun padding_followsTheWidgetThroughMovesAndResizes() {
        val l = setWidgetPadding(layout(widget("w", 0, 0, 2, 2), app("a", x = 2, y = 0)), "w", false)!!
        val grown = resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(3, 2)), grid)!!
        assertFalse(grown.item("w")!!.widgetPadding)
    }

    @Test fun resizeEdges_onlyAlongAxesTheWidgetMayChange() {
        assertEquals(
            listOf(ResizeEdge.LEFT, ResizeEdge.RIGHT, ResizeEdge.TOP, ResizeEdge.BOTTOM),
            resizeEdges(Span(1, 1), Span(4, 4)),
        )
        assertEquals("width only", listOf(ResizeEdge.LEFT, ResizeEdge.RIGHT), resizeEdges(Span(1, 1), Span(4, 1)))
        assertEquals("not resizable", emptyList<ResizeEdge>(), resizeEdges(Span(2, 2), Span(2, 2)))
    }

    @Test fun anAxisOfOneSize_keepsTheWidgetsSpan_evenWhenItDiffersFromThatSize() {
        // I fix wave (review M9): a widget placed before the Padding's inset is 1 cell tall; its provider, which can't
        // be resized vertically, now asks for 2 with the inset counted. Its height stays, it has no handles there, and
        // dragging the bottom edge doesn't grow it.
        val l = layout(widget("w", 0, 0, 2, 1))
        assertEquals("no handles on the fixed axis", listOf(ResizeEdge.LEFT, ResizeEdge.RIGHT), resizeEdges(Span(1, 2), Span(4, 2)))
        assertEquals(CellBounds(Cell(0, 0), Span(2, 1)), resizeBounds(l, "w", ResizeEdge.BOTTOM, 2, Span(1, 2), Span(4, 2), grid))
        assertEquals(CellBounds(Cell(0, 0), Span(2, 1)), resizeBounds(l, "w", ResizeEdge.TOP, -1, Span(1, 2), Span(4, 2), grid))
        // The other axis still resizes, the fixed one staying as it is.
        assertEquals(Span(3, 1), resizeBounds(l, "w", ResizeEdge.RIGHT, 1, Span(1, 2), Span(4, 2), grid)!!.span)
    }

    // Stacking.

    @Test fun overlapsAnother_onlyForItemsSharingCells_onTheSamePage() {
        val l = Layout(
            pages("p1", "p2"),
            listOf(widget("a", 0, 0, 3, 3), widget("b", 2, 2, 2, 2), widget("c", 4, 4, 1, 1), widget("d", 0, 0, 2, 2, page = "p2")),
        )
        assertTrue(overlapsAnother(l, "a"))
        assertTrue(overlapsAnother(l, "b"))
        assertFalse(overlapsAnother(l, "c"))
        assertFalse("alone on its page", overlapsAnother(l, "d"))
    }

    @Test fun bringToFront_andSendToBack_moveZPastWhatItOverlaps() {
        val l = layout(widget("a", 0, 0, 3, 3, z = 0), widget("b", 2, 2, 2, 2, z = 1), widget("c", 4, 4, 1, 1, z = 9))
        val front = bringToFront(l, "a")
        assertEquals(2, front.item("a")!!.z)
        assertSame("already on top", front, bringToFront(front, "a"))
        val back = sendToBack(l, "b")
        assertEquals(-1, back.item("b")!!.z)
        assertSame("nothing overlaps c", l, bringToFront(l, "c"))
    }

    // Widget ids and the orphan sweep.

    @Test fun widgetIds_andWhatAnEditRemoved() {
        val before = layout(widget("a", 0, 0, 2, 2, widgetId = 11), widget("b", 2, 0, 2, 2, widgetId = 12), app("x", x = 4))
        assertEquals(setOf(11, 12), widgetIds(before))
        assertEquals(setOf(12), widgetIdsRemoved(before, removeItem(before, "b")))
        assertTrue(widgetIdsRemoved(before, removeItem(before, "x")).isEmpty())
    }

    // Resizing: what is not on a page, and what leaves it.

    @Test fun resizeBounds_forAMissingItem_isNull_andForOneNotOnAPage_itsCurrentBounds() {
        assertNull(resizeBounds(layout(), "nope", ResizeEdge.RIGHT, 1, any, big, grid))
        val inStack = widget("w", 0, 0, 2, 2).copy(container = Container.Stack("s"))
        assertEquals(CellBounds(Cell(0, 0), Span(2, 2)), resizeBounds(layout(inStack), "w", ResizeEdge.RIGHT, 1, any, big, grid))
    }

    @Test fun resizeBounds_aZeroDelta_changesNothing_onEveryEdge() {
        val l = layout(widget("w", 1, 1, 2, 2))
        for (edge in ResizeEdge.values()) assertEquals(CellBounds(Cell(1, 1), Span(2, 2)), resizeBounds(l, "w", edge, 0, any, big, grid))
    }

    @Test fun resizeBounds_oneSizeAlongAnAxis_keepsTheSpanThere_onEveryEdge() {
        val l = layout(widget("w", 1, 1, 3, 2))
        // Width 2..2 and height 1..4: left and right edges have no handle, top and bottom resize.
        assertEquals(CellBounds(Cell(1, 1), Span(3, 2)), resizeBounds(l, "w", ResizeEdge.LEFT, 1, Span(2, 1), Span(2, 4), grid))
        assertEquals(CellBounds(Cell(1, 1), Span(3, 2)), resizeBounds(l, "w", ResizeEdge.RIGHT, 1, Span(2, 1), Span(2, 4), grid))
        assertEquals(CellBounds(Cell(1, 1), Span(3, 3)), resizeBounds(l, "w", ResizeEdge.BOTTOM, 1, Span(2, 1), Span(2, 4), grid))
    }

    @Test fun resizeBounds_shrinkingFromTheLeftOrTop_stopsAtTheMinimum() {
        val l = layout(widget("w", 1, 1, 3, 3))
        assertEquals(CellBounds(Cell(2, 1), Span(2, 3)), resizeBounds(l, "w", ResizeEdge.LEFT, 5, Span(2, 2), big, grid))
        assertEquals(CellBounds(Cell(1, 2), Span(3, 2)), resizeBounds(l, "w", ResizeEdge.TOP, 5, Span(2, 2), big, grid))
    }

    @Test fun resizeWidget_aMissingItem_orOneThatIsNoWidgetOrNotOnAPage_isNull() {
        val inStack = widget("w", 0, 0, 2, 2).copy(container = Container.Stack("s"))
        val docked = widget("d", 0, 0, 1, 1).copy(container = Container.Dock)
        val l = layout(inStack, docked)
        val to = CellBounds(Cell(0, 0), Span(1, 1))
        assertNull(resizeWidget(l, "nope", to, grid))
        assertNull(resizeWidget(l, "w", to, grid))
        assertNull(resizeWidget(l, "d", to, grid))
    }

    @Test fun resizeWidget_boundsThatPokeOutOnAnyEdge_areRefused() {
        val l = layout(widget("w", 1, 1, 2, 2))
        assertNull("left", resizeWidget(l, "w", CellBounds(Cell(-1, 1), Span(2, 2)), grid))
        assertNull("top", resizeWidget(l, "w", CellBounds(Cell(1, -1), Span(2, 2)), grid))
        assertNull("right", resizeWidget(l, "w", CellBounds(Cell(4, 1), Span(2, 2)), grid))
        assertNull("bottom", resizeWidget(l, "w", CellBounds(Cell(1, 4), Span(2, 2)), grid))
        assertEquals("flush with the right and bottom edges is fine", Cell(3, 3), resizeWidget(l, "w", CellBounds(Cell(3, 3), Span(2, 2)), grid)!!.item("w")!!.cell)
    }

    @Test fun resizeWidget_toAFreeSpot_movesNothingElse() {
        val l = layout(widget("w", 0, 0, 2, 2), app("a", x = 4, y = 4))
        val out = resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(3, 3)), grid)!!
        assertEquals(l.item("a"), out.item("a"))
        assertEquals(listOf("w", "a"), out.items.map { it.id })
    }

    @Test fun resizeWidget_keepsEveryItemsPlaceInTheList_whenOthersAreDisplaced() {
        val l = layout(app("a", x = 3, y = 0), widget("w", 0, 0, 2, 2), app("b", x = 2, y = 0))
        val out = resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(3, 2)), grid)!!
        assertEquals(listOf("a", "w", "b"), out.items.map { it.id })
        assertEquals(Span(3, 2), out.item("w")!!.span)
    }

    @Test fun resizeWidget_aStack_resizesAsAWhole_itsWidgetsTakingTheNewSpan() {
        val stack = LayoutItem("s", ItemKind.STACK, Container.Page("p1"), Cell(0, 0), Span(2, 2))
        val a = widget("a", 0, 0, 2, 2).copy(container = Container.Stack("s"), rank = 0)
        val b = widget("b", 0, 0, 2, 2, widgetId = 8).copy(container = Container.Stack("s"), rank = 1)
        val out = resizeWidget(layout(stack, a, b), "s", CellBounds(Cell(0, 0), Span(3, 2)), grid)!!
        assertEquals(Span(3, 2), out.item("s")!!.span)
        assertEquals(listOf(Span(3, 2), Span(3, 2)), listOf(out.item("a")!!.span, out.item("b")!!.span))
    }

    // Overlap and stacking order.

    @Test fun overlapsAnother_aMissingItem_orOneNotOnAPage_isFalse() {
        val docked = widget("d", 0, 0, 1, 1).copy(container = Container.Dock)
        val l = layout(widget("a", 0, 0, 2, 2), docked)
        assertFalse(overlapsAnother(l, "nope"))
        assertFalse(overlapsAnother(l, "d"))
    }

    @Test fun overlapsAnother_neighboursThatOnlyTouch_dontOverlap_onAnySide() {
        val l = layout(widget("m", 2, 2, 2, 2), widget("l", 0, 2, 2, 2), widget("r", 4, 2, 1, 2), widget("t", 2, 0, 2, 2), widget("b", 2, 4, 2, 1))
        assertFalse(overlapsAnother(l, "m"))
        val oneCell = layout(widget("m", 2, 2, 2, 2), widget("c", 3, 3, 2, 2))
        assertTrue("sharing one corner cell", overlapsAnother(oneCell, "m"))
    }

    @Test fun bringToFront_andSendToBack_ofAMissingItem_orOneOnNoPage_areTheLayoutItself() {
        val inStack = widget("w", 0, 0, 2, 2).copy(container = Container.Stack("s"))
        val l = layout(inStack, widget("a", 0, 0, 2, 2))
        assertSame(l, bringToFront(l, "nope"))
        assertSame(l, sendToBack(l, "nope"))
        assertSame("a stack member has no page to be in front on", l, bringToFront(l, "w"))
        assertSame(l, sendToBack(l, "w"))
    }

    @Test fun sendToBack_alreadyBelowEverything_isTheLayoutItself_andNothingOverlappingToo() {
        val l = layout(widget("a", 0, 0, 3, 3, z = -2), widget("b", 2, 2, 2, 2, z = 1), widget("c", 4, 4, 1, 1))
        assertSame(l, sendToBack(l, "a"))
        assertSame("nothing overlaps c", l, sendToBack(l, "c"))
    }

    @Test fun bringToFront_andSendToBack_aTieInZ_goesPastItByOne() {
        val l = layout(widget("a", 0, 0, 2, 2, z = 3), widget("b", 1, 1, 2, 2, z = 3))
        assertEquals(4, bringToFront(l, "a").item("a")!!.z)
        assertEquals(2, sendToBack(l, "a").item("a")!!.z)
    }

    @Test fun bringToFront_overSeveralOverlapping_goesAboveTheHighest() {
        val l = layout(widget("a", 0, 0, 3, 3), widget("b", 1, 1, 1, 1, z = 5), widget("c", 2, 2, 1, 1, z = 2))
        assertEquals(6, bringToFront(l, "a").item("a")!!.z)
        assertSame("already above the only thing it overlaps", l, bringToFront(l, "c"))
    }

    @Test fun widgetIds_onlyCountWidgets_notAnAppThatCarriesAnId() {
        val odd = app("a").copy(target = ItemTarget.widget(99, "pkg/pkg.W", 0))
        assertEquals(emptySet<Int>(), widgetIds(layout(odd)))
        assertEquals(setOf(5), widgetIds(layout(odd, widget("w", 0, 0, 2, 2, widgetId = 5))))
        assertEquals(emptySet<Int>(), widgetIds(Layout.EMPTY))
    }

    @Test fun resizeWidget_whenOnlyTheWidgetItselfCouldMove_isRefusedNotRelocated() {
        // "big" is wider than this 4×4 grid, so it can be neither pushed nor moved; the free 1×2 spot lower down is no
        // answer to "grow in place".
        val small = Grid(4, 4)
        val l = layout(widget("w", 0, 0, 1, 1), widget("big", 0, 1, 5, 1, widgetId = 8))
        assertNull(resizeWidget(l, "w", CellBounds(Cell(0, 0), Span(1, 2)), small))
    }

    @Test fun bringToFront_andSendToBack_dontDependOnTheOrderOfWhatItOverlaps() {
        val ascending = layout(widget("a", 0, 0, 4, 4, z = 3), widget("b", 0, 0, 1, 1, z = 2), widget("c", 1, 1, 1, 1, z = 5))
        val descending = layout(widget("a", 0, 0, 4, 4, z = 3), widget("b", 0, 0, 1, 1, z = 5), widget("c", 1, 1, 1, 1, z = 2))
        for (l in listOf(ascending, descending)) {
            assertEquals(6, bringToFront(l, "a").item("a")!!.z)
            assertEquals(1, sendToBack(l, "a").item("a")!!.z)
        }
    }
}
