package io.github.ninock.pocketlauncher.apps

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.shortcuts.PinChange
import io.github.ninock.pocketlauncher.core.shortcuts.mergePinned
import java.util.concurrent.ConcurrentHashMap

/**
 * One of an app's shortcuts, as its long-press menu lists it. [info] is kept for rendering the icon off the main
 * thread; the rest is what the menu shows and what placing it on home stores.
 */
@Immutable
class AppShortcut(
    val packageName: String,
    val id: String,
    val userSerial: Long,
    val label: String,
    val enabled: Boolean,
    val info: ShortcutInfo,
)

/** Applies pin changes to the system's pinned shortcuts ([Shortcuts]; a fake in tests). Blocking: call it on IO. */
fun interface ShortcutPinner {
    fun apply(changes: List<PinChange>)
}

/**
 * App shortcuts (spec §6.4) through `LauncherApps`: an app's dynamic and manifest shortcuts for its long-press menu,
 * and keeping the launcher's pinned shortcuts in step with the shortcut items on home. Only the default home app may
 * read or pin shortcuts; otherwise every call quietly returns nothing.
 *
 * Every call makes binder calls: call them off the main thread.
 */
class Shortcuts(context: Context) : ShortcutPinner {
    private val launcherApps = context.applicationContext.getSystemService(LauncherApps::class.java)
    private val userManager = context.applicationContext.getSystemService(UserManager::class.java)

    /**
     * The menus' shortcut lists by app, so a long press shows its menu whole on the first frame (the menu still reads
     * them again, in the background). Only lists with shortcuts are kept, and a package's go when its shortcuts or the
     * package change.
     */
    private val menuCache = ConcurrentHashMap<AppKey, List<AppShortcut>>()

    init {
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
        menuCache.keys.removeAll { it.packageName in packageNames }
    }

    /** [forApp]'s last list for [key] when it had shortcuts and nothing changed since; no binder call. */
    fun cachedForApp(key: AppKey): List<AppShortcut>? = menuCache[key]

    /** True while this app may read and pin shortcuts (it is the default home app). */
    @WorkerThread
    fun available(): Boolean = try {
        launcherApps.hasShortcutHostPermission()
    } catch (_: IllegalStateException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /**
     * [key]'s shortcuts for its menu: the activity's manifest shortcuts, then its dynamic ones, each in the app's own
     * rank order, at most [MAX_IN_MENU]. Empty when the profile is locked or this app isn't the default home app.
     */
    @WorkerThread
    fun forApp(key: AppKey): List<AppShortcut> {
        val user = userManager.getUserForSerialNumber(key.userSerial) ?: return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(key.packageName)
            .setActivity(ComponentName(key.packageName, key.activityName))
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        val found = query(query, user) ?: return emptyList()
        val list = found
            .sortedWith(compareBy<ShortcutInfo>({ if (it.isDeclaredInManifest) 0 else 1 }, { it.rank }))
            .take(MAX_IN_MENU)
            .map { info ->
                AppShortcut(
                    packageName = info.`package`,
                    id = info.id,
                    userSerial = key.userSerial,
                    label = (info.shortLabel ?: info.longLabel ?: info.id).toString(),
                    enabled = info.isEnabled,
                    info = info,
                )
            }
        if (list.isNotEmpty()) menuCache[key] = list else menuCache.remove(key)
        return list
    }

    /**
     * Every manifest and dynamic shortcut of [packageName] in profile [userSerial], whichever of its activities they
     * belong to (the search index's query, L10); not cached. Null when they can't be read: a locked profile, or this
     * app is not the default home app.
     */
    @WorkerThread
    fun forPackage(packageName: String, userSerial: Long): List<ShortcutInfo>? {
        val user = userManager.getUserForSerialNumber(userSerial) ?: return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(packageName)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        return query(query, user)
    }

    /**
     * Pins and unpins as [changes] say. `pinShortcuts` replaces the launcher's whole pinned list for a package, so
     * each change is merged into the list the system holds now: other pinned shortcuts are never dropped.
     */
    @WorkerThread
    override fun apply(changes: List<PinChange>) {
        for (change in changes) {
            val user = userManager.getUserForSerialNumber(change.userSerial) ?: continue
            val pinned = LauncherApps.ShortcutQuery()
                .setPackage(change.packageName)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            val existing = query(pinned, user)?.map { it.id } ?: continue
            val next = mergePinned(existing, change)
            if (next == existing) continue
            try {
                launcherApps.pinShortcuts(change.packageName, next, user)
            } catch (e: RuntimeException) {
                // Not the home app any more, a locked profile, or the app went away: nothing to keep in step.
                Log.w(TAG, "Could not update the pinned shortcuts of ${change.packageName}", e)
            }
        }
    }

    /**
     * L3: the shortcuts of [packageName] in the profile [userSerial] this launcher may pin, by id, with their labels:
     * its dynamic and manifest shortcuts, those it already pins, and (Android 11+) cached long-lived ones, disabled ones
     * left out. A shortcut pinned only by another launcher isn't among them: the system lets a launcher pin only these.
     * Empty when the profile is gone or locked, or this app isn't the default home app.
     */
    @WorkerThread
    fun pinnable(packageName: String, userSerial: Long): Map<String, String> {
        val user = userManager.getUserForSerialNumber(userSerial) ?: return emptyMap()
        var flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) flags = flags or LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED
        val found = query(LauncherApps.ShortcutQuery().setPackage(packageName).setQueryFlags(flags), user) ?: return emptyMap()
        return found.filter { it.isEnabled }.associate { info -> info.id to (info.shortLabel ?: info.longLabel ?: "").toString() }
    }

    private fun query(query: LauncherApps.ShortcutQuery, user: android.os.UserHandle): List<ShortcutInfo>? = try {
        launcherApps.getShortcuts(query, user)
    } catch (e: RuntimeException) {
        // SecurityException when not the default home app; IllegalStateException while the profile is locked.
        Log.w(TAG, "Shortcuts unavailable", e)
        null
    }

    companion object {
        private const val TAG = "Shortcuts"

        /** The most shortcuts a menu lists. */
        const val MAX_IN_MENU = 4
    }
}
