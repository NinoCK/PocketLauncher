package io.github.ninock.pocketlauncher.data

import io.github.ninock.pocketlauncher.core.apps.AppKey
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
import io.github.ninock.pocketlauncher.core.layout.diff
import io.github.ninock.pocketlauncher.core.layout.removeItem
import io.github.ninock.pocketlauncher.core.layout.removePackage
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.addPanelCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LayoutRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun app(id: String, x: Int, y: Int = 0, page: String = "p1") = LayoutItem(
        id,
        ItemKind.APP,
        Container.Page(page),
        Cell(x, y),
        target = ItemTarget.app(AppKey("pkg.$id", "pkg.$id.Main", 0)),
    )

    private val stored = Layout(listOf(Page("p1", 0)), listOf(app("a", 0), app("b", 4, 4)))
    private val five = HomeGeometry(Grid(5, 5), DockSpec(5))
    private val four = HomeGeometry(Grid(4, 4), DockSpec(4))

    private fun TestScope.repo(
        store: FakeStore,
        snapshots: LayoutSnapshots = LayoutSnapshots(tmp.newFolder()),
        retryDelaysMs: List<Long> = listOf(5_000L, 30_000L),
    ): LayoutRepository {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return LayoutRepository(
            store,
            snapshots,
            backgroundScope,
            dispatcher,
            dispatcher,
            clock = { testScheduler.currentTime },
            snapshotIntervalMs = 60_000,
            retryDelaysMs = retryDelaysMs,
        )
    }

    // The left panel's cards, through the same single writer.

    private val widgetCard = PanelCard("c", PanelCardKind.WIDGET, widgetId = 9, widgetProvider = "pkg/pkg.W")

    @Test fun panelCards_readOnce_andEditsAreWritten() = runTest {
        val store = FakeStore(stored).apply { panel = listOf(PanelCard("m", PanelCardKind.MEDIA)) }
        val r = repo(store)
        assertEquals(listOf("m"), r.panelCards()!!.map { it.id })
        val saved = r.editPanel { addPanelCard(it, widgetCard, at = 0) } as PanelEditResult.Saved
        assertEquals(listOf("c" to 0, "m" to 1), saved.cards.map { it.id to it.position })
        assertEquals(saved.cards, store.panel)
        assertEquals(saved.cards, r.panel.value)
        assertTrue(r.editPanel { it } is PanelEditResult.Unchanged)
        assertTrue(r.editPanel { null } is PanelEditResult.NotPossible)
    }

    @Test fun aPanelEditAlone_isSnapshotted() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime })
        val r = repo(FakeStore(stored), snapshots)
        r.awaitLoaded()
        assertTrue(r.editPanel { addPanelCard(it, widgetCard) } is PanelEditResult.Saved)
        runCurrent()
        assertEquals(listOf(widgetCard), snapshots.newestSnapshot()!!.panelCards)
        assertEquals(setOf(9), r.snapshotWidgetIds())
    }

    @Test fun panelCards_areUnreadable_whileReadOnly_andEditsRefused() = runTest {
        val store = FakeStore(stored).apply { passingFailures = 2 }
        val r = repo(store, retryDelaysMs = listOf(60_000L))
        r.awaitLoaded()
        assertNull(r.panelCards())
        assertEquals(Refusal.READ_ONLY, (r.editPanel { addPanelCard(it, widgetCard) } as PanelEditResult.Refused).reason)
    }

    @Test fun aFailedPanelWrite_keepsTheCards() = runTest {
        val store = FakeStore(stored).apply { failPanelWrite = true }
        val r = repo(store)
        assertEquals(Refusal.WRITE_FAILED, (r.editPanel { addPanelCard(it, widgetCard) } as PanelEditResult.Refused).reason)
        assertTrue(store.panel.isEmpty())
        assertTrue(r.panelCards()!!.isEmpty())
    }

    @Test fun aHealthyStart_isNotRecovered() = runTest {
        val r = repo(FakeStore(stored))
        r.awaitLoaded()
        assertFalse(r.recovered)
        assertNull(r.quarantinedTo)
    }

    @Test fun snapshots_holdThePanelsCards() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime })
        val store = FakeStore(stored).apply { panel = listOf(widgetCard) }
        val r = repo(store, snapshots)
        r.awaitLoaded()
        assertTrue(r.snapshotNow())
        assertEquals(listOf(widgetCard), snapshots.newestSnapshot()!!.panelCards)
        assertEquals(setOf(9), r.snapshotWidgetIds())
    }

    @Test fun anUnreadableDatabase_restoresTheCardsToo_andTheSessionIsRecovered() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored, listOf(widgetCard))
        val store = FakeStore(Layout.EMPTY).apply { failRead = true }
        val r = repo(store, snapshots)
        assertEquals(stored, r.awaitLoaded())
        assertTrue(r.recovered)
        assertNotNull(r.quarantinedTo)
        assertEquals(listOf(widgetCard), store.panel)
        assertEquals(listOf(widgetCard), r.panelCards())
    }

    @Test fun anUnreadableDatabaseWithoutSnapshots_isRecoveredEmpty() = runTest {
        val store = FakeStore(Layout.EMPTY).apply { failRead = true }
        val r = repo(store)
        assertEquals(Layout.EMPTY, r.awaitLoaded())
        assertTrue("started from empty after a failure", r.recovered)
        assertTrue(r.writable)
    }

    @Test fun anEmptyDatabaseRefilledFromASnapshot_isRecovered_withItsCards() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored, listOf(widgetCard))
        val store = FakeStore(Layout.EMPTY)
        val r = repo(store, snapshots)
        assertEquals(stored, r.awaitLoaded())
        assertTrue(r.recovered)
        assertEquals(listOf(widgetCard), store.panel)
    }

    @Test fun aSnapshotWithoutCards_leavesTheDatabasesCards() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored)
        val store = FakeStore(Layout.EMPTY).apply { panel = listOf(widgetCard) }
        val r = repo(store, snapshots)
        r.awaitLoaded()
        assertEquals("unknown cards are not written as none", listOf(widgetCard), store.panel)
    }

    @Test fun aReadOnlyStart_isRecovered() = runTest {
        val store = FakeStore(stored).apply { passingFailures = 99 }
        val r = repo(store, retryDelaysMs = emptyList())
        r.awaitLoaded()
        assertFalse(r.writable)
        assertTrue(r.recovered)
    }

    @Test fun unreadablePanelCards_readAsNull() = runTest {
        val store = FakeStore(stored).apply { failPanelRead = true }
        val r = repo(store)
        assertNull(r.panelCards())
        store.failPanelRead = false
        assertNotNull("read again later", r.panelCards())
    }

    @Test fun editThatDeclines_isNotPossible_andWritesNothing() = runTest {
        val store = FakeStore(stored)
        val r = repo(store)
        r.awaitLoaded()
        assertEquals(EditResult.NotPossible(stored), r.edit { null })
        assertTrue(store.writes.isEmpty())
    }

    @Test fun savedEdit_reportsTheLayoutBefore() = runTest {
        val r = repo(FakeStore(stored))
        r.awaitLoaded()
        val result = r.edit { removeItem(it, "a") } as EditResult.Saved
        assertEquals(stored, result.before)
        assertEquals(listOf("b"), result.layout.items.map { it.id })
    }

    @Test fun readOnlySession_retriesAfterTheBackoff_andBecomesWritable() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(Layout(listOf(Page("old", 0)), emptyList()))
        // The first read and its one quick retry fail; the database opens on the first backoff retry.
        val store = FakeStore(stored).apply { passingFailures = 2 }
        val r = repo(store, snapshots, retryDelaysMs = listOf(5_000L))
        r.awaitLoaded()
        assertFalse(r.writable)
        assertEquals("the newest snapshot shows meanwhile", "old", r.layout.value!!.pages.single().id)
        advanceTimeBy(5_001)
        runCurrent()
        assertTrue(r.writable)
        assertEquals(stored, r.layout.value)
        assertTrue(r.edit { removeItem(it, "a") } is EditResult.Saved)
        assertEquals(0, store.quarantined)
    }

    @Test fun uninstallsWhileReadOnly_areQueued_andAppliedOnceWritable() = runTest {
        val store = FakeStore(stored).apply { passingFailures = 2 }
        val r = repo(store, retryDelaysMs = listOf(60_000L))
        r.awaitLoaded()
        assertFalse(r.writable)
        val refused = r.removeUninstalled("pkg.a", 0)
        assertEquals(Refusal.READ_ONLY, (refused as EditResult.Refused).reason)
        assertTrue(store.writes.isEmpty())
        // Home resumes: the database opens now, and the queued uninstall is applied.
        assertTrue(r.retryIfReadOnly())
        assertNull(store.layout.item("a"))
        assertEquals(listOf("b"), r.layout.value!!.items.map { it.id })
    }

    @Test fun aReadOnlySessionReopened_readsThePanelsCards_beforeAnySnapshot() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime })
        val store = FakeStore(stored).apply {
            passingFailures = 2
            panel = listOf(widgetCard)
        }
        val r = repo(store, snapshots, retryDelaysMs = listOf(60_000L))
        r.awaitLoaded()
        assertFalse(r.writable)
        assertNull("unknown while read-only", r.panel.value)
        assertTrue(r.retryIfReadOnly())
        assertEquals("read again from the database now open", listOf(widgetCard), r.panel.value)
        // A snapshot after an edit (or one taken now) knows the cards, not "unknown".
        assertTrue(r.edit { removeItem(it, "a") } is EditResult.Saved)
        runCurrent()
        assertEquals(listOf(widgetCard), snapshots.newestSnapshot()!!.panelCards)
        assertEquals(setOf(9), r.snapshotWidgetIds())
    }

    @Test fun aReadOnlySessionReopenedByARecovery_keepsTheRestoredCards() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored, listOf(widgetCard))
        val store = FakeStore(Layout.EMPTY).apply {
            failRead = true
            failQuarantine = true
        }
        val r = repo(store, snapshots, retryDelaysMs = listOf(60_000L))
        r.awaitLoaded()
        assertFalse(r.writable)
        store.failQuarantine = false
        assertTrue(r.retryIfReadOnly())
        assertEquals(listOf(widgetCard), store.panel)
        assertEquals(listOf(widgetCard), r.panel.value)
    }

    @Test fun retryIfReadOnly_movesAsideADatabaseThatCouldNotBeMovedBefore() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored)
        val store = FakeStore(Layout.EMPTY).apply {
            failRead = true
            failQuarantine = true
        }
        val r = repo(store, snapshots, retryDelaysMs = listOf(60_000L))
        assertEquals(stored, r.awaitLoaded())
        assertFalse(r.writable)
        assertFalse("still stuck", r.retryIfReadOnly())
        store.failQuarantine = false
        assertTrue(r.retryIfReadOnly())
        assertEquals(1, store.quarantined)
        assertEquals(stored, store.layout)
        assertTrue(r.edit { removeItem(it, "a") } is EditResult.Saved)
    }

    @Test fun writableSession_retryIsANoOp() = runTest {
        val store = FakeStore(stored)
        val r = repo(store)
        r.awaitLoaded()
        assertTrue(r.retryIfReadOnly())
        assertEquals(1, store.reads)
        assertTrue(r.removeUninstalled("pkg.a", 0) is EditResult.Saved)
    }

    @Test fun loadsTheStoredLayout() = runTest {
        val r = repo(FakeStore(stored))
        assertEquals(stored, r.awaitLoaded())
    }

    @Test fun edit_writesOnlyTheChangedRows() = runTest {
        val store = FakeStore(stored)
        val r = repo(store)
        r.awaitLoaded()
        val out = r.edit { removeItem(it, "a") }.layout
        assertEquals(listOf("b"), out.items.map { it.id })
        assertEquals(1, store.writes.size)
        assertEquals(LayoutDiff(emptyList(), emptyList(), emptyList(), listOf("a")), store.writes.single())
        assertEquals(out, r.layout.value)
    }

    @Test fun noOpEdit_writesNothing() = runTest {
        val store = FakeStore(stored)
        val r = repo(store)
        r.awaitLoaded()
        r.setGeometry(four)
        assertEquals(EditResult.Unchanged(stored), r.edit { it })
        assertTrue(store.writes.isEmpty())
    }

    @Test fun firstEditOnAFittedLayout_savesTheFittedPositions() = runTest {
        val store = FakeStore(stored)
        val r = repo(store)
        r.awaitLoaded()
        r.setGeometry(four)
        runCurrent()
        // "b" at (4,4) is shown at (3,3) on 4×4; removing "a" saves that position too.
        val out = r.edit { removeItem(it, "a") }.layout
        assertEquals(Cell(3, 3), out.item("b")!!.cell)
        assertEquals(Cell(3, 3), store.layout.item("b")!!.cell)
    }

    @Test fun beforeAnyEdit_goingBackToTheOldGridRestoresTheOriginal() = runTest {
        val r = repo(FakeStore(stored))
        r.awaitLoaded()
        r.setGeometry(four)
        runCurrent()
        assertEquals(Cell(3, 3), r.fitted.value!!.layout.item("b")!!.cell)
        r.setGeometry(five)
        runCurrent()
        assertTrue(r.fitted.value!!.isExact)
        assertEquals(stored, r.fitted.value!!.layout)
    }

    @Test fun systemEdits_doNotSaveTheFittedLayout() = runTest {
        val store = FakeStore(stored)
        val r = repo(store)
        r.awaitLoaded()
        r.setGeometry(four)
        r.editStored { removePackage(it, "pkg.a", 0) }
        assertEquals(Cell(4, 4), store.layout.item("b")!!.cell)
    }

    @Test fun editOnGrid_waitsForTheGeometry() = runTest {
        val r = repo(FakeStore(stored))
        r.awaitLoaded()
        val pending = async { r.editOnGrid { l, g -> l.copy(items = l.items + app("c", g.grid.columns - 1)) } }
        runCurrent()
        assertFalse(pending.isCompleted)
        r.setGeometry(five)
        assertEquals(Cell(4, 0), pending.await().layout.item("c")!!.cell)
    }

    @Test fun failedWrite_keepsThePreviousLayout() = runTest {
        val store = FakeStore(stored).apply { failWrites = true }
        val r = repo(store)
        r.awaitLoaded()
        assertEquals(EditResult.Refused(stored, Refusal.WRITE_FAILED), r.edit { removeItem(it, "a") })
        assertEquals(stored, r.layout.value)
    }

    @Test fun unreadableDatabase_isMovedAsideAndTheNewestSnapshotRestored() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored)
        val store = FakeStore(Layout.EMPTY).apply { failRead = true }
        val r = repo(store, snapshots)
        assertEquals(stored, r.awaitLoaded())
        assertEquals(1, store.quarantined)
        assertNotNull(r.quarantinedTo)
        assertEquals(stored, store.layout)
    }

    @Test fun unreadableDatabaseThatCantBeMoved_isNeverWritten() = runTest {
        val store = FakeStore(Layout.EMPTY).apply {
            failRead = true
            failQuarantine = true
        }
        val r = repo(store)
        assertEquals(Layout.EMPTY, r.awaitLoaded())
        assertFalse(r.writable)
        assertEquals(Refusal.READ_ONLY, (r.edit { Layout(listOf(Page("x", 0)), emptyList()) } as EditResult.Refused).reason)
        assertTrue(store.writes.isEmpty())
        assertEquals(0, store.replaced)
    }

    @Test fun snapshots_atMostOnePerMinute() = runTest {
        val dir = tmp.newFolder()
        val snapshots = LayoutSnapshots(dir, clock = { testScheduler.currentTime })
        val r = repo(FakeStore(stored), snapshots)
        r.awaitLoaded()
        r.edit { removeItem(it, "a") }
        runCurrent()
        assertEquals(1, snapshots.files().size)
        r.edit { removeItem(it, "b") }
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(1, snapshots.files().size)
        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(2, snapshots.files().size)
        assertEquals(emptyList<LayoutItem>(), snapshots.newest()!!.items)
    }

    @Test fun reset_takesASnapshotFirst() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime })
        val store = FakeStore(stored)
        val r = repo(store, snapshots)
        r.awaitLoaded()
        val fresh = Layout(listOf(Page("n", 0)), emptyList())
        assertTrue(r.reset(fresh))
        assertEquals(stored, snapshots.newest())
        assertEquals(fresh, store.layout)
        assertEquals(fresh, r.layout.value)
    }

    @Test fun reset_refusesWhenTheSnapshotFails() = runTest {
        val blocked = tmp.newFile("not-a-dir")
        val store = FakeStore(stored)
        val r = repo(store, LayoutSnapshots(blocked))
        r.awaitLoaded()
        assertFalse(r.reset(Layout.EMPTY))
        assertEquals(stored, store.layout)
    }

    @Test fun replaceHome_snapshotsFirst_thenReplacesTheLayoutAndTheCards() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime })
        val store = FakeStore(stored).apply { panel = listOf(widgetCard) }
        val r = repo(store, snapshots)
        r.awaitLoaded()
        val fresh = Layout(listOf(Page("n", 0)), listOf(app("z", 1, page = "n")))
        val cards = listOf(PanelCard("m", PanelCardKind.MEDIA))
        assertEquals(ReplacedHome(stored, listOf(widgetCard)), r.replaceHome(fresh, cards))
        assertEquals(LayoutSnapshot(stored, listOf(widgetCard)), snapshots.newestSnapshot())
        assertEquals(fresh, store.layout)
        assertEquals(cards, store.panel)
        assertEquals(fresh, r.layout.value)
        assertEquals(cards, r.panel.value)
    }

    @Test fun replaceHome_refusesWhenTheSnapshotFailsOrTheCardsCantBeRead() = runTest {
        val store = FakeStore(stored)
        val r = repo(store, LayoutSnapshots(tmp.newFile("not-a-dir")))
        r.awaitLoaded()
        assertNull(r.replaceHome(Layout.EMPTY, emptyList()))
        assertEquals(stored, store.layout)

        val unreadable = FakeStore(stored).apply { failPanelRead = true }
        val r2 = repo(unreadable)
        r2.awaitLoaded()
        assertNull("a snapshot would miss the cards", r2.replaceHome(Layout.EMPTY, emptyList()))
        assertEquals(stored, unreadable.layout)
    }

    @Test fun firstEditOnAnotherGrid_snapshotsTheOriginalBeforeSaving() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime })
        val store = FakeStore(stored)
        val r = repo(store, snapshots)
        r.awaitLoaded()
        r.setGeometry(four)
        r.edit { removeItem(it, "a") }
        // The snapshot written before the commit holds the original 5×5 positions.
        assertEquals(stored, snapshots.newest())
        assertEquals(Cell(3, 3), store.layout.item("b")!!.cell)
        // The regular, debounced snapshot of the committed layout follows within the interval.
        advanceTimeBy(61_000)
        runCurrent()
        assertEquals(Cell(3, 3), snapshots.newest()!!.item("b")!!.cell)
    }

    @Test fun firstEditOnAnotherGrid_isRefusedWhenTheSnapshotFails() = runTest {
        val store = FakeStore(stored)
        val r = repo(store, LayoutSnapshots(tmp.newFile("not-a-dir")))
        r.awaitLoaded()
        r.setGeometry(four)
        assertEquals(EditResult.Refused(stored, Refusal.SNAPSHOT_FAILED), r.edit { removeItem(it, "a") })
        assertTrue(store.writes.isEmpty())
    }

    @Test fun editOnTheStoredGrid_needsNoExtraSnapshot() = runTest {
        val store = FakeStore(stored)
        val r = repo(store, LayoutSnapshots(tmp.newFile("still-not-a-dir")))
        r.awaitLoaded()
        r.setGeometry(five)
        assertEquals(listOf("b"), r.edit { removeItem(it, "a") }.layout.items.map { it.id })
    }

    @Test fun restoredLayoutThatCantBeStored_makesTheSessionReadOnly() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored)
        val store = FakeStore(Layout.EMPTY).apply {
            failRead = true
            failReplace = true
        }
        val r = repo(store, snapshots)
        assertEquals(stored, r.awaitLoaded())
        assertFalse(r.writable)
        assertTrue(r.edit { removeItem(it, "a") } is EditResult.Refused)
        assertTrue(store.writes.isEmpty())
    }

    @Test fun emptyDatabaseWithSnapshots_isRestoredNotSeeded() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored)
        val store = FakeStore(Layout.EMPTY)
        val r = repo(store, snapshots)
        assertEquals(stored, r.awaitLoaded())
        assertEquals(stored, store.layout)
        assertEquals(0, store.quarantined)
        assertTrue(r.writable)
    }

    @Test fun emptyDatabaseWithoutSnapshots_staysEmptyForSeeding() = runTest {
        val r = repo(FakeStore(Layout.EMPTY))
        assertEquals(Layout.EMPTY, r.awaitLoaded())
        assertTrue(r.writable)
    }

    @Test fun passingReadFailure_isRetriedOnce() = runTest {
        val store = FakeStore(stored).apply { passingFailures = 1 }
        val r = repo(store)
        assertEquals(stored, r.awaitLoaded())
        assertEquals(2, store.reads)
        assertEquals(0, store.quarantined)
        assertTrue(r.writable)
    }

    @Test fun lastingPassingFailure_isReadOnlyAndNeverQuarantines() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored)
        val store = FakeStore(Layout.EMPTY).apply { passingFailures = 99 }
        val r = repo(store, snapshots)
        assertEquals(stored, r.awaitLoaded())
        assertFalse(r.writable)
        assertEquals(0, store.quarantined)
        assertEquals(0, store.replaced)
        r.edit { removeItem(it, "a") }
        assertTrue(store.writes.isEmpty())
    }

    @Test fun snapshotStampAheadOfTheClock_waitsAtMostOneInterval() = runTest {
        val dir = tmp.newFolder()
        // A snapshot stamped far in the future, as after the clock went back.
        LayoutSnapshots(dir, clock = { 10_000_000 }).write(stored)
        val snapshots = LayoutSnapshots(dir, clock = { testScheduler.currentTime })
        val r = repo(FakeStore(stored), snapshots)
        r.awaitLoaded()
        r.edit { removeItem(it, "a") }
        advanceTimeBy(61_000)
        runCurrent()
        assertEquals(2, snapshots.files().size)
    }

    /** An in-memory [LayoutStore] that records what it was asked to write. */
    // Refusals and edge cases of the whole-home replacements and of reopening a read-only session.

    @Test fun reset_isRefusedInAReadOnlySession_andWhenTheWriteFails_leavingTheLayoutAlone() = runTest {
        val readOnly = FakeStore(stored).apply { passingFailures = 99 }
        val r = repo(readOnly, retryDelaysMs = emptyList())
        r.awaitLoaded()
        assertFalse(r.reset(Layout.EMPTY))
        assertEquals(0, readOnly.replaced)

        val failing = FakeStore(stored).apply { failReplace = true }
        val r2 = repo(failing, LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime }))
        r2.awaitLoaded()
        assertNull(r2.resetFrom(Layout.EMPTY))
        assertEquals("what is shown is still what is stored", stored, r2.layout.value)
        assertEquals(stored, failing.layout)
    }

    @Test fun resetFrom_returnsTheLayoutItReplaced() = runTest {
        val r = repo(FakeStore(stored))
        val fresh = Layout(listOf(Page("n", 0)), emptyList())
        assertEquals(stored, r.resetFrom(fresh))
        assertEquals(fresh, r.layout.value)
    }

    @Test fun replaceHome_isRefusedInAReadOnlySession_andWhenTheWriteFails_leavingBothAlone() = runTest {
        val readOnly = FakeStore(stored).apply { passingFailures = 99 }
        val r = repo(readOnly, retryDelaysMs = emptyList())
        r.awaitLoaded()
        assertNull(r.replaceHome(Layout.EMPTY, emptyList()))
        assertEquals(0, readOnly.replaced)

        val failing = FakeStore(stored).apply {
            panel = listOf(widgetCard)
            failReplace = true
        }
        val r2 = repo(failing, LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime }))
        r2.awaitLoaded()
        assertNull(r2.replaceHome(Layout.EMPTY, emptyList()))
        assertEquals(stored, r2.layout.value)
        assertEquals(listOf(widgetCard), r2.panel.value)
        assertEquals(listOf(widgetCard), failing.panel)
    }

    @Test fun snapshotNow_saysWhetherItWasWritten() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { testScheduler.currentTime })
        val r = repo(FakeStore(stored), snapshots)
        r.awaitLoaded()
        assertTrue(r.snapshotNow())
        assertEquals(stored, snapshots.newest())
        val blocked = repo(FakeStore(stored), LayoutSnapshots(tmp.newFile("not-a-dir")))
        blocked.awaitLoaded()
        assertFalse(blocked.snapshotNow())
    }

    @Test fun anEmptyDatabase_withOnlyAnEmptySnapshot_isNotRestoredFromIt() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(Layout.EMPTY)
        val store = FakeStore(Layout.EMPTY)
        val r = repo(store, snapshots)
        assertEquals(Layout.EMPTY, r.awaitLoaded())
        assertEquals("nothing was worth writing back", 0, store.replaced)
        assertFalse(r.recovered)
        assertTrue(r.writable)
    }

    @Test fun aReadOnlyStartWithNothingToShow_showsAnEmptyHome() = runTest {
        val r = repo(FakeStore(Layout.EMPTY).apply { passingFailures = 99 }, retryDelaysMs = emptyList())
        assertEquals(Layout.EMPTY, r.awaitLoaded())
        assertFalse(r.writable)
        assertTrue(r.recovered)
    }

    @Test fun aReopenThatFailsAgain_staysReadOnly_andKeepsShowingTheLayoutItHas() = runTest {
        val snapshots = LayoutSnapshots(tmp.newFolder(), clock = { 1_000 })
        snapshots.write(stored)
        val store = FakeStore(Layout.EMPTY).apply { passingFailures = 99 }
        val r = repo(store, snapshots, retryDelaysMs = emptyList())
        assertEquals(stored, r.awaitLoaded())
        assertFalse(r.retryIfReadOnly())
        assertFalse(r.writable)
        assertEquals(stored, r.layout.value)
        assertEquals(0, store.quarantined)
        // And once the database opens, the next try gets in.
        store.passingFailures = 0
        store.layout = stored
        assertTrue(r.retryIfReadOnly())
        assertTrue(r.writable)
    }

    @Test fun twoReopensAtOnce_openTheDatabaseOnce() = runTest {
        val store = FakeStore(stored).apply { passingFailures = 99 }
        val r = repo(store, retryDelaysMs = emptyList())
        r.awaitLoaded()
        store.passingFailures = 0
        val reads = store.reads
        val both = listOf(async { r.retryIfReadOnly() }, async { r.retryIfReadOnly() })
        runCurrent()
        assertEquals(listOf(true, true), both.map { it.await() })
        assertEquals("the second found it open already", reads + 1, store.reads)
    }

    private class FakeStore(var layout: Layout) : LayoutStore {
        val writes = ArrayList<LayoutDiff>()
        var replaced = 0
        var quarantined = 0
        var failRead = false
        var failWrites = false
        var failQuarantine = false
        var failReplace = false
        var passingFailures = 0
        var reads = 0

        override suspend fun read(): Layout {
            reads++
            if (failRead) throw LayoutDecodeException("broken")
            if (passingFailures > 0) {
                passingFailures--
                throw RuntimeException("database is locked")
            }
            return layout
        }

        override suspend fun write(diff: LayoutDiff) {
            if (failWrites) error("disk full")
            writes += diff
            val pages = layout.pages.filter { it.id !in diff.deletePageIds }.associateBy { it.id }.toMutableMap()
            diff.upsertPages.forEach { pages[it.id] = it }
            val items = layout.items.filter { it.id !in diff.deleteItemIds }.associateBy { it.id }.toMutableMap()
            diff.upsertItems.forEach { items[it.id] = it }
            layout = Layout(pages.values.sortedBy { it.position }, items.values.toList())
        }

        override suspend fun replaceAll(layout: Layout) {
            if (failReplace) error("disk full")
            replaced++
            this.layout = layout
        }

        override suspend fun quarantine(): String {
            if (failQuarantine) error("read-only filesystem")
            quarantined++
            failRead = false
            layout = Layout.EMPTY
            panel = emptyList()
            return "layout.db.broken"
        }

        var panel: List<PanelCard> = emptyList()
        var failPanelRead = false
        var failPanelWrite = false

        override suspend fun readPanelCards(): List<PanelCard> {
            if (failPanelRead) error("panel unreadable")
            return panel
        }

        override suspend fun writePanelCards(cards: List<PanelCard>) {
            if (failPanelWrite) error("disk full")
            panel = cards
        }
    }

    @Test fun fakeStore_appliesDiffs() = runTest {
        val store = FakeStore(stored)
        val next = Layout(listOf(Page("p1", 0)), listOf(app("a", 1)))
        store.write(diff(stored, next))
        assertEquals(next.items.toSet(), store.layout.items.toSet())
        assertNull(store.layout.item("b"))
    }
}
