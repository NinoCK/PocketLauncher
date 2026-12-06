package io.github.ninock.pocketlauncher.core.glance

import io.github.ninock.pocketlauncher.core.panel.UpcomingEvent
import io.github.ninock.pocketlauncher.core.weather.CachedWeather
import io.github.ninock.pocketlauncher.core.weather.CurrentWeather
import io.github.ninock.pocketlauncher.core.weather.Forecast
import io.github.ninock.pocketlauncher.core.weather.HourWeather
import io.github.ninock.pocketlauncher.core.weather.WeatherPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AtAGlanceTest {
    private val zone = ZoneId.of("Europe/Athens")
    private fun at(day: Int, hour: Int, minute: Int = 0) = ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
    private val now = at(6, 9)
    private val hour = 3_600_000L

    private fun event(id: Long, start: Long, end: Long = start + hour, allDay: Boolean = false, title: String = "E$id") =
        UpcomingEvent(id, title, start, end, allDay, null, null, start, end)

    @Test fun day_countsFromToday() {
        assertEquals(GlanceDay.TODAY, glanceDay(at(6, 23, 59), now, zone))
        assertEquals(GlanceDay.TOMORROW, glanceDay(at(7, 0), now, zone))
        assertEquals(GlanceDay.LATER, glanceDay(at(8, 0), now, zone))
        assertEquals(GlanceDay.TODAY, glanceDay(at(5, 12), now, zone))
    }

    @Test fun event_isTheFirstWithinTheWindow() {
        val shown = glanceEvent(listOf(event(1, at(6, 11)), event(2, at(6, 15))), now, zone)!!
        assertEquals(1L, shown.event.eventId)
        assertEquals(GlanceDay.TODAY, shown.day)
        assertFalse(shown.inProgress)
    }

    @Test fun event_pastTheWindowIsNotShown() {
        assertNull(glanceEvent(listOf(event(1, now + GLANCE_EVENT_WINDOW_MS)), now, zone))
        assertEquals(1L, glanceEvent(listOf(event(1, now + GLANCE_EVENT_WINDOW_MS - 1)), now, zone)!!.event.eventId)
    }

    @Test fun event_tomorrowMorningIsTomorrow() {
        assertEquals(GlanceDay.TOMORROW, glanceEvent(listOf(event(1, at(7, 8))), now, zone)!!.day)
    }

    @Test fun event_inProgressIsToday() {
        val shown = glanceEvent(listOf(event(1, at(6, 8), at(6, 10))), now, zone)!!
        assertTrue(shown.inProgress)
        assertEquals(GlanceDay.TODAY, shown.day)
    }

    @Test fun event_endedOnesAreLeftOut() {
        assertNull(glanceEvent(listOf(event(1, at(6, 7), at(6, 8))), now, zone))
        assertNull(glanceEvent(emptyList(), now, zone))
    }

    @Test fun event_timedBeatsAllDay() {
        val allDay = event(1, at(6, 0), at(7, 0), allDay = true)
        val timed = event(2, at(6, 18))
        assertEquals(2L, glanceEvent(listOf(allDay, timed), now, zone)!!.event.eventId)
        val alone = glanceEvent(listOf(allDay), now, zone)!!
        assertEquals(1L, alone.event.eventId)
        assertFalse(alone.inProgress)
        assertEquals(GlanceDay.TODAY, alone.day)
    }

    @Test fun alarm_pastOrMissingIsNull() {
        assertNull(glanceAlarm(null, now, zone))
        assertNull(glanceAlarm(now, now, zone))
        assertEquals(GlanceAlarm(at(7, 7), GlanceDay.TOMORROW), glanceAlarm(at(7, 7), now, zone))
        assertEquals(GlanceDay.LATER, glanceAlarm(at(9, 7), now, zone)!!.day)
    }

    @Test fun rows_followTheHeight() {
        assertEquals(1, glanceRowCapacity(GLANCE_TWO_ROWS_MIN_DP - 1))
        assertEquals(2, glanceRowCapacity(GLANCE_TWO_ROWS_MIN_DP))
    }

    private fun cached(fetchedAt: Long, hours: List<HourWeather> = emptyList()) = CachedWeather(
        fetchedAt,
        WeatherPlace("", 0.0, 0.0),
        true,
        Forecast(0.0, 0.0, current = CurrentWeather(fetchedAt / 1000, 10.0, code = 3, isDay = true), hourly = hours),
    )

    @Test fun weather_usesTheHourNowFallsIn() {
        val h = HourWeather(now / 1000, 14.0, 0, isDay = false)
        assertEquals(GlanceWeather(14.0, 0, false), glanceWeather(cached(now - hour, listOf(h)), now))
    }

    @Test fun weather_fallsBackToCurrentAndLeavesOutOldForecasts() {
        assertEquals(GlanceWeather(10.0, 3, true), glanceWeather(cached(now - hour), now))
        assertNull(glanceWeather(cached(now - GLANCE_WEATHER_MAX_AGE_MS - 1), now))
    }

    @Test fun refresh_isTheEarliestOfMidnightTheShownEventAndAnEntering() {
        val upcoming = event(1, at(6, 12))
        val shown = glanceEvent(listOf(upcoming), now, zone)
        assertEquals(at(6, 12), nextGlanceRefresh(listOf(upcoming), shown, now, zone))
        val running = event(1, at(6, 8), at(6, 10))
        assertEquals(at(6, 10), nextGlanceRefresh(listOf(running), glanceEvent(listOf(running), now, zone), now, zone))
        assertEquals(at(7, 0), nextGlanceRefresh(emptyList(), null, now, zone))
        val far = event(2, at(8, 3))
        assertEquals(at(7, 0), nextGlanceRefresh(listOf(far), null, now, zone))
        val late = event(3, at(7, 20))
        assertEquals(at(6, 20), nextGlanceRefresh(listOf(late), null, at(6, 17), zone))
    }
}
