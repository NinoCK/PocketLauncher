package io.github.ninock.pocketlauncher.glance

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.ninock.pocketlauncher.PocketLauncherApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The launcher's own home-screen widget, **At a glance** (release 2, L8): today's date, the next calendar event, the
 * next alarm and, when the search bar's Weather item is on, the weather. It is listed in the widget picker like any
 * other and drawn by [GlanceRenderer].
 *
 * Besides the widget system's own calls it listens, from the manifest, to the broadcasts Android 8+ still delivers to
 * manifest receivers: the time set, the time zone and the language changed, and the next alarm clock changed; and to
 * [ACTION_REFRESH], the alarm the renderer sets for the next moment the picture changes (midnight, an event starting
 * or ending). Each draw runs in the process's scope with the broadcast held open ([goAsync]) until it is done.
 */
class AtAGlanceProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
            ACTION_REFRESH,
            -> refresh(context, null)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = refresh(context, appWidgetIds)

    /** The widget was resized: how many rows fit may have changed. */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        refresh(context, intArrayOf(appWidgetId))

    /** The last one was removed: the renderer stops watching and drops its alarm. */
    override fun onDisabled(context: Context) = refresh(context, null)

    private fun BroadcastReceiver.refresh(context: Context, ids: IntArray?) {
        val pending = goAsync()
        val graph = (context.applicationContext as PocketLauncherApp).graph
        graph.scope.launch(Dispatchers.IO) {
            try {
                graph.glance.refresh(ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Sent to this receiver by the alarm [GlanceRenderer] sets; nothing outside the app has a reason to send it. */
        const val ACTION_REFRESH = "io.github.ninock.pocketlauncher.action.GLANCE_REFRESH"
    }
}
