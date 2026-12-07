package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class UndoAndMovesTest {
    private val dock = DockSpec(4)

    @Test fun undo_rightAfterTheRemoval_isExactlyTheLayoutBefore() {
        val before = layout(folder("f", x = 1), member("m1", "f", 0), member("m2", "f", 1), app("a"))
        val after = removeItem(before, "f")
        assertEquals(before, undoRemoval(before, after, after, G4x4, dock, Ids()))
    }

    @Test fun undo_afterSomethingElseChanged_putsTheItemBackWhereItStood() {
        val before = layout(app("a", x = 1, y = 1), app("b"))
        val after = removeItem(before, "a")
        val current = after.copy(items = after.items + app("c", x = 3))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Cell(1, 1), out.cellOf("a"))
        assertEquals(setOf("a", "b", "c"), out.items.map { it.id }.toSet())
    }

    @Test fun undo_whenTheCellWasTaken_usesTheFirstFreeOne() {
        val before = layout(app("a", x = 1, y = 1), app("b"))
        val after = removeItem(before, "a")
        val current = after.copy(items = after.items + app("c", x = 1, y = 1))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Cell(1, 0), out.cellOf("a"))
        out.assertValidOn(G4x4)
    }

    @Test fun undo_aRemovedFolder_bringsItsMembersBack() {
        val before = layout(folder("f", x = 2), member("m1", "f", 0), member("m2", "f", 1), app("b"))
        val after = removeItem(before, "f")
        val current = after.copy(items = after.items + app("c", x = 3))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(listOf("m1", "m2"), out.folderMembers("f").map { it.id })
        assertEquals(Cell(2, 0), out.cellOf("f"))
    }

    @Test fun undo_aMemberRemovedFromAFolderThatStillExists_goesBackIntoIt() {
        val before = layout(folder("f"), member("m1", "f", 0), member("m2", "f", 1), member("m3", "f", 2))
        val after = removeFromFolder(before, "f", "m2")
        val current = after.copy(items = after.items + app("c", x = 3))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(listOf("m1", "m2", "m3"), out.folderMembers("f").map { it.id })
    }

    /** The review's scenario: a two-app folder dissolved by the removal, then another edit, then Undo. */
    @Test fun undo_aRemovalThatDissolvedAFolder_makesTheFolderAgain() {
        val before = layout(folder("f", x = 1), member("x", "f", 0), member("m", "f", 1), app("b"))
        val after = removeItem(before, "x")
        assertNull("the folder dissolved", after.item("f"))
        assertEquals(Cell(1, 0), after.cellOf("m"))
        val current = after.copy(items = after.items + app("c", x = 3))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Cell(1, 0), out.cellOf("f"))
        assertEquals(listOf("x", "m"), out.folderMembers("f").map { it.id })
        assertEquals(Cell(3, 0), out.cellOf("c"))
        out.assertValidOn(G4x4)
    }

    @Test fun undo_neverLeavesAOneAppFolder() {
        val before = layout(folder("f", x = 1), member("x", "f", 0), member("m", "f", 1))
        val after = removeItem(before, "x")
        // Meanwhile the app left behind was moved: it stays where it went, and the folder can't be made again.
        val current = after.copy(items = after.items.map { if (it.id == "m") it.copy(cell = Cell(2, 2)) else it })
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertNull(out.items.firstOrNull { it.kind == ItemKind.FOLDER })
        assertEquals(Container.Page("p1"), out.item("x")!!.container)
        assertEquals(Cell(1, 0), out.cellOf("x"))
        assertEquals(Cell(2, 2), out.cellOf("m"))
    }

    @Test fun undo_aDockItem_takesItsSlotOrTheFirstFree() {
        val before = layout(docked("d", 2), app("a"))
        val after = removeItem(before, "d")
        val current = after.copy(items = after.items + docked("x", 2))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Cell(0, 0), out.cellOf("d"))
        assertEquals(Container.Dock, out.item("d")!!.container)
    }

    @Test fun undo_withNothingToBringBack_isNull() {
        val before = layout(app("a"))
        val after = removeItem(before, "a")
        assertNull(undoRemoval(before, after, before, G4x4, dock, Ids()))
    }

    @Test fun moveToPage_takesTheFirstFreeCell_orANewPage() {
        val l = layout(app("a", page = "p1"), app("b", page = "p2", x = 0), pageIds = listOf("p1", "p2"))
        val out = moveToPage(l, "a", 1, G4x4, Ids())!!
        assertEquals(listOf("p2"), out.pages.map { it.id })
        assertEquals(Cell(1, 0), out.cellOf("a"))
        val past = moveToPage(l, "b", 2, G4x4, Ids("new"))!!
        assertEquals(listOf("p1", "new0"), past.pages.map { it.id })
        assertNull("already there", moveToPage(l, "a", 0, G4x4, Ids()))
    }

    @Test fun moveToDock_takesTheFirstFreeSlot_unlessFull() {
        val l = layout(docked("d0", 0), docked("d2", 2), app("a"), app("b", x = 1))
        assertEquals(Cell(1, 0), moveToDock(l, "a", dock)!!.cellOf("a"))
        val full = layout(docked("d0", 0), docked("d1", 1), docked("d2", 2), docked("d3", 3), app("a"))
        assertNull(moveToDock(full, "a", dock))
        assertNull("already docked", moveToDock(l, "d0", dock))
    }

    @Test fun rename_setsTrimsAndClearsTheOverride() {
        val l = layout(app("a"), folder("f", x = 1, label = "Work"), widget("w", x = 2, w = 2, h = 2))
        assertEquals("Mail", renameItem(l, "a", "  Mail ").item("a")!!.label)
        assertNull("blank clears", renameItem(renameItem(l, "a", "Mail"), "a", " ").item("a")!!.label)
        assertNull("the app's own label clears", renameItem(l, "a", "pkg.a", original = "pkg.a").item("a")!!.label)
        assertEquals("Games", renameItem(l, "f", "Games").item("f")!!.label)
        assertEquals("widgets have no label", l, renameItem(l, "w", "Clock"))
        assertEquals("missing item", l, renameItem(l, "nope", "x"))
    }

    @Test fun placeOnPage_startsAtTheGivenPage_andAddsOneWhenAllAreFull() {
        val l = layout(*fullPage(G4x4).toTypedArray(), app("x", page = "p2"), pageIds = listOf("p1", "p2"))
        val shortcut = LayoutItem("s", ItemKind.SHORTCUT, Container.Page(""), target = ItemTarget.shortcut("pkg.s", "id", 0))
        assertEquals("p2", placeOnPage(l, shortcut, 0, G4x4, Ids())!!.pageOf("s"))
        val two = layout(*fullPage(G4x4).toTypedArray())
        assertEquals("n0", placeOnPage(two, shortcut, 0, G4x4, Ids())!!.pageOf("s"))
    }

    @Test fun moveToPage_aMissingItem_orOneThatCantFitAnyPage_isNull() {
        assertNull(moveToPage(layout(app("a")), "nope", 0, G4x4, Ids()))
        val tooWide = layout(app("a"), widget("big", y = 1, w = 5, h = 1), pageIds = listOf("p1", "p2"))
        assertNull("wider than the grid and can't shrink", moveToPage(tooWide, "big", 1, G4x4, Ids()))
    }

    @Test fun moveToPage_aNegativeIndex_countsAsTheFirstPage() {
        val l = layout(app("a", page = "p2"), app("b", page = "p1"), pageIds = listOf("p1", "p2"))
        val out = moveToPage(l, "a", -3, G4x4, Ids())!!
        assertEquals("p1", out.pageOf("a"))
        assertEquals("the first free cell after b", Cell(1, 0), out.cellOf("a"))
        assertEquals("p2 emptied, so it goes", listOf("p1"), out.pages.map { it.id })
    }

    @Test fun moveToPage_toAFullPage_goesToALaterOne_andThePageItLeftEmptyGoes() {
        val l = layout(*fullPage(G4x4, "p1").toTypedArray(), app("b", page = "p2"), app("a", page = "p3"), pageIds = listOf("p1", "p2", "p3"))
        val out = moveToPage(l, "a", 0, G4x4, Ids())!!
        assertEquals("p2", out.pageOf("a"))
        assertEquals(Cell(1, 0), out.cellOf("a"))
        assertEquals(listOf(Page("p1", 0), Page("p2", 1)), out.pages)
        out.assertValidOn(G4x4)
    }

    @Test fun moveToPage_aFolderKeepsItsMembers() {
        val l = layout(folder("f", page = "p1"), member("m1", "f", 0), member("m2", "f", 1), app("b", page = "p2"), pageIds = listOf("p1", "p2"))
        val out = moveToPage(l, "f", 1, G4x4, Ids())!!
        assertEquals("p2", out.pageOf("f"))
        assertEquals(listOf("m1", "m2"), out.folderMembers("f").map { it.id })
    }

    @Test fun moveToDock_aMissingItem_orAWidget_isNull() {
        val l = layout(widget("w", w = 2, h = 2), app("a", x = 3))
        assertNull(moveToDock(l, "nope", dock))
        assertNull(moveToDock(l, "w", dock))
    }

    @Test fun moveToDock_theLastItemOffAPage_emptiesThatPage() {
        val l = layout(app("a", page = "p2"), app("b"), pageIds = listOf("p1", "p2"))
        val out = moveToDock(l, "a", dock)!!
        assertEquals(Container.Dock, out.item("a")!!.container)
        assertEquals(listOf("p1"), out.pages.map { it.id })
    }

    @Test fun moveToDock_aLargeFolder_isNull() {
        val l = layout(folder("f").copy(folderStyle = FolderStyle.LARGE_4, span = Span(2, 2)))
        assertNull(moveToDock(l, "f", dock))
    }

    @Test fun placeOnPage_anIndexOutOfRange_isClamped() {
        val l = layout(app("x", page = "p2"), pageIds = listOf("p1", "p2"))
        val shortcut = LayoutItem("s", ItemKind.SHORTCUT, Container.Page(""), target = ItemTarget.shortcut("pkg.s", "id", 0))
        assertEquals("p1", placeOnPage(l, shortcut, -4, G4x4, Ids())!!.pageOf("s"))
        assertEquals("past the end means a new page", "n0", placeOnPage(l, shortcut, 99, G4x4, Ids())!!.pageOf("s"))
    }

    @Test fun placeOnPage_anItemThatCantFitAnEmptyPage_isNull() {
        val wide = LayoutItem("w", ItemKind.SHORTCUT, Container.Page(""), span = Span(5, 1), target = ItemTarget.shortcut("pkg.s", "id", 0))
        assertNull(placeOnPage(layout(app("a")), wide, 0, G4x4, Ids()))
    }

    @Test fun rename_toTheSameLabel_orClearingNothing_isTheLayoutItself() {
        val l = layout(app("a"), folder("f", x = 1, label = "Work"))
        assertSame("same label", l, renameItem(l, "f", " Work "))
        assertSame("nothing to clear", l, renameItem(l, "a", null))
        assertSame("blank on an unlabelled item", l, renameItem(l, "a", "   "))
    }

    @Test fun rename_aNullLabel_clearsTheOverride_andANonMatchingOriginalKeepsIt() {
        val l = layout(app("a"), folder("f", x = 1, label = "Work"))
        assertNull(renameItem(l, "f", null).item("f")!!.label)
        assertEquals("Mail", renameItem(l, "a", "Mail", original = "Messages").item("a")!!.label)
    }

    // Undo: the rarer paths.

    @Test fun undo_whenNothingWasRemoved_isNull() {
        val l = layout(app("a"))
        assertNull(undoRemoval(l, l, l, G4x4, dock, Ids()))
    }

    @Test fun undo_aFolderThatDissolved_isNotMadeAgainAroundAnAppRemovedSince() {
        val before = layout(folder("f", x = 1), member("x", "f", 0), member("m", "f", 1), app("b"))
        val after = removeItem(before, "x")
        // The app the folder dissolved into was deleted afterwards, and something else came.
        val current = after.copy(items = after.items.filter { it.id != "m" } + app("c", x = 3))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertNull("one app is no folder", out.items.firstOrNull { it.kind == ItemKind.FOLDER })
        assertNull("what the user deleted stays deleted", out.item("m"))
        assertEquals(Cell(1, 0), out.cellOf("x"))
        assertEquals(setOf("x", "b", "c"), out.items.map { it.id }.toSet())
        out.assertValidOn(G4x4)
    }

    @Test fun undo_aRemovedItemThatNoLongerFitsAnyPage_isNotPutBack() {
        // A widget stored for a larger grid, wider than this one and unable to shrink.
        val before = layout(app("a"), widget("big", y = 1, w = 5, h = 1))
        val after = removeItem(before, "big")
        val current = after.copy(items = after.items + app("c", x = 1))
        assertNull(undoRemoval(before, after, current, G4x4, dock, Ids()))
    }

    @Test fun undo_aMemberWhoseFolderIsGone_goesToTheFirstFreeCellOfAPage() {
        val before = layout(folder("f", x = 1), member("m1", "f", 0), member("m2", "f", 1), member("m3", "f", 2), app("a"))
        val after = removeFromFolder(before, "f", "m2")
        val current = removeItem(after, "f").let { it.copy(items = it.items + app("c", x = 2)) }
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Container.Page("p1"), out.item("m2")!!.container)
        assertEquals(Cell(1, 0), out.cellOf("m2"))
        assertNull(out.item("f"))
        out.assertValidOn(G4x4)
    }

    @Test fun undo_anItemWhosePageWasDeleted_goesToANewPage() {
        val before = layout(app("a", page = "p2"), app("b"), pageIds = listOf("p1", "p2"))
        val after = removeItem(before, "a")
        val current = removePage(after, "p2").let { it.copy(items = it.items + app("c", x = 2)) }
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(listOf("p1", "n0"), out.pages.map { it.id })
        assertEquals("n0", out.pageOf("a"))
        assertEquals(Cell(0, 0), out.cellOf("a"))
    }

    @Test fun undo_aDockItemWhoseSlotIsPastTheDockNow_takesTheFirstFreeSlot() {
        val before = Layout(pages("p1"), listOf(docked("d", 5), app("a")))
        val after = removeItem(before, "d")
        val current = after.copy(items = after.items + docked("x", 0))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Container.Dock, out.item("d")!!.container)
        assertEquals(1, out.cellOf("d").x)
        assertEquals("x kept its slot", 0, out.cellOf("x").x)
    }

    @Test fun undo_aDockItemWhenTheDockIsFullNow_goesToThePageInstead() {
        val before = layout(docked("d0", 0), docked("d1", 1), docked("d2", 2), docked("d3", 3), app("a"))
        val after = removeItem(before, "d2")
        val current = after.copy(items = after.items + docked("x", 2))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Container.Page("p1"), out.item("d2")!!.container)
        assertEquals(Cell(1, 0), out.cellOf("d2"))
        assertEquals("the dock is as full as it was", 4, out.dockItems().size)
        out.assertValidOn(G4x4)
    }

    @Test fun undo_aDockItem_takesItsOwnSlotWhenFree() {
        val before = layout(docked("d0", 0), docked("d2", 2), app("a"))
        val after = removeItem(before, "d2")
        val current = after.copy(items = after.items + app("c", x = 1))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(2, out.cellOf("d2").x)
        assertEquals(Container.Dock, out.item("d2")!!.container)
    }

    @Test fun undo_aDockItemWithANegativeSlot_takesTheFirstFreeSlot() {
        val before = Layout(pages("p1"), listOf(docked("d", -1), app("a")))
        val after = removeItem(before, "d")
        val current = after.copy(items = after.items + app("c", x = 1))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Container.Dock, out.item("d")!!.container)
        assertEquals(0, out.cellOf("d").x)
    }
}
