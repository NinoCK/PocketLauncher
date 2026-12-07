package io.github.ninock.pocketlauncher.apps

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherUserInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import androidx.core.content.ContextCompat
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.PrivateSpace
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

data class WorkProfileState(val userSerial: Long, val paused: Boolean)

/**
 * What the last scan found. [privateSpace] is Android 15's private space when this launcher may see it (L15); its apps
 * are never among [apps], which the drawer's tabs, search, recents and home read.
 */
data class CatalogState(
    val loaded: Boolean,
    val apps: List<AppEntry>,
    val work: WorkProfileState?,
    val privateSpace: PrivateSpace? = null,
)

/** The outcome of [AppCatalog.setWorkPaused]. */
enum class WorkToggleResult {
    /** The profile was paused or resumed. */
    OK,

    /** The system is showing the work challenge; the profile resumes once the user unlocks it. */
    CREDENTIALS_PENDING,

    /** Refused: only the foreground default home app may pause the work profile. */
    NOT_ALLOWED,

    /** There is no work profile (any more). */
    GONE,
}

/** A profile the launcher shows ([AppCatalog.profiles]): its handle, serial number and kind. */
data class CatalogProfile(val user: UserHandle, val serial: Long, val kind: ProfileKind)

/** [packageName] was really uninstalled for the profile with serial [userSerial] (not updated, disabled or paused). */
data class PackageRemoval(val packageName: String, val userSerial: Long)

/**
 * Launchable apps across profiles, kept current by one coalescing rescan loop.
 *
 * Every public member is safe to call from any thread: state lives in atomic holders and flows, and the system
 * services it calls are thread-safe. Calls marked [WorkerThread] make binder calls and belong off the main thread.
 */
