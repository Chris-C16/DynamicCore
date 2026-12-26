package com.dynamiccore.weather.ui.weather

import android.graphics.Color
import androidx.compose.runtime.Immutable
import androidx.core.graphics.ColorUtils
import com.dynamiccore.weather.data.weather.WeatherCodeMapper
import com.dynamiccore.weather.data.weather.WeatherConditionCategory

@Immutable
data class WeatherGlassColors(
    val primaryColor: Int,
    val secondaryColor: Int,
    val primaryTextColor: Int,
    val secondaryTextColor: Int,
    val accentHex: String
)

object WeatherThemePalette {
    fun forWeatherCode(
        weatherCode: Int,
        isNight: Boolean = WeatherCodeMapper.isNightNow()
    ): WeatherGlassColors {
        val (rawPrimary, rawSecondary) = when (WeatherCodeMapper.classify(weatherCode)) {
            WeatherConditionCategory.CLEAR -> if (isNight) {
                0xFF6366F1.toInt() to 0xFF1E3A8A.toInt()
            } else {
                0xFFF59E0B.toInt() to 0xFFEA580C.toInt()
            }
            WeatherConditionCategory.CLOUDY -> if (isNight) {
                0xFF475569.toInt() to 0xFF334155.toInt()
            } else {
                0xFF38BDF8.toInt() to 0xFF64748B.toInt()
            }
            WeatherConditionCategory.RAIN_STORM -> if (WeatherCodeMapper.isThunderstorm(weatherCode)) {
                0xFF8B5CF6.toInt() to 0xFF1E40AF.toInt()
            } else {
                0xFF06B6D4.toInt() to 0xFF1D4ED8.toInt()
            }
            WeatherConditionCategory.SNOW -> 0xFF7DD3FC.toInt() to 0xFF38BDF8.toInt()
        }
        return WeatherGlassColors(
            primaryColor = rawPrimary,
            secondaryColor = rawSecondary,
            primaryTextColor = derivePrimaryTextColor(rawPrimary),
            secondaryTextColor = deriveSecondaryTextColor(rawSecondary),
            accentHex = String.format("#%06X", 0xFFFFFF and rawPrimary)
        )
    }

    private fun derivePrimaryTextColor(baseColor: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(baseColor, hsl)
        hsl[1] = 0.35f
        hsl[2] = 0.94f
        return ColorUtils.HSLToColor(hsl)
    }

    private fun deriveSecondaryTextColor(baseColor: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(baseColor, hsl)
        hsl[1] = 0.70f
        hsl[2] = 0.80f
        return ColorUtils.setAlphaComponent(ColorUtils.HSLToColor(hsl), 0xE6)
    }
}
