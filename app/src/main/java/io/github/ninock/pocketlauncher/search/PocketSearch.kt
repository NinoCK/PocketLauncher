package io.github.ninock.pocketlauncher.search

import android.content.Context
import android.content.Intent
import androidx.annotation.WorkerThread

/** The PocketSearch seam (spec §6.8): how the launcher finds PocketSearch's overlay. */
object PocketSearch {
    /** The action PocketSearch's overlay answers; declared in the manifest's `<queries>`. */
    const val ACTION_SEARCH = "com.fastsearch.action.SEARCH"

    /**
     * Whether an activity answers [ACTION_SEARCH]. PocketSearch can be installed or removed at any time, so callers
     * check again on resume. A package-manager call: run it off the main thread.
     */
    @WorkerThread
    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.resolveActivity(Intent(ACTION_SEARCH), 0) != null
    } catch (_: RuntimeException) {
        // A package-manager failure (a dead system server) reads as "not installed"; the next resume checks again.
        false
    }
}
