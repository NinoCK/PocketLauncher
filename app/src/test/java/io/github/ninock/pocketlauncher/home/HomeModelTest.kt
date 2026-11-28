package io.github.ninock.pocketlauncher.home

import io.github.ninock.pocketlauncher.apps.CatalogState
import io.github.ninock.pocketlauncher.apps.WorkProfileState
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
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

    private fun HomeModel.tile(id: String) = (pages.flatMap { it.tiles } + dock).first { it.id == id }

    @Test fun labels_overrideThenAppThenPackage() {
        val m = model(app("a", mail, 0), app("b", maps, 1, label = "Directions"), app("c", gone, 2))
        assertEquals("Mail", m.tile("a").label)
        assertEquals("Directions", m.tile("b").label)
        assertEquals("com.gone", m.tile("c").label)
    }

    @Test fun greyed_forMissingSuspendedArchivedAndPausedWorkApps() {
        val m = model(app("a", mail, 0), app("g", gone, 1), app("s", frozen, 2), app("w", workMail, 3), app("o", offloaded, 4))
        assertFalse(m.tile("a").greyed)
        assertTrue(m.tile("o").greyed)
        assertTrue(m.tile("g").greyed)
        assertTrue(m.tile("s").greyed)
        assertTrue(m.tile("w").greyed)
    }

    @Test fun folderPreview_takesTheFirstMembersInRankOrder() {
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(4, 4), label = "Work")
        val members = (0 until 6).map { i ->
            LayoutItem("m$i", ItemKind.APP, Container.Folder("f"), rank = 5 - i, target = ItemTarget.app(AppKey("p$i", "p$i.M", 0)))
        }
        val m = model(folder, *members.toTypedArray())
        val tile = m.tile("f")
        assertEquals("Work", tile.label)
        assertEquals(listOf("p5", "p4", "p3", "p2"), tile.folderPreview.map { it.packageName })
        assertEquals(1, m.pages.single().tiles.size)
    }

    @Test fun dockTilesComeInSlotOrder_andShortcutsKeepTheirTarget() {
        val shortcut = LayoutItem("s", ItemKind.SHORTCUT, Container.Dock, Cell(0, 0), target = ItemTarget.shortcut("com.mail", "compose", 0), label = "Compose")
        val m = model(app("d", maps, 3, container = Container.Dock), shortcut)
        assertEquals(listOf("s", "d"), m.dock.map { it.id })
        assertEquals(ShortcutRef("com.mail", "compose", 0), m.tile("s").shortcut)
        assertFalse(m.tile("s").greyed)
        assertEquals(listOf(maps), m.tile("d").iconKeys)
    }
}
