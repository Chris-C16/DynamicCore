package com.dynamiccore.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class HaversineAndGeofenceEdgeCasesTest {

    @Test
    fun haversine_zeroSymmetryAntipodalAndValidExtremes() {
        // Zero distance for identical points
        assertEquals(0.0, Haversine.distanceMeters(41.9028, 12.4964, 41.9028, 12.4964), 0.0001)

        // Symmetry: d(A, B) == d(B, A)
        val dRomeMilan = Haversine.distanceMeters(41.9028, 12.4964, 45.4642, 9.1900)
        val dMilanRome = Haversine.distanceMeters(45.4642, 9.1900, 41.9028, 12.4964)
        assertEquals(dRomeMilan, dMilanRome, 0.001)
        assertTrue("Expected ~477km between Rome and Milan, got $dRomeMilan", dRomeMilan in 470_000.0..485_000.0)

        // Antipodal points -> half circumference = PI * 6_371_000 m
        val antipodal = Haversine.distanceMeters(0.0, 0.0, 0.0, 180.0)
        assertEquals(PI * 6_371_000.0, antipodal, 1.0)

        // Poles & date line boundaries accepted cleanly
        val poleToPole = Haversine.distanceMeters(-90.0, -180.0, 90.0, 180.0)
        assertEquals(PI * 6_371_000.0, poleToPole, 1.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun haversine_rejectsLatitudeOutOfRange() {
        Haversine.distanceMeters(90.01, 0.0, 0.0, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun haversine_rejectsLongitudeOutOfRange() {
        Haversine.distanceMeters(0.0, -180.5, 0.0, 0.0)
    }

    @Test
    fun geofenceEngine_skipsNullCoordinatesPreservingPreviousState() {
        val home = TrackedPlace("home", "Casa", 45.0, 9.0, 200.0)
        val key = GeofenceEngine.stateKey("m1", "home")
        val memberWithoutFix = member("m1", null, null)

        val eval = GeofenceEngine.evaluate(
            members = listOf(memberWithoutFix),
            places = listOf(home),
            previousInside = mapOf(key to true)
        )
        assertTrue(eval.transitions.isEmpty())
        assertEquals(true, eval.insideByMemberAndPlace[key])
    }

    @Test
    fun geofenceEngine_multiMemberMultiPlaceSimultaneousTransitionsAndSteadyState() {
        val home = TrackedPlace("home", "Casa", 45.0, 9.0, 150.0)
        val office = TrackedPlace("office", "Ufficio", 45.1, 9.1, 150.0)

        val alice = member("alice", 45.0, 9.0) // inside home, outside office
        val bob = member("bob", 45.1, 9.1)     // outside home, inside office

        val prev = mapOf(
            GeofenceEngine.stateKey("alice", "home") to false,
            GeofenceEngine.stateKey("alice", "office") to true,
            GeofenceEngine.stateKey("bob", "home") to false,
            GeofenceEngine.stateKey("bob", "office") to true
        )

        val eval = GeofenceEngine.evaluate(listOf(alice, bob), listOf(home, office), prev)
        assertEquals(2, eval.transitions.size)
        assertTrue(eval.transitions.any { it.member.id == "alice" && it.place.id == "home" && it.type == GeofenceTransitionType.ARRIVED })
        assertTrue(eval.transitions.any { it.member.id == "alice" && it.place.id == "office" && it.type == GeofenceTransitionType.LEFT })

        assertTrue(eval.insideByMemberAndPlace[GeofenceEngine.stateKey("alice", "home")] == true)
        assertFalse(eval.insideByMemberAndPlace[GeofenceEngine.stateKey("alice", "office")] == true)
        assertFalse(eval.insideByMemberAndPlace[GeofenceEngine.stateKey("bob", "home")] == true)
        assertTrue(eval.insideByMemberAndPlace[GeofenceEngine.stateKey("bob", "office")] == true)

        // Second evaluation at identical positions emits zero duplicate transitions
        val steady = GeofenceEngine.evaluate(listOf(alice, bob), listOf(home, office), eval.insideByMemberAndPlace)
        assertTrue(steady.transitions.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun haversine_rejectsSecondPointLatitudeOutOfRange() {
        Haversine.distanceMeters(41.9, 12.5, -90.5, 12.5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun haversine_rejectsSecondPointLongitudeOutOfRange() {
        Haversine.distanceMeters(41.9, 12.5, 41.9, 180.5)
    }

    @Test
    fun geofenceEngine_initialSnapshotRecordsStateWithoutSpuriousTransitionsAndHandlesEmptyInputs() {
        val home = TrackedPlace("home", "Casa", 45.0, 9.0, 200.0)
        val insideMember = member("m1", 45.0, 9.0)
        val outsideMember = member("m2", 46.0, 10.0)

        // First evaluation with empty previousInside: captures state without emitting ARRIVED/LEFT
        val initial = GeofenceEngine.evaluate(
            members = listOf(insideMember, outsideMember),
            places = listOf(home),
            previousInside = emptyMap()
        )
        assertTrue(initial.transitions.isEmpty())
        assertEquals(true, initial.insideByMemberAndPlace[GeofenceEngine.stateKey("m1", "home")])
        assertEquals(false, initial.insideByMemberAndPlace[GeofenceEngine.stateKey("m2", "home")])

        // Empty members or places never throw
        val noMembers = GeofenceEngine.evaluate(emptyList(), listOf(home), initial.insideByMemberAndPlace)
        assertTrue(noMembers.transitions.isEmpty())

        val noPlaces = GeofenceEngine.evaluate(listOf(insideMember), emptyList(), initial.insideByMemberAndPlace)
        assertTrue(noPlaces.transitions.isEmpty())
    }

    private fun member(id: String, lat: Double?, lon: Double?) = CircleMember(
        id = id,
        name = id,
        avatarUrl = null,
        latitude = lat,
        longitude = lon,
        batteryPercent = 90,
        charging = false,
        moving = false,
        lastUpdatedMs = 1_000L
    )
}
