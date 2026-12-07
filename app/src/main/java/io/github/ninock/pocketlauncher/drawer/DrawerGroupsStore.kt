package io.github.ninock.pocketlauncher.drawer

import android.util.Log
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.apps.PackageRemoval
import io.github.ninock.pocketlauncher.core.drawer.DrawerGroups
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The drawer's custom tabs and folders (L11), stored in [Prefs.DrawerGroups] as `:core`'s [DrawerGroups.encode] writes
 * them: home changes the folders here, and the settings screen the tabs, on the same setting. An app confirmed
 * uninstalled is taken out of them ([removeUninstalled]), as it goes and at startup for those missed while the launcher
 * wasn't running ([reconcileUninstalled]); an app that is only away for a moment (an update, a paused profile) stays,
 * and the drawer just doesn't show it meanwhile.
 */
class DrawerGroupsStore(private val settings: SettingsStore) {
    /** The groups as stored, read by [DrawerGroups.decode]'s rules. */
    val groups: Flow<DrawerGroups> = settings.flow(Prefs.DrawerGroups).map { DrawerGroups.decode(it) }.distinctUntilChanged()

    /**
     * Changes the stored groups with [change], read and written in one transaction (nothing is written when it changes
     * nothing). False when it couldn't be saved.
     */
    suspend fun edit(change: (DrawerGroups) -> DrawerGroups): Boolean = settings.update(Prefs.DrawerGroups) { stored ->
        val before = DrawerGroups.decode(stored)
        val after = change(before)
        if (after == before) stored else after.encode()
    }

    /** Takes [packageName]'s apps in profile [userSerial] out of the tabs and folders: it was uninstalled. */
    suspend fun removeUninstalled(packageName: String, userSerial: Long) {
        if (!edit { it.withoutPackage(packageName, userSerial) }) Log.w(TAG, "Uninstalled $packageName not taken out of the drawer's groups")
    }

    /**
     * Startup reconciliation, as for home's items (spec §6.4): once the catalog has loaded, each package the tabs and
     * folders name that the scan didn't list is checked for its own profile, and only a confirmed uninstall takes it out.
     */
    suspend fun reconcileUninstalled(catalog: AppCatalog) {
        val listed = catalog.state.first { it.loaded }.apps.mapTo(HashSet()) { PackageRemoval(it.key.packageName, it.key.userSerial) }
        val stored = groups.first()
        val named = (stored.tabs.flatMap { it.apps } + stored.folders.flatMap { it.apps })
            .mapTo(HashSet()) { PackageRemoval(it.packageName, it.userSerial) }
        val candidates = named - listed
        if (candidates.isEmpty()) return
        val gone = withContext(Dispatchers.IO) { catalog.confirmUninstalled(candidates) }
        gone.forEach { removeUninstalled(it.packageName, it.userSerial) }
    }

    private companion object {
        const val TAG = "DrawerGroups"
    }
}
