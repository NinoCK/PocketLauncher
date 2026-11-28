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

    /** PocketSearch's package: preferred when another app also answers [ACTION_SEARCH]. */
    const val PACKAGE = "com.bestassistant.app"

    /**
     * The activity that answers [ACTION_SEARCH] (PocketSearch's own first), or null when none does. PocketSearch can
     * be installed or removed at any time, so callers check again on resume. A package-manager call: run it off the
     * main thread.
     */
    @WorkerThread
    fun resolve(context: Context): ComponentName? = try {
        val pm = context.packageManager
        val own = pm.queryIntentActivities(Intent(ACTION_SEARCH).setPackage(PACKAGE), PackageManager.MATCH_DEFAULT_ONLY)
        val any = own.ifEmpty { pm.queryIntentActivities(Intent(ACTION_SEARCH), PackageManager.MATCH_DEFAULT_ONLY) }
        any.firstOrNull()?.activityInfo?.let { ComponentName(it.packageName, it.name) }
    } catch (_: RuntimeException) {
        // A package-manager failure (a dead system server) reads as "not installed"; the next resume checks again.
        null
    }

    /** Whether an activity answers [ACTION_SEARCH]; see [resolve]. */
    @WorkerThread
    fun isInstalled(context: Context): Boolean = resolve(context) != null

    /** The intent that opens the overlay at [component], prefilled with [text] (`SearchManager.QUERY`) when it has any. */
    fun intent(component: ComponentName, text: String?): Intent = Intent(ACTION_SEARCH)
        .setComponent(component)
        .apply { if (!text.isNullOrEmpty()) putExtra(SearchManager.QUERY, text) }
}
