package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GridAndDefaultsTest {
    @Test fun columns_fromWidth() {
        assertEquals(4, defaultColumns(320f))
        assertEquals(4, defaultColumns(359.9f))
        assertEquals(5, defaultColumns(360f))
        assertEquals(5, defaultColumns(393f)) // Poco F5
        assertEquals(5, defaultColumns(412f))
        assertEquals(6, defaultColumns(700f))
        assertEquals(7, defaultColumns(900f))
    }

    @Test fun rows_fillTheHeightAboveTheDock() {
        assertEquals(6, defaultRows(593f))
        assertEquals(5, defaultRows(500f))
        assertEquals(4, defaultRows(100f))
        assertEquals(4, defaultRows(-5f))
        assertEquals(10, defaultRows(5000f))
    }

    @Test fun theSettingsAllowFourColumnsAndFourRows_atTheLeast() {
        // I4: the owner's "the minimum columns are 4"; rows have the same floor.
        assertEquals(4..8, GridLimits.COLUMNS)
        assertEquals(4..10, GridLimits.ROWS)
        assertEquals(HomeGeometry(Grid(4, 4), DockSpec(4)), resolveGeometry(4, 4, AUTO, 393f, 593f))
        // Below the floor is outside the range, so it behaves as Auto (the store clamps it to 4 before it gets here).
        assertEquals(HomeGeometry(Grid(5, 6), DockSpec(5)), resolveGeometry(3, 3, AUTO, 393f, 593f))
        // Auto picks 4 columns on a narrow screen (below 360 dp), 5 on a typical phone.
        assertEquals(Grid(4, 6), resolveGeometry(AUTO, AUTO, AUTO, 340f, 593f).grid)
        assertEquals(Grid(5, 6), resolveGeometry(AUTO, AUTO, AUTO, 393f, 593f).grid)
    }

    @Test fun resolve_autoComesFromTheScreen() {
        assertEquals(HomeGeometry(Grid(5, 6), DockSpec(5)), resolveGeometry(AUTO, AUTO, AUTO, 393f, 593f))
    }

    @Test fun resolve_explicitValuesWin_andDockFollowsColumns() {
        assertEquals(HomeGeometry(Grid(4, 7), DockSpec(4)), resolveGeometry(4, 7, AUTO, 393f, 593f))
        assertEquals(HomeGeometry(Grid(8, 4), DockSpec(7)), resolveGeometry(8, 4, AUTO, 393f, 593f))
        assertEquals(HomeGeometry(Grid(5, 6), DockSpec(3)), resolveGeometry(AUTO, AUTO, 3, 393f, 593f))
        // Out-of-range values behave as Auto.
        assertEquals(HomeGeometry(Grid(5, 6), DockSpec(5)), resolveGeometry(99, 1, 42, 393f, 593f))
    }

    @Test fun defaultLayout_spreadsTheDockAndFillsThePageInReadingOrder() {
        val ids = Ids()
        val geometry = HomeGeometry(Grid(4, 5), DockSpec(5))
        val l = defaultLayout(
            dockApps = listOf(key("phone"), key("sms"), key("web"), key("cam")),
            pageApps = listOf(key("mail"), key("maps"), key("phone"), key("pics"), key("music"), key("cal")),
            geometry = geometry,
            newId = ids,
        )
        assertEquals(1, l.pages.size)
        assertEquals(listOf(0, 1, 3, 4), l.dockItems().map { it.cell.x })
        val page = l.itemsOnPage(l.pages[0].id).sortedWith(compareBy({ it.cell.y }, { it.cell.x }))
        // "phone" is already in the dock, so it is not repeated.
        assertEquals(listOf("mail", "maps", "pics", "music", "cal"), page.map { it.target.packageName!!.removePrefix("pkg.") })
        assertEquals(listOf(Cell(0, 0), Cell(1, 0), Cell(2, 0), Cell(3, 0), Cell(0, 1)), page.map { it.cell })
        assertEquals(l.items.size, l.items.map { it.id }.toSet().size)
        l.assertValidOn(geometry.grid)
        assertTrue(fit(l, geometry).isExact)
    }

    @Test fun defaultLayout_capsAtDockSlotsAndPageCells() {
        val l = defaultLayout((0 until 9).map { key("d$it") }, (0 until 30).map { key("p$it") }, HomeGeometry(Grid(3, 3), DockSpec(4)), Ids())
        assertEquals(listOf(0, 1, 2, 3), l.dockItems().map { it.cell.x })
        assertEquals(9, l.itemsOnPage(l.pages[0].id).size)
    }

    @Test fun spreadSlot_shapes() {
        assertEquals(listOf(2), (0 until 1).map { spreadSlot(it, 1, 5) })
        assertEquals(listOf(0, 4), (0 until 2).map { spreadSlot(it, 2, 5) })
        assertEquals(listOf(0, 2, 4), (0 until 3).map { spreadSlot(it, 3, 5) })
        assertEquals(listOf(0, 1, 2, 3, 4), (0 until 5).map { spreadSlot(it, 5, 5) })
    }

    @Test fun diff_onlyChangedRows() {
        val old = Layout(pages("a", "b"), listOf(app("x", page = "a"), app("y", page = "a", x = 1), app("z", page = "b")))
        val new = Layout(listOf(Page("a", 0), Page("c", 1)), listOf(app("x", page = "a"), app("y", page = "a", x = 2), app("w", page = "c")))
        val d = diff(old, new)
        assertEquals(listOf(Page("c", 1)), d.upsertPages)
        assertEquals(listOf("b"), d.deletePageIds)
        assertEquals(listOf("y", "w"), d.upsertItems.map { it.id })
        assertEquals(listOf("z"), d.deleteItemIds)
        assertTrue(diff(new, new).isEmpty)
    }

    @Test fun resolve_eachSettingIsCheckedAgainstItsOwnRange_atBothEnds() {
        // Columns 3 and 9 are outside 4..8, rows 3 and 11 outside 4..10, dock slots 2 and 8 outside 3..7: all Auto.
        assertEquals(HomeGeometry(Grid(5, 6), DockSpec(5)), resolveGeometry(3, 3, 2, 393f, 593f))
        assertEquals(HomeGeometry(Grid(5, 6), DockSpec(5)), resolveGeometry(9, 11, 8, 393f, 593f))
        // The ends of each range are kept.
        assertEquals(HomeGeometry(Grid(8, 10), DockSpec(7)), resolveGeometry(8, 10, 7, 393f, 593f))
        assertEquals(HomeGeometry(Grid(4, 4), DockSpec(3)), resolveGeometry(4, 4, 3, 393f, 593f))
    }

    @Test fun diff_eachKindOfChangeAlone_makesTheDiffNotEmpty() {
        val base = Layout(pages("a"), listOf(app("x", page = "a")))
        val newPage = diff(base, base.copy(pages = pages("a", "b")))
        assertEquals(listOf(Page("b", 1)), newPage.upsertPages)
        assertFalse(newPage.isEmpty)
        val gonePage = diff(Layout(pages("a", "b"), base.items), base)
        assertEquals(listOf("b"), gonePage.deletePageIds)
        assertFalse(gonePage.isEmpty)
        val newItem = diff(base, base.copy(items = base.items + app("y", page = "a", x = 1)))
        assertEquals(listOf("y"), newItem.upsertItems.map { it.id })
        assertFalse(newItem.isEmpty)
        val goneItem = diff(base, base.copy(items = emptyList()))
        assertEquals(listOf("x"), goneItem.deleteItemIds)
        assertFalse(goneItem.isEmpty)
    }
}
