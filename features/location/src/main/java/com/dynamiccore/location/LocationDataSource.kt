package com.dynamiccore.location

interface LocationDataSource {
    suspend fun fetchCircles(bearerToken: String): List<Life360Circle>
    suspend fun fetchMembers(bearerToken: String, circleId: String): List<CircleMember>
}
