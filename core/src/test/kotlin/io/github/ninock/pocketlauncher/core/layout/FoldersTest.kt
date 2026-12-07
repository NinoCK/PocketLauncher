package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldersTest {
    @Test fun createFolder_fromTwoAppsTakesTheTargetsPlace() {
        val l = layout(app("a", x = 2, y = 1), app("b", x = 3, y = 3))
        val out = createFolder(l, "a", l.item("b")!!, "f", label = "Games")!!
        val f = out.item("f")!!
        assertEquals(ItemKind.FOLDER, f.kind)
        assertEquals(Container.Page("p1"), f.container)
        assertEquals(Cell(2, 1), f.cell)
        assertEquals("Games", f.label)
        assertEquals(listOf("a", "b"), out.folderMembers("f").map { it.id })
        assertEquals(listOf(0, 1), out.folderMembers("f").map { it.rank })
        assertTrue(out.itemsOnPage("p1").map { it.id } == listOf("f"))
    }

    @Test fun createFolder_inTheDockAndFromANewItem() {
        val l = Layout(pages("p1"), listOf(docked("a", 2)))
        val out = createFolder(l, "a", app("n", page = "?"), "f")!!
        assertEquals(Container.Dock, out.item("f")!!.container)
        assertEquals(Cell(2, 0), out.item("f")!!.cell)
        assertEquals(listOf("a", "n"), out.folderMembers("f").map { it.id })
    }

    @Test fun createFolder_refusesWrongKindsAndSelf() {
        val l = layout(app("a"), widget("w", x = 1, w = 2, h = 1), folder("f2", x = 3), member("m", "f2", 0), member("m2", "f2", 1))
        assertNull(createFolder(l, "a", l.item("a")!!, "f"))
        assertNull(createFolder(l, "w", l.item("a")!!, "f"))
        assertNull(createFolder(l, "a", l.item("w")!!, "f"))
        assertNull(createFolder(l, "f2", l.item("a")!!, "f"))
        assertNull(createFolder(l, "m", l.item("a")!!, "f"))
        assertNull(createFolder(l, "missing", l.item("a")!!, "f"))
    }

    @Test fun addToFolder_appendsOrInsertsAtRank() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1), app("c", x = 1), app("d", x = 2))
        val end = addToFolder(l, "f", l.item("c")!!)!!
        assertEquals(listOf("a", "b", "c"), end.folderMembers("f").map { it.id })
        assertNull(end.pageOf("c"))
        val front = addToFolder(end, "f", end.item("d")!!, rank = 0)!!
        assertEquals(listOf("d", "a", "b", "c"), front.folderMembers("f").map { it.id })
        assertEquals(listOf(0, 1, 2, 3), front.folderMembers("f").map { it.rank })
    }

    @Test fun addToFolder_existingMemberIsAReorderNotADissolve() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1))
        val out = addToFolder(l, "f", l.item("a")!!, rank = 5)!!
        assertEquals(listOf("b", "a"), out.folderMembers("f").map { it.id })
    }

    @Test fun addToFolder_refusesMissingFolderAndNonIcons() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1), widget("w", x = 1, w = 1, h = 1))
        assertNull(addToFolder(l, "nope", app("x")))
        assertNull(addToFolder(l, "f", l.item("w")!!))
        assertNull(addToFolder(l, "f", l.item("f")!!))
    }

    @Test fun removeFromFolder_dissolvesWhenOneAppIsLeft() {
        val l = layout(folder("f", x = 3, y = 2, label = "X"), member("a", "f", 0), member("b", "f", 1))
        val out = removeFromFolder(l, "f", "a")
        assertNull(out.item("f"))
        assertNull(out.item("a"))
        val b = out.item("b")!!
        assertEquals(Container.Page("p1"), b.container)
        assertEquals(Cell(3, 2), b.cell)
        assertEquals(0, b.rank)
    }

    @Test fun removeFromFolder_keepsAFolderOfTwoAndRenumbers() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1), member("c", "f", 2))
        val out = removeFromFolder(l, "f", "a")
        assertEquals(listOf("b" to 0, "c" to 1), out.folderMembers("f").map { it.id to it.rank })
    }

    @Test fun removeFromFolder_ignoresNonMembers() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1), app("c", x = 1))
        assertEquals(l, removeFromFolder(l, "f", "c"))
    }

    @Test fun reorderInFolder_movesAndClamps() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1), member("c", "f", 2))
        assertEquals(listOf("b", "c", "a"), reorderInFolder(l, "f", "a", 2).folderMembers("f").map { it.id })
        assertEquals(listOf("c", "a", "b"), reorderInFolder(l, "f", "c", -4).folderMembers("f").map { it.id })
        assertEquals(l, reorderInFolder(l, "f", "zz", 0))
    }

    @Test fun normalizeFolders_dropsEmptyAndDissolvesSingles() {
        val l = layout(folder("empty"), folder("one", x = 1), member("a", "one", 3), folder("two", x = 2), member("b", "two", 5), member("c", "two", 9))
        val out = normalizeFolders(l)
        assertNull(out.item("empty"))
        assertNull(out.item("one"))
        assertEquals(Cell(1, 0), out.cellOf("a"))
        assertEquals(listOf("b" to 0, "c" to 1), out.folderMembers("two").map { it.id to it.rank })
    }

    @Test fun removingAFolderRemovesItsMembers() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1), app("c", x = 1))
        assertEquals(listOf("c"), removeItem(l, "f").items.map { it.id })
    }

    @Test fun draggingAMemberOutOfATwoAppFolderDissolvesIt() {
        val l = layout(folder("f", x = 1, y = 1), member("a", "f", 0), member("b", "f", 1))
        val out = moveTo(l, l.item("a")!!, "p1", Cell(3, 3), G4x4)!!
        assertNull(out.item("f"))
        assertEquals(Cell(1, 1), out.cellOf("b"))
        assertEquals(Cell(3, 3), out.cellOf("a"))
    }

    @Test fun movingAFolderKeepsItsMembers() {
        val l = layout(folder("f"), member("a", "f", 0), member("b", "f", 1))
        val out = placeAt(l, l.item("f")!!, "p1", Cell(2, 2), G4x4)!!
        assertEquals(Cell(2, 2), out.cellOf("f"))
        assertEquals(listOf("a", "b"), out.folderMembers("f").map { it.id })
    }

    @Test fun addToFolder_refusesAStackOrAnAppAsTheTarget_andAWidgetAsTheItem() {
        val l = layout(app("a"), app("b", x = 1), LayoutItem("s", ItemKind.STACK, Container.Page("p1"), Cell(2, 0), Span(2, 2)))
        assertNull("an app is no folder", addToFolder(l, "a", app("n", x = 3)))
        assertNull("a stack is no folder", addToFolder(l, "s", app("n", x = 3)))
        val f = layout(folder("f"), member("m", "f", 0))
        assertNull("a widget never joins a folder", addToFolder(f, "f", widget("w", y = 1, w = 1, h = 1)))
    }

    @Test fun addToFolder_aMemberAlreadyThere_isReorderedToTheEndOrToTheRank() {
        val l = layout(folder("f"), member("m1", "f", 0), member("m2", "f", 1), member("m3", "f", 2))
        assertEquals(listOf("m2", "m3", "m1"), addToFolder(l, "f", l.item("m1")!!)!!.folderMembers("f").map { it.id })
        assertEquals(listOf("m3", "m1", "m2"), addToFolder(l, "f", l.item("m3")!!, 0)!!.folderMembers("f").map { it.id })
    }

    @Test fun addToFolder_aRankPastTheEndOrBelowZero_isClamped() {
        val l = layout(folder("f"), member("m1", "f", 0), member("m2", "f", 1), app("n", x = 2))
        assertEquals(listOf("m1", "m2", "n"), addToFolder(l, "f", l.item("n")!!, 50)!!.folderMembers("f").map { it.id })
        assertEquals(listOf("n", "m1", "m2"), addToFolder(l, "f", l.item("n")!!, -3)!!.folderMembers("f").map { it.id })
    }

    @Test fun removeFromFolder_aMissingItem_isTheLayoutItself() {
        val l = layout(folder("f"), member("m1", "f", 0), member("m2", "f", 1))
        assertEquals(l, removeFromFolder(l, "f", "nope"))
    }

    @Test fun normalizeFolders_leavesAnItemThatIsNoFolder_andAMissingId_alone() {
        val l = layout(app("a"), folder("f", x = 1), member("m1", "f", 0), member("m2", "f", 1))
        assertEquals(l, normalizeFolder(l, "a"))
        assertEquals(l, normalizeFolder(l, "nope"))
        assertEquals(l, normalizeFolders(l))
    }

    @Test fun aDissolvedFolder_hands_theMemberItsCell_itsStackingOrder_andItsContainer() {
        val l = layout(folder("f", x = 2, y = 1).copy(z = 4), member("m1", "f", 0), member("m2", "f", 1))
        val out = removeFromFolder(l, "f", "m2")
        assertEquals(Cell(2, 1), out.cellOf("m1"))
        assertEquals(4, out.item("m1")!!.z)
        assertEquals(0, out.item("m1")!!.rank)
        val inDock = layout(folder("f").copy(container = Container.Dock, cell = Cell(2, 0)), member("m1", "f", 0), member("m2", "f", 1))
        assertEquals(Container.Dock, removeFromFolder(inDock, "f", "m2").item("m1")!!.container)
    }
}
