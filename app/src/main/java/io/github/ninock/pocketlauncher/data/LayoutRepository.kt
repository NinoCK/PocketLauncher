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
 * stored layout is left alone until the first user edit, which saves the fitted positions along with the edit
 * (spec §5.1). Rolling JSON snapshots are taken after edits (at most one per [snapshotIntervalMs]) and before any
 * [reset]. At startup a database that can't be opened or decoded is moved aside and the newest snapshot restored.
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

    /** False after an unreadable database could not be moved aside: then nothing is written, so it isn't overwritten. */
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
     * the fitted positions, and those are saved with it, but only when the edit changes something. A transform that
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
            ensureLoaded()
            if (!writable || !takeSnapshot()) return@withContext false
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
    suspend fun snapshotNow(): Boolean = withContext(io) { takeSnapshot() }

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
                val base = if (commitFit && geometry != null) commitFitted(current, fit(current, geometry)) else current
                val next = transform(base, geometry)
                // An edit that changes nothing must not save a fitted layout either.
                if (diff(base, next).isEmpty) return@withContext current
                val changes = diff(current, next)
                withContext(NonCancellable) {
                    try {
                        store.write(changes)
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
        val loaded = try {
            store.read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Layout database unreadable; moving it aside and restoring the newest snapshot", e)
            recover()
        }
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

    private suspend fun recover(): Layout {
        val restored = try {
            snapshots.newest()
        } catch (e: Exception) {
            Log.e(TAG, "No readable snapshot", e)
            null
        } ?: Layout.EMPTY
        try {
            quarantinedTo = store.quarantine()
        } catch (e: Exception) {
            Log.e(TAG, "Could not move the unreadable database aside; not writing to it", e)
            writable = false
            return restored
        }
        try {
            store.replaceAll(restored)
        } catch (e: Exception) {
            Log.e(TAG, "Could not write the restored layout", e)
        }
        return restored
    }

    private fun scheduleSnapshot() {
        synchronized(snapshotLock) {
            if (pendingSnapshot?.isActive == true) return
            val now = clock()
            val wait = if (lastSnapshotAt == Long.MIN_VALUE) 0L else (lastSnapshotAt + snapshotIntervalMs - now).coerceAtLeast(0L)
            pendingSnapshot = scope.launch(io) {
                delay(wait)
                takeSnapshot()
            }
        }
    }

    private fun takeSnapshot(): Boolean {
        val layout = _layout.value ?: return false
        return try {
            snapshots.write(layout)
            synchronized(snapshotLock) { lastSnapshotAt = clock() }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Snapshot failed", e)
            false
        }
    }

    private companion object {
        const val TAG = "LayoutRepository"
        const val SNAPSHOT_INTERVAL_MS = 60_000L
    }
}
