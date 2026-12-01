package com.dynamiccore.location

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

object Haversine {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun distanceMeters(
        latitude1: Double,
        longitude1: Double,
        latitude2: Double,
        longitude2: Double
    ): Double {
        require(latitude1 in -90.0..90.0 && latitude2 in -90.0..90.0) {
            "Latitude must be between -90 and 90 degrees"
        }
        require(longitude1 in -180.0..180.0 && longitude2 in -180.0..180.0) {
            "Longitude must be between -180 and 180 degrees"
        }
        val lat1 = Math.toRadians(latitude1)
        val lat2 = Math.toRadians(latitude2)
        val deltaLat = Math.toRadians(latitude2 - latitude1)
        val deltaLon = Math.toRadians(longitude2 - longitude1)
        val rawA = sin(deltaLat / 2) * sin(deltaLat / 2) +
            cos(lat1) * cos(lat2) * sin(deltaLon / 2) * sin(deltaLon / 2)
        val a = max(0.0, min(1.0, rawA))
        return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}

object GeofenceEngine {
    data class Evaluation(
        val insideByMemberAndPlace: Map<String, Boolean>,
        val transitions: List<GeofenceTransition>
    )

    fun evaluate(
        members: List<CircleMember>,
        places: List<TrackedPlace>,
        previousInside: Map<String, Boolean>
    ): Evaluation {
        val nextStates = previousInside.toMutableMap()
        val transitions = mutableListOf<GeofenceTransition>()
        members.forEach { member ->
            val latitude = member.latitude
            val longitude = member.longitude
            if (latitude == null || longitude == null) return@forEach
            places.forEach { place ->
                val key = stateKey(member.id, place.id)
                val inside = Haversine.distanceMeters(
                    latitude,
                    longitude,
                    place.latitude,
                    place.longitude
                ) <= place.radiusMeters
                nextStates[key] = inside
                val wasInside = previousInside[key] ?: return@forEach
                if (inside != wasInside) {
                    transitions += GeofenceTransition(
                        member = member,
                        place = place,
                        type = if (inside) GeofenceTransitionType.ARRIVED else GeofenceTransitionType.LEFT
                    )
                }
            }
        }
        return Evaluation(nextStates, transitions)
    }

    fun stateKey(memberId: String, placeId: String) = "$memberId|$placeId"
}
