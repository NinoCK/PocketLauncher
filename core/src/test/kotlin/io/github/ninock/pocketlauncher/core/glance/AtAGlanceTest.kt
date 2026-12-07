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

    // --- Day ---

    @Test fun day_isTheCalendarDate_notTwentyFourHourSteps() {
        // Athens' clocks went back on 2026-10-25 (a 25-hour day): 00:10 on the 26th is tomorrow, 24 h 40 min away.
        val lateNight = ZonedDateTime.of(2026, 10, 25, 23, 50, 0, 0, zone).toInstant().toEpochMilli()
        val earlier = ZonedDateTime.of(2026, 10, 25, 0, 10, 0, 0, zone).toInstant().toEpochMilli()
        val nextDay = ZonedDateTime.of(2026, 10, 26, 0, 10, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(GlanceDay.TOMORROW, glanceDay(nextDay, earlier, zone))
        assertEquals(GlanceDay.TOMORROW, glanceDay(nextDay, lateNight, zone))
        assertEquals(GlanceDay.TODAY, glanceDay(lateNight, earlier, zone))
    }

    @Test fun day_isLaterFromTheDayAfterTomorrow_acrossAMonthEnd() {
        val newYearsEve = ZonedDateTime.of(2026, 12, 31, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(GlanceDay.TOMORROW, glanceDay(ZonedDateTime.of(2027, 1, 1, 8, 0, 0, 0, zone).toInstant().toEpochMilli(), newYearsEve, zone))
        assertEquals(GlanceDay.LATER, glanceDay(ZonedDateTime.of(2027, 1, 2, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), newYearsEve, zone))
    }

    @Test fun day_followsTheZoneGiven_notTheDeviceOne() {
        // 22:30 UTC is already tomorrow in Athens (UTC+2 in winter), still today in UTC.
        val at = ZonedDateTime.of(2026, 12, 6, 22, 30, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        val noon = ZonedDateTime.of(2026, 12, 6, 12, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(GlanceDay.TODAY, glanceDay(at, noon, ZoneId.of("UTC")))
        assertEquals(GlanceDay.TOMORROW, glanceDay(at, noon, zone))
    }

    // --- Event ---

    @Test fun event_endingExactlyNow_isOver_andOneStartingExactlyNowIsInProgress() {
        assertNull(glanceEvent(listOf(event(1, now - hour, now)), now, zone))
        val starting = glanceEvent(listOf(event(1, now, now + hour)), now, zone)!!
        assertTrue(starting.inProgress)
        assertEquals(GlanceDay.TODAY, starting.day)
    }

    @Test fun event_allDayInProgress_isNeverNow() {
        val today = event(1, at(6, 0), at(7, 0), allDay = true)
        assertFalse(glanceEvent(listOf(today), now, zone)!!.inProgress)
    }

    @Test fun event_anAllDayOneTomorrow_isTomorrow_andShownOnlyWhenItsStartIsWithinTheWindow() {
        val tomorrow = event(1, at(7, 0), at(8, 0), allDay = true)
        assertEquals(GlanceDay.TOMORROW, glanceEvent(listOf(tomorrow), now, zone)!!.day)
        // 09:00 now: tomorrow's midnight is 15 h away, inside the window; the day after's is 39 h away, outside.
        assertNull(glanceEvent(listOf(event(2, at(8, 0), at(9, 0), allDay = true)), now, zone))
    }

    @Test fun event_startedYesterdayAndStillRunning_isTodays_andInProgress() {
        val overnight = event(1, at(5, 22), at(6, 10))
        val shown = glanceEvent(listOf(overnight), now, zone)!!
        assertEquals(GlanceDay.TODAY, shown.day)
        assertTrue(shown.inProgress)
    }

    @Test fun event_whenNoneIsTimed_theFirstAllDayOneIsShown_andOnlyTheNearOnesAreConsidered() {
        val far = event(9, now + GLANCE_EVENT_WINDOW_MS, now + GLANCE_EVENT_WINDOW_MS + hour)
        val firstAllDay = event(1, at(6, 0), at(7, 0), allDay = true)
        val secondAllDay = event(2, at(6, 0), at(7, 0), allDay = true)
        assertEquals(1L, glanceEvent(listOf(firstAllDay, secondAllDay, far), now, zone)!!.event.eventId)
    }

    @Test fun event_aTimedOneOutsideTheWindow_doesNotBeatANearAllDayOne() {
        val allDay = event(1, at(6, 0), at(7, 0), allDay = true)
        val tooFar = event(2, now + GLANCE_EVENT_WINDOW_MS, now + GLANCE_EVENT_WINDOW_MS + hour)
        assertEquals(1L, glanceEvent(listOf(allDay, tooFar), now, zone)!!.event.eventId)
    }

    // --- Alarm ---

    @Test fun alarm_aMillisecondAhead_isToday_andOneAfterMidnightIsTomorrow() {
        assertEquals(GlanceAlarm(now + 1, GlanceDay.TODAY), glanceAlarm(now + 1, now, zone))
        assertEquals(GlanceAlarm(at(7, 0), GlanceDay.TOMORROW), glanceAlarm(at(7, 0), now, zone))
        assertNull(glanceAlarm(now - 1, now, zone))
    }

    // --- Weather ---

    @Test fun weather_theHourBeginsAtItsStart_andEndsBeforeTheNextOne() {
        val hours = listOf(
            HourWeather(now / 1000 - 3600, 5.0, 1, isDay = true),
            HourWeather(now / 1000, 6.0, 2, isDay = true),
            HourWeather(now / 1000 + 3600, 7.0, 3, isDay = false),
        )
        val cache = cached(now - hour, hours)
        assertEquals(6.0, glanceWeather(cache, now)!!.temperatureC, 0.0)
        // The last millisecond of the hour is still it, the first of the next is the next.
        assertEquals(6.0, glanceWeather(cache, now + 3_599_999)!!.temperatureC, 0.0)
        assertEquals(7.0, glanceWeather(cache, now + 3_600_000)!!.temperatureC, 0.0)
        assertEquals(5.0, glanceWeather(cache, now - 1)!!.temperatureC, 0.0)
    }

    @Test fun weather_aTimeBeforeEveryHour_orAfterThemAll_fallsBackToCurrentConditions() {
        val hours = listOf(HourWeather(now / 1000 + 7200, 20.0, 0, isDay = true))
        assertEquals(GlanceWeather(10.0, 3, true), glanceWeather(cached(now - hour, hours), now))
        val past = listOf(HourWeather(now / 1000 - 7200, 20.0, 0, isDay = true))
        assertEquals(GlanceWeather(10.0, 3, true), glanceWeather(cached(now - hour, past), now))
    }

    @Test fun weather_aForecastExactlyAtTheMaximumAge_isStillShown_andANewerOneAlwaysIs() {
        assertEquals(GlanceWeather(10.0, 3, true), glanceWeather(cached(now - GLANCE_WEATHER_MAX_AGE_MS), now))
        assertEquals(GlanceWeather(10.0, 3, true), glanceWeather(cached(now), now))
        assertEquals(GlanceWeather(10.0, 3, true), glanceWeather(cached(now + hour), now))
    }

    // --- Refresh ---

    @Test fun refresh_anEventStartingRightNow_isAskedAboutAtItsEnd() {
        val starting = event(1, now, now + hour)
        assertEquals(now + hour, nextGlanceRefresh(listOf(starting), glanceEvent(listOf(starting), now, zone), now, zone))
    }

    @Test fun refresh_midnight_winsWhenTheShownEventEndsAfterIt() {
        val late = event(1, at(6, 8), at(7, 2))
        assertEquals(at(7, 0), nextGlanceRefresh(listOf(late), glanceEvent(listOf(late), now, zone), now, zone))
    }

    @Test fun refresh_anEventEnteringTheWindowExactlyNow_isNotAskedAbout() {
        // It enters at the moment [now] is: it is already in, so the next look is the next midnight.
        val entering = event(1, now + GLANCE_EVENT_WINDOW_MS)
        assertEquals(at(7, 0), nextGlanceRefresh(listOf(entering), null, now, zone))
        // One millisecond later it enters a millisecond from now, and that moment is the next look.
        assertEquals(now + 1, nextGlanceRefresh(listOf(event(1, now + GLANCE_EVENT_WINDOW_MS + 1)), null, now, zone))
    }

    @Test fun refresh_ofSeveralEntering_isTheEarliest() {
        val events = listOf(event(2, at(7, 20)), event(1, at(7, 18)), event(3, at(7, 22)))
        assertEquals(at(6, 18), nextGlanceRefresh(events, null, at(6, 17), zone))
    }

    @Test fun refresh_nearMidnight_isTheMidnightAfterTheOneNow_andOnShortAndLongDaysToo() {
        val atMidnight = at(6, 0)
        assertEquals(at(7, 0), nextGlanceRefresh(emptyList(), null, atMidnight, zone))
        // Athens' day of 2027-03-28 has 23 hours: from 00:30 the next midnight is 22.5 real hours away.
        val springDay = ZonedDateTime.of(2027, 3, 28, 0, 30, 0, 0, zone).toInstant().toEpochMilli()
        val nextMidnight = ZonedDateTime.of(2027, 3, 29, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(nextMidnight, nextGlanceRefresh(emptyList(), null, springDay, zone))
        assertEquals(22L * hour + hour / 2, nextMidnight - springDay)
    }
}
