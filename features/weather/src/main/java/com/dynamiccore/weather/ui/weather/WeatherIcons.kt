package com.dynamiccore.weather.ui.weather

import androidx.annotation.DrawableRes
import com.dynamiccore.weather.R

object WeatherIcons {

    @DrawableRes
    fun drawableFor(wmoCode: Int, isDay: Boolean): Int = when (wmoCode) {
        0 -> if (isDay) R.drawable.ic_weather_clear_day else R.drawable.ic_weather_clear_night
        1, 2 -> if (isDay) R.drawable.ic_weather_partly_cloudy_day else R.drawable.ic_weather_partly_cloudy_night
        3 -> R.drawable.ic_weather_cloudy
        45, 48 -> R.drawable.ic_weather_fog
        51, 53, 55, 56, 57 -> R.drawable.ic_weather_drizzle
        61, 63, 80, 81 -> R.drawable.ic_weather_rain
        65, 66, 67, 82 -> R.drawable.ic_weather_heavy_rain
        71, 73, 75, 77, 85, 86 -> R.drawable.ic_weather_snow
        95 -> R.drawable.ic_weather_thunderstorm
        96, 99 -> R.drawable.ic_weather_thunderstorm_rain
        else -> if (isDay) R.drawable.ic_weather_partly_cloudy_day else R.drawable.ic_weather_partly_cloudy_night
    }
}
