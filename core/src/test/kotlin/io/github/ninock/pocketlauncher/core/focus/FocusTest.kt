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

    // --- Validity ---

    @Test fun aRange_mustHaveDays_timesWithinADay_andAStartThatDiffersFromTheEnd() {
        fun valid(start: Int, end: Int, days: Set<DayOfWeek> = weekdays) = FocusSchedule("s", "Focus", days, start, end).isValid
        assertTrue(valid(0, 1439))
        assertTrue(valid(1439, 0))
        assertFalse(valid(-1, 60))
        assertFalse(valid(1440, 60))
        assertFalse(valid(60, -1))
        assertFalse(valid(60, 1440))
        assertFalse(valid(60, 60))
        assertFalse(valid(60, 120, days = emptySet()))
    }

    @Test fun anInvalidRange_isNeverActive_evenWhenTheClockIsInsideItsNumbers() {
        val outOfDay = FocusSchedule("s", "Focus", weekdays, startMinute = 9 * 60, endMinute = 1440)
        assertFalse(focusStatus(FocusConfig(listOf(outOfDay)), at("2026-12-07T10:00"), utc).active)
    }

    // --- Active ranges ---

    @Test fun anOvernightRange_endingAtMidnight_endsWhenTheNextDayBegins() {
        // 22:00 to 00:00 is overnight (the end is before the start) and ends at the very start of Saturday.
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.FRIDAY), "22:00", "00:00")))
        val status = focusStatus(config, at("2026-12-11T23:00"), utc)
        assertEquals(FocusStatus(true, at("2026-12-12T00:00")), status)
        assertFalse(focusStatus(config, at("2026-12-12T00:00"), utc).active)
    }

    @Test fun aRangeEndingExactlyNow_isOver_butOneStartingExactlyNow_isOn() {
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "12:00", id = "a"), schedule(setOf(DayOfWeek.MONDAY), "12:00", "13:00", id = "b")))
        assertEquals(FocusStatus(true, at("2026-12-07T13:00")), focusStatus(config, at("2026-12-07T11:59"), utc))
        assertEquals(FocusStatus(true, at("2026-12-07T13:00")), focusStatus(config, at("2026-12-07T12:00"), utc))
        assertEquals(FocusStatus.OFF, focusStatus(config, at("2026-12-07T13:00"), utc))
    }

    @Test fun anOvernightRange_ofSeveralDays_hasOneOccurrencePerDay_sundayNightIntoMondayIncluded() {
        // Sunday and Monday nights, 23:00 to 06:00: Monday 03:00 is Sunday's night, Tuesday 03:00 is Monday's.
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), "23:00", "06:00")))
        assertEquals(at("2026-12-08T06:00"), focusStatus(config, at("2026-12-08T03:00"), utc).untilMillis)
        assertFalse(focusStatus(config, at("2026-12-09T03:00"), utc).active)
        // Monday 23:30 starts Monday's night; it ends on Tuesday.
        assertEquals(at("2026-12-08T06:00"), focusStatus(config, at("2026-12-07T23:30"), utc).untilMillis)
    }

    @Test fun aSameDayRange_isNotActiveOnTheDayAfterItsLastDay() {
        // Friday only: Saturday at the same hour is off, which an overnight reading of the days would get wrong.
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.FRIDAY), "09:00", "17:00")))
        assertFalse(focusStatus(config, at("2026-12-12T10:00"), utc).active)
        assertTrue(focusStatus(config, at("2026-12-11T10:00"), utc).active)
    }

    @Test fun aSameDayRange_endsTodayAtItsEnd() {
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "17:00")))
        assertEquals(at("2026-12-07T17:00"), focusStatus(config, at("2026-12-07T09:00"), utc).untilMillis)
    }

    // --- Daylight saving ---

    @Test fun aSameDayRange_startingInTheSpringForwardGap_beginsWhenTheClockReachesIt() {
        // 02:30 does not exist in New York on 2027-03-14; the wall clock goes 01:59 -> 03:00, so a 02:30-05:00 range is
        // active from 03:00 (the first local time at or past its start).
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.SUNDAY), "02:30", "05:00")))
        assertFalse(focusStatus(config, at("2027-03-14T01:59", newYork), newYork).active)
        assertEquals(FocusStatus(true, at("2027-03-14T05:00", newYork)), focusStatus(config, at("2027-03-14T03:00", newYork), newYork))
    }

    @Test fun duringTheRepeatedFallBackHour_eachPassIsInsideAnOvernightRange() {
        // 01:30 happens twice in New York on 2026-11-01; both are inside 22:00-07:00, both end at the same 07:00.
        val config = FocusConfig(listOf(schedule(DayOfWeek.entries.toSet(), "22:00", "07:00")))
        val firstPass = LocalDateTime.parse("2026-11-01T01:30").atZone(newYork).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val secondPass = LocalDateTime.parse("2026-11-01T01:30").atZone(newYork).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        assertEquals(60 * 60_000L, secondPass - firstPass)
        assertEquals(at("2026-11-01T07:00", newYork), focusStatus(config, firstPass, newYork).untilMillis)
        assertEquals(at("2026-11-01T07:00", newYork), focusStatus(config, secondPass, newYork).untilMillis)
    }

    @Test fun anEndThatFallsInTheRepeatedHour_isItsFirstPass() {
        // 01:30 is ambiguous on 2026-11-01 in New York; the end resolves to the earlier (summer-time) one.
        val config = FocusConfig(listOf(schedule(setOf(DayOfWeek.SATURDAY), "23:00", "01:30")))
        val first = LocalDateTime.parse("2026-11-01T01:30").atZone(newYork).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        assertEquals(first, focusStatus(config, at("2026-10-31T23:30", newYork), newYork).untilMillis)
    }

    // --- Focus now together with schedules ---

    @Test fun anExpiredFocusNow_addsNothing_whileAScheduleIsActive() {
        val now = at("2026-12-07T10:00")
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "17:00")), FocusNow.Until(now - 1))
        assertEquals(FocusStatus(true, at("2026-12-07T17:00")), focusStatus(config, now, utc))
    }

    @Test fun focusNowOff_leavesTheScheduleInCharge() {
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "17:00")), FocusNow.Off)
        assertEquals(FocusStatus(true, at("2026-12-07T17:00")), focusStatus(config, at("2026-12-07T10:00"), utc))
    }

    @Test fun focusNow_endingExactlyWhenAScheduleStarts_continuesIntoIt() {
        val now = at("2026-12-07T08:00")
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "10:00")), FocusNow.Until(at("2026-12-07T09:00")))
        assertEquals(FocusStatus(true, at("2026-12-07T10:00")), focusStatus(config, now, utc))
    }

    @Test fun focusNow_endingBeforeAScheduleStarts_stopsThere() {
        val config = FocusConfig(listOf(schedule(weekdays, "09:00", "10:00")), FocusNow.Until(at("2026-12-07T08:59")))
        assertEquals(FocusStatus(true, at("2026-12-07T08:59")), focusStatus(config, at("2026-12-07T08:00"), utc))
    }

    @Test fun aStretchThatCrossesTheWeekEnd_isFollowedFromFridayNightIntoSaturdaysSchedule() {
        val config = FocusConfig(
            listOf(
                schedule(setOf(DayOfWeek.FRIDAY), "22:00", "06:00", id = "night"),
                schedule(setOf(DayOfWeek.SATURDAY), "06:00", "09:00", id = "morning"),
            ),
        )
        assertEquals(at("2026-12-12T09:00"), focusStatus(config, at("2026-12-11T23:00"), utc).untilMillis)
    }

    @Test fun overlappingSchedules_endTheStretchAtTheLatestEnd() {
        // Two overlapping schedules: the stretch ends at the later of the two, not the first.
        val config = FocusConfig(
            listOf(schedule(weekdays, "09:00", "12:00", id = "a"), schedule(weekdays, "10:00", "11:00", id = "b")),
        )
        assertEquals(at("2026-12-07T12:00"), focusStatus(config, at("2026-12-07T10:30"), utc).untilMillis)
    }

    @Test fun overlappingSchedules_endTheStretchAtTheLatestEnd_inWhateverOrderTheyAreListed() {
        val long = schedule(weekdays, "09:00", "12:00", id = "long")
        val short = schedule(weekdays, "10:00", "11:00", id = "short")
        val sameEnd = schedule(weekdays, "08:00", "12:00", id = "same")
        val now = at("2026-12-07T10:30")
        assertEquals(at("2026-12-07T12:00"), focusStatus(FocusConfig(listOf(short, long)), now, utc).untilMillis)
        assertEquals(at("2026-12-07T12:00"), focusStatus(FocusConfig(listOf(long, sameEnd, short)), now, utc).untilMillis)
    }

    @Test fun twoSchedulesStartingWhereTheStretchEnds_continueToTheLaterOfThem_inWhateverOrder() {
        val first = schedule(weekdays, "09:00", "10:00", id = "first")
        val toEleven = schedule(weekdays, "10:00", "11:00", id = "eleven")
        val toTwelve = schedule(weekdays, "10:00", "12:00", id = "twelve")
        val now = at("2026-12-07T09:30")
        assertEquals(at("2026-12-07T12:00"), focusStatus(FocusConfig(listOf(first, toEleven, toTwelve)), now, utc).untilMillis)
        assertEquals(at("2026-12-07T12:00"), focusStatus(FocusConfig(listOf(first, toTwelve, toEleven)), now, utc).untilMillis)
    }

    @Test fun theEndOfAStretch_neverMovesBackwards_whenAScheduleActiveThereEndsEarlier() {
        // 01:10 on 2026-11-01 in New York happens twice. Focus now runs to its second pass (an hour after the first),
        // while a 00:00-01:30 schedule that is active now ends at the first 01:30. Following that schedule from the
        // end of the stretch would go back in time, so the stretch keeps its own end.
        val secondPass = LocalDateTime.parse("2026-11-01T01:10").atZone(newYork).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        val config = FocusConfig(
            listOf(schedule(DayOfWeek.entries.toSet(), "00:00", "01:30")),
            FocusNow.Until(secondPass),
        )
        assertEquals(FocusStatus(true, secondPass), focusStatus(config, at("2026-11-01T00:30", newYork), newYork))
    }

    @Test fun aChainOfBackToBackSchedules_isFollowedForSixteenLinksAtMost() {
        // Twenty one-hour schedules from 00:00 to 20:00: the first is active, the end of it is found, and sixteen more
        // are followed, so the stretch is reported as ending at 17:00 rather than 20:00.
        val chain = (0 until 20).map { hour -> schedule(DayOfWeek.entries.toSet(), "%02d:00".format(hour), "%02d:00".format(hour + 1), id = "h$hour") }
        val status = focusStatus(FocusConfig(chain), at("2026-12-07T00:30"), utc)
        assertEquals(FocusStatus(true, at("2026-12-07T17:00")), status)
    }

    // --- Focus now ---

    @Test fun focusNow_untilATime_isOnOnlyBeforeThatMoment() {
        val until = FocusNow.Until(1_000L)
        assertTrue(until.activeAt(999L))
        assertFalse(until.activeAt(1_000L))
        assertFalse(until.activeAt(1_001L))
        assertFalse(FocusNow.Off.activeAt(0L))
        assertTrue(FocusNow.Indefinite.activeAt(Long.MAX_VALUE))
    }

    @Test fun focusNow_storesOffAsNothing_indefiniteAsInf_anEndAsItsMilliseconds() {
        assertEquals("", FocusNow.encode(FocusNow.Off))
        assertEquals("inf", FocusNow.encode(FocusNow.Indefinite))
        assertEquals("1700000000000", FocusNow.encode(FocusNow.Until(1_700_000_000_000L)))
    }

    @Test fun focusNow_readsEmptyAndUnreadableTextAsOff_andNothingElseAsIndefinite() {
        assertEquals(FocusNow.Off, FocusNow.decode(""))
        assertEquals(FocusNow.Off, FocusNow.decode("INF"))
        assertEquals(FocusNow.Off, FocusNow.decode(" inf"))
        assertEquals(FocusNow.Off, FocusNow.decode("12.5"))
        assertEquals(FocusNow.Off, FocusNow.decode("99999999999999999999"))
        assertEquals(FocusNow.Indefinite, FocusNow.decode("inf"))
        assertEquals(FocusNow.Until(42L), FocusNow.decode("42"))
        // A stored end in the past is still read as an end; it is simply not active.
        assertEquals(FocusNow.Until(-5L), FocusNow.decode("-5"))
    }

    // --- Paused apps and allowances ---

    @Test fun nothingChosen_pausesNothing_andAnAllowanceForAnUnchosenAppAddsNothing() {
        val on = FocusStatus(true, null)
        assertEquals(emptySet<String>(), pausedApps(emptySet(), on, emptyMap(), 0L))
        assertEquals(setOf("a"), pausedApps(setOf("a"), on, mapOf("other" to Long.MAX_VALUE), 0L))
    }

    @Test fun anAllowance_holdsUpToItsLastMillisecond() {
        val on = FocusStatus(true, null)
        assertEquals(emptySet<String>(), pausedApps(setOf("a"), on, mapOf("a" to 500L), 499L))
        assertEquals(setOf("a"), pausedApps(setOf("a"), on, mapOf("a" to 500L), 500L))
    }

    @Test fun grantingAgain_replacesTheAppsAllowance_andAnAllowanceEndingNowIsOver() {
        val now = 10_000_000L
        val granted = grantAllowance(mapOf("app" to now + 1, "ending" to now), "app", now)
        assertEquals(mapOf("app" to now + FOCUS_ALLOWANCE_MILLIS), granted)
        assertEquals(mapOf("first" to now + FOCUS_ALLOWANCE_MILLIS), grantAllowance(emptyMap(), "first", now))
    }

    @Test fun allowances_storeEachEndAsText_andDropEntriesThatAreNotNumbers() {
        assertEquals(mapOf("a" to "5", "b" to "-7"), encodeAllowances(mapOf("a" to 5L, "b" to -7L)))
        assertEquals(emptyMap<String, String>(), encodeAllowances(emptyMap()))
        assertEquals(emptyMap<String, Long>(), decodeAllowances(emptyMap()))
        assertEquals(mapOf("b" to -7L), decodeAllowances(mapOf("a" to "", "b" to "-7", "c" to "1.5")))
    }

    // --- Minute ticks ---

    @Test fun theNextMinute_isAlwaysBetweenOneMillisecondAndAWholeMinute_alsoBeforeTheEpoch() {
        assertEquals(60_000L, millisToNextMinute(0L))
        assertEquals(59_999L, millisToNextMinute(1L))
        assertEquals(1L, millisToNextMinute(-1L))
        assertEquals(60_000L, millisToNextMinute(-60_000L))
        assertEquals(30_000L, millisToNextMinute(-90_000L))
    }

    // --- Stored schedules ---

    @Test fun encodingSchedules_writesOneLineEach_withDaysSortedAsDigits_andControlCharactersDropped() {
        val schedule = FocusSchedule("i\td", "Na\tme", setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.THURSDAY), 60, 120, enabled = false)
        assertEquals("id\t147\t60\t120\t0\tName", encodeSchedules(listOf(schedule)))
        val two = encodeSchedules(listOf(schedule.copy(id = "a", name = "x", enabled = true), schedule.copy(id = "b", name = "y")))
        assertEquals("a\t147\t60\t120\t1\tx\nb\t147\t60\t120\t0\ty", two)
        assertEquals("", encodeSchedules(emptyList()))
    }

    @Test fun decodingSchedules_needsSixFields_anIdAndWholeNumbersForTheTimes() {
        assertEquals(emptyList<FocusSchedule>(), decodeSchedules("a\t1\t60\t120\t1"))
        assertEquals(emptyList<FocusSchedule>(), decodeSchedules("\t1\t60\t120\t1\tNo id"))
        assertEquals(emptyList<FocusSchedule>(), decodeSchedules("a\t1\t\t120\t1\tNo start"))
        assertEquals(emptyList<FocusSchedule>(), decodeSchedules("a\t1\t60\tx\t1\tBad end"))
        assertEquals(listOf("a"), decodeSchedules("a\t1\t60\t120\t1\tOk").map { it.id })
    }

    @Test fun decodingSchedules_keepsOnlyDaysFromOneToSeven_andClampsTimesIntoTheDay() {
        val read = decodeSchedules("a\t01789x2\t-30\t5000\t1\tOdd").single()
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.TUESDAY), read.days)
        assertEquals(0, read.startMinute)
        assertEquals(1439, read.endMinute)
        assertTrue(read.isValid)
    }

    @Test fun decodingSchedules_anythingButZeroMeansEnabled_andTheNameKeepsItsTabs() {
        val read = decodeSchedules("a\t1\t60\t120\t0\tOff\nb\t1\t60\t120\t1\tOn\nc\t1\t60\t120\tyes\tA\tb")
        assertEquals(listOf(false, true, true), read.map { it.enabled })
        assertEquals("A\tb", read.last().name)
    }

    @Test fun decodingSchedules_aScheduleWithNoDays_isKept_butNeverActive() {
        val read = decodeSchedules("a\t\t60\t120\t1\tNo days").single()
        assertTrue(read.days.isEmpty())
        assertFalse(read.isValid)
    }

    @Test fun decodingSchedules_blankLinesAreSkipped_andTheFirstOfRepeatedIdsWins() {
        val read = decodeSchedules("a\t1\t60\t120\t1\tFirst\n\na\t2\t60\t120\t1\tSecond")
        assertEquals(listOf("First"), read.map { it.name })
    }
}
