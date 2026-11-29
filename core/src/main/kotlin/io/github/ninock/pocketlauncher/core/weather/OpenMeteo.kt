package io.github.ninock.pocketlauncher.core.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/*
 * Open-Meteo (open-meteo.com), free and without an API key: the launcher's only network use. Its forecast API gives
 * the weather for a latitude and longitude; its geocoding API finds places by name for the settings' city search.
 * Every address the launcher ever asks for is built here, on these two hosts, over https.
 */
object OpenMeteo {
    const val FORECAST_HOST = "api.open-meteo.com"
    const val GEOCODING_HOST = "geocoding-api.open-meteo.com"

    /** The only hosts the launcher talks to. */
    val HOSTS: Set<String> = setOf(FORECAST_HOST, GEOCODING_HOST)

    /** Days asked for: today, for its high and low, and the five after it. */
    const val FORECAST_DAYS = 6

    /** Places the city search lists. */
    const val PLACES = 5

    /** The shortest and longest name the city search sends. */
    const val MIN_QUERY = 2
    const val MAX_QUERY = 80

    /**
     * The forecast for [latitude], [longitude] (rounded to two decimals, about a kilometre: enough for the weather,
     * and no more precise than it needs to be), in the place's own time zone, temperatures in °C and wind in km/h.
     */
    fun forecastUrl(latitude: Double, longitude: Double): String =
        "https://$FORECAST_HOST/v1/forecast" +
            "?latitude=${coordinate(latitude)}&longitude=${coordinate(longitude)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,is_day,weather_code,wind_speed_10m,wind_direction_10m" +
            "&hourly=temperature_2m,weather_code,is_day,precipitation_probability" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&timeformat=unixtime&forecast_days=$FORECAST_DAYS"

    /** Places named like [query] (null when it is too short to search), their names in [language] where known. */
    fun geocodingUrl(query: String, language: String): String? {
        val name = cleanQuery(query) ?: return null
        // The charset-name overload: the Charset one is missing below Android 13, where this code also runs.
        return "https://$GEOCODING_HOST/v1/search?name=${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}" +
            "&count=$PLACES&language=${geocodingLanguage(language)}&format=json"
    }

    /** [query] trimmed, its spaces squeezed and cut to [MAX_QUERY]; null when shorter than [MIN_QUERY]. */
    fun cleanQuery(query: String): String? {
        val name = query.trim().replace(Regex("\\s+"), " ").take(MAX_QUERY).trim()
        return name.takeIf { it.length >= MIN_QUERY }
    }

    /** The geocoding language for the app's [language]: Greek and French as they are, anything else English. */
    fun geocodingLanguage(language: String): String = when (language.lowercase(Locale.ROOT)) {
        "el" -> "el"
        "fr" -> "fr"
        else -> "en"
    }

    private fun coordinate(value: Double): String = String.format(Locale.ROOT, "%.2f", value)

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    /**
     * The forecast in an Open-Meteo forecast response, or null when it isn't one (an error reply, or the current
     * conditions missing). Hours and days with a missing value are left out.
     */
    fun parseForecast(body: String): Forecast? {
        val dto = try {
            json.decodeFromString<ForecastDto>(body)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (dto.error == true) return null
        val now = dto.current ?: return null
        val temperature = now.temperature ?: return null
        val code = now.code ?: return null
        val hourly = dto.hourly?.let { h ->
            h.time.indices.mapNotNull { i ->
                val t = h.temperature.getOrNull(i) ?: return@mapNotNull null
                val c = h.code.getOrNull(i) ?: return@mapNotNull null
                HourWeather(h.time[i], t, c, h.isDay.getOrNull(i)?.let { it != 0 } ?: true, h.precipitation.getOrNull(i))
            }
        }.orEmpty()
        val daily = dto.daily?.let { d ->
            d.time.indices.mapNotNull { i ->
                val c = d.code.getOrNull(i) ?: return@mapNotNull null
                val max = d.max.getOrNull(i) ?: return@mapNotNull null
                val min = d.min.getOrNull(i) ?: return@mapNotNull null
                DayWeather(d.time[i], c, max, min, d.precipitation.getOrNull(i))
            }
        }.orEmpty()
        return Forecast(
            latitude = dto.latitude,
            longitude = dto.longitude,
            timezone = dto.timezone,
            utcOffsetSeconds = dto.utcOffsetSeconds ?: 0,
            current = CurrentWeather(
                time = now.time,
                temperatureC = temperature,
                feelsLikeC = now.apparent,
                humidity = now.humidity?.roundToInt(),
                windKmh = now.wind,
                windDegrees = now.windDirection?.roundToInt(),
                code = code,
                isDay = now.isDay?.let { it != 0 } ?: true,
            ),
            hourly = hourly.sortedBy { it.time },
            daily = daily.sortedBy { it.date },
        )
    }

    /** The places in a geocoding response: none for a reply without results, or one that isn't a geocoding reply. */
    fun parsePlaces(body: String): List<WeatherPlace> {
        val dto = try {
            json.decodeFromString<GeocodingDto>(body)
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return dto.results.orEmpty().mapNotNull { result ->
            val name = result.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val latitude = result.latitude ?: return@mapNotNull null
            val longitude = result.longitude ?: return@mapNotNull null
            val detail = listOfNotNull(result.admin1, result.country)
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != name }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() }
            WeatherPlace(name, latitude, longitude, detail)
        }
    }

    @Serializable
    private class ForecastDto(
        val latitude: Double = 0.0,
        val longitude: Double = 0.0,
        val timezone: String? = null,
        @SerialName("utc_offset_seconds") val utcOffsetSeconds: Int? = null,
        val current: CurrentDto? = null,
        val hourly: HourlyDto? = null,
        val daily: DailyDto? = null,
        val error: Boolean? = null,
    )

    @Serializable
    private class CurrentDto(
        val time: Long,
        @SerialName("temperature_2m") val temperature: Double? = null,
        @SerialName("apparent_temperature") val apparent: Double? = null,
        @SerialName("relative_humidity_2m") val humidity: Double? = null,
        @SerialName("is_day") val isDay: Int? = null,
        @SerialName("weather_code") val code: Int? = null,
        @SerialName("wind_speed_10m") val wind: Double? = null,
        @SerialName("wind_direction_10m") val windDirection: Double? = null,
    )

    @Serializable
    private class HourlyDto(
        val time: List<Long> = emptyList(),
        @SerialName("temperature_2m") val temperature: List<Double?> = emptyList(),
        @SerialName("weather_code") val code: List<Int?> = emptyList(),
        @SerialName("is_day") val isDay: List<Int?> = emptyList(),
        @SerialName("precipitation_probability") val precipitation: List<Int?> = emptyList(),
    )

    @Serializable
    private class DailyDto(
        val time: List<Long> = emptyList(),
        @SerialName("weather_code") val code: List<Int?> = emptyList(),
        @SerialName("temperature_2m_max") val max: List<Double?> = emptyList(),
        @SerialName("temperature_2m_min") val min: List<Double?> = emptyList(),
        @SerialName("precipitation_probability_max") val precipitation: List<Int?> = emptyList(),
    )

    @Serializable
    private class GeocodingDto(val results: List<PlaceDto>? = null)

    @Serializable
    private class PlaceDto(
        val name: String? = null,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val admin1: String? = null,
        val country: String? = null,
    )
}
