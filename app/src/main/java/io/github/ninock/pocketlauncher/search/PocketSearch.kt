package io.github.ninock.pocketlauncher.search

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.WorkerThread

/** The PocketSearch seam (spec §6.8): how the launcher finds and opens PocketSearch's overlay. */
object PocketSearch {
    /** The action PocketSearch's overlay answers; declared in the manifest's `<queries>`. */
    const val ACTION_SEARCH = "com.fastsearch.action.SEARCH"

    /**
     * PocketSearch's packages: its application id. It has no debug suffix (its build sets only `applicationId`), so
     * release and debug builds share it.
     */
    val PACKAGES: List<String> = listOf("com.bestassistant.app")

    /**
     * PocketSearch's activity that answers [ACTION_SEARCH], or null when PocketSearch isn't installed. Only PocketSearch's
     * own [PACKAGES] count: another app declaring the action never gets the user's typed text, and never shows as
     * PocketSearch in settings. PocketSearch can be installed or removed at any time, so callers check again on resume.
     * A package-manager call: run it off the main thread.
     */
    @WorkerThread
    fun resolve(context: Context): ComponentName? = try {
        val pm = context.packageManager
        PACKAGES.firstNotNullOfOrNull { pkg ->
            pm.queryIntentActivities(Intent(ACTION_SEARCH).setPackage(pkg), PackageManager.MATCH_DEFAULT_ONLY)
                .firstOrNull { it.activityInfo?.packageName == pkg }
                ?.activityInfo
                ?.let { ComponentName(it.packageName, it.name) }
        }
    } catch (_: RuntimeException) {
        // A package-manager failure (a dead system server) reads as "not installed"; the next resume checks again.
        null
    }

    /** Whether PocketSearch's overlay is installed; see [resolve]. */
    @WorkerThread
    fun isInstalled(context: Context): Boolean = resolve(context) != null

    /** The intent that opens the overlay at [component], prefilled with [text] (`SearchManager.QUERY`) when it has any. */
    fun intent(component: ComponentName, text: String?): Intent = Intent(ACTION_SEARCH)
        .setComponent(component)
        .apply { if (!text.isNullOrEmpty()) putExtra(SearchManager.QUERY, text) }
}
