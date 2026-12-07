package io.github.ninock.pocketlauncher.weather

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.ninock.pocketlauncher.core.weather.OpenMeteo
import io.github.ninock.pocketlauncher.core.weather.WeatherLocationMode
import io.github.ninock.pocketlauncher.core.weather.WeatherPlace
import io.github.ninock.pocketlauncher.core.weather.encodePlace
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger

class WeatherRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Open-Meteo as a test sees it: what it was asked, how many requests were out at once, and what it answers. */
    private class FakeHttp(var answer: (String) -> String) : WeatherHttp {
        val asked = mutableListOf<String>()
        private val out = AtomicInteger()
        var mostAtOnce = 0
        var hold: CompletableDeferred<Unit>? = null

        override suspend fun get(url: String): String {
            asked += url
            val now = out.incrementAndGet()
            mostAtOnce = maxOf(mostAtOnce, now)
            try {
                hold?.await()
                return answer(url)
            } finally {
                out.decrementAndGet()
            }
        }
    }

    private val forecast = """
        {"latitude":37.98,"longitude":23.72,"utc_offset_seconds":7200,"timezone":"Europe/Athens",
         "current":{"time":1795954500,"temperature_2m":17.6,"apparent_temperature":16.2,"relative_humidity_2m":58,"is_day":1,"weather_code":2,"wind_speed_10m":13.7,"wind_direction_10m":315},
         "hourly":{"time":[1795957200,1795960800],"temperature_2m":[18.1,17.2],"weather_code":[3,3],"is_day":[1,1],"precipitation_probability":[20,20]},
         "daily":{"time":[1795903200,1795989600],"weather_code":[3,61],"temperature_2m_max":[18.4,15.2],"temperature_2m_min":[9.1,10.3],"precipitation_probability_max":[10,80]}}
    """.trimIndent()

    private val places = """{"results":[{"name":"Thessaloniki","latitude":40.64,"longitude":22.94,"admin1":"Central Macedonia","country":"Greece"}]}"""

    private var clock = 1_795_954_500_000L

    private val dir: File by lazy { tmp.newFolder("weather") }
    private val settings by lazy { SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") }) }

    private fun repository(http: WeatherHttp, location: LocationSource = LocationSource { LocationFix.At(37.983764, 23.727841) }) =
        WeatherRepository(settings, { dir }, http, location) { clock }

    @Test fun theDevicesLocation_isFetchedRounded_andTheForecastIsShownAndKept() = runBlocking {
        val http = FakeHttp { forecast }
        val weather = repository(http)
        weather.retry()
        val state = weather.state.value
        assertNull(state.problem)
        assertEquals(17.6, state.shown!!.forecast.current.temperatureC, 1e-9)
        assertTrue(state.shown!!.fromDevice)
        assertEquals(clock, state.shown!!.fetchedAt)
        // One request, to Open-Meteo's forecast, with the place rounded to about a kilometre.
        val url = URI(http.asked.single())
        assertEquals(OpenMeteo.FORECAST_HOST, url.host)
        assertTrue(url.query, "latitude=37.98&longitude=23.73" in url.query)
        assertTrue("kept on disk", File(dir, "forecast.json").isFile)
    }

    @Test fun offline_theLastForecastStillShows_withTheProblem() = runBlocking {
        repository(FakeHttp { forecast }).retry()
        clock += 4 * 60 * 60_000L
        // A new process: the forecast comes from disk.
        val offline = repository(FakeHttp { throw IOException("offline") })
        offline.retry()
        val state = offline.state.value
        assertEquals(WeatherProblem.OFFLINE, state.problem)
        assertNotNull(state.shown)
        assertEquals(clock - 4 * 60 * 60_000L, state.shown!!.fetchedAt)
    }

    @Test fun whatIsMissingOnThePhone_isAProblem_andNoRequestIsMade() = runBlocking {
        val http = FakeHttp { forecast }
        repository(http, LocationSource { LocationFix.NoPermission }).let { weather ->
            weather.retry()
            assertEquals(WeatherProblem.NO_PERMISSION, weather.state.value.problem)
        }
        repository(http, LocationSource { LocationFix.Off }).let { weather ->
            weather.retry()
            assertEquals(WeatherProblem.LOCATION_OFF, weather.state.value.problem)
        }
        check(settings.set(Prefs.WeatherLocation, WeatherLocationMode.CITY))
        repository(http).let { weather ->
            weather.retry()
            assertEquals(WeatherProblem.NO_CITY, weather.state.value.problem)
            assertNull(weather.state.value.shown)
        }
        assertTrue(http.asked.isEmpty())
    }

    @Test fun anUnreadableAnswer_isABadReply_neverACrash() = runBlocking {
        val weather = repository(FakeHttp { "<html>502</html>" })
        weather.retry()
        assertEquals(WeatherProblem.BAD_REPLY, weather.state.value.problem)
        assertNull(weather.state.value.shown)
    }

    @Test fun anUnexpectedError_isCouldntUpdate_neverACrash() = runBlocking {
        // I fix wave (review M3): the platform's own errors (here the location service's) never leave the repository.
        val weather = repository(FakeHttp { forecast }, LocationSource { throw IllegalStateException("location service gone") })
        weather.retry()
        assertEquals(WeatherProblem.FAILED, weather.state.value.problem)
        assertEquals(false, weather.state.value.loading)
        // And a request that throws something other than an IOException.
        val failing = repository(FakeHttp { throw SecurityException("no network for this app") })
        failing.retry()
        assertEquals(WeatherProblem.FAILED, failing.state.value.problem)
    }

    @Test fun anotherCitysForecast_isNotShown_forTheCityChosenNow() = runBlocking {
        check(settings.set(Prefs.WeatherLocation, WeatherLocationMode.CITY))
        check(settings.set(Prefs.WeatherPlace, encodePlace(WeatherPlace("Athens", 37.98, 23.72))))
        repository(FakeHttp { forecast }).retry()
        check(settings.set(Prefs.WeatherPlace, encodePlace(WeatherPlace("Thessaloniki", 40.64, 22.94))))
        val weather = repository(FakeHttp { throw IOException("offline") })
        weather.retry()
        assertNull("Athens isn't Thessaloniki", weather.state.value.shown)
        assertEquals(WeatherProblem.OFFLINE, weather.state.value.problem)
    }

    @Test fun onlyOneRequest_isEverOutAtOnce() = runBlocking {
        val http = FakeHttp { url -> if ("geocoding" in url) places else forecast }
        http.hold = CompletableDeferred()
        val weather = repository(http)
        coroutineScope {
            // The settings' city search is out (held)...
            val search = launch { weather.searchPlaces("Thessaloniki", "en") }
            withTimeout(5_000) { while (http.asked.isEmpty()) delay(10) }
            // ...and home comes into view with no forecast: due at once, it waits for the search.
            val fresh = launch { weather.keepFresh() }
            delay(300)
            assertEquals(1, http.asked.size)
            http.hold!!.complete(Unit)
            search.join()
            withTimeout(5_000) { weather.state.first { it.shown != null } }
            fresh.cancel()
        }
        assertEquals(2, http.asked.size)
        assertEquals(1, http.mostAtOnce)
    }

    @Test fun theCitySearch_listsOpenMeteosPlaces_andSendsNothingForOneLetter() = runBlocking {
        val http = FakeHttp { places }
        val weather = repository(http)
        assertEquals(listOf(WeatherPlace("Thessaloniki", 40.64, 22.94, "Central Macedonia, Greece")), weather.searchPlaces("thessa", "el"))
        assertEquals(OpenMeteo.GEOCODING_HOST, URI(http.asked.single()).host)
        assertTrue(weather.searchPlaces("t", "el").isEmpty())
        assertEquals(1, http.asked.size)
    }

    @Test fun keepFresh_leavesARecentForecastAlone_andRenewsAnOldOne() = runBlocking {
        repository(FakeHttp { forecast }).retry()
        // Ten minutes later, in a new process: nothing is asked.
        clock += 10 * 60_000L
        val recent = FakeHttp { forecast }
        val first = repository(recent)
        val job = launch { first.keepFresh() }
        withTimeout(5_000) { first.state.first { it.shown != null } }
        delay(300)
        job.cancel()
        assertTrue(recent.asked.isEmpty())
        // Forty minutes after it came: it is fetched again as home comes into view.
        clock += 30 * 60_000L
        val old = FakeHttp { forecast }
        val second = repository(old)
        val again = launch { second.keepFresh() }
        withTimeout(5_000) { second.state.first { it.shown?.fetchedAt == clock } }
        again.cancel()
        assertEquals(1, old.asked.size)
    }

    @Test fun onlyProblemsFoundOnThePhone_areLocal() {
        val local = WeatherProblem.entries.filter { it.local }
        assertEquals(listOf(WeatherProblem.NO_CITY, WeatherProblem.NO_PERMISSION, WeatherProblem.LOCATION_OFF, WeatherProblem.NO_LOCATION), local)
        assertFalse(WeatherProblem.OFFLINE.local || WeatherProblem.BAD_REPLY.local || WeatherProblem.FAILED.local)
    }

    @Test fun aPhoneThatCantSayWhereItIs_isNoLocation_andNoRequestIsMade() = runBlocking {
        val http = FakeHttp { forecast }
        val weather = repository(http, LocationSource { LocationFix.Unknown })
        weather.retry()
        assertEquals(WeatherProblem.NO_LOCATION, weather.state.value.problem)
        assertTrue(http.asked.isEmpty())
    }

    @Test fun cached_isTheKeptForecastForThePlaceSetNow_andNeverFetches() = runBlocking {
        val http = FakeHttp { forecast }
        assertNull("nothing kept yet", repository(http).cached())
        repository(http).retry()
        val asked = http.asked.size
        assertEquals(clock, repository(http).cached()!!.fetchedAt)
        assertEquals("reading it asks nobody", asked, http.asked.size)
        // The phone's forecast isn't a city's.
        check(settings.set(Prefs.WeatherLocation, WeatherLocationMode.CITY))
        check(settings.set(Prefs.WeatherPlace, encodePlace(WeatherPlace("Athens", 37.98, 23.72))))
        assertNull(repository(http).cached())
    }

    @Test fun aCitysForecast_isNotTheDevicesPlace() = runBlocking {
        check(settings.set(Prefs.WeatherLocation, WeatherLocationMode.CITY))
        check(settings.set(Prefs.WeatherPlace, encodePlace(WeatherPlace("Athens", 37.98, 23.72))))
        repository(FakeHttp { forecast }).retry()
        assertNotNull(repository(FakeHttp { forecast }).cached())
        check(settings.set(Prefs.WeatherLocation, WeatherLocationMode.DEVICE))
        assertNull(repository(FakeHttp { forecast }).cached())
    }

    @Test fun aKeptForecastThatIsGarbage_isIgnored_andReplacedByTheNextFetch() = runBlocking {
        File(dir, "forecast.json").writeText("{ not a forecast")
        val weather = repository(FakeHttp { forecast })
        assertNull(weather.cached())
        weather.retry()
        assertNull(weather.state.value.problem)
        assertEquals(clock, repository(FakeHttp { forecast }).cached()!!.fetchedAt)
    }

    @Test fun aNewerForecast_replacesTheKeptOne_withoutLeavingItsPartBehind() = runBlocking {
        repository(FakeHttp { forecast }).retry()
        val first = clock
        clock += 45 * 60_000L
        repository(FakeHttp { forecast }).retry()
        assertEquals(clock, repository(FakeHttp { throw IOException("offline") }).cached()!!.fetchedAt)
        assertTrue(first < clock)
        assertFalse(File(dir, "forecast.json.part").exists())
    }

    @Test fun aForecastThatCantBeKept_isStillShown() = runBlocking {
        val notADirectory = tmp.newFile("in-the-way")
        val weather = WeatherRepository(settings, { notADirectory }, FakeHttp { forecast }, { LocationFix.At(37.98, 23.72) }) { clock }
        weather.retry()
        assertNull(weather.state.value.problem)
        assertEquals(17.6, weather.state.value.shown!!.forecast.current.temperatureC, 1e-9)
    }

    @Test fun aRetryWhileARequestIsOut_waitsForNothingAndAsksNothing() = runBlocking {
        val http = FakeHttp { forecast }
        http.hold = CompletableDeferred()
        val weather = repository(http)
        coroutineScope {
            val first = launch { weather.retry() }
            withTimeout(5_000) { while (http.asked.isEmpty()) delay(10) }
            withTimeout(5_000) { weather.retry() }
            assertEquals(1, http.asked.size)
            http.hold!!.complete(Unit)
            first.join()
        }
        assertEquals(1, http.asked.size)
        assertNull(weather.state.value.problem)
    }

    @Test fun aRequestCutShort_stopsLoading_andKeepsNoProblem() = runBlocking {
        val http = FakeHttp { forecast }
        http.hold = CompletableDeferred()
        val weather = repository(http)
        coroutineScope {
            val job = launch(start = CoroutineStart.UNDISPATCHED) { weather.retry() }
            withTimeout(5_000) { weather.state.first { it.loading } }
            job.cancel()
            job.join()
        }
        assertFalse(weather.state.value.loading)
        assertNull(weather.state.value.problem)
    }

    @Test fun aProblemFoundOnThePhone_isLookedAtAgainWhenHomeComesBack_notAfterFiveMinutes() = runBlocking {
        var fix: LocationFix = LocationFix.NoPermission
        val weather = repository(FakeHttp { forecast }, LocationSource { fix })
        val first = launch { weather.keepFresh() }
        withTimeout(5_000) { weather.state.first { it.problem == WeatherProblem.NO_PERMISSION } }
        first.cancel()
        // The person gave access, and home came back into view: no waiting out the failed attempt's delay.
        fix = LocationFix.At(37.98, 23.72)
        val second = launch { weather.keepFresh() }
        withTimeout(5_000) { weather.state.first { it.shown != null } }
        second.cancel()
        assertNull(weather.state.value.problem)
    }

    @Test fun aProblemFoundOnTheNetwork_isNotRetriedWhenHomeComesBack() = runBlocking {
        val http = FakeHttp { throw IOException("offline") }
        val weather = repository(http)
        val first = launch { weather.keepFresh() }
        withTimeout(5_000) { weather.state.first { it.problem == WeatherProblem.OFFLINE } }
        first.cancel()
        val second = launch { weather.keepFresh() }
        delay(300)
        second.cancel()
        assertEquals("the failed attempt's wait still holds", 1, http.asked.size)
    }
}
