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

    @Test fun counts_andHasItems() {
        val p = plan(
            appRow(1, "a"),
            row(2, type = Favorites.TYPE_FOLDER, x = 1),
            appRow(3, "b", container = 2),
            appRow(4, "c", container = 2, rank = 1),
            appRow(5, "d", screen = 1),
        )
        assertTrue(p.hasItems)
        assertEquals(2, p.pages)
        assertEquals(4, p.apps)
        assertEquals(1, p.folders)
    }

    @Test fun theSourceAndMetadata_comeThroughToThePlan() {
        val metadata = BackupMetadata(SourceGrid(columns = 4, rows = 6), dockSlots = 4)
        val p = planImport(LauncherBackup(SourceLauncher.NOVA, metadata, listOf(appRow(1, "a"))), targets(), geometry, Ids())
        assertEquals(SourceLauncher.NOVA, p.source)
        assertEquals(metadata, p.metadata)
    }

    @Test fun pages_rankedScreensFirst_thenTheRestByScreenId() {
        val p = plan(
            appRow(1, "a", screen = 5),
            appRow(2, "b", screen = 9),
            appRow(3, "c", screen = 3),
            appRow(4, "d", screen = 7),
            appRow(5, "e", screen = 2),
            ranks = mapOf(9L to 1, 3L to 1, 7L to 0),
        )
        // Rank 0, then the rank 1 pair by screen id, then the unranked by screen id.
        assertEquals(listOf("d", "c", "b", "e", "a"), p.layout.pages.map { page -> p.layout.itemsOnPage(page.id).single().pkgLetter() })
    }

    @Test fun pages_screensWithoutANumber_areScreenZero_andNegativeOnesComeFirst() {
        val p = plan(
            FavoriteRow(1, Favorites.CONTAINER_DESKTOP, Favorites.TYPE_APPLICATION, screen = null, cellX = 1.0, cellY = 0.0, intent = app("a")),
            appRow(2, "b", screen = 0),
            appRow(3, "c", screen = -1),
            appRow(4, "d", screen = 1),
        )
        assertEquals(listOf("c", "d"), listOf(p.layout.pages[0], p.layout.pages[2]).map { page -> p.layout.itemsOnPage(page.id).single().pkgLetter() })
        assertEquals(3, p.pages)
        // A and b share the page of screen 0.
        assertEquals(setOf("a", "b"), p.layout.itemsOnPage(p.layout.pages[1].id).map { it.pkgLetter() }.toSet())
    }

    @Test fun positions_withoutACell_areTheOrigin_andTheLowestIdKeepsACollidedCell() {
        val p = plan(
            FavoriteRow(5, Favorites.CONTAINER_DESKTOP, Favorites.TYPE_APPLICATION, intent = app("a")),
            FavoriteRow(3, Favorites.CONTAINER_DESKTOP, Favorites.TYPE_APPLICATION, cellX = 0.0, cellY = 0.0, intent = app("b")),
            // A half cell reads as the origin too, but sorts after the exact one whatever its id.
            FavoriteRow(1, Favorites.CONTAINER_DESKTOP, Favorites.TYPE_APPLICATION, cellX = 0.5, cellY = 0.5, intent = app("c")),
        )
        assertEquals(Cell(0, 0), p.layout.items.single { it.pkgLetter() == "b" }.cell)
        assertEquals(3, p.layout.items.map { it.cell }.toSet().size)
        assertTrue(p.layout.items.single { it.pkgLetter() == "a" }.cell in setOf(Cell(1, 0), Cell(0, 1)))
    }

    @Test fun cellsAreFlooredAndClamped_beforeTheFit() {
        // -0.5 floors to -1 and is clamped to 0; 99.9 and a huge value both clamp to 99, far past the grid.
        val p = plan(
            row(1, type = Favorites.TYPE_APPLICATION, intent = app("a"), x = -0.5, y = 2.99),
            row(2, type = Favorites.TYPE_APPLICATION, intent = app("b"), x = 99.9, y = 0),
            row(3, type = Favorites.TYPE_APPLICATION, intent = app("c"), x = 1e300, y = 0),
        )
        assertEquals(Cell(0, 2), p.layout.items.single { it.pkgLetter() == "a" }.cell)
        // The two far-out apps are brought back to the nearest free cells of row 0.
        assertEquals(setOf(Cell(4, 0), Cell(3, 0)), setOf(p.layout.items.single { it.pkgLetter() == "b" }.cell, p.layout.items.single { it.pkgLetter() == "c" }.cell))
        p.layout.assertValidOn(geometry.grid)
    }

    @Test fun aSmallerGrid_pushesWhatPokesOutOntoANewPage() {
        val tiny = HomeGeometry(Grid(2, 2), DockSpec(1))
        val p = planImport(
            LauncherBackup(
                SourceLauncher.LAWNCHAIR,
                BackupMetadata(),
                listOf(
                    appRow(1, "a"), appRow(2, "b", x = 1), appRow(3, "c", y = 1), appRow(4, "d", x = 1, y = 1), appRow(5, "e", x = 3),
                    appRow(6, "f", container = Favorites.CONTAINER_HOTSEAT, screen = 0), appRow(7, "a", container = Favorites.CONTAINER_HOTSEAT, screen = 1),
                ),
            ),
            targets(),
            tiny,
            Ids(),
        )
        assertEquals(1, p.layout.dockItems().size)
        assertEquals("f", p.layout.dockItems().single().pkgLetter())
        assertEquals(7, p.apps)
        p.layout.assertValidOn(tiny.grid)
        // The first page holds the four cells; e and the second dock app (past the one slot) follow on the next.
        assertEquals(4, p.layout.itemsOnPage(p.layout.pages[0].id).size)
        assertEquals(setOf("e", "a"), p.layout.itemsOnPage(p.layout.pages[1].id).map { it.pkgLetter() }.toSet())
    }

    @Test fun dock_aBackupAppNotInstalled_leavesItsSlotFree_andIsListed() {
        val p = plan(
            appRow(1, "zz", container = Favorites.CONTAINER_HOTSEAT, screen = 0, x = 0),
            appRow(2, "a", container = Favorites.CONTAINER_HOTSEAT, screen = 1, x = 1),
            source = SourceLauncher.NOVA,
        )
        assertEquals(listOf("a" to 1), p.layout.dockItems().map { it.pkgLetter() to it.cell.x })
        assertEquals(listOf("ZZ"), p.notInstalled)
    }

    @Test fun dock_novaWithoutAScreen_isDockPageZero_andHalfSlotsRoundDown() {
        val p = plan(
            FavoriteRow(1, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPLICATION, screen = null, cellX = 2.5, intent = app("a")),
            FavoriteRow(2, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPLICATION, screen = 0, cellX = 2.0, intent = app("b")),
            FavoriteRow(3, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPLICATION, screen = null, cellX = null, intent = app("c")),
            source = SourceLauncher.NOVA,
        )
        // a and b both want slot 2 on dock page 0: the lower row id (a) keeps it, c wants slot 0.
        val dock = p.layout.dockItems().associate { it.pkgLetter() to it.cell.x }
        assertEquals(0, dock["c"])
        assertEquals(2, dock["a"])
        assertTrue(dock["b"] in setOf(1, 3))
        assertEquals(3, dock.size)
    }

    @Test fun dock_lawnchairWithoutAScreen_usesCellX_andScreenIsClamped() {
        val p = plan(
            FavoriteRow(1, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPLICATION, screen = null, cellX = 3.0, intent = app("a")),
            FavoriteRow(2, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPLICATION, screen = -7, cellX = 4.0, intent = app("b")),
            FavoriteRow(3, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPLICATION, screen = 5_000, cellX = 0.0, intent = app("c")),
            FavoriteRow(4, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPLICATION, screen = null, cellX = null, intent = app("d")),
        )
        val dock = p.layout.dockItems().associate { it.pkgLetter() to it.cell.x }
        // b (screen -7) is clamped to slot 0; d has neither, so also asks for 0 and moves to the nearest free slot.
        assertEquals(3, dock["a"])
        assertEquals(0, dock["b"])
        assertEquals(4, dock["c"])
        assertEquals(1, dock["d"])
    }

    @Test fun apps_anIntentWithNoPackageOrNoIntent_isLeftOut_byTitleWhenItHasOne() {
        val p = plan(
            row(1, type = Favorites.TYPE_APPLICATION, title = "No intent"),
            row(2, type = Favorites.TYPE_APPLICATION, title = "No package", intent = "#Intent;action=android.intent.action.MAIN;end", x = 1),
            row(3, type = Favorites.TYPE_APPLICATION, title = "A link", intent = "tel:123", x = 2),
            row(4, type = Favorites.TYPE_APPLICATION, title = "Blank", intent = "   ", x = 3),
            row(5, type = Favorites.TYPE_APPLICATION, intent = "#Intent;end", x = 4),
            row(6, type = Favorites.TYPE_APPLICATION, x = 0, y = 1),
        )
        assertEquals(listOf("No intent", "No package", "A link", "Blank"), p.leftOut)
        assertTrue(p.notInstalled.isEmpty())
        assertFalse(p.hasItems)
    }

    @Test fun apps_aTypeZeroRow_isNotHeldToTheLauncherIconShape_butAShortcutIs() {
        // Launcher3 stores plain apps with MAIN intents; an odd action on a type 0 row still names its package, so it comes over.
        val view = "#Intent;action=android.intent.action.VIEW;package=pkg.a;end"
        val p = plan(
            row(1, type = Favorites.TYPE_APPLICATION, intent = view),
            row(2, type = Favorites.TYPE_SHORTCUT, title = "Web", intent = view, x = 1),
            row(3, type = Favorites.TYPE_SHORTCUT, intent = "#Intent;action=android.intent.action.VIEW;package=pkg.web;end", x = 2),
        )
        assertEquals(listOf(appKey("a")), p.layout.items.mapNotNull { it.target.appKey })
        // A left-out shortcut is named by its title, else by its package.
        assertEquals(listOf("Web", "pkg.web"), p.leftOut)
    }

    @Test fun apps_aShortcutWithNoActionButAPackage_opensThatApp() {
        val p = plan(row(1, type = Favorites.TYPE_SHORTCUT, intent = "#Intent;package=pkg.c;end"))
        assertEquals(listOf(appKey("c")), p.layout.items.mapNotNull { it.target.appKey })
    }

    @Test fun apps_theComponentsPackageDecides_overThePackageAttribute() {
        val p = plan(row(1, type = Favorites.TYPE_APPLICATION, intent = "#Intent;package=pkg.d;component=pkg.a/.Main;end"))
        assertEquals(listOf(appKey("a")), p.layout.items.mapNotNull { it.target.appKey })
    }

    @Test fun apps_theComponentIsLookedForInTheItemsProfile() {
        val p = plan(
            appRow(1, "a", profile = work),
            // pkg.w exists only in the work profile: asked for in the personal one it is not installed.
            appRow(2, "w", profile = 0, x = 1),
            appRow(3, "w", profile = work, x = 2),
        )
        assertEquals(listOf(appKey("a", work), appKey("w", work)), p.layout.items.mapNotNull { it.target.appKey })
        assertEquals(listOf("W"), p.notInstalled)
    }

    @Test fun apps_aPackageOnlyIntent_takesTheCatalogsFirstActivity() {
        val reversed = ImportTargets(
            apps = listOf(AppKey("pkg.b", "pkg.b.Second", 0), appKey("b")),
            personalSerial = 0,
            profiles = setOf(0),
        )
        val p = plan(
            row(1, type = Favorites.TYPE_APPLICATION, intent = "#Intent;package=pkg.b;end"),
            // A component that is gone falls back to the same first activity.
            row(2, type = Favorites.TYPE_APPLICATION, intent = "#Intent;component=pkg.b/.Gone;end", x = 1),
            targets = reversed,
        )
        assertEquals(listOf(AppKey("pkg.b", "pkg.b.Second", 0), AppKey("pkg.b", "pkg.b.Second", 0)), p.layout.items.mapNotNull { it.target.appKey })
    }

    @Test fun profiles_theUnknownOnesFallToThePersonalSerial_whateverItIs() {
        val other = ImportTargets(apps = listOf(AppKey("pkg.a", "pkg.a.Main", 7)), personalSerial = 7, profiles = setOf(7))
        val p = plan(appRow(1, "a", profile = 0), appRow(2, "a", profile = 7, x = 1), appRow(3, "a", profile = null, x = 2), targets = other)
        assertEquals(listOf(7L, 7L, 7L), p.layout.items.mapNotNull { it.target.userSerial })
    }

    @Test fun deepShortcuts_aMissingIntentOrAMissingId_isLeftOut() {
        val p = plan(
            row(1, type = Favorites.TYPE_DEEP_SHORTCUT, title = "No intent"),
            row(2, type = Favorites.TYPE_DEEP_SHORTCUT, title = "Not an intent", intent = "mailto:x@y", x = 1),
            row(3, type = Favorites.TYPE_DEEP_SHORTCUT, intent = "#Intent;package=pkg.a;S.shortcut_id=;end", x = 2),
            row(4, type = Favorites.TYPE_DEEP_SHORTCUT, intent = "#Intent;S.shortcut_id=abc;end", x = 3),
            row(5, type = Favorites.TYPE_DEEP_SHORTCUT, x = 4),
            targets = targets(shortcuts = mapOf(("pkg.a" to "abc") to "Abc")),
        )
        // Left out by title, else by the package when the intent has one; nothing to name when it has neither.
        assertEquals(listOf("No intent", "Not an intent", "pkg.a"), p.leftOut)
        assertFalse(p.hasItems)
    }

    @Test fun deepShortcuts_aBlankLabelAndNoTitle_isNoLabel_andTheProfileIsAskedFor() {
        val asked = ArrayList<Triple<String, String, Long>>()
        val targets = ImportTargets(
            apps = installed,
            personalSerial = 0,
            profiles = setOf(0, work),
            shortcutLabel = { pkg, id, serial ->
                asked += Triple(pkg, id, serial)
                "  "
            },
        )
        val p = plan(
            row(1, type = Favorites.TYPE_DEEP_SHORTCUT, intent = deep("pkg.a", "x")),
            FavoriteRow(2, Favorites.CONTAINER_DESKTOP, Favorites.TYPE_DEEP_SHORTCUT, cellX = 1.0, cellY = 0.0, profileId = work, intent = deep("pkg.a", "y"), title = "Titled"),
            targets = targets,
        )
        assertEquals(listOf(Triple("pkg.a", "x", 0L), Triple("pkg.a", "y", work)), asked)
        // A label of only blanks is no label: the backup's title stands in, and with no title the item has none.
        assertEquals(listOf(null, "Titled"), p.layout.items.map { it.label })
        assertEquals(listOf(ItemTarget.shortcut("pkg.a", "x", 0), ItemTarget.shortcut("pkg.a", "y", work)), p.layout.items.map { it.target })
    }

    @Test fun deepShortcuts_inTheDockAndInAFolder() {
        val p = plan(
            row(1, type = Favorites.TYPE_DEEP_SHORTCUT, container = Favorites.CONTAINER_HOTSEAT, screen = 2, x = 2, intent = deep("pkg.a", "d")),
            row(10, type = Favorites.TYPE_FOLDER, x = 1),
            row(11, type = Favorites.TYPE_DEEP_SHORTCUT, container = 10, intent = deep("pkg.a", "f")),
            appRow(12, "b", container = 10, rank = 1),
            targets = targets(shortcuts = mapOf(("pkg.a" to "d") to "Dock one", ("pkg.a" to "f") to "Folder one")),
        )
        assertEquals(listOf(ItemKind.SHORTCUT), p.layout.dockItems().map { it.kind })
        assertEquals(2, p.layout.dockItems().single().cell.x)
        val folder = p.layout.items.single { it.kind == ItemKind.FOLDER }
        assertEquals(listOf(ItemKind.SHORTCUT, ItemKind.APP), p.layout.folderMembers(folder.id).map { it.kind })
        assertEquals(listOf(0, 1), p.layout.folderMembers(folder.id).map { it.rank })
    }

    @Test fun widgets_withoutAUsableProvider_areLeftOutByTitleOnly() {
        val p = plan(
            row(1, type = Favorites.TYPE_APPWIDGET, title = "No provider"),
            row(2, type = Favorites.TYPE_APPWIDGET, title = "Garbled", provider = "no slash here"),
            row(3, type = Favorites.TYPE_APPWIDGET, provider = "garbled too"),
            row(4, type = Favorites.TYPE_CUSTOM_APPWIDGET),
            row(5, type = Favorites.TYPE_APPWIDGET, provider = "pkg.x/.W"),
        )
        // The last has a provider, so it is named by its package; the garbled and untitled ones have no name to give.
        assertEquals(listOf("No provider", "Garbled", "pkg.x"), p.leftOut)
        assertTrue(p.widgets.isEmpty())
    }

    @Test fun widgets_areAskedForByFlattenedProviderAndProfile_inTheDockAndFoldersToo() {
        val asked = ArrayList<Pair<String, Long>>()
        val targets = ImportTargets(
            apps = installed,
            personalSerial = 0,
            profiles = setOf(0, work),
            widgetLabel = { provider, serial ->
                asked += provider to serial
                provider.substringAfterLast('.')
            },
        )
        val p = plan(
            FavoriteRow(1, Favorites.CONTAINER_DESKTOP, Favorites.TYPE_APPWIDGET, widgetProvider = "pkg.c/.Clock", profileId = work),
            FavoriteRow(2, Favorites.CONTAINER_HOTSEAT, Favorites.TYPE_APPWIDGET, widgetProvider = "pkg.c/pkg.c.Weather", profileId = 55),
            FavoriteRow(3, Favorites.CONTAINER_DESKTOP, Favorites.TYPE_FOLDER, cellX = 1.0),
            FavoriteRow(4, 3, Favorites.TYPE_APPWIDGET, widgetProvider = "pkg.c/pkg.c.Notes"),
            targets = targets,
        )
        assertEquals(listOf("pkg.c/pkg.c.Clock" to work, "pkg.c/pkg.c.Weather" to 0L, "pkg.c/pkg.c.Notes" to 0L), asked)
        assertEquals(listOf("Clock", "Weather", "Notes"), p.widgets)
        assertFalse(p.hasItems)
    }

    @Test fun appPairsAndOtherUnknownTypes_areLeftOut_butNonActionableRowsAreSilent() {
        val p = plan(
            row(1, type = 10, title = "Pair"),
            row(2, type = 3, x = 1),
            row(3, type = Favorites.TYPE_NON_ACTIONABLE, title = "Divider", x = 2),
            row(4, type = Favorites.TYPE_NON_ACTIONABLE, container = Favorites.CONTAINER_HOTSEAT),
            row(5, type = 99, title = "In dock", container = Favorites.CONTAINER_HOTSEAT),
        )
        assertEquals(listOf("Pair", "In dock"), p.leftOut)
    }

    @Test fun folders_ranksAreContiguous_andRowsThatDontComeOverTakeNone() {
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER, title = "Mixed"),
            appRow(11, "zz", container = 10, rank = 0),
            row(12, type = Favorites.TYPE_NON_ACTIONABLE, container = 10, rank = 1),
            row(13, type = Favorites.TYPE_APPWIDGET, container = 10, rank = 2, provider = "pkg.c/.W"),
            appRow(14, "a", container = 10, rank = 3),
            appRow(15, "b", container = 10, rank = 9),
            targets = targets(widgets = mapOf("pkg.c/pkg.c.W" to "Widget")),
        )
        val folder = p.layout.items.single { it.kind == ItemKind.FOLDER }
        assertEquals(listOf("a", "b"), p.layout.folderMembers(folder.id).map { it.pkgLetter() })
        assertEquals(listOf(0, 1), p.layout.folderMembers(folder.id).map { it.rank })
        assertEquals(listOf("ZZ"), p.notInstalled)
        assertEquals(listOf("Widget"), p.widgets)
    }

    @Test fun folders_memberOrder_rankThenScreenThenPlaceThenId_aMissingNumberCountsAsZero() {
        val none = FavoriteRow(15, 10, Favorites.TYPE_APPLICATION, intent = app("a"))
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER),
            none,
            appRow(13, "b", container = 10, rank = 0),
            appRow(14, "c", container = 10, screen = 1),
            appRow(16, "d", container = 10, rank = 1),
            appRow(17, "e", container = 10, rank = 0, screen = 0, y = 1),
            appRow(18, "f", container = 10, rank = 0, screen = 0, x = 1),
        )
        val folder = p.layout.items.single { it.kind == ItemKind.FOLDER }
        // b (id 13) and a (id 15, nothing set) are equal but for the id; f is a column on, e a row on, c a screen on, d a rank on.
        assertEquals(listOf("b", "a", "f", "e", "c", "d"), p.layout.folderMembers(folder.id).map { it.pkgLetter() })
    }

    @Test fun folders_aNestedFolderWithNoTitle_isLeftOutWithoutAName() {
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER),
            appRow(11, "a", container = 10),
            appRow(12, "b", container = 10, rank = 1),
            row(13, type = Favorites.TYPE_FOLDER, container = 10, rank = 2),
            appRow(14, "c", container = 13),
        )
        assertTrue(p.leftOut.isEmpty())
        assertEquals(2, p.apps)
    }

    @Test fun folders_membersOfFoldersNotOnHome_areIgnored() {
        val p = plan(
            appRow(1, "a"),
            // A folder in Nova's drawer groups, one that isn't there, and a member pointing at an app row.
            row(20, type = Favorites.TYPE_FOLDER, container = -200, title = "Drawer group"),
            appRow(21, "b", container = 20),
            appRow(22, "c", container = 404),
            appRow(23, "d", container = 1),
        )
        assertEquals(listOf("a"), p.layout.items.map { it.pkgLetter() })
        assertTrue(p.leftOut.isEmpty())
        assertTrue(p.notInstalled.isEmpty())
    }

    @Test fun folders_aRepeatedId_isTheFirstRow_soAFolderSharingAnAppsIdIsDropped() {
        val p = plan(
            appRow(10, "a"),
            row(10, type = Favorites.TYPE_FOLDER, title = "Shadowed", x = 1),
            appRow(11, "b", container = 10),
        )
        assertEquals(listOf("a"), p.layout.items.map { it.pkgLetter() })
        assertEquals(0, p.folders)
    }

    @Test fun previewLists_followThePlacesOfTheBackup_desktopThenDockThenFolders() {
        val p = plan(
            row(10, type = Favorites.TYPE_FOLDER, x = 4),
            appRow(11, "f1", container = 10),
            appRow(11, "ignored", container = 10),
            appRow(12, "f2", container = 10, rank = 1),
            appRow(13, "d1", container = Favorites.CONTAINER_HOTSEAT, screen = 1),
            appRow(14, "m2", x = 2, y = 1, screen = 1),
            appRow(15, "m1", x = 1, y = 1),
            appRow(16, "a1", x = 0, y = 0, screen = 1),
            row(17, type = Favorites.TYPE_APPWIDGET, title = "Late widget", x = 3),
            row(18, type = Favorites.TYPE_APPWIDGET, title = "Early widget", provider = "q/.W"),
            targets = targets(widgets = mapOf("q/q.W" to "First widget")),
        )
        // Screen 0 first (row by row, then column), then screen 1, then the dock, then the folder's members.
        assertEquals(listOf("M1", "A1", "M2", "D1", "F1", "F2"), p.notInstalled)
        assertEquals(listOf("Late widget"), p.leftOut)
        assertEquals(listOf("First widget"), p.widgets)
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
