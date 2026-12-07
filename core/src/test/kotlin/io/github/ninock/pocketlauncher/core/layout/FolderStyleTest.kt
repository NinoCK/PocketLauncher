package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderStyleTest {
    private fun membersOf(folder: String, vararg ids: String) = ids.mapIndexed { rank, id -> member(id, folder, rank) }.toTypedArray()

    private fun large(id: String, x: Int, y: Int, style: FolderStyle = FolderStyle.LARGE_4) =
        folder(id, x = x, y = y).copy(span = style.span, folderStyle = style)

    private fun Layout.assertMembersUntouched(before: Layout, folder: String) =
        assertEquals(before.folderMembers(folder), folderMembers(folder))

    // Resizing: fits.

    @Test fun growing_fitsWhereItStands_andTheMembersStay() {
        val before = layout(folder("f", x = 1, y = 1), *membersOf("f", "m1", "m2", "m3"), app("a", x = 3, y = 3))
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.LARGE_4, G4x4))
        val f = after.item("f")!!
        assertEquals(Cell(1, 1), f.cell)
        assertEquals(Span(2, 2), f.span)
        assertEquals(FolderStyle.LARGE_4, f.folderStyle)
        assertEquals(Cell(3, 3), after.cellOf("a"))
        after.assertMembersUntouched(before, "f")
        after.assertValidOn(G4x4)
    }

    @Test fun growing_atTheRightAndBottomEdges_growsLeftAndUp() {
        val before = layout(folder("f", x = 3, y = 3), *membersOf("f", "m1", "m2"))
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.LARGE_9, G4x4))
        assertEquals(Cell(2, 2), after.cellOf("f"))
        assertEquals(FolderStyle.LARGE_9, after.item("f")!!.folderStyle)
        after.assertValidOn(G4x4)
    }

    @Test fun growing_takesAFreeSquareThatKeepsItsCell_beforePushingAnything() {
        // Right of the folder is taken; to its left (and down) is free.
        val before = layout(folder("f", x = 1, y = 1), *membersOf("f", "m1", "m2"), app("r", x = 2, y = 1))
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.LARGE_4, G4x4))
        assertEquals(Cell(0, 1), after.cellOf("f"))
        assertEquals("nothing was pushed", Cell(2, 1), after.cellOf("r"))
        after.assertValidOn(G4x4)
    }

    // Resizing: pushes.

    @Test fun growing_pushesWhatIsInTheWay() {
        // The folder sits in the top-left corner and the three cells it grows into are taken: they move aside.
        val before = layout(folder("f"), *membersOf("f", "m1", "m2"), app("a", x = 1), app("b", y = 1), app("c", x = 1, y = 1))
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.LARGE_4, G4x4))
        assertEquals(Cell(0, 0), after.cellOf("f"))
        assertEquals(Span(2, 2), after.item("f")!!.span)
        for (id in listOf("a", "b", "c")) assertNotEquals("$id moved aside", before.cellOf(id), after.cellOf(id))
        assertEquals(before.items.map { it.id }.toSet(), after.items.map { it.id }.toSet())
        after.assertMembersUntouched(before, "f")
        after.assertValidOn(G4x4)
    }

    @Test fun growing_withOnlyOneSpotLeft_movesTheFolderThere() {
        // Every cell but a 2×2 square at the bottom right is a widget that can't be pushed anywhere.
        val before = layout(
            folder("f", x = 0, y = 0),
            *membersOf("f", "m1", "m2"),
            widget("w1", x = 1, y = 0, w = 3, h = 2),
            widget("w2", x = 0, y = 1, w = 1, h = 3),
            widget("w3", x = 1, y = 2, w = 1, h = 2),
        )
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.LARGE_4, G4x4))
        assertEquals(Cell(2, 2), after.cellOf("f"))
        assertEquals(Span(2, 2), after.item("f")!!.span)
        after.assertValidOn(G4x4)
    }

    // Resizing: refuses.

    @Test fun growing_onAFullPage_isRefused() {
        val items = fullPage(G4x4).map { if (it.id == "f1,1") folder("f", x = 1, y = 1) else it } + membersOf("f", "m1", "m2")
        assertNull(resizeFolder(Layout(pages("p1"), items), "f", FolderStyle.LARGE_4, G4x4))
    }

    @Test fun aLargeStyle_isRefusedInTheDock_andForWhatIsntAFolder() {
        val docked = folder("f").copy(container = Container.Dock)
        val before = layout(docked, *membersOf("f", "m1", "m2"), app("a", x = 2))
        assertNull(resizeFolder(before, "f", FolderStyle.LARGE_4, G4x4))
        assertNull(resizeFolder(before, "a", FolderStyle.LARGE_4, G4x4))
        assertNull(resizeFolder(before, "missing", FolderStyle.LARGE_4, G4x4))
        assertNull("a folder inside a folder", resizeFolder(layout(member("f2", "f", 0).copy(kind = ItemKind.FOLDER)), "f2", FolderStyle.LARGE_4, G4x4))
    }

    @Test fun aGridTooSmallForTwoByTwo_refuses() {
        val before = layout(folder("f"), *membersOf("f", "m1", "m2"))
        assertNull(resizeFolder(before, "f", FolderStyle.LARGE_4, Grid(1, 4)))
    }

    // Shrinking and switching.

    @Test fun shrinking_keepsTheTopLeftCell() {
        val before = layout(large("f", 2, 2, FolderStyle.LARGE_9), *membersOf("f", "m1", "m2", "m3"))
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.SMALL, G4x4))
        val f = after.item("f")!!
        assertEquals(Cell(2, 2), f.cell)
        assertEquals(Span.ONE, f.span)
        assertEquals(FolderStyle.SMALL, f.folderStyle)
        after.assertMembersUntouched(before, "f")
    }

    @Test fun betweenTheLargeStyles_onlyTheStyleChanges() {
        val before = layout(large("f", 1, 1), *membersOf("f", "m1", "m2"), app("a", x = 3))
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.LARGE_9, G4x4))
        assertEquals(before.item("f")!!.copy(folderStyle = FolderStyle.LARGE_9), after.item("f"))
        assertEquals(before.items.filter { it.id != "f" }, after.items.filter { it.id != "f" })
    }

    @Test fun theSameStyle_isTheLayoutItself() {
        val before = layout(large("f", 0, 0), *membersOf("f", "m1", "m2"))
        assertSame(before, resizeFolder(before, "f", FolderStyle.LARGE_4, G4x4))
    }

    @Test fun aDockedFolder_canAlwaysBeSmall() {
        // A folder that somehow reads as large in the dock is put right by choosing Small.
        val before = layout(large("f", 0, 0).copy(container = Container.Dock, span = Span.ONE), *membersOf("f", "m1", "m2"))
        val after = requireNotNull(resizeFolder(before, "f", FolderStyle.SMALL, G4x4))
        assertEquals(FolderStyle.SMALL, after.item("f")!!.folderStyle)
    }

    // The visible slots.

    @Test fun theLastSlot_isAlwaysTheMiniGrid_neverAnApp_evenWhenEveryAppWouldFit() {
        // K1 (supersedes I2's "all fit"): a Large · 4 of four apps shows three and the fourth in the mini grid.
        assertEquals(
            listOf(FolderSlot.App(0), FolderSlot.App(1), FolderSlot.App(2), FolderSlot.Overflow(listOf(3), 1)),
            largeFolderSlots(FolderStyle.LARGE_4, 4),
        )
        // The owner's bug: a Large · 9 of exactly nine apps showed nine icons; now eight, and the ninth in the mini grid.
        val nine = largeFolderSlots(FolderStyle.LARGE_9, 9)
        assertEquals((0 until 8).map { FolderSlot.App(it) }, nine.dropLast(1))
        assertEquals(FolderSlot.Overflow(listOf(8), 1), nine.last())
        for (style in listOf(FolderStyle.LARGE_4, FolderStyle.LARGE_9)) {
            for (members in 0..30) {
                val slots = largeFolderSlots(style, members)
                assertEquals("$style with $members apps", style.slots, slots.size)
                assertTrue("$style with $members apps: the last slot is the mini grid", slots.last() is FolderSlot.Overflow)
                assertTrue("$style with $members apps: only the last", slots.dropLast(1).none { it is FolderSlot.Overflow })
            }
        }
    }

    @Test fun nothingLeftOver_theMiniGridIsFourPlaceholders() {
        // Three apps in a Large · 4: each has a slot of its own; the mini grid stands for none.
        assertEquals(
            listOf(FolderSlot.App(0), FolderSlot.App(1), FolderSlot.App(2), FolderSlot.Overflow(emptyList(), 0)),
            largeFolderSlots(FolderStyle.LARGE_4, 3),
        )
        // Fewer than the direct slots: the apps, empty slots, then the empty mini grid.
        val two = largeFolderSlots(FolderStyle.LARGE_9, 2)
        assertEquals(listOf(FolderSlot.App(0), FolderSlot.App(1)), two.take(2))
        assertTrue(two.subList(2, 8).all { it == FolderSlot.Empty })
        assertEquals(FolderSlot.Overflow(emptyList(), 0), two.last())
        assertEquals(List(3) { FolderSlot.Empty } + FolderSlot.Overflow(emptyList(), 0), largeFolderSlots(FolderStyle.LARGE_4, 0))
    }

    @Test fun large4_showsThreeApps_andTheMiniGridOfTheRest() {
        // Five apps: three of their own, the mini grid two more.
        val five = largeFolderSlots(FolderStyle.LARGE_4, 5)
        assertEquals(listOf(FolderSlot.App(0), FolderSlot.App(1), FolderSlot.App(2), FolderSlot.Overflow(listOf(3, 4), 2)), five)
        // Nine: the mini grid holds four of the six it stands for.
        val nine = largeFolderSlots(FolderStyle.LARGE_4, 9)
        assertEquals(4, nine.size)
        assertEquals(FolderSlot.Overflow(listOf(3, 4, 5, 6), 6), nine.last())
    }

    @Test fun large9_showsEightApps_andTheMiniGridOfTheRest_alwaysTwoByTwo() {
        // Ten apps: eight of their own, the mini grid two more.
        val ten = largeFolderSlots(FolderStyle.LARGE_9, 10)
        assertEquals((0 until 8).map { FolderSlot.App(it) }, ten.take(8))
        assertEquals(9, ten.size)
        assertEquals(FolderSlot.Overflow(listOf(8, 9), 2), ten.last())
        // Twelve: four more, the mini grid full.
        assertEquals(FolderSlot.Overflow(listOf(8, 9, 10, 11), 4), largeFolderSlots(FolderStyle.LARGE_9, 12).last())
        // Twenty: still 2×2, four drawn of the twelve it stands for.
        assertEquals(FolderSlot.Overflow(listOf(8, 9, 10, 11), 12), largeFolderSlots(FolderStyle.LARGE_9, 20).last())
    }

    @Test fun theMiniGrid_standsForEveryAppTheGridDoesntShow() {
        for (style in listOf(FolderStyle.LARGE_4, FolderStyle.LARGE_9)) {
            for (members in 0..30) {
                val slots = largeFolderSlots(style, members)
                val overflow = slots.last() as FolderSlot.Overflow
                val direct = style.slots - 1
                assertEquals(direct, style.directApps)
                assertEquals("$style with $members: N − 1 slots of their own", (0 until direct).map { if (it < members) FolderSlot.App(it) else FolderSlot.Empty }, slots.dropLast(1))
                assertEquals("$style with $members: the rest", (members - direct).coerceAtLeast(0), overflow.remaining)
                assertEquals(minOf(overflow.remaining, MINI_GRID_COLUMNS * MINI_GRID_COLUMNS), overflow.apps.size)
                assertEquals("they follow the apps shown, in rank order", (direct until direct + overflow.apps.size).toList(), overflow.apps)
            }
        }
    }

    @Test fun theDrawnApps_coverTheDirectSlotsAndAFullMiniGrid() {
        assertEquals(2, MINI_GRID_COLUMNS)
        assertEquals(3 + 4, FolderStyle.LARGE_4.drawnApps)
        assertEquals(8 + 4, FolderStyle.LARGE_9.drawnApps)
        assertEquals(0, FolderStyle.SMALL.drawnApps)
        assertEquals(0, FolderStyle.SMALL.directApps)
    }

    @Test fun small_hasNoSlots() {
        assertEquals(emptyList<FolderSlot>(), largeFolderSlots(FolderStyle.SMALL, 6))
    }

    @Test fun styles_haveTheirSpansAndGrids() {
        assertEquals(Span.ONE, FolderStyle.SMALL.span)
        assertEquals(Span(2, 2), FolderStyle.LARGE_4.span)
        assertEquals(Span(2, 2), FolderStyle.LARGE_9.span)
        assertEquals(4, FolderStyle.LARGE_4.slots)
        assertEquals(9, FolderStyle.LARGE_9.slots)
    }

    // The style through the other transforms.

    @Test fun theStyle_survivesAMove_aFitAndBack_andAnUndo() {
        val before = layout(large("f", 0, 0, FolderStyle.LARGE_9), *membersOf("f", "m1", "m2", "m3"), app("a", x = 3, y = 3))
        val moved = requireNotNull(moveTo(before, before.item("f")!!, "p1", Cell(2, 0), G4x4))
        assertEquals(FolderStyle.LARGE_9, moved.item("f")!!.folderStyle)
        assertEquals(Span(2, 2), moved.item("f")!!.span)
        moved.assertValidOn(G4x4)

        val small = fit(before, Grid(3, 3), DockSpec(4))
        assertEquals(FolderStyle.LARGE_9, small.layout.item("f")!!.folderStyle)
        assertEquals(before, fit(small.source, G4x4, DockSpec(4)).layout)

        // Removed, then something else placed meanwhile: Undo puts the large folder back, with its apps and its style.
        val removed = removeItem(before, "f")
        val meanwhile = removed.copy(items = removed.items + app("b", x = 3, y = 0))
        val undone = requireNotNull(undoRemoval(before, removed, meanwhile, G4x4, DockSpec(4), Ids()))
        assertEquals(before.item("f"), undone.item("f"))
        assertEquals(before.folderMembers("f"), undone.folderMembers("f"))
        undone.assertValidOn(G4x4)
    }

    @Test fun aLargeFolderLeftWithOneApp_dissolvesIntoThatApp_atOneCell() {
        val before = layout(large("f", 1, 1), *membersOf("f", "m1", "m2"))
        val after = removeFromFolder(before, "f", "m2")
        assertNull(after.item("f"))
        val m1 = after.item("m1")!!
        assertEquals(Container.Page("p1"), m1.container)
        assertEquals(Cell(1, 1), m1.cell)
        assertEquals(Span.ONE, m1.span)
        assertEquals(FolderStyle.SMALL, m1.folderStyle)
    }

    @Test fun aLargeFolder_staysOutOfTheDock() {
        val before = layout(large("f", 0, 0), *membersOf("f", "m1", "m2"))
        assertNull(dockPlace(before, before.item("f")!!, 0, DockSpec(4)))
        assertNull(moveToDock(before, "f", DockSpec(4)))
        val small = before.item("f")!!.copy(span = Span.ONE, folderStyle = FolderStyle.SMALL)
        assertEquals(Container.Dock, dockPlace(before, small, 0, DockSpec(4))!!.item("f")!!.container)
    }

    // Resizing: refusals and repairs.

    @Test fun aFolderInsideAnotherContainer_isRefused() {
        val inFolder = folder("g").copy(container = Container.Folder("f"))
        assertNull(resizeFolder(layout(folder("f"), inFolder), "g", FolderStyle.LARGE_4, G4x4))
        val inStack = folder("h").copy(container = Container.Stack("s"))
        assertNull(resizeFolder(layout(inStack), "h", FolderStyle.LARGE_4, G4x4))
    }

    @Test fun aGridWithTooFewRowsOrColumns_refusesALargeFolder() {
        val l = layout(folder("f"), *membersOf("f", "m1", "m2"))
        assertNull("one row", resizeFolder(l, "f", FolderStyle.LARGE_4, Grid(4, 1)))
        assertNull("one column", resizeFolder(l, "f", FolderStyle.LARGE_4, Grid(1, 4)))
        assertTrue("exactly 2×2 fits", resizeFolder(l, "f", FolderStyle.LARGE_4, Grid(2, 2)) != null)
    }

    @Test fun aLargeStyleStoredWithTheWrongSpan_isRepairedByAskingForItAgain() {
        val short = folder("f", x = 1).copy(folderStyle = FolderStyle.LARGE_4, span = Span(2, 1))
        val narrow = folder("g", x = 1).copy(folderStyle = FolderStyle.LARGE_4, span = Span(1, 2))
        for (broken in listOf(short, narrow)) {
            val out = requireNotNull(resizeFolder(layout(broken), broken.id, FolderStyle.LARGE_4, G4x4))
            assertEquals(Span(2, 2), out.item(broken.id)!!.span)
            out.assertValidOn(G4x4)
        }
    }

    @Test fun aMissingFolder_orAnItemThatIsNoFolder_isRefused() {
        val l = layout(app("a"))
        assertNull(resizeFolder(l, "nope", FolderStyle.LARGE_4, G4x4))
        assertNull(resizeFolder(l, "a", FolderStyle.LARGE_4, G4x4))
    }
}
