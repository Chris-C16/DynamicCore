package com.dynamiccore.weather.data.weather

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherApiClientTest {
    private val client = WeatherApiClient()

    @Test
    fun `detects imminent rain when minutely_15 transitions from zero to active precipitation`() {
        val json = """
            {
              "current": { "temperature_2m": 18.4, "weather_code": 2 },
              "minutely_15": { "precipitation": [0.0, 0.0, 0.4, 1.2, 0.6] }
            }
        """.trimIndent()
        val state = client.parseForecastJson(json, "Roma", nowMs = 1234L)
        assertEquals(18.4, state.temp, 0.01)
        assertEquals(2, state.weatherCode)
        assertTrue(state.isRainImminent)
        assertEquals(30, state.imminentRainInMinutes)
        assertEquals("Roma", state.locationLabel)
        assertEquals(1234L, state.lastUpdated)
    }

    @Test
    fun `keeps isRainImminent false when all minutely_15 slots are dry`() {
        val json = """
            {
              "current": { "temperature_2m": 22.0, "weather_code": 0 },
              "minutely_15": { "precipitation": [0.0, 0.0, 0.0, 0.0, 0.0] }
            }
        """.trimIndent()
        val state = client.parseForecastJson(json, "Milano")
        assertEquals(22.0, state.temp, 0.01)
        assertEquals(0, state.weatherCode)
        assertFalse(state.isRainImminent)
    }

    @Test
    fun `uses hourly rain data for ItaliaMeteo and rejects missing data for fallback`() {
        val json = """
            {
              "current": { "temperature_2m": 18.4, "weather_code": 2, "precipitation": 0.0 },
              "hourly": { "precipitation": [0.0, 0.0, 0.4, 1.2] }
            }
        """.trimIndent()

        val state = client.parseForecastJson(
            json,
            "Roma",
            nowMs = 1234L,
            requireHourlyPrecipitation = true
        )

        assertTrue(state.isRainImminent)
        assertEquals(120, state.imminentRainInMinutes)
        assertEquals(1.2, state.maxMinutelyPrecipMm, 0.01)
    }

    @Test(expected = java.io.IOException::class)
    fun `rejects ItaliaMeteo responses without hourly precipitation`() {
        val json = """
            { "current": { "temperature_2m": 18.4, "weather_code": 2 } }
        """.trimIndent()

        client.parseForecastJson(json, "Roma", requireHourlyPrecipitation = true)
    }

    @Test
    fun `falls back to best match when ItaliaMeteo has no usable precipitation data`() = runBlocking {
        val requests = mutableListOf<okhttp3.HttpUrl>()
        val httpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                requests += request.url
                val body = if (requests.size == 1) {
                    """{"current":{"temperature_2m":18.4,"weather_code":2}}"""
                } else {
                    """{"current":{"temperature_2m":20.0,"weather_code":1},"minutely_15":{"precipitation":[0,0,0]}}"""
                }
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val fallbackClient = WeatherApiClient(httpClient)

        val state = fallbackClient.fetchForecast(
            latitude = 41.9,
            longitude = 12.5,
            locationLabel = "Roma",
            model = WeatherLocationProvider.MODEL_ITALIA_METEO
        )

        assertEquals(2, requests.size)
        assertEquals(WeatherLocationProvider.MODEL_ITALIA_METEO, requests[0].queryParameter("models"))
        assertEquals(null, requests[1].queryParameter("models"))
        assertEquals(20.0, state.temp, 0.01)
    }
}
