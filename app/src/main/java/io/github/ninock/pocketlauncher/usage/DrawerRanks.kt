package io.github.ninock.pocketlauncher.usage

import android.util.Log
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drawer.AppRanks
import io.github.ninock.pocketlauncher.core.drawer.DrawerSort
import io.github.ninock.pocketlauncher.core.usage.ForegroundTally
import io.github.ninock.pocketlauncher.core.usage.launchCounts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What the drawer's sorts other than A to Z go by (L11, Settings › Drawer › Sort), each worked out only while its sort
 * is the one chosen ([ranks]):
 * - **Most used** counts the launches in the [LaunchLog] and, with usage access, how many times the system saw each
 *   app come to the front in the last week (`:core`'s [launchCounts] and [ForegroundTally]). The system's events are
 *   read as the recents row reads them ([RecentsRepository]): when asked ([refresh], as home comes back), only those
 *   since the last read (the whole week once per process), and never closer together than [MIN_READ_INTERVAL_MS].
 * - **Recently installed** asks the system for each app's first install time, off the main thread, whenever the apps
 *   change.
 */
class DrawerRanks(
    private val catalog: AppCatalog,
    private val log: LaunchLog,
    private val usage: SystemUsage,
    private val scope: CoroutineScope,
    ownPackage: String,
) {
    private val systemCounts = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Whether Most used is being followed now; the system's events are read only then. */
    @Volatile
    private var counting = false

    /** The arrivals of the last week, how far the events have been read, and when; only touched under [readLock]. */
    private val tally = ForegroundTally(ownPackage)
    private var readUntil = 0L
    private var lastReadAt = 0L
    private val readLock = Mutex()

    /** The ranks [sort] needs, followed live; nothing to rank by in A to Z. */
    fun ranks(sort: DrawerSort): Flow<AppRanks> = when (sort) {
        DrawerSort.ALPHABETICAL -> flowOf(AppRanks())
        DrawerSort.MOST_USED -> combine(log.records, systemCounts, catalog.state) { own, system, state ->
            AppRanks(launches = launchCounts(own, system, state.apps))
        }
            .onStart {
                counting = true
                refresh()
            }
            .onCompletion { counting = false }
        DrawerSort.RECENTLY_INSTALLED -> catalog.state.map { state -> AppRanks(installedAt = installTimes(state.apps)) }.flowOn(Dispatchers.IO)
    }

    /** Reads the system's usage again for Most used, if it is the sort followed now (see [ranks]). */
    fun refresh() {
        if (counting) scope.launch(Dispatchers.IO) { readLock.withLock { readSystem() } }
    }

    private fun readSystem() {
        val now = System.currentTimeMillis()
        if (now - lastReadAt < MIN_READ_INTERVAL_MS) return
        lastReadAt = now
        systemCounts.value = try {
            if (usage.hasAccess()) {
                val windowStart = now - LOOKBACK_MILLIS
                val since = if (readUntil > windowStart) readUntil - READ_OVERLAP_MILLIS else windowStart
                usage.forEachResume(since, now, tally::onResume)
                tally.forgetBefore(windowStart)
                readUntil = now
                tally.counts()
            } else {
                forgetSystem()
                emptyMap()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // e.g. SecurityException when access is revoked between the check and the query.
            Log.w(TAG, "System usage unavailable", e)
            forgetSystem()
            emptyMap()
        }
    }

    private fun forgetSystem() {
        tally.clear()
        readUntil = 0L
    }

    /** Each app's first install time, when the system knows it (a binder call per app: off the main thread). */
    private fun installTimes(apps: List<AppEntry>): Map<AppKey, Long> {
        val times = HashMap<AppKey, Long>()
        for (app in apps) {
            val at = try {
                catalog.activityInfo(app.key)?.firstInstallTime
            } catch (e: RuntimeException) {
                Log.w(TAG, "No install time for ${app.key.packageName}", e)
                null
            }
            if (at != null && at > 0L) times[app.key] = at
        }
        return times
    }

    private companion object {
        const val TAG = "DrawerRanks"
        const val LOOKBACK_MILLIS = 7L * 24 * 60 * 60 * 1000

        /** Events reach the usage service a little late: each read starts this much before the last one ended. */
        const val READ_OVERLAP_MILLIS = 60_000L
        const val MIN_READ_INTERVAL_MS = 2_000L
    }
}
