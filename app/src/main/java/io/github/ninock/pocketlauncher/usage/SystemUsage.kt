package io.github.ninock.pocketlauncher.usage

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.Settings
import io.github.ninock.pocketlauncher.core.usage.ForegroundEvent
import io.github.ninock.pocketlauncher.core.usage.ForegroundEventType
import io.github.ninock.pocketlauncher.core.usage.SystemResumes
import io.github.ninock.pocketlauncher.core.usage.UsageEvent

/** Android's usage-access data: which apps resumed recently. Needs the user to grant usage access. */
class SystemUsage(context: Context) {
    private val appContext = context.applicationContext

    @Suppress("DEPRECATION")
    fun hasAccess(): Boolean {
        val ops = appContext.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            appContext.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Every ACTIVITY_RESUMED between [sinceMillis] and [untilMillis], added to [into], the launcher's own package left
     * out. Blocking IPC: call off the main thread.
     */
    fun collectResumes(sinceMillis: Long, untilMillis: Long, into: SystemResumes) {
        val manager = appContext.getSystemService(UsageStatsManager::class.java)
        val events = manager.queryEvents(sinceMillis, untilMillis) ?: return
        val own = appContext.packageName
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            val pkg = event.packageName ?: continue
            if (pkg == own) continue
            into.add(UsageEvent(pkg, event.timeStamp))
        }
    }

    /**
     * The foreground events between [sinceMillis] and [untilMillis] (activities resumed and paused or stopped, the
     * screen going off, a shutdown), in the form `:core`'s `foregroundTime` reads. Blocking IPC: call off the main
     * thread; a [SecurityException] says access was revoked.
     */
    @Suppress("DEPRECATION")
    fun foregroundEvents(sinceMillis: Long, untilMillis: Long): List<ForegroundEvent> {
        val manager = appContext.getSystemService(UsageStatsManager::class.java)
        val events = manager.queryEvents(sinceMillis, untilMillis) ?: return emptyList()
        val out = ArrayList<ForegroundEvent>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val type = when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> ForegroundEventType.RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> ForegroundEventType.PAUSED
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> ForegroundEventType.SCREEN_OFF
                else -> continue
            }
            out += ForegroundEvent(event.packageName.orEmpty(), event.className.orEmpty(), type, event.timeStamp)
        }
        return out
    }

    /**
     * L11: every ACTIVITY_RESUMED between [sinceMillis] and [untilMillis], in time order, the launcher's own included
     * (going home is how the drawer's Most used tells one visit to an app from the next). Blocking IPC: call off the
     * main thread.
     */
    fun forEachResume(sinceMillis: Long, untilMillis: Long, action: (packageName: String, atMillis: Long) -> Unit) {
        val manager = appContext.getSystemService(UsageStatsManager::class.java)
        val events = manager.queryEvents(sinceMillis, untilMillis) ?: return
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            action(event.packageName ?: continue, event.timeStamp)
        }
    }

    fun accessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${appContext.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
