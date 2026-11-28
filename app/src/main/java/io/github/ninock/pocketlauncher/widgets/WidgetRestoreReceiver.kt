package io.github.ninock.pocketlauncher.widgets

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * `ACTION_APPWIDGET_HOST_RESTORED` (spec §6.6): sent after a restore maps old widget ids to new ones. The layout is
 * excluded from Android's backup (`dataExtractionRules`), so it never arrives in the first release; restoring widgets
 * comes with backup and restore. It only logs, so a broadcast that does arrive is seen in the log.
 */
class WidgetRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AppWidgetManager.ACTION_APPWIDGET_HOST_RESTORED) return
        val host = intent.getIntExtra(AppWidgetManager.EXTRA_HOST_ID, -1)
        val count = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS)?.size ?: 0
        Log.i(TAG, "Widget host $host restored with $count ids; restore isn't handled in this release, nothing changed")
    }

    private companion object {
        const val TAG = "WidgetRestore"
    }
}
