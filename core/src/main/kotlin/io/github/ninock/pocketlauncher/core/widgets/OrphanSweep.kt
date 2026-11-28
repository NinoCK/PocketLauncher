package io.github.ninock.pocketlauncher.core.widgets

/**
 * What the startup orphan sweep knows about the layout session it runs in.
 *
 * @property writable false while the layout database can't be opened for writing (the session shows a snapshot).
 * @property recovered true when this session's layout isn't the database's own: the database was moved aside and a
 *   snapshot (or nothing) restored, or an empty database was refilled from a snapshot. The real layout may still be
 *   in the database kept aside, so its widgets must keep their ids.
 * @property held true while something stores a temporary layout in place of the owner's (the instrumented tests'
 *   guard, until it puts the owner's back): that layout says nothing about which widgets the owner has.
 */
data class SweepSession(val writable: Boolean, val recovered: Boolean, val held: Boolean)

/** Why the sweep didn't run. */
enum class SweepSkip { READ_ONLY, RECOVERED, HELD, PANEL_UNREADABLE, SNAPSHOTS_UNREADABLE }

/** What the startup sweep does: delete [ids], or nothing, for a [reason]. */
sealed interface SweepDecision {
    data class Delete(val ids: Set<Int>) : SweepDecision

    data class Skip(val reason: SweepSkip) : SweepDecision
}

/**
 * The startup orphan sweep's gate and set (spec §6.6): which of the widget host's ids ([hostIds]) to delete. Deleting
 * a widget id can't be undone, so the sweep runs only when it can trust what it knows:
 * - never in a read-only, recovered or held session ([session]);
 * - never when the panel's cards ([panelIds]) or the retained layout snapshots ([snapshotIds]) can't be read (null);
 * - and it spares every id something may still mean: an item of the stored layout ([layoutIds]), a panel card, any
 *   retained snapshot (a reset, a test run or a recovery may bring that layout back), the add in progress
 *   ([pendingAdd]), removals still offered with Undo ([pendingUndo]) and ids handed out in this process ([allocated]).
 */
fun sweepOrphans(
    session: SweepSession,
    hostIds: Collection<Int>,
    layoutIds: Set<Int>,
    panelIds: Set<Int>?,
    snapshotIds: Set<Int>?,
    pendingAdd: Int?,
    pendingUndo: Set<Int>,
    allocated: Set<Int> = emptySet(),
): SweepDecision {
    when {
        !session.writable -> return SweepDecision.Skip(SweepSkip.READ_ONLY)
        session.recovered -> return SweepDecision.Skip(SweepSkip.RECOVERED)
        session.held -> return SweepDecision.Skip(SweepSkip.HELD)
    }
    panelIds ?: return SweepDecision.Skip(SweepSkip.PANEL_UNREADABLE)
    snapshotIds ?: return SweepDecision.Skip(SweepSkip.SNAPSHOTS_UNREADABLE)
    val kept = layoutIds + panelIds + snapshotIds + pendingUndo + allocated + listOfNotNull(pendingAdd)
    return SweepDecision.Delete(hostIds.filterTo(LinkedHashSet()) { it !in kept })
}
