package io.github.ninock.pocketlauncher

import android.app.Application
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.icons.IconCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Hand-wired singletons shared by the launcher UI. */
class AppGraph(val app: Application) {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val catalog: AppCatalog by lazy { AppCatalog(app, scope) }
    val icons: IconCache by lazy {
        IconCache(app, catalog).also { cache ->
            scope.launch { catalog.packageChanges.collect { cache.evict(it) } }
        }
    }
}
