package com.dynamiccore.location

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.locationDataStore by preferencesDataStore(name = "dynamiccore_location")

class LocationSettingsStore(context: Context) {
    private val context: Context = context.applicationContext
    private val encryptedTokenKey = stringPreferencesKey("encrypted_life360_token")
    private val selectedCircleKey = stringPreferencesKey("selected_circle_id")
    private val selectedMembersKey = stringPreferencesKey("selected_member_ids")
    private val placesKey = stringPreferencesKey("tracked_places")
    private val insideStatesKey = stringPreferencesKey("geofence_inside_states")
    private val memberSnapshotKey = stringPreferencesKey("member_snapshot")
    private val intervalMinutesKey = intPreferencesKey("poll_interval_minutes")
    private val snapshotTimeKey = stringPreferencesKey("snapshot_updated_at")

    suspend fun saveToken(token: String) {
        require(token.isNotBlank()) { "Il Bearer Token non può essere vuoto" }
        val encrypted = TokenCipher.encrypt(token.trim())
        context.locationDataStore.edit { it[encryptedTokenKey] = encrypted }
    }

    suspend fun readToken(): String? {
        val encrypted = context.locationDataStore.data.first()[encryptedTokenKey] ?: return null
        return runCatching { TokenCipher.decrypt(encrypted) }
            .onFailure { err ->
                android.util.Log.w("LocationSettingsStore", "Decifratura token Life360 fallita (chiave KeyStore invalidata?)", err)
            }
            .getOrNull()
    }

    suspend fun selectedCircleId(): String? =
        context.locationDataStore.data.first()[selectedCircleKey]

    suspend fun selectCircle(id: String) {
        require(id.isNotBlank()) { "Circle id non valido" }
        context.locationDataStore.edit { preferences ->
            if (preferences[selectedCircleKey] != id) {
                preferences.remove(selectedMembersKey)
                preferences[insideStatesKey] = "{}"
                preferences.remove(memberSnapshotKey)
                preferences.remove(snapshotTimeKey)
            }
            preferences[selectedCircleKey] = id
        }
    }

    suspend fun selectedMemberIds(): Set<String> =
        context.locationDataStore.data.first()[selectedMembersKey]
            ?.let(::decodeStringSet)
            .orEmpty()

    suspend fun selectMembers(ids: Set<String>) {
        context.locationDataStore.edit { it[selectedMembersKey] = JSONArray(ids).toString() }
    }

    suspend fun places(): List<TrackedPlace> =
        context.locationDataStore.data.first()[placesKey]?.let(::decodePlaces).orEmpty()

    suspend fun savePlaces(places: List<TrackedPlace>) {
        require(places.map { it.id }.distinct().size == places.size) {
            "Ogni luogo deve avere un id distinto"
        }
        context.locationDataStore.edit { it[placesKey] = encodePlaces(places) }
    }

    suspend fun insideStates(): Map<String, Boolean> =
        context.locationDataStore.data.first()[insideStatesKey]?.let(::decodeBooleanMap).orEmpty()

    suspend fun saveInsideStates(states: Map<String, Boolean>) {
        context.locationDataStore.edit {
            it[insideStatesKey] = JSONObject(states.mapValues { (_, value) -> value }).toString()
        }
    }

    suspend fun pollIntervalMinutes(): Int =
        context.locationDataStore.data.first()[intervalMinutesKey] ?: DEFAULT_POLL_INTERVAL_MINUTES

    suspend fun savePollIntervalMinutes(minutes: Int) {
        require(minutes in MIN_POLL_INTERVAL_MINUTES..MAX_POLL_INTERVAL_MINUTES) {
            "L’intervallo deve essere tra $MIN_POLL_INTERVAL_MINUTES e $MAX_POLL_INTERVAL_MINUTES minuti"
        }
        context.locationDataStore.edit { it[intervalMinutesKey] = minutes }
    }

    suspend fun saveSnapshot(snapshot: LocationSnapshot) {
        val members = JSONArray()
        snapshot.members.forEach { member ->
            members.put(
                JSONObject().apply {
                    put("id", member.id)
                    put("name", member.name)
                    put("avatarUrl", member.avatarUrl)
                    put("latitude", member.latitude)
                    put("longitude", member.longitude)
                    put("batteryPercent", member.batteryPercent)
                    put("charging", member.charging)
                    put("moving", member.moving)
                    put("lastUpdatedMs", member.lastUpdatedMs)
                }
            )
        }
        context.locationDataStore.edit {
            it[memberSnapshotKey] = members.toString()
            it[snapshotTimeKey] = snapshot.updatedAtMs.toString()
        }
    }

