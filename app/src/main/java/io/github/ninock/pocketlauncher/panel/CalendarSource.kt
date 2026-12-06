package io.github.ninock.pocketlauncher.panel

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.core.panel.CalendarInstance
import io.github.ninock.pocketlauncher.core.panel.UpcomingEvent
import io.github.ninock.pocketlauncher.core.panel.calendarQueryWindow
import io.github.ninock.pocketlauncher.core.panel.nextCalendarRefresh
import io.github.ninock.pocketlauncher.core.panel.upcomingEvents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** What the calendar card can show. */
sealed interface CalendarState {
    /** Not looked at yet. */
    data object Unknown : CalendarState

    /** `READ_CALENDAR` isn't granted: the card asks for it. */
    data object NoPermission : CalendarState

    /**
     * The calendar provider failed to answer (it threw, or is gone): the card says so rather than showing an empty
     * week. A change notice, or a retry a few minutes on, reads it again.
     */
    data object Unreadable : CalendarState

    /** The next days' events, as worked out at [now] in [zone] (possibly none). */
    @Immutable
    data class Events(val events: List<UpcomingEvent>, val now: Long, val zone: ZoneId) : CalendarState
}

/**
 * The calendar card's source (spec §6.7): `CalendarContract.Instances` for the next [io.github.ninock.pocketlauncher.core.panel.CALENDAR_DAYS]
 * days, at most five events, read on IO and again whenever the calendar provider reports a change (a
 * `ContentObserver`), when the first event shown ends, and at midnight. All-day events are moved from UTC midnight to
 * local midnight, and the query starts a day early (`:core`'s [upcomingEvents] and [calendarQueryWindow]).
 *
 * Dormant while hidden: nothing is read or observed until [connect], and everything stops at the last [disconnect].
 */
class CalendarSource(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow<CalendarState>(CalendarState.Unknown)
    val state: StateFlow<CalendarState> = _state.asStateFlow()

    private var users = 0
    private var observing = false
    private var load: Job? = null
    private var next: Job? = null

    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = reload(debounceMs = CHANGE_DEBOUNCE_MS)
    }

    @MainThread
    fun connect() {
        if (users++ == 0) start()
    }

    @MainThread
    fun disconnect() {
        if (users == 0) return
        if (--users == 0) stop()
    }

    /** Reads again now (after the permission was granted from the card, say). */
    @MainThread
    fun refresh() {
        if (users == 0) return
        stop()
        start()
    }

    /** Whether the launcher may read the calendar. */
    fun permitted(): Boolean = app.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    @MainThread
    private fun start() {
        if (!permitted()) {
            _state.value = CalendarState.NoPermission
            return
        }
        try {
            app.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
            observing = true
        } catch (e: SecurityException) {
            _state.value = CalendarState.NoPermission
            return
        }
        reload(debounceMs = 0)
    }

    @MainThread
    private fun stop() {
        if (observing) {
            app.contentResolver.unregisterContentObserver(observer)
            observing = false
        }
        load?.cancel()
        next?.cancel()
        load = null
        next = null
    }

    @MainThread
    private fun reload(debounceMs: Long) {
        if (users == 0) return
        load?.cancel()
        load = scope.launch {
            if (debounceMs > 0) delay(debounceMs)
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val result = withContext(Dispatchers.IO) { query(app, now, zone) }
            _state.value = result
            when (result) {
                is CalendarState.Events -> scheduleNext(nextCalendarRefresh(result.events, now, zone) - now)
                CalendarState.Unreadable -> scheduleNext(UNREADABLE_RETRY_MS)
                CalendarState.NoPermission, CalendarState.Unknown -> Unit
            }
        }
    }

    private fun scheduleNext(inMs: Long) {
        next?.cancel()
        next = scope.launch {
            // A little after the moment itself, so the event that just ended is over by then.
            delay(inMs.coerceIn(0L, MAX_WAIT_MS) + 1_000L)
            reload(debounceMs = 0)
        }
    }

    companion object {
        private const val TAG = "CalendarSource"
        private const val CHANGE_DEBOUNCE_MS = 300L
        private const val MAX_WAIT_MS = 6 * 60 * 60_000L
        private const val UNREADABLE_RETRY_MS = 5 * 60_000L

        /** Enough rows for five events after the declined and finished ones are left out. */
        private const val MAX_ROWS = 200

        private val PROJECTION = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )

        /**
         * The events of the calendar card at [now] in [zone], read from the calendar provider with one query: what the
         * card shows, and what the At a glance widget picks its event from. Call it off the main thread.
         */
        @WorkerThread
        fun query(context: Context, now: Long, zone: ZoneId): CalendarState {
            val window = calendarQueryWindow(now, zone)
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                ContentUris.appendId(it, window.first)
                ContentUris.appendId(it, window.last)
            }.build()
            return try {
                val instances = ArrayList<CalendarInstance>()
                context.contentResolver.query(uri, PROJECTION, "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                    val id = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                    val title = c.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                    val begin = c.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                    val end = c.getColumnIndexOrThrow(CalendarContract.Instances.END)
                    val allDay = c.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                    val color = c.getColumnIndexOrThrow(CalendarContract.Instances.DISPLAY_COLOR)
                    val location = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
                    val status = c.getColumnIndexOrThrow(CalendarContract.Instances.SELF_ATTENDEE_STATUS)
                    while (c.moveToNext() && instances.size < MAX_ROWS) {
                        instances += CalendarInstance(
                            eventId = c.getLong(id),
                            title = if (c.isNull(title)) null else c.getString(title),
                            begin = c.getLong(begin),
                            end = c.getLong(end),
                            allDay = c.getInt(allDay) != 0,
                            color = if (c.isNull(color)) null else c.getInt(color),
                            location = if (c.isNull(location)) null else c.getString(location),
                            declined = !c.isNull(status) && c.getInt(status) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
                        )
                    }
                }
                CalendarState.Events(upcomingEvents(instances, now, zone), now, zone)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                CalendarState.NoPermission
            } catch (e: Exception) {
                Log.w(TAG, "Calendar unreadable", e)
                CalendarState.Unreadable
            }
        }

        /** Opens [event] in the calendar app, at the instance shown (the times as the provider stores them). */
        fun eventIntent(event: UpcomingEvent): Intent =
            Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.eventId))
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.rawBegin)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.rawEnd)
                .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, event.allDay)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens the calendar app at [at] (epoch ms). */
        fun calendarIntent(at: Long): Intent =
            Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").also { ContentUris.appendId(it, at) }.build())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
