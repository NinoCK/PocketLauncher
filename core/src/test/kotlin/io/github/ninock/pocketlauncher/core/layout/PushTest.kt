package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushTest {
    @Test fun freeTarget_displacesNothing() {
        val plan = planMove(layout(app("a")), app("n"), "p1", Cell(2, 2), G4x4)!!
        assertEquals(MovePlan("p1", Cell(2, 2), emptyMap()), plan)
    }

    @Test fun singleBlocker_isPushedRight() {
        val out = moveTo(layout(app("a"), app("b", x = 1)), app("n"), "p1", Cell(1, 0), G4x4)!!
        assertEquals(Cell(1, 0), out.cellOf("n"))
        assertEquals(Cell(2, 0), out.cellOf("b"))
        assertEquals(Cell(0, 0), out.cellOf("a"))
    }

    @Test fun pushChain_cascadesThroughTheRow() {
        val l = layout(app("a"), app("b", x = 1), app("c", x = 2))
        val plan = planMove(l, app("n"), "p1", Cell(0, 0), G4x4)!!
        assertEquals(mapOf("a" to Cell(1, 0), "b" to Cell(2, 0), "c" to Cell(3, 0)), plan.displaced)
        moveTo(l, app("n"), "p1", Cell(0, 0), G4x4)!!.assertValidOn(G4x4)
    }

    @Test fun chainThatWouldLeaveTheGrid_triesTheOtherWay() {
        val l = layout(app("a", x = 1), app("b", x = 2), app("c", x = 3))
        val out = moveTo(l, app("n"), "p1", Cell(1, 0), G4x4)!!
        assertEquals(Cell(0, 0), out.cellOf("a"))
        assertEquals(Cell(2, 0), out.cellOf("b"))
        assertEquals(Cell(3, 0), out.cellOf("c"))
    }

    @Test fun widgetPushesTheIconsItLandsOn() {
        val l = layout(app("a"), app("b", x = 1, y = 1))
        val out = moveTo(l, widget("w", page = "x", w = 2, h = 2), "p1", Cell(0, 0), G4x4)!!
        assertEquals(Cell(2, 0), out.cellOf("a"))
        assertEquals(Cell(2, 1), out.cellOf("b"))
        out.assertValidOn(G4x4)
    }

    @Test fun iconPushesAWidgetTheWayThatFits() {
        val l = layout(widget("w", w = 2, h = 2))
        val out = moveTo(l, app("n"), "p1", Cell(1, 1), G4x4)!!
        assertEquals(Cell(2, 0), out.cellOf("w"))
        out.assertValidOn(G4x4)
    }

    @Test fun noPushWorks_blockerTakesItsNearestFreeCell() {
        val cross = listOf(
            app("l", x = 0, y = 1), app("r1", x = 2, y = 1), app("r2", x = 3, y = 1),
            app("u", x = 1, y = 0), app("d1", x = 1, y = 2), app("d2", x = 1, y = 3),
            app("b", x = 1, y = 1),
        )
        val out = moveTo(Layout(pages("p1"), cross), app("n"), "p1", Cell(1, 1), G4x4)!!
        assertEquals(Cell(1, 1), out.cellOf("n"))
        assertEquals(Cell(0, 0), out.cellOf("b"))
        out.assertValidOn(G4x4)
    }

    @Test fun nearlyFullPage_blockerMovesToTheLastFreeCell() {
        val items = fullPage(G4x4).filter { it.id != "f3,3" }
        val out = moveTo(Layout(pages("p1"), items), app("n"), "p1", Cell(0, 0), G4x4)!!
        assertEquals(Cell(0, 0), out.cellOf("n"))
        assertEquals(Cell(3, 3), out.cellOf("f0,0"))
        out.assertValidOn(G4x4)
    }

    @Test fun blockerWithNowhereToGo_movedItemTakesNearestFreeCell() {
        val items = listOf(widget("w", w = 2, h = 2)) +
            fullPage(G4x4).filter { it.cell.x >= 2 || it.cell.y >= 2 }.filter { it.id != "f3,3" }
        val plan = planMove(Layout(pages("p1"), items), app("n"), "p1", Cell(0, 0), G4x4)!!
        assertEquals(MovePlan("p1", Cell(3, 3), emptyMap()), plan)
    }

    @Test fun fullPage_refusesANewItem() {
        assertNull(moveTo(Layout(pages("p1"), fullPage(G4x4)), app("n"), "p1", Cell(1, 1), G4x4))
    }

    @Test fun fullPage_movingAnItemOntoItsNeighbourSwapsThem() {
        val l = Layout(pages("p1"), fullPage(G4x4))
        val out = moveTo(l, l.item("f0,0")!!, "p1", Cell(1, 0), G4x4)!!
        assertEquals(Cell(1, 0), out.cellOf("f0,0"))
        assertEquals(Cell(0, 0), out.cellOf("f1,0"))
        out.assertValidOn(G4x4)
    }

    @Test fun movingOntoItsOwnCell_changesNothing() {
        val l = layout(app("a"), app("b", x = 1))
        assertEquals(l.items.toSet(), moveTo(l, l.item("a")!!, "p1", Cell(0, 0), G4x4)!!.items.toSet())
    }

    @Test fun targetOutsideGridIsPulledIn() {
        val plan = planMove(layout(), widget("w", page = "x", w = 2, h = 2), "p1", Cell(3, 3), G4x4)!!
        assertEquals(Cell(2, 2), plan.cell)
    }

    @Test fun itemBiggerThanGrid_orMissingPage_isNull() {
        assertNull(planMove(layout(), widget("w", w = 5, h = 1), "p1", Cell(0, 0), G4x4))
        assertNull(planMove(layout(), app("a"), "zz", Cell(0, 0), G4x4))
    }

    @Test fun moveAcrossPages_pushesOnlyTheTargetPage() {
        val l = layout(app("a", page = "p1"), app("b", page = "p2"), app("c", page = "p2", x = 1), pageIds = listOf("p1", "p2"))
        val out = moveTo(l, l.item("a")!!, "p2", Cell(0, 0), G4x4)!!
        assertEquals("p2", out.pageOf("a"))
        assertEquals(Cell(1, 0), out.cellOf("b"))
        assertEquals(Cell(2, 0), out.cellOf("c"))
        assertTrue(out.itemsOnPage("p1").isEmpty())
    }

    @Test fun applyMove_matchesMoveTo() {
        val l = layout(app("a"), app("b", x = 1), app("c", x = 2))
        val plan = planMove(l, app("n"), "p1", Cell(0, 0), G4x4)!!
        assertEquals(moveTo(l, app("n"), "p1", Cell(0, 0), G4x4), applyMove(l, app("n"), plan, G4x4))
    }

    @Test fun applyMove_withAStalePlan_plansAgain() {
        val before = layout(app("a"), app("b", x = 1))
        val plan = planMove(before, app("n"), "p1", Cell(0, 0), G4x4)!!
        assertEquals(mapOf("a" to Cell(1, 0), "b" to Cell(2, 0)), plan.displaced)
        // Meanwhile an app landed at (2,0): the plan would put "b" on top of it.
        val now = before.copy(items = before.items + app("c", x = 2))
        val out = applyMove(now, app("n"), plan, G4x4)!!
        out.assertValidOn(G4x4)
        assertEquals(Cell(0, 0), out.cellOf("n"))
        assertEquals(setOf("a", "b", "c", "n"), out.items.map { it.id }.toSet())
    }

    @Test fun applyMove_whenADisplacedItemMovedOnTheSamePage_plansAgain() {
        val before = layout(app("a"), app("b", x = 1))
        val plan = planMove(before, app("n"), "p1", Cell(0, 0), G4x4)!!
        assertEquals(mapOf("a" to Cell(0, 0), "b" to Cell(1, 0)), plan.from)
        // Meanwhile "b" moved to (3,3) on the same page. Writing the plan would still fit, but it would drag "b"
        // back to (2,0), a place nobody asked for.
        val now = before.copy(items = before.items.map { if (it.id == "b") it.copy(cell = Cell(3, 3)) else it })
        val out = applyMove(now, app("n"), plan, G4x4)!!
        out.assertValidOn(G4x4)
        assertEquals(Cell(3, 3), out.cellOf("b"))
        assertEquals(Cell(0, 0), out.cellOf("n"))
        assertEquals(moveTo(now, app("n"), "p1", Cell(0, 0), G4x4), out)
    }

    @Test fun applyMove_whenADisplacedItemIsGone_plansAgain() {
        val before = layout(app("a"), app("b", x = 1))
        val plan = planMove(before, app("n"), "p1", Cell(0, 0), G4x4)!!
        val now = removeItem(before, "b")
        val out = applyMove(now, app("n"), plan, G4x4)!!
        assertEquals(setOf("a", "n"), out.items.map { it.id }.toSet())
        out.assertValidOn(G4x4)
    }

    @Test fun anItemTallerThanTheGrid_isNullToo() {
        assertNull(planMove(layout(), widget("w", w = 1, h = 5), "p1", Cell(0, 0), G4x4))
        assertEquals("exactly the grid fits", Cell(0, 0), planMove(layout(), widget("w", w = 4, h = 4), "p1", Cell(3, 3), G4x4)!!.cell)
    }

    @Test fun blockersBelowTheTarget_arePushedDownBeforeRight() {
        // The tall widget's centre lies below the target's, so down scores higher than right (which would also fit).
        val l = layout(widget("w", x = 0, y = 1, w = 1, h = 2))
        val plan = planMove(l, app("n"), "p1", Cell(0, 1), G4x4)!!
        assertEquals(mapOf("w" to Cell(0, 2)), plan.displaced)
    }

    @Test fun blockersLeftOfTheTarget_arePushedLeftBeforeRight() {
        val l = layout(widget("w", x = 1, y = 1, w = 2, h = 2))
        val plan = planMove(l, app("n"), "p1", Cell(2, 1), G4x4)!!
        assertEquals(mapOf("w" to Cell(0, 1)), plan.displaced)
    }

    @Test fun blockersAboveTheTarget_arePushedUp_whenLeftWouldPokeOut() {
        // Left and up tie; left would leave the grid, so the widget goes up.
        val l = layout(widget("w", x = 0, y = 1, w = 2, h = 2))
        val plan = planMove(l, app("n"), "p1", Cell(1, 2), G4x4)!!
        assertEquals(mapOf("w" to Cell(0, 0)), plan.displaced)
    }

    @Test fun aBlockerWiderThanTheGrid_cantBePushedOrRelocated_soTheItemTakesTheNearestFreeCell() {
        val wide = layout(widget("big", w = 5, h = 1))
        assertEquals(MovePlan("p1", Cell(1, 1), emptyMap()), planMove(wide, app("n"), "p1", Cell(1, 0), G4x4))
        val tall = layout(widget("big", w = 1, h = 5))
        assertEquals(MovePlan("p1", Cell(1, 1), emptyMap()), planMove(tall, app("n"), "p1", Cell(0, 1), G4x4))
    }

    @Test fun applyMove_toAMissingPage_isNull() {
        val l = layout(app("a"))
        assertNull(applyMove(l, app("n"), MovePlan("gone", Cell(0, 0), emptyMap()), G4x4))
    }

    @Test fun applyMove_aPlanWithoutItsOrigins_isPlannedAgain() {
        val l = layout(app("a"), app("b", x = 1))
        val bare = MovePlan("p1", Cell(0, 0), mapOf("a" to Cell(1, 0)))
        val out = applyMove(l, app("n"), bare, G4x4)!!
        assertEquals(moveTo(l, app("n"), "p1", Cell(0, 0), G4x4), out)
        out.assertValidOn(G4x4)
    }

    @Test fun applyMove_aPlanThatPokesOutOfTheGrid_isPlannedAgainAndPulledInside() {
        val l = layout(app("a"))
        val out = applyMove(l, app("n"), MovePlan("p1", Cell(4, 4), emptyMap()), G4x4)!!
        assertEquals(Cell(3, 3), out.cellOf("n"))
    }

    @Test fun applyMove_aPlanThatOverlapsSomethingNew_isPlannedAgain() {
        val l = layout(app("a", x = 2))
        val out = applyMove(l, app("n"), MovePlan("p1", Cell(2, 0), emptyMap()), G4x4)!!
        out.assertValidOn(G4x4)
        assertEquals(Cell(2, 0), out.cellOf("n"))
        assertEquals(Cell(3, 0), out.cellOf("a"))
    }

    @Test fun moveTo_aWidgetOutOfAStack_leavesTheStackRulesHolding() {
        val stackItem = LayoutItem("s", ItemKind.STACK, Container.Page("p1"), Cell(0, 0), Span(2, 2))
        val a = widget("a", w = 2, h = 2).copy(container = Container.Stack("s"))
        val b = widget("b", w = 2, h = 2).copy(container = Container.Stack("s"), rank = 1)
        val l = layout(stackItem, a, b)
        val out = moveTo(l, a, "p1", Cell(2, 2), G4x4)!!
        // The stack was left with b alone, which takes the stack's place.
        assertEquals(Cell(0, 0), out.cellOf("b"))
        assertEquals(Container.Page("p1"), out.item("b")!!.container)
        assertNull(out.item("s"))
        out.assertValidOn(G4x4)
    }
}
