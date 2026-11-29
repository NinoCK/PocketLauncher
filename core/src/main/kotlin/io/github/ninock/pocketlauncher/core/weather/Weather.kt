package io.github.ninock.pocketlauncher.core.weather

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/*
 * The search bar's weather (batch I, change 8): Open-Meteo's forecast for one place, as the launcher keeps and shows
 * it. Temperatures are kept in °C and wind in km/h, as fetched; the units are applied when shown, so changing them
 * needs no new request. Times are epoch seconds, as Open-Meteo gives them with `timeformat=unixtime`.
 */

/** A place the weather is for: a city chosen in the settings, or the phone's own (approximate) location. */
@Serializable
data class WeatherPlace(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** What tells places of the same name apart: the region and the country, such as "Attica, Greece". */
    val detail: String? = null,
)

/** Where the weather is for: the phone's approximate location (the default), or a city chosen in the settings. */
enum class WeatherLocationMode { DEVICE, CITY }

/** The conditions now. [time] is when Open-Meteo measured them; [isDay] whether the sun is up there then. */
@Serializable
data class CurrentWeather(
    val time: Long,
    val temperatureC: Double,
    val feelsLikeC: Double? = null,
    val humidity: Int? = null,
    val windKmh: Double? = null,
    val windDegrees: Int? = null,
    val code: Int,
    val isDay: Boolean = true,
)

/** One hour of the forecast, starting at [time]. */
@Serializable
data class HourWeather(val time: Long, val temperatureC: Double, val code: Int, val isDay: Boolean = true, val precipitationChance: Int? = null)

/** One day of the forecast; [date] is that day's local midnight. */
@Serializable
data class DayWeather(val date: Long, val code: Int, val maxC: Double, val minC: Double, val precipitationChance: Int? = null)

/** Open-Meteo's forecast for one place, in that place's time zone ([timezone], [utcOffsetSeconds]). */
@Serializable
data class Forecast(
    val latitude: Double,
    val longitude: Double,
    val timezone: String? = null,
    val utcOffsetSeconds: Int = 0,
    val current: CurrentWeather,
    val hourly: List<HourWeather> = emptyList(),
    val daily: List<DayWeather> = emptyList(),
)

/** The last forecast that arrived, kept on disk: when it came ([fetchedAt], epoch ms), and for which place. */
@Serializable
data class CachedWeather(
    val fetchedAt: Long,
    val place: WeatherPlace,
    /** For the phone's own location (then [place]'s name is empty), not a chosen city. */
    val fromDevice: Boolean,
    val forecast: Forecast,
)

/** WMO weather interpretation codes (Open-Meteo's `weather_code`), as the launcher names them. */
enum class WeatherCondition {
    CLEAR,
    MAINLY_CLEAR,
    PARTLY_CLOUDY,
    OVERCAST,
    FOG,
    DRIZZLE,
    FREEZING_DRIZZLE,
    LIGHT_RAIN,
    RAIN,
    HEAVY_RAIN,
    FREEZING_RAIN,
    LIGHT_SNOW,
    SNOW,
    HEAVY_SNOW,
    SNOW_GRAINS,
    RAIN_SHOWERS,
    HEAVY_RAIN_SHOWERS,
    SNOW_SHOWERS,
    THUNDERSTORM,
    THUNDERSTORM_HAIL,

    /** A code the WMO table doesn't have (or a newer one). */
    UNKNOWN,
}

/** The icons the weather is drawn with. */
enum class WeatherIcon { SUN, CLEAR_NIGHT, PARTLY_CLOUDY_DAY, PARTLY_CLOUDY_NIGHT, CLOUD, FOG, DRIZZLE, RAIN, SNOW, THUNDERSTORM }

