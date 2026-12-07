package io.github.ninock.pocketlauncher.core.importing

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.Ids
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.assertValidOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPlanTest {
    private val geometry = HomeGeometry(Grid(5, 5), DockSpec(5))
    private val work = 10L

    /** Installed: apps a…f in the personal profile (b has two launcher activities), and a and w in the work profile. */
    private val installed = listOf(
        appKey("a"), appKey("b"), AppKey("pkg.b", "pkg.b.Second", 0), appKey("c"), appKey("d"), appKey("e"), appKey("f"),
        appKey("a", work), appKey("w", work),
    )

    private fun targets(
        shortcuts: Map<Pair<String, String>, String> = emptyMap(),
        widgets: Map<String, String> = emptyMap(),
    ) = ImportTargets(
        apps = installed,
        personalSerial = 0,
        profiles = setOf(0, work),
        shortcutLabel = { pkg, id, _ -> shortcuts[pkg to id] },
        widgetLabel = { provider, _ -> widgets[provider] },
    )

    private fun plan(vararg rows: FavoriteRow, source: SourceLauncher = SourceLauncher.LAWNCHAIR, ranks: Map<Long, Int> = emptyMap(), targets: ImportTargets = targets()) =
        planImport(LauncherBackup(source, BackupMetadata(), rows.toList(), ranks), targets, geometry, Ids())

    @Test fun pages_inScreenOrder_withoutEmptyOnes() {
        val p = plan(
            appRow(1, "c", screen = 7),
            appRow(2, "a", screen = 2),
            appRow(3, "b", screen = 4, x = 3, y = 2),
            appRow(4, "zz", screen = 5),
        )
        assertEquals(3, p.pages)
        assertEquals(listOf("a", "b", "c"), p.layout.pages.map { page -> p.layout.itemsOnPage(page.id).single().pkgLetter() })
        assertEquals(Cell(3, 2), p.layout.items.single { it.pkgLetter() == "b" }.cell)
        assertEquals(listOf(0, 1, 2), p.layout.pages.map { it.position })
    }

    @Test fun pages_followWorkspaceScreenRanks_whenTheBackupHasThem() {
        val p = plan(appRow(1, "a", screen = 30), appRow(2, "b", screen = 31), ranks = mapOf(31L to 0, 30L to 1))
        assertEquals(listOf("b", "a"), p.layout.pages.map { page -> p.layout.itemsOnPage(page.id).single().pkgLetter() })
    }

    @Test fun apps_matchTheirComponent_elseThePackagesLaunchActivity() {
        val p = plan(
            appRow(1, "b", component = "pkg.b/.Second"),
            appRow(2, "c", component = "pkg.c/pkg.c.Gone", x = 1),
            row(3, type = Favorites.TYPE_APPLICATION, intent = "#Intent;action=android.intent.action.MAIN;package=pkg.d;end", x = 2),
        )
        assertEquals(
            setOf(AppKey("pkg.b", "pkg.b.Second", 0), appKey("c"), appKey("d")),
            p.layout.items.mapNotNull { it.target.appKey }.toSet(),
        )
        assertEquals(3, p.apps)
        assertTrue(p.notInstalled.isEmpty())
    }

    @Test fun missingApps_areListedByTitle_elsePackage_once() {
        val p = plan(
            appRow(1, "a"),
            appRow(2, "q", title = "Quiz", x = 1),
            appRow(3, "q", title = "Quiz", x = 2),
            appRow(4, "r", title = null, x = 3),
        )
        assertEquals(listOf("Quiz", "pkg.r"), p.notInstalled)
        assertEquals(1, p.apps)
    }

    @Test fun profiles_ownWhenShown_elsePersonal() {
        val p = plan(
            appRow(1, "a", profile = work),
            appRow(2, "a", profile = -1, x = 1),
            appRow(3, "a", profile = 99, x = 2),
            appRow(4, "w", profile = 99, x = 3),
        )
        assertEquals(listOf(work, 0L, 0L), p.layout.items.mapNotNull { it.target.userSerial })
        // w is only in the work profile; from an unknown profile it is looked for in the personal one.
        assertEquals(listOf("W"), p.notInstalled)
    }

    @Test fun dock_lawnchairKeepsItsPlaceInScreen() {
        val p = plan(
            appRow(1, "a", container = Favorites.CONTAINER_HOTSEAT, screen = 0, x = 0),
            appRow(2, "b", container = Favorites.CONTAINER_HOTSEAT, screen = 4, x = 0, y = 0),
            appRow(3, "c", container = Favorites.CONTAINER_HOTSEAT, screen = 2, x = 2),
        )
        assertEquals(listOf("a" to 0, "c" to 2, "b" to 4), p.layout.dockItems().map { it.pkgLetter() to it.cell.x })
        assertEquals(1, p.pages)
    }

    @Test fun dock_novaKeepsItsSlotInCellX_andLaterDockPagesMoveOver() {
        val p = plan(
            appRow(1, "a", container = Favorites.CONTAINER_HOTSEAT, screen = 0, x = 1),
            appRow(2, "b", container = Favorites.CONTAINER_HOTSEAT, screen = 1, x = 1),
            appRow(3, "c", container = Favorites.CONTAINER_HOTSEAT, screen = 0, x = 3),
            source = SourceLauncher.NOVA,
        )
        val dock = p.layout.dockItems().associate { it.pkgLetter() to it.cell.x }
        assertEquals(1, dock["a"])
        assertEquals(3, dock["c"])
        // b's slot is a's: it takes the nearest free one.
        assertEquals(2, dock["b"])
    }

    @Test fun dock_moreItemsThanSlots_flowOntoAPage() {
        val rows = (0 until 7).map { appRow(it + 1L, "abcdef"[it % 6].toString(), container = Favorites.CONTAINER_HOTSEAT, screen = it.toLong()) }
        val p = plan(*rows.toTypedArray())
        assertEquals(5, p.layout.dockItems().size)
        assertEquals(2, p.layout.items.count { it.container is Container.Page })
        // On the one page there is: no empty page is left before it.
        assertEquals(1, p.pages)
        p.layout.assertValidOn(geometry.grid)
    }

    @Test fun folders_keepTheirNameAndRankOrder() {
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER, title = "Tools", x = 2, y = 1),
            appRow(11, "c", container = 10, rank = 2),
            appRow(12, "a", container = 10, rank = 0),
            appRow(13, "b", container = 10, rank = 1),
            appRow(14, "zz", container = 10, rank = 3),
        )
        val folder = p.layout.items.single { it.kind == ItemKind.FOLDER }
        assertEquals("Tools", folder.label)
        assertEquals(Cell(2, 1), folder.cell)
        assertEquals(listOf("a", "b", "c"), p.layout.folderMembers(folder.id).map { it.pkgLetter() })
        assertEquals(listOf(0, 1, 2), p.layout.folderMembers(folder.id).map { it.rank })
        assertEquals(1, p.folders)
        assertEquals(3, p.apps)
    }

    @Test fun folders_withoutRanks_followTheirMembersPlaces() {
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER),
            appRow(11, "c", container = 10, x = 0, y = 1),
            appRow(12, "b", container = 10, x = 1, y = 0),
            appRow(13, "a", container = 10, x = 0, y = 0),
        )
        val folder = p.layout.items.single { it.kind == ItemKind.FOLDER }
        assertEquals(listOf("a", "b", "c"), p.layout.folderMembers(folder.id).map { it.pkgLetter() })
        assertNull(folder.label)
    }

    @Test fun folders_inTheDock_andOneLeftTurnsIntoItsApp_andEmptyOnesGo() {
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER, container = Favorites.CONTAINER_HOTSEAT, screen = 3, x = 3),
            appRow(11, "a", container = 10),
            appRow(12, "b", container = 10, rank = 1),
            row(20, type = Favorites.TYPE_FOLDER, x = 4, y = 4),
            appRow(21, "c", container = 20),
            appRow(22, "zz", container = 20, rank = 1),
            row(30, type = Favorites.TYPE_FOLDER, x = 0, y = 0),
            appRow(31, "yy", container = 30),
        )
        val docked = p.layout.dockItems().single()
        assertEquals(ItemKind.FOLDER, docked.kind)
        assertEquals(3, docked.cell.x)
        val c = p.layout.items.single { it.target.packageName == "pkg.c" }
        assertEquals(Container.Page(p.layout.pages.single().id), c.container)
        assertEquals(Cell(4, 4), c.cell)
        assertEquals(1, p.folders)
    }

    @Test fun aFolderInsideAFolder_isLeftOut() {
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER, title = "Outer"),
            appRow(11, "a", container = 10),
            appRow(12, "b", container = 10, rank = 1),
            row(13, type = Favorites.TYPE_FOLDER, title = "Inner", container = 10, rank = 2),
            appRow(14, "c", container = 13),
        )
        assertEquals(listOf("Inner"), p.leftOut)
        assertEquals(2, p.apps)
    }

    @Test fun oldShortcuts_onlyAsTheAppTheyOpen() {
        val p = plan(
            row(1, type = Favorites.TYPE_SHORTCUT, intent = "#Intent;action=android.intent.action.MAIN;component=pkg.a/.Main;end"),
            row(2, type = Favorites.TYPE_SHORTCUT, title = "News site", intent = "https://news.example#Intent;action=android.intent.action.VIEW;end", x = 1),
            row(3, type = Favorites.TYPE_SHORTCUT, title = "Call mum", intent = "#Intent;action=android.intent.action.CALL;package=pkg.b;end", x = 2),
            row(4, type = Favorites.TYPE_SHORTCUT, title = "Old game", intent = "#Intent;component=pkg.old/.Main;end", x = 3),
        )
        assertEquals(listOf(appKey("a")), p.layout.items.mapNotNull { it.target.appKey })
        assertEquals(listOf("News site", "Call mum"), p.leftOut)
        assertEquals(listOf("Old game"), p.notInstalled)
    }

    @Test fun deepShortcuts_keptWhileTheyCanBePinned() {
        val shortcuts = mapOf(("pkg.a" to "compose") to "Compose", ("pkg.b" to "blank") to "")
        val p = plan(
            row(1, type = Favorites.TYPE_DEEP_SHORTCUT, title = "New mail", intent = deep("pkg.a", "compose")),
            row(2, type = Favorites.TYPE_DEEP_SHORTCUT, title = "Old one", intent = deep("pkg.a", "gone"), x = 1),
            row(3, type = Favorites.TYPE_DEEP_SHORTCUT, title = "Ride home", intent = deep("pkg.taxi", "home"), x = 2),
            row(4, type = Favorites.TYPE_DEEP_SHORTCUT, title = "No id", intent = "#Intent;package=pkg.a;end", x = 3),
            row(5, type = Favorites.TYPE_DEEP_SHORTCUT, title = "Blank", intent = deep("pkg.b", "blank"), x = 4),
            targets = targets(shortcuts = shortcuts),
        )
        val placed = p.layout.items.filter { it.kind == ItemKind.SHORTCUT }
        assertEquals(listOf(ItemTarget.shortcut("pkg.a", "compose", 0), ItemTarget.shortcut("pkg.b", "blank", 0)), placed.map { it.target })
        // The shortcut's own label now; the backup's title when it has none.
        assertEquals(listOf("Compose", "Blank"), placed.map { it.label })
        assertEquals(listOf("Old one", "No id"), p.leftOut)
        assertEquals(listOf("Ride home"), p.notInstalled)
        assertEquals(2, p.apps)
    }

    @Test fun widgets_areListedNeverPlaced() {
        val widgets = mapOf("pkg.c/pkg.c.Clock" to "Clock")
        val p = plan(
            row(1, type = Favorites.TYPE_APPWIDGET, provider = "pkg.c/.Clock", x = 0, y = 0),
            row(2, type = Favorites.TYPE_APPWIDGET, provider = "pkg.c/pkg.c.Clock", x = 0, y = 2),
            row(3, type = Favorites.TYPE_APPWIDGET, title = "Weather", provider = "pkg.gone/.W", y = 3),
            row(4, type = Favorites.TYPE_CUSTOM_APPWIDGET, provider = "com.launcher/.Search", y = 4),
            appRow(5, "a", x = 4, y = 4),
            targets = targets(widgets = widgets),
        )
        assertEquals(listOf("Clock"), p.widgets)
        assertEquals(listOf("Weather", "com.launcher"), p.leftOut)
        assertTrue(p.layout.items.none { it.kind == ItemKind.WIDGET })
        assertEquals(Cell(4, 4), p.layout.items.single().cell)
    }

    @Test fun aBiggerGrid_isFittedWithoutLosingAnything() {
        // A 6×6 source grid, completely full, onto 5×5.
        val rows = (0 until 36).map { i -> appRow(i + 1L, "abcdef"[i % 6].toString(), x = i % 6, y = i / 6) }
        val p = plan(*rows.toTypedArray())
        assertEquals(36, p.apps)
        assertEquals(2, p.pages)
        p.layout.assertValidOn(geometry.grid)
        // What fitted stays where it was.
        assertEquals(25, p.layout.itemsOnPage(p.layout.pages[0].id).size)
    }

    @Test fun halfCells_roundDown_andCollisionsMoveToTheNearestFreeCell() {
        val p = plan(
            row(1, type = Favorites.TYPE_APPLICATION, intent = app("a"), x = 1.5, y = 2.5),
            row(2, type = Favorites.TYPE_APPLICATION, intent = app("b"), x = 1.0, y = 2.0),
            row(3, type = Favorites.TYPE_APPLICATION, intent = app("c"), x = -3.0, y = 1e9),
        )
        val cells = p.layout.items.map { it.cell }
        assertTrue(Cell(1, 2) in cells)
        assertEquals(3, cells.toSet().size)
        p.layout.assertValidOn(geometry.grid)
    }

    @Test fun nothingUsable_isOneEmptyPage() {
        val p = plan(appRow(1, "zz"), row(2, type = Favorites.TYPE_APPWIDGET, provider = "x/.Y"), row(3, type = Favorites.TYPE_NON_ACTIONABLE))
        assertFalse(p.hasItems)
        assertEquals(1, p.pages)
        assertEquals(listOf("ZZ"), p.notInstalled)
        assertEquals(listOf("x"), p.leftOut)
    }

    @Test fun otherContainers_andRepeatedIds_areIgnored() {
        val p = plan(
            appRow(1, "a"),
            appRow(1, "b", x = 1),
            appRow(2, "c", container = -102),
            appRow(3, "d", container = -201),
            row(4, type = 77, title = "App pair", x = 2),
        )
        assertEquals(listOf("a"), p.layout.items.map { it.pkgLetter() })
        assertEquals(listOf("App pair"), p.leftOut)
    }

    @Test fun rowsFromColumnValues() {
        val row = FavoriteRow.of(
            mapOf(
                "_ID" to 5L,
                "container" to "-100",
                "itemType" to 0L,
                "cellX" to 1.5,
                "cellY" to "2",
                "screen" to 3.0,
                "title" to "  Mail  ",
                "intent" to 42L,
                "appWidgetProvider" to null,
            ),
        )!!
        assertEquals(FavoriteRow(5, -100, 0, screen = 3, cellX = 1.5, cellY = 2.0, intent = "42", title = "Mail"), row)
        assertNull(FavoriteRow.of(mapOf("_id" to 1L, "container" to -100L)))
        assertNull(FavoriteRow.of(mapOf("_id" to "x", "container" to -100L, "itemType" to 0L)))
        assertNull(FavoriteRow.of(mapOf("_id" to 1L, "container" to Double.NaN, "itemType" to 0L)))
        val long = FavoriteRow.of(mapOf("_id" to 1L, "container" to -100L, "itemType" to 0L, "title" to "x".repeat(500), "intent" to "y".repeat(9_000)))!!
        assertEquals(Favorites.MAX_TITLE, long.title!!.length)
        assertNull(long.intent)
        assertNull(FavoriteRow.of(mapOf("_id" to 1L, "container" to -100L, "itemType" to 0L, "title" to "   "))!!.title)
    }

    private fun appKey(letter: String, serial: Long = 0) = AppKey("pkg.$letter", "pkg.$letter.Main", serial)

    private fun app(letter: String) = "#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;component=pkg.$letter/.Main;end"

    private fun deep(pkg: String, id: String) =
        "#Intent;action=android.intent.action.MAIN;category=com.android.launcher3.DEEP_SHORTCUT;package=$pkg;S.shortcut_id=$id;end"

    private fun appRow(
        id: Long,
        letter: String,
        container: Long = Favorites.CONTAINER_DESKTOP,
        screen: Long = 0,
        x: Int = 0,
        y: Int = 0,
        rank: Long? = null,
        profile: Long? = null,
        component: String? = null,
        title: String? = letter.uppercase(),
    ) = FavoriteRow(
        id,
        container,
        Favorites.TYPE_APPLICATION,
        screen = screen,
        cellX = x.toDouble(),
        cellY = y.toDouble(),
        rank = rank,
        profileId = profile,
        intent = component?.let { "#Intent;action=android.intent.action.MAIN;component=$it;end" } ?: app(letter),
        title = title,
    )

    private fun row(
        id: Long,
        type: Int,
        container: Long = Favorites.CONTAINER_DESKTOP,
        screen: Long = 0,
        x: Number = 0,
        y: Number = 0,
        rank: Long? = null,
        title: String? = null,
        intent: String? = null,
        provider: String? = null,
    ) = FavoriteRow(id, container, type, screen, x.toDouble(), y.toDouble(), rank, null, intent, title, provider)

    /** The letter of an app item's package (pkg.<letter>). */
    private fun LayoutItem.pkgLetter(): String = target.packageName!!.removePrefix("pkg.")
}
