package io.github.ninock.pocketlauncher.apps

import android.content.IntentSender
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherUserInfo
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.PrivateSpace
import io.github.ninock.pocketlauncher.core.apps.ProfileKind

/*
 * Android 15's private space, as a third-party home app may reach it (L15). Everything here needs Android 15 (API 35),
 * the ACCESS_HIDDEN_PROFILES permission and the home role: without the role the system hides the private profile from
 * LauncherApps altogether, and these return nothing.
 */

/** The outcome of [AppCatalog.setPrivateLocked]. */
enum class PrivateToggleResult {
    /** Locked or unlocked. */
    OK,

    /** The system is asking for the private space's credential; it unlocks once the person passes it. */
    CREDENTIALS_PENDING,

    /** Refused: only the foreground default home app may lock or unlock the private space. */
    NOT_ALLOWED,

    /** There is no private space (any more), or this launcher may not see it. */
    GONE,
}

/** The private space's profile as [launcherApps] shows it to this launcher; null without one, or before API 35. */
@WorkerThread
internal fun privateUser(launcherApps: LauncherApps): UserHandle? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
    val own = Process.myUserHandle()
    return launcherApps.profiles.firstOrNull { user ->
        user != own && launcherApps.getLauncherUserInfo(user)?.userType == UserManager.USER_TYPE_PROFILE_PRIVATE
    }
}

/**
 * Reads the private space: whether it is locked, its apps while it isn't (their activities added to [infos], for icons
 * and launching), the person's "hide when locked" choice (Android 16 on) and whether an app store opens inside it.
 * Null without a private space this launcher may see.
 */
@WorkerThread
internal fun scanPrivateSpace(
    launcherApps: LauncherApps,
    userManager: UserManager,
    infos: MutableMap<AppKey, LauncherActivityInfo>,
): PrivateSpace? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
    val user = privateUser(launcherApps) ?: return null
    val serial = userManager.getSerialNumberForUser(user).takeIf { it >= 0 } ?: return null
    val locked = userManager.isQuietModeEnabled(user)
    // Locked, the profile is stopped: its apps can't be listed, and must not be.
    val apps = if (locked) {
        emptyList()
    } else {
        launcherApps.getActivityList(null, user).map { info ->
            val key = AppKey(info.componentName.packageName, info.componentName.className, serial)
            infos[key] = info
            val suspended = (info.applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED) != 0
            AppEntry(key, info.label.toString(), ProfileKind.PRIVATE, suspended, info.applicationInfo.isArchived)
        }
    }
    return PrivateSpace(
        userSerial = serial,
        locked = locked,
        apps = apps,
        hiddenWhileLocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && hiddenWhileLocked(launcherApps, user),
        canInstall = !locked && launcherApps.getAppMarketActivityIntent(null, user) != null,
    )
}

/** The person's "Hide private space when it's locked", which the platform shares with launchers from Android 16. */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
private fun hiddenWhileLocked(launcherApps: LauncherApps, user: UserHandle): Boolean =
    launcherApps.getLauncherUserInfo(user)?.userConfig?.getBoolean(LauncherUserInfo.PRIVATE_SPACE_ENTRYPOINT_HIDDEN, false) == true

/** Locks or unlocks the private space through the system, which asks for its credential itself when unlocking. */
@WorkerThread
internal fun setPrivateLocked(launcherApps: LauncherApps, userManager: UserManager, locked: Boolean): PrivateToggleResult {
    val user = privateUser(launcherApps) ?: return PrivateToggleResult.GONE
    return try {
        // false means the system is asking for the credential first, not that the call failed.
        if (userManager.requestQuietModeEnabled(locked, user)) PrivateToggleResult.OK else PrivateToggleResult.CREDENTIALS_PENDING
    } catch (_: SecurityException) {
        PrivateToggleResult.NOT_ALLOWED
    } catch (_: IllegalArgumentException) {
        PrivateToggleResult.GONE
    }
}

/** The system's app store, opened inside the private space (its own picker when there are several); null without one. */
@WorkerThread
internal fun privateInstallSender(launcherApps: LauncherApps): IntentSender? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
    val user = privateUser(launcherApps) ?: return null
    return try {
        launcherApps.getAppMarketActivityIntent(null, user)
    } catch (_: SecurityException) {
        null
    }
}

/**
 * The system's private space settings; null before Android 16, which is the first to let a launcher open them, or when
 * the system won't.
 */
@WorkerThread
internal fun privateSettingsSender(launcherApps: LauncherApps): IntentSender? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return null
    return try {
        launcherApps.privateSpaceSettingsIntent
    } catch (_: SecurityException) {
        null
    }
}
