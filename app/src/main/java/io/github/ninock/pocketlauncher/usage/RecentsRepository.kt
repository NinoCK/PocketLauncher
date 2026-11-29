package io.github.ninock.pocketlauncher.usage

import android.util.Log
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.usage.UsageEvent
import io.github.ninock.pocketlauncher.core.usage.recentApps
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Recently used apps: own launches merged with system usage events, limited to the drawer's column count.
 * [excluded] may do blocking package queries; it runs on [scope]'s background dispatcher, never the UI.
 */
class RecentsRepository(
    private val catalog: AppCatalog,
    private val log: LaunchLog,
    private val usage: SystemUsage,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val excluded: () -> Set<String>,
) {
    private val systemEvents = MutableStateFlow<List<UsageEvent>>(emptyList())

    /** Hidden apps never show here (spec §5.2): they are left out before the row is cut to its length. */
    val recents: StateFlow<List<AppKey>> = combine(
        log.records,
        systemEvents,
        catalog.state,
        settings.flow(Prefs.DrawerColumns),
        settings.flow(Prefs.HiddenApps),
    ) { own, system, state, columns, hidden ->
        recentApps(own, system, drawerApps(state.apps, hidden, emptyMap()), safeExcluded(), columns)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Each package's newest resume in the last week, and how far it has been read; only touched under [readLock]. */
    private val latestResumes = HashMap<String, Long>()
    private var readUntil = 0L
    private var lastReadAt = 0L
    private val readLock = Mutex()

    /**
     * Re-reads system usage; call when the drawer opens. Only the events since the last read are asked for (the
     * whole week once per process), kept as each package's newest resume, so a read is small and the flow emits only
     * when an app's place actually changed. Reads closer together than [MIN_READ_INTERVAL_MS] are skipped.
     */
    fun refreshSystem() {
        scope.launch(Dispatchers.IO) { readLock.withLock { readSystem() } }
    }

    private fun readSystem() {
        val now = System.currentTimeMillis()
        if (now - lastReadAt < MIN_READ_INTERVAL_MS) return
        lastReadAt = now
        systemEvents.value = try {
            if (usage.hasAccess()) {
                val windowStart = now - LOOKBACK_MILLIS
                val since = if (readUntil > windowStart) readUntil - READ_OVERLAP_MILLIS else windowStart
                usage.mergeLatestResumes(since, now, latestResumes)
                latestResumes.values.removeAll { it < windowStart }
                readUntil = now
                latestResumes.entries.sortedBy { it.key }.map { UsageEvent(it.key, it.value) }
            } else {
                forgetSystem()
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // e.g. SecurityException when access is revoked between the check and the query.
            Log.w(TAG, "System usage unavailable", e)
            forgetSystem()
            emptyList()
        }
    }

    private fun forgetSystem() {
        latestResumes.clear()
        readUntil = 0L
    }

    /** The recents flow must never die: a failing package query just means nothing extra is excluded. */
    private fun safeExcluded(): Set<String> = try {
        excluded()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Exclusion lookup failed", e)
        emptySet()
    }

    private companion object {
        const val TAG = "Recents"
        const val LOOKBACK_MILLIS = 7L * 24 * 60 * 60 * 1000

        /** Events reach the usage service a little late: each read starts this much before the last one ended. */
        const val READ_OVERLAP_MILLIS = 60_000L
        const val MIN_READ_INTERVAL_MS = 2_000L
    }
}
