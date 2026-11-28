package io.github.ninock.pocketlauncher.data

import android.util.Log
import io.github.ninock.pocketlauncher.core.layout.FittedLayout
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.commitFitted
import io.github.ninock.pocketlauncher.core.layout.diff
import io.github.ninock.pocketlauncher.core.layout.fit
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

/**
 * The home layout, with ONE writer (spec §6.3). Every change is a pure `:core` transform passed to [edit] (or
 * [editOnGrid], [editStored]); the transforms run one at a time under a mutex, on [io], against the latest committed
 * layout, and only the rows that changed are written, in one transaction. The UI never writes from its own copy.
 *
 * Grid changes: the home screen reports the [geometry] it shows; [fitted] is the stored layout fitted to it. The
 * stored layout is left alone until the first user edit, which first snapshots the original and then saves the
 * fitted positions along with the edit (spec §5.1). Rolling JSON snapshots are also taken after edits (at most one
 * per [snapshotIntervalMs]) and before any [reset].
 *
 * Startup (spec §6.3): a database whose data can't be read ([LayoutUnreadableException]) is moved aside, never
 * overwritten, and the newest snapshot restored. An empty database with snapshots around is restored from the newest
 * one instead of being seeded. A passing failure (disk full, locked, can't open) is retried once, then the session is
 * read-only: the newest snapshot is shown and nothing is written.
 */
