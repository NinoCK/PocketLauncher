package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DockTest {
    private val five = DockSpec(5)

    private fun Layout.slots(): Map<String, Int> = dockItems().associate { it.id to it.cell.x }

    @Test fun place_inAnEmptySlot() {
        val out = dockPlace(Layout(pages("p1"), listOf(docked("a", 0))), app("n"), 3, five)!!
        assertEquals(mapOf("a" to 0, "n" to 3), out.slots())
        assertEquals(Container.Dock, out.item("n")!!.container)
    }

    @Test fun place_onATakenSlotShiftsTowardTheNearestGap() {
        // a b _ c d: dropping on b's slot shifts b right into the gap.
        val l = Layout(pages("p1"), listOf(docked("a", 0), docked("b", 1), docked("c", 3), docked("d", 4)))
        assertEquals(mapOf("a" to 0, "n" to 1, "b" to 2, "c" to 3, "d" to 4), dockPlace(l, app("n"), 1, five)!!.slots())
        // _ a b c d: dropping on c's slot shifts a, b (and c) left.
        val m = Layout(pages("p1"), listOf(docked("a", 1), docked("b", 2), docked("c", 3), docked("d", 4)))
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 2, "n" to 3, "d" to 4), dockPlace(m, app("n"), 3, five)!!.slots())
    }

    @Test fun place_fullDockOrWidgetOrBadSlotIsNull() {
        val full = Layout(pages("p1"), (0 until 5).map { docked("d$it", it) })
        assertNull(dockPlace(full, app("n"), 2, five))
        assertNull(dockPlace(Layout(pages("p1"), emptyList()), widget("w", w = 1, h = 1), 0, five))
        assertNull(dockPlace(Layout(pages("p1"), emptyList()), app("n"), 5, five))
        assertNull(dockPlace(Layout(pages("p1"), emptyList()), app("n"), -1, five))
    }

    @Test fun move_withinAFullDockUsesTheVacatedSlot() {
        val full = Layout(pages("p1"), (0 until 5).map { docked("d$it", it) })
        val out = dockMove(full, "d0", 3, five)!!
        assertEquals(mapOf("d1" to 0, "d2" to 1, "d3" to 2, "d0" to 3, "d4" to 4), out.slots())
    }

    @Test fun move_fromAPageIntoTheDock() {
        val l = layout(app("a", x = 2), docked("d", 0))
        val out = dockMove(l, "a", 0, five)!!
        assertEquals(mapOf("a" to 0, "d" to 1), out.slots())
        assertEquals(emptyList<LayoutItem>(), out.itemsOnPage("p1"))
    }

    @Test fun remove_onlyDockItems() {
        val l = layout(app("a"), docked("d", 0))
        assertEquals(listOf("a"), dockRemove(l, "d").items.map { it.id })
        assertSame(l, dockRemove(l, "a"))
    }

    @Test fun place_onTheLastSlot_shiftsLeftWhenTheGapIsOnlyThere() {
        // Slots 1..3 are taken and slot 0 is the only gap: dropping on slot 3 moves c, b and a one step left.
        val l = Layout(pages("p1"), listOf(docked("a", 1), docked("b", 2), docked("c", 3)))
        val out = dockPlace(l, app("n"), 3, DockSpec(4))!!
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 2, "n" to 3), out.slots())
    }

    @Test fun place_withGapsBothSidesAtTheSameDistance_shiftsRight() {
        val l = Layout(pages("p1"), listOf(docked("a", 2)))
        val out = dockPlace(l, app("n"), 2, DockSpec(5))!!
        assertEquals(mapOf("a" to 3, "n" to 2), out.slots())
    }

    @Test fun place_withTheNearerGapOnTheLeft_shiftsLeft() {
        val l = Layout(pages("p1"), listOf(docked("a", 1), docked("b", 2), docked("c", 3), docked("d", 4)))
        val out = dockPlace(l, app("n"), 2, DockSpec(6))!!
        assertEquals("the gap at 0 is nearer than the one at 5", mapOf("a" to 0, "b" to 1, "n" to 2, "c" to 3, "d" to 4), out.slots())
    }

    @Test fun place_slotsPastTheDockOrBelowZero_areRefused() {
        val l = Layout(pages("p1"), emptyList())
        assertNull(dockPlace(l, app("n"), -1, five))
        assertNull(dockPlace(l, app("n"), 5, five))
    }

    @Test fun place_aStoredDockItemOutsideTheDock_isIgnoredWhenLookingForRoom() {
        // "far" sits in slot 9 of a 3-slot dock (the dock shrank): it takes no slot, and the others shift among 0..2.
        val l = Layout(pages("p1"), listOf(docked("a", 0), docked("b", 1), docked("far", 9)))
        val out = dockPlace(l, app("n"), 0, DockSpec(3))!!
        assertEquals(mapOf("n" to 0, "a" to 1, "b" to 2, "far" to 9), out.slots())
    }

    @Test fun place_aSmallFolder_goesInTheDock_aWidgetDoesNot() {
        val l = Layout(pages("p1"), emptyList())
        assertEquals(Container.Dock, dockPlace(l, folder("f"), 0, five)!!.item("f")!!.container)
        assertNull(dockPlace(l, widget("w", w = 1, h = 1), 0, five))
    }

    @Test fun move_aMissingItem_isNull() {
        assertNull(dockMove(layout(app("a")), "nope", 0, five))
    }

    @Test fun remove_aMissingId_isTheLayoutItself() {
        val l = layout(docked("d", 0))
        assertSame(l, dockRemove(l, "nope"))
    }

    @Test fun place_aStoredDockItemWithANegativeSlot_isIgnoredWhenLookingForRoom() {
        val l = Layout(pages("p1"), listOf(docked("a", 0), docked("odd", -1)))
        val out = dockPlace(l, app("n"), 0, DockSpec(3))!!
        assertEquals(mapOf("n" to 0, "a" to 1, "odd" to -1), out.slots())
    }
}
