package com.dynamiccore.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HyperIslandNotificationRouterTest {

    @Test
    fun islandPillDurationParsesAllOptionsAndDefaultsToAuto() {
        assertEquals(1_000L, IslandPillDuration.fromId("1s").durationMs)
        assertEquals(2_000L, IslandPillDuration.fromId("2s").durationMs)
        assertEquals(3_000L, IslandPillDuration.fromId("3s").durationMs)
        assertEquals(5_000L, IslandPillDuration.fromId("5s").durationMs)
        assertEquals(10_000L, IslandPillDuration.fromId("10s").durationMs)
        assertEquals(IslandPillDuration.NEVER, IslandPillDuration.fromId("never"))
        assertEquals(IslandPillDuration.AUTO, IslandPillDuration.fromId("auto"))
        assertEquals(IslandPillDuration.AUTO, IslandPillDuration.fromId("unknown"))
        assertEquals(IslandPillDuration.AUTO, IslandPillDuration.fromId(null))
    }

    @Test
    fun autoPriorityRanksLiveModulesAboveContextualAndRoutineModules() {
        val state = HyperIslandState(
            modules = listOf("lyrics", "football", "weather", "anti-reels", "location", "water", "tracker"),
            moduleContent = mapOf(
                "football" to IslandContent.Match("Inter 2 – 1 Milan", "Serie A"),
                "lyrics" to IslandContent.Music("Song", "Artist", isPlaying = true),
                "weather" to IslandContent.Custom("weather", "16° · Nuvoloso", "Tufello", listOf("Pioggia prevista tra 15 min")),
                "anti-reels" to IslandContent.Custom("anti-reels", "Protezione attiva", "Instagram"),
                "location" to IslandContent.Location("Monitoraggio attivo", "Casa"),
                "tracker" to IslandContent.Custom("tracker", "Caffè · 2", "Passo +1")
            )
        )

        val liveMatchScore = computeAutoPriorityScore("football", state, true)
        val playingMusicScore = computeAutoPriorityScore("lyrics", state, true)
        val rainWeatherScore = computeAutoPriorityScore("weather", state, true)
        val activeAntiReelsScore = computeAutoPriorityScore("anti-reels", state, true)
        val locationScore = computeAutoPriorityScore("location", state, true)
        val waterScore = computeAutoPriorityScore("water", state, true)
        val trackerScore = computeAutoPriorityScore("tracker", state, true)

        assertTrue(playingMusicScore > liveMatchScore)
        assertTrue(liveMatchScore > rainWeatherScore)
        assertTrue(rainWeatherScore > activeAntiReelsScore)
        assertTrue(activeAntiReelsScore > locationScore)
        assertTrue(locationScore > waterScore)
        assertTrue(waterScore > trackerScore)
    }

    @Test
    fun routerPreservesManualSelectionWithoutAutoRevertingAfterLockWindow() = runTest {
        var nowMs = 0L
        val coordinator = HyperIslandCoordinator(this) { nowMs }.apply {
            autoRevertManualLock = false
        }
        coordinator.registerModules(listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule))
        coordinator.setModuleAvailable("lyrics", true)
        coordinator.setModuleAvailable("football", true)
        coordinator.selectCompactModule("football", manualOverride = true)

        nowMs = 120_000L
        assertFalse(coordinator.shouldSuppressBaseNotificationUpdates())
        assertEquals("football", coordinator.state.value.selectedModuleId)
    }
}
