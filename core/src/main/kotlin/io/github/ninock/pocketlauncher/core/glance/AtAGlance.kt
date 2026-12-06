package io.github.ninock.pocketlauncher.core.glance

import io.github.ninock.pocketlauncher.core.panel.UpcomingEvent
import io.github.ninock.pocketlauncher.core.weather.CachedWeather
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/*
 * The "At a glance" widget's choices (release 2, L8): which calendar event, alarm and weather it shows, and when it
 * should look again. The widget itself (RemoteViews, broadcasts) is in the app; everything it has to decide is here.
 */

/** How far ahead the widget looks for an event: an event starting later than this isn't "next" yet. */
const val GLANCE_EVENT_WINDOW_MS = 24 * 60 * 60_000L

/** How old a forecast may be before the widget leaves the weather out (the search bar's chip greys it at 3 hours). */
const val GLANCE_WEATHER_MAX_AGE_MS = 6 * 60 * 60_000L

/** The height, in dp, from which the widget has room for two rows under the date; below it, one. */
const val GLANCE_TWO_ROWS_MIN_DP = 100

/** Which day a moment falls on, counted from today. */
enum class GlanceDay { TODAY, TOMORROW, LATER }

/** The day [at] falls on in [zone], as seen at [now]. A moment already past counts as today. */
fun glanceDay(at: Long, now: Long, zone: ZoneId): GlanceDay {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(today, day)) {
        in Long.MIN_VALUE..0L -> GlanceDay.TODAY
        1L -> GlanceDay.TOMORROW
        else -> GlanceDay.LATER
    }
}

/**
 * The event the widget shows: [event], on [day]. [inProgress] is true for a timed event that has started and not yet
 * ended; the widget then says "Now" rather than a time.
 */
data class GlanceEvent(val event: UpcomingEvent, val day: GlanceDay, val inProgress: Boolean)

/**
 * The next event within [GLANCE_EVENT_WINDOW_MS] of [now], from [events] (the calendar card's events, in start order):
 * one not over yet that starts before the window's end. A timed event is preferred to an all-day one, since the widget
 * shows a time; an all-day event shows only when no timed one is near. Null when there is none.
 */
fun glanceEvent(events: List<UpcomingEvent>, now: Long, zone: ZoneId): GlanceEvent? {
    val near = events.filter { it.end > now && it.start < now + GLANCE_EVENT_WINDOW_MS }
    val event = near.firstOrNull { !it.allDay } ?: near.firstOrNull() ?: return null
    return GlanceEvent(
        event = event,
        day = glanceDay(maxOf(event.start, now), now, zone),
        inProgress = !event.allDay && event.start <= now,
    )
}

/** The next alarm, at [at] (epoch ms), on [day]. */
data class GlanceAlarm(val at: Long, val day: GlanceDay)

/** The alarm set for [triggerTime] (epoch ms) as the widget shows it at [now]; null for none, or one already past. */
fun glanceAlarm(triggerTime: Long?, now: Long, zone: ZoneId): GlanceAlarm? =
    triggerTime?.takeIf { it > now }?.let { GlanceAlarm(it, glanceDay(it, now, zone)) }

/** How many rows of event and alarm fit under the date in a widget [heightDp] tall. */
fun glanceRowCapacity(heightDp: Int): Int = if (heightDp >= GLANCE_TWO_ROWS_MIN_DP) 2 else 1

/** What the widget shows of the weather: the temperature in °C, a WMO [code], and whether the sun is up. */
data class GlanceWeather(val temperatureC: Double, val code: Int, val isDay: Boolean)

/**
 * The weather the widget shows from the kept forecast at [now]: the forecast's hour that [now] falls in when it has
 * one (the "current" conditions are as old as the fetch), else its current conditions. Null when the forecast is
 * older than [GLANCE_WEATHER_MAX_AGE_MS].
 */
fun glanceWeather(cached: CachedWeather, now: Long): GlanceWeather? {
    if (now - cached.fetchedAt > GLANCE_WEATHER_MAX_AGE_MS) return null
    val seconds = Math.floorDiv(now, 1000L)
    val hour = cached.forecast.hourly.firstOrNull { seconds >= it.time && seconds < it.time + 3600 }
    if (hour != null) return GlanceWeather(hour.temperatureC, hour.code, hour.isDay)
    val current = cached.forecast.current
    return GlanceWeather(current.temperatureC, current.code, current.isDay)
}

/**
 * When the widget should look again with nothing else having told it, after [now]: the next local midnight (the date
 * changes), the moment the shown event starts or ends, and the moment an event not yet shown comes within the window.
 */
fun nextGlanceRefresh(events: List<UpcomingEvent>, shown: GlanceEvent?, now: Long, zone: ZoneId): Long {
    val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val change = shown?.event?.let { if (it.start > now) it.start else it.end }
    val entering = events.asSequence().map { it.start - GLANCE_EVENT_WINDOW_MS }.filter { it > now }.minOrNull()
    return listOfNotNull(midnight, change, entering).min()
}
