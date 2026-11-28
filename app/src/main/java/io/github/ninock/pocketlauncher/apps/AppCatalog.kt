package io.github.ninock.pocketlauncher.apps

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

data class WorkProfileState(val userSerial: Long, val paused: Boolean)

data class CatalogState(val loaded: Boolean, val apps: List<AppEntry>, val work: WorkProfileState?)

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

/** Launchable apps across profiles, kept current by one coalescing rescan loop. */
class AppCatalog(context: Context, scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)

    private val _state = MutableStateFlow(CatalogState(loaded = false, apps = emptyList(), work = null))
    val state: StateFlow<CatalogState> = _state.asStateFlow()

    private val _packageChanges = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val packageChanges: SharedFlow<String> = _packageChanges.asSharedFlow()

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
                covered.forEach { _packageChanges.tryEmit(it) }
            }
        }
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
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
        }, Handler(Looper.getMainLooper()))
        val profileReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = requestRescan()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
        }
        ContextCompat.registerReceiver(appContext, profileReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        requestRescan()
    }

    fun activityInfo(key: AppKey): LauncherActivityInfo? = infos.get()[key]

    fun requestRescan() {
        rescanRequests.trySend(Unit)
    }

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

    /** Pauses or resumes the work profile. Safe to call from any thread. */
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

    private fun changed(vararg packageNames: String) {
        pendingChanges.addAll(packageNames)
        requestRescan()
    }

    private fun profileKind(user: UserHandle): ProfileKind? {
        if (Build.VERSION.SDK_INT >= 35) {
            return when (launcherApps.getLauncherUserInfo(user)?.userType) {
                UserManager.USER_TYPE_PROFILE_PRIVATE -> null
                UserManager.USER_TYPE_PROFILE_MANAGED -> ProfileKind.WORK
                else -> ProfileKind.PERSONAL
            }
        }
        return if (user == Process.myUserHandle()) ProfileKind.PERSONAL else ProfileKind.WORK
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
                    profileEntries += AppEntry(key, info.label.toString(), kind, suspended)
                }
                entries += profileEntries
                found += profileInfos
                if (work == null) work = profileWork
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Skipping profile that failed to scan", e)
            }
        }
        infos.set(found)
        _state.value = CatalogState(loaded = true, apps = entries, work = work)
    }

    private companion object {
        const val TAG = "AppCatalog"
    }
}
