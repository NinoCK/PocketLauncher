package io.github.ninock.pocketlauncher.system

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.annotation.WorkerThread

/**
 * The launcher's notification listener (spec §6.7, §6.10). It does nothing but exist: Android lets an app read the
 * active media sessions (`MediaSessionManager.getActiveSessions`) only when it names an enabled notification listener
 * of its own, which the panel's media card does. The user turns it on in the system's notification access settings;
 * the launcher reads no notifications (badges are a later release).
 */
class PocketNotificationListener : NotificationListenerService() {
    companion object {
        /** This listener's component: the permission gate the media card passes to `getActiveSessions`. */
        fun component(context: Context): ComponentName = ComponentName(context, PocketNotificationListener::class.java)

        /** Whether the user has given the launcher notification access (this listener is enabled). A binder call. */
        @WorkerThread
        fun accessGranted(context: Context): Boolean = try {
            context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component(context)) == true
        } catch (_: RuntimeException) {
            false
        }

        /** The system's notification access settings, where the user turns the listener on. */
        fun settingsIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
