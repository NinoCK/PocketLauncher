package io.github.ninock.pocketlauncher.apps

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.drawer.DrawerTab
import io.github.ninock.pocketlauncher.core.search.ShortcutEntry
import io.github.ninock.pocketlauncher.core.search.ShortcutIndex
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The app shortcuts built-in search finds (L10): the manifest and dynamic shortcuts of the apps it is given, read
 * through [Shortcuts] and kept per package until that package's shortcuts or the package itself change, so a new list
 * after a drawer change only asks the system about the packages that changed. Only the default home app may read
 * shortcuts; otherwise [entries] is empty.
 *
 * [entries] makes binder calls: call it off the main thread. [changes] moves on every change that may have made the
 * last list stale; collect it to read again.
 */
class SearchShortcuts(context: Context, private val shortcuts: Shortcuts) {
    /** What the cache keeps of a shortcut: enough to build its [ShortcutEntry] for whichever app it belongs to. */
    private class Found(val id: String, val shortLabel: String, val longLabel: String?, val activity: String?)

    private val found = ConcurrentHashMap<Pair<String, Long>, List<Found>>()
    private val _changes = MutableStateFlow(0)

    /** A counter that goes up whenever the shortcuts of some package may have changed. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    init {
        val launcherApps = context.applicationContext.getSystemService(LauncherApps::class.java)
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) = forget(packageName)
            override fun onPackageRemoved(packageName: String, user: UserHandle) = forget(packageName)
            override fun onPackageAdded(packageName: String, user: UserHandle) = forget(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = forget(packageName)
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = forget(*packageNames)
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = forget(*packageNames)
        }, Handler(Looper.getMainLooper()))
    }

    private fun forget(vararg packageNames: String) {
        found.keys.removeAll { it.first in packageNames }
        _changes.update { it + 1 }
    }

    /**
     * The shortcuts of [apps], each tied to the app it belongs to: the app of the activity a manifest shortcut names,
     * else the first of the package's apps. Apps that can't start a shortcut (suspended, archived) have none. Enabled
     * shortcuts with a label only, each once.
     */
    @WorkerThread
    fun entries(apps: List<AppEntry>): List<ShortcutEntry> {
        if (!shortcuts.available()) return emptyList()
        val out = ArrayList<ShortcutEntry>()
        apps.filter { !it.suspended && !it.archived }.groupBy { it.key.packageName to it.key.userSerial }.forEach { (id, group) ->
            val (packageName, userSerial) = id
            for (shortcut in foundFor(packageName, userSerial)) {
                val app = group.firstOrNull { it.key.activityName == shortcut.activity } ?: group.first()
                out += ShortcutEntry(packageName, shortcut.id, userSerial, shortcut.shortLabel, shortcut.longLabel, app.key, app.profile)
            }
        }
        return out
    }

    private fun foundFor(packageName: String, userSerial: Long): List<Found> {
        found[packageName to userSerial]?.let { return it }
        val infos = shortcuts.forPackage(packageName, userSerial) ?: return emptyList()
        val list = infos
            .filter { it.isEnabled }
            .sortedWith(compareBy<ShortcutInfo>({ if (it.isDeclaredInManifest) 0 else 1 }, { it.rank }))
            .distinctBy { it.id }
            .mapNotNull { info ->
                val short = info.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                val long = info.longLabel?.toString()?.takeIf { it.isNotBlank() }
                val label = short ?: long ?: return@mapNotNull null
                Found(info.id, label, long.takeIf { short != null }, info.activity?.className)
            }
        found[packageName to userSerial] = list
        return list
    }
}

/**
 * [SearchShortcuts]' list indexed for search once per change (off the main thread): [all] for the search layer, and
 * [personal] and [work] for the drawer's tabs, as [io.github.ninock.pocketlauncher.home.SearchIndex] does for apps.
 */
class ShortcutSearchIndex(entries: List<ShortcutEntry>) {
    val all = ShortcutIndex(entries)
    private val personal = ShortcutIndex(entries.filter { it.profile == ProfileKind.PERSONAL })
    private val work = ShortcutIndex(entries.filter { it.profile == ProfileKind.WORK })

    fun forTab(tab: DrawerTab): ShortcutIndex = if (tab == DrawerTab.WORK) work else personal
}
