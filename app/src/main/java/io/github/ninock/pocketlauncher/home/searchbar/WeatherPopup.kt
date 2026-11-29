package io.github.ninock.pocketlauncher.home.searchbar

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.weather.CachedWeather
import io.github.ninock.pocketlauncher.core.weather.CurrentWeather
import io.github.ninock.pocketlauncher.core.weather.DayWeather
import io.github.ninock.pocketlauncher.core.weather.HourWeather
import io.github.ninock.pocketlauncher.core.weather.TemperatureUnit
import io.github.ninock.pocketlauncher.core.weather.compassPoint
import io.github.ninock.pocketlauncher.core.weather.conditionOf
import io.github.ninock.pocketlauncher.core.weather.iconOf
import io.github.ninock.pocketlauncher.core.weather.isStale
import io.github.ninock.pocketlauncher.core.weather.localDayOf
import io.github.ninock.pocketlauncher.core.weather.nextDays
import io.github.ninock.pocketlauncher.core.weather.nextHours
import io.github.ninock.pocketlauncher.core.weather.temperatureIn
import io.github.ninock.pocketlauncher.core.weather.today
import io.github.ninock.pocketlauncher.core.weather.windIn
import io.github.ninock.pocketlauncher.weather.WeatherProblem
import io.github.ninock.pocketlauncher.weather.WeatherRepository
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * The weather pop-up (batch I): an in-tree card anchored to the search bar, in the home window's own tree (a menu
 * layer; tapping outside, Back and Home close it). It shows the place and when the forecast came, the conditions now
 * (temperature, feels-like, the condition, today's high and low, wind and humidity), the next 12 hours and the next 5
 * days, and Open-Meteo's attribution. A forecast more than three hours old is greyed; when there is none, or it
 * couldn't be brought up to date, it says why, with Settings or Try again. [onSettings] opens Settings › Search bar.
 */
@Composable
internal fun WeatherPopup(weather: WeatherRepository, unit: TemperatureUnit, onSettings: () -> Unit) {
    val state by weather.state.collectAsStateWithLifecycle()
    val now = rememberMinute()
    val scope = rememberCoroutineScope()
    val shown = state.shown
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Header(shown, loading = state.loading, now = now)
            state.problem?.let { problem ->
                Problem(
                    problem,
                    hasForecast = shown != null,
                    onSettings = onSettings,
                    onRetry = { scope.launch { weather.retry() } },
                )
            }
            when {
                shown != null -> Forecast(shown, unit, now, Modifier.alpha(if (isStale(shown.fetchedAt, now)) STALE_ALPHA else 1f))
                state.problem == null -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(32.dp))
                    Text(stringResource(R.string.weather_loading), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                stringResource(R.string.weather_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The place, and when its forecast came. */
@Composable
private fun Header(shown: CachedWeather?, loading: Boolean, now: Long) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val place = when {
                shown == null -> stringResource(R.string.weather_title)
                shown.fromDevice -> stringResource(R.string.weather_my_location)
                else -> shown.place.name
            }
            Text(
                place,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (shown != null) {
                // The phone's own clock and time zone: when it came here.
                val skeleton = if (DateFormat.is24HourFormat(context)) "Hm" else "hm"
                val sameDay = remember(shown.fetchedAt, now) { sameLocalDay(shown.fetchedAt, now) }
                val at = remember(shown.fetchedAt, locale, skeleton, sameDay) {
                    MomentFormat(if (sameDay) skeleton else "EEE$skeleton", locale, ZoneId.systemDefault()).format(shown.fetchedAt / 1000L)
                }
                val detail = shown.place.detail?.takeIf { !shown.fromDevice }
                Text(
                    listOfNotNull(detail, stringResource(R.string.weather_updated, at)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (loading && shown != null) LoadingIndicator(Modifier.size(28.dp))
    }
}

/** Why the forecast is missing or out of date, and what to do about it. */
@Composable
private fun Problem(problem: WeatherProblem, hasForecast: Boolean, onSettings: () -> Unit, onRetry: () -> Unit) {
    val text = when (problem) {
        WeatherProblem.NO_CITY -> R.string.weather_problem_no_city
        WeatherProblem.NO_PERMISSION -> R.string.weather_problem_no_permission
        WeatherProblem.LOCATION_OFF -> R.string.weather_problem_location_off
        WeatherProblem.NO_LOCATION -> R.string.weather_problem_no_location
        WeatherProblem.OFFLINE -> if (hasForecast) R.string.weather_problem_offline_kept else R.string.weather_problem_offline
        WeatherProblem.BAD_REPLY -> R.string.weather_problem_bad_reply
        // I fix wave: an unexpected error is "couldn't update", over the last forecast when there is one.
        WeatherProblem.FAILED -> if (hasForecast) R.string.weather_problem_offline_kept else R.string.weather_problem_failed
    }
    val settings = problem == WeatherProblem.NO_CITY || problem == WeatherProblem.NO_PERMISSION || problem == WeatherProblem.LOCATION_OFF
    val retry = problem != WeatherProblem.NO_CITY && problem != WeatherProblem.NO_PERMISSION
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (settings) FilledTonalButton(onClick = onSettings) { Text(stringResource(R.string.weather_open_settings)) }
            if (retry) TextButton(onClick = onRetry) { Text(stringResource(R.string.weather_retry)) }
        }
    }
}

/** The conditions now, the next 12 hours and the next 5 days. */
@Composable
private fun Forecast(shown: CachedWeather, unit: TemperatureUnit, now: Long, modifier: Modifier) {
    val forecast = shown.forecast
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember(forecast) { forecast.zone() }
    val hourSkeleton = if (DateFormat.is24HourFormat(context)) "Hm" else "ha"
    val hourFormat = remember(locale, zone, hourSkeleton) { MomentFormat(hourSkeleton, locale, zone) }
    val dayFormat = remember(locale, zone) { MomentFormat("EEE", locale, zone) }
    val hours = remember(forecast, now) { forecast.nextHours(now) }
    val days = remember(forecast, now) { forecast.nextDays(now) }
    val today = remember(forecast, now) { forecast.today(now) }
    val tomorrow = remember(forecast, now) { forecast.localDayOf(now / 1000L) + 1 }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Now(forecast.current, today, unit)
        if (hours.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.weather_next_hours), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                hours.forEach { hour -> Hour(hour, hourFormat.format(hour.time), unit) }
            }
        }
        if (days.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.weather_next_days), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                days.forEach { day ->
                    val name = if (forecast.localDayOf(day) == tomorrow) stringResource(R.string.weather_tomorrow) else dayFormat.format(day.date)
                    Day(day, name, unit)
                }
            }
        }
    }
}

