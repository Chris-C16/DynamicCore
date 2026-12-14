package com.livematch.island.crests

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ClubColorResolverTest {
    @Test
    fun `resolves common club aliases to the same local palette`() {
        assertEquals(ClubColorResolver.resolveLocal("AS Roma"), ClubColorResolver.resolveLocal("Roma"))
        assertEquals(
            ClubColorResolver.resolveLocal("FC Barcelona"),
            ClubColorResolver.resolveLocal("Barcellona")
        )
        assertEquals(
            ClubColorResolver.resolveLocal("Inter"),
            ClubColorResolver.resolveLocal("FC Internazionale")
        )
        assertEquals(ClubColorResolver.resolveLocal("AC Milan"), ClubColorResolver.resolveLocal("Milan"))
        assertNotNull(ClubColorResolver.resolveLocal("Juventus"))
    }
}
