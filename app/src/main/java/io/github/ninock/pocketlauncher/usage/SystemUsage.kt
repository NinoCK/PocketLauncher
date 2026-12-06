package io.github.ninock.pocketlauncher.usage

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.Settings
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

    fun accessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${appContext.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
