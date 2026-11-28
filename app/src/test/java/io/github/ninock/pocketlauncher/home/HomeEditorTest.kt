package io.github.ninock.pocketlauncher.home

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.ninock.pocketlauncher.apps.ShortcutPinner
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
    }

    private fun shortcut(id: String, shortcutId: String, x: Int) =
        LayoutItem(id, ItemKind.SHORTCUT, Container.Page("p1"), Cell(x, 0), target = ItemTarget.shortcut("pkg.mail", shortcutId, 0))

    private fun editor(start: Layout, pinner: ShortcutPinner): HomeEditor {
        val repository = LayoutRepository(MemoryStore(start), LayoutSnapshots(tmp.newFolder()), scope)
        repository.setGeometry(geometry)
        val settings = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") })
        return HomeEditor(repository, pinner, settings)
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

    @Test fun pinRequests_skipTheSync() = runBlocking {
        val pinner = RecordingPinner()
        val editor = editor(Layout(listOf(Page("p1", 0)), emptyList()), pinner)
        val result = editor.edit(syncPins = false) { layout, _ -> layout.copy(items = layout.items + shortcut("a", "compose", 0)) }
        assertTrue(result is EditResult.Saved)
        assertTrue(pinner.calls.isEmpty())
    }
}
