package io.github.ninock.pocketlauncher.system

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.notifications.NotificationStore

/**
 * The launcher's notification listener (spec §6.7, §6.10), with two uses:
 * - the media card's permission gate: Android lets an app read the active media sessions
 *   (`MediaSessionManager.getActiveSessions`) only when it names an enabled notification listener of its own;
 * - L1's notification dots: while they are on, it tells the [NotificationStore] which apps have notifications, and
 *   their titles and texts for the apps' menus, kept in memory only. While they are off, it passes nothing on.
 * The user turns it on in the system's notification access settings, from the media card or Settings.
 */
class PocketNotificationListener : NotificationListenerService() {
    private val store: NotificationStore get() = (application as PocketLauncherApp).graph.notifications

    override fun onListenerConnected() {
        store.connected(this)
    }

    override fun onListenerDisconnected() {
        store.disconnected(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        store.posted(sbn, rankingMap)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        store.removed(sbn)
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {
        store.rankingChanged(rankingMap)
    }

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