@Composable
private fun Now(current: CurrentWeather, today: DayWeather?, unit: TemperatureUnit) {
    val condition = conditionOf(current.code)
    val degrees: @Composable (Double) -> String = { stringResource(R.string.weather_degrees, temperatureIn(it, unit)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(
            painterResource(iconOf(condition, current.isDay).drawable()),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Text(degrees(current.temperatureC), style = MaterialTheme.typography.displaySmall)
        Column(Modifier.weight(1f)) {
            Text(stringResource(condition.label()), style = MaterialTheme.typography.titleSmall)
            current.feelsLikeC?.let { Text(stringResource(R.string.weather_feels_like, degrees(it)), style = MaterialTheme.typography.bodyMedium) }
            today?.let { Text(stringResource(R.string.weather_high_low, degrees(it.maxC), degrees(it.minC)), style = MaterialTheme.typography.bodyMedium) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        current.windKmh?.let { kmh ->
            val speed = stringResource(
                if (unit == TemperatureUnit.FAHRENHEIT) R.string.weather_wind_mph else R.string.weather_wind_kmh,
                windIn(kmh, unit),
            )
            val from = current.windDegrees?.let { stringResource(CompassPoints[compassPoint(it)]) }
            Fact(R.drawable.ic_air, stringResource(R.string.weather_wind, listOfNotNull(speed, from).joinToString(" ")))
        }
        current.humidity?.let { Fact(R.drawable.ic_water_drop, stringResource(R.string.weather_humidity, it)) }
    }
}

/** A small fact with its icon, read as its text. */
@Composable
private fun Fact(@DrawableRes icon: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Hour(hour: HourWeather, time: String, unit: TemperatureUnit) {
    val condition = conditionOf(hour.code)
    val temperature = stringResource(R.string.weather_degrees, temperatureIn(hour.temperatureC, unit))
    val chance = hour.precipitationChance?.takeIf { it >= MIN_CHANCE }?.let { stringResource(R.string.weather_chance, it) }
    val description = listOfNotNull(time, temperature, stringResource(condition.label()), chance).joinToString(", ")
    Column(
        Modifier.width(48.dp).clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(time, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Icon(painterResource(iconOf(condition, hour.isDay).drawable()), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Text(temperature, style = MaterialTheme.typography.labelLarge)
        // Kept for every hour, blank when there is little chance, so the hours stay in line.
        Text(chance ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
private fun Day(day: DayWeather, name: String, unit: TemperatureUnit) {
    val condition = conditionOf(day.code)
    val range = stringResource(
        R.string.weather_day_range,
        stringResource(R.string.weather_degrees, temperatureIn(day.maxC, unit)),
        stringResource(R.string.weather_degrees, temperatureIn(day.minC, unit)),
    )
    val chance = day.precipitationChance?.takeIf { it >= MIN_CHANCE }?.let { stringResource(R.string.weather_chance, it) }
    val description = listOfNotNull(name, stringResource(condition.label()), range, chance).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(chance ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        Icon(painterResource(iconOf(condition, isDay = true).drawable()), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Text(range, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(88.dp), maxLines = 1, textAlign = TextAlign.End)
    }
}

/** True when [a] and [b] (epoch ms) fall on the same day on the phone's own clock. */
private fun sameLocalDay(a: Long, b: Long): Boolean {
    val zone = ZoneId.systemDefault()
    return java.time.Instant.ofEpochMilli(a).atZone(zone).toLocalDate() == java.time.Instant.ofEpochMilli(b).atZone(zone).toLocalDate()
}

/** How faded an out-of-date forecast is. */
private const val STALE_ALPHA = 0.55f

/** The least chance of rain or snow worth showing. */
private const val MIN_CHANCE = 20
