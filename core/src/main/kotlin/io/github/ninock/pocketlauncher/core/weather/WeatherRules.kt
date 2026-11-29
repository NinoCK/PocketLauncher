package io.github.ninock.pocketlauncher.core.weather

import kotlinx.serialization.json.Json
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * When the weather is fetched, how old is too old, and which hours and days the pop-up shows. The weather is fetched
 * only while home is in view: when it comes into view with data older than [WEATHER_REFRESH_MS], then every
 * [WEATHER_REFRESH_MS] while it stays there. A failed attempt is tried again sooner at first ([retryDelayMs]), never
 * more often than every 5 minutes. The last good forecast is kept and shown, offline too, greyed once it is older than
 * [WEATHER_STALE_MS].
 */

/** How old the forecast may get before home fetches a new one. */
const val WEATHER_REFRESH_MS = 30 * 60_000L

/** How old the forecast may get before it is shown greyed out, as out of date. */
const val WEATHER_STALE_MS = 3 * 60 * 60_000L

/** How far a new location may be from the forecast's place before that forecast is taken as another place's. */
const val SAME_PLACE_KM = 5.0

/** The hours the pop-up lists, and the days after today. */
const val FORECAST_HOURS = 12
const val FORECAST_NEXT_DAYS = 5

/** How long after the [failures]th failed attempt in a row the next one is made: 5 minutes, then 15, then 30. */
fun retryDelayMs(failures: Int): Long = when {
    failures <= 0 -> 0L
    failures == 1 -> 5 * 60_000L
    failures == 2 -> 15 * 60_000L
    else -> WEATHER_REFRESH_MS
}

/**
 * What the refresh schedule knows: when the last forecast arrived ([lastSuccess], epoch ms), when the last attempt was
 * made, and how many attempts have failed since the last success.
 */
data class RefreshHistory(val lastSuccess: Long? = null, val lastAttempt: Long? = null, val failures: Int = 0) {
    fun succeeded(at: Long): RefreshHistory = RefreshHistory(lastSuccess = at, lastAttempt = at, failures = 0)

    fun failed(at: Long): RefreshHistory = copy(lastAttempt = at, failures = failures + 1)
}

/**
 * When the next attempt is due, at the earliest [now]: [WEATHER_REFRESH_MS] after the last forecast (at once without
 * one), and after a failure not before its retry delay. A time in the future (the clock was put back) counts as now.
 */
fun nextRefreshAt(history: RefreshHistory, now: Long): Long {
    val byAge = history.lastSuccess?.let { if (it > now) now else it + WEATHER_REFRESH_MS } ?: now
    val attempt = history.lastAttempt
    val byRetry = if (history.failures > 0 && attempt != null) {
        if (attempt > now) now else attempt + retryDelayMs(history.failures)
    } else {
        now
    }
    return max(max(byAge, byRetry), now)
}

/** True when an attempt is due at [now]. */
fun refreshDue(history: RefreshHistory, now: Long): Boolean = nextRefreshAt(history, now) <= now

/** True when a forecast fetched at [fetchedAt] is out of date at [now] and should be shown greyed out. */
fun isStale(fetchedAt: Long, now: Long): Boolean = now - fetchedAt > WEATHER_STALE_MS

/** The local day number (days since 1970-01-01 in the forecast's time zone) of the moment [epochSeconds]. */
fun Forecast.localDayOf(epochSeconds: Long): Long = Math.floorDiv(epochSeconds + utcOffsetSeconds, SECONDS_PER_DAY)

/**
 * The local day number of [day]. Its date is the day's local midnight, which a daylight-saving change between it and
 * now shifts by an hour against today's offset, so it is rounded to the nearest day rather than floored.
 */
fun Forecast.localDayOf(day: DayWeather): Long = Math.floorDiv(day.date + utcOffsetSeconds + SECONDS_PER_DAY / 2, SECONDS_PER_DAY)

/** The next [count] hours after [nowMs], in order: the hours that start after it. */
fun Forecast.nextHours(nowMs: Long, count: Int = FORECAST_HOURS): List<HourWeather> =
    hourly.filter { it.time * 1000L > nowMs }.sortedBy { it.time }.take(count)

/** Today at the place, for its high and low; null when the forecast doesn't reach today. */
fun Forecast.today(nowMs: Long): DayWeather? {
    val today = localDayOf(nowMs / 1000L)
    return daily.firstOrNull { localDayOf(it) == today }
}

/** The [count] days after today at the place, in order. */
fun Forecast.nextDays(nowMs: Long, count: Int = FORECAST_NEXT_DAYS): List<DayWeather> {
    val today = localDayOf(nowMs / 1000L)
    return daily.filter { localDayOf(it) > today }.sortedBy { it.date }.take(count)
}

/** The distance between two points on the Earth, in km (haversine). */
fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * EARTH_RADIUS_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

/** True when [a] and [b] are within [SAME_PLACE_KM] of each other: one forecast serves both. */
fun samePlace(a: WeatherPlace, b: WeatherPlace): Boolean = distanceKm(a.latitude, a.longitude, b.latitude, b.longitude) <= SAME_PLACE_KM

private val storage = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** [place] as stored in the settings; "" for none. */
fun encodePlace(place: WeatherPlace?): String = place?.let { storage.encodeToString(WeatherPlace.serializer(), it) } ?: ""

/** A place [encodePlace] stored; null for none, or for a value that can't be read. */
fun decodePlace(stored: String?): WeatherPlace? {
    if (stored.isNullOrBlank()) return null
    return try {
        storage.decodeFromString(WeatherPlace.serializer(), stored)
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** [cached] as written to disk. */
fun encodeCache(cached: CachedWeather): String = storage.encodeToString(CachedWeather.serializer(), cached)

/** A forecast [encodeCache] wrote; null when there is none or it can't be read (from another version, say). */
fun decodeCache(stored: String?): CachedWeather? {
    if (stored.isNullOrBlank()) return null
    return try {
        storage.decodeFromString(CachedWeather.serializer(), stored)
    } catch (_: IllegalArgumentException) {
        null
    }
}

private const val SECONDS_PER_DAY = 86_400L
private const val EARTH_RADIUS_KM = 6371.0
