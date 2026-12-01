package com.dynamiccore.location

data class Life360Circle(
    val id: String,
    val name: String
)

data class CircleMember(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val latitude: Double?,
    val longitude: Double?,
    val batteryPercent: Int?,
    val charging: Boolean?,
    val moving: Boolean?,
    val lastUpdatedMs: Long?
)

data class TrackedPlace(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double
)

enum class GeofenceTransitionType {
    ARRIVED,
    LEFT
}

data class GeofenceTransition(
    val member: CircleMember,
    val place: TrackedPlace,
    val type: GeofenceTransitionType
)

data class LocationSnapshot(
    val members: List<CircleMember>,
    val transitions: List<GeofenceTransition>,
    val updatedAtMs: Long
)
