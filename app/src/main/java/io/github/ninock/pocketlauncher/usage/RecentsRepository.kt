package io.github.ninock.pocketlauncher.usage

import android.util.Log
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.drawer.TopRowMode
import io.github.ninock.pocketlauncher.core.usage.SystemResumes
import io.github.ninock.pocketlauncher.core.usage.UsageEvent
import io.github.ninock.pocketlauncher.core.usage.recentApps
import io.github.ninock.pocketlauncher.core.usage.suggestedApps
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The drawer's top row: recently used apps (own launches merged with system usage events) or the apps suggested for
 * now (decision L12), limited to the drawer's column count. All of it stays in memory and on the phone: the system's
 * events are kept for a week at most, as [SystemResumes] bounds them, and the launch log is capped by its own size.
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

    /** Every system resume of the week and when they were read: each drawer opening reads, so the row follows the day. */
    private class ReadResumes(val events: List<UsageEvent>, val readAtMillis: Long)

    private val systemResumes = MutableStateFlow(ReadResumes(emptyList(), System.currentTimeMillis()))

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

    /** The apps predicted for the time of the last system read by [suggestedApps], hidden apps left out like in [recents]. */
    private val suggested: StateFlow<List<AppKey>> = combine(
        log.records,
        systemResumes,
        catalog.state,
        settings.flow(Prefs.DrawerColumns),
        settings.flow(Prefs.HiddenApps),
    ) { own, system, state, columns, hidden ->
        val clock = Clock.fixed(Instant.ofEpochMilli(system.readAtMillis), ZoneId.systemDefault())
        suggestedApps(own, system.events, drawerApps(state.apps, hidden, emptyMap()), safeExcluded(), clock, columns)
    }.stateIn(scope, SharingStarted.WhileSubscribed(SUGGESTED_STOP_TIMEOUT_MS), emptyList())

    /** What the drawer's top row shows: [recents], the suggestions, or nothing, by Settings › Drawer › Top row. */
    val topRow: StateFlow<List<AppKey>> = settings.flow(Prefs.DrawerTopRow).flatMapLatest { mode ->
        when (mode) {
            TopRowMode.RECENT -> recents
            TopRowMode.SUGGESTED -> suggested
            TopRowMode.OFF -> flowOf(emptyList())
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** What the built-in search lists before anything is typed: the suggestions when they are chosen, else [recents]. */
    val searchRow: StateFlow<List<AppKey>> = settings.flow(Prefs.DrawerTopRow).flatMapLatest { mode ->
        if (mode == TopRowMode.SUGGESTED) suggested else recents
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The system's resumes of the last week, and how far they have been read; only touched under [readLock]. */
    private val resumes = SystemResumes()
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
        val latest = try {
            if (usage.hasAccess()) {
                val windowStart = now - SystemResumes.LOOKBACK_MILLIS
                val since = if (readUntil > windowStart) readUntil - READ_OVERLAP_MILLIS else windowStart
                usage.collectResumes(since, now, resumes)
                resumes.prune(now)
                readUntil = now
                resumes.latestPerPackage()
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
        systemEvents.value = latest
        systemResumes.value = ReadResumes(resumes.all(), now)
    }

    private fun forgetSystem() {
        resumes.clear()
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
        const val SUGGESTED_STOP_TIMEOUT_MS = 5_000L

        /** Events reach the usage service a little late: each read starts this much before the last one ended. */
        const val READ_OVERLAP_MILLIS = 60_000L
        const val MIN_READ_INTERVAL_MS = 2_000L
    }
}
