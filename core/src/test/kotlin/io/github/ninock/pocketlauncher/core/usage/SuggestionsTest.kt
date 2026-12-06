package io.github.ninock.pocketlauncher.core.usage

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionsTest {
    private val zone = ZoneId.of("Europe/Athens")
    private fun e(pkg: String) = AppEntry(AppKey(pkg, "$pkg.Main", 0), pkg, ProfileKind.PERSONAL, false)
    private val installed = listOf(e("mail"), e("news"), e("music"), e("maps"))
    private fun key(pkg: String) = installed.first { it.key.packageName == pkg }.key

    /** [daysAgo] days before [now], at [hour]:[minute] local. */
    private fun launch(pkg: String, now: ZonedDateTime, daysAgo: Long, hour: Int, minute: Int = 0): LaunchRecord {
        val at = now.minusDays(daysAgo).withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        return LaunchRecord(key(pkg), at.toInstant().toEpochMilli())
    }

    // Wednesday 2026-12-02.
    private fun at(hour: Int, minute: Int = 0) = ZonedDateTime.of(2026, 12, 2, hour, minute, 0, 0, zone)
    private fun clock(now: ZonedDateTime) = Clock.fixed(now.toInstant(), zone)
    private fun suggest(own: List<LaunchRecord>, now: ZonedDateTime, limit: Int = 5, system: List<UsageEvent> = emptyList(), excluded: Set<String> = emptySet()) =
        suggestedApps(own, system, installed, excluded, clock(now), limit)

    @Test fun morningAppWinsInTheMorning_eveningAppInTheEvening() {
        val ref = at(12)
        val own = (1L..3).flatMap { d ->
            listOf(launch("news", ref, d, 8), launch("music", ref, d, 21))
        }
        assertEquals(key("news"), suggest(own, at(8, 15), limit = 2).first())
        assertEquals(key("music"), suggest(own, at(20, 45), limit = 2).first())
    }

    @Test fun staleFavouriteDecays() {
        val now = at(10)
        val old = (1..20).map { launch("mail", now, 40L + it, 10) }
        val fresh = listOf(launch("news", now, 1, 10))
        assertEquals(listOf(key("news"), key("mail")), suggest(old + fresh, now, limit = 2))
    }

    @Test fun sameKindOfDayCountsMore() {
        val now = at(10) // a weekday
        val weekdayLaunch = launch("mail", now, 7, 10) // Wednesday a week ago
        val weekendLaunch = launch("news", now, 4, 10) // Saturday, newer, so decays less
        assertEquals(key("mail"), suggest(listOf(weekendLaunch, weekdayLaunch), now, limit = 2).first())
    }

    @Test fun midnightIsNearToMidnight() {
        val now = at(23, 50)
        val nearAcrossMidnight = launch("news", now, 1, 0, 10)
        val farAway = launch("mail", now, 1, 12)
        assertEquals(key("news"), suggest(listOf(farAway, nearAcrossMidnight), now, limit = 2).first())
    }

    @Test fun tiesAreStable_newerLaunchFirst_thenKey() {
        val now = at(10)
        val sameInstant = now.minusDays(2).toInstant().toEpochMilli()
        val a = suggest(listOf(LaunchRecord(key("news"), sameInstant), LaunchRecord(key("mail"), sameInstant)), now, limit = 2)
        val b = suggest(listOf(LaunchRecord(key("mail"), sameInstant), LaunchRecord(key("news"), sameInstant)), now, limit = 2)
        assertEquals(listOf(key("mail"), key("news")), a)
        assertEquals(a, b)
    }

    @Test fun theAppJustLeftIsNotSuggested_butAnOldLastUseIs() {
        val now = at(10)
        val daily = (1L..3).map { launch("mail", now, it, 10) }
        val justNow = LaunchRecord(key("news"), now.minusMinutes(3).toInstant().toEpochMilli())
        assertEquals(listOf(key("mail")), suggest(daily + justNow, now, limit = 1))
        val longAgo = LaunchRecord(key("news"), now.minusHours(3).toInstant().toEpochMilli())
        assertEquals(setOf(key("mail"), key("news")), suggest(daily + longAgo, now, limit = 2).toSet())
    }

    @Test fun excludedAndUninstalledAreLeftOut() {
        val now = at(10)
        val own = listOf(launch("mail", now, 1, 10), launch("news", now, 1, 10), LaunchRecord(AppKey("gone", "gone.Main", 0), now.minusDays(1).toInstant().toEpochMilli()))
        assertEquals(listOf(key("news")), suggest(own, now, limit = 5, excluded = setOf("mail")))
    }

    @Test fun systemEventsCount_butOurOwnLaunchSeenTwiceCountsOnce() {
        val now = at(10)
        val ownLaunch = launch("mail", now, 1, 10)
        val echo = UsageEvent("mail", ownLaunch.atMillis + 1_500)
        val other = launch("news", now, 1, 10)
        // mail: one launch (the echo is dropped); news: its own launch plus one system event, so it leads.
        val system = listOf(echo, UsageEvent("news", other.atMillis + 3_600_000 / 2))
        assertEquals(listOf(key("news"), key("mail")), suggest(listOf(ownLaunch, other), now, limit = 2, system = system))
    }

    @Test fun appsOnlyTheSystemSaw_areSuggestedToo() {
        val now = at(10)
        val own = listOf(launch("mail", now, 1, 10))
        assertEquals(listOf(key("mail")), suggest(own, now, limit = 3))
        val system = listOf(UsageEvent("maps", now.minusHours(5).toInstant().toEpochMilli()))
        assertEquals(listOf(key("mail"), key("maps")), suggest(own, now, limit = 3, system = system))
    }

    @Test fun nothingKnownIsAnEmptyRow() {
        assertEquals(emptyList<AppKey>(), suggest(emptyList(), at(10)))
        assertEquals(emptyList<AppKey>(), suggest(listOf(launch("mail", at(10), 1, 10)), at(10), limit = 0))
    }
}
