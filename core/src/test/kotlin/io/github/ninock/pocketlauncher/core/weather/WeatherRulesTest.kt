package io.github.ninock.pocketlauncher.core.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherRulesTest {
    private val minute = 60_000L
    private val t0 = 1_795_954_500_000L

    @Test fun withNoForecast_theFirstAttemptIsDueAtOnce() {
        assertTrue(refreshDue(RefreshHistory(), t0))
        assertEquals(t0, nextRefreshAt(RefreshHistory(), t0))
    }

    @Test fun aForecast_isFetchedAgainAfterThirtyMinutes() {
        val history = RefreshHistory().succeeded(t0)
        assertFalse(refreshDue(history, t0 + 29 * minute))
        assertTrue(refreshDue(history, t0 + 30 * minute))
        assertEquals(t0 + 30 * minute, nextRefreshAt(history, t0 + 10 * minute))
        // Data kept from earlier (home just came back into view): due once it is older than 30 minutes.
        assertTrue(refreshDue(RefreshHistory(lastSuccess = t0 - 45 * minute), t0))
        assertFalse(refreshDue(RefreshHistory(lastSuccess = t0 - 5 * minute), t0))
    }

    @Test fun failedAttempts_areTriedAgainAfter5_then15_thenEvery30Minutes() {
        assertEquals(5 * minute, retryDelayMs(1))
        assertEquals(15 * minute, retryDelayMs(2))
        assertEquals(30 * minute, retryDelayMs(3))
        assertEquals(30 * minute, retryDelayMs(10))
        var history = RefreshHistory().failed(t0)
        assertFalse(refreshDue(history, t0 + 4 * minute))
        assertTrue(refreshDue(history, t0 + 5 * minute))
        history = history.failed(t0 + 5 * minute)
        assertEquals(t0 + 20 * minute, nextRefreshAt(history, t0 + 6 * minute))
        // A success resets the failures.
        assertEquals(RefreshHistory(lastSuccess = t0 + 21 * minute, lastAttempt = t0 + 21 * minute, failures = 0), history.succeeded(t0 + 21 * minute))
    }

    @Test fun anOldForecastThatCantBeRenewed_isNotAskedForOnEveryLook() {
        // The forecast is old, but the last attempt failed a minute ago: wait for the retry delay.
        val history = RefreshHistory(lastSuccess = t0 - 2 * 60 * minute, lastAttempt = t0 - minute, failures = 1)
        assertFalse(refreshDue(history, t0))
        assertEquals(t0 + 4 * minute, nextRefreshAt(history, t0))
    }

    @Test fun aClockPutBack_makesTheNextAttemptDueNow() {
        val history = RefreshHistory(lastSuccess = t0 + 60 * minute, lastAttempt = t0 + 60 * minute, failures = 2)
        assertTrue(refreshDue(history, t0))
    }

    @Test fun aForecastIsGreyedOut_onceItIsMoreThanThreeHoursOld() {
        assertFalse(isStale(t0, t0 + 3 * 60 * minute))
        assertTrue(isStale(t0, t0 + 3 * 60 * minute + 1))
        assertFalse(isStale(t0 + minute, t0))
    }

    private val forecast: Forecast by lazy {
        OpenMeteo.parseForecast(requireNotNull(javaClass.getResource("/weather/forecast_athens.json")).readText())!!
    }

    @Test fun theNext12Hours_startAfterNow() {
        val now = forecast.current.time * 1000L
        val hours = forecast.nextHours(now)
        assertEquals(12, hours.size)
        // 14:15 at the place: from 15:00 on.
        assertEquals(1795957200L, hours.first().time)
        assertTrue(hours.zipWithNext().all { (a, b) -> b.time > a.time })
        assertTrue(hours.all { it.time * 1000L > now })
        // An old forecast still shows the hours ahead of now, as far as it reaches.
        assertEquals(2, forecast.nextHours(1796000400L * 1000L).size)
        assertTrue(forecast.nextHours(1796007600L * 1000L).isEmpty())
    }

    @Test fun today_andTheNext5Days_areTheirLocalDays() {
        val now = forecast.current.time * 1000L
        assertEquals(1795903200L, forecast.today(now)?.date)
        assertEquals(listOf(1795989600L, 1796076000L, 1796162400L, 1796248800L, 1796335200L), forecast.nextDays(now).map { it.date })
        // Just before local midnight it is still the 29th; just after, the 30th (UTC is two hours behind).
        assertEquals(1795903200L, forecast.today((1795989600L - 1) * 1000L)?.date)
        assertEquals(1795989600L, forecast.today(1795989600L * 1000L)?.date)
        assertEquals(4, forecast.nextDays(1795989600L * 1000L).size)
        assertNull(forecast.today(1800000000L * 1000L))
    }

    @Test fun aDaylightSavingChange_keepsEachDayOnItsOwnDate() {
        // Europe/Athens on 25 October 2026: summer time (UTC+3) ends; now is in winter time (UTC+2).
        val sat = 1792789200L // Sat 24 Oct 00:00 at UTC+3 (day 20750 since 1970)
        val sun = 1792875600L // Sun 25 Oct 00:00 at UTC+3
        val mon = 1792965600L // Mon 26 Oct 00:00 at UTC+2
        val daily = listOf(sat, sun, mon).map { DayWeather(it, 0, 20.0, 10.0) }
        val winter = Forecast(0.0, 0.0, "Europe/Athens", 7200, CurrentWeather(1793001600L, 15.0, code = 0), daily = daily)
        assertEquals(listOf(20750L, 20751L, 20752L), daily.map { winter.localDayOf(it) })
        // Monday 10:00 local: today is Monday.
        assertEquals(mon, winter.today((mon + 10 * 3600) * 1000L)?.date)
        val summer = winter.copy(utcOffsetSeconds = 10800)
        assertEquals(sun, summer.today((sun + 10 * 3600) * 1000L)?.date)
    }

    @Test fun placesWithin5Km_areTheSamePlace() {
        val athens = WeatherPlace("Athens", 37.9838, 23.7275)
        assertTrue(samePlace(athens, WeatherPlace("", 37.99, 23.74)))
        assertFalse(samePlace(athens, WeatherPlace("Piraeus", 37.9420, 23.6465)))
        assertEquals(301.0, distanceKm(37.9838, 23.7275, 40.6401, 22.9444), 5.0)
    }

    @Test fun aPlace_isStoredAndReadBack_andAnythingElseReadsAsNone() {
        val place = WeatherPlace("Θεσσαλονίκη", 40.6401, 22.9444, "Κεντρική Μακεδονία, Ελλάδα")
        assertEquals(place, decodePlace(encodePlace(place)))
        assertEquals("", encodePlace(null))
        assertNull(decodePlace(""))
        assertNull(decodePlace(null))
        assertNull(decodePlace("{not a place"))
        assertNull(decodePlace("""{"latitude":1.0}"""))
    }

    @Test fun theCache_roundTrips_andADamagedOneReadsAsNone() {
        val cached = CachedWeather(t0, WeatherPlace("", 37.98, 23.72), fromDevice = true, forecast = forecast)
        assertEquals(cached, decodeCache(encodeCache(cached)))
        assertNull(decodeCache(encodeCache(cached).dropLast(10)))
        assertNull(decodeCache(""))
        assertNull(decodeCache("[]"))
    }
}
