package io.github.ninock.pocketlauncher.data

import android.util.Log
import io.github.ninock.pocketlauncher.core.layout.FittedLayout
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.commitFitted
import io.github.ninock.pocketlauncher.core.layout.diff
import io.github.ninock.pocketlauncher.core.layout.fit
import io.github.ninock.pocketlauncher.core.layout.removePackage
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Why an edit could not be saved. */
enum class Refusal {
    /** The session is read-only: the database could not be opened for writing (it is retried; see [LayoutRepository]). */
    READ_ONLY,

    /** The first edit on a changed grid needs a snapshot of the original first, and that snapshot failed. */
    SNAPSHOT_FAILED,

    /** The database refused the write (a full disk, say). */
    WRITE_FAILED,
}

/** The outcome of a layout edit. [layout] is the stored layout afterwards (unchanged unless [Saved]). */
sealed interface EditResult {
    val layout: Layout

    /** The edit changed the layout, and it was written. [before] is the stored layout the edit started from. */
    data class Saved(override val layout: Layout, val before: Layout) : EditResult

    /** The transform changed nothing, so nothing was written. */
    data class Unchanged(override val layout: Layout) : EditResult

    /** The transform declined (it returned null: there was no room, say). Nothing was written. */
    data class NotPossible(override val layout: Layout) : EditResult

    /** The change was valid but could not be saved; everything is as it was. The user should be told. */
    data class Refused(override val layout: Layout, val reason: Refusal) : EditResult
}

/**
 * What [LayoutRepository.replaceHome] replaced: the [layout] and the left panel's [panelCards] stored before it, for the
 * caller to unpin the shortcuts and free the widget ids that left with them.
 */
data class ReplacedHome(val layout: Layout, val panelCards: List<PanelCard>)

/** The outcome of an edit of the left panel's cards ([LayoutRepository.editPanel]); [cards] are the stored cards after. */
sealed interface PanelEditResult {
    val cards: List<PanelCard>

    data class Saved(override val cards: List<PanelCard>, val before: List<PanelCard>) : PanelEditResult

    data class Unchanged(override val cards: List<PanelCard>) : PanelEditResult

    data class NotPossible(override val cards: List<PanelCard>) : PanelEditResult

    /** Not saved: the cards can't be read (a read-only session) or the write failed. */
    data class Refused(override val cards: List<PanelCard>, val reason: Refusal) : PanelEditResult
}

/**
 * The home layout, with ONE writer (spec §6.3). Every change is a pure `:core` transform passed to [edit] (or
 * [editOnGrid], [editStored]); the transforms run one at a time under a mutex, on [io], against the latest committed
 * layout, and only the rows that changed are written, in one transaction. The UI never writes from its own copy.
 * Every edit reports an [EditResult], so a change that could not be saved never fails silently.
 *
 * Grid changes: the home screen reports the [geometry] it shows; [fitted] is the stored layout fitted to it. The
 * stored layout is left alone until the first user edit, which first snapshots the original and then saves the
 * fitted positions along with the edit (spec §5.1). Rolling JSON snapshots are also taken after edits (at most one
 * per [snapshotIntervalMs]) and before any [reset].
 *
 * Startup (spec §6.3): a database whose data can't be read ([LayoutUnreadableException]) is moved aside, never
 * overwritten, and the newest snapshot restored. An empty database with snapshots around is restored from the newest
 * one instead of being seeded. A passing failure (disk full, locked, can't open) is retried once, then the session is
 * read-only: the newest snapshot is shown and nothing is written. Snapshots hold the left panel's cards too, so a
 * restore brings them back; a session that restored or showed a snapshot is [recovered].
 *
 * A read-only session keeps trying to open for writing: after [retryDelaysMs] (the last delay repeats) and whenever
 * [retryIfReadOnly] is called (home calls it on resume). Confirmed uninstalls that arrive meanwhile
 * ([removeUninstalled]) are queued and applied once it is writable again.
 */
