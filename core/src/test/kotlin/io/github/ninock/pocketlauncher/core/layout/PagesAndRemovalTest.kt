package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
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

    @Test fun addPage_aPageThatAlreadyExists_isRefused() {
        assertThrows(IllegalArgumentException::class.java) { addPage(Layout(pages("a"), emptyList()), "a") }
    }

    @Test fun addPage_clampsAnIndexOutsideTheList() {
        val l = Layout(pages("a", "b"), emptyList())
        assertEquals(listOf("z", "a", "b"), addPage(l, "z", index = -7).pages.map { it.id })
        assertEquals(listOf("a", "b", "z"), addPage(l, "z", index = 40).pages.map { it.id })
        assertEquals(listOf(Page("z", 0)), addPage(Layout.EMPTY, "z").pages)
    }

    @Test fun removeEmptyPages_aLayoutWithoutPages_isTheLayoutItself() {
        assertSame(Layout.EMPTY, removeEmptyPages(Layout.EMPTY))
    }

    @Test fun removeEmptyPages_whenEveryPageIsEmpty_keepsTheFirst_unlessAKeptOneExists() {
        val l = Layout(pages("a", "b", "c"), emptyList())
        assertEquals(listOf(Page("a", 0)), removeEmptyPages(l).pages)
        assertEquals(listOf(Page("b", 0)), removeEmptyPages(l, keep = setOf("b")).pages)
    }

    @Test fun removeEmptyPages_renumbersWhatIsLeft() {
        val l = layout(app("x", page = "c"), pageIds = listOf("a", "b", "c"))
        assertEquals(listOf(Page("c", 0)), removeEmptyPages(l).pages)
    }

    @Test fun removePage_aPageThatDoesNotExist_isTheLayoutItself() {
        val l = layout(app("a"), pageIds = listOf("p1", "p2"))
        assertSame(l, removePage(l, "nope"))
    }

    @Test fun removePage_theFirstOfSeveral_renumbersTheRest_andKeepsOtherPagesAndDockItems() {
        val l = layout(app("a", page = "p1"), app("b", page = "p2"), docked("d", 0), pageIds = listOf("p1", "p2"))
        val out = removePage(l, "p1")
        assertEquals(listOf(Page("p2", 0)), out.pages)
        assertEquals(setOf("b", "d"), out.items.map { it.id }.toSet())
    }

    @Test fun removePackage_neverRemovesAFolder_whateverItsTarget() {
        val odd = folder("f").copy(target = ItemTarget(packageName = "pkg.a", userSerial = 0))
        val l = layout(odd, app("a", x = 1))
        assertEquals(listOf("f"), removePackage(l, "pkg.a", 0).items.map { it.id })
    }

    @Test fun removePackage_aWidgetMatchesByItsProvider_butOnlyInItsOwnProfile() {
        val w = widget("w", w = 2, h = 2)
        assertEquals(emptyList<LayoutItem>(), removePackage(layout(w), "pkg.w", 0).items)
        assertEquals(listOf("w"), removePackage(layout(w), "pkg.w", 5).items.map { it.id })
    }

    @Test fun removePackage_anItemWithoutAUserSerial_isNeverRemoved() {
        val unowned = app("a").copy(target = ItemTarget(packageName = "pkg.a", className = "pkg.a.Main"))
        assertEquals(listOf("a"), removePackage(layout(unowned), "pkg.a", 0).items.map { it.id })
    }

    @Test fun removePackage_everyMemberOfAFolder_removesTheFolderToo() {
        val l = layout(folder("f"), member("m1", "f", 0), member("m2", "f", 1), app("b", x = 2))
        val out = removePackage(l, "pkg.m1", 0)
        // m1 is gone and m2, left alone in the folder, takes the folder's place.
        assertEquals(listOf("b", "m2"), out.items.map { it.id }.sorted())
        assertEquals(Cell(0, 0), out.cellOf("m2"))
    }
}
