package io.github.ninock.pocketlauncher.weather

import android.util.Log
import io.github.ninock.pocketlauncher.core.weather.CachedWeather
import io.github.ninock.pocketlauncher.core.weather.OpenMeteo
import io.github.ninock.pocketlauncher.core.weather.RefreshHistory
import io.github.ninock.pocketlauncher.core.weather.WeatherLocationMode
import io.github.ninock.pocketlauncher.core.weather.WeatherPlace
import io.github.ninock.pocketlauncher.core.weather.decodeCache
import io.github.ninock.pocketlauncher.core.weather.decodePlace
import io.github.ninock.pocketlauncher.core.weather.encodeCache
import io.github.ninock.pocketlauncher.core.weather.nextRefreshAt
import io.github.ninock.pocketlauncher.core.weather.refreshDue
import io.github.ninock.pocketlauncher.core.weather.samePlace
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Why the weather can't be shown up to date now. */
enum class WeatherProblem {
    /** "Choose a city" is set, and no city is chosen yet. */
    NO_CITY,

    /** "Use my location" is set, and location access isn't given. */
    NO_PERMISSION,

    /** The phone's location is turned off. */
    LOCATION_OFF,

    /** The phone couldn't say where it is in time. */
    NO_LOCATION,

    /** Open-Meteo couldn't be reached (offline, a timeout, an error reply). */
    OFFLINE,

    /** Open-Meteo answered something that isn't a forecast. */
    BAD_REPLY,

    /** Something unexpected went wrong on the phone (logged): the weather couldn't be updated this time. */
    FAILED,
    ;

    /** Found on the phone itself, with no request made: worth looking at again as soon as home is back in view. */
    val local: Boolean get() = this == NO_CITY || this == NO_PERMISSION || this == LOCATION_OFF || this == NO_LOCATION
}

/**
 * What the weather chip and pop-up show: [shown], the last good forecast for the place set now (null when there is
 * none yet), with [problem] when it couldn't be brought up to date, and [loading] while a request is out. [ready] is
 * false until the forecast kept on disk has been read.
 */
data class WeatherState(
    val shown: CachedWeather? = null,
    val problem: WeatherProblem? = null,
    val loading: Boolean = false,
    val ready: Boolean = false,
)

/** Where the weather is for, as set: the phone's location, or [city] (null until one is chosen). */
data class WeatherConfig(val mode: WeatherLocationMode, val city: WeatherPlace?)

/**
 * The search bar's weather (batch I): Open-Meteo's forecast for the phone's approximate location or a chosen city,
 * kept on disk with its time, so the last good one shows offline too.
 *
 * Nothing here runs by itself. [keepFresh] runs only while home's weather chip is on screen and home's window is
 * started (the chip's lifecycle effect): it fetches at once when the forecast is older than 30 minutes, then every 30
 * minutes, failed attempts again after 5 and 15 minutes (core `nextRefreshAt`). The settings' city search is
 * [searchPlaces]. Every request goes through one lock, so only one is ever out at a time, and only to Open-Meteo
 * ([WeatherHttp]). Failures never throw out of here: they become a [WeatherProblem], an unexpected one included
 * ([WeatherProblem.FAILED]), so nothing from here can crash home.
 *
 * [dir] is where the forecast is kept; it is only asked for on the IO dispatcher (resolving the app's files directory
 * touches the disk), never when this is made.
 */
