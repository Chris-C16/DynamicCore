package com.dynamiccore.weather.data.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherModelsTest {

    @Test
    fun isNightNow_classifiesDayAndNightHourBoundaries() {
        assertTrue(WeatherCodeMapper.isNightNow(0))
        assertTrue(WeatherCodeMapper.isNightNow(5))
        assertFalse(WeatherCodeMapper.isNightNow(6))
        assertFalse(WeatherCodeMapper.isNightNow(12))
        assertFalse(WeatherCodeMapper.isNightNow(18))
        assertTrue(WeatherCodeMapper.isNightNow(19))
        assertTrue(WeatherCodeMapper.isNightNow(23))
    }

    @Test
    fun classifyAndThunderstorm_coverAllWmoCodeGroups() {
        assertEquals(WeatherConditionCategory.CLEAR, WeatherCodeMapper.classify(0))
        assertEquals(WeatherConditionCategory.CLEAR, WeatherCodeMapper.classify(1))

        for (code in listOf(2, 3, 45, 48)) {
            assertEquals(WeatherConditionCategory.CLOUDY, WeatherCodeMapper.classify(code))
            assertFalse(WeatherCodeMapper.isThunderstorm(code))
        }

        for (code in listOf(71, 73, 75, 77, 85, 86)) {
            assertEquals(WeatherConditionCategory.SNOW, WeatherCodeMapper.classify(code))
            assertFalse(WeatherCodeMapper.isThunderstorm(code))
        }

        for (code in listOf(51, 61, 80, 95, 96, 99)) {
            assertEquals(WeatherConditionCategory.RAIN_STORM, WeatherCodeMapper.classify(code))
        }

        assertFalse(WeatherCodeMapper.isThunderstorm(94))
        assertTrue(WeatherCodeMapper.isThunderstorm(95))
        assertTrue(WeatherCodeMapper.isThunderstorm(96))
        assertTrue(WeatherCodeMapper.isThunderstorm(99))
    }

    @Test
    fun labelShortLabelAndSymbol_handleDayNightAndUnknownCodes() {
        assertEquals("Sereno", WeatherCodeMapper.label(0, isNight = false))
        assertEquals("Notte serena", WeatherCodeMapper.label(0, isNight = true))
        assertEquals("Prevalentemente sereno", WeatherCodeMapper.label(1, isNight = false))
        assertEquals("Notte poco nuvolosa", WeatherCodeMapper.label(1, isNight = true))
        assertEquals("Nebbia", WeatherCodeMapper.label(45, isNight = false))
        assertEquals("Pioviggine", WeatherCodeMapper.label(53, isNight = false))
        assertEquals("Pioviggine gelata", WeatherCodeMapper.label(57, isNight = false))
        assertEquals("Pioggia", WeatherCodeMapper.label(63, isNight = false))
        assertEquals("Pioggia gelata", WeatherCodeMapper.label(66, isNight = false))
        assertEquals("Neve", WeatherCodeMapper.label(73, isNight = false))
        assertEquals("Nevischio", WeatherCodeMapper.label(77, isNight = false))
        assertEquals("Rovesci", WeatherCodeMapper.label(81, isNight = false))
        assertEquals("Rovesci nevosi", WeatherCodeMapper.label(86, isNight = false))
        assertEquals("Temporale", WeatherCodeMapper.label(95, isNight = false))
        assertEquals("Variabile", WeatherCodeMapper.label(999, isNight = false))

        assertEquals("Soleggiato", WeatherCodeMapper.shortLabel(1, isNight = false))
        assertEquals("Sereno", WeatherCodeMapper.shortLabel(1, isNight = true))
        assertEquals("Poco nuv.", WeatherCodeMapper.shortLabel(2, isNight = false))
        assertEquals("Pioggia", WeatherCodeMapper.shortLabel(82, isNight = false))
        assertEquals("Neve", WeatherCodeMapper.shortLabel(75, isNight = false))
        assertEquals("Temporale", WeatherCodeMapper.shortLabel(99, isNight = false))
        assertEquals("Variabile", WeatherCodeMapper.shortLabel(-1, isNight = false))

        assertEquals("☀️", WeatherCodeMapper.symbol(0, isNight = false))
        assertEquals("🌙", WeatherCodeMapper.symbol(0, isNight = true))
        assertEquals("☁️", WeatherCodeMapper.symbol(3, isNight = false))
        assertEquals("🌧️", WeatherCodeMapper.symbol(61, isNight = false))
        assertEquals("⚡", WeatherCodeMapper.symbol(95, isNight = false))
        assertEquals("❄️", WeatherCodeMapper.symbol(71, isNight = false))
    }

    @Test
    fun weatherState_derivedDefaultsStripPrefixesAndRoundTemperature() {
        val statePrefixed = WeatherState(
            temp = 18.5,
            weatherCode = 0,
            isRainImminent = false,
            lastUpdated = 10_000L,
            locationLabel = "Meteo · Tufello · Roma",
            isDay = true
        )
        assertEquals("Tufello · Roma", statePrefixed.locationShort)
        assertEquals(19, statePrefixed.tempC)
        assertEquals(0, statePrefixed.wmoCode)
        assertEquals("Sereno", statePrefixed.conditionLabel)

        val stateNight = WeatherState(
            temp = -0.6,
            weatherCode = 0,
            isRainImminent = false,
            lastUpdated = 20_000L,
            locationLabel = "Meteo Milano",
            isDay = false
        )
        assertEquals("Milano", stateNight.locationShort)
        assertEquals(-1, stateNight.tempC)
        assertEquals("Notte serena", stateNight.conditionLabel)
    }
}
