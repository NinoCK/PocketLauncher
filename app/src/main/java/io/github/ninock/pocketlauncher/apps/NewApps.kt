package io.github.ninock.pocketlauncher.apps

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.InstalledApp
import io.github.ninock.pocketlauncher.core.apps.KnownPackages
import io.github.ninock.pocketlauncher.core.apps.NewAppsScan
import io.github.ninock.pocketlauncher.core.apps.newMarked
import io.github.ninock.pocketlauncher.core.apps.scanForNewApps
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * What the launcher has seen of the installed packages, kept between runs (L9): the packages it has listed, when it
 * last compared, and the new apps not opened yet (the drawer's "new" mark). It decides nothing itself: the rules are
 * `:core`'s [scanForNewApps] and [newMarked]; this stores their state in the usage store (not the settings: it is
 * bookkeeping, not a choice) and reads the install times from the [catalog]. Every change is one atomic store edit.
 */
class NewApps(
    private val dataStore: DataStore<Preferences>,
    private val catalog: AppCatalog,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val seenKey = stringPreferencesKey("new_apps_seen")
    private val freshKey = stringPreferencesKey("new_apps_fresh")
    private val scannedKey = longPreferencesKey("new_apps_scanned_at")

    /** Compares [apps], the catalog's listing, with what was seen, stores the result, and returns what arrived. */
    suspend fun compare(apps: List<AppEntry>): NewAppsScan? {
        val installed = apps.map { InstalledApp(it.key, catalog.firstInstallMillis(it.key), it.archived) }
        var scan: NewAppsScan? = null
        change { previous -> scanForNewApps(previous, installed, clock()).also { scan = it }.known }
        return scan
    }

    /** The packages seen, none of them listed in [listed]: candidates for "uninstalled while the launcher wasn't running". */
    suspend fun unlisted(listed: Set<PackageUser>): Set<PackageUser> = (read(dataStore.data.first())?.seen ?: emptySet()) - listed

    /** [pkg] is confirmed uninstalled: installing it again later is new. */
    suspend fun forget(pkg: PackageUser) = change { it?.forgetting(pkg) }

    /** [pkg] was opened from the launcher: its "new" mark goes. */
    suspend fun opened(pkg: PackageUser) = change { it?.opened(pkg) }

    /**
     * The packages marked "new", followed live; worked out again whenever [recheck] emits (marks run out with time,
     * not with an event).
     */
    fun marked(recheck: Flow<*>): Flow<Set<PackageUser>> =
        combine(dataStore.data.map { read(it)?.fresh.orEmpty() }.distinctUntilChanged(), recheck) { fresh, _ -> newMarked(fresh, clock()) }
            .distinctUntilChanged()

    private suspend fun change(transform: (KnownPackages?) -> KnownPackages?) {
        try {
            dataStore.edit { prefs ->
                val known = transform(read(prefs)) ?: return@edit
                prefs[seenKey] = known.seen.joinToString("\n") { "${it.userSerial}:${it.packageName}" }
                prefs[freshKey] = known.fresh.entries.joinToString("\n") { "${it.key.userSerial}:${it.key.packageName}\t${it.value}" }
                prefs[scannedKey] = known.scannedAtMillis
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Bookkeeping only: a failed write costs a missed icon or mark, never more.
            Log.w(TAG, "New apps not stored", e)
        }
    }

    /** The stored state; null before the first comparison (and for a store that doesn't read). */
    private fun read(prefs: Preferences): KnownPackages? {
        val scanned = prefs[scannedKey] ?: return null
        val seen = prefs[seenKey].orEmpty().lineSequence().mapNotNull(::parsePackage).toSet()
        val fresh = prefs[freshKey].orEmpty().lineSequence().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            val pkg = parsePackage(line.substring(0, tab.coerceAtLeast(0))) ?: return@mapNotNull null
            val at = line.substring(tab + 1).toLongOrNull() ?: return@mapNotNull null
            pkg to at
        }.toMap()
        return KnownPackages(seen, scanned, fresh)
    }

    private fun parsePackage(text: String): PackageUser? {
        val colon = text.indexOf(':')
        if (colon < 0) return null
        val serial = text.substring(0, colon).toLongOrNull() ?: return null
        return text.substring(colon + 1).takeIf { it.isNotEmpty() }?.let { PackageUser(it, serial) }
    }

    private companion object {
        const val TAG = "NewApps"
    }
}
