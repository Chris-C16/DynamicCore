package com.dynamiccore.location

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

class Life360Repository(
    private val dataSource: LocationDataSource,
    private val store: LocationSettingsStore
) {
    private val refreshMutex = Mutex()

    suspend fun saveBearerToken(token: String) = store.saveToken(token)

    suspend fun hasBearerToken(): Boolean = !store.readToken().isNullOrBlank()

    suspend fun fetchCircles(): List<Life360Circle> {
        val token = requireToken()
        return dataSource.fetchCircles(token)
    }

    suspend fun selectCircle(circleId: String) = store.selectCircle(circleId)

    suspend fun selectMembers(memberIds: Set<String>) = store.selectMembers(memberIds)

    suspend fun selectedCircleId() = store.selectedCircleId()

    suspend fun selectedMemberIds() = store.selectedMemberIds()

    suspend fun fetchMembersForSelectedCircle(): List<CircleMember> {
        val token = requireToken()
        val circleId = store.selectedCircleId()
            ?: throw IllegalStateException("Seleziona prima una cerchia Life360")
        return dataSource.fetchMembers(token, circleId)
    }

    suspend fun places() = store.places()

    suspend fun savePlace(place: TrackedPlace) {
        require(place.name.isNotBlank()) { "Il nome del luogo è obbligatorio" }
        require(place.latitude in -90.0..90.0 && place.longitude in -180.0..180.0) {
            "Coordinate non valide"
        }
        require(place.radiusMeters > 0) { "Il raggio deve essere maggiore di zero" }
        val current = store.places().filterNot { it.id == place.id }
        store.savePlaces(current + place)
    }

    suspend fun addPlace(
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double
    ): TrackedPlace {
        val place = TrackedPlace(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters
        )
        savePlace(place)
        return place
    }

    suspend fun deletePlace(id: String) {
        val remaining = store.places().filterNot { it.id == id }
        store.savePlaces(remaining)
        store.saveInsideStates(store.insideStates().filterKeys { !it.endsWith("|$id") })
    }

    suspend fun pollIntervalMinutes() = store.pollIntervalMinutes()

    suspend fun setPollIntervalMinutes(minutes: Int) = store.savePollIntervalMinutes(minutes)

    suspend fun latestSnapshot() = store.lastSnapshot()

    suspend fun refresh(): LocationSnapshot = refreshMutex.withLock {
        withContext(Dispatchers.IO) {
            val token = requireToken()
            val circleId = store.selectedCircleId()
                ?: throw IllegalStateException("Seleziona prima una cerchia Life360")
            val configuredMembers = store.selectedMemberIds()
            val available = dataSource.fetchMembers(token, circleId)
            val tracked = available.filter { configuredMembers.isEmpty() || it.id in configuredMembers }
            val places = store.places()
            val evaluation = GeofenceEngine.evaluate(
                members = tracked,
                places = places,
                previousInside = store.insideStates()
            )
            store.saveInsideStates(evaluation.insideByMemberAndPlace)
            val snapshot = LocationSnapshot(
                members = tracked,
                transitions = evaluation.transitions,
                updatedAtMs = System.currentTimeMillis()
            )
            store.saveSnapshot(snapshot)
            snapshot
        }
    }

    private suspend fun requireToken(): String =
        store.readToken()?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException("Inserisci prima il Bearer Token Life360")

    companion object {
        @Volatile
        private var instance: Life360Repository? = null

        fun create(context: Context): Life360Repository {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: Life360Repository(
                    Life360ApiDataSource(),
                    LocationSettingsStore(context.applicationContext)
                ).also { instance = it }
            }
        }
    }
}
