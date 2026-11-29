package io.github.ninock.pocketlauncher.core.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.util.Locale

class OpenMeteoTest {
    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/weather/$name")) { "no fixture $name" }.readText()

    @Test fun aForecastResponse_isRead_currentHoursAndDays() {
        val parsed = OpenMeteo.parseForecast(fixture("forecast_athens.json"))
        assertNotNull(parsed)
        val forecast = parsed!!
        assertEquals(37.98, forecast.latitude, 1e-9)
        assertEquals(23.72, forecast.longitude, 1e-9)
        assertEquals("Europe/Athens", forecast.timezone)
        assertEquals(7200, forecast.utcOffsetSeconds)
        with(forecast.current) {
            assertEquals(1795954500L, time)
            assertEquals(17.6, temperatureC, 1e-9)
            assertEquals(16.2, feelsLikeC!!, 1e-9)
            assertEquals(58, humidity)
            assertEquals(13.7, windKmh!!, 1e-9)
            assertEquals(315, windDegrees)
            assertEquals(2, code)
            assertTrue(isDay)
        }
        // 30 hours, one of them without a temperature: left out.
        assertEquals(29, forecast.hourly.size)
        assertTrue(forecast.hourly.none { it.time == 1795910400L })
        val three = forecast.hourly.first { it.time == 1795957200L }
        assertEquals(HourWeather(1795957200L, 18.1, 3, isDay = true, precipitationChance = 20), three)
        assertFalse(forecast.hourly.first { it.time == 1795903200L }.isDay)
        assertEquals(6, forecast.daily.size)
        assertEquals(DayWeather(1795989600L, 61, 15.2, 10.3, 80), forecast.daily[1])
        assertEquals(forecast.hourly.sortedBy { it.time }, forecast.hourly)
    }

    @Test fun anErrorReply_orSomethingElse_isNoForecast() {
        assertNull(OpenMeteo.parseForecast(fixture("forecast_error.json")))
        assertNull(OpenMeteo.parseForecast("<html>Bad gateway</html>"))
        assertNull(OpenMeteo.parseForecast(""))
        assertNull(OpenMeteo.parseForecast("""{"latitude":1.0,"longitude":2.0}"""))
        // Current conditions without a temperature can't be shown.
        assertNull(OpenMeteo.parseForecast("""{"current":{"time":1,"weather_code":3}}"""))
    }

    @Test fun aGeocodingReply_listsPlaces_withTheirRegionAndCountry() {
        val places = OpenMeteo.parsePlaces(fixture("geocoding_athens.json"))
        // The nameless result is left out.
        assertEquals(4, places.size)
        assertEquals(WeatherPlace("Athens", 37.98376, 23.72784, "Attica, Greece"), places[0])
        assertEquals("Georgia, United States", places[1].detail)
        // A region named like the place, or like its country, isn't repeated.
        assertEquals(WeatherPlace("Monaco", 43.73333, 7.41667, null), places[3])
        assertTrue(OpenMeteo.parsePlaces(fixture("geocoding_none.json")).isEmpty())
        assertTrue(OpenMeteo.parsePlaces("not json").isEmpty())
    }

    @Test fun theForecastAddress_isOpenMeteosOverHttps_withRoundedCoordinates_inAnyLocale() {
        val saved = Locale.getDefault()
        try {
            // A locale with decimal commas must not change the address.
            Locale.setDefault(Locale.forLanguageTag("el-GR"))
            val url = URI(OpenMeteo.forecastUrl(37.983764, -23.727841))
            assertEquals("https", url.scheme)
            assertEquals(OpenMeteo.FORECAST_HOST, url.host)
            assertEquals("/v1/forecast", url.path)
            val query = url.query.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
            assertEquals("37.98", query["latitude"])
            assertEquals("-23.73", query["longitude"])
            assertEquals("auto", query["timezone"])
            assertEquals("unixtime", query["timeformat"])
            assertEquals("6", query["forecast_days"])
            assertTrue(query.getValue("current").split(',').containsAll(listOf("temperature_2m", "apparent_temperature", "relative_humidity_2m", "weather_code", "wind_speed_10m")))
            assertTrue(query.getValue("hourly").split(',').containsAll(listOf("temperature_2m", "weather_code", "is_day")))
            assertTrue(query.getValue("daily").split(',').containsAll(listOf("weather_code", "temperature_2m_max", "temperature_2m_min")))
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test fun theCitySearchAddress_encodesTheName_andSpeaksTheAppsLanguage() {
        val url = URI(OpenMeteo.geocodingUrl("  Νέα   Σμύρνη ", "el")!!)
        assertEquals("https", url.scheme)
        assertEquals(OpenMeteo.GEOCODING_HOST, url.host)
        assertEquals("/v1/search", url.path)
        val raw = url.rawQuery.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals("Νέα Σμύρνη", java.net.URLDecoder.decode(raw["name"], "UTF-8"))
        assertFalse("spaces are %20, never +", "+" in raw.getValue("name"))
        assertEquals("5", raw["count"])
        assertEquals("el", raw["language"])
        assertEquals("fr", OpenMeteo.geocodingLanguage("FR"))
        assertEquals("en", OpenMeteo.geocodingLanguage("de"))
        assertNull("one letter is too short to search", OpenMeteo.geocodingUrl(" a ", "en"))
        assertEquals(OpenMeteo.MAX_QUERY, OpenMeteo.cleanQuery("x".repeat(500))!!.length)
    }

    @Test fun everyAddress_isOnOneOfOpenMeteosTwoHosts() {
        val hosts = listOf(OpenMeteo.forecastUrl(0.0, 0.0), OpenMeteo.geocodingUrl("Paris", "fr")!!).map { URI(it).host }.toSet()
        assertEquals(OpenMeteo.HOSTS, hosts)
    }
}
