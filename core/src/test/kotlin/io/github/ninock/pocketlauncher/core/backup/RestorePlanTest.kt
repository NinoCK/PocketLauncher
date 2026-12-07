package io.github.ninock.pocketlauncher.core.backup

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.STACK_SHOWN
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestorePlanTest {
    private val backupProfiles = listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(10, ProfileKind.WORK))
    private val withWork = SerialMapping(backupProfiles, listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(14, ProfileKind.WORK)))
    private val withoutWork = SerialMapping(backupProfiles, listOf(BackupProfile(0, ProfileKind.PERSONAL)))

    private fun key(name: String, serial: Long = 0) = AppKey("com.$name", "com.$name.Main", serial)

    private fun app(id: String, name: String = id, page: String = "p1", x: Int = 0, serial: Long = 0, extras: Map<String, String> = emptyMap()) =
        LayoutItem(id, ItemKind.APP, Container.Page(page), Cell(x, 0), target = ItemTarget.app(key(name, serial)), extras = extras)

    private fun member(id: String, folder: String, rank: Int, serial: Long = 0) =
        LayoutItem(id, ItemKind.APP, Container.Folder(folder), rank = rank, target = ItemTarget.app(key(id, serial)))

    private fun folder(id: String, page: String = "p1", x: Int = 3) =
        LayoutItem(id, ItemKind.FOLDER, Container.Page(page), Cell(x, 0), label = "Games")

    private fun widget(id: String, provider: String = "com.$id/com.$id.Widget", serial: Long = 0) = LayoutItem(
        id,
        ItemKind.WIDGET,
        Container.Page("p1"),
        Cell(0, 2),
        Span(4, 2),
        target = ItemTarget.widget(42, provider, serial, Span(2, 1)),
        widgetPadding = false,
        extras = mapOf("stack.id" to "s1"),
    )

    private fun shortcut(id: String, name: String, serial: Long = 0) =
        LayoutItem(id, ItemKind.SHORTCUT, Container.Page("p1"), Cell(2, 1), target = ItemTarget.shortcut("com.$name", "compose", serial))

    private fun layout(vararg items: LayoutItem, pages: List<String> = listOf("p1")) =
        Layout(pages.mapIndexed { i, id -> Page(id, i) }, items.toList())

    private fun installed(vararg keys: AppKey, providers: Set<ProviderKey> = emptySet(), unchecked: Set<Long> = emptySet()) =
        InstalledHere(keys.toList(), providers, unchecked)

    @Test fun installedApps_areKeptInThisPhonesProfile() {
        val plan = planRestore(
            layout(app("mail"), app("work", serial = 10, x = 1)),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("mail"), key("work", 14)),
        )
        assertEquals(listOf(key("mail"), key("work", 14)), plan.layout.items.map { it.target.appKey })
        assertTrue(plan.leftOut.isEmpty())
    }

    @Test fun appsNotInstalledHere_areLeftOutAndListed() {
        val plan = planRestore(layout(app("mail"), app("maps", x = 1)), emptyList(), emptyMap(), withWork, installed(key("mail")))
        assertEquals(listOf("mail"), plan.layout.items.map { it.id })
        assertEquals(listOf(LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, "com.maps")), plan.leftOut)
    }

    @Test fun anAppWhoseActivityWasRenamed_pointsAtItsListedActivity() {
        val renamed = AppKey("com.mail", "com.mail.ui.Launcher", 0)
        val plan = planRestore(layout(app("mail")), emptyList(), emptyMap(), withWork, installed(renamed))
        assertEquals(renamed, plan.layout.items.single().target.appKey)
    }

    @Test fun workItemsWithoutAWorkProfileHere_areLeftOut() {
        val plan = planRestore(
            layout(app("mail"), app("work", serial = 10, x = 1), widget("clock", serial = 10)),
            emptyList(),
            emptyMap(),
            withoutWork,
            installed(key("mail"), key("work", 10), providers = setOf(ProviderKey("com.clock/com.clock.Widget", 10))),
        )
        assertEquals(listOf("mail"), plan.layout.items.map { it.id })
        assertEquals(
            listOf(LeftOut(LeftOutReason.NO_PROFILE, ItemKind.APP, "com.work"), LeftOut(LeftOutReason.NO_PROFILE, ItemKind.WIDGET, "com.clock/com.clock.Widget")),
            plan.leftOut,
        )
    }

    @Test fun anItemInAProfileTheBackupDidNotRecord_isLeftOut() {
        val plan = planRestore(layout(app("secret", serial = 77)), emptyList(), emptyMap(), withWork, installed(key("secret", 77)))
        assertTrue(plan.layout.items.isEmpty())
        assertEquals(LeftOutReason.NO_PROFILE, plan.leftOut.single().reason)
    }

    @Test fun foldersFollowTheFolderRules() {
        val plan = planRestore(
            layout(folder("f"), member("a", "f", 0), member("b", "f", 1), folder("g", x = 2), member("c", "g", 0), member("d", "g", 1)),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("a")),
        )
        // f keeps one app, so it turns into that app at its place; g lost both, so it goes.
        val a = plan.layout.items.single()
        assertEquals("a", a.id)
        assertEquals(Container.Page("p1"), a.container)
        assertEquals(Cell(3, 0), a.cell)
    }

    @Test fun pagesTheRestoreEmptied_go_butPagesEmptyInTheBackupStay() {
        val plan = planRestore(
            layout(app("mail", page = "p1"), app("maps", page = "p2"), pages = listOf("p1", "p2", "p3")),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("mail")),
        )
        assertEquals(listOf(Page("p1", 0), Page("p3", 1)), plan.layout.pages)
    }

    @Test fun widgets_comeBackAsPlaceholdersWhenTheirProviderIsInstalled() {
        val plan = planRestore(
            layout(widget("clock", serial = 10), widget("news")),
            emptyList(),
            emptyMap(),
            withWork,
            installed(providers = setOf(ProviderKey("com.clock/com.clock.Widget", 14))),
        )
        val clock = plan.layout.items.single()
        assertNull(clock.target.widgetId)
        assertEquals(14L, clock.target.userSerial)
        assertEquals(14L, pendingWidgetSerial(clock.extras))
        // Its spot, span, minimum, Padding and other extras stay.
        assertEquals(Cell(0, 2), clock.cell)
        assertEquals(Span(4, 2), clock.span)
        assertEquals(Span(2, 1), clock.target.minSpan)
        assertFalse(clock.widgetPadding)
        assertEquals("s1", clock.extras["stack.id"])
        assertEquals(listOf(LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.news/com.news.Widget")), plan.leftOut)
    }

    private fun stack(id: String) = LayoutItem(id, ItemKind.STACK, Container.Page("p1"), Cell(0, 2), Span(4, 2))

    private fun stacked(id: String, stack: String, rank: Int) =
        widget(id).copy(container = Container.Stack(stack), cell = Cell.ORIGIN, rank = rank, extras = emptyMap())

    @Test fun widgetStacks_keepTheirPlaceholders_andFollowTheStackRules() {
        val clock = ProviderKey("com.clock/com.clock.Widget", 0)
        val news = ProviderKey("com.news/com.news.Widget", 0)
        val shown = mapOf(STACK_SHOWN to "news")
        val plan = planRestore(
            layout(stack("s").copy(extras = shown), stacked("clock", "s", 0), stacked("news", "s", 1), stacked("gone", "s", 2)),
            emptyList(),
            emptyMap(),
            withWork,
            installed(providers = setOf(clock, news)),
        )
        val restored = plan.layout.items.associateBy { it.id }
        assertEquals(setOf("s", "clock", "news"), restored.keys)
        assertEquals(shown, restored.getValue("s").extras)
        for (id in listOf("clock", "news")) {
            assertEquals(Container.Stack("s"), restored.getValue(id).container)
            assertNull(restored.getValue(id).target.widgetId)
            assertEquals(0L, pendingWidgetSerial(restored.getValue(id).extras))
        }
        assertEquals(listOf(0, 1), listOf(restored.getValue("clock").rank, restored.getValue("news").rank))
        assertEquals(listOf(LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.gone/com.gone.Widget")), plan.leftOut)
    }

    @Test fun aWidgetStackLeftWithOneWidget_becomesThatWidget() {
        val plan = planRestore(
            layout(stack("s"), stacked("clock", "s", 0), stacked("gone", "s", 1)),
            emptyList(),
            emptyMap(),
            withWork,
            installed(providers = setOf(ProviderKey("com.clock/com.clock.Widget", 0))),
        )
        val clock = plan.layout.items.single()
        assertEquals("clock", clock.id)
        assertEquals(Container.Page("p1"), clock.container)
        assertEquals(Cell(0, 2), clock.cell)
        assertEquals(Span(4, 2), clock.span)
    }

    @Test fun shortcuts_stayWhileTheirAppIsInstalled() {
        val plan = planRestore(
            layout(shortcut("s1", "mail"), shortcut("s2", "maps")),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("mail")),
        )
        assertEquals(listOf("s1"), plan.layout.items.map { it.id })
        assertEquals(listOf(LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.SHORTCUT, "com.maps")), plan.leftOut)
    }

    @Test fun aProfileThatCannotBeCheckedNow_keepsItsItems() {
        val plan = planRestore(
            layout(app("work", serial = 10), widget("clock", serial = 10)),
            emptyList(),
            emptyMap(),
            withWork,
            installed(unchecked = setOf(14)),
        )
        assertEquals(listOf(key("work", 14), null), plan.layout.items.map { it.target.appKey })
        assertEquals(14L, pendingWidgetSerial(plan.layout.items[1].extras))
        assertTrue(plan.leftOut.isEmpty())
    }

    @Test fun extrasNamingApps_moveWithTheirItems() {
        val plan = planRestore(
            layout(app("mail", extras = mapOf("gesture.swipe" to "com.work/com.work.Main#10", "icon.pack" to "com.pack"))),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("mail")),
        )
        assertEquals(mapOf("gesture.swipe" to "com.work/com.work.Main#14", "icon.pack" to "com.pack"), plan.layout.items.single().extras)
    }

    @Test fun panelCards_widgetsBecomePlaceholdersInTheirProfile() {
        val cards = listOf(
            PanelCard("media", PanelCardKind.MEDIA, position = 0),
            PanelCard("gone", PanelCardKind.WIDGET, 7, "com.gone/com.gone.W", position = 1),
            PanelCard("work", PanelCardKind.WIDGET, 8, "com.cal/com.cal.W", heightDp = 300, position = 2, padding = false),
            PanelCard("mine", PanelCardKind.WIDGET, 9, "com.cal/com.cal.W", position = 3),
            PanelCard("calendar", PanelCardKind.CALENDAR, position = 4),
        )
        val plan = planRestore(
            layout(),
            cards,
            mapOf("work" to 10L),
            withWork,
            installed(providers = setOf(ProviderKey("com.cal/com.cal.W", 14), ProviderKey("com.cal/com.cal.W", 0))),
        )
        assertEquals(listOf("media", "work", "mine", "calendar"), plan.cards.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), plan.cards.map { it.position })
        val work = plan.cards[1]
        assertNull(work.widgetId)
        assertEquals(14L, pendingWidgetSerial(work.extras))
        assertEquals(300, work.heightDp)
        assertFalse(work.padding)
        // A card whose profile wasn't recorded is the personal profile's.
        assertEquals(0L, pendingWidgetSerial(plan.cards[2].extras))
        assertEquals(listOf(LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.gone/com.gone.W")), plan.leftOut)
    }

    @Test fun panelCards_ofAProfileThisPhoneLacks_areLeftOut() {
        val plan = planRestore(
            layout(),
            listOf(PanelCard("work", PanelCardKind.WIDGET, 8, "com.cal/com.cal.W")),
            mapOf("work" to 10L),
            withoutWork,
            installed(providers = setOf(ProviderKey("com.cal/com.cal.W", 0))),
        )
        assertTrue(plan.cards.isEmpty())
        assertEquals(listOf(LeftOut(LeftOutReason.NO_PROFILE, ItemKind.WIDGET, "com.cal/com.cal.W")), plan.leftOut)
    }

    @Test fun counts() {
        val plan = planRestore(
            layout(app("mail"), shortcut("s", "mail"), folder("f"), member("a", "f", 0), member("b", "f", 1), widget("clock"), pages = listOf("p1", "p2")),
            listOf(PanelCard("w", PanelCardKind.WIDGET, 1, "com.cal/com.cal.W"), PanelCard("m", PanelCardKind.MEDIA, position = 1)),
            emptyMap(),
            withWork,
            installed(
                key("mail"),
                key("a"),
                key("b"),
                providers = setOf(ProviderKey("com.clock/com.clock.Widget", 0), ProviderKey("com.cal/com.cal.W", 0)),
            ),
        )
        assertEquals(2, plan.pages)
        assertEquals(3, plan.apps)
        assertEquals(2, plan.widgets)
    }

    @Test fun isWellFormed_acceptsWhatTheAppKeeps() {
        val l = layout(app("mail"), folder("f"), member("a", "f", 0), member("b", "f", 1), widget("clock"))
        assertTrue(isWellFormed(l, listOf(PanelCard("m", PanelCardKind.MEDIA))))
    }

    @Test fun isWellFormed_refusesWhatDoesNotHoldTogether() {
        val ok = layout(app("mail"), folder("f"), member("a", "f", 0))
        assertTrue(isWellFormed(ok, emptyList()))
        assertFalse("no pages", isWellFormed(ok.copy(pages = emptyList()), emptyList()))
        assertFalse("page twice", isWellFormed(ok.copy(pages = listOf(Page("p1", 0), Page("p1", 1))), emptyList()))
        assertFalse("item twice", isWellFormed(ok.copy(items = ok.items + app("mail", x = 2)), emptyList()))
        assertFalse("missing page", isWellFormed(ok.copy(items = ok.items + app("x", page = "p9")), emptyList()))
        assertFalse("missing folder", isWellFormed(ok.copy(items = ok.items + member("b", "nope", 1)), emptyList()))
        assertFalse("member of an app", isWellFormed(ok.copy(items = ok.items + member("b", "mail", 0)), emptyList()))
        val nested = folder("g").copy(container = Container.Folder("f"))
        assertFalse("nested folder", isWellFormed(ok.copy(items = ok.items + nested + member("c", "g", 0)), emptyList()))
        val stacked = ok.copy(items = ok.items + stack("s") + stacked("w1", "s", 0) + stacked("w2", "s", 1))
        assertTrue("a widget stack", isWellFormed(stacked, emptyList()))
        assertFalse("missing stack", isWellFormed(ok.copy(items = ok.items + stacked("w1", "nope", 0)), emptyList()))
        assertFalse("an app in a stack", isWellFormed(stacked.copy(items = stacked.items + app("x").copy(container = Container.Stack("s"))), emptyList()))
        assertFalse("member of a folder", isWellFormed(ok.copy(items = ok.items + stacked("w1", "f", 0)), emptyList()))
        assertFalse("card twice", isWellFormed(ok, listOf(PanelCard("m", PanelCardKind.MEDIA), PanelCard("m", PanelCardKind.CALENDAR))))
    }

    private fun bare(id: String, kind: ItemKind, target: ItemTarget, x: Int = 0) =
        LayoutItem(id, kind, Container.Page("p1"), Cell(x, 0), target = target)

    @Test fun itemsWithoutATarget_areLeftOutWithAnEmptyName() {
        // No profile on the item: nothing maps it, so it is "not installed" or "unavailable", never "no profile".
        val plan = planRestore(
            layout(
                bare("a", ItemKind.APP, ItemTarget.NONE),
                bare("s", ItemKind.SHORTCUT, ItemTarget.NONE, x = 1),
                bare("w", ItemKind.WIDGET, ItemTarget.NONE, x = 2),
            ),
            emptyList(),
            emptyMap(),
            withWork,
            installed(),
        )
        assertTrue(plan.layout.items.isEmpty())
        assertEquals(
            listOf(
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, ""),
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.SHORTCUT, ""),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, ""),
            ),
            plan.leftOut,
        )
    }

    @Test fun itemsMissingPartOfTheirTarget_areLeftOutEvenWhenTheirAppIsInstalled() {
        val noActivity = ItemTarget(packageName = "com.mail", userSerial = 0)
        val noPackage = ItemTarget(className = "com.mail.Main", userSerial = 0)
        val noShortcutId = ItemTarget(packageName = "com.mail", userSerial = 0)
        val noShortcutPackage = ItemTarget(shortcutId = "compose", userSerial = 0)
        val noProvider = ItemTarget(widgetId = 3, userSerial = 0)
        val plan = planRestore(
            layout(
                bare("a1", ItemKind.APP, noActivity),
                bare("a2", ItemKind.APP, noPackage, x = 1),
                bare("s1", ItemKind.SHORTCUT, noShortcutId, x = 2),
                bare("s2", ItemKind.SHORTCUT, noShortcutPackage, x = 3),
                bare("w", ItemKind.WIDGET, noProvider, x = 4),
            ),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("mail")),
        )
        assertTrue(plan.layout.items.isEmpty())
        assertEquals(
            listOf(
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, "com.mail"),
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, ""),
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.SHORTCUT, "com.mail"),
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.SHORTCUT, ""),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, ""),
            ),
            plan.leftOut,
        )
    }

    @Test fun anAppWhoseActivityIsListed_keepsItEvenWhenAnEarlierOneIsListedToo() {
        val plan = planRestore(
            layout(app("mail")),
            emptyList(),
            emptyMap(),
            withWork,
            installed(AppKey("com.mail", "com.mail.A", 0), key("mail")),
        )
        assertEquals(key("mail"), plan.layout.items.single().target.appKey)
    }

    @Test fun anAppWhoseActivityWasRenamed_pointsAtTheFirstOfSeveralListedActivities() {
        val plan = planRestore(
            layout(app("mail")),
            emptyList(),
            emptyMap(),
            withWork,
            installed(AppKey("com.mail", "com.mail.Z", 0), AppKey("com.mail", "com.mail.B", 0), AppKey("com.mail", "com.mail.M", 0)),
        )
        assertEquals("com.mail.B", plan.layout.items.single().target.className)
    }

    @Test fun anAppInstalledOnlyInAnotherProfile_isLeftOut() {
        // The work copy of the app is what the item named, so the personal copy must not stand in for it.
        val plan = planRestore(layout(app("mail", serial = 10)), emptyList(), emptyMap(), withWork, installed(key("mail", 0)))
        assertTrue(plan.layout.items.isEmpty())
        assertEquals(listOf(LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, "com.mail")), plan.leftOut)
    }

    @Test fun shortcuts_followTheirAppsProfile() {
        val plan = planRestore(
            layout(shortcut("s1", "mail", serial = 10), shortcut("s2", "maps", serial = 10)),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("mail", 14), key("maps", 0)),
        )
        assertEquals(listOf("s1"), plan.layout.items.map { it.id })
        assertEquals(14L, plan.layout.items.single().target.userSerial)
        assertEquals(listOf(LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.SHORTCUT, "com.maps")), plan.leftOut)
    }

    @Test fun inAProfileThatCannotBeCheckedNow_shortcutsAreKept_butItemsWithoutATargetAreNot() {
        val plan = planRestore(
            layout(
                shortcut("s", "mail", serial = 10),
                bare("noActivity", ItemKind.APP, ItemTarget(packageName = "com.mail", userSerial = 10), x = 1),
                bare("noProvider", ItemKind.WIDGET, ItemTarget(widgetId = 3, userSerial = 10), x = 2),
            ),
            emptyList(),
            emptyMap(),
            withWork,
            installed(unchecked = setOf(14)),
        )
        assertEquals(listOf("s"), plan.layout.items.map { it.id })
        assertEquals(14L, plan.layout.items.single().target.userSerial)
        assertEquals(
            listOf(LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, "com.mail"), LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "")),
            plan.leftOut,
        )
    }

    @Test fun aWidgetsProvider_mustBeInstalledInTheProfileItMapsTo() {
        val plan = planRestore(
            layout(widget("clock", serial = 10)),
            emptyList(),
            emptyMap(),
            withWork,
            installed(providers = setOf(ProviderKey("com.clock/com.clock.Widget", 0))),
        )
        assertTrue(plan.layout.items.isEmpty())
        assertEquals(listOf(LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.clock/com.clock.Widget")), plan.leftOut)
    }

    @Test fun foldersAndStacks_keepTheirPlaceAndMoveTheirExtras() {
        val named = mapOf("gesture.app" to "com.work/com.work.Main#10", "note" to "keep")
        val plan = planRestore(
            layout(
                folder("f").copy(extras = named),
                member("a", "f", 0),
                member("b", "f", 1),
                stack("s").copy(extras = named),
                stacked("c", "s", 0),
                stacked("d", "s", 1),
            ),
            emptyList(),
            emptyMap(),
            withWork,
            installed(key("a"), key("b"), providers = setOf(ProviderKey("com.c/com.c.Widget", 0), ProviderKey("com.d/com.d.Widget", 0))),
        )
        val restored = plan.layout.items.associateBy { it.id }
        assertEquals(mapOf("gesture.app" to "com.work/com.work.Main#14", "note" to "keep"), restored.getValue("f").extras)
        assertEquals(mapOf("gesture.app" to "com.work/com.work.Main#14", "note" to "keep"), restored.getValue("s").extras)
        assertTrue(plan.leftOut.isEmpty())
    }

    @Test fun foldersAndStacks_dropExtrasNamingAnAppThisPhoneCannotHave() {
        val named = mapOf("gesture.app" to "com.work/com.work.Main#10", "note" to "keep")
        val plan = planRestore(
            layout(folder("f").copy(extras = named), member("a", "f", 0), member("b", "f", 1)),
            emptyList(),
            emptyMap(),
            withoutWork,
            installed(key("a"), key("b")),
        )
        assertEquals(mapOf("note" to "keep"), plan.layout.items.first { it.id == "f" }.extras)
    }

    @Test fun dockItems_stayInTheDock() {
        val dock = app("mail").copy(container = Container.Dock)
        val plan = planRestore(layout(dock, app("maps", x = 1).copy(container = Container.Dock)), emptyList(), emptyMap(), withWork, installed(key("mail")))
        assertEquals(listOf(dock), plan.layout.items)
        assertEquals(listOf(LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, "com.maps")), plan.leftOut)
    }

    @Test fun whenEveryItemIsLeftOut_theFirstPageStays() {
        val plan = planRestore(
            layout(app("mail", page = "p1"), app("maps", page = "p2"), pages = listOf("p1", "p2")),
            emptyList(),
            emptyMap(),
            withWork,
            installed(),
        )
        assertEquals(listOf(Page("p1", 0)), plan.layout.pages)
        assertEquals(1, plan.pages)
        assertEquals(0, plan.apps)
    }

    @Test fun anEmptyBackup_restoresItsPagesAndNothingElse() {
        val plan = planRestore(layout(pages = listOf("p1", "p2")), emptyList(), emptyMap(), withWork, installed())
        assertEquals(listOf(Page("p1", 0), Page("p2", 1)), plan.layout.pages)
        assertTrue(plan.cards.isEmpty())
        assertTrue(plan.leftOut.isEmpty())
        assertEquals(2, plan.pages)
        assertEquals(0, plan.apps)
        assertEquals(0, plan.widgets)
    }

    @Test fun panelCards_areOrderedByPosition_andRenumberedWithoutGaps() {
        val plan = planRestore(
            layout(),
            listOf(PanelCard("c", PanelCardKind.CALENDAR, position = 9), PanelCard("m", PanelCardKind.MEDIA, position = 2), PanelCard("p", PanelCardKind.PEOPLE, position = 5)),
            emptyMap(),
            withWork,
            installed(),
        )
        assertEquals(listOf("m", "p", "c"), plan.cards.map { it.id })
        assertEquals(listOf(0, 1, 2), plan.cards.map { it.position })
    }

    @Test fun panelCards_ofOtherKinds_moveTheirExtrasAndNeedNoProvider() {
        val plan = planRestore(
            layout(),
            listOf(
                PanelCard("m", PanelCardKind.MEDIA, position = 0, extras = mapOf("media.app" to "com.work/com.work.Main#10")),
                PanelCard("c", PanelCardKind.CALENDAR, position = 1, extras = mapOf("media.app" to "com.work/com.work.Main#10", "k" to "v")),
            ),
            mapOf("m" to 10L),
            withoutWork,
            installed(),
        )
        assertEquals(listOf("m", "c"), plan.cards.map { it.id })
        assertEquals(listOf(emptyMap(), mapOf("k" to "v")), plan.cards.map { it.extras })
        assertTrue(plan.leftOut.isEmpty())
    }

    @Test fun aWidgetCardKeepsItsOtherExtras_besideThePlaceholderMark() {
        val plan = planRestore(
            layout(),
            listOf(PanelCard("w", PanelCardKind.WIDGET, 5, "com.cal/com.cal.W", extras = mapOf("k" to "v"))),
            emptyMap(),
            withWork,
            installed(providers = setOf(ProviderKey("com.cal/com.cal.W", 0))),
        )
        assertEquals(mapOf("k" to "v", PENDING_WIDGET_KEY to "0"), plan.cards.single().extras)
        assertNull(plan.cards.single().widgetId)
    }

    @Test fun aWidgetCardInAProfileTheBackupDidNotRecord_isLeftOut() {
        val plan = planRestore(
            layout(),
            listOf(PanelCard("w", PanelCardKind.WIDGET, 5, "com.cal/com.cal.W")),
            mapOf("w" to 77L),
            withWork,
            installed(providers = setOf(ProviderKey("com.cal/com.cal.W", 77), ProviderKey("com.cal/com.cal.W", 0))),
        )
        assertTrue(plan.cards.isEmpty())
        assertEquals(listOf(LeftOut(LeftOutReason.NO_PROFILE, ItemKind.WIDGET, "com.cal/com.cal.W")), plan.leftOut)
    }

    @Test fun aWidgetCardWithoutANotedProfile_isLeftOutWhenTheBackupRecordedNoPersonalProfile() {
        val workOnly = SerialMapping(listOf(BackupProfile(10, ProfileKind.WORK)), listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(14, ProfileKind.WORK)))
        val plan = planRestore(
            layout(),
            listOf(PanelCard("w", PanelCardKind.WIDGET, 5, "com.cal/com.cal.W"), PanelCard("x", PanelCardKind.WIDGET, 6, "com.cal/com.cal.W")),
            mapOf("x" to 10L),
            workOnly,
            installed(providers = setOf(ProviderKey("com.cal/com.cal.W", 0), ProviderKey("com.cal/com.cal.W", 14))),
        )
        assertEquals(listOf("x"), plan.cards.map { it.id })
        assertEquals(14L, pendingWidgetSerial(plan.cards.single().extras))
        assertEquals(listOf(LeftOut(LeftOutReason.NO_PROFILE, ItemKind.WIDGET, "com.cal/com.cal.W")), plan.leftOut)
    }

    @Test fun aWidgetCardInAProfileThatCannotBeCheckedNow_isKeptAsAPlaceholder() {
        val plan = planRestore(
            layout(),
            listOf(PanelCard("w", PanelCardKind.WIDGET, 5, "com.cal/com.cal.W")),
            mapOf("w" to 10L),
            withWork,
            installed(unchecked = setOf(14)),
        )
        assertEquals(14L, pendingWidgetSerial(plan.cards.single().extras))
        assertTrue(plan.leftOut.isEmpty())
    }

    @Test fun aWidgetCardWithoutAProvider_isLeftOutWithAnEmptyName() {
        val cards = listOf(PanelCard("w", PanelCardKind.WIDGET, 5, widgetProvider = null))
        // Even in a profile that cannot be checked, there is nothing to add again.
        val unchecked = planRestore(layout(), cards, emptyMap(), withWork, installed(unchecked = setOf(0)))
        val checked = planRestore(layout(), cards, emptyMap(), withWork, installed())
        val noProfile = planRestore(layout(), cards, mapOf("w" to 77L), withWork, installed())
        for (plan in listOf(unchecked, checked)) {
            assertTrue(plan.cards.isEmpty())
            assertEquals(listOf(LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "")), plan.leftOut)
        }
        assertEquals(listOf(LeftOut(LeftOutReason.NO_PROFILE, ItemKind.WIDGET, "")), noProfile.leftOut)
    }

    @Test fun leftOutItems_comeBeforeLeftOutCards() {
        val plan = planRestore(
            layout(app("maps")),
            listOf(PanelCard("w", PanelCardKind.WIDGET, 5, "com.cal/com.cal.W")),
            emptyMap(),
            withWork,
            installed(),
        )
        assertEquals(listOf(ItemKind.APP, ItemKind.WIDGET), plan.leftOut.map { it.kind })
    }

    @Test fun installedHere_listsActivitiesPerProfile_sorted() {
        val here = installed(
            AppKey("com.mail", "com.mail.B", 0),
            AppKey("com.mail", "com.mail.A", 0),
            AppKey("com.mail", "com.mail.W", 14),
        )
        assertEquals(listOf("com.mail.A", "com.mail.B"), here.activitiesOf("com.mail", 0))
        assertEquals(listOf("com.mail.W"), here.activitiesOf("com.mail", 14))
        assertTrue(here.activitiesOf("com.mail", 10).isEmpty())
        assertTrue(here.activitiesOf("com.maps", 0).isEmpty())
        assertTrue(here.has(AppKey("com.mail", "com.mail.A", 0)))
        assertFalse(here.has(AppKey("com.mail", "com.mail.W", 0)))
    }

    @Test fun isWellFormed_refusesAMemberWhoseFolderIsItselfInAFolder_whateverTheOrder() {
        // The member is checked before its folder's own (bad) container is, so each rule has to hold by itself.
        val inner = folder("g").copy(container = Container.Folder("f"))
        val l = layout(folder("f"), member("a", "f", 0), member("c", "g", 0), inner)
        assertFalse(isWellFormed(l, emptyList()))
    }

    @Test fun isWellFormed_acceptsTheDock_andFoldersInIt() {
        val dockedFolder = folder("f").copy(container = Container.Dock)
        val l = layout(app("mail").copy(container = Container.Dock), dockedFolder, member("a", "f", 0), member("b", "f", 1))
        assertTrue(isWellFormed(l, emptyList()))
    }

    @Test fun isWellFormed_refusesWhatCannotLiveWhereItIs() {
        val inFolder = layout(folder("f"), widget("w").copy(container = Container.Folder("f"), extras = emptyMap()))
        assertFalse("a widget in a folder", isWellFormed(inFolder, emptyList()))
        val inDock = layout(stack("s").copy(container = Container.Dock), stacked("w1", "s", 0), stacked("w2", "s", 1))
        assertFalse("a stack in the dock", isWellFormed(inDock, emptyList()))
        val shortcutInFolder = layout(folder("f"), member("a", "f", 0).copy(kind = ItemKind.SHORTCUT, target = ItemTarget.shortcut("com.a", "x", 0)))
        assertTrue("a shortcut in a folder", isWellFormed(shortcutInFolder, emptyList()))
    }
}
