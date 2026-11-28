package io.github.ninock.pocketlauncher.core.panel

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * One row of `CalendarContract.Instances`, as stored: [begin] and [end] in epoch ms. An all-day instance is stored at
 * UTC midnight (its [end] the next UTC midnight after its last day). [color] is the event's display colour (ARGB), and
 * [declined] is true when the user declined the invitation.
 */
data class CalendarInstance(
    val eventId: Long,
    val title: String?,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val color: Int? = null,
    val location: String? = null,
    val declined: Boolean = false,
)

/**
 * An event the calendar card shows, in local time: [start] and [end] in epoch ms (an all-day event from its local
 * midnights), and [rawBegin] / [rawEnd] as stored, which is what opening the event passes to the calendar app.
 */
data class UpcomingEvent(
    val eventId: Long,
    val title: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean,
    val color: Int?,
    val location: String?,
    val rawBegin: Long,
    val rawEnd: Long,
)

/** How many days ahead the calendar card looks (spec §6.7). */
const val CALENDAR_DAYS = 7

/** The most events the calendar card shows. */
const val CALENDAR_LIMIT = 5

/**
 * An all-day instant, stored at UTC midnight of its day, at the same day's local midnight in [zone]. Without this the
 * weekday is wrong west of UTC: Monday 00:00 UTC is still Sunday afternoon in California.
 */
fun allDayToLocal(utcMillis: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

/**
 * The span to ask `CalendarContract.Instances` for at [now]: from local midnight a day early (an all-day event of
 * today is stored from today's UTC midnight, which west of UTC is still yesterday here, and may have "ended" in UTC
 * terms already) to [days] days ahead, with a day's margin for all-day events east of UTC.
 */
fun calendarQueryWindow(now: Long, zone: ZoneId, days: Int = CALENDAR_DAYS): LongRange {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val begin = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = Instant.ofEpochMilli(now).plus((days + 1).toLong(), ChronoUnit.DAYS).toEpochMilli()
    return begin..end
}

/**
 * The calendar card's events at [now] in [zone] (spec §6.7): all-day instances moved from UTC midnight to local
 * midnight, then those not over yet and starting within [days] days, declined ones left out, in start order (all-day
 * events of a day before its timed ones, then by title), at most [limit].
 */
fun upcomingEvents(
    instances: List<CalendarInstance>,
    now: Long,
    zone: ZoneId,
    days: Int = CALENDAR_DAYS,
    limit: Int = CALENDAR_LIMIT,
): List<UpcomingEvent> {
    val horizon = Instant.ofEpochMilli(now).plus(days.toLong(), ChronoUnit.DAYS).toEpochMilli()
    return instances.asSequence()
        .filter { !it.declined }
        .map { it.toLocal(zone) }
        .filter { it.end > now && it.start < horizon }
        .distinctBy { Triple(it.eventId, it.start, it.end) }
        .sortedWith(compareBy<UpcomingEvent>({ it.start }, { !it.allDay }, { it.title.lowercase() }, { it.eventId }))
        .take(limit)
        .toList()
}

private fun CalendarInstance.toLocal(zone: ZoneId): UpcomingEvent {
    val start = if (allDay) allDayToLocal(begin, zone) else begin
    var finish = if (allDay) allDayToLocal(end, zone) else end
    // A zero-length all-day row still covers its day; a timed one ends where it starts.
    if (allDay && finish <= start) finish = Instant.ofEpochMilli(start).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    if (finish < start) finish = start
    return UpcomingEvent(
        eventId = eventId,
        title = title?.trim().orEmpty(),
        start = start,
        end = finish,
        allDay = allDay,
        color = color,
        location = location?.trim()?.takeIf { it.isNotEmpty() },
        rawBegin = begin,
        rawEnd = end,
    )
}

/**
 * Which day [event] is listed under, counted from today in [zone] at [now]: 0 for today (also for an event that began
 * earlier and goes on), 1 for tomorrow, and so on.
 */
fun dayOffset(event: UpcomingEvent, now: Long, zone: ZoneId): Int {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(event.start).atZone(zone).toLocalDate()
    return ChronoUnit.DAYS.between(today, day).toInt().coerceAtLeast(0)
}

/** The local date [dayOffset] days after today at [now], for the card's day headings. */
fun dayOf(now: Long, zone: ZoneId, dayOffset: Int): LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(dayOffset.toLong())

/**
 * When the calendar card should look again, with nothing changed in the calendar itself: when the first event shown
 * ends (another may take its place), or at the next local midnight (the day headings move on), whichever comes first.
 */
fun nextCalendarRefresh(events: List<UpcomingEvent>, now: Long, zone: ZoneId): Long {
    val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val firstEnd = events.asSequence().map { it.end }.filter { it > now }.minOrNull() ?: Long.MAX_VALUE
    return minOf(midnight, firstEnd)
}
