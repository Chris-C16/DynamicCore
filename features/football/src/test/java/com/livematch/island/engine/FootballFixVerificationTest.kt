package com.livematch.island.engine

import com.livematch.island.crests.EspnLiveMatchCandidate
import com.livematch.island.crests.LeagueStandingsRepository
import com.livematch.island.model.EventSide
import com.livematch.island.model.MatchEventType
import com.livematch.island.model.MatchPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FootballFixVerificationTest {

    @Before
    fun setup() {
        MatchStateRepository.resetForTests()
    }

    @Test
    fun `3A canonicalTeamToken and deduplication prevent duplicate match entries`() {
        assertEquals("psg", MatchStateRepository.canonicalTeamToken("Paris Saint-Germain"))
        assertEquals("psg", MatchStateRepository.canonicalTeamToken("Paris SG"))
        assertEquals("psg", MatchStateRepository.canonicalTeamToken("PSG"))
        assertEquals("sundowns", MatchStateRepository.canonicalTeamToken("Mamelodi Sundowns"))
        assertEquals("sundowns", MatchStateRepository.canonicalTeamToken("M. Sundowns"))
        assertEquals("zaragoza", MatchStateRepository.canonicalTeamToken("Saragozza"))
        assertEquals("zaragoza", MatchStateRepository.canonicalTeamToken("Real Zaragoza"))
        assertEquals("barcelona", MatchStateRepository.canonicalTeamToken("Barcellona"))
        assertEquals("barcelona", MatchStateRepository.canonicalTeamToken("FC Barcelona"))

        val t0 = 10_000_000L
        val direttaUpdate = DirettaNotificationParser.parseNotification(
            title = "M. Sundowns - Paris SG 0 - 0",
            text = "38' Calcio d'inizio"
        ).first()
        MatchStateRepository.ingestParsedUpdate(direttaUpdate, nowMs = t0)
        assertEquals(1, MatchStateRepository.getSnapshotMatches().size)

        val espnCandidate = EspnLiveMatchCandidate(
            espnEventId = "espn_123",
            leagueCode = "fifa.intercontinental",
            competitionName = "FIFA Intercontinental Cup",
            matchdayOrRound = "Finale",
            competitionAccentHex = "#F59E0B",
            homeTeam = "Mamelodi Sundowns",
            awayTeam = "Paris Saint-Germain",
            homeScore = 0,
            awayScore = 0,
            minuteDisplay = "45+1'",
            minute = 45,
            addedMinute = 1,
            period = MatchPeriod.FIRST_HALF,
            homeRank = null,
            awayRank = null,
            isKnockout = true,
            homeLogoUrl = null,
            awayLogoUrl = null,
            homeColorHex = "#FACC15",
            awayColorHex = "#1D4ED8",
            events = emptyList(),
            competitionLogoUrl = null
        )
        val merged = MatchStateRepository.ingestEspnLiveCandidate(espnCandidate, nowMs = t0 + 5_000L)
        assertEquals(1, MatchStateRepository.getSnapshotMatches().size)
        assertEquals("Finale", merged.matchdayOrRound)
        assertEquals(45, merged.anchorMinute)
        assertEquals(1, merged.anchorAddedMinute)
    }

    @Test
    fun `3B yellow card never triggers goal animation and keeps 0-0 score`() {
        val t0 = 20_000_000L
        val kickoff = DirettaNotificationParser.parseNotification(
            title = "Mamelodi Sundowns - Paris SG 0 - 0",
            text = "1' Calcio d'inizio"
        ).first()
        MatchStateRepository.ingestParsedUpdate(kickoff, nowMs = t0)

        val yellowCard = DirettaNotificationParser.parseNotification(
            title = "Mamelodi Sundowns - Paris SG 0 - 0",
            text = "45+1' Ammonito T. Matuludi",
            existingMatches = MatchStateRepository.getSnapshotMatches()
        ).first()
        assertEquals(MatchEventType.YELLOW_CARD, yellowCard.eventType)

        val res = MatchStateRepository.ingestParsedUpdate(yellowCard, nowMs = t0 + 45_000L)
        assertFalse(res.goalHighlightTriggered)
        assertEquals(0, res.match.homeScore)
        assertEquals(0, res.match.awayScore)
        assertFalse(res.match.isGoalHighlightActive(t0 + 46_000L))
        assertTrue(res.match.latestEventSummary("45+1'").contains("🟨"))
    }

    @Test
    fun `3C competition Finale is not FULL_TIME and footer never freezes on 1 minute`() {
        val t0 = 30_000_000L
        val liveRoundFinale = DirettaNotificationParser.parseNotification(
            title = "Mamelodi Sundowns - Paris SG 0 - 0",
            text = "45+5' Calcio d'inizio",
            subText = "FIFA Intercontinental Cup - Finale"
        ).first()
        val res = MatchStateRepository.ingestParsedUpdate(liveRoundFinale, nowMs = t0)
        assertEquals(MatchPeriod.FIRST_HALF, res.match.period)
        assertFalse(res.match.period == MatchPeriod.FULL_TIME)

        val compObj = org.json.JSONObject(
            """
            {
              "status": {
                "clock": 2700,
                "displayClock": "45'+5'",
                "type": { "state": "in", "name": "STATUS_IN_PROGRESS", "completed": false }
              },
              "competitors": [
                { "homeAway": "home", "id": "1", "score": "0", "team": { "id": "1", "shortDisplayName": "Mamelodi Sundowns" } },
                { "homeAway": "away", "id": "2", "score": "0", "team": { "id": "2", "shortDisplayName": "Paris Saint-Germain" } }
              ],
              "details": [
                {
                  "scoringPlay": true,
                  "yellowCard": true,
                  "type": { "text": "Yellow Card" },
                  "team": { "id": "1" },
                  "clock": { "displayValue": "45'+1'" },
                  "athletesInvolved": [{ "shortName": "T. Matuludi" }]
                }
              ]
            }
            """.trimIndent()
        )
        val parsed = LeagueStandingsRepository.parseSingleCompetitionObject(
            eventId = "e1",
            comp = compObj,
            leagueCode = "fifa.intercontinental",
            competitionName = "FIFA Intercontinental Cup",
            accentHex = "#F59E0B",
            competitionLogoUrl = null,
            weekNum = null,
            isKnockoutDefault = true
        )
        assertNotNull(parsed)
        assertEquals(MatchPeriod.FIRST_HALF, parsed!!.period)
        assertEquals(1, parsed.events.size)
        assertTrue(parsed.events[0].isYellowCard)

        val ingested = MatchStateRepository.ingestEspnLiveCandidate(parsed, nowMs = t0 + 1000L)
        val summary = ingested.latestEventSummary("45+5'")
        assertFalse(summary.contains("Agganciata live da ESPN"))
        assertTrue(summary.contains("🟨"))
    }
}
