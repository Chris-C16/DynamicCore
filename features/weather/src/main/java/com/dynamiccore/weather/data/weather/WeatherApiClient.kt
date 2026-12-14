package com.dynamiccore.weather.data.weather

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class WeatherApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    suspend fun fetchForecast(
        latitude: Double,
        longitude: Double,
        locationLabel: String,
        model: String = WeatherLocationProvider.MODEL_BEST_MATCH
    ): WeatherState = withContext(Dispatchers.IO) {
        if (model == WeatherLocationProvider.MODEL_ITALIA_METEO) {
            try {
                fetchModelForecast(latitude, longitude, locationLabel, model)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fetchModelForecast(
                    latitude,
                    longitude,
                    locationLabel,
                    WeatherLocationProvider.MODEL_BEST_MATCH
                )
            }
        } else {
            fetchModelForecast(
                latitude,
                longitude,
                locationLabel,
                WeatherLocationProvider.MODEL_BEST_MATCH
            )
        }
    }

    private fun fetchModelForecast(
        latitude: Double,
        longitude: Double,
        locationLabel: String,
        model: String
    ): WeatherState {
        val isItaliaMeteo = model == WeatherLocationProvider.MODEL_ITALIA_METEO
        val forecastVariables = if (isItaliaMeteo) {
            "hourly=precipitation&forecast_days=3&models=$model"
        } else {
            "minutely_15=precipitation&forecast_days=1"
        }
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,precipitation&$forecastVariables",
            latitude,
            longitude
        )
        val request = Request.Builder()
            .url(url)
            .get()
            .build()
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Open-Meteo HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) {
                throw IOException("Empty Open-Meteo response")
            }
            parseForecastJson(body, locationLabel, requireHourlyPrecipitation = isItaliaMeteo)
        }
    }

    internal fun parseForecastJson(
        jsonBody: String,
        locationLabel: String,
        nowMs: Long = System.currentTimeMillis(),
        requireHourlyPrecipitation: Boolean = false
    ): WeatherState {
        val root = JSONObject(jsonBody)
        val current = root.getJSONObject("current")
        if (!current.has("temperature_2m") || current.isNull("temperature_2m") ||
            !current.has("weather_code") || current.isNull("weather_code")
        ) {
            throw IOException("Missing current weather data")
        }
        val temp = current.optDouble("temperature_2m", Double.NaN)
        if (!temp.isFinite()) throw IOException("Invalid current temperature")
        val weatherCode = current.optInt("weather_code", 0)

        val minutelyArray = root.optJSONObject("minutely_15")?.optJSONArray("precipitation")
        val hourlyArray = root.optJSONObject("hourly")?.optJSONArray("precipitation")
        if (requireHourlyPrecipitation && (hourlyArray == null || hourlyArray.length() < 2)) {
            throw IOException("ItaliaMeteo precipitation forecast unavailable")
        }
        var isRainImminent = false
        var imminentMinutes: Int? = null
        var maxPrecip = 0.0

        if (minutelyArray != null && minutelyArray.length() > 1) {
            val currentPrecip = minutelyArray.optDouble(0, 0.0)
            // Analizza i blocchi successivi (15-60 min: indici 1..4) per rilevare transizione da 0.0 a pioggia attiva
            val maxLookahead = minOf(4, minutelyArray.length() - 1)
            for (idx in 1..maxLookahead) {
                val p = minutelyArray.optDouble(idx, 0.0)
                if (p > maxPrecip) maxPrecip = p
                if (currentPrecip <= 0.01 && p > 0.05 && !isRainImminent) {
                    isRainImminent = true
                    imminentMinutes = idx * 15
                }
            }
        } else if (hourlyArray != null && hourlyArray.length() > 1) {
            val currentPrecip = current.optDouble("precipitation", 0.0)
            val maxLookahead = minOf(4, hourlyArray.length() - 1)
            for (idx in 1..maxLookahead) {
                val precipitation = hourlyArray.optDouble(idx, 0.0)
                if (precipitation > maxPrecip) maxPrecip = precipitation
                if (currentPrecip <= 0.01 && precipitation > 0.05 && !isRainImminent) {
                    isRainImminent = true
                    imminentMinutes = idx * 60
                }
            }
        }

        return WeatherState(
            temp = temp,
            weatherCode = weatherCode,
            isRainImminent = isRainImminent,
            lastUpdated = nowMs,
            locationLabel = locationLabel,
            imminentRainInMinutes = imminentMinutes,
            maxMinutelyPrecipMm = maxPrecip
        )
    }
}
