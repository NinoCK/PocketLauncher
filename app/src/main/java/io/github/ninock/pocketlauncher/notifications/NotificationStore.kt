package io.github.ninock.pocketlauncher.notifications

import android.app.ActivityOptions
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.os.Build
import android.os.UserHandle
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.annotation.MainThread
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.core.notifications.ActiveNotification
import io.github.ninock.pocketlauncher.core.notifications.DotMode
import io.github.ninock.pocketlauncher.core.notifications.NotificationBoard
import io.github.ninock.pocketlauncher.core.notifications.NotificationDots
import io.github.ninock.pocketlauncher.core.notifications.countsForDots
import io.github.ninock.pocketlauncher.system.PocketNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * L1: the notifications behind the icons' dots and the apps' menus, fed by [PocketNotificationListener] while dots are
 * on ([modes], Settings › Icons & look › Notification dots). Which apps have notifications, by package and profile
 * (personal or work, by user serial; never private space), and each one's title and text for the menu: in memory only,
 * never written to disk or sent anywhere. While dots are off nothing is kept, and the listener's callbacks return at
 * once.
 *
 * The listener calls in on the main thread; everything else happens in order on one worker thread, where the board
 * lives: reading the active notifications, mapping profiles to serials ([serialOf], binder calls, remembered per
 * profile until the next full read), opening and dismissing. [dots] is what the UI reads.
 */
