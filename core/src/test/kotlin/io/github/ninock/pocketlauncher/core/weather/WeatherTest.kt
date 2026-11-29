package io.github.ninock.pocketlauncher.core.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherTest {
    @Test fun wmoCodes_mapToTheirConditions() {
        val expected = mapOf(
            0 to WeatherCondition.CLEAR,
            1 to WeatherCondition.MAINLY_CLEAR,
            2 to WeatherCondition.PARTLY_CLOUDY,
            3 to WeatherCondition.OVERCAST,
            45 to WeatherCondition.FOG,
            48 to WeatherCondition.FOG,
            51 to WeatherCondition.DRIZZLE,
            53 to WeatherCondition.DRIZZLE,
            55 to WeatherCondition.DRIZZLE,
            56 to WeatherCondition.FREEZING_DRIZZLE,
            57 to WeatherCondition.FREEZING_DRIZZLE,
            61 to WeatherCondition.LIGHT_RAIN,
            63 to WeatherCondition.RAIN,
            65 to WeatherCondition.HEAVY_RAIN,
            66 to WeatherCondition.FREEZING_RAIN,
            67 to WeatherCondition.FREEZING_RAIN,
            71 to WeatherCondition.LIGHT_SNOW,
            73 to WeatherCondition.SNOW,
            75 to WeatherCondition.HEAVY_SNOW,
            77 to WeatherCondition.SNOW_GRAINS,
            80 to WeatherCondition.RAIN_SHOWERS,
            81 to WeatherCondition.RAIN_SHOWERS,
            82 to WeatherCondition.HEAVY_RAIN_SHOWERS,
            85 to WeatherCondition.SNOW_SHOWERS,
            86 to WeatherCondition.SNOW_SHOWERS,
            95 to WeatherCondition.THUNDERSTORM,
            96 to WeatherCondition.THUNDERSTORM_HAIL,
            99 to WeatherCondition.THUNDERSTORM_HAIL,
        )
        expected.forEach { (code, condition) -> assertEquals("code $code", condition, conditionOf(code)) }
        // Every condition but UNKNOWN has a code, and codes outside the table are UNKNOWN.
        assertEquals(WeatherCondition.entries.toSet() - WeatherCondition.UNKNOWN, expected.values.toSet())
        listOf(-1, 4, 44, 50, 60, 100, 1000).forEach { assertEquals("code $it", WeatherCondition.UNKNOWN, conditionOf(it)) }
    }

    @Test fun icons_followTheCondition_withNightVersionsOfClearAndPartlyCloudySkies() {
        assertEquals(WeatherIcon.SUN, iconOf(conditionOf(0), isDay = true))
        assertEquals(WeatherIcon.CLEAR_NIGHT, iconOf(conditionOf(0), isDay = false))
        assertEquals(WeatherIcon.CLEAR_NIGHT, iconOf(conditionOf(1), isDay = false))
        assertEquals(WeatherIcon.PARTLY_CLOUDY_DAY, iconOf(conditionOf(2), isDay = true))
        assertEquals(WeatherIcon.PARTLY_CLOUDY_NIGHT, iconOf(conditionOf(2), isDay = false))
        assertEquals(WeatherIcon.CLOUD, iconOf(conditionOf(3), isDay = false))
        assertEquals(WeatherIcon.FOG, iconOf(conditionOf(48), isDay = true))
        assertEquals(WeatherIcon.DRIZZLE, iconOf(conditionOf(57), isDay = true))
        assertEquals(WeatherIcon.RAIN, iconOf(conditionOf(82), isDay = false))
        assertEquals(WeatherIcon.RAIN, iconOf(conditionOf(66), isDay = true))
        assertEquals(WeatherIcon.SNOW, iconOf(conditionOf(77), isDay = true))
        assertEquals(WeatherIcon.SNOW, iconOf(conditionOf(86), isDay = true))
        assertEquals(WeatherIcon.THUNDERSTORM, iconOf(conditionOf(99), isDay = false))
        assertEquals(WeatherIcon.CLOUD, iconOf(conditionOf(12345), isDay = true))
        // Every icon is used.
        val used = WeatherCondition.entries.flatMap { listOf(iconOf(it, true), iconOf(it, false)) }.toSet()
        assertEquals(WeatherIcon.entries.toSet(), used)
    }

    @Test fun temperatures_inCelsiusOrFahrenheit_roundToWholeDegrees() {
        assertEquals(18, temperatureIn(17.6, TemperatureUnit.CELSIUS))
        assertEquals(64, temperatureIn(17.6, TemperatureUnit.FAHRENHEIT))
        assertEquals(32, temperatureIn(0.0, TemperatureUnit.FAHRENHEIT))
        assertEquals(-40, temperatureIn(-40.0, TemperatureUnit.FAHRENHEIT))
        assertEquals(-3, temperatureIn(-2.5, TemperatureUnit.CELSIUS))
        assertEquals(3, temperatureIn(2.5, TemperatureUnit.CELSIUS))
        // Never "-0°".
        assertEquals(0, temperatureIn(-0.4, TemperatureUnit.CELSIUS))
    }

    @Test fun theRegionsUnit_isUsedUntilTheUserPicksOne() {
        assertEquals(TemperatureUnit.FAHRENHEIT, TemperatureChoice.BY_REGION.resolve(TemperatureUnit.FAHRENHEIT))
        assertEquals(TemperatureUnit.CELSIUS, TemperatureChoice.BY_REGION.resolve(TemperatureUnit.CELSIUS))
        assertEquals(TemperatureUnit.CELSIUS, TemperatureChoice.CELSIUS.resolve(TemperatureUnit.FAHRENHEIT))
        assertEquals(TemperatureUnit.FAHRENHEIT, TemperatureChoice.FAHRENHEIT.resolve(TemperatureUnit.CELSIUS))
    }

    @Test fun wind_isKmhWithCelsius_mphWithFahrenheit() {
        assertEquals(14, windIn(13.7, TemperatureUnit.CELSIUS))
        assertEquals(9, windIn(13.7, TemperatureUnit.FAHRENHEIT))
        assertEquals(0, windIn(-1.0, TemperatureUnit.CELSIUS))
    }

    @Test fun windDirections_fallOnTheEightCompassPoints() {
        assertEquals(0, compassPoint(0))
        assertEquals(0, compassPoint(22))
        assertEquals(1, compassPoint(23))
        assertEquals(2, compassPoint(90))
        assertEquals(4, compassPoint(180))
        assertEquals(7, compassPoint(315))
        assertEquals(0, compassPoint(350))
        assertEquals(0, compassPoint(360))
        assertEquals(6, compassPoint(-90))
    }
}
