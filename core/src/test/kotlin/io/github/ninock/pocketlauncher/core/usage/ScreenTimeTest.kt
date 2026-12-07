package io.github.ninock.pocketlauncher.core.usage

import io.github.ninock.pocketlauncher.core.usage.ForegroundEventType.PAUSED
import io.github.ninock.pocketlauncher.core.usage.ForegroundEventType.RESUMED
import io.github.ninock.pocketlauncher.core.usage.ForegroundEventType.SCREEN_OFF
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ScreenTimeTest {
    private val minute = 60_000L

    private fun resumed(pkg: String, at: Long, cls: String = "Main") = ForegroundEvent(pkg, cls, RESUMED, at)

    private fun paused(pkg: String, at: Long, cls: String = "Main") = ForegroundEvent(pkg, cls, PAUSED, at)

    private fun screenOff(at: Long) = ForegroundEvent("", "", SCREEN_OFF, at)

    private fun time(events: List<ForegroundEvent>, end: Long = 100 * minute, start: Long = 0L, excluded: Set<String> = emptySet()) =
        foregroundTime(events, start, end, excluded)

    @Test fun oneSpan_isItsLength() {
        val result = time(listOf(resumed("a", 10 * minute), paused("a", 25 * minute)))
        assertEquals(15 * minute, result.totalMillis)
        assertEquals(listOf(AppTime("a", 15 * minute)), result.apps)
    }

    @Test fun spans_addUp_andAppsAreOrderedLongestFirst() {
        val result = time(
            listOf(
                resumed("a", 0), paused("a", 5 * minute),
                resumed("b", 5 * minute), paused("b", 25 * minute),
                resumed("a", 30 * minute), paused("a", 40 * minute),
            ),
        )
        assertEquals(35 * minute, result.totalMillis)
        assertEquals(listOf(AppTime("b", 20 * minute), AppTime("a", 15 * minute)), result.apps)
        assertEquals(listOf(AppTime("b", 20 * minute)), result.top(1))
    }

    @Test fun anAppSwitch_withTheNextResumeBeforeTheLastPause_countsTheOverlapOnce() {
        // B resumes at 10 while A is still in the foreground until 11: a minute of both, one minute of screen.
        val result = time(listOf(resumed("a", 0), resumed("b", 10 * minute), paused("a", 11 * minute), paused("b", 20 * minute)))
        assertEquals(20 * minute, result.totalMillis)
        assertEquals(11 * minute, result.apps.first { it.packageName == "a" }.millis)
        assertEquals(10 * minute, result.apps.first { it.packageName == "b" }.millis)
    }

    @Test fun twoActivitiesOfOneApp_makeOneSpanFromTheFirstResumeToTheLastPause() {
        val result = time(
            listOf(
                resumed("a", 0, "List"), resumed("a", 5 * minute, "Detail"), paused("a", 5 * minute + 10, "List"), paused("a", 12 * minute, "Detail"),
            ),
        )
        assertEquals(12 * minute, result.totalMillis)
        assertEquals(12 * minute, result.apps.single().millis)
    }

    @Test fun aRepeatedResumeWithoutAPause_changesNothing() {
        val result = time(listOf(resumed("a", 0), resumed("a", 5 * minute), paused("a", 10 * minute)))
        assertEquals(10 * minute, result.totalMillis)
    }

    @Test fun aMissingPause_endsAtTheWindowsEnd() {
        val result = time(listOf(resumed("a", 90 * minute)), end = 100 * minute)
        assertEquals(10 * minute, result.totalMillis)
    }

    @Test fun aMissingPause_endsAtTheScreenOff() {
        val result = time(listOf(resumed("a", 10 * minute), screenOff(30 * minute), resumed("b", 40 * minute), paused("b", 45 * minute)))
        assertEquals(25 * minute, result.totalMillis)
        assertEquals(20 * minute, result.apps.first { it.packageName == "a" }.millis)
    }

    @Test fun aPauseNeverSeenResumed_isIgnored() {
        val result = time(listOf(paused("a", 5 * minute), resumed("b", 10 * minute), paused("b", 20 * minute)))
        assertEquals(10 * minute, result.totalMillis)
        assertEquals(listOf("b"), result.apps.map { it.packageName })
    }

    @Test fun eventsOutOfOrder_areReadInTimeOrder() {
        val result = time(listOf(paused("a", 25 * minute), resumed("a", 10 * minute)))
        assertEquals(15 * minute, result.totalMillis)
    }

    @Test fun aSpanOpenBeforeTheWindow_isCutAtItsStart() {
        // The window is the day, starting at 60: the app was opened at 50 and used until 80.
        val result = time(listOf(resumed("a", 50 * minute), paused("a", 80 * minute)), start = 60 * minute)
        assertEquals(20 * minute, result.totalMillis)
    }

    @Test fun aSpanThatEndedBeforeTheWindow_countsForNothing() {
        val result = time(listOf(resumed("a", 10 * minute), paused("a", 20 * minute)), start = 60 * minute)
        assertEquals(ScreenTime.NONE, result)
    }

    @Test fun aSpanOpenPastTheWindowsEnd_isCutAtIt() {
        val result = time(listOf(resumed("a", 10 * minute), paused("a", 500 * minute)), end = 100 * minute)
        assertEquals(90 * minute, result.totalMillis)
    }

    @Test fun excludedPackages_countForNothing() {
        val result = time(listOf(resumed("home", 0), paused("home", 30 * minute), resumed("a", 30 * minute), paused("a", 40 * minute)), excluded = setOf("home"))
        assertEquals(10 * minute, result.totalMillis)
        assertEquals(listOf("a"), result.apps.map { it.packageName })
    }

    @Test fun noEvents_orAnEmptyWindow_isNone() {
        assertEquals(ScreenTime.NONE, time(emptyList()))
        assertEquals(ScreenTime.NONE, foregroundTime(listOf(resumed("a", 0)), 50, 50))
    }

    @Test fun theDay_startsAtLocalMidnight_evenOnAShortOrLongDay() {
        val la = ZoneId.of("America/Los_Angeles")
        fun at(text: String) = LocalDateTime.parse(text).atZone(la).toInstant().toEpochMilli()
        assertEquals(at("2026-12-07T00:00"), startOfDayMillis(at("2026-12-07T15:42"), la))
        // 2027-03-14 is 23 hours long in Los Angeles: noon that day still reaches back to its own midnight.
        assertEquals(at("2027-03-14T00:00"), startOfDayMillis(at("2027-03-14T12:00"), la))
        assertEquals(23L * 60 * minute, at("2027-03-15T00:00") - at("2027-03-14T00:00"))
        // 2026-11-01 is 25 hours long.
        assertEquals(at("2026-11-01T00:00"), startOfDayMillis(at("2026-11-01T23:30"), la))
        assertEquals(25L * 60 * minute, at("2026-11-02T00:00") - at("2026-11-01T00:00"))
    }

    @Test fun theDayBoundary_cutsAnAppUsedThroughMidnight() {
        val zone = ZoneId.of("Europe/Athens")
        fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val now = at("2026-12-07T08:00")
        val start = startOfDayMillis(now, zone)
        // Opened at 23:50 the evening before, paused at 00:20: only twenty minutes belong to today.
        val result = foregroundTime(listOf(resumed("a", at("2026-12-06T23:50")), paused("a", at("2026-12-07T00:20"))), start, now)
        assertEquals(20 * minute, result.totalMillis)
    }

    @Test fun aWindowThatEndsBeforeItStarts_isNone() {
        assertEquals(ScreenTime.NONE, foregroundTime(listOf(resumed("a", 0), paused("a", 10 * minute)), 50 * minute, 20 * minute))
    }

    @Test fun aSpanOfNoLength_countsForNothing_andLeavesNoApp() {
        val result = time(listOf(resumed("a", 10 * minute), paused("a", 10 * minute)))
        assertEquals(ScreenTime.NONE, result)
    }

    @Test fun aResumeAtTheWindowsEnd_orAfterIt_countsForNothing() {
        assertEquals(ScreenTime.NONE, time(listOf(resumed("a", 100 * minute)), end = 100 * minute))
        assertEquals(ScreenTime.NONE, time(listOf(resumed("a", 150 * minute), paused("a", 160 * minute)), end = 100 * minute))
    }

    @Test fun aSpanThatEndsExactlyWhereTheWindowStarts_countsForNothing() {
        assertEquals(ScreenTime.NONE, time(listOf(resumed("a", 10 * minute), paused("a", 60 * minute)), start = 60 * minute))
    }

    @Test fun aPauseForAnotherActivity_leavesTheAppOpen() {
        // "Other" was never resumed, so pausing it changes nothing: A stays in the foreground until its own pause.
        val result = time(listOf(resumed("a", 0, "Main"), paused("a", 5 * minute, "Other"), paused("a", 10 * minute, "Main")))
        assertEquals(10 * minute, result.totalMillis)
    }

    @Test fun anAppUsedInSeveralSpans_addsThemUp_andTheTotalCountsEachMomentOnce() {
        val result = time(
            listOf(
                resumed("a", 0), paused("a", 10 * minute),
                resumed("a", 20 * minute), paused("a", 25 * minute),
                resumed("b", 5 * minute), paused("b", 22 * minute),
            ),
        )
        assertEquals(15 * minute, result.apps.first { it.packageName == "a" }.millis)
        assertEquals(17 * minute, result.apps.first { it.packageName == "b" }.millis)
        // A and B together cover 0 to 25 minutes without a gap.
        assertEquals(25 * minute, result.totalMillis)
    }

    @Test fun anAppInsideAnotherAppsSpan_addsNothingToTheTotal() {
        // A picture-in-picture style overlap: B lives wholly within A's time on screen.
        val result = time(listOf(resumed("a", 0), resumed("b", 5 * minute), paused("b", 10 * minute), paused("a", 20 * minute)))
        assertEquals(20 * minute, result.totalMillis)
        assertEquals(listOf(AppTime("a", 20 * minute), AppTime("b", 5 * minute)), result.apps)
    }

    @Test fun spansThatTouchWithoutOverlapping_addUp() {
        val result = time(listOf(resumed("a", 0), paused("a", 10 * minute), resumed("b", 10 * minute), paused("b", 30 * minute)))
        assertEquals(30 * minute, result.totalMillis)
    }

    @Test fun twoAppsWithTheSameTime_areOrderedByPackageName() {
        val result = time(listOf(resumed("b", 0), paused("b", 5 * minute), resumed("a", 10 * minute), paused("a", 15 * minute)))
        assertEquals(listOf("a", "b"), result.apps.map { it.packageName })
    }

    @Test fun aScreenOff_closesEveryOpenApp_andOneWithNothingOpenChangesNothing() {
        val result = time(
            listOf(
                screenOff(1 * minute),
                resumed("a", 10 * minute), resumed("b", 12 * minute), screenOff(20 * minute),
                // The pauses that arrive late, after the screen went off, are for apps that are no longer open.
                paused("a", 21 * minute), paused("b", 22 * minute),
            ),
        )
        assertEquals(10 * minute, result.totalMillis)
        assertEquals(listOf(AppTime("a", 10 * minute), AppTime("b", 8 * minute)), result.apps)
    }

    @Test fun anAppOpenedBeforeTheWindowAndStillOpenAtItsEnd_countsTheWholeWindow() {
        // The look-back reads events from before midnight: the app opened then is still in the foreground now.
        val result = time(listOf(resumed("a", 5 * minute)), start = 60 * minute, end = 100 * minute)
        assertEquals(40 * minute, result.totalMillis)
    }

    @Test fun aScreenOffBeforeTheWindow_endsWhatWasOpenThen_soNothingCarriesIn() {
        val result = time(listOf(resumed("a", 5 * minute), screenOff(10 * minute)), start = 60 * minute, end = 100 * minute)
        assertEquals(ScreenTime.NONE, result)
    }

    @Test fun anExcludedAppsPauseAndScreenOff_doNotDisturbTheOthers() {
        val result = time(
            listOf(resumed("a", 0), resumed("home", 5 * minute), paused("home", 6 * minute), paused("a", 10 * minute)),
            excluded = setOf("home"),
        )
        assertEquals(listOf(AppTime("a", 10 * minute)), result.apps)
    }

    @Test fun topApps_areTheFirstOnes_whateverTheCount() {
        val result = ScreenTime(30, listOf(AppTime("a", 20), AppTime("b", 10)))
        assertEquals(emptyList<AppTime>(), result.top(0))
        assertEquals(result.apps, result.top(5))
        assertEquals(emptyList<AppTime>(), ScreenTime.NONE.top(3))
    }

    @Test fun theDay_onAShortDayInAthens_countsRealMillisecondsAcrossTheGap() {
        // Athens went to summer time on 2027-03-28 at 03:00: that day has 23 hours, and 02:30 to 04:30 is one real hour.
        val zone = ZoneId.of("Europe/Athens")
        fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val now = at("2027-03-28T12:00")
        val start = startOfDayMillis(now, zone)
        assertEquals(at("2027-03-28T00:00"), start)
        val result = foregroundTime(listOf(resumed("a", at("2027-03-28T02:30")), paused("a", at("2027-03-28T04:30"))), start, now)
        assertEquals(60 * minute, result.totalMillis)
        assertEquals(11L * 60 * minute, now - start)
    }

    @Test fun theDay_whenMidnightDoesNotExist_startsAtTheFirstMomentThatDoes() {
        // Brazil's clocks used to jump from 00:00 to 01:00 on the first day of summer time: that day began at 01:00.
        val saoPaulo = ZoneId.of("America/Sao_Paulo")
        val start = startOfDayMillis(LocalDateTime.parse("2018-11-04T12:00").atZone(saoPaulo).toInstant().toEpochMilli(), saoPaulo)
        assertEquals(LocalDateTime.parse("2018-11-04T01:00").atZone(saoPaulo).toInstant().toEpochMilli(), start)
    }

    @Test fun theDayStartsAtMidnightSharp_andMidnightItselfBelongsToTheNewDay() {
        val zone = ZoneId.of("UTC")
        val midnight = LocalDateTime.parse("2026-12-07T00:00").atZone(zone).toInstant().toEpochMilli()
        assertEquals(midnight, startOfDayMillis(midnight, zone))
        assertEquals(midnight - 24 * 60 * minute, startOfDayMillis(midnight - 1, zone))
    }
}