class LayoutRepository(
    private val store: LayoutStore,
    private val snapshots: LayoutSnapshots,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val snapshotIntervalMs: Long = SNAPSHOT_INTERVAL_MS,
    private val retryDelaysMs: List<Long> = RETRY_DELAYS_MS,
) {
    private val writer = Mutex()

    private val _layout = MutableStateFlow<Layout?>(null)

    /** The stored layout; null until it has loaded. */
    val layout: StateFlow<Layout?> = _layout.asStateFlow()

    private val _panel = MutableStateFlow<List<PanelCard>?>(null)

    /**
     * The left panel's cards (Milestone F builds the panel), in position order; null until they are first read
     * ([panelCards], [editPanel]) and while they can't be.
     */
    val panel: StateFlow<List<PanelCard>?> = _panel.asStateFlow()

    private val _geometry = MutableStateFlow<HomeGeometry?>(null)

    /** The grid and dock the home screen currently shows; null until it has measured itself. */
    val geometry: StateFlow<HomeGeometry?> = _geometry.asStateFlow()

    /** [layout] fitted to [geometry]: what the home screen draws. Null until both are known. */
    val fitted: StateFlow<FittedLayout?> = combine(_layout, _geometry) { layout, geometry ->
        if (layout != null && geometry != null) fit(layout, geometry) else null
    }.flowOn(compute).stateIn(scope, SharingStarted.Eagerly, null)

    /** Where an unreadable database was moved at startup, or null when it opened fine. */
    @Volatile
    var quarantinedTo: String? = null
        private set

    /**
     * True once this session's layout wasn't the database's own: the database was moved aside and the newest snapshot
     * (or nothing) restored, an empty database was refilled from a snapshot, or the database couldn't be opened and a
     * snapshot was shown. The real layout may still be in the database kept aside, so nothing irreversible (deleting
     * widget ids) may be decided from this one.
     */
    @Volatile
    var recovered: Boolean = false
        private set

    /**
     * False while the database could not be read for a passing reason, could not be moved aside, or could not take
     * the restored layout: then nothing is written, so nothing gets overwritten. Opening is retried.
     */
    @Volatile
    var writable: Boolean = true
        private set

    /** Confirmed uninstalls that arrived while read-only, applied once writable. Guarded by [writer]. */
    private val queuedRemovals = LinkedHashSet<Pair<String, Long>>()

    private var retryJob: Job? = null
    private val retryLock = Any()

    private val snapshotLock = Any()
    private var lastSnapshotAt: Long = Long.MIN_VALUE
    private var pendingSnapshot: Job? = null

    init {
        scope.launch(io) {
            writer.withLock { ensureLoaded() }
            if (!writable) scheduleRetries()
        }
    }

    /** Reports the grid and dock the home screen shows. */
    fun setGeometry(geometry: HomeGeometry) {
        _geometry.value = geometry
    }

    /** Waits until the layout has loaded. */
    suspend fun awaitLoaded(): Layout = layout.filterNotNull().first()

    /**
     * Applies a user edit. While a fitted layout is showing, the edit applies to the fitted positions, and those are
     * saved with it, but only when the edit changes something, and only after a snapshot of the original has been
     * written (the edit is refused when that snapshot fails). A transform that returns its input unchanged writes
     * nothing; one that returns null declines; a failed write leaves everything as it was.
     */
    suspend fun edit(transform: (Layout) -> Layout?): EditResult =
        write(commitFit = true, waitForGeometry = false) { l, _ -> transform(l) }

    /** Like [edit], for transforms that need the grid (placing, moving). Waits until the home screen has measured. */
    suspend fun editOnGrid(transform: (Layout, HomeGeometry) -> Layout?): EditResult =
        write(commitFit = true, waitForGeometry = true) { l, g -> transform(l, requireNotNull(g)) }

    /**
     * Applies a system edit (for example removing an uninstalled app) to the stored positions, without saving a fitted
     * layout: fitting stays reversible until the user's own first edit.
     */
    suspend fun editStored(transform: (Layout) -> Layout?): EditResult =
        write(commitFit = false, waitForGeometry = false) { l, _ -> transform(l) }

    /**
     * Removes every item of [packageName] in profile [userSerial], once the package is confirmed uninstalled there
     * (spec §6.4). A system edit; while read-only it is queued and applied once the database is writable again.
     */
    suspend fun removeUninstalled(packageName: String, userSerial: Long): EditResult =
        write(commitFit = false, waitForGeometry = false, onReadOnly = { queuedRemovals += packageName to userSerial }) { l, _ ->
            removePackage(l, packageName, userSerial)
        }

    /**
     * Replaces the whole layout with [layout], after a mandatory snapshot of the current one. Returns false, changing
     * nothing, when that snapshot can't be written or the session is read-only.
     */
    suspend fun reset(layout: Layout): Boolean = resetFrom(layout) != null

    /** Like [reset], returning the layout it replaced (to unpin what left home, say), or null when it was refused. */
    suspend fun resetFrom(layout: Layout): Layout? = writer.withLock {
        withContext(io + NonCancellable) {
            val current = ensureLoaded()
            if (!writable || !takeSnapshot(current)) return@withContext null
            try {
                store.replaceAll(layout)
            } catch (e: Exception) {
                Log.e(TAG, "Reset failed; the layout is unchanged", e)
                return@withContext null
            }
            _layout.value = layout
            current
        }
    }

    /**
     * Replaces the whole home at once, the layout with [layout] and the left panel's cards with [panelCards]: the entry
     * point for bringing in a home made elsewhere (L2's restore from a backup file; an importer of another launcher's
     * layout should come through here too). As [reset] does, it first writes a snapshot of the current layout and
     * cards, so the replaced home can be brought back the same way; then both are stored together, and the layout and
     * the cards flows show the new ones. Returns what was replaced, or null, changing nothing, when the session is
     * read-only, the current cards can't be read (the snapshot would miss them), the snapshot fails or the write fails.
     *
     * Pins and widget ids are the caller's: `HomeEditor.replaceHome` syncs and frees them for what left.
     */
    suspend fun replaceHome(layout: Layout, panelCards: List<PanelCard>): ReplacedHome? = writer.withLock {
        withContext(io + NonCancellable) {
            val current = ensureLoaded()
            val cards = ensurePanelLoaded()
            if (!writable || cards == null || !takeSnapshot(current)) return@withContext null
            try {
                store.replaceAll(layout, panelCards)
            } catch (e: Exception) {
                Log.e(TAG, "Replacing home failed; the layout and the panel's cards are unchanged", e)
                return@withContext null
            }
            _layout.value = layout
            _panel.value = panelCards
            ReplacedHome(current, cards)
        }
    }

    /**
     * The left panel's cards, read once from the database the layout lives in (after the layout's own load, so a
     * recovered database is the one read). Null while the session is read-only or the cards can't be read.
     */
    suspend fun panelCards(): List<PanelCard>? = writer.withLock { withContext(io) { ensurePanelLoaded() } }

    /**
     * Edits the left panel's cards through the same single writer as the layout: [transform] gets the stored cards and
     * returns the new list (null declines). Only a change is written, in one transaction.
     */
    suspend fun editPanel(transform: (List<PanelCard>) -> List<PanelCard>?): PanelEditResult = writer.withLock {
        withContext(io) {
            val current = ensurePanelLoaded() ?: return@withContext PanelEditResult.Refused(emptyList(), Refusal.READ_ONLY)
            val next = transform(current) ?: return@withContext PanelEditResult.NotPossible(current)
            if (next == current) return@withContext PanelEditResult.Unchanged(current)
            withContext(NonCancellable) {
                try {
                    store.writePanelCards(next)
                    _panel.value = next
                    // The cards are part of what a snapshot keeps, so a change to them alone is snapshotted too.
                    scheduleSnapshot()
                    PanelEditResult.Saved(next, current)
                } catch (e: Exception) {
                    Log.e(TAG, "Panel cards write failed; keeping the previous cards", e)
                    PanelEditResult.Refused(current, Refusal.WRITE_FAILED)
                }
            }
        }
    }

    /** Call only while holding [writer], on [io]. */
    private suspend fun ensurePanelLoaded(): List<PanelCard>? {
        _panel.value?.let { return it }
        ensureLoaded()
        if (!writable) return null
        return try {
            store.readPanelCards().also { _panel.value = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Panel cards unreadable", e)
            null
        }
    }

    /** Writes a snapshot now, regardless of the interval. False when it failed. */
    suspend fun snapshotNow(): Boolean = withContext(io) { _layout.value?.let { takeSnapshot(it) } ?: false }

    /**
     * Every widget id the retained snapshots hold (items and panel cards); null when one can't be read. The orphan
     * sweep spares them: a reset, a test guard or a recovery may bring those layouts back.
     */
    suspend fun snapshotWidgetIds(): Set<Int>? = withContext(io) {
        try {
            snapshots.widgetIds()
        } catch (e: Exception) {
            Log.w(TAG, "Snapshots unreadable", e)
            null
        }
    }

    /**
     * When the session is read-only, tries once to open the database for writing again, exactly as at startup (a
     * database that now reads fine is shown; one that turned out unreadable is moved aside and the snapshot restored),
     * then applies the uninstalls queued meanwhile. True when the session is writable afterwards.
     */
    suspend fun retryIfReadOnly(): Boolean {
        if (writable) return true
        val reopened = writer.withLock {
            withContext(io + NonCancellable) {
                if (writable) return@withContext true
                writable = true
                // Nothing read while read-only may survive: a recovery below sets the restored cards itself.
                _panel.value = null
                val loaded = load(retries = 0)
                if (!writable) return@withContext false
                Log.i(TAG, "Layout database writable again")
                // The cards are read from the database now open (it may have been moved aside and restored) before
                // the layout is published, so no snapshot taken from here on carries unknown cards.
                if (_panel.value == null) _panel.value = readPanelOrNull()
                _layout.value = loaded
                // Uninstalls confirmed while read-only.
                val queued = queuedRemovals.toList()
                queuedRemovals.clear()
                for ((packageName, serial) in queued) {
                    writeLocked(commitFit = false, onReadOnly = { queuedRemovals += packageName to serial }) { l, _ ->
                        removePackage(l, packageName, serial)
                    }
                }
                true
            }
        }
        return reopened
    }

    private suspend fun write(
        commitFit: Boolean,
        waitForGeometry: Boolean,
        onReadOnly: () -> Unit = {},
        transform: (Layout, HomeGeometry?) -> Layout?,
    ): EditResult {
        if (waitForGeometry) geometry.filterNotNull().first()
        return writer.withLock { withContext(io) { writeLocked(commitFit, onReadOnly, transform) } }
    }

    /** One edit. Call only while holding [writer], on [io]. */
    private suspend fun writeLocked(
        commitFit: Boolean,
        onReadOnly: () -> Unit,
        transform: (Layout, HomeGeometry?) -> Layout?,
    ): EditResult {
        val current = ensureLoaded()
        if (!writable) {
            onReadOnly()
            return EditResult.Refused(current, Refusal.READ_ONLY)
        }
        val geometry = _geometry.value
        val fitted = if (commitFit && geometry != null) fit(current, geometry) else null
        val base = if (fitted != null) commitFitted(current, fitted) else current
        val next = transform(base, geometry) ?: return EditResult.NotPossible(current)
        // An edit that changes nothing must not save a fitted layout either.
        if (diff(base, next).isEmpty) return EditResult.Unchanged(current)
        return withContext(NonCancellable) {
            // The first edit on another grid replaces the stored positions: keep the original first (spec §5.1).
            if (fitted != null && !fitted.isExact && !takeSnapshot(current)) {
                Log.e(TAG, "Could not snapshot the layout before saving it for the new grid; edit refused")
                return@withContext EditResult.Refused(current, Refusal.SNAPSHOT_FAILED)
            }
            try {
                store.write(diff(current, next))
                _layout.value = next
                scheduleSnapshot()
                EditResult.Saved(next, current)
            } catch (e: Exception) {
                Log.e(TAG, "Layout write failed; keeping the previous layout", e)
                EditResult.Refused(current, Refusal.WRITE_FAILED)
            }
        }
    }

    /** Loads on first use. Call only while holding [writer]. */
    private suspend fun ensureLoaded(): Layout {
        _layout.value?.let { return it }
        val loaded = load(TRANSIENT_RETRIES)
        synchronized(snapshotLock) {
            lastSnapshotAt = try {
                snapshots.newestTime() ?: Long.MIN_VALUE
            } catch (_: Exception) {
                Long.MIN_VALUE
            }
        }
        // The panel's cards come from the same database, so a snapshot holds both from the first one on.
        if (writable && _panel.value == null) _panel.value = readPanelOrNull()
        _layout.value = loaded
        return loaded
    }

    /** The panel's cards as the database holds them, or null when they can't be read. Call only on [io]. */
    private suspend fun readPanelOrNull(): List<PanelCard>? = try {
        store.readPanelCards()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Panel cards unreadable", e)
        null
    }

    /** Reads the database (or recovers it); sets [writable] to false, and returns the newest snapshot, when it can't. */
    private suspend fun load(retries: Int): Layout {
        var left = retries
        while (true) {
            try {
                val read = store.read()
                if (read.isEmpty()) {
                    // Nothing stored, yet snapshots exist: the database was lost. Restore rather than seed over it.
                    newestSnapshot()?.takeUnless { it.layout.isEmpty() }?.let { restored ->
                        Log.w(TAG, "Layout database is empty; restoring the newest snapshot")
                        recovered = true
                        storeRestored(restored.layout, restored.panelCards)
                        return restored.layout
                    }
                }
                return read
            } catch (e: CancellationException) {
                throw e
            } catch (e: LayoutUnreadableException) {
                Log.e(TAG, "Layout database unreadable; moving it aside and restoring the newest snapshot", e)
                return recover()
            } catch (e: Exception) {
                if (left-- > 0) {
                    delay(TRANSIENT_RETRY_MS)
                    continue
                }
                Log.e(TAG, "Layout database unavailable; read-only until it can be opened", e)
                writable = false
                recovered = true
                return _layout.value ?: newestSnapshot()?.layout ?: Layout.EMPTY
            }
        }
    }

    private suspend fun recover(): Layout {
        recovered = true
        val snapshot = newestSnapshot()
        val restored = snapshot?.layout ?: Layout.EMPTY
        try {
            quarantinedTo = store.quarantine()
            _panel.value = null
        } catch (e: Exception) {
            Log.e(TAG, "Could not move the unreadable database aside; not writing to it", e)
            writable = false
            return _layout.value ?: restored
        }
        storeRestored(restored, snapshot?.panelCards)
        return restored
    }

    /**
     * Writes a restored layout, and the panel's cards when the snapshot knew them, into the database; if that fails,
     * the session goes read-only so it isn't lost.
     */
    private suspend fun storeRestored(restored: Layout, cards: List<PanelCard>?) {
        try {
            store.replaceAll(restored)
            if (cards != null) store.writePanelCards(cards)
            // Unknown cards are read again from the database.
            _panel.value = cards
        } catch (e: Exception) {
            Log.e(TAG, "Could not store the restored layout; read-only until it can be", e)
            writable = false
        }
    }

    /** Retries opening for writing after each of [retryDelaysMs], repeating the last, until writable. */
    private fun scheduleRetries() {
        synchronized(retryLock) {
            if (retryJob?.isActive == true || retryDelaysMs.isEmpty()) return
            retryJob = scope.launch(io) {
                var attempt = 0
                while (!writable) {
                    delay(retryDelaysMs[attempt.coerceAtMost(retryDelaysMs.lastIndex)])
                    attempt++
                    retryIfReadOnly()
                }
            }
        }
    }

    private fun newestSnapshot(): LayoutSnapshot? = try {
        snapshots.newestSnapshot()
    } catch (e: Exception) {
        Log.e(TAG, "No readable snapshot", e)
        null
    }

    private fun scheduleSnapshot() {
        synchronized(snapshotLock) {
            if (pendingSnapshot?.isActive == true) return
            val wait = if (lastSnapshotAt == Long.MIN_VALUE) {
                0L
            } else {
                // A stamp ahead of the clock (the clock went back) never delays a snapshot beyond one interval.
                (lastSnapshotAt + snapshotIntervalMs - clock()).coerceIn(0L, snapshotIntervalMs)
            }
            pendingSnapshot = scope.launch(io) {
                delay(wait)
                _layout.value?.let { takeSnapshot(it) }
            }
        }
    }

    /**
     * Writes a snapshot of [layout] with the panel's cards as last read (unknown when they couldn't be). Snapshot
     * writes are serialized by [LayoutSnapshots]. False when it failed.
     */
    private fun takeSnapshot(layout: Layout): Boolean = try {
        snapshots.write(layout, _panel.value)
        synchronized(snapshotLock) { lastSnapshotAt = clock() }
        true
    } catch (e: Exception) {
        Log.e(TAG, "Snapshot failed", e)
        false
    }

    private companion object {
        const val TAG = "LayoutRepository"
        const val SNAPSHOT_INTERVAL_MS = 60_000L
        const val TRANSIENT_RETRIES = 1
        const val TRANSIENT_RETRY_MS = 500L

        /** Read-only retries: 5 s, 30 s, 2 min, then every 10 min. */
        val RETRY_DELAYS_MS = listOf(5_000L, 30_000L, 120_000L, 600_000L)
    }
}
