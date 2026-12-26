package com.dynamiccore.weather.data.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.resume

data class WeatherCoordinates(
    val latitude: Double,
    val longitude: Double,
    val label: String
)

data class AddressFields(
    val locality: String? = null,
    val subLocality: String? = null,
    val subAdminArea: String? = null,
    val adminArea: String? = null
)

object WeatherLocationProvider {
    // Accept cached device fixes up to 12h old when live lock is slow indoors.
    private const val MAX_LOCATION_AGE_MS = 12 * 60 * 60 * 1000L
    private const val REVERSE_GEOCODE_CACHE_TTL_MS = 24 * 60 * 60 * 1000L
    private const val REVERSE_GEOCODE_TIMEOUT_MS = 2_500

    const val PREFS_NAME = "dynamiccore_weather_prefs"
    const val KEY_USE_GPS = "weather_use_gps_location"
    const val KEY_DETAIL_MODE = "weather_location_detail_mode"
    const val KEY_MODEL = "weather_model"
    const val KEY_RAIN_ALERT_ENABLED = "weather_rain_alert_enabled"
    private const val KEY_LAST_LAT = "weather_last_real_lat"
    private const val KEY_LAST_LON = "weather_last_real_lon"
    private const val KEY_LAST_LABEL = "weather_last_real_label"
    private const val KEY_LAST_FIX_TIME = "weather_last_real_time"
    private const val KEY_REV_CACHE_BUCKET = "weather_rev_cache_bucket"
    private const val KEY_REV_CACHE_CITY = "weather_rev_cache_city"
    private const val KEY_REV_CACHE_NEIGHBORHOOD = "weather_rev_cache_neighborhood"
    private const val KEY_REV_CACHE_TIME = "weather_rev_cache_time"
    const val MODE_AUTO_NEIGHBORHOOD = "auto_neighborhood"
    const val MODE_CITY_ONLY = "city_only"
    const val MODEL_BEST_MATCH = "best_match"
    const val MODEL_ITALIA_METEO = "italia_meteo_arpae_icon_2i"

    private val ROME_FALLBACK = WeatherCoordinates(
        latitude = 41.9028,
        longitude = 12.4964,
        label = "Roma · fallback"
    )
    private val REGEX_DIACRITICS = Regex("\\p{M}+")
    private val REGEX_SPACE_HYPHEN = Regex("[\\s\\-]+")

    fun hasLocationPermission(context: Context): Boolean =
        hasCoarsePermission(context) || hasFinePermission(context)