/** The condition WMO code [code] stands for. */
fun conditionOf(code: Int): WeatherCondition = when (code) {
    0 -> WeatherCondition.CLEAR
    1 -> WeatherCondition.MAINLY_CLEAR
    2 -> WeatherCondition.PARTLY_CLOUDY
    3 -> WeatherCondition.OVERCAST
    45, 48 -> WeatherCondition.FOG
    51, 53, 55 -> WeatherCondition.DRIZZLE
    56, 57 -> WeatherCondition.FREEZING_DRIZZLE
    61 -> WeatherCondition.LIGHT_RAIN
    63 -> WeatherCondition.RAIN
    65 -> WeatherCondition.HEAVY_RAIN
    66, 67 -> WeatherCondition.FREEZING_RAIN
    71 -> WeatherCondition.LIGHT_SNOW
    73 -> WeatherCondition.SNOW
    75 -> WeatherCondition.HEAVY_SNOW
    77 -> WeatherCondition.SNOW_GRAINS
    80, 81 -> WeatherCondition.RAIN_SHOWERS
    82 -> WeatherCondition.HEAVY_RAIN_SHOWERS
    85, 86 -> WeatherCondition.SNOW_SHOWERS
    95 -> WeatherCondition.THUNDERSTORM
    96, 99 -> WeatherCondition.THUNDERSTORM_HAIL
    else -> WeatherCondition.UNKNOWN
}

/** The icon of [condition], by day or by night ([isDay]): the clear and partly cloudy skies have night versions. */
fun iconOf(condition: WeatherCondition, isDay: Boolean): WeatherIcon = when (condition) {
    WeatherCondition.CLEAR, WeatherCondition.MAINLY_CLEAR -> if (isDay) WeatherIcon.SUN else WeatherIcon.CLEAR_NIGHT
    WeatherCondition.PARTLY_CLOUDY -> if (isDay) WeatherIcon.PARTLY_CLOUDY_DAY else WeatherIcon.PARTLY_CLOUDY_NIGHT
    WeatherCondition.OVERCAST, WeatherCondition.UNKNOWN -> WeatherIcon.CLOUD
    WeatherCondition.FOG -> WeatherIcon.FOG
    WeatherCondition.DRIZZLE, WeatherCondition.FREEZING_DRIZZLE -> WeatherIcon.DRIZZLE
    WeatherCondition.LIGHT_RAIN, WeatherCondition.RAIN, WeatherCondition.HEAVY_RAIN, WeatherCondition.FREEZING_RAIN,
    WeatherCondition.RAIN_SHOWERS, WeatherCondition.HEAVY_RAIN_SHOWERS,
    -> WeatherIcon.RAIN
    WeatherCondition.LIGHT_SNOW, WeatherCondition.SNOW, WeatherCondition.HEAVY_SNOW, WeatherCondition.SNOW_GRAINS,
    WeatherCondition.SNOW_SHOWERS,
    -> WeatherIcon.SNOW
    WeatherCondition.THUNDERSTORM, WeatherCondition.THUNDERSTORM_HAIL -> WeatherIcon.THUNDERSTORM
}

/** The unit temperatures are shown in. Wind follows it: km/h with °C, mph with °F. */
enum class TemperatureUnit { CELSIUS, FAHRENHEIT }

/** The stored choice of unit: the region's (the default), or one the user picked. */
enum class TemperatureChoice {
    BY_REGION,
    CELSIUS,
    FAHRENHEIT,
    ;

    /** The unit in use, where the region's own is [regionUnit]. */
    fun resolve(regionUnit: TemperatureUnit): TemperatureUnit = when (this) {
        BY_REGION -> regionUnit
        CELSIUS -> TemperatureUnit.CELSIUS
        FAHRENHEIT -> TemperatureUnit.FAHRENHEIT
    }
}

/** [celsius] in [unit], rounded to a whole degree (halves away from zero, never "-0"). */
fun temperatureIn(celsius: Double, unit: TemperatureUnit): Int {
    val value = if (unit == TemperatureUnit.FAHRENHEIT) celsius * 9.0 / 5.0 + 32.0 else celsius
    val rounded = Math.round(kotlin.math.abs(value)).toInt() * (if (value < 0) -1 else 1)
    return if (rounded == 0) 0 else rounded
}

/** [kmh] as the wind is shown with [unit]: km/h for °C, mph for °F, rounded. */
fun windIn(kmh: Double, unit: TemperatureUnit): Int =
    (if (unit == TemperatureUnit.FAHRENHEIT) kmh / KM_PER_MILE else kmh).roundToInt().coerceAtLeast(0)

/** Which of the eight compass points (0 = north, then clockwise: NE, E, SE, S, SW, W, NW) the wind comes from. */
fun compassPoint(degrees: Int): Int = Math.floorMod(((Math.floorMod(degrees, 360) + 22.5) / 45.0).toInt(), 8)

private const val KM_PER_MILE = 1.609344
