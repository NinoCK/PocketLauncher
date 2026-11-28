package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.layout.Span
import org.junit.Assert.assertEquals
import org.junit.Test

/** The startup sweep's gate: an id is deleted only when the session can be trusted and nothing may still mean it. */
class OrphanSweepTest {
    private val healthy = SweepSession(writable = true, recovered = false, held = false)
    private val host = listOf(11, 12, 13, 14, 15, 16, 17, 18)

    private fun sweep(
        session: SweepSession = healthy,
        layoutIds: Set<Int> = setOf(11),
        panelIds: Set<Int>? = setOf(12),
        snapshotIds: Set<Int>? = setOf(13),
        pendingAdd: Int? = 14,
        pendingUndo: Set<Int> = setOf(15),
        allocated: Set<Int> = setOf(16),
    ) = sweepOrphans(session, host, layoutIds, panelIds, snapshotIds, pendingAdd, pendingUndo, allocated)

    @Test fun aTrustedSession_deletesOnlyWhatNothingReferences() {
        assertEquals(SweepDecision.Delete(setOf(17, 18)), sweep())
    }

    @Test fun everyKindOfReference_spares() {
        val none = sweep(layoutIds = emptySet(), panelIds = emptySet(), snapshotIds = emptySet(), pendingAdd = null, pendingUndo = emptySet(), allocated = emptySet())
        assertEquals(SweepDecision.Delete(host.toSet()), none)
        assertEquals("a snapshot alone keeps an id", SweepDecision.Delete(host.toSet() - 13), sweep(layoutIds = emptySet(), panelIds = emptySet(), pendingAdd = null, pendingUndo = emptySet(), allocated = emptySet()))
        assertEquals("a pending Undo alone keeps an id", SweepDecision.Delete(host.toSet() - 15), sweep(layoutIds = emptySet(), panelIds = emptySet(), snapshotIds = emptySet(), pendingAdd = null, allocated = emptySet()))
    }

    @Test fun aReadOnlySession_neverSweeps() {
        assertEquals(SweepDecision.Skip(SweepSkip.READ_ONLY), sweep(session = healthy.copy(writable = false)))
    }

    @Test fun aRecoveredSession_neverSweeps() {
        // The database was moved aside (or refilled from a snapshot): its widgets may come back with it.
        assertEquals(SweepDecision.Skip(SweepSkip.RECOVERED), sweep(session = healthy.copy(recovered = true), layoutIds = emptySet()))
    }

    @Test fun aHeldSession_neverSweeps() {
        // A test run stored its own layout and died before putting the owner's back.
        assertEquals(SweepDecision.Skip(SweepSkip.HELD), sweep(session = healthy.copy(held = true)))
    }

    @Test fun unreadablePanelCardsOrSnapshots_neverSweep() {
        assertEquals(SweepDecision.Skip(SweepSkip.PANEL_UNREADABLE), sweep(panelIds = null))
        assertEquals(SweepDecision.Skip(SweepSkip.SNAPSHOTS_UNREADABLE), sweep(snapshotIds = null))
    }

    @Test fun aReferencedIdTheHostLost_isNotTheSweepsBusiness() {
        assertEquals(SweepDecision.Delete(emptySet()), sweepOrphans(healthy, listOf(11), setOf(11, 99), emptySet(), emptySet(), null, emptySet()))
    }

    @Test fun spanFallbacks_areATypicalPhone_untilHomeHasMeasured() {
        val spec = WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 40f)
        assertEquals(widgetSpans(spec, FALLBACK_CELL, FALLBACK_GRID), widgetSpansNow(spec, null, null))
        assertEquals(Span(4, 1), widgetSpansNow(spec, null, null).span)
        val measured = CellSize(120f, 100f)
        assertEquals(Span(3, 1), widgetSpansNow(spec, measured, FALLBACK_GRID).span)
    }
}
