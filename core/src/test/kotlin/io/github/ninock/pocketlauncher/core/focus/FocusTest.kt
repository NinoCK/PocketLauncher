package io.github.ninock.pocketlauncher.core.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class FocusTest {
    private val athens = ZoneId.of("Europe/Athens")
    private val utc = ZoneId.of("UTC")
    private val newYork = ZoneId.of("America/New_York")

    private fun at(dateTime: String, zone: ZoneId = utc): Long = LocalDateTime.parse(dateTime).atZone(zone).toInstant().toEpochMilli()

    private fun minutes(hhmm: String): Int = hhmm.substringBefore(':').toInt() * 60 + hhmm.substringAfter(':').toInt()

    private fun schedule(
        days: Set<DayOfWeek>,
        start: String,
        end: String,
        id: String = "s",
        enabled: Boolean = true,
    ) = FocusSchedule(id, "Focus", days, minutes(start), minutes(end), enabled)

    private val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    // 2026-12-07 is a Monday.

    @Test fun sameDayRange_isActiveFromTheStartUpToButNotIncludingTheEnd() {
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "17:00")))
        assertFalse(focusStatus(config, at("2026-12-07T08:59"), utc).active)
        assertTrue(focusStatus(config, at("2026-12-07T09:00"), utc).active)
        assertTrue(focusStatus(config, at("2026-12-07T16:59"), utc).active)
        assertFalse(focusStatus(config, at("2026-12-07T17:00"), utc).active)
    }

    @Test fun sameDayRange_onlyOnItsDays() {
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "17:00")))
        // Saturday the 12th.
        assertFalse(focusStatus(config, at("2026-12-12T12:00"), utc).active)
        assertTrue(focusStatus(config, at("2026-12-11T12:00"), utc).active)
    }

    @Test fun overnightRange_runsPastMidnight_andBelongsToTheDayItStarts() {
        // Friday only: 22:00 to 07:00.
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.FRIDAY), "22:00", "07:00")))
        assertFalse(focusStatus(config, at("2026-12-11T21:59"), utc).active)
        assertTrue(focusStatus(config, at("2026-12-11T22:00"), utc).active)
        assertTrue(focusStatus(config, at("2026-12-12T03:00"), utc).active)
        assertTrue(focusStatus(config, at("2026-12-12T06:59"), utc).active)
        assertFalse(focusStatus(config, at("2026-12-12T07:00"), utc).active)
        // Friday's early morning belongs to Thursday's night, which is not chosen.
        assertFalse(focusStatus(config, at("2026-12-11T03:00"), utc).active)
        // Saturday evening belongs to Saturday, not chosen.
        assertFalse(focusStatus(config, at("2026-12-12T23:00"), utc).active)
    }

    @Test fun overnightRange_endsOnTheNextMorning() {
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.FRIDAY), "22:00", "07:00")))
        assertEquals(at("2026-12-12T07:00"), focusStatus(config, at("2026-12-11T23:00"), utc).untilMillis)
        assertEquals(at("2026-12-12T07:00"), focusStatus(config, at("2026-12-12T02:00"), utc).untilMillis)
    }

    @Test fun overnightRange_acrossTheWeekEnd_sundayNightEndsMondayMorning() {
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.SUNDAY), "23:00", "06:00")))
        assertTrue(focusStatus(config, at("2026-12-07T05:00"), utc).active)
        assertEquals(at("2026-12-07T06:00"), focusStatus(config, at("2026-12-07T05:00"), utc).untilMillis)
    }

    @Test fun disabled_emptyAndDaylessSchedules_neverActive() {
        val times = listOf(at("2026-12-07T10:00"), at("2026-12-07T23:30"), at("2026-12-07T00:30"))
        val never = listOf(
            schedule(weekdays, "09:00", "17:00", enabled = false),
            schedule(weekdays, "09:00", "09:00"),
            schedule(emptySet(), "09:00", "17:00"),
        )
        for (s in never) for (t in times) assertFalse("$s at $t", focusStatus(FocusConfig(listOf(s)), t, utc).active)
    }

    @Test fun times_areWallClock_soTheHoursHoldAcrossTheSpringForwardChange() {
        // Athens moved to summer time on Sunday 2027-03-28 at 03:00 (clocks to 04:00). 22:00-07:00 still means those hours.
        val config = FocusConfig(listOf(schedule(DayOfWeek.entries.toSet(), "22:00", "07:00")))
        val during = at("2027-03-28T05:00", athens)
        assertTrue(focusStatus(config, during, athens).active)
        // 04:00 local is the first hour after the gap, and the end is 07:00 local, three real hours later.
        assertEquals(at("2027-03-28T07:00", athens), focusStatus(config, during, athens).untilMillis)
        assertEquals(3L * 60 * 60 * 1000, at("2027-03-28T07:00", athens) - at("2027-03-28T04:00", athens))
        assertFalse(focusStatus(config, at("2027-03-28T07:00", athens), athens).active)
    }

    @Test fun times_areWallClock_soTheHoursHoldAcrossTheFallBackChange() {
        // New York left summer time on Sunday 2026-11-01 at 02:00 (clocks back to 01:00): that night is an hour longer.
        val config = FocusConfig(listOf(schedule(DayOfWeek.entries.toSet(), "22:00", "07:00")))
        val night = at("2026-11-01T03:00", newYork)
        assertTrue(focusStatus(config, night, newYork).active)
        val until = focusStatus(config, night, newYork).untilMillis
        assertEquals(at("2026-11-01T07:00", newYork), until)
        // From 22:00 on Saturday to 07:00 on Sunday is nine wall-clock hours but ten real ones.
        assertEquals(10L * 60 * 60 * 1000, until!! - at("2026-10-31T22:00", newYork))
    }

    @Test fun anEndInsideASpringForwardGap_movesOnByTheGap() {
        // 02:30 does not exist in New York on 2027-03-14 (clocks go from 02:00 to 03:00).
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.SATURDAY), "23:00", "02:30")))
        val status = focusStatus(config, at("2027-03-14T00:30", newYork), newYork)
        assertTrue(status.active)
        assertEquals(at("2027-03-14T03:30", newYork), status.untilMillis)
    }

    @Test fun focusNow_untilATime_endsThere() {
        val now = at("2026-12-07T12:00")
        val config = FocusConfig(now = FocusNow.Until(now + 60 * 60_000))
        assertEquals(FocusStatus(true, now + 60 * 60_000), focusStatus(config, now, utc))
        assertFalse(focusStatus(config, now + 60 * 60_000, utc).active)
        assertFalse(focusStatus(config, now + 2 * 60 * 60_000, utc).active)
    }

    @Test fun focusNow_untilTurnedOff_hasNoEnd_andOutranksSchedules() {
        val now = at("2026-12-07T10:00")
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "17:00")), FocusNow.Indefinite)
        assertEquals(FocusStatus(true, null), focusStatus(config, now, utc))
        assertEquals(FocusStatus(true, null), focusStatus(FocusConfig(now = FocusNow.Indefinite), at("2026-12-12T03:00"), utc))
    }

    @Test fun focusIsOn_whenEitherIsActive_endingAtTheLaterEnd() {
        val now = at("2026-12-07T10:00")
        val schedules = listOf(schedule(weekdays, "09:00", "17:00"))
        assertEquals(at("2026-12-07T17:00"), focusStatus(FocusConfig(schedules, FocusNow.Until(at("2026-12-07T11:00"))), now, utc).untilMillis)
        assertEquals(at("2026-12-07T19:00"), focusStatus(FocusConfig(schedules, FocusNow.Until(at("2026-12-07T19:00"))), now, utc).untilMillis)
        // Focus now alone, outside the schedule.
        assertEquals(
            at("2026-12-07T21:00"),
            focusStatus(FocusConfig(schedules, FocusNow.Until(at("2026-12-07T21:00"))), at("2026-12-07T20:00"), utc).untilMillis,
        )
    }

    @Test fun backToBackSchedules_makeOneStretch() {
        val config = FocusConfig(
            listOf(
                schedule(weekdays, "09:00", "12:00", id = "a"),
                schedule(weekdays, "12:00", "15:00", id = "b"),
                schedule(weekdays, "15:00", "17:30", id = "c"),
            ),
        )
        assertEquals(at("2026-12-07T17:30"), focusStatus(config, at("2026-12-07T09:30"), utc).untilMillis)
    }

    @Test fun nothingActive_isOff() {
        assertEquals(FocusStatus.OFF, focusStatus(FocusConfig(), at("2026-12-07T10:00"), utc))
    }

    @Test fun pausedApps_areTheChosenOnes_whileFocusIsOn_exceptThoseAllowed() {
        val on = FocusStatus(true, 1_000_000L)
        val chosen = setOf("a", "b", "c")
        assertEquals(chosen, pausedApps(chosen, on, emptyMap(), 100L))
        assertEquals(setOf("a", "c"), pausedApps(chosen, on, mapOf("b" to 500L), 100L))
        // The allowance has run out at its end exactly.
        assertEquals(chosen, pausedApps(chosen, on, mapOf("b" to 500L), 500L))
        assertEquals(emptySet<String>(), pausedApps(chosen, FocusStatus.OFF, emptyMap(), 100L))
    }

    @Test fun anAllowance_lastsFiveMinutes_andDropsTheOnesOver() {
        val now = 10_000_000L
        val granted = grantAllowance(mapOf("old" to now - 1, "live" to now + 1000), "app", now)
        assertEquals(mapOf("live" to now + 1000, "app" to now + FOCUS_ALLOWANCE_MILLIS), granted)
        assertEquals(5 * 60_000L, FOCUS_ALLOWANCE_MILLIS)
    }

    @Test fun allowances_roundTripThroughTheirStoredForm_andSkipBadValues() {
        val allowances = mapOf("a/b#0" to 12345L)
        assertEquals(allowances, decodeAllowances(encodeAllowances(allowances)))
        assertEquals(mapOf("x" to 5L), decodeAllowances(mapOf("x" to "5", "y" to "soon")))
    }

    @Test fun focusNow_roundTripsThroughItsStoredForm_andReadsGarbageAsOff() {
        listOf(FocusNow.Off, FocusNow.Indefinite, FocusNow.Until(1_700_000_000_000L)).forEach {
            assertEquals(it, FocusNow.decode(FocusNow.encode(it)))
        }
        assertEquals(FocusNow.Off, FocusNow.decode("tomorrow"))
        assertNull((FocusNow.decode("") as? FocusNow.Until))
    }

    @Test fun minuteTicks_fallOnTheWholeMinute() {
        assertEquals(60_000L, millisToNextMinute(120_000L))
        assertEquals(1L, millisToNextMinute(179_999L))
        assertEquals(30_000L, millisToNextMinute(150_000L))
    }

    @Test fun schedules_roundTripThroughTheirStoredForm() {
        val schedules = listOf(
            FocusSchedule("a", "Sleep", setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY), 22 * 60, 7 * 60),
            FocusSchedule("b", "Work, 9 to 5", weekdays, 9 * 60, 17 * 60, enabled = false),
            FocusSchedule("c", "", DayOfWeek.entries.toSet(), 0, 1),
        )
        assertEquals(schedules, decodeSchedules(encodeSchedules(schedules)))
        assertEquals(emptyList<FocusSchedule>(), decodeSchedules(""))
    }

    @Test fun decodingSchedules_skipsWhatItCannotRead_andNamesCannotBreakTheFormat() {
        val tricky = FocusSchedule("t", "Line\none\ttwo", setOf(DayOfWeek.MONDAY), 60, 120)
        assertEquals(tricky.copy(name = "Lineonetwo"), decodeSchedules(encodeSchedules(listOf(tricky))).single())
        val text = "broken\nz\t12\t60\t120\t1\tOk\nid\t1\tx\t120\t1\tBad\nz\t3\t0\t60\t1\tSame id"
        assertEquals(listOf("z"), decodeSchedules(text).map { it.id })
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), decodeSchedules(text).single().days)
    }
}
