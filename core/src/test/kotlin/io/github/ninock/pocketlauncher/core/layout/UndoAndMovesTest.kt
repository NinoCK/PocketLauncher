package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