class LayoutRepository(
    private val store: LayoutStore,
    private val snapshots: LayoutSnapshots,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val snapshotIntervalMs: Long = SNAPSHOT_INTERVAL_MS,
) {
    private val writer = Mutex()

    private val _layout = MutableStateFlow<Layout?>(null)

    /** The stored layout; null until it has loaded. */
    val layout: StateFlow<Layout?> = _layout.asStateFlow()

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
     * False for the rest of the session once the database could not be read for a passing reason, could not be moved
     * aside, or could not take the restored layout: then nothing is written, so nothing gets overwritten.
     */
    @Volatile
    var writable: Boolean = true
        private set

    private val snapshotLock = Any()
    private var lastSnapshotAt: Long = Long.MIN_VALUE
    private var pendingSnapshot: Job? = null

    init {
        scope.launch(io) { writer.withLock { ensureLoaded() } }
    }

    /** Reports the grid and dock the home screen shows. */
    fun setGeometry(geometry: HomeGeometry) {
        _geometry.value = geometry
    }

    /** Waits until the layout has loaded. */
    suspend fun awaitLoaded(): Layout = layout.filterNotNull().first()

    /**
     * Applies a user edit and returns the layout now stored. While a fitted layout is showing, the edit applies to
     * the fitted positions, and those are saved with it, but only when the edit changes something, and only after a
     * snapshot of the original has been written (the edit is refused when that snapshot fails). A transform that
     * returns its input unchanged writes nothing; a failed write leaves everything as it was.
     */
    suspend fun edit(transform: (Layout) -> Layout): Layout = write(commitFit = true, waitForGeometry = false) { l, _ -> transform(l) }

    /** Like [edit], for transforms that need the grid (placing, moving). Waits until the home screen has measured. */
    suspend fun editOnGrid(transform: (Layout, HomeGeometry) -> Layout): Layout =
        write(commitFit = true, waitForGeometry = true) { l, g -> transform(l, requireNotNull(g)) }

    /**
     * Applies a system edit (for example removing an uninstalled app) to the stored positions, without saving a fitted
     * layout: fitting stays reversible until the user's own first edit.
     */
    suspend fun editStored(transform: (Layout) -> Layout): Layout = write(commitFit = false, waitForGeometry = false) { l, _ -> transform(l) }

    /**
     * Replaces the whole layout with [layout], after a mandatory snapshot of the current one. Returns false, changing
     * nothing, when that snapshot can't be written.
     */
    suspend fun reset(layout: Layout): Boolean = writer.withLock {
        withContext(io + NonCancellable) {
            val current = ensureLoaded()
            if (!writable || !takeSnapshot(current)) return@withContext false
            try {
                store.replaceAll(layout)
            } catch (e: Exception) {
                Log.e(TAG, "Reset failed; the layout is unchanged", e)
                return@withContext false
            }
            _layout.value = layout
            true
        }
    }

    /** Writes a snapshot now, regardless of the interval. False when it failed. */
    suspend fun snapshotNow(): Boolean = withContext(io) { _layout.value?.let { takeSnapshot(it) } ?: false }

    private suspend fun write(
        commitFit: Boolean,
        waitForGeometry: Boolean,
        transform: (Layout, HomeGeometry?) -> Layout,
    ): Layout {
        if (waitForGeometry) geometry.filterNotNull().first()
        return writer.withLock {
            withContext(io) {
                val current = ensureLoaded()
                if (!writable) return@withContext current
                val geometry = _geometry.value
                val fitted = if (commitFit && geometry != null) fit(current, geometry) else null
                val base = if (fitted != null) commitFitted(current, fitted) else current
                val next = transform(base, geometry)
                // An edit that changes nothing must not save a fitted layout either.
                if (diff(base, next).isEmpty) return@withContext current
                withContext(NonCancellable) {
                    // The first edit on another grid replaces the stored positions: keep the original first (spec §5.1).
                    if (fitted != null && !fitted.isExact && !takeSnapshot(current)) {
                        Log.e(TAG, "Could not snapshot the layout before saving it for the new grid; edit refused")
                        return@withContext current
                    }
                    try {
                        store.write(diff(current, next))
                        _layout.value = next
                        scheduleSnapshot()
                        next
                    } catch (e: Exception) {
                        Log.e(TAG, "Layout write failed; keeping the previous layout", e)
                        current
                    }
                }
            }
        }
    }

    /** Loads on first use. Call only while holding [writer]. */
    private suspend fun ensureLoaded(): Layout {
        _layout.value?.let { return it }
        val loaded = load()
        synchronized(snapshotLock) {
            lastSnapshotAt = try {
                snapshots.newestTime() ?: Long.MIN_VALUE
            } catch (_: Exception) {
                Long.MIN_VALUE
            }
        }
        _layout.value = loaded
        return loaded
    }

    private suspend fun load(): Layout {
        var retries = TRANSIENT_RETRIES
        while (true) {
            try {
                val read = store.read()
                if (read.isEmpty()) {
                    // Nothing stored, yet snapshots exist: the database was lost. Restore rather than seed over it.
                    newestSnapshot()?.takeUnless { it.isEmpty() }?.let { restored ->
                        Log.w(TAG, "Layout database is empty; restoring the newest snapshot")
                        storeRestored(restored)
                        return restored
                    }
                }
                return read
            } catch (e: CancellationException) {
                throw e
            } catch (e: LayoutUnreadableException) {
                Log.e(TAG, "Layout database unreadable; moving it aside and restoring the newest snapshot", e)
                return recover()
            } catch (e: Exception) {
                if (retries-- > 0) {
                    delay(TRANSIENT_RETRY_MS)
                    continue
                }
                Log.e(TAG, "Layout database unavailable; read-only for this session", e)
                writable = false
                return newestSnapshot() ?: Layout.EMPTY
            }
        }
    }

    private suspend fun recover(): Layout {
        val restored = newestSnapshot() ?: Layout.EMPTY
        try {
            quarantinedTo = store.quarantine()
        } catch (e: Exception) {
            Log.e(TAG, "Could not move the unreadable database aside; not writing to it", e)
            writable = false
            return restored
        }
        storeRestored(restored)
        return restored
    }

    /** Writes a restored layout into a fresh database; if that fails, the session goes read-only so it isn't lost. */
    private suspend fun storeRestored(restored: Layout) {
        try {
            store.replaceAll(restored)
        } catch (e: Exception) {
            Log.e(TAG, "Could not store the restored layout; read-only for this session", e)
            writable = false
        }
    }

    private fun newestSnapshot(): Layout? = try {
        snapshots.newest()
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

    /** Writes a snapshot of [layout]. Snapshot writes are serialized by [LayoutSnapshots]. False when it failed. */
    private fun takeSnapshot(layout: Layout): Boolean = try {
        snapshots.write(layout)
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
    }
}
