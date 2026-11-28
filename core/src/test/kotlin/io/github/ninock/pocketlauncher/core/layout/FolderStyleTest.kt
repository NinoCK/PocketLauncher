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

    @Test fun large4_showsThreeApps_andTheExpandButton() {
        assertEquals(
            listOf(FolderSlot.App(0), FolderSlot.App(1), FolderSlot.App(2), FolderSlot.Expand(emptyList(), 0)),
            largeFolderSlots(FolderStyle.LARGE_4, 3),
        )
    }

    @Test fun large4_withMoreApps_previewsTheRestInTheExpandButton() {
        val slots = largeFolderSlots(FolderStyle.LARGE_4, 9)
        assertEquals(listOf(FolderSlot.App(0), FolderSlot.App(1), FolderSlot.App(2)), slots.take(3))
        assertEquals(FolderSlot.Expand(listOf(3, 4, 5, 6), 6), slots.last())
        assertEquals(4, slots.size)
    }

    @Test fun large9_showsEightApps_andTheExpandButton() {
        val eight = largeFolderSlots(FolderStyle.LARGE_9, 8)
        assertEquals((0 until 8).map { FolderSlot.App(it) }, eight.take(8))
        assertEquals(FolderSlot.Expand(emptyList(), 0), eight.last())
        assertEquals(9, eight.size)
        assertEquals(FolderSlot.Expand(listOf(8, 9, 10, 11), 5), largeFolderSlots(FolderStyle.LARGE_9, 13).last())
    }

    @Test fun fewerAppsThanSlots_leaveEmptySlots_beforeTheExpandButtonLast() {
        val slots = largeFolderSlots(FolderStyle.LARGE_9, 2)
        assertEquals(listOf(FolderSlot.App(0), FolderSlot.App(1)), slots.take(2))
        assertTrue(slots.subList(2, 8).all { it == FolderSlot.Empty })
        assertEquals(FolderSlot.Expand(emptyList(), 0), slots.last())
        assertEquals(listOf(FolderSlot.App(0), FolderSlot.App(1), FolderSlot.Empty, FolderSlot.Expand(emptyList(), 0)), largeFolderSlots(FolderStyle.LARGE_4, 2))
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
}
