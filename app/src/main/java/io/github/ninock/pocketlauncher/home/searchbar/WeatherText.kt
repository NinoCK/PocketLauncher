package io.github.ninock.pocketlauncher.home.searchbar

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.text.util.LocalePreferences
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.weather.Forecast
import io.github.ninock.pocketlauncher.core.weather.TemperatureChoice
import io.github.ninock.pocketlauncher.core.weather.TemperatureUnit
import io.github.ninock.pocketlauncher.core.weather.WeatherCondition
import io.github.ninock.pocketlauncher.core.weather.WeatherIcon
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The drawable of [this] weather icon (Material Symbols, filled). */
@DrawableRes
internal fun WeatherIcon.drawable(): Int = when (this) {
    WeatherIcon.SUN -> R.drawable.ic_weather_sun
    WeatherIcon.CLEAR_NIGHT -> R.drawable.ic_weather_clear_night
    WeatherIcon.PARTLY_CLOUDY_DAY -> R.drawable.ic_weather_partly_cloudy_day
    WeatherIcon.PARTLY_CLOUDY_NIGHT -> R.drawable.ic_weather_partly_cloudy_night
    WeatherIcon.CLOUD -> R.drawable.ic_weather_cloud
    WeatherIcon.FOG -> R.drawable.ic_weather_fog
    WeatherIcon.DRIZZLE -> R.drawable.ic_weather_drizzle
    WeatherIcon.RAIN -> R.drawable.ic_weather_rain
    WeatherIcon.SNOW -> R.drawable.ic_weather_snow
    WeatherIcon.THUNDERSTORM -> R.drawable.ic_weather_thunderstorm
}

/** What [this] condition is called, in the app's language. */
@StringRes
internal fun WeatherCondition.label(): Int = when (this) {
    WeatherCondition.CLEAR -> R.string.weather_clear
    WeatherCondition.MAINLY_CLEAR -> R.string.weather_mainly_clear
    WeatherCondition.PARTLY_CLOUDY -> R.string.weather_partly_cloudy
    WeatherCondition.OVERCAST -> R.string.weather_overcast
    WeatherCondition.FOG -> R.string.weather_fog
    WeatherCondition.DRIZZLE -> R.string.weather_drizzle
    WeatherCondition.FREEZING_DRIZZLE -> R.string.weather_freezing_drizzle
    WeatherCondition.LIGHT_RAIN -> R.string.weather_light_rain
    WeatherCondition.RAIN -> R.string.weather_rain
    WeatherCondition.HEAVY_RAIN -> R.string.weather_heavy_rain
    WeatherCondition.FREEZING_RAIN -> R.string.weather_freezing_rain
    WeatherCondition.LIGHT_SNOW -> R.string.weather_light_snow
    WeatherCondition.SNOW -> R.string.weather_snow
    WeatherCondition.HEAVY_SNOW -> R.string.weather_heavy_snow
    WeatherCondition.SNOW_GRAINS -> R.string.weather_snow_grains
    WeatherCondition.RAIN_SHOWERS -> R.string.weather_rain_showers
    WeatherCondition.HEAVY_RAIN_SHOWERS -> R.string.weather_heavy_rain_showers
    WeatherCondition.SNOW_SHOWERS -> R.string.weather_snow_showers
    WeatherCondition.THUNDERSTORM -> R.string.weather_thunderstorm
    WeatherCondition.THUNDERSTORM_HAIL -> R.string.weather_thunderstorm_hail
    WeatherCondition.UNKNOWN -> R.string.weather_unknown
}

/** The eight compass points' short names, north first and clockwise (core `compassPoint`). */
internal val CompassPoints = intArrayOf(
    R.string.weather_wind_n,
    R.string.weather_wind_ne,
    R.string.weather_wind_e,
    R.string.weather_wind_se,
    R.string.weather_wind_s,
    R.string.weather_wind_sw,
    R.string.weather_wind_w,
    R.string.weather_wind_nw,
)

/** The region's own temperature unit: the user's regional preference on Android 14+, else the locale's (°F in the US). */
internal fun regionTemperatureUnit(): TemperatureUnit =
    if (LocalePreferences.getTemperatureUnit() == LocalePreferences.TemperatureUnit.FAHRENHEIT) TemperatureUnit.FAHRENHEIT else TemperatureUnit.CELSIUS

/** The unit temperatures are shown in for [choice], worked out again when the language or region changes. */
@Composable
internal fun rememberTemperatureUnit(choice: TemperatureChoice): TemperatureUnit {
    val locales = LocalConfiguration.current.locales
    return remember(choice, locales) { choice.resolve(regionTemperatureUnit()) }
}

/** The place's own time zone, for the forecast's hours and days: its name when known, else its offset. */
internal fun Forecast.zone(): ZoneId = timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneOffset.ofTotalSeconds(utcOffsetSeconds)

/** Formats moments as the locale writes [skeleton] (an ICU skeleton, such as "Hm" or "EEE"), in [zone]. */
internal class MomentFormat(skeleton: String, locale: Locale, private val zone: ZoneId) {
    private val formatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

    fun format(epochSeconds: Long): String = formatter.format(Instant.ofEpochSecond(epochSeconds).atZone(zone))
}
