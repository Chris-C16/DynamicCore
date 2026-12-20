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
import kotlin.math.round
import kotlin.math.roundToInt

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
        val url = if (isItaliaMeteo) {
            String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,precipitation,is_day&daily=temperature_2m_min,temperature_2m_max&hourly=temperature_2m,weather_code,is_day,precipitation_probability,precipitation&forecast_days=2&timezone=auto&models=%s",
                latitude,
                longitude,
                model
            )
        } else {
            String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,is_day&daily=temperature_2m_min,temperature_2m_max&hourly=temperature_2m,weather_code,is_day,precipitation_probability&forecast_days=2&timezone=auto&minutely_15=precipitation",
                latitude,
                longitude
            )
        }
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
        val defaultIsDay = if (WeatherCodeMapper.isNightNow()) 0 else 1
        val isDay = if (current.has("is_day") && !current.isNull("is_day")) {
            current.optInt("is_day", defaultIsDay) == 1
        } else {
            defaultIsDay == 1
        }

        val daily = root.optJSONObject("daily")
        val minTempC = daily?.optJSONArray("temperature_2m_min")?.let { arr ->
            if (arr.length() > 0 && !arr.isNull(0)) {
                val value = arr.optDouble(0, Double.NaN)
                if (value.isFinite()) value.roundToInt() else null
            } else null
        }
        val maxTempC = daily?.optJSONArray("temperature_2m_max")?.let { arr ->
            if (arr.length() > 0 && !arr.isNull(0)) {
                val value = arr.optDouble(0, Double.NaN)
                if (value.isFinite()) value.roundToInt() else null
            } else null
        }

        val minutelyArray = root.optJSONObject("minutely_15")?.optJSONArray("precipitation")
        val hourlyObj = root.optJSONObject("hourly")
        val hourlyArray = hourlyObj?.optJSONArray("precipitation")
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

        val timesArr = hourlyObj?.optJSONArray("time")
        val tempsArr = hourlyObj?.optJSONArray("temperature_2m")
        val codesArr = hourlyObj?.optJSONArray("weather_code")
        val isDayArr = hourlyObj?.optJSONArray("is_day")

        val currentIso = current.optString("time", "").orEmpty()
        val currentHourPrefix = if (currentIso.length >= 13) currentIso.substring(0, 13) else ""

        val hourlySlots = ArrayList<WeatherHourlySlot>(4)
        if (timesArr != null && tempsArr != null && codesArr != null) {
            var startIdx = -1
            for (i in 0 until timesArr.length()) {
                val t = timesArr.optString(i, "")
                if (t.length >= 16 && (currentHourPrefix.isEmpty() || t.substring(0, 13) > currentHourPrefix)) {
                    startIdx = i
                    break
                }
            }
            if (startIdx < 0) startIdx = 0
            for (offset in 0 until 4) {
                val idx = startIdx + offset
                if (idx >= timesArr.length() || idx >= tempsArr.length() || idx >= codesArr.length()) break
                val iso = timesArr.optString(idx, "")
                val hhmm = if (iso.length >= 16) iso.substring(11, 16) else "${(18 + offset) % 24}:00"
                val hourInt = hhmm.take(2).toIntOrNull() ?: 12
                val tempSlot = round(tempsArr.optDouble(idx, 0.0)).toInt()
                val code = codesArr.optInt(idx, 0)
                val dayFlag = if (isDayArr != null && idx < isDayArr.length()) {
                    isDayArr.optInt(idx, if (hourInt in 7..17) 1 else 0) == 1
                } else {
                    hourInt in 7..17
                }
                hourlySlots += WeatherHourlySlot(hhmm, tempSlot, code, dayFlag)
            }
        }

        val locationShort = locationLabel
            .removePrefix("Meteo · ")
            .removePrefix("Meteo ")
            .trim()
            .ifBlank { locationLabel.trim() }

        val rainSummary = if (isRainImminent) {
            "Pioggia tra ${imminentMinutes ?: 30} min"
        } else {
            "Nessuna pioggia nei 60 min"
        }

        return WeatherState(
            temp = temp,
            weatherCode = weatherCode,
            isRainImminent = isRainImminent,
            lastUpdated = nowMs,
            locationLabel = locationLabel,
            imminentRainInMinutes = imminentMinutes,
            maxMinutelyPrecipMm = maxPrecip,
            locationShort = locationShort,
            tempC = temp.roundToInt(),
            minTempC = minTempC,
            maxTempC = maxTempC,
            wmoCode = weatherCode,
            isDay = isDay,
            conditionLabel = WeatherCodeMapper.label(weatherCode, !isDay),
            rainSummary = rainSummary,
            hourlySlots = hourlySlots
        )
    }
}
