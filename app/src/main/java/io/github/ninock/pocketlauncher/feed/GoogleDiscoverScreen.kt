package io.github.ninock.pocketlauncher.feed

import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.panel.GoogleOverlayContract as C

/**
 * Google's Discover as a screen of the Google app's own (L21), for when its overlay can't be had: since Google app 17.82
 * the overlay service gives a launcher that isn't a system app no binder, bridge or not. The Google app's minus-one
 * screen (the activity a Pixel's launcher embeds as its Discover page, reached by the overlay's action) is opened as an
 * activity of its own, sliding in from the left as our panel's pages do; without it, the Google app itself, which opens
 * on Discover.
 */
object GoogleDiscoverScreen {
    private const val TAG = "GoogleDiscover"

    /** What opens Google's Discover screen now, or null when the Google app has none (or isn't there). */
    fun intent(context: Context): Intent? {
        val pm = context.packageManager
        val minusOne = Intent(C.ACTION).setPackage(C.GOOGLE_PACKAGE)
        val info = runCatching { pm.resolveActivity(minusOne, 0)?.activityInfo }.getOrNull()
        if (info != null && info.exported && info.enabled) {
            return minusOne.setComponent(ComponentName(info.packageName, info.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { pm.getLaunchIntentForPackage(C.GOOGLE_PACKAGE) }.getOrNull()?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Whether the Google app has a Discover screen to open. */
    fun available(context: Context): Boolean = intent(context) != null

    /**
     * Opens Google's Discover screen from [activity], sliding in from the left; false when it couldn't be opened (the
     * Google app went, or refused the launch). The screen is a task of its own: Back, or a swipe back, returns home.
     */
    fun open(activity: Activity): Boolean {
        val primary = intent(activity) ?: return false
        val options = ActivityOptions.makeCustomAnimation(activity, R.anim.discover_enter, R.anim.discover_home_hold).toBundle()
        if (start(activity, primary, options)) return true
        // The minus-one screen refused: the Google app itself, which opens on Discover.
        val app = runCatching { activity.packageManager.getLaunchIntentForPackage(C.GOOGLE_PACKAGE) }.getOrNull() ?: return false
        if (app.component == primary.component) return false
        return start(activity, app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
    }

    private fun start(activity: Activity, intent: Intent, options: android.os.Bundle?): Boolean = try {
        activity.startActivity(intent, options)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Google's Discover isn't there: ${intent.component}", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "The Google app refused to open Discover: ${intent.component}", e)
        false
    }
}
