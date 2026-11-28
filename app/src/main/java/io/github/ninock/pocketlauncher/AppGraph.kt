package io.github.ninock.pocketlauncher

import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.datastore.preferences.preferencesDataStore
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.layout.removePackage
import io.github.ninock.pocketlauncher.data.FirstRunLayout
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.data.LayoutSnapshots
import io.github.ninock.pocketlauncher.data.RoomLayoutStore
import io.github.ninock.pocketlauncher.home.GridArea
import io.github.ninock.pocketlauncher.icons.IconCache
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import io.github.ninock.pocketlauncher.search.PocketSearch
import io.github.ninock.pocketlauncher.ui.theme.ThemeSettings
import io.github.ninock.pocketlauncher.usage.LaunchLog
import io.github.ninock.pocketlauncher.usage.RecentsRepository
import io.github.ninock.pocketlauncher.usage.SystemUsage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private val Application.settingsDataStore by preferencesDataStore("settings")
private val Application.usageDataStore by preferencesDataStore("usage")

/** Hand-wired singletons shared by the launcher UI. */
class AppGraph(val app: Application) {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val catalog: AppCatalog by lazy {
        AppCatalog(app, scope).also { catalog ->
            // An item goes only when its app is confirmed uninstalled for that profile (spec §6.4).
            scope.launch {
                catalog.packageRemovals.collect { removal ->
                    layout.editStored { removePackage(it, removal.packageName, removal.userSerial) }
                }
            }
        }
    }
    val icons: IconCache by lazy {
        IconCache(app, catalog).also { cache ->
            scope.launch { catalog.packageChanges.collect { cache.evict(it) } }
        }
    }
    val settings: SettingsStore by lazy { SettingsStore(app.settingsDataStore) }

    /** The theme settings, shared by every window and followed live; null until they have loaded. */
    val theme: StateFlow<ThemeSettings?> by lazy {
        combine(settings.flow(Prefs.ThemeMode), settings.flow(Prefs.DynamicColor), ::ThemeSettings)
            .stateIn(scope, SharingStarted.Eagerly, null)
    }

    /**
     * The space home last measured for its grid, kept so the settings screen's preview resolves Auto columns and rows
     * exactly as home does. Null until home has measured itself in this process.
     */
    val homeArea = MutableStateFlow<GridArea?>(null)
    val launchLog: LaunchLog by lazy { LaunchLog(app.usageDataStore) }
    val systemUsage: SystemUsage by lazy { SystemUsage(app) }
    val recents: RecentsRepository by lazy {
        RecentsRepository(catalog, launchLog, systemUsage, settings, scope) {
            setOf(app.packageName) + packagesResolving(PocketSearch.ACTION_SEARCH)
        }
    }

    /** The home layout and its single writer. */
    val layout: LayoutRepository by lazy {
        LayoutRepository(RoomLayoutStore(app), LayoutSnapshots({ File(app.filesDir, "layout-snapshots") }), scope)
    }

    /** Builds the first-run layout; also what a "reset home layout" rebuilds. */
    val firstRun: FirstRunLayout by lazy { FirstRunLayout(app, catalog, layout) }

    private val seeding = AtomicBoolean(false)

    /** Stores the first-run layout once the home grid is known, if the layout is empty. Safe to call repeatedly. */
    fun seedLayoutIfEmpty() {
        if (seeding.compareAndSet(false, true)) scope.launch { firstRun.seedIfEmpty() }
    }

    /** Packages with an activity for [action]; empty if the query fails, so callers keep at least the own package. */
    private fun packagesResolving(action: String): Set<String> = try {
        app.packageManager.queryIntentActivities(Intent(action), 0)
            .mapTo(HashSet()) { it.activityInfo.packageName }
    } catch (e: Exception) {
        Log.w("Recents", "Package query failed", e)
        emptySet()
    }
}