class NotificationStore(
    private val app: Application,
    modes: Flow<DotMode>,
    private val serialOf: (UserHandle) -> Long?,
    private val scope: CoroutineScope,
) {
    private val worker = Dispatchers.IO.limitedParallelism(1)

    // The worker's own state.
    private var listener: NotificationListenerService? = null
    private var mode = DotMode.OFF
    private var board = NotificationBoard.EMPTY
    private val serials = HashMap<UserHandle, Long?>()
    private val ranking = Ranking()

    /** Read by the listener's callbacks on the main thread, so they skip the worker while dots are off. */
    @Volatile
    private var tracking = false

    private val published = MutableStateFlow(NotificationDots.OFF)

    /** The setting and the notifications, as the icons and menus show them; [NotificationDots.OFF] while dots are off. */
    val dots: StateFlow<NotificationDots> = published.asStateFlow()

    init {
        scope.launch(worker) { modes.collect { follow(it) } }
    }

    /** The listener is connected (access given, or the process started again): with dots on, everything is read. */
    @MainThread
    fun connected(listener: NotificationListenerService) {
        scope.launch(worker) {
            this@NotificationStore.listener = listener
            if (mode != DotMode.OFF) readAll()
        }
    }

    /** The listener is gone (access taken back): no notifications until it connects again. */
    @MainThread
    fun disconnected(listener: NotificationListenerService) {
        scope.launch(worker) {
            if (this@NotificationStore.listener !== listener) return@launch
            this@NotificationStore.listener = null
            publish(NotificationBoard.EMPTY)
        }
    }

    /** [sbn] was posted or updated; [rankingMap] says whether its channel allows a dot. */
    @MainThread
    fun posted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        if (!tracking) return
        scope.launch(worker) {
            if (mode == DotMode.OFF) return@launch
            val read = read(sbn, rankingMap)
            publish(if (read == null) board.without(sbn.key) else board.with(read))
        }
    }

    /** [sbn] was removed: dismissed, opened, cancelled by its app, or its app's notifications were turned off. */
    @MainThread
    fun removed(sbn: StatusBarNotification) {
        if (!tracking) return
        scope.launch(worker) {
            if (mode != DotMode.OFF) publish(board.without(sbn.key))
        }
    }

    /** The ranking changed: a channel's dots may have been turned on or off in the system's settings. */
    @MainThread
    fun rankingChanged(rankingMap: RankingMap?) {
        if (!tracking || rankingMap == null) return
        scope.launch(worker) {
            if (mode != DotMode.OFF) publish(board.withBadges { key -> badged(rankingMap, key) })
        }
    }

    /**
     * Opens notification [key] as the shade would: its content intent, started with [options] and the launcher's
     * right to start activities lent to it, then cancelled when it cancels itself on a tap. When it has no content
     * intent, is gone, or the intent fails, [fallback] runs instead (on the worker thread).
     */
    fun open(key: String, options: ActivityOptions, fallback: () -> Unit) {
        scope.launch(worker) {
            val listener = listener
            val notification = listener?.let { active(it, key) }?.notification
            val content = notification?.contentIntent
            if (listener == null || notification == null || content == null || !send(content, options)) {
                fallback()
                return@launch
            }
            if (notification.flags and Notification.FLAG_AUTO_CANCEL != 0) cancel(listener, key)
        }
    }

    /** Dismisses notification [key], as a swipe in the shade would; the listener's removal takes it off the board. */
    fun dismiss(key: String) {
        scope.launch(worker) { listener?.let { cancel(it, key) } }
    }

    private fun follow(next: DotMode) {
        val wasOn = mode != DotMode.OFF
        mode = next
        tracking = next != DotMode.OFF
        when {
            next == DotMode.OFF -> {
                serials.clear()
                publish(NotificationBoard.EMPTY)
            }
            !wasOn -> readAll()
            // Dot and Dot with count show the same notifications.
            else -> publish(board)
        }
    }

    /** Reads every active notification afresh, and the profiles again. */
    private fun readAll() {
        serials.clear()
        val listener = listener
        val all = if (listener == null) {
            NotificationBoard.EMPTY
        } else {
            try {
                val rankingMap = listener.currentRanking
                NotificationBoard.of(listener.activeNotifications.orEmpty().mapNotNull { read(it, rankingMap) })
            } catch (e: RuntimeException) {
                Log.w(TAG, "The active notifications couldn't be read", e)
                NotificationBoard.EMPTY
            }
        }
        publish(all)
    }

    private fun publish(next: NotificationBoard) {
        board = next
        published.value = if (mode == DotMode.OFF) NotificationDots.OFF else NotificationDots(mode, next)
    }

    /** [sbn] as the dots hold it, or null when it doesn't count (`countsForDots`) or its profile isn't shown. */
    private fun read(sbn: StatusBarNotification, rankingMap: RankingMap?): ActiveNotification? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val flags = notification.flags
        val counts = countsForDots(
            ongoing = flags and Notification.FLAG_ONGOING_EVENT != 0,
            foregroundService = flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            groupSummary = flags and Notification.FLAG_GROUP_SUMMARY != 0,
            title = title,
            text = text,
        )
        if (!counts) return null
        val serial = serial(sbn.user) ?: return null
        return ActiveNotification(
            key = sbn.key,
            app = PackageUser(sbn.packageName, serial),
            title = title,
            text = text,
            postedAt = sbn.postTime,
            number = notification.number,
            clearable = sbn.isClearable,
            badged = badged(rankingMap, sbn.key) ?: true,
        )
    }

    /** Whether [key]'s channel allows a dot, as [rankingMap] says; null when it doesn't know the key. */
    private fun badged(rankingMap: RankingMap?, key: String): Boolean? =
        if (rankingMap != null && rankingMap.getRanking(key, ranking)) ranking.canShowBadge() else null

    private fun serial(user: UserHandle): Long? =
        if (user in serials) serials[user] else serialOf(user).also { serials[user] = it }

    private fun active(listener: NotificationListenerService, key: String): StatusBarNotification? = try {
        listener.getActiveNotifications(arrayOf(key))?.firstOrNull { it?.key == key }
    } catch (e: RuntimeException) {
        Log.w(TAG, "The notification couldn't be read", e)
        null
    }

    private fun send(content: PendingIntent, options: ActivityOptions): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: a pending intent from another app may start its activity only if the launcher, in front,
            // lends it its own right to.
            val start = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            } else {
                @Suppress("DEPRECATION")
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
            options.setPendingIntentBackgroundActivityStartMode(start)
        }
        content.send(app, 0, null, null, null, null, options.toBundle())
        true
    } catch (e: PendingIntent.CanceledException) {
        Log.w(TAG, "The notification's intent is gone", e)
        false
    } catch (e: RuntimeException) {
        Log.w(TAG, "The notification's intent couldn't be started", e)
        false
    }

    private fun cancel(listener: NotificationListenerService, key: String) {
        try {
            listener.cancelNotification(key)
        } catch (e: RuntimeException) {
            Log.w(TAG, "The notification couldn't be dismissed", e)
        }
    }

    private companion object {
        const val TAG = "NotificationStore"
    }
}