    private fun hasCoarsePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasFinePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun isGpsEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_USE_GPS, true)
    }

    fun getDetailMode(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_DETAIL_MODE, MODE_AUTO_NEIGHBORHOOD) ?: MODE_AUTO_NEIGHBORHOOD
    }

    fun getModel(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_MODEL, MODEL_BEST_MATCH) ?: MODEL_BEST_MATCH
    }

    fun isRainAlertEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_RAIN_ALERT_ENABLED, true)

    fun getCachedLabel(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_LABEL, null)
            ?.takeIf { it.isNotBlank() }

    @SuppressLint("MissingPermission")
    suspend fun resolveCoordinates(context: Context): WeatherCoordinates {
        val appCtx = context.applicationContext
        if (!isGpsEnabled(appCtx)) {
            return ROME_FALLBACK
        }
        if (!hasLocationPermission(appCtx)) {
            return readSavedCoordinates(appCtx, getDetailMode(appCtx) != MODE_CITY_ONLY) ?: ROME_FALLBACK
        }

        val preferNeighborhood = getDetailMode(appCtx) != MODE_CITY_ONLY
        val deviceLocation = acquireBestDeviceLocation(appCtx)
        if (deviceLocation != null) {
            val cityLabel = resolveCityLabel(
                context = appCtx,
                lat = deviceLocation.latitude,
                lon = deviceLocation.longitude,
                preferNeighborhood = preferNeighborhood
            )
            saveLastRealLocation(appCtx, deviceLocation.latitude, deviceLocation.longitude, cityLabel)
            return WeatherCoordinates(
                latitude = deviceLocation.latitude,
                longitude = deviceLocation.longitude,
                label = cityLabel
            )
        }

        return readSavedCoordinates(appCtx, preferNeighborhood) ?: ROME_FALLBACK
    }

    @SuppressLint("MissingPermission")
    private suspend fun acquireBestDeviceLocation(context: Context): Location? {
        val fused = LocationServices.getFusedLocationProviderClient(context)
        val fineGranted = hasFinePermission(context)

        val liveHighOrBalanced = if (fineGranted) {
            requestCurrentLocation(fused, Priority.PRIORITY_HIGH_ACCURACY, 2_500L)
                ?: requestCurrentLocation(fused, Priority.PRIORITY_BALANCED_POWER_ACCURACY, 2_500L)
        } else {
            requestCurrentLocation(fused, Priority.PRIORITY_BALANCED_POWER_ACCURACY, 3_000L)
        }
        if (isUsableLocation(liveHighOrBalanced)) return liveHighOrBalanced

        val fusedLast = withTimeoutOrNull(1_500L) {
            suspendCancellableCoroutine<Location?> { cont ->
                fused.lastLocation
                    .addOnSuccessListener { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }
        }
        val lmBest = getBestLocationManagerFix(context, fineGranted)
        return listOfNotNull(fusedLast, lmBest)
            .filter(::isUsableLocation)
            .maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestCurrentLocation(
        fused: com.google.android.gms.location.FusedLocationProviderClient,
        priority: Int,
        timeoutMs: Long
    ): Location? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine<Location?> { cont ->
            val cts = CancellationTokenSource()
            cont.invokeOnCancellation { cts.cancel() }
            val req = CurrentLocationRequest.Builder()
                .setPriority(priority)
                .setMaxUpdateAgeMillis(5 * 60 * 1000L)
                .build()
            runCatching {
                fused.getCurrentLocation(req, cts.token)
                    .addOnSuccessListener { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBestLocationManagerFix(context: Context, fineGranted: Boolean): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = buildList {
            if (fineGranted) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (fineGranted) add(LocationManager.PASSIVE_PROVIDER)
        }
        return providers.mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.filter(::isUsableLocation).maxByOrNull { it.time }
    }

    private fun isUsableLocation(location: Location?): Boolean {
        if (location == null) return false
        if (location.latitude == 0.0 && location.longitude == 0.0) return false
        val ageMs = System.currentTimeMillis() - location.time
        return location.time > 0L && ageMs in 0L..MAX_LOCATION_AGE_MS
    }

    private fun saveLastRealLocation(context: Context, lat: Double, lon: Double, label: String) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_LAT, lat.toString())
            .putString(KEY_LAST_LON, lon.toString())
            .putString(KEY_LAST_LABEL, label)
            .putLong(KEY_LAST_FIX_TIME, System.currentTimeMillis())
            .apply()
    }

    private suspend fun readSavedCoordinates(
        context: Context,
        preferNeighborhood: Boolean
    ): WeatherCoordinates? {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lat = prefs.getString(KEY_LAST_LAT, null)?.toDoubleOrNull() ?: return null
        val lon = prefs.getString(KEY_LAST_LON, null)?.toDoubleOrNull() ?: return null
        if (lat == 0.0 && lon == 0.0) return null
        val freshLabel = resolveCityLabel(appCtx, lat, lon, preferNeighborhood)
        prefs.edit().putString(KEY_LAST_LABEL, freshLabel).apply()
        return WeatherCoordinates(latitude = lat, longitude = lon, label = freshLabel)
    }

    private suspend fun resolveCityLabel(
        context: Context,
        lat: Double,
        lon: Double,
        preferNeighborhood: Boolean
    ): String = withContext(Dispatchers.IO) {
        val geocoderFields = fetchAddresses(context, lat, lon).map { addr ->
            AddressFields(
                locality = addr.locality,
                subLocality = addr.subLocality,
                subAdminArea = addr.subAdminArea,
                adminArea = addr.adminArea
            )
        }
        val needsNominatim = geocoderFields.isEmpty() ||
            pickBestLocationLabel(geocoderFields, preferNeighborhood, fallbackLabel = "").isEmpty() ||
            (preferNeighborhood && !hasDistinctNeighborhood(geocoderFields))

        val nominatimFields = if (needsNominatim) {
            fetchNominatimFieldsCached(context, lat, lon)
        } else {
            emptyList()
        }

        val combined = nominatimFields + geocoderFields
        pickBestLocationLabel(
            addresses = combined,
            preferNeighborhood = preferNeighborhood,
            fallbackLabel = String.format(Locale.US, "Posizione (%.4f, %.4f)", lat, lon)
        )
    }

    private fun hasDistinctNeighborhood(fields: List<AddressFields>): Boolean =
        fields.any { a ->
            val sub = a.subLocality?.trim()?.takeIf(::isUsefulNeighborhoodName) ?: return@any false
            val loc = a.locality?.trim()
            loc == null || !isSamePlace(sub, loc)
        }

    private suspend fun fetchAddresses(
        context: Context,
        lat: Double,
        lon: Double
    ): List<Address> {
        if (!Geocoder.isPresent()) return emptyList()
        val geocoder = Geocoder(context, Locale.ITALIAN)
        return withTimeoutOrNull(2_500L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    geocoder.getFromLocation(lat, lon, 3) { list ->
                        if (cont.isActive) cont.resume(list)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(emptyList())
                }
            }
        } ?: emptyList()
    }

    private fun fetchNominatimFieldsCached(
        context: Context,
        lat: Double,
        lon: Double
    ): List<AddressFields> {
        val bucket = String.format(Locale.US, "%.3f,%.3f", lat, lon)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cachedBucket = prefs.getString(KEY_REV_CACHE_BUCKET, null)
        val cachedTime = prefs.getLong(KEY_REV_CACHE_TIME, 0L)
        if (cachedBucket == bucket && System.currentTimeMillis() - cachedTime in 0L..REVERSE_GEOCODE_CACHE_TTL_MS) {
            val cachedCity = prefs.getString(KEY_REV_CACHE_CITY, null)?.takeIf(String::isNotBlank)
            val cachedNeighborhood = prefs.getString(KEY_REV_CACHE_NEIGHBORHOOD, null)?.takeIf(String::isNotBlank)
            if (cachedCity != null || cachedNeighborhood != null) {
                return listOf(AddressFields(locality = cachedCity, subLocality = cachedNeighborhood))
            }
        }

        val urlStr = String.format(
            Locale.US,
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.5f&lon=%.5f&zoom=16&addressdetails=1&accept-language=it",
            lat,
            lon
        )
        val parsed = runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = REVERSE_GEOCODE_TIMEOUT_MS
                readTimeout = REVERSE_GEOCODE_TIMEOUT_MS
                setRequestProperty("User-Agent", "DynamicCore/1.0 (Android Weather)")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return emptyList()
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseNominatimAddressJson(body)
            } finally {
                conn.disconnect()
            }
        }.getOrNull().orEmpty()

        val first = parsed.firstOrNull()
        if (first != null && (!first.locality.isNullOrBlank() || !first.subLocality.isNullOrBlank())) {
            prefs.edit()
                .putString(KEY_REV_CACHE_BUCKET, bucket)
                .putString(KEY_REV_CACHE_CITY, first.locality.orEmpty())
                .putString(KEY_REV_CACHE_NEIGHBORHOOD, first.subLocality.orEmpty())
                .putLong(KEY_REV_CACHE_TIME, System.currentTimeMillis())
                .apply()
        }
        return parsed
    }

    internal fun parseNominatimAddressJson(jsonBody: String): List<AddressFields> {
        if (jsonBody.isBlank()) return emptyList()
        val root = JSONObject(jsonBody)
        val addr = root.optJSONObject("address") ?: return emptyList()

        fun optClean(vararg keys: String): String? =
            keys.firstNotNullOfOrNull { key ->
                addr.optString(key, "").trim().takeIf { it.isNotEmpty() }
            }

        val city = optClean("city", "town", "village", "municipality")
        val specificNeighborhood = optClean(
            "neighbourhood",
            "quarter",
            "hamlet",
            "isolated_dwelling",
            "residential"
        )?.takeIf(::isUsefulLocationName)
        val fallbackDistrict = optClean("city_district", "suburb")
            ?.takeIf { isUsefulLocationName(it) && !isAdministrativeDistrict(it) }
            ?: optClean("suburb", "city_district")?.takeIf(::isUsefulLocationName)
        val county = optClean("county", "state_district")
        val state = optClean("state")

        val fields = mutableListOf<AddressFields>()
        val chosenSub = specificNeighborhood ?: fallbackDistrict
        if (city != null || chosenSub != null || county != null || state != null) {
            fields += AddressFields(
                locality = city,
                subLocality = chosenSub,
                subAdminArea = county,
                adminArea = state
            )
        }
        if (fallbackDistrict != null && fallbackDistrict != chosenSub) {
            fields += AddressFields(
                locality = city,
                subLocality = fallbackDistrict,
                subAdminArea = county,
                adminArea = state
            )
        }
        return fields
    }

    internal fun pickBestLocationLabel(
        addresses: List<AddressFields>,
        preferNeighborhood: Boolean,
        fallbackLabel: String = "Posizione attuale"
    ): String {
        if (addresses.isEmpty()) return fallbackLabel

        val cleaned = addresses.map { a ->
            AddressFields(
                locality = a.locality?.trim()?.takeIf { it.isNotEmpty() },
                subLocality = a.subLocality?.trim()?.takeIf { it.isNotEmpty() },
                subAdminArea = a.subAdminArea?.trim()?.takeIf { it.isNotEmpty() },
                adminArea = a.adminArea?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

        if (preferNeighborhood) {
            val specificMatch = findBestNeighborhoodMatch(cleaned, allowAdminDistrict = false)
                ?: findBestNeighborhoodMatch(cleaned, allowAdminDistrict = true)
            if (specificMatch != null) {
                val (address, neighborhood) = specificMatch
                val city = address.locality
                    ?.takeIf { !isSamePlace(it, neighborhood) && isUsefulLocationName(it) }
                    ?: cleaned.firstNotNullOfOrNull { locCandidate ->
                        locCandidate.locality?.takeIf { !isSamePlace(it, neighborhood) && isUsefulLocationName(it) }
                    }
                return if (city == null) neighborhood else "$neighborhood · $city"
            }
        }

        val locality = cleaned.firstNotNullOfOrNull { it.locality?.takeIf(::isUsefulLocationName) }
        if (locality != null) return locality

        return cleaned.firstNotNullOfOrNull { it.subLocality?.takeIf(::isUsefulLocationName) }
            ?: cleaned.firstNotNullOfOrNull { it.subAdminArea?.takeIf(::isUsefulLocationName) }
            ?: cleaned.firstNotNullOfOrNull { it.adminArea?.takeIf(::isUsefulLocationName) }
            ?: fallbackLabel
    }

    private fun findBestNeighborhoodMatch(
        cleaned: List<AddressFields>,
        allowAdminDistrict: Boolean
    ): Pair<AddressFields, String>? = cleaned.firstNotNullOfOrNull { a ->
        val sub = a.subLocality ?: return@firstNotNullOfOrNull null
        val loc = a.locality
        val isDistinct = loc == null || !isSamePlace(sub, loc)
        val valid = isDistinct && isUsefulLocationName(sub) &&
            (allowAdminDistrict || !isAdministrativeDistrict(sub))
        sub.takeIf { valid }?.let { a to it }
    }

    private fun isUsefulNeighborhoodName(name: String): Boolean =
        isUsefulLocationName(name) && !isAdministrativeDistrict(name)

    private fun isAdministrativeDistrict(name: String): Boolean =
        name.startsWith("Municipio ", ignoreCase = true) ||
            name.startsWith("Circoscrizione ", ignoreCase = true)

    private fun isSamePlace(a: String, b: String): Boolean =
        normalizePlaceKey(a) == normalizePlaceKey(b)

    private fun normalizePlaceKey(value: String): String {
        val normalized = Normalizer.normalize(value.trim().lowercase(Locale.ITALIAN), Normalizer.Form.NFD)
        return normalized.replace(REGEX_DIACRITICS, "").replace(REGEX_SPACE_HYPHEN, "")
    }

    private fun isUsefulLocationName(name: String): Boolean =
        name.length <= 40 &&
            !name.all(Char::isDigit) &&
            !name.equals("Italia", ignoreCase = true) &&
            !name.startsWith("Città Metropolitana", ignoreCase = true) &&
            !name.startsWith("Provincia di ", ignoreCase = true)
}
