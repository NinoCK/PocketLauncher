package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class CalendarTest {
    private val la = ZoneId.of("America/Los_Angeles")
    private val athens = ZoneId.of("Europe/Athens")
    private val tokyo = ZoneId.of("Asia/Tokyo")

    private fun utcMidnight(date: String): Long = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun at(dateTime: String, zone: ZoneId): Long = LocalDateTime.parse(dateTime).atZone(zone).toInstant().toEpochMilli()

    private fun localDate(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    private fun allDay(id: Long, first: String, daysLong: Int = 1, title: String = "All day $id") =
        CalendarInstance(id, title, utcMidnight(first), utcMidnight(LocalDate.parse(first).plusDays(daysLong.toLong()).toString()), allDay = true)

    private fun timed(id: Long, start: String, end: String, zone: ZoneId, title: String = "Event $id", declined: Boolean = false) =
        CalendarInstance(id, title, at(start, zone), at(end, zone), allDay = false, declined = declined)

    @Test fun allDay_movesFromUtcMidnightToLocalMidnight_westAndEastOfUtc() {
        // Monday 30 November 2026, stored at 00:00 UTC: still Sunday afternoon in Los Angeles.
        val stored = utcMidnight("2026-11-30")
        assertEquals(DayOfWeek.SUNDAY, localDate(stored, la).dayOfWeek)
        val local = allDayToLocal(stored, la)
        assertEquals(at("2026-11-30T00:00", la), local)
        assertEquals(DayOfWeek.MONDAY, localDate(local, la).dayOfWeek)
        // East of UTC the stored instant is already Monday, but at 02:00 or 09:00; it moves to that day's midnight.
        assertEquals(at("2026-11-30T00:00", athens), allDayToLocal(stored, athens))
        assertEquals(at("2026-11-30T00:00", tokyo), allDayToLocal(stored, tokyo))
        assertEquals(stored, allDayToLocal(stored, ZoneOffset.UTC))
    }

    @Test fun allDay_acrossADaylightSavingChange_staysOnItsDay() {
        // Los Angeles leaves daylight saving on 1 November 2026.
        val local = allDayToLocal(utcMidnight("2026-11-01"), la)
        assertEquals(LocalDate.parse("2026-11-01"), localDate(local, la))
        assertEquals(0, Instant.ofEpochMilli(local).atZone(la).hour)
    }

    @Test fun theQuery_startsADayEarly_andLooksAWeekAhead() {
        val now = at("2026-11-28T18:30", la)
        val window = calendarQueryWindow(now, la)
        assertEquals(at("2026-11-27T00:00", la), window.first)
        assertTrue("at least seven days ahead", window.last >= now + 7 * DAY)
        // Today's all-day event, stored from 28 Nov 00:00 UTC (27 Nov, 16:00 here), is inside the window.
        assertTrue(utcMidnight("2026-11-28") in window)
    }

    @Test fun todaysAllDayEvent_westOfUtc_isShownForToday_evenAfterItsUtcEnd() {
        // 18:30 in Los Angeles is 02:30 UTC the next day: in UTC terms today's all-day event is over.
        val now = at("2026-11-28T18:30", la)
        val events = upcomingEvents(listOf(allDay(1, "2026-11-28")), now, la)
        assertEquals(1, events.size)
        val event = events.single()
        assertEquals(at("2026-11-28T00:00", la), event.start)
        assertEquals(at("2026-11-29T00:00", la), event.end)
        assertEquals(0, dayOffset(event, now, la))
        assertEquals("opening it passes the stored times", utcMidnight("2026-11-28"), event.rawBegin)
    }

    @Test fun yesterdaysAllDayEvent_isGone_andTomorrowsIsListedForTomorrow() {
        val now = at("2026-11-28T09:00", la)
        val events = upcomingEvents(listOf(allDay(1, "2026-11-27"), allDay(2, "2026-11-29")), now, la)
        assertEquals(listOf(2L), events.map { it.eventId })
        assertEquals(1, dayOffset(events.single(), now, la))
    }

    @Test fun upcoming_keepsWhatIsOnOrAhead_inStartOrder_upToFive() {
        val now = at("2026-11-28T12:00", athens)
        val instances = listOf(
            timed(1, "2026-11-28T09:00", "2026-11-28T10:00", athens), // over
            timed(2, "2026-11-28T11:30", "2026-11-28T12:30", athens), // on now
            timed(3, "2026-11-28T15:00", "2026-11-28T16:00", athens),
            allDay(4, "2026-11-29"),
            timed(5, "2026-11-29T08:00", "2026-11-29T09:00", athens),
            timed(6, "2026-12-01T08:00", "2026-12-01T09:00", athens, declined = true),
            timed(7, "2026-12-02T08:00", "2026-12-02T09:00", athens),
            timed(8, "2026-12-03T08:00", "2026-12-03T09:00", athens),
            timed(9, "2026-12-06T08:00", "2026-12-06T09:00", athens), // beyond seven days
        )
        val events = upcomingEvents(instances, now, athens)
        assertEquals(listOf(2L, 3L, 4L, 5L, 7L), events.map { it.eventId })
        assertEquals(listOf(0, 0, 1, 1, 4), events.map { dayOffset(it, now, athens) })
        assertEquals(listOf(2L, 3L, 4L, 5L, 7L, 8L), upcomingEvents(instances, now, athens, limit = 10).map { it.eventId })
    }

    @Test fun aDaysAllDayEvents_comeBeforeItsTimedOnes_thenByTitle() {
        val now = at("2026-11-28T00:30", athens)
        val events = upcomingEvents(
            listOf(
                timed(1, "2026-11-28T00:00", "2026-11-28T01:00", athens, title = "Alpha"),
                allDay(2, "2026-11-28", title = "zeta"),
                allDay(3, "2026-11-28", title = "Beta"),
            ),
            now,
            athens,
        )
        assertEquals(listOf(3L, 2L, 1L), events.map { it.eventId })
    }

    @Test fun aMultiDayAllDayEvent_thatBeganEarlier_isListedToday() {
        val now = at("2026-11-28T10:00", la)
        val event = upcomingEvents(listOf(allDay(1, "2026-11-26", daysLong = 4)), now, la).single()
        assertEquals(at("2026-11-26T00:00", la), event.start)
        assertEquals(at("2026-11-30T00:00", la), event.end)
        assertEquals(0, dayOffset(event, now, la))
    }

    @Test fun oddRows_areMadeSafe() {
        val now = at("2026-11-28T10:00", athens)
        val zeroLength = CalendarInstance(1, "  Holiday ", utcMidnight("2026-11-28"), utcMidnight("2026-11-28"), allDay = true, location = "  ")
        val event = upcomingEvents(listOf(zeroLength), now, athens).single()
        assertEquals("an all-day row still covers its day", at("2026-11-29T00:00", athens), event.end)
        assertEquals("Holiday", event.title)
        assertEquals(null, event.location)
        val untitled = CalendarInstance(2, null, at("2026-11-28T11:00", athens), at("2026-11-28T12:00", athens), allDay = false)
        assertEquals("", upcomingEvents(listOf(untitled), now, athens).single().title)
        // The same instance twice (a provider quirk) is listed once.
        assertEquals(1, upcomingEvents(listOf(untitled, untitled), now, athens).size)
    }

    @Test fun theCardLooksAgain_whenTheFirstEventEnds_orAtMidnight() {
        val now = at("2026-11-28T12:00", athens)
        val events = upcomingEvents(
            listOf(timed(1, "2026-11-28T11:00", "2026-11-28T13:00", athens), timed(2, "2026-11-28T15:00", "2026-11-28T16:00", athens)),
            now,
            athens,
        )
        assertEquals(at("2026-11-28T13:00", athens), nextCalendarRefresh(events, now, athens))
        assertEquals(at("2026-11-29T00:00", athens), nextCalendarRefresh(emptyList(), now, athens))
        val late = at("2026-11-28T23:00", athens)
        assertEquals(at("2026-11-29T00:00", athens), nextCalendarRefresh(upcomingEvents(listOf(allDay(3, "2026-11-28")), late, athens), late, athens))
    }

    @Test fun dayHeadings_countFromToday() {
        val now = at("2026-11-28T23:59", la)
        assertEquals(LocalDate.parse("2026-11-28"), dayOf(now, la, 0))
        assertEquals(LocalDate.parse("2026-11-30"), dayOf(now, la, 2))
    }

    private companion object {
        const val DAY = 24 * 60 * 60_000L
    }
}
