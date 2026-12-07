package io.github.ninock.pocketlauncher.home

import io.github.ninock.pocketlauncher.apps.CatalogState
import io.github.ninock.pocketlauncher.apps.WorkProfileState
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.fit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModelTest {
    private val mail = AppKey("com.mail", "com.mail.Main", 0)
    private val maps = AppKey("com.maps", "com.maps.Main", 0)
    private val workMail = AppKey("com.mail", "com.mail.Main", 10)
    private val gone = AppKey("com.gone", "com.gone.Main", 0)
    private val frozen = AppKey("com.frozen", "com.frozen.Main", 0)
    private val offloaded = AppKey("com.offloaded", "com.offloaded.Main", 0)

    private fun app(id: String, key: AppKey, x: Int, label: String? = null, container: Container = Container.Page("p1")) =
        LayoutItem(id, ItemKind.APP, container, Cell(x, 0), target = ItemTarget.app(key), label = label)

    private val catalog = CatalogState(
        loaded = true,
        apps = listOf(
            AppEntry(mail, "Mail", ProfileKind.PERSONAL, suspended = false),
            AppEntry(maps, "Maps", ProfileKind.PERSONAL, suspended = false),
            AppEntry(workMail, "Mail", ProfileKind.WORK, suspended = false),
            AppEntry(frozen, "Frozen", ProfileKind.PERSONAL, suspended = true),
            AppEntry(offloaded, "Offloaded", ProfileKind.PERSONAL, suspended = false, archived = true),
        ),
        work = WorkProfileState(10, paused = true),
    )

    private fun model(vararg items: LayoutItem) =
        buildHomeModel(fit(Layout(listOf(Page("p1", 0)), items.toList()), Grid(5, 5), DockSpec(5)), catalog)

    private fun HomeModel.tileOf(id: String) = requireNotNull(tile(id)) { "no tile $id" }

    @Test fun labels_overrideThenAppThenPackage() {
        val m = model(app("a", mail, 0), app("b", maps, 1, label = "Directions"), app("c", gone, 2))
        assertEquals("Mail", m.tileOf("a").label)
        assertEquals("Directions", m.tileOf("b").label)
        assertEquals("com.gone", m.tileOf("c").label)
    }

    @Test fun greyed_forMissingSuspendedArchivedAndPausedWorkApps() {
        val m = model(app("a", mail, 0), app("g", gone, 1), app("s", frozen, 2), app("w", workMail, 3), app("o", offloaded, 4))
        assertFalse(m.tileOf("a").greyed)
        assertTrue(m.tileOf("o").greyed)
        assertTrue(m.tileOf("g").greyed)
        assertTrue(m.tileOf("s").greyed)
        assertTrue(m.tileOf("w").greyed)
    }

    @Test fun greyed_forAppsFocusPauses_andTheirShortcuts() {
        val shortcut = LayoutItem(
            "sc",
            ItemKind.SHORTCUT,
            Container.Page("p1"),
            Cell(2, 0),
            target = ItemTarget.shortcut("com.mail", "compose", 0),
        )
        val items = arrayOf(app("a", mail, 0), app("b", maps, 1), shortcut)
        val fitted = fit(Layout(listOf(Page("p1", 0)), items.toList()), Grid(5, 5), DockSpec(5))
        val plain = buildHomeModel(fitted, catalog)
        assertFalse(plain.tileOf("a").greyed)
        assertFalse(plain.tileOf("sc").greyed)
        val paused = buildHomeModel(fitted, catalog, focusPaused = setOf(mail.flatten()))
        assertTrue(paused.tileOf("a").greyed)
        assertFalse(paused.tileOf("b").greyed)
        assertTrue("its shortcut pauses with it", paused.tileOf("sc").greyed)
    }

    @Test fun folderPreview_takesTheFirstMembersInRankOrder() {
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(4, 4), label = "Work")
        val members = (0 until 6).map { i ->
            LayoutItem("m$i", ItemKind.APP, Container.Folder("f"), rank = 5 - i, target = ItemTarget.app(AppKey("p$i", "p$i.M", 0)))
        }
        val m = model(folder, *members.toTypedArray())
        val tile = m.tileOf("f")
        assertEquals("Work", tile.label)
        assertEquals(listOf("p5", "p4", "p3", "p2"), tile.folderPreview.map { it.packageName })
        // L1: its notification dot is every app's, not only the previewed ones'.
        assertEquals(listOf("p5", "p4", "p3", "p2", "p1", "p0"), tile.folderApps.map { it.packageName })
        assertEquals(6, tile.folderSize)
        assertEquals(1, m.pages.single().tiles.size)
        // The open folder lists every member in rank order, as tiles of their own.
        val open = m.folders.getValue("f")
        assertEquals("Work", open.title)
        assertEquals(listOf("m5", "m4", "m3", "m2", "m1", "m0"), open.members.map { it.id })
        assertEquals(Container.Folder("f"), m.tileOf("m0").container)
    }

    @Test fun aLargeFolder_isTwoByTwo_andCarriesItsMembersAsTiles() {
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(1, 1), Span(2, 2), label = "Everyday", folderStyle = FolderStyle.LARGE_9)
        val members = (0 until 20).map { i ->
            LayoutItem("m$i", ItemKind.APP, Container.Folder("f"), rank = i, target = ItemTarget.app(AppKey("p$i", "p$i.M", 0)))
        }
        val tile = model(folder, *members.toTypedArray()).tileOf("f")
        assertEquals(FolderStyle.LARGE_9, tile.folderStyle)
        assertEquals(Span(2, 2), tile.span)
        assertEquals((0 until 20).map { "m$it" }, tile.folderMembers.map { it.id })
        assertEquals(Container.Folder("f"), tile.folderMembers.first().container)
        // Warmed with the page: the eight apps it shows and the four its mini grid draws (always 2×2, K1).
        assertEquals((0 until 12).map { "p$it" }, tile.folderPreview.map { it.packageName })
    }

    @Test fun aFolderInTheDock_isAlwaysDrawnSmall() {
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Dock, Cell(0, 0), folderStyle = FolderStyle.LARGE_4)
        val members = (0 until 2).map { i -> LayoutItem("m$i", ItemKind.APP, Container.Folder("f"), rank = i, target = ItemTarget.app(AppKey("p$i", "p$i.M", 0))) }
        val tile = model(folder, *members.toTypedArray()).tileOf("f")
        assertEquals(FolderStyle.SMALL, tile.folderStyle)
        assertEquals(Span.ONE, tile.span)
        assertTrue(tile.folderMembers.isEmpty())
    }

    @Test fun drawerLabelOverrides_applyUnlessTheItemHasItsOwn() {
        val layout = Layout(listOf(Page("p1", 0)), listOf(app("a", mail, 0), app("b", mail, 1, label = "Mine")))
        val m = buildHomeModel(fit(layout, Grid(5, 5), DockSpec(5)), catalog, labels = mapOf(mail.flatten() to "Post"))
        assertEquals("Post", m.tileOf("a").label)
        assertEquals("Mine", m.tileOf("b").label)
        assertEquals("the stored layout, by identity", true, m.source === layout)
    }

    @Test fun dockTilesComeInSlotOrder_andShortcutsKeepTheirTarget() {
        val shortcut = LayoutItem("s", ItemKind.SHORTCUT, Container.Dock, Cell(0, 0), target = ItemTarget.shortcut("com.mail", "compose", 0), label = "Compose")
        val m = model(app("d", maps, 3, container = Container.Dock), shortcut)
        assertEquals(listOf("s", "d"), m.dock.map { it.id })
        assertEquals(ShortcutRef("com.mail", "compose", 0), m.tileOf("s").shortcut)
        assertFalse(m.tileOf("s").greyed)
        assertEquals(listOf(maps), m.tileOf("d").iconKeys)
    }

    @Test fun widgets_carryTheirIdProviderAndZ_namedByTheirApp() {
        val w = LayoutItem(
            "w",
            ItemKind.WIDGET,
            Container.Page("p1"),
            Cell(0, 1),
            Span(3, 2),
            z = 2,
            target = ItemTarget.widget(31, "com.maps/com.maps.Traffic", 0),
        )
        val tile = model(w, app("a", mail, 4)).tileOf("w")
        assertEquals(WidgetRef(31, "com.maps/com.maps.Traffic", 0), tile.widget)
        assertEquals(Span(3, 2), tile.span)
        assertEquals(2, tile.z)
        assertEquals("Maps", tile.label)
        val stack = model(w, app("a", mail, 4)).pages.single().tiles.map { it.id }
        assertEquals("drawn in z order", listOf("a", "w"), stack)
        // I4: its Padding, on by default, is what the tile draws.
        assertEquals(true, tile.widget!!.padding)
        assertEquals(false, model(w.copy(widgetPadding = false)).tileOf("w").widget!!.padding)
    }
}
