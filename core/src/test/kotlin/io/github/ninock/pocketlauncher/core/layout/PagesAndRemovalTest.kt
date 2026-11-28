package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PagesAndRemovalTest {
    @Test fun addPage_atEndOrIndex() {
        val l = Layout(pages("a", "b"), emptyList())
        assertEquals(listOf(Page("a", 0), Page("b", 1), Page("c", 2)), addPage(l, "c").pages)
        assertEquals(listOf(Page("c", 0), Page("a", 1), Page("b", 2)), addPage(l, "c", index = 0).pages)
        assertEquals(listOf(Page("a", 0), Page("b", 1), Page("c", 2)), addPage(l, "c", index = 99).pages)
    }

    @Test fun removeEmptyPages_keepsUsedAndKeptPages() {
        val l = Layout(pages("a", "b", "c", "d"), listOf(app("x", page = "b"), member("m", "f", 0)))
        val out = removeEmptyPages(l, keep = setOf("d"))
        assertEquals(listOf(Page("b", 0), Page("d", 1)), out.pages)
    }

    @Test fun removeEmptyPages_neverRemovesTheLastPage() {
        val l = Layout(pages("a", "b"), listOf(docked("d", 0)))
        assertEquals(listOf(Page("a", 0)), removeEmptyPages(l).pages)
    }

    @Test fun removeEmptyPages_unchangedIsSameInstance() {
        val l = Layout(pages("a"), listOf(app("x", page = "a")))
        assertSame(l, removeEmptyPages(l))
    }

    @Test fun removePage_takesItsItemsAndFolderMembers() {
        val l = Layout(
            pages("a", "b"),
            listOf(app("x", page = "a"), folder("f", page = "a", x = 1), member("m1", "f", 0), member("m2", "f", 1), app("y", page = "b")),
        )
        val out = removePage(l, "a")
        assertEquals(listOf(Page("b", 0)), out.pages)
        assertEquals(listOf("y"), out.items.map { it.id })
    }

    @Test fun removePage_neverTheLastOne() {
        val l = Layout(pages("a"), listOf(app("x", page = "a")))
        assertSame(l, removePage(l, "a"))
    }

    @Test fun removeItem_plainAndMissing() {
        val l = layout(app("a"), app("b", x = 1))
        assertEquals(listOf("b"), removeItem(l, "a").items.map { it.id })
        assertSame(l, removeItem(l, "zz"))
    }

    @Test fun removePackage_onlyThatPackageAndProfile() {
        val shortcut = LayoutItem("s", ItemKind.SHORTCUT, Container.Page("p1"), Cell(2, 0), target = ItemTarget.shortcut("pkg.a", "id1", 0))
        val w = widget("wa", x = 0, y = 2, w = 2, h = 1).copy(target = ItemTarget.widget(3, "pkg.a/pkg.a.Clock", 0))
        val l = layout(
            app("a"), // pkg.a, serial 0
            app("a10", x = 1).copy(target = ItemTarget.app(key("a", serial = 10))), // pkg.a in the work profile
            shortcut,
            w,
            app("b", x = 3),
        )
        val out = removePackage(l, "pkg.a", 0)
        assertEquals(listOf("a10", "b"), out.items.map { it.id })
    }

    @Test fun removePackage_dissolvesTheFolderItLeaves() {
        val l = layout(folder("f", x = 2), member("a", "f", 0), member("b", "f", 1))
        val out = removePackage(l, "pkg.a", 0)
        assertNull(out.item("f"))
        assertEquals(Cell(2, 0), out.cellOf("b"))
    }

    @Test fun removePackage_nothingToRemoveIsSameInstance() {
        val l = layout(app("a"))
        assertSame(l, removePackage(l, "pkg.other", 0))
    }
}
