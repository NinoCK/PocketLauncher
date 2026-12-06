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
     * The newest ACTIVITY_RESUMED time of each package between [sinceMillis] and [untilMillis], merged into [into]
     * (keeping the later time), the launcher's own package left out. Blocking IPC: call off the main thread.
     */
    fun mergeLatestResumes(sinceMillis: Long, untilMillis: Long, into: MutableMap<String, Long>) {
        val manager = appContext.getSystemService(UsageStatsManager::class.java)
        val events = manager.queryEvents(sinceMillis, untilMillis) ?: return
        val own = appContext.packageName
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            val pkg = event.packageName ?: continue
            if (pkg == own) continue
            val at = event.timeStamp
            val known = into[pkg]
            if (known == null || at > known) into[pkg] = at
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

    fun accessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${appContext.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
