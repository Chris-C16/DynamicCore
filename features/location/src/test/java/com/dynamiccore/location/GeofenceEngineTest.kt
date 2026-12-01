package com.dynamiccore.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeofenceEngineTest {
    private val place = TrackedPlace(
        id = "home",
        name = "Casa",
        latitude = 45.0,
        longitude = 9.0,
        radiusMeters = 200.0
    )

    @Test
    fun haversineComputesDistanceInMeters() {
        val distance = Haversine.distanceMeters(0.0, 0.0, 0.0, 1.0)
        assertEquals(111_195.0, distance, 10.0)
    }

    @Test
    fun firstKnownPositionInitializesStateWithoutFalseArrival() {
        val member = memberAt(45.0, 9.0)
        val evaluation = GeofenceEngine.evaluate(listOf(member), listOf(place), emptyMap())

        assertTrue(evaluation.transitions.isEmpty())
        assertEquals(true, evaluation.insideByMemberAndPlace[GeofenceEngine.stateKey(member.id, place.id)])
    }

    @Test
    fun detectsOutsideToInsideAndInsideToOutsideTransitions() {
        val inside = memberAt(45.0, 9.0)
        val key = GeofenceEngine.stateKey(inside.id, place.id)
        val arrival = GeofenceEngine.evaluate(listOf(inside), listOf(place), mapOf(key to false))
        assertEquals(GeofenceTransitionType.ARRIVED, arrival.transitions.single().type)

        val outside = memberAt(45.01, 9.0)
        val departure = GeofenceEngine.evaluate(listOf(outside), listOf(place), mapOf(key to true))
        assertEquals(GeofenceTransitionType.LEFT, departure.transitions.single().type)
    }

    private fun memberAt(latitude: Double, longitude: Double) = CircleMember(
        id = "person",
        name = "Persona",
        avatarUrl = null,
        latitude = latitude,
        longitude = longitude,
        batteryPercent = 80,
        charging = false,
        moving = false,
        lastUpdatedMs = 1L
    )
}
