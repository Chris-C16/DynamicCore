package com.livematch.island.crests

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Big5ClubCatalogTest {

    @Test
    fun big5RegistryContainsAll96ClubsAcrossFiveLeagues() {
        assertEquals(20, Big5ClubRegistry.clubsByLeague(Big5League.PREMIER_LEAGUE).size)
        assertEquals(20, Big5ClubRegistry.clubsByLeague(Big5League.LA_LIGA).size)
        assertEquals(20, Big5ClubRegistry.clubsByLeague(Big5League.SERIE_A).size)
        assertEquals(18, Big5ClubRegistry.clubsByLeague(Big5League.BUNDESLIGA).size)
        assertEquals(18, Big5ClubRegistry.clubsByLeague(Big5League.LIGUE_1).size)
        assertEquals(96, Big5ClubRegistry.allClubs().size)
    }

    @Test
    fun everyClubHasNormalizedIdThemeAndArchetype() {
        val seenNormalizedIds = HashSet<String>()
        Big5ClubRegistry.allClubs().forEach { club ->
            val theme = club.toGoalTheme()
            assertTrue("Missing normalizedClubId for ${club.id}", theme.normalizedClubId.isNotBlank())
            assertTrue("Duplicate normalizedClubId ${theme.normalizedClubId}", seenNormalizedIds.add(theme.normalizedClubId))
            assertTrue("Missing primaryColorHex for ${club.id}", theme.primaryColorHex.startsWith("#"))
            assertNotNull("Missing motionArchetype for ${club.id}", theme.motionArchetype)
        }
        assertEquals("barcelona", Big5ClubRegistry.findClub("FC Barcelona")?.normalizedClubId)
        assertEquals("real_madrid", Big5ClubRegistry.findClub("Real Madrid")?.normalizedClubId)
        assertEquals("roma", Big5ClubRegistry.findClub("Roma")?.normalizedClubId)
        assertEquals("inter", Big5ClubRegistry.findClub("Inter")?.normalizedClubId)
        assertEquals("arsenal", Big5ClubRegistry.findClub("Arsenal")?.normalizedClubId)
        assertEquals("villarreal", Big5ClubRegistry.findClub("Villarreal")?.normalizedClubId)
    }

    @Test
    fun iconicClubsResolveByNameAndAlias() {
        assertEquals("en_arsenal", Big5ClubRegistry.findClub("Arsenal")?.id)
        assertEquals("es_villarreal", Big5ClubRegistry.findClub("Villarreal")?.id)
        assertEquals("it_inter", Big5ClubRegistry.findClub("Inter")?.id)
        assertEquals("es_barcelona", Big5ClubRegistry.findClub("FC Barcelona")?.id)
        assertEquals("es_valencia", Big5ClubRegistry.findClub("Valencia")?.id)
        assertEquals("es_real_madrid", Big5ClubRegistry.findClub("Real Madrid")?.id)
        assertEquals("it_roma", Big5ClubRegistry.findClub("Roma")?.id)
        assertEquals("fr_psg", Big5ClubRegistry.findClub("PSG")?.id)
    }

    @Test
    fun formatGoalScorerLineDoesNotDuplicateMinute() {
        val matchWithMinuteInDesc = com.livematch.island.model.LiveMatch(
            id = "m1",
            homeTeam = "FC Barcelona",
            awayTeam = "Fiorentina",
            homeCode = "BAR",
            awayCode = "FIO",
            homeScore = 2,
            awayScore = 0,
            period = com.livematch.island.model.MatchPeriod.FIRST_HALF,
            anchorMinute = 36,
            anchorAddedMinute = 0,
            anchorTimestampMs = 1_000L,
            hasExplicitMinute = true,
            timeline = listOf(
                com.livematch.island.model.MatchEvent(
                    id = "e1",
                    type = com.livematch.island.model.MatchEventType.GOAL,
                    side = com.livematch.island.model.EventSide.HOME,
                    minuteDisplay = "36'",
                    description = "36' • Pedri",
                    timestampMs = 1_000L
                )
            )
        )
        assertEquals(
            "36' • Pedri",
            com.livematch.island.island.Big5GoalCelebrationRenderer.formatGoalScorerLine(
                match = matchWithMinuteInDesc,
                clockLabel = "36'",
                fallbackTeamName = "FC Barcelona"
            )
        )
    }
}