class WeatherRepository(
    private val settings: SettingsStore,
    private val dir: () -> File,
    private val http: WeatherHttp,
    private val location: LocationSource,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(WeatherState())
    val state: StateFlow<WeatherState> = _state.asStateFlow()

    /** One request at a time, forecast or city search. */
    private val lock = Mutex()

    /** The last good forecast, for whatever place it was; read from disk once. */
    private var cache: CachedWeather? = null
    private var cacheRead = false

    private var history = RefreshHistory()

    /** The settings [history] belongs to; a change of place starts it afresh. */
    private var historyFor: WeatherConfig? = null

    /** Where the weather is for, as set, followed live. */
    val config: Flow<WeatherConfig> = combine(settings.flow(Prefs.WeatherLocation), settings.flow(Prefs.WeatherPlace)) { mode, place ->
        WeatherConfig(mode, decodePlace(place))
    }.distinctUntilChanged()

    /**
     * Keeps the forecast fresh for as long as the caller runs it (it never returns; cancel it): at once when due, then
     * on the schedule, starting over whenever the place set changes.
     */
    suspend fun keepFresh() {
        readCache()
        config.collectLatest { config ->
            show(config)
            // A problem found on the phone (no access yet, location off) is looked at again each time home comes back.
            if (_state.value.problem?.local == true) history = history.copy(lastAttempt = null, failures = 0)
            while (true) {
                if (refreshDue(history, now())) refresh(config)
                delay((nextRefreshAt(history, now()) - now()).coerceAtLeast(MIN_WAIT_MS))
            }
        }
    }

    /**
     * The kept forecast for the place set now, read from disk if it hasn't been yet, with no request made; null when
     * there is none. For the At a glance widget, which never fetches.
     */
    suspend fun cached(): CachedWeather? {
        readCache()
        val config = config.first()
        return cache?.takeIf { it.isFor(config) }
    }

    /** Tries again now (the pop-up's Try again), unless a request is already out. */
    suspend fun retry() {
        if (lock.isLocked) return
        readCache()
        val config = config.first()
        show(config)
        refresh(config, force = true)
    }

    /**
     * Places named like [query], their names in [language] where Open-Meteo knows them: for the settings' city search.
     * Empty for a query too short to search; an [IOException] when Open-Meteo can't be reached.
     */
    suspend fun searchPlaces(query: String, language: String): List<WeatherPlace> {
        val url = OpenMeteo.geocodingUrl(query, language) ?: return emptyList()
        return lock.withLock { OpenMeteo.parsePlaces(http.get(url)) }
    }

    private suspend fun refresh(config: WeatherConfig, force: Boolean = false) = lock.withLock {
        // Another caller may have just done it.
        if (!force && !refreshDue(history, now())) return@withLock
        _state.update { it.copy(loading = true) }
        val at = now()
        val outcome = try {
            fetch(config)
        } catch (e: CancellationException) {
            _state.update { it.copy(loading = false) }
            throw e
        } catch (e: Exception) {
            // Anything the platform throws that the steps below don't expect (location, the network, parsing): the
            // chip shows "couldn't update" instead of crashing home, whose composition runs this.
            Log.w(TAG, "The weather couldn't be updated", e)
            Outcome.Missed(WeatherProblem.FAILED)
        }
        when (outcome) {
            is Outcome.Got -> {
                cache = outcome.weather
                writeCache(outcome.weather)
                history = history.succeeded(at)
                _state.value = WeatherState(shown = outcome.weather, problem = null, loading = false, ready = true)
            }
            is Outcome.Missed -> {
                history = history.failed(at)
                _state.update { it.copy(problem = outcome.problem, loading = false, ready = true) }
            }
        }
    }

    /** What a request came back with: a forecast, or what stood in the way. */
    private sealed interface Outcome {
        class Got(val weather: CachedWeather) : Outcome

        class Missed(val problem: WeatherProblem) : Outcome
    }

    /** A new forecast for [config], or what stood in the way. */
    private suspend fun fetch(config: WeatherConfig): Outcome {
        val (place, fromDevice) = when (config.mode) {
            WeatherLocationMode.CITY -> (config.city ?: return Outcome.Missed(WeatherProblem.NO_CITY)) to false
            WeatherLocationMode.DEVICE -> when (val fix = location.current()) {
                is LocationFix.At -> WeatherPlace("", fix.latitude, fix.longitude) to true
                LocationFix.NoPermission -> return Outcome.Missed(WeatherProblem.NO_PERMISSION)
                LocationFix.Off -> return Outcome.Missed(WeatherProblem.LOCATION_OFF)
                LocationFix.Unknown -> return Outcome.Missed(WeatherProblem.NO_LOCATION)
            }
        }
        val body = try {
            http.get(OpenMeteo.forecastUrl(place.latitude, place.longitude))
        } catch (e: IOException) {
            Log.i(TAG, "The weather couldn't be fetched: ${e.message}")
            return Outcome.Missed(WeatherProblem.OFFLINE)
        }
        val forecast = OpenMeteo.parseForecast(body) ?: return Outcome.Missed(WeatherProblem.BAD_REPLY)
        return Outcome.Got(CachedWeather(now(), place, fromDevice, forecast))
    }

    /** Shows the kept forecast if it is for [config]'s place; a new place starts the schedule afresh. */
    private fun show(config: WeatherConfig) {
        val matching = cache?.takeIf { it.isFor(config) }
        if (historyFor != config) {
            history = matching?.let { RefreshHistory(lastSuccess = it.fetchedAt) } ?: RefreshHistory()
            historyFor = config
            _state.value = WeatherState(shown = matching, problem = null, loading = false, ready = true)
        } else {
            _state.update { it.copy(shown = matching, ready = true) }
        }
    }

    private fun CachedWeather.isFor(config: WeatherConfig): Boolean = when (config.mode) {
        // The phone's location moves: its last forecast stands until the next one.
        WeatherLocationMode.DEVICE -> fromDevice
        WeatherLocationMode.CITY -> !fromDevice && config.city != null && samePlace(place, config.city)
    }

    private suspend fun readCache() {
        if (cacheRead) return
        cache = withContext(Dispatchers.IO) {
            try {
                File(dir(), CACHE_FILE).takeIf { it.isFile }?.readText()?.let(::decodeCache)
            } catch (e: IOException) {
                Log.w(TAG, "The kept forecast couldn't be read", e)
                null
            } catch (e: RuntimeException) {
                Log.w(TAG, "The kept forecast couldn't be read", e)
                null
            }
        }
        cacheRead = true
    }

    /** Written beside the old one, then moved over it, so a cut-off write never leaves half a forecast. */
    private suspend fun writeCache(weather: CachedWeather) = withContext(Dispatchers.IO) {
        try {
            val dir = dir()
            dir.mkdirs()
            val target = File(dir, CACHE_FILE)
            val part = File(dir, "$CACHE_FILE.part")
            part.writeText(encodeCache(weather))
            if (!part.renameTo(target)) {
                target.delete()
                if (!part.renameTo(target)) throw IOException("couldn't move the forecast into place")
            }
        } catch (e: IOException) {
            Log.w(TAG, "The forecast couldn't be kept", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "The forecast couldn't be kept", e)
        }
    }

    private companion object {
        const val TAG = "Weather"
        const val CACHE_FILE = "forecast.json"

        /** The shortest wait between two looks at the schedule. */
        const val MIN_WAIT_MS = 1_000L
    }
}
