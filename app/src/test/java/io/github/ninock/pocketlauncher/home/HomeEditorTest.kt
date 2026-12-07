package io.github.ninock.pocketlauncher.home

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.ninock.pocketlauncher.apps.ShortcutPinner
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.layout.STACK_SHOWN
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.flow.first
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutDiff
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.removeItem
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.removePanelCard
import io.github.ninock.pocketlauncher.core.panel.undoPanelRemoval
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.widgets.WidgetIdReleaser
import io.github.ninock.pocketlauncher.core.shortcuts.PinChange
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.data.LayoutSnapshots
import io.github.ninock.pocketlauncher.data.LayoutStore
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class HomeEditorTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val geometry = HomeGeometry(Grid(4, 4), DockSpec(4))

    @After fun tearDown() = scope.cancel()

    /** Records what it is asked to pin; each call takes a while, as the binder round trips do. */
    private class RecordingPinner(private val workMs: Long = 0) : ShortcutPinner {
        val calls: MutableList<List<PinChange>> = Collections.synchronizedList(ArrayList())
        private val running = AtomicInteger()
        val mostAtOnce = AtomicInteger()

        override fun apply(changes: List<PinChange>) {
            mostAtOnce.accumulateAndGet(running.incrementAndGet(), ::maxOf)
            Thread.sleep(workMs)
            calls += changes
            running.decrementAndGet()
        }
    }

    private class MemoryStore(var layout: Layout) : LayoutStore {
        override suspend fun read(): Layout = layout
        override suspend fun write(diff: LayoutDiff) {
            val items = layout.items.filter { it.id !in diff.deleteItemIds }.associateBy { it.id }.toMutableMap()
            diff.upsertItems.forEach { items[it.id] = it }
            val pages = layout.pages.filter { it.id !in diff.deletePageIds }.associateBy { it.id }.toMutableMap()
            diff.upsertPages.forEach { pages[it.id] = it }
            layout = Layout(pages.values.sortedBy { it.position }, items.values.toList())
        }
        override suspend fun replaceAll(layout: Layout) {
            this.layout = layout
        }
        override suspend fun quarantine(): String = error("not used")

        var panel: List<PanelCard> = emptyList()
        var panelReadable = true

        override suspend fun readPanelCards(): List<PanelCard> = if (panelReadable) panel else error("panel unreadable")

        override suspend fun writePanelCards(cards: List<PanelCard>) {
            panel = cards
        }
    }

    private fun shortcut(id: String, shortcutId: String, x: Int) =
        LayoutItem(id, ItemKind.SHORTCUT, Container.Page("p1"), Cell(x, 0), target = ItemTarget.shortcut("pkg.mail", shortcutId, 0))

    /** Records the widget ids it is asked to free. */
    private class RecordingReleaser : WidgetIdReleaser {
        val released: MutableList<Int> = Collections.synchronizedList(ArrayList())

        override fun release(ids: Set<Int>) {
            released += ids
        }
    }

    private fun widget(id: String, widgetId: Int, x: Int) =
        LayoutItem(id, ItemKind.WIDGET, Container.Page("p1"), Cell(x, 0), Span(2, 1), target = ItemTarget.widget(widgetId, "pkg.w/pkg.w.W", 0))

    private fun editor(
        start: Layout,
        pinner: ShortcutPinner,
        widgets: WidgetIdReleaser = WidgetIdReleaser.NONE,
        panel: List<PanelCard> = emptyList(),
        snapshots: LayoutSnapshots = LayoutSnapshots(tmp.newFolder()),
        settings: SettingsStore = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") }),
        panelReadable: Boolean = true,
    ): HomeEditor {
        val store = MemoryStore(start).also {
            it.panel = panel
            it.panelReadable = panelReadable
        }
        val repository = LayoutRepository(store, snapshots, scope)
        repository.setGeometry(geometry)
        return HomeEditor(repository, pinner, settings, widgets = widgets)
    }

    @Test fun pinSyncs_runOneAtATime_andNoneIsLost() = runBlocking {
        val pinner = RecordingPinner(workMs = 60)
        val editor = editor(Layout(listOf(Page("p1", 0)), emptyList()), pinner)
        val edits = listOf(shortcut("a", "compose", 0), shortcut("b", "inbox", 1)).map { item ->
            async(Dispatchers.Default) { editor.edit { layout, _ -> layout.copy(items = layout.items + item) } }
        }
        assertTrue(edits.awaitAll().all { it is EditResult.Saved })
        assertEquals("one read-modify-write of the pinned list at a time", 1, pinner.mostAtOnce.get())
        val pinned = pinner.calls.flatten().flatMap { it.added }.toSet()
        assertEquals(setOf("compose", "inbox"), pinned)
    }

    @Test fun reset_unpinsTheShortcutsThatLeftHome() = runBlocking {
        val pinner = RecordingPinner()
        val start = Layout(listOf(Page("p1", 0)), listOf(shortcut("a", "compose", 0), shortcut("b", "inbox", 1)))
        val editor = editor(start, pinner)
        val fresh = Layout(listOf(Page("fresh", 0)), listOf(shortcut("c", "inbox", 0).copy(container = Container.Page("fresh"))))
        assertTrue(editor.reset(fresh))
        // "inbox" is still on home after the reset; only "compose" left.
        assertEquals(listOf(PinChange("pkg.mail", 0, emptySet(), setOf("compose"))), pinner.calls.single())
    }

    @Test fun removingAWidget_freesItsId() = runBlocking {
        val widgets = RecordingReleaser()
        val editor = editor(Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0), widget("v", 42, 2))), RecordingPinner(), widgets)
        assertTrue(editor.edit { layout, _ -> removeItem(layout, "w") } is EditResult.Saved)
        assertEquals(listOf(41), widgets.released)
    }

    @Test fun anUndoableRemoval_keepsTheIdUntilReleased_andUndoKeepsItForGood() = runBlocking {
        val widgets = RecordingReleaser()
        val start = Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0)))
        val editor = editor(start, RecordingPinner(), widgets)
        val removed = editor.edit(undoable = true) { layout, _ -> removeItem(layout, "w") } as EditResult.Saved
        assertTrue("held while Undo is offered", widgets.released.isEmpty())
        assertEquals("the sweep sees it held", setOf(41), editor.widgetsHeldForUndo)
        // Undo put it back: releasing afterwards frees nothing.
        val undone = editor.edit { _, _ -> removed.before }
        assertTrue(undone is EditResult.Saved)
        editor.releaseWidgets(removed.before, removed.layout)
        assertTrue(widgets.released.isEmpty())
        assertTrue("decided: no longer held", editor.widgetsHeldForUndo.isEmpty())
        // Removed again, and the offer lapses: now it goes.
        val again = editor.edit(undoable = true) { layout, _ -> removeItem(layout, "w") } as EditResult.Saved
        editor.releaseWidgets(again.before, again.layout)
        assertEquals(listOf(41), widgets.released)
    }

    @Test fun aWidgetStillOnAPanelCard_isNotFreed() = runBlocking {
        val widgets = RecordingReleaser()
        val card = PanelCard("c", PanelCardKind.WIDGET, widgetId = 41, widgetProvider = "pkg.w/pkg.w.W")
        val editor = editor(Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0))), RecordingPinner(), widgets, panel = listOf(card))
        assertTrue(editor.edit { layout, _ -> removeItem(layout, "w") } is EditResult.Saved)
        assertTrue(widgets.released.isEmpty())
    }

    @Test fun aPanelWidgetCardRemovedWithUndo_holdsItsId_untilTheOfferLapses() = runBlocking {
        val widgets = RecordingReleaser()
        val media = PanelCard("m", PanelCardKind.MEDIA, position = 0)
        val card = PanelCard("c", PanelCardKind.WIDGET, widgetId = 51, widgetProvider = "pkg.w/pkg.w.W", position = 1)
        val editor = editor(Layout(listOf(Page("p1", 0)), emptyList()), RecordingPinner(), widgets, panel = listOf(media, card))
        val removed = editor.editPanel(undoable = true) { removePanelCard(it, "c") } as PanelEditResult.Saved
        assertTrue("held while Undo is offered", widgets.released.isEmpty())
        assertEquals("the sweep sees it held", setOf(51), editor.widgetsHeldForUndo)
        // Undo puts the very card back: the offer then frees nothing.
        val undone = editor.editPanel { current -> undoPanelRemoval(removed.before, removed.cards, current) }
        assertTrue(undone is PanelEditResult.Saved)
        editor.releasePanelWidgets(removed.before, removed.cards)
        assertTrue(widgets.released.isEmpty())
        assertTrue("decided: no longer held", editor.widgetsHeldForUndo.isEmpty())
        // Removed again, and the offer lapses: now its id goes.
        val again = editor.editPanel(undoable = true) { removePanelCard(it, "c") } as PanelEditResult.Saved
        editor.releasePanelWidgets(again.before, again.cards)
        assertEquals(listOf(51), widgets.released)
    }

    @Test fun aPanelCardRemovedWithoutUndo_freesItsIdAtOnce_unlessHomeStillShowsIt() = runBlocking {
        val widgets = RecordingReleaser()
        val card = PanelCard("c", PanelCardKind.WIDGET, widgetId = 52, widgetProvider = "pkg.w/pkg.w.W")
        val shared = PanelCard("d", PanelCardKind.WIDGET, widgetId = 41, widgetProvider = "pkg.w/pkg.w.W", position = 1)
        val editor = editor(Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0))), RecordingPinner(), widgets, panel = listOf(card, shared))
        assertTrue(editor.editPanel { removePanelCard(it, "c") } is PanelEditResult.Saved)
        assertEquals(listOf(52), widgets.released)
        assertTrue(editor.editPanel { removePanelCard(it, "d") } is PanelEditResult.Saved)
        assertEquals("a home widget with the same id is kept", listOf(52), widgets.released)
    }

    @Test fun reset_freesTheWidgetsThatWent() = runBlocking {
        val widgets = RecordingReleaser()
        val editor = editor(Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0), widget("v", 42, 2))), RecordingPinner(), widgets)
        val fresh = Layout(listOf(Page("p1", 0)), listOf(widget("v", 42, 0)))
        assertTrue(editor.reset(fresh))
        assertEquals(listOf(41), widgets.released)
    }

    @Test fun replaceHome_freesTheWidgetsThatLeftHomeAndThePanel_andSyncsPins() = runBlocking {
        val widgets = RecordingReleaser()
        val pinner = RecordingPinner()
        val card = PanelCard("c", PanelCardKind.WIDGET, widgetId = 51, widgetProvider = "pkg.w/pkg.w.W")
        val start = Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0), shortcut("a", "compose", 2)))
        val editor = editor(start, pinner, widgets, panel = listOf(card))
        val restored = Layout(listOf(Page("p1", 0)), listOf(shortcut("b", "inbox", 0)))
        assertTrue(editor.replaceHome(restored, listOf(PanelCard("m", PanelCardKind.MEDIA))))
        assertEquals(setOf(41, 51), widgets.released.toSet())
        assertEquals(listOf(PinChange("pkg.mail", 0, setOf("inbox"), setOf("compose"))), pinner.calls.single())
    }

    @Test fun pinRequests_skipTheSync() = runBlocking {
        val pinner = RecordingPinner()
        val editor = editor(Layout(listOf(Page("p1", 0)), emptyList()), pinner)
        val result = editor.edit(syncPins = false) { layout, _ -> layout.copy(items = layout.items + shortcut("a", "compose", 0)) }
        assertTrue(result is EditResult.Saved)
        assertTrue(pinner.calls.isEmpty())
    }

    @Test fun anEditThatDeclines_syncsNoPins_andFreesNoWidgets() = runBlocking {
        val widgets = RecordingReleaser()
        val pinner = RecordingPinner()
        val start = Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0), shortcut("a", "compose", 2)))
        val editor = editor(start, pinner, widgets)
        assertTrue(editor.edit { _, _ -> null } is EditResult.NotPossible)
        assertTrue("an edit that changes nothing", editor.edit { layout, _ -> layout } is EditResult.Unchanged)
        assertTrue(pinner.calls.isEmpty())
        assertTrue(widgets.released.isEmpty())
        assertTrue(editor.widgetsHeldForUndo.isEmpty())
    }

    @Test fun aPanelEditThatDeclines_holdsAndFreesNothing() = runBlocking {
        val widgets = RecordingReleaser()
        val card = PanelCard("c", PanelCardKind.WIDGET, widgetId = 51, widgetProvider = "pkg.w/pkg.w.W")
        val editor = editor(Layout(listOf(Page("p1", 0)), emptyList()), RecordingPinner(), widgets, panel = listOf(card))
        assertTrue(editor.editPanel(undoable = true) { null } is PanelEditResult.NotPossible)
        assertTrue(editor.editPanel { it } is PanelEditResult.Unchanged)
        assertTrue(editor.widgetsHeldForUndo.isEmpty())
        assertTrue(widgets.released.isEmpty())
    }

    @Test fun whenThePanelsCardsCantBeRead_nothingIsFreed_becauseTheyMightShowTheWidget() = runBlocking {
        val widgets = RecordingReleaser()
        val editor = editor(Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0))), RecordingPinner(), widgets, panelReadable = false)
        assertTrue(editor.edit { layout, _ -> removeItem(layout, "w") } is EditResult.Saved)
        assertTrue("the next start's orphan sweep frees it", widgets.released.isEmpty())
        assertTrue(editor.widgetsHeldForUndo.isEmpty())
    }

    @Test fun aRefusedReset_changesNoPinsAndFreesNoWidgets() = runBlocking {
        val widgets = RecordingReleaser()
        val pinner = RecordingPinner()
        val start = Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0), shortcut("a", "compose", 2)))
        val editor = editor(start, pinner, widgets, snapshots = LayoutSnapshots(tmp.newFile("not-a-dir")))
        assertFalse("the mandatory snapshot can't be written", editor.reset(Layout(listOf(Page("fresh", 0)), emptyList())))
        assertTrue(pinner.calls.isEmpty())
        assertTrue(widgets.released.isEmpty())
    }

    @Test fun aRefusedReplaceHome_changesNoPinsAndFreesNoWidgets() = runBlocking {
        val widgets = RecordingReleaser()
        val pinner = RecordingPinner()
        val card = PanelCard("c", PanelCardKind.WIDGET, widgetId = 51, widgetProvider = "pkg.w/pkg.w.W")
        val start = Layout(listOf(Page("p1", 0)), listOf(widget("w", 41, 0), shortcut("a", "compose", 2)))
        val editor = editor(start, pinner, widgets, panel = listOf(card), snapshots = LayoutSnapshots(tmp.newFile("not-a-dir")))
        assertFalse(editor.replaceHome(Layout(listOf(Page("p1", 0)), emptyList()), emptyList()))
        assertTrue(pinner.calls.isEmpty())
        assertTrue(widgets.released.isEmpty())
    }

    @Test fun showingAStacksWidget_isASystemEdit_thatMovesNothing() = runBlocking {
        val inside = Container.Stack("s")
        val start = Layout(
            listOf(Page("p1", 0)),
            listOf(
                LayoutItem("s", ItemKind.STACK, Container.Page("p1"), Cell(0, 0), Span(2, 1)),
                widget("a", 41, 0).copy(container = inside, rank = 0),
                widget("b", 42, 0).copy(container = inside, rank = 1),
            ),
        )
        val editor = editor(start, RecordingPinner())
        val saved = editor.showInStack("s", "b") as EditResult.Saved
        assertEquals("b", saved.layout.item("s")!!.extras[STACK_SHOWN])
        assertEquals(start.items.filter { it.id != "s" }, saved.layout.items.filter { it.id != "s" })
        assertTrue("showing what is already shown", editor.showInStack("s", "b") is EditResult.Unchanged)
        assertTrue("a member the stack doesn't hold", editor.showInStack("s", "ghost") is EditResult.Unchanged)
    }

    @Test fun hidingAnApp_andShowingItAgain_goesThroughTheSettings() = runBlocking {
        val settings = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("hide.preferences_pb") })
        val editor = editor(Layout(emptyList(), emptyList()), RecordingPinner(), settings = settings)
        val key = AppKey("pkg.mail", "pkg.mail.Main", 10)
        assertTrue(editor.setHidden(key, true))
        assertEquals(setOf(key.flatten()), settings.flow(Prefs.HiddenApps).first())
        assertTrue(editor.setHidden(key, false))
        assertTrue(settings.flow(Prefs.HiddenApps).first().isEmpty())
    }

    @Test fun anAppsLabel_isSetTrimmed_andRemovedWhenBlankOrItsOwn() = runBlocking {
        val settings = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("label.preferences_pb") })
        val editor = editor(Layout(emptyList(), emptyList()), RecordingPinner(), settings = settings)
        val key = AppKey("pkg.mail", "pkg.mail.Main", 0)
        assertTrue(editor.setAppLabel(key, "  Post  ", original = "Mail"))
        assertEquals(mapOf(key.flatten() to "Post"), settings.flow(Prefs.AppLabels).first())
        assertTrue(editor.setAppLabel(key, "Mail", original = "Mail"))
        assertTrue("its own label is no override", settings.flow(Prefs.AppLabels).first().isEmpty())
        assertTrue(editor.setAppLabel(key, "Post", original = null))
        assertTrue(editor.setAppLabel(key, "   ", original = "Mail"))
        assertTrue("a blank label removes it", settings.flow(Prefs.AppLabels).first().isEmpty())
    }

    @Test fun anAppsCustomIcon_isSet_andResetWithNull() = runBlocking {
        val settings = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("icon.preferences_pb") })
        val editor = editor(Layout(emptyList(), emptyList()), RecordingPinner(), settings = settings)
        val key = AppKey("pkg.mail", "pkg.mail.Main", 0)
        assertTrue(editor.setAppIcon(key, IconRef("com.pack", "ic_mail")))
        assertEquals(mapOf(key.flatten() to "com.pack/ic_mail"), settings.flow(Prefs.AppIcons).first())
        assertTrue(editor.setAppIcon(key, null))
        assertTrue(settings.flow(Prefs.AppIcons).first().isEmpty())
    }
}
