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

    /** Re-reads system usage; call when the drawer opens. */
    fun refreshSystem() {
        scope.launch(Dispatchers.IO) {
            systemEvents.value = try {
                if (usage.hasAccess()) usage.recentEvents(System.currentTimeMillis() - LOOKBACK_MILLIS) else emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // e.g. SecurityException when access is revoked between the check and the query.
                Log.w(TAG, "System usage unavailable", e)
                emptyList()
            }
        }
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
    }
}
