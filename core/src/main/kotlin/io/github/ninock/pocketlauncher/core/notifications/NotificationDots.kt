package io.github.ninock.pocketlauncher.core.notifications

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.PackageUser

/**
 * L1: what an app's icon shows while the app has notifications (Settings › Icons & look › Notification dots): nothing
 * (the default), a dot, or a dot with how many there are.
 */
enum class DotMode { OFF, DOT, COUNT }

/**
 * Whether a notification is one an app's dot and menu show (L1, the brief): never an ongoing one or a foreground
 * service's (a player, a download, a call: they say the app is busy, not that something waits), never a group's summary
 * (its children count themselves), and never one with neither a title nor a text, which the menu couldn't show.
 * Whether its channel allows dots is the ranking's ([ActiveNotification.badged]), which can change while it shows.
 */
fun countsForDots(ongoing: Boolean, foregroundService: Boolean, groupSummary: Boolean, title: String, text: String): Boolean =
    !ongoing && !foregroundService && !groupSummary && (title.isNotBlank() || text.isNotBlank())

/**
 * One notification of an app, as the launcher holds it for the dots and the app's menu (L1): in memory only, never
 * stored or sent. [app] is its package in its profile (personal or work, by user serial); [number] the count the app
 * put on it (`Notification.number`, 0 when it set none); [clearable] whether the menu may dismiss it; [badged] whether
 * its channel allows a dot now (the ranking's `canShowBadge`): one that doesn't is neither counted nor listed.
 */
data class ActiveNotification(
    val key: String,
    val app: PackageUser,
    val title: String,
    val text: String,
    val postedAt: Long,
    val number: Int = 0,
    val clearable: Boolean = true,
    val badged: Boolean = true,
) {
    /** What it adds to its app's count: the app's own number when it set one, else one. */
    val count: Int get() = maxOf(1, number)
}

/**
 * The notifications behind the dots (L1), by key. A value: every change makes a new board (or returns this one when
 * nothing changed), and two boards holding the same notifications are equal. Only [ActiveNotification.badged] ones
 * are counted or listed.
 */
class NotificationBoard private constructor(private val byKey: Map<String, ActiveNotification>) {
    private val byApp: Map<PackageUser, List<ActiveNotification>> by lazy {
        byKey.values.filter { it.badged }.groupBy { it.app }
    }

    /** How many notifications [app] has, as its dot counts them: each one its own number, or one. */
    fun count(app: PackageUser): Int = byApp[app]?.sumOf { it.count } ?: 0

    /** How many notifications [app] lists (each one once, whatever its number). */
    fun size(app: PackageUser): Int = byApp[app]?.size ?: 0

    /** [app]'s notifications, newest first, at most [limit]. */
    fun newest(app: PackageUser, limit: Int): List<ActiveNotification> =
        byApp[app].orEmpty().sortedByDescending { it.postedAt }.take(limit)

    /** This board with [notification] posted: added, or in place of the one with its key. */
    fun with(notification: ActiveNotification): NotificationBoard =
        if (byKey[notification.key] == notification) this else NotificationBoard(byKey + (notification.key to notification))

    /** This board without the notification [key] (it was removed, or no longer counts). */
    fun without(key: String): NotificationBoard = if (key in byKey) NotificationBoard(byKey - key) else this

    /**
     * This board after a ranking update: each notification's [ActiveNotification.badged] as [badged] says for its key
     * now, or as it was when [badged] doesn't know the key.
     */
    fun withBadges(badged: (key: String) -> Boolean?): NotificationBoard {
        var changed = false
        val updated = byKey.mapValues { (key, notification) ->
            val now = badged(key) ?: notification.badged
            if (now == notification.badged) {
                notification
            } else {
                changed = true
                notification.copy(badged = now)
            }
        }
        return if (changed) NotificationBoard(updated) else this
    }

    override fun equals(other: Any?): Boolean = other is NotificationBoard && other.byKey == byKey

    override fun hashCode(): Int = byKey.hashCode()

    companion object {
        /** No notifications: dots off, no access, or nothing waiting. */
        val EMPTY = NotificationBoard(emptyMap())

        /** A board of [notifications] (a full read of what the system shows). */
        fun of(notifications: Iterable<ActiveNotification>): NotificationBoard = NotificationBoard(notifications.associateBy { it.key })
    }
}

/** What an icon draws for its apps' notifications (L1). */
sealed interface IconDot {
    /** Nothing: no notifications, or dots are off. */
    data object None : IconDot

    /** A plain dot (Dot). */
    data object Plain : IconDot

    /** A dot with [count] in it (Dot with count), drawn as [label]. */
    data class Count(val count: Int) : IconDot {
        /** The number in the dot; past [MAX_DOT_COUNT], that number and a plus. */
        val label: String get() = if (count > MAX_DOT_COUNT) "$MAX_DOT_COUNT+" else count.toString()
    }
}

/** The largest number a dot spells out (L1); more reads "99+", so the dot stays a small pill. */
const val MAX_DOT_COUNT = 99

/** The dot of an icon whose apps have [count] notifications, in [mode]. */
fun iconDot(mode: DotMode, count: Int): IconDot = when {
    mode == DotMode.OFF || count <= 0 -> IconDot.None
    mode == DotMode.DOT -> IconDot.Plain
    else -> IconDot.Count(count)
}

/**
 * Everything the icons' dots and the apps' menus follow (L1): the setting and the notifications. While dots are off
 * there are none, whatever the board holds.
 */
data class NotificationDots(val mode: DotMode, val board: NotificationBoard) {
    /**
     * The dot of an icon standing for [apps]: one app, or a folder's apps. Their notifications count together, each
     * package (in its profile) once, however many of its activities are there.
     */
    fun dotOf(apps: Collection<AppKey>): IconDot {
        if (mode == DotMode.OFF || apps.isEmpty()) return IconDot.None
        return iconDot(mode, apps.mapTo(HashSet()) { it.packageUser }.sumOf(board::count))
    }

    /** [app]'s notifications for its menu, newest first, at most [limit]; none while dots are off. */
    fun newest(app: AppKey, limit: Int): List<ActiveNotification> =
        if (mode == DotMode.OFF) emptyList() else board.newest(app.packageUser, limit)

    /** How many notifications [app]'s menu could list; none while dots are off. */
    fun size(app: AppKey): Int = if (mode == DotMode.OFF) 0 else board.size(app.packageUser)

    companion object {
        /** Dots off (or not known yet): no dot anywhere, no notifications in any menu. */
        val OFF = NotificationDots(DotMode.OFF, NotificationBoard.EMPTY)
    }
}

private val AppKey.packageUser: PackageUser get() = PackageUser(packageName, userSerial)
