package io.github.ninock.pocketlauncher.home

import io.github.ninock.pocketlauncher.apps.CatalogState
import io.github.ninock.pocketlauncher.apps.WorkProfileState
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.backup.PENDING_WIDGET_KEY
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.IconSwipes
import io.github.ninock.pocketlauncher.core.icons.CUSTOM_ICON_EXTRA
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.FittedLayout
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.STACK_SHOWN
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.fit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    // White-box coverage of buildHomeModel's decisions. These items skip fit(), which would repair or move the odd ones
    // (an app without a target, a stack without members) that a damaged or older stored layout can still hold.

    private fun rawModel(
        vararg items: LayoutItem,
        catalog: CatalogState = this.catalog,
        labels: Map<String, String> = emptyMap(),
        focusPaused: Set<String> = emptySet(),
    ): HomeModel {
        val layout = Layout(listOf(Page("p1", 0)), items.toList())
        return buildHomeModel(FittedLayout(layout, Grid(5, 5), DockSpec(5), layout), catalog, labels, focusPaused)
    }

    private fun catalogOf(vararg apps: AppEntry, work: WorkProfileState? = null) = CatalogState(loaded = true, apps = apps.toList(), work = work)

    private fun shortcut(id: String, pkg: String?, shortcutId: String?, serial: Long?, container: Container = Container.Page("p1"), extras: Map<String, String> = emptyMap()) =
        LayoutItem(id, ItemKind.SHORTCUT, container, Cell(0, 0), target = ItemTarget(packageName = pkg, shortcutId = shortcutId, userSerial = serial), label = "Short", extras = extras)

    private fun widget(id: String, widgetId: Int?, provider: String?, serial: Long?, container: Container = Container.Page("p1"), extras: Map<String, String> = emptyMap(), rank: Int = 0) =
        LayoutItem(id, ItemKind.WIDGET, container, Cell(0, 0), Span(2, 2), rank = rank, target = ItemTarget(widgetId = widgetId, widgetProvider = provider, userSerial = serial), extras = extras)

    @Test fun tile_isNullForAnIdThatIsNotShownAnywhere() {
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(1, 0))
        val member = LayoutItem("m", ItemKind.APP, Container.Folder("f"), target = ItemTarget.app(mail))
        val m = rawModel(app("a", mail, 0), folder, member, app("d", maps, 0, container = Container.Dock))
        assertNull(m.tile("nope"))
        // A page, the dock and a folder's members are each searched.
        assertEquals(Container.Page("p1"), m.tileOf("a").container)
        assertEquals(Container.Dock, m.tileOf("d").container)
        assertEquals(Container.Folder("f"), m.tileOf("m").container)
    }

    @Test fun anAppWithoutATarget_hasNoKey_anEmptyLabel_andIsGreyed() {
        val bare = LayoutItem("bare", ItemKind.APP, Container.Page("p1"), Cell(0, 0))
        val packageOnly = LayoutItem("pkg", ItemKind.APP, Container.Page("p1"), Cell(1, 0), target = ItemTarget(packageName = "com.half"))
        val m = rawModel(bare, packageOnly)
        assertNull(m.tileOf("bare").app)
        assertEquals("", m.tileOf("bare").label)
        assertTrue(m.tileOf("bare").greyed)
        assertFalse(m.tileOf("bare").work)
        // No class name means no key to look up, but the package still names it.
        assertNull(m.tileOf("pkg").app)
        assertEquals("com.half", m.tileOf("pkg").label)
        assertTrue(m.tileOf("pkg").greyed)
    }

    @Test fun anAppsDrawerLabel_isLookedUpByItsOwnKey_notItsPackage() {
        val m = rawModel(app("a", mail, 0), app("w", workMail, 1), labels = mapOf(workMail.flatten() to "Office mail"))
        assertEquals("Mail", m.tileOf("a").label)
        assertEquals("Office mail", m.tileOf("w").label)
    }

    @Test fun greyed_followsOnlyThePausedWorkProfile() {
        val otherWork = AppKey("com.chat", "com.chat.Main", 11)
        val apps = arrayOf(
            AppEntry(workMail, "Mail", ProfileKind.WORK, suspended = false),
            AppEntry(otherWork, "Chat", ProfileKind.WORK, suspended = false),
            AppEntry(mail, "Mail", ProfileKind.PERSONAL, suspended = false),
        )
        val items = arrayOf(app("w", workMail, 0), app("o", otherWork, 1), app("p", mail, 2))
        val paused = rawModel(*items, catalog = catalogOf(*apps, work = WorkProfileState(10, paused = true)))
        assertTrue(paused.tileOf("w").greyed)
        assertFalse("a work app of another profile than the paused one", paused.tileOf("o").greyed)
        assertFalse(paused.tileOf("p").greyed)
        val running = rawModel(*items, catalog = catalogOf(*apps, work = WorkProfileState(10, paused = false)))
        assertFalse(running.tileOf("w").greyed)
        val noWork = rawModel(*items, catalog = catalogOf(*apps))
        assertFalse(noWork.tileOf("w").greyed)
    }

    @Test fun workBadge_comesFromTheAppsProfile_orFromTheWorkSerialWhenTheAppIsGone() {
        val gonePersonal = AppKey("com.gone", "com.gone.Main", 0)
        val goneWork = AppKey("com.gone", "com.gone.Main", 10)
        val m = rawModel(app("a", mail, 0), app("w", workMail, 1), app("gp", gonePersonal, 2), app("gw", goneWork, 3))
        assertFalse(m.tileOf("a").work)
        assertTrue(m.tileOf("w").work)
        assertFalse(m.tileOf("gp").work)
        assertTrue("an uninstalled work app keeps its badge", m.tileOf("gw").work)
        // Without a work profile the serial decides nothing; the entry's own profile still does.
        val none = rawModel(app("gw", goneWork, 0), app("w", workMail, 1), catalog = catalogOf(AppEntry(workMail, "Mail", ProfileKind.WORK, suspended = false)))
        assertFalse(none.tileOf("gw").work)
        assertTrue(none.tileOf("w").work)
    }

    @Test fun focusPaused_matchesTheExactKey_andIgnoresMalformedOnes() {
        val items = arrayOf(app("a", mail, 0), app("w", workMail, 1))
        val m = rawModel(*items, focusPaused = setOf(workMail.flatten(), "not a key", ""))
        assertFalse("the same package in another profile", m.tileOf("a").greyed)
        // The work profile is paused in the shared catalog, so use one where it runs to see Focus alone.
        val running = catalogOf(AppEntry(mail, "Mail", ProfileKind.PERSONAL, suspended = false), AppEntry(workMail, "Mail", ProfileKind.WORK, suspended = false), work = WorkProfileState(10, paused = false))
        val focus = rawModel(*items, catalog = running, focusPaused = setOf(workMail.flatten(), "not a key"))
        assertFalse(focus.tileOf("a").greyed)
        assertTrue(focus.tileOf("w").greyed)
    }

    @Test fun aShortcutWithoutAPackageIdOrProfile_hasNoRef_andIsGreyed() {
        val m = rawModel(
            shortcut("noPkg", null, "compose", 0),
            shortcut("noId", "com.mail", null, 0),
            shortcut("noSerial", "com.mail", "compose", null),
            shortcut("ok", "com.mail", "compose", 0),
        )
        listOf("noPkg", "noId", "noSerial").forEach {
            assertNull("$it ref", m.tileOf(it).shortcut)
            assertTrue("$it greyed", m.tileOf(it).greyed)
        }
        assertEquals(ShortcutRef("com.mail", "compose", 0), m.tileOf("ok").shortcut)
        assertFalse(m.tileOf("ok").greyed)
        assertEquals("Short", m.tileOf("ok").label)
    }

    @Test fun aShortcutIsGreyed_whenItsAppIsMissing_orEveryCopyOfItIsSuspendedOrArchived() {
        val dual = AppKey("com.dual", "com.dual.A", 0)
        val dual2 = AppKey("com.dual", "com.dual.B", 0)
        val both = catalogOf(
            AppEntry(dual, "A", ProfileKind.PERSONAL, suspended = true),
            AppEntry(dual2, "B", ProfileKind.PERSONAL, suspended = false),
            AppEntry(frozen, "Frozen", ProfileKind.PERSONAL, suspended = true),
            AppEntry(offloaded, "Offloaded", ProfileKind.PERSONAL, suspended = false, archived = true),
        )
        val m = rawModel(
            shortcut("one", "com.dual", "x", 0),
            shortcut("frozen", "com.frozen", "x", 0),
            shortcut("away", "com.offloaded", "x", 0),
            shortcut("missing", "com.nobody", "x", 0),
            shortcut("otherProfile", "com.dual", "x", 10),
            catalog = both,
        )
        assertFalse("one launcher activity of the app is still usable", m.tileOf("one").greyed)
        assertTrue(m.tileOf("frozen").greyed)
        assertTrue(m.tileOf("away").greyed)
        assertTrue(m.tileOf("missing").greyed)
        assertTrue("the app isn't in that profile", m.tileOf("otherProfile").greyed)
    }

    @Test fun aShortcutOfThePausedWorkProfile_isGreyedAndBadged_andFocusPausesItByPackageAndProfile() {
        val m = rawModel(shortcut("w", "com.mail", "inbox", 10), shortcut("p", "com.mail", "inbox", 0))
        assertTrue(m.tileOf("w").greyed)
        assertTrue(m.tileOf("w").work)
        assertFalse(m.tileOf("p").greyed)
        assertFalse(m.tileOf("p").work)
        val focus = rawModel(shortcut("p", "com.mail", "inbox", 0), shortcut("q", "com.maps", "go", 0), focusPaused = setOf(mail.flatten()))
        assertTrue(focus.tileOf("p").greyed)
        assertFalse("another package of the same profile", focus.tileOf("q").greyed)
        val otherProfile = rawModel(shortcut("p", "com.mail", "inbox", 0), focusPaused = setOf(workMail.flatten()))
        assertFalse("the same package in another profile", otherProfile.tileOf("p").greyed)
    }

    @Test fun customIcons_belongToFoldersAndShortcuts_notToApps() {
        val icon = mapOf(CUSTOM_ICON_EXTRA to "com.pack/ic_mail")
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(3, 0), extras = icon)
        val m = rawModel(
            shortcut("s", "com.mail", "inbox", 0, extras = icon),
            shortcut("bad", "com.mail", "inbox", 0, extras = mapOf(CUSTOM_ICON_EXTRA to "not-a-ref")),
            folder,
            app("a", mail, 1).copy(extras = icon),
        )
        assertEquals(IconRef("com.pack", "ic_mail"), m.tileOf("s").customIcon)
        assertNull("an unreadable value", m.tileOf("bad").customIcon)
        assertEquals(IconRef("com.pack", "ic_mail"), m.tileOf("f").customIcon)
        assertNull("an app's icon is stored per app, not on its item", m.tileOf("a").customIcon)
    }

    @Test fun swipeActions_applyOnAPageAndInTheDock_butNotInsideAFolder() {
        val extras = mapOf(IconSwipes.UP_KEY to GestureAction.encode(GestureAction.Search), IconSwipes.DOWN_KEY to GestureAction.encode(GestureAction.Flashlight))
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(4, 4))
        val m = rawModel(
            app("page", mail, 0).copy(extras = extras),
            app("dock", maps, 0, container = Container.Dock).copy(extras = extras),
            app("inside", maps, 0, container = Container.Folder("f")).copy(extras = extras),
            shortcut("sc", "com.mail", "inbox", 0, container = Container.Dock, extras = extras),
            folder,
            app("plain", mail, 2),
        )
        assertEquals(IconSwipes(GestureAction.Search, GestureAction.Flashlight), m.tileOf("page").swipes)
        assertEquals(IconSwipes(GestureAction.Search, GestureAction.Flashlight), m.tileOf("dock").swipes)
        assertEquals(IconSwipes(GestureAction.Search, GestureAction.Flashlight), m.tileOf("sc").swipes)
        assertEquals("kept in the item, unused while it is in a folder", IconSwipes.NONE, m.tileOf("inside").swipes)
        assertEquals(IconSwipes.NONE, m.tileOf("plain").swipes)
    }

    @Test fun aFolder_countsEveryMember_butPreviewsOnlyItsApps() {
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(0, 0))
        val inFolder = Container.Folder("f")
        val tile = rawModel(
            folder,
            app("m0", mail, 0, container = inFolder).copy(rank = 0),
            shortcut("m1", "com.mail", "inbox", 0, container = inFolder).copy(rank = 1),
            app("m2", maps, 0, container = inFolder).copy(rank = 2),
        ).tileOf("f")
        assertEquals("", tile.label)
        assertEquals(3, tile.folderSize)
        assertEquals(listOf(mail, maps), tile.folderPreview)
        assertEquals(listOf(mail, maps), tile.folderApps)
        assertEquals("a folder draws its previewed apps' icons", listOf(mail, maps), tile.iconKeys)
        assertTrue("a small folder carries no member tiles", tile.folderMembers.isEmpty())
    }

    @Test fun anEmptyFolder_isStillAFolder_withNoPreview() {
        val m = rawModel(LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(0, 0)))
        val tile = m.tileOf("f")
        assertEquals(0, tile.folderSize)
        assertTrue(tile.folderPreview.isEmpty())
        assertEquals("", m.folders.getValue("f").title)
        assertTrue(m.folders.getValue("f").members.isEmpty())
    }

    @Test fun aLargeFourFolder_previewsOnlyWhatItDraws_andListsAllItsMembers() {
        val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(0, 0), Span(2, 2), folderStyle = FolderStyle.LARGE_4)
        val members = (0 until 20).map { i ->
            LayoutItem("m$i", ItemKind.APP, Container.Folder("f"), rank = i, target = ItemTarget.app(AppKey("p$i", "p$i.M", 0)))
        }
        val tile = rawModel(folder, *members.toTypedArray()).tileOf("f")
        assertEquals((0 until FolderStyle.LARGE_4.drawnApps).map { "p$it" }, tile.folderPreview.map { it.packageName })
        assertEquals(20, tile.folderMembers.size)
        assertEquals(20, tile.folderApps.size)
    }

    @Test fun aLargeFolderKeepsItsSpan_andASmallOneIsOneCell() {
        val large = LayoutItem("big", ItemKind.FOLDER, Container.Page("p1"), Cell(0, 0), Span(2, 2), folderStyle = FolderStyle.LARGE_4)
        val small = LayoutItem("small", ItemKind.FOLDER, Container.Page("p1"), Cell(3, 0), Span(2, 2), folderStyle = FolderStyle.SMALL)
        val m = rawModel(large, small)
        assertEquals(Span(2, 2), m.tileOf("big").span)
        assertEquals("a span left over from a large folder", Span.ONE, m.tileOf("small").span)
    }

    @Test fun widgets_areNamedByTheirOwnLabel_thenTheirApp_thenTheirPackage() {
        val provider = "com.maps/com.maps.Traffic"
        val m = rawModel(
            widget("named", 1, provider, 0).copy(label = "Commute"),
            widget("byApp", 2, provider, 0),
            widget("byPackage", 3, "com.nobody/com.nobody.W", 0),
            widget("noProvider", 4, null, 0),
        )
        assertEquals("Commute", m.tileOf("named").label)
        assertEquals("Maps", m.tileOf("byApp").label)
        assertEquals("com.nobody", m.tileOf("byPackage").label)
        assertEquals("", m.tileOf("noProvider").label)
    }

    @Test fun aWidgetWithoutAProfile_isDrawnAsTheOwners_andNeverGreyed() {
        val tile = rawModel(widget("w", 7, "com.maps/com.maps.Traffic", null)).tileOf("w")
        assertEquals(WidgetRef(7, "com.maps/com.maps.Traffic", 0L), tile.widget)
        assertFalse(tile.greyed)
        assertEquals("no profile to look the app up in", "com.maps", tile.label)
    }

    @Test fun aWidgetOfThePausedWorkProfile_isGreyed() {
        val m = rawModel(widget("work", 7, "com.mail/com.mail.W", 10), widget("mine", 8, "com.mail/com.mail.W", 0))
        assertTrue(m.tileOf("work").greyed)
        assertFalse(m.tileOf("mine").greyed)
        assertEquals("named by the work profile's copy of the app", "Mail", m.tileOf("work").label)
    }

    @Test fun aRestoredWidgetPlaceholder_carriesItsProfile_untilItIsAdded() {
        val provider = "com.maps/com.maps.Traffic"
        val m = rawModel(
            widget("pending", null, provider, 0, extras = mapOf(PENDING_WIDGET_KEY to "10")),
            widget("unmarked", null, provider, 0),
            widget("unreadable", null, provider, 0, extras = mapOf(PENDING_WIDGET_KEY to "ten")),
            widget("added", 5, provider, 0, extras = mapOf(PENDING_WIDGET_KEY to "10")),
            widget("nothing", null, null, 0, extras = mapOf(PENDING_WIDGET_KEY to "10")),
        )
        assertEquals(PendingWidgetRef(provider, 10), m.tileOf("pending").pendingWidget)
        assertNull("no widget yet, so no widget to draw", m.tileOf("pending").widget)
        assertNull(m.tileOf("unmarked").pendingWidget)
        assertNull(m.tileOf("unreadable").pendingWidget)
        assertNull("a bound widget is no placeholder", m.tileOf("added").pendingWidget)
        assertEquals(WidgetRef(5, provider, 0), m.tileOf("added").widget)
        assertNull(m.tileOf("nothing").pendingWidget)
        assertNull(m.tileOf("nothing").widget)
    }

    private fun stackOf(shown: String?, padding: Boolean = true): List<LayoutItem> {
        val extras = shown?.let { mapOf(STACK_SHOWN to it) }.orEmpty()
        val stack = LayoutItem("s", ItemKind.STACK, Container.Page("p1"), Cell(1, 1), Span(3, 2), z = 4, widgetPadding = padding, extras = extras)
        val inside = Container.Stack("s")
        return listOf(
            stack,
            widget("w1", 1, "com.mail/com.mail.W", 0, inside, rank = 0).copy(span = Span(1, 1)),
            widget("w2", 2, "com.maps/com.maps.W", 0, inside, rank = 1).copy(span = Span(1, 1)),
        )
    }

    @Test fun aWidgetStack_readsAsTheWidgetItShows_andCarriesEveryMemberAtItsSpan() {
        val m = rawModel(*stackOf(shown = "w2", padding = false).toTypedArray())
        val tile = m.tileOf("s")
        assertEquals(listOf("w1", "w2"), tile.stackMembers.map { it.id })
        assertEquals(1, tile.stackShown)
        assertEquals(WidgetRef(2, "com.maps/com.maps.W", 0, padding = false), tile.widget)
        assertEquals("Maps", tile.label)
        assertEquals(4, tile.z)
        assertEquals(Span(3, 2), tile.span)
        assertTrue("every member takes the stack's span", tile.stackMembers.all { it.span == Span(3, 2) })
        assertTrue("and its Padding", tile.stackMembers.all { it.widget?.padding == false })
        assertEquals("only the stack is on the page", listOf("s"), m.pages.single().tiles.map { it.id })
    }

    @Test fun aWidgetStack_showsItsFirstMember_whenNoneOrAnUnknownOneIsNamed() {
        listOf(null, "gone").forEach { named ->
            val tile = rawModel(*stackOf(shown = named).toTypedArray()).tileOf("s")
            assertEquals("shown=$named", 0, tile.stackShown)
            assertEquals("Mail", tile.label)
            assertEquals(true, tile.widget?.padding)
        }
    }

    @Test fun aStackWithoutMembers_drawsNothing() {
        val tile = rawModel(LayoutItem("s", ItemKind.STACK, Container.Page("p1"), Cell(0, 0), Span(2, 2))).tileOf("s")
        assertTrue(tile.stackMembers.isEmpty())
        assertEquals(0, tile.stackShown)
        assertEquals("", tile.label)
        assertNull(tile.widget)
    }

    @Test fun pageTiles_areOrderedByZ_thenRow_thenColumn() {
        fun at(id: String, x: Int, y: Int, z: Int = 0) = LayoutItem(id, ItemKind.APP, Container.Page("p1"), Cell(x, y), z = z, target = ItemTarget.app(mail))
        val m = rawModel(at("right", 3, 0), at("below", 0, 1), at("top", 4, 0, z = 1), at("left", 0, 0), at("under", 4, 4, z = -1))
        assertEquals(listOf("under", "left", "right", "below", "top"), m.pages.single().tiles.map { it.id })
    }

    @Test fun everyPageGetsItsOwnTiles_andEmptyOnesStayEmpty() {
        val layout = Layout(listOf(Page("p1", 0), Page("p2", 1)), listOf(app("a", mail, 0, container = Container.Page("p2"))))
        val m = buildHomeModel(FittedLayout(layout, Grid(5, 5), DockSpec(5), layout), catalog)
        assertEquals(listOf("p1", "p2"), m.pages.map { it.id })
        assertTrue(m.pages[0].tiles.isEmpty())
        assertEquals(listOf("a"), m.pages[1].tiles.map { it.id })
        assertTrue(m.dock.isEmpty())
        assertTrue(m.folders.isEmpty())
    }
}
