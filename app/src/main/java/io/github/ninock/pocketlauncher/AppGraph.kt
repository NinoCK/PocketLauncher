package io.github.ninock.pocketlauncher

import android.app.Application
import android.content.Intent
import androidx.datastore.preferences.preferencesDataStore
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.icons.IconCache
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import io.github.ninock.pocketlauncher.usage.LaunchLog
import io.github.ninock.pocketlauncher.usage.RecentsRepository
import io.github.ninock.pocketlauncher.usage.SystemUsage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val Application.settingsDataStore by preferencesDataStore("settings")
private val Application.usageDataStore by preferencesDataStore("usage")

/** Hand-wired singletons shared by the launcher UI. */
class AppGraph(val app: Application) {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val catalog: AppCatalog by lazy { AppCatalog(app, scope) }
    val icons: IconCache by lazy {
        IconCache(app, catalog).also { cache ->
            scope.launch { catalog.packageChanges.collect { cache.evict(it) } }
        }
    }
    val settings: SettingsStore by lazy { SettingsStore(app.settingsDataStore) }
    val launchLog: LaunchLog by lazy { LaunchLog(app.usageDataStore) }
    val systemUsage: SystemUsage by lazy { SystemUsage(app) }
    val recents: RecentsRepository by lazy {
        RecentsRepository(catalog, launchLog, systemUsage, settings, scope) {
            setOf(app.packageName) + packagesResolving("com.fastsearch.action.SEARCH")
        }
    }

    private fun packagesResolving(action: String): Set<String> =
        app.packageManager.queryIntentActivities(Intent(action), 0)
            .mapTo(HashSet()) { it.activityInfo.packageName }
}