    suspend fun lastSnapshot(): LocationSnapshot? {
        val preferences = context.locationDataStore.data.first()
        val json = preferences[memberSnapshotKey] ?: return null
        val members = JSONArray(json).let { array ->
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                CircleMember(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    avatarUrl = obj.optString("avatarUrl").takeIf(String::isNotBlank),
                    latitude = obj.optDouble("latitude").takeUnless { it.isNaN() },
                    longitude = obj.optDouble("longitude").takeUnless { it.isNaN() },
                    batteryPercent = obj.optInt("batteryPercent").takeUnless { obj.isNull("batteryPercent") },
                    charging = obj.optBoolean("charging").takeUnless { obj.isNull("charging") },
                    moving = obj.optBoolean("moving").takeUnless { obj.isNull("moving") },
                    lastUpdatedMs = obj.optLong("lastUpdatedMs").takeUnless { obj.isNull("lastUpdatedMs") }
                )
            }
        }
        val timestamp = preferences[snapshotTimeKey]?.toLongOrNull() ?: return null
        return LocationSnapshot(members, emptyList(), timestamp)
    }

    suspend fun exportBackupJson(): JSONObject {
        val prefs = context.locationDataStore.data.first()
        val placesJson = JSONArray(prefs[placesKey] ?: "[]")
        val membersJson = JSONArray(prefs[selectedMembersKey] ?: "[]")
        return JSONObject().apply {
            put("pollIntervalMinutes", prefs[intervalMinutesKey] ?: DEFAULT_POLL_INTERVAL_MINUTES)
            put("selectedCircleId", prefs[selectedCircleKey] ?: JSONObject.NULL)
            put("selectedMemberIds", membersJson)
            put("places", placesJson)
        }
    }

    suspend fun importBackupJson(obj: JSONObject) {
        val interval = obj.optInt("pollIntervalMinutes", DEFAULT_POLL_INTERVAL_MINUTES)
            .coerceIn(MIN_POLL_INTERVAL_MINUTES, MAX_POLL_INTERVAL_MINUTES)
        val circleId = obj.optString("selectedCircleId", "").takeIf { it.isNotBlank() && it != "null" }
        val membersArr = obj.optJSONArray("selectedMemberIds") ?: JSONArray()
        val placesArr = obj.optJSONArray("places") ?: JSONArray()
        val decodedPlaces = decodePlaces(placesArr.toString())
            .filter { it.id.isNotBlank() && it.name.isNotBlank() && it.radiusMeters > 0.0 }
            .distinctBy { it.id }

        context.locationDataStore.edit { prefs ->
            prefs[intervalMinutesKey] = interval
            if (circleId != null) {
                prefs[selectedCircleKey] = circleId
            }
            prefs[selectedMembersKey] = membersArr.toString()
            prefs[placesKey] = encodePlaces(decodedPlaces)
        }
    }

    private fun decodeStringSet(raw: String): Set<String> {
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
    }

    private fun encodePlaces(places: List<TrackedPlace>): String =
        JSONArray().apply {
            places.forEach { place ->
                put(
                    JSONObject().apply {
                        put("id", place.id)
                        put("name", place.name)
                        put("latitude", place.latitude)
                        put("longitude", place.longitude)
                        put("radiusMeters", place.radiusMeters)
                    }
                )
            }
        }.toString()

    private fun decodePlaces(raw: String): List<TrackedPlace> {
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            TrackedPlace(
                id = obj.optString("id"),
                name = obj.optString("name"),
                latitude = obj.optDouble("latitude"),
                longitude = obj.optDouble("longitude"),
                radiusMeters = obj.optDouble("radiusMeters")
            )
        }
    }

    private fun decodeBooleanMap(raw: String): Map<String, Boolean> {
        val obj = JSONObject(raw)
        return obj.keys().asSequence().associateWith { key -> obj.optBoolean(key) }
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MINUTES = 3
        const val MIN_POLL_INTERVAL_MINUTES = 2
        const val MAX_POLL_INTERVAL_MINUTES = 60
    }
}

private object TokenCipher {
    private const val KEY_ALIAS = "dynamiccore.life360.token"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    fun encrypt(token: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(StandardCharsets.UTF_8))
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val body = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$iv:$body"
    }

    fun decrypt(storedValue: String): String {
        val parts = storedValue.split(':', limit = 2)
        require(parts.size == 2) { "Token cifrato non valido" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generateKey()
        }
    }
}
