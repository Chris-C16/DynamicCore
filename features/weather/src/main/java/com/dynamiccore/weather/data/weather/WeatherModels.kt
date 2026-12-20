package com.dynamiccore.weather.data.weather

import java.util.Calendar
import kotlin.math.roundToInt

data class WeatherHourlySlot(
    val hourLabel: String, // es. "15:00"
    val tempC: Int,
    val wmoCode: Int,
    val isDay: Boolean
)

data class WeatherState(
    val temp: Double,
    val weatherCode: Int,
    val isRainImminent: Boolean,
    val lastUpdated: Long,
    val locationLabel: String = "Roma",
    val imminentRainInMinutes: Int? = null,
    val maxMinutelyPrecipMm: Double = 0.0,
    val locationShort: String = locationLabel.removePrefix("Meteo · ").removePrefix("Meteo ").trim(),
    val tempC: Int = temp.roundToInt(),
    val minTempC: Int? = null,
    val maxTempC: Int? = null,
    val wmoCode: Int = weatherCode,
    val isDay: Boolean = !WeatherCodeMapper.isNightNow(),
    val conditionLabel: String = WeatherCodeMapper.label(weatherCode, !isDay),
    val rainSummary: String = "",
    val hourlySlots: List<WeatherHourlySlot> = emptyList()
)

enum class WeatherConditionCategory {
    CLEAR,
    CLOUDY,
    RAIN_STORM,
    SNOW
}

object WeatherCodeMapper {
    fun isNightNow(hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        return hourOfDay >= 19 || hourOfDay < 6
    }

    fun classify(weatherCode: Int): WeatherConditionCategory = when (weatherCode) {
        0, 1 -> WeatherConditionCategory.CLEAR
        2, 3, 45, 48 -> WeatherConditionCategory.CLOUDY
        71, 73, 75, 77, 85, 86 -> WeatherConditionCategory.SNOW
        else -> WeatherConditionCategory.RAIN_STORM
    }

    fun isThunderstorm(weatherCode: Int): Boolean = weatherCode >= 95

    fun label(weatherCode: Int, isNight: Boolean = isNightNow()): String = when (weatherCode) {
        0 -> if (isNight) "Notte serena" else "Sereno"
        1 -> if (isNight) "Notte poco nuvolosa" else "Prevalentemente sereno"
        2 -> "Poco nuvoloso"
        3 -> "Nuvoloso"
        45, 48 -> "Nebbia"
        51, 53, 55 -> "Pioviggine"
        56, 57 -> "Pioviggine gelata"
        61, 63, 65 -> "Pioggia"
        66, 67 -> "Pioggia gelata"
        71, 73, 75 -> "Neve"
        77 -> "Nevischio"
        80, 81, 82 -> "Rovesci"
        85, 86 -> "Rovesci nevosi"
        95, 96, 99 -> "Temporale"
        else -> "Variabile"
    }

    fun shortLabel(weatherCode: Int, isNight: Boolean = isNightNow()): String = when (weatherCode) {
        0 -> if (isNight) "Sereno" else "Sereno"
        1 -> if (isNight) "Sereno" else "Soleggiato"
        2 -> "Poco nuv."
        3 -> "Nuvoloso"
        45, 48 -> "Nebbia"
        51, 53, 55, 56, 57 -> "Pioggia"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Pioggia"
        71, 73, 75, 77, 85, 86 -> "Neve"
        95, 96, 99 -> "Temporale"
        else -> "Variabile"
    }

    fun symbol(weatherCode: Int, isNight: Boolean = isNightNow()): String = when (classify(weatherCode)) {
        WeatherConditionCategory.CLEAR -> if (isNight) "🌙" else "☀️"
        WeatherConditionCategory.CLOUDY -> "☁️"
        WeatherConditionCategory.RAIN_STORM -> if (isThunderstorm(weatherCode)) "⚡" else "🌧️"
        WeatherConditionCategory.SNOW -> "❄️"
    }
}
