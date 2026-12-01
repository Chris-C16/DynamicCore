package com.dynamiccore.location

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit

class Life360ApiDataSource(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = DEFAULT_BASE_URL
) : LocationDataSource {

    override suspend fun fetchCircles(bearerToken: String): List<Life360Circle> =
        withContext(Dispatchers.IO) {
            val root = getJson("$baseUrl/v3/circles", bearerToken)
            root.requiredArray("circles").map { item ->
                val obj = item as? JSONObject
                    ?: throw Life360ApiException(200, "Elemento cerchia Life360 non valido")
                val id = obj.string("id")
                    ?: throw Life360ApiException(200, "Cerchia Life360 priva di id")
                Life360Circle(id = id, name = obj.string("name") ?: id)
            }
        }

    override suspend fun fetchMembers(
        bearerToken: String,
        circleId: String
    ): List<CircleMember> = withContext(Dispatchers.IO) {
        val encodedId = URLEncoder.encode(circleId, StandardCharsets.UTF_8.name())
        val root = getJson("$baseUrl/v3/circles/$encodedId/members", bearerToken)
        root.requiredArray("members").map { item ->
            val obj = item as? JSONObject
                ?: throw Life360ApiException(200, "Elemento membro Life360 non valido")
            val id = obj.string("id")
                ?: throw Life360ApiException(200, "Membro Life360 privo di id")
            val location = obj.optJSONObject("location") ?: obj
            val first = obj.string("firstName").orEmpty()
            val last = obj.string("lastName").orEmpty()
            val displayName = obj.string("name") ?: listOf(first, last)
                .filter(String::isNotBlank)
                .joinToString(" ")
                .ifBlank { id }
            val battery = location.int("battery") ?: obj.int("battery")
            CircleMember(
                id = id,
                name = displayName,
                avatarUrl = obj.string("avatar") ?: obj.string("avatarUrl"),
                latitude = location.double("latitude"),
                longitude = location.double("longitude"),
                batteryPercent = battery?.coerceIn(0, 100),
                charging = location.boolean("charging")
                    ?: location.boolean("isCharging")
                    ?: obj.boolean("charging"),
                moving = movementStatus(location) ?: movementStatus(obj),
                lastUpdatedMs = location.epochMillis("timestamp")
                    ?: location.epochMillis("updatedAt")
                    ?: location.epochMillis("since")
                    ?: obj.epochMillis("lastUpdated")
            )
        }
    }

    private fun getJson(url: String, token: String): JSONObject {
        require(token.isNotBlank()) { "Life360 Bearer Token non configurato" }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${token.trim()}")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Life360ApiException(
                    statusCode = response.code,
                    message = "Life360 ha rifiutato la richiesta (HTTP ${response.code})"
                )
            }
            val body = response.body?.string()
                ?: throw Life360ApiException(response.code, "Risposta Life360 vuota")
            return try {
                JSONObject(body)
            } catch (exception: org.json.JSONException) {
                throw Life360ApiException(response.code, "Risposta Life360 non valida", exception)
            }
        }
    }

    private fun JSONObject.requiredArray(key: String): List<Any?> {
        val raw = opt(key)
        return when (raw) {
            is JSONArray -> (0 until raw.length()).map { index -> raw.opt(index) }
            is JSONObject -> raw.keys().asSequence().map { key -> raw.opt(key) }.toList()
            else -> throw Life360ApiException(200, "Risposta Life360 priva del campo '$key'")
        }
    }

    private fun movementStatus(obj: JSONObject): Boolean? {
        listOf("moving", "isMoving", "isDriving", "driving").forEach { key ->
            obj.boolean(key)?.let { return it }
        }
        val state = obj.string("movement")?.lowercase()
        when (state) {
            "moving", "driving", "walking", "in_vehicle", "in vehicle" -> return true
            "stationary", "still", "stopped", "not_moving", "not moving" -> return false
        }
        obj.double("speed")?.let { return it > 0.5 }
        return null
    }

    private fun JSONObject.string(key: String): String? =
        opt(key)?.toString()?.takeIf { it.isNotBlank() && it != "null" }

    private fun JSONObject.double(key: String): Double? =
        string(key)?.toDoubleOrNull()?.takeIf(Double::isFinite)

    private fun JSONObject.int(key: String): Int? =
        double(key)?.toInt()

    private fun JSONObject.boolean(key: String): Boolean? {
        val value = opt(key)
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> when (value.lowercase()) {
                "true", "1", "yes" -> true
                "false", "0", "no" -> false
                else -> null
            }
            else -> null
        }
    }

    private fun JSONObject.epochMillis(key: String): Long? {
        val value = string(key) ?: return null
        value.toLongOrNull()?.let { return if (it < 10_000_000_000L) it * 1000 else it }
        return try {
            Instant.parse(value).toEpochMilli()
        } catch (_: DateTimeParseException) {
            try {
                OffsetDateTime.parse(value).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.life360.com"
    }
}

class Life360ApiException(
    val statusCode: Int,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)
