package io.github.ninock.pocketlauncher.icons

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.icons.IconStamp
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * What each app's icon is rendered from, for the disk cache's check (spec §6.5): its APK path and its package's last
 * update time, remembered by package and APK path (an update moves the APK, so a stale memo is never used for it), and
 * forgotten for a package when it changes. Thread-safe.
 */
internal class IconStamps(context: Context) {
    private val app = context.applicationContext
    private val stamps = ConcurrentHashMap<String, IconStamp>()

    /**
     * [info]'s stamp: its APK path and its package's last update time (the APK's modified time when the package can't
     * be looked up from this profile). Null when there is no APK to check against (an archived app); such icons aren't
     * kept on disk. Binder calls: off the main thread.
     */
    @WorkerThread
    fun of(info: ApplicationInfo): IconStamp? {
        val apk = info.sourceDir ?: return null
        val memo = "${info.packageName}/$apk"
        stamps[memo]?.let { return it }
        val updated = try {
            lastUpdateTime(info.packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            File(apk).lastModified().takeIf { it > 0L }
        } catch (e: RuntimeException) {
            Log.w(TAG, "No update time for ${info.packageName}", e)
            null
        } ?: return null
        return IconStamp(apk, updated).also { stamps[memo] = it }
    }

    /** Forgets [packageName]'s stamps: it was updated, changed or removed. */
    @AnyThread
    fun forget(packageName: String) {
        val prefix = "$packageName/"
        stamps.keys.filter { it.startsWith(prefix) }.forEach { stamps.remove(it) }
    }

    private fun lastUpdateTime(packageName: String): Long {
        val pm = app.packageManager
        // Matches the package when it is installed in another profile only (the APK is shared).
        val flags = PackageManager.MATCH_UNINSTALLED_PACKAGES
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong())).lastUpdateTime
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags).lastUpdateTime
        }
    }

    private companion object {
        const val TAG = "IconStamps"
    }
}
