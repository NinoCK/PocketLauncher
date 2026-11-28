package io.github.ninock.pocketlauncher.apps

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.UserManager
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.shortcuts.PinChange
import io.github.ninock.pocketlauncher.core.shortcuts.mergePinned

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
        return found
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
