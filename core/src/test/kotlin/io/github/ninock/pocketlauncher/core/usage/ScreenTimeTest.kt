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
}
