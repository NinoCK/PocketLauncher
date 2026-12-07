package io.github.ninock.pocketlauncher.search

import android.app.ActivityOptions
import android.app.Application
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.sharing.LauncherStateContract
import io.github.ninock.pocketlauncher.core.sharing.SharedShortcut
import io.github.ninock.pocketlauncher.core.sharing.ShortcutSource
import io.github.ninock.pocketlauncher.core.sharing.isShared
import io.github.ninock.pocketlauncher.core.sharing.sharedLabels
import io.github.ninock.pocketlauncher.core.sharing.sharedShortcuts
import io.github.ninock.pocketlauncher.home.HomeRole
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * L5: what the launcher shares with PocketSearch, so its app results match the drawer
 * (`docs/contracts/pocketsearch-launcher-state.md`): the hidden apps, the renamed labels and the shortcuts of the apps
 * the drawer shows. Shared only while [Prefs.ShareWithPocketSearch] is on and the launcher is the home app (only the
 * home app may read and start shortcuts, and another launcher's drawer is what the user sees then).
 * [LauncherStateProvider] answers PocketSearch with it, and [ShortcutTrampolineActivity] opens the shortcuts.
 */
class LauncherStateSharing(
    private val app: Application,
    private val settings: SettingsStore,
    private val catalog: AppCatalog,
    private val scope: CoroutineScope,
) {
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val root: Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_CONTENT)
        .authority(LauncherStateContract.authority(app.packageName))
        .build()
    private val notifying = AtomicBoolean(false)

    /** Whether PocketSearch is answered now: the setting is on and the launcher is the home app. */
    suspend fun isSharing(): Boolean = settings.flow(Prefs.ShareWithPocketSearch).first() && HomeRole.isHeld(app)

    /** The hidden apps, as flattened `AppKey`s. */
    suspend fun hidden(): Set<String> = settings.flow(Prefs.HiddenApps).first()

    /** The renamed apps, the [hidden] ones left out. */
    suspend fun labels(hidden: Set<String>): Map<AppKey, String> = sharedLabels(settings.flow(Prefs.AppLabels).first(), hidden)

    /**
     * The shortcuts of the apps not [hidden], in the profiles the launcher shows: each app's manifest and own shortcuts
     * and those pinned on home. None for a locked profile.
     */
    @WorkerThread
    fun shortcuts(hidden: Set<String>): List<SharedShortcut> {
        val query = LauncherApps.ShortcutQuery().setQueryFlags(ALL_SHORTCUTS)
        val found = catalog.profiles().flatMap { profile -> query(query, profile.user).map { it.toShared(profile.serial) } }
        return sharedShortcuts(found, hidden)
    }

    /**
     * A PendingIntent that opens [packageName]'s shortcut [id] in the profile [userSerial] through
     * [ShortcutTrampolineActivity]; null when nothing is shared, or the shortcut is gone, disabled or its app hidden.
     * Immutable, so PocketSearch can't point it elsewhere, and on Android 14+ it doesn't lend PocketSearch the launcher's
     * own right to start activities from the background: PocketSearch, in front, sends it with its own.
     */
    suspend fun shortcutIntent(packageName: String, id: String, userSerial: Long): PendingIntent? {
        openable(packageName, id, userSerial) ?: return null
        val intent = ShortcutTrampolineActivity.intent(app, packageName, id, userSerial)
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_DENIED)
                .toBundle()
        } else {
            null
        }
        return PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT, options)
    }

    /**
     * Opens [packageName]'s shortcut [id] in the profile [userSerial] for [ShortcutTrampolineActivity], checked again
     * first (sharing may have stopped, or the app been hidden, since PocketSearch got the intent). False when it isn't
     * shared or can't be started.
     */
    suspend fun open(packageName: String, id: String, userSerial: Long, sourceBounds: Rect?, options: Bundle?): Boolean {
        openable(packageName, id, userSerial) ?: return false
        return withContext(Dispatchers.IO) { catalog.launchShortcut(packageName, id, userSerial, sourceBounds, options) }
    }

    /** The shortcut, when sharing is on, it exists and is enabled, and its app is shown; otherwise null. */
    private suspend fun openable(packageName: String, id: String, userSerial: Long): SharedShortcut? {
        if (!isSharing()) return null
        val hidden = hidden()
        val shortcut = withContext(Dispatchers.IO) { find(packageName, id, userSerial) } ?: return null
        return shortcut.takeIf { it.enabled && isShared(it, hidden) }
    }

    @WorkerThread
    private fun find(packageName: String, id: String, userSerial: Long): SharedShortcut? {
        val profile = catalog.profiles().firstOrNull { it.serial == userSerial } ?: return null
        val query = LauncherApps.ShortcutQuery().setPackage(packageName).setShortcutIds(listOf(id)).setQueryFlags(ALL_SHORTCUTS)
        return query(query, profile.user).firstOrNull { it.id == id }?.toShared(userSerial)
    }

    private fun query(query: LauncherApps.ShortcutQuery, user: UserHandle): List<ShortcutInfo> = try {
        launcherApps.getShortcuts(query, user).orEmpty()
    } catch (_: RuntimeException) {
        // SecurityException when not the home app; IllegalStateException while the profile is locked.
        emptyList()
    }

    /**
     * Starts telling PocketSearch when what it reads changes, once per process; the provider calls it on every use. One
     * notice on the provider's root URI for any change: the hidden apps, the labels, the setting, or (after
     * [LauncherStateContract.SHORTCUTS_SETTLE_MS]) an app's shortcuts. While nothing is shared, only the setting's own
     * changes are told.
     */
    fun notifyChanges() {
        if (!notifying.compareAndSet(false, true)) return
        scope.launch {
            var shared: Boolean? = null
            combine(settings.flow(Prefs.ShareWithPocketSearch), settings.flow(Prefs.HiddenApps), settings.flow(Prefs.AppLabels)) { on, _, _ -> on }
                .collect { on ->
                    // The first value is what PocketSearch read already.
                    val was = shared
                    shared = on
                    if (was != null && (on != was || (on && HomeRole.isHeld(app)))) changed()
                }
        }
        val shortcutChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        scope.launch {
            shortcutChanges.collectLatest {
                delay(LauncherStateContract.SHORTCUTS_SETTLE_MS)
                if (isSharing()) changed()
            }
        }
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
                shortcutChanges.tryEmit(Unit)
            }

            override fun onPackageRemoved(packageName: String, user: UserHandle) = Unit
            override fun onPackageAdded(packageName: String, user: UserHandle) = Unit
            override fun onPackageChanged(packageName: String, user: UserHandle) = Unit
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = Unit
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = Unit
        }, Handler(Looper.getMainLooper()))
    }

    private fun changed() {
        app.contentResolver.notifyChange(root, null)
    }

    private fun ShortcutInfo.toShared(userSerial: Long) = SharedShortcut(
        packageName = `package`,
        id = id,
        userSerial = userSerial,
        activityName = activity?.className,
        shortLabel = (shortLabel ?: longLabel ?: id).toString(),
        longLabel = longLabel?.toString(),
        enabled = isEnabled,
        source = when {
            isDeclaredInManifest -> ShortcutSource.MANIFEST
            isDynamic -> ShortcutSource.DYNAMIC
            else -> ShortcutSource.PINNED
        },
        rank = rank,
    )

    private companion object {
        const val ALL_SHORTCUTS = LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
    }
}