class AppCatalog(context: Context, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)

    private val _state = MutableStateFlow(CatalogState(loaded = false, apps = emptyList(), work = null))
    val state: StateFlow<CatalogState> = _state.asStateFlow()

    private val _packageChanges = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** Package names whose apps changed, announced once a scan has published the change. */
    val packageChanges: SharedFlow<String> = _packageChanges.asSharedFlow()

    private val removals = Channel<PackageRemoval>(Channel.UNLIMITED)

    /**
     * Confirmed uninstalls (spec §6.4): an `onPackageRemoved` callback, then a check that the package is no longer
     * installed for that profile. Updates, disabling, suspending, archiving and paused profiles never appear here.
     * Single consumer: events are buffered until collected, so none is lost before the layout store subscribes.
     */
    val packageRemovals: Flow<PackageRemoval> = removals.receiveAsFlow()

    private val infos = AtomicReference<Map<AppKey, LauncherActivityInfo>>(emptyMap())
    /** Package names changed but not yet announced; announced only once a scan has published them. */
    private val pendingChanges = ConcurrentHashMap.newKeySet<String>()
    private val rescanRequests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (ignored in rescanRequests) {
                // Only names pending before this scan starts are covered by it.
                val covered = ArrayList<String>()
                val iterator = pendingChanges.iterator()
                while (iterator.hasNext()) covered += iterator.next().also { iterator.remove() }
                try {
                    scan()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Rescan failed; keeping previous state", e)
                    if (!_state.value.loaded) _state.value = _state.value.copy(loaded = true)
                }
                // Suspends while a slow collector catches up, so no change is dropped.
                for (name in covered) _packageChanges.emit(name)
            }
        }
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                changed(packageName)
                confirmRemoval(packageName, user)
            }
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
                changed(*packageNames)
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
                changed(*packageNames)
            override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) =
                changed(*packageNames)
            override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) =
                changed(*packageNames)
            // L15: Android 16 tells launchers when "Hide private space when it's locked" changes.
            override fun onUserConfigChanged(info: LauncherUserInfo) = requestRescan()
        }, Handler(Looper.getMainLooper()))
        val profileReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = requestRescan()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            // L15: the private space locking, unlocking, appearing or going (only ever sent to registered receivers).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                addAction(Intent.ACTION_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
                addAction(Intent.ACTION_PROFILE_ADDED)
                addAction(Intent.ACTION_PROFILE_REMOVED)
            }
        }
        ContextCompat.registerReceiver(appContext, profileReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        // A new language renames the apps: every label is read again (the drawer sorts them for the new language).
        val localeReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = requestRescan()
        }
        ContextCompat.registerReceiver(appContext, localeReceiver, IntentFilter(Intent.ACTION_LOCALE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        requestRescan()
    }

    @AnyThread
    fun activityInfo(key: AppKey): LauncherActivityInfo? = infos.get()[key]

    /**
     * When [key]'s package was first installed, or null when the system can't say. Only the launcher's own profile's
     * time is trusted: `LauncherActivityInfo.getFirstInstallTime` asks the launcher's own user's package manager, so
     * for the work profile it finds nothing, or the personal copy's time. Reads the cached scan.
     */
    @AnyThread
    fun firstInstallMillis(key: AppKey): Long? {
        val info = infos.get()[key] ?: return null
        if (info.user != Process.myUserHandle()) return null
        return info.firstInstallTime.takeIf { it > 0 }
    }

    @AnyThread
    fun requestRescan() {
        rescanRequests.trySend(Unit)
    }

    /** Starts [key]'s activity in its profile; false when it is gone, disabled, or the profile is unavailable. */
    @AnyThread
    fun launch(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean {
        val user = userManager.getUserForSerialNumber(key.userSerial) ?: return false
        return try {
            launcherApps.startMainActivity(
                ComponentName(key.packageName, key.activityName),
                user,
                sourceBounds,
                options,
            )
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    /**
     * Starts a pinned or published app shortcut. False when it is gone or disabled, the profile is locked, or this app
     * is not the default home app (only it may start shortcuts).
     */
    @AnyThread
    fun launchShortcut(packageName: String, shortcutId: String, userSerial: Long, sourceBounds: Rect?, options: Bundle?): Boolean {
        val user = userManager.getUserForSerialNumber(userSerial) ?: return false
        return try {
            launcherApps.startShortcut(packageName, shortcutId, sourceBounds, options, user)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    /** Opens the system's App info screen for [key]'s app in its profile; false when it is gone or can't be shown. */
    @AnyThread
    fun openAppDetails(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean {
        val user = userManager.getUserForSerialNumber(key.userSerial) ?: return false
        return try {
            launcherApps.startAppDetailsActivity(ComponentName(key.packageName, key.activityName), user, sourceBounds, options)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    /**
     * True when [key]'s app can be uninstalled by the user: it isn't a system app (an updated system app can only
     * have its updates removed, which App info offers). Reads the cached scan, no binder call.
     */
    @AnyThread
    fun canUninstall(key: AppKey): Boolean {
        val info = activityInfo(key)?.applicationInfo ?: return false
        return info.flags and ApplicationInfo.FLAG_SYSTEM == 0
    }

    /** The system's uninstall confirmation for [key]'s app, in its own profile; null when the profile is gone. */
    @AnyThread
    fun uninstallIntent(key: AppKey): Intent? {
        val user = userManager.getUserForSerialNumber(key.userSerial) ?: return null
        return Intent(Intent.ACTION_DELETE, Uri.fromParts("package", key.packageName, null))
            .putExtra(Intent.EXTRA_USER, user)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }

    /** The profile of [userSerial], or null when it is gone. */
    @AnyThread
    fun userFor(userSerial: Long): UserHandle? = userManager.getUserForSerialNumber(userSerial)

    /**
     * The serial number of [user] when it is a profile the launcher shows ([profiles]: personal or work); null for
     * private space, a profile that is gone, or any other. What a pin request may store (spec §6.4: private space is
     * never shown or stored). Binder calls: call it off the main thread.
     */
    @WorkerThread
    fun shownSerialOf(user: UserHandle): Long? = profiles().firstOrNull { it.user == user }?.serial

    /**
     * The profiles the launcher shows: the personal one and a work profile, never private space (spec §6.4). Binder
     * calls: call it off the main thread.
     */
    @WorkerThread
    fun profiles(): List<CatalogProfile> = userManager.userProfiles.mapNotNull { user ->
        try {
            val kind = profileKind(user) ?: return@mapNotNull null
            val serial = userManager.getSerialNumberForUser(user).takeIf { it >= 0 } ?: return@mapNotNull null
            CatalogProfile(user, serial, kind)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Skipping a profile that can't be read", e)
            null
        }
    }

    /** Pauses or resumes the work profile. */
    @AnyThread
    fun setWorkPaused(paused: Boolean): WorkToggleResult {
        val serial = _state.value.work?.userSerial ?: return WorkToggleResult.GONE
        val user = userManager.getUserForSerialNumber(serial) ?: return WorkToggleResult.GONE
        return try {
            // false means the system is asking for the work challenge first, not that the call failed.
            if (userManager.requestQuietModeEnabled(paused, user)) WorkToggleResult.OK else WorkToggleResult.CREDENTIALS_PENDING
        } catch (_: SecurityException) {
            WorkToggleResult.NOT_ALLOWED
        } catch (_: IllegalArgumentException) {
            WorkToggleResult.GONE
        }
    }

    /**
     * Locks or unlocks the private space (L15). Only the foreground default home app may; unlocking, the system asks
     * for the private space's credential itself. Binder calls: call it off the main thread.
     */
    @WorkerThread
    fun setPrivateLocked(locked: Boolean): PrivateToggleResult = setPrivateLocked(launcherApps, userManager, locked)

    /** The private space's app store (L15), or null. Binder calls: call it off the main thread. */
    @WorkerThread
    fun privateInstallIntent(): IntentSender? = privateInstallSender(launcherApps)

    /** The system's private space settings (L15; Android 16 on), or null. Binder calls: call it off the main thread. */
    @WorkerThread
    fun privateSettingsIntent(): IntentSender? = privateSettingsSender(launcherApps)

    private fun changed(vararg packageNames: String) {
        pendingChanges.addAll(packageNames)
        requestRescan()
    }

    /** Announces [packageName] as removed for [user] only once it is confirmed gone; the check runs off the main thread. */
    private fun confirmRemoval(packageName: String, user: UserHandle) {
        scope.launch(Dispatchers.IO) {
            try {
                val serial = userManager.getSerialNumberForUser(user)
                if (serial >= 0 && isUninstalled(packageName, user)) removals.send(PackageRemoval(packageName, serial))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Removal check failed for $packageName; keeping its items", e)
            }
        }
    }

    /**
     * Startup reconciliation (spec §6.4): of [candidates] (package and user serial of placed items whose package the
     * last scan didn't list), the ones confirmed uninstalled. Only profiles that are running, unlocked and not paused
     * are checked; anything uncertain counts as installed. Blocking binder calls: call it off the main thread.
     */
    @WorkerThread
    fun confirmUninstalled(candidates: Collection<PackageRemoval>): List<PackageRemoval> = candidates.filter { candidate ->
        try {
            val user = userManager.getUserForSerialNumber(candidate.userSerial) ?: return@filter false
            isUninstalled(candidate.packageName, user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Removal check failed for ${candidate.packageName}; keeping its items", e)
            false
        }
    }

    /**
     * True only when [packageName] is certainly not installed for [user]: `getApplicationInfo` for that user throws
     * NameNotFoundException, or finds the package neither installed nor archived. Anything uncertain (a paused or
     * locked profile, an archived app, an error) counts as installed, so placed items are kept.
     */
    @WorkerThread
    private fun isUninstalled(packageName: String, user: UserHandle): Boolean {
        if (!userManager.isUserRunning(user) || !userManager.isUserUnlocked(user) || userManager.isQuietModeEnabled(user)) return false
        if (launcherApps.getActivityList(packageName, user).isNotEmpty()) return false
        val info = try {
            // MATCH_UNINSTALLED_PACKAGES also returns archived packages (API 35), so their archived state is seen in
            // the item's own profile, not just this one.
            launcherApps.getApplicationInfo(
                packageName,
                PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES,
                user,
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        if (info != null && info.flags and ApplicationInfo.FLAG_INSTALLED != 0) return false
        if (Build.VERSION.SDK_INT >= 35 && info != null && info.isArchived) return false
        return true
    }

    /**
     * What [user] is to the launcher: personal, work, or (null) a profile it never shows. From API 35 the profile's
     * type says; a profile other than the launcher's own whose type can't be read is skipped, since it may be private
     * space (spec §6.4: never shown or stored).
     */
    private fun profileKind(user: UserHandle): ProfileKind? {
        val own = user == Process.myUserHandle()
        if (Build.VERSION.SDK_INT >= 35) {
            val info = launcherApps.getLauncherUserInfo(user) ?: return if (own) ProfileKind.PERSONAL else null
            return when (info.userType) {
                UserManager.USER_TYPE_PROFILE_PRIVATE -> null
                UserManager.USER_TYPE_PROFILE_MANAGED -> ProfileKind.WORK
                else -> ProfileKind.PERSONAL
            }
        }
        return if (own) ProfileKind.PERSONAL else ProfileKind.WORK
    }

    private fun scan() {
        val entries = ArrayList<AppEntry>()
        val found = HashMap<AppKey, LauncherActivityInfo>()
        var work: WorkProfileState? = null
        for (user in userManager.userProfiles) {
            try {
                val kind = profileKind(user) ?: continue
                val serial = userManager.getSerialNumberForUser(user)
                val profileWork = if (kind == ProfileKind.WORK) {
                    WorkProfileState(serial, userManager.isQuietModeEnabled(user))
                } else {
                    null
                }
                val profileEntries = ArrayList<AppEntry>()
                val profileInfos = HashMap<AppKey, LauncherActivityInfo>()
                for (info in launcherApps.getActivityList(null, user)) {
                    val key = AppKey(info.componentName.packageName, info.componentName.className, serial)
                    profileInfos[key] = info
                    val suspended = (info.applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED) != 0
                    val archived = Build.VERSION.SDK_INT >= 35 && info.applicationInfo.isArchived
                    profileEntries += AppEntry(key, info.label.toString(), kind, suspended, archived)
                }
                entries += profileEntries
                found += profileInfos
                if (work == null) work = profileWork
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Skipping profile that failed to scan", e)
            }
        }
        val privateSpace = try {
            scanPrivateSpace(launcherApps, userManager, found)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Skipping the private space, which failed to scan", e)
            null
        }
        infos.set(found)
        _state.value = CatalogState(loaded = true, apps = entries, work = work, privateSpace = privateSpace)
    }

    private companion object {
        const val TAG = "AppCatalog"
    }
}
