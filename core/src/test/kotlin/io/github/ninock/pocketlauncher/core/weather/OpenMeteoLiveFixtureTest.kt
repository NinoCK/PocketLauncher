package io.github.ninock.pocketlauncher.core.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Responses fetched from the live Open-Meteo API on 2026-11-29, with the launcher's exact queries
 * ([OpenMeteo.forecastUrl] for Athens, [OpenMeteo.geocodingUrl] for "Thessaloniki" in Greek). They pin the parser to
 * what the service really sends, not only to hand-made fixtures.
 */
class OpenMeteoLiveFixtureTest {
    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/weather/$name")) { "no fixture $name" }.readText()

    @Test fun theLiveForecast_isRead_withCurrentHoursAndAllDays() {
        val forecast = OpenMeteo.parseForecast(fixture("open-meteo-athens.json"))
        assertNotNull(forecast)
        forecast!!
        assertEquals("Europe/Athens", forecast.timezone)
        assertTrue(forecast.current.temperatureC in -30.0..50.0)
        assertTrue(forecast.current.time > 0)
        assertTrue("hours: ${forecast.hourly.size}", forecast.hourly.size >= 24)
        assertEquals(OpenMeteo.FORECAST_DAYS, forecast.daily.size)
        assertTrue(forecast.daily.all { it.maxC >= it.minC })
        assertEquals(forecast.hourly.sortedBy { it.time }, forecast.hourly)
    }

    @Test fun theLiveGeocodingReply_listsThessaloniki_inGreek() {
        val places = OpenMeteo.parsePlaces(fixture("open-meteo-geocoding-thessaloniki.json"))
        assertTrue(places.isNotEmpty())
        assertTrue(places.first().name, places.first().name.startsWith("Θεσσαλονίκη"))
        assertEquals(40.6, places.first().latitude, 0.2)
        assertEquals(22.9, places.first().longitude, 0.2)
    }
}
