package com.dynamiccore.core

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HyperIslandCoordinatorTest {
    @Test
    fun moduleSwitcherCyclesThroughAllModulesInStrictOrder() {
        assertEquals("football", nextIslandModuleId("lyrics"))
        assertEquals("location", nextIslandModuleId("football"))
        assertEquals("water", nextIslandModuleId("location"))
        assertEquals("weather", nextIslandModuleId("water"))
        assertEquals("tracker", nextIslandModuleId("weather"))
        assertEquals("anti-reels", nextIslandModuleId("tracker"))
        assertEquals("lyrics", nextIslandModuleId("anti-reels"))
    }

    @Test
    fun moduleRotationIncludesOnlyModulesWithLiveBaseData() = runTest {
        val coordinator = HyperIslandCoordinator(this)
        coordinator.registerModules(listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule))
        coordinator.setModuleAvailable("lyrics", true)
        coordinator.setModuleAvailable("location", true)

        assertEquals(listOf("lyrics", "location"), coordinator.state.value.modules)
        assertEquals("location", coordinator.nextAvailableModuleId("lyrics"))
        assertEquals("lyrics", coordinator.nextAvailableModuleId("location"))
        assertEquals("location", coordinator.nextAvailableModuleId("football"))

        coordinator.setModuleAvailable("location", false)
        assertEquals(listOf("lyrics"), coordinator.state.value.modules)
        assertNull(coordinator.nextAvailableModuleId("lyrics"))
    }

    @Test
    fun moduleBaseCanBePreparedBeforeItBecomesAvailable() = runTest {
        val coordinator = HyperIslandCoordinator(this)
        coordinator.registerModules(listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule))
        val location = IslandContent.Location("Cerchia · In attesa", "0 luoghi monitorati")

        coordinator.updateBase(location, markAvailable = false)

        assertFalse("location" in coordinator.state.value.modules)
        assertEquals(location, coordinator.state.value.moduleContent["location"])

        coordinator.setModuleAvailable("location", true)
        assertEquals(listOf("location"), coordinator.state.value.modules)
        assertEquals(location, coordinator.state.value.compactContent)
    }

    @Test
    fun yellowCardPreemptsMusicAndRestoresItWhenAlertExpires() = runTest {
        val coordinator = HyperIslandCoordinator(this)
        val music = IslandContent.Music("Synchronized track", "Artist", isPlaying = true)
        coordinator.updateBase(music)
        coordinator.selectCompactModule("lyrics")

        coordinator.enqueueAlert(
            content = IslandContent.Alert(
                moduleId = "football",
                title = "GIALLO · 1-0",
                subtitle = "Home – Away",
                details = listOf("Cartellino giallo")
            ),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_MATCH,
            durationMs = 6_500
        )

        assertEquals("GIALLO · 1-0", coordinator.state.value.compactContent?.title)
        advanceTimeBy(6_500)
        runCurrent()
        assertNull(coordinator.state.value.activeAlert)
        assertEquals(music, coordinator.state.value.compactContent)
    }

    @Test
    fun higherPriorityAlertPreemptsThenRestoresQueuedAlertAndBase() = runTest {
        val coordinator = HyperIslandCoordinator(this)
        val base = IslandContent.Music("Track", "Artist", isPlaying = true)
        coordinator.updateBase(base)
        coordinator.selectCompactModule("lyrics")

        coordinator.enqueueAlert(
            content = IslandContent.Alert("football", "Goal", "Home"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_MATCH,
            durationMs = 3_000
        )
        val locationAlertId = coordinator.enqueueAlert(
            content = IslandContent.Alert("location", "Sam arrived", "Home"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_LOCATION,
            durationMs = 1_000
        )

        assertEquals(locationAlertId, coordinator.state.value.activeAlert?.id)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("Goal", coordinator.state.value.activeAlert?.content?.title)

        advanceTimeBy(3_000)
        runCurrent()
        assertNull(coordinator.state.value.activeAlert)
        assertEquals(base, coordinator.state.value.compactContent)
    }

    @Test
    fun lowerPriorityAlertsWaitAndOnlyOneAlertIsCompactAtATime() = runTest {
        val coordinator = HyperIslandCoordinator(this)
        coordinator.enqueueAlert(
            content = IslandContent.Alert("location", "Arrival", "Home"),
            priority = 100,
            durationMs = 500
        )
        coordinator.enqueueAlert(
            content = IslandContent.Alert("football", "Goal", "Score"),
            priority = 80,
            durationMs = 500
        )
        assertEquals("Arrival", coordinator.state.value.compactContent?.title)
        advanceTimeBy(500)
        runCurrent()
        assertEquals("Goal", coordinator.state.value.compactContent?.title)
    }

    @Test
    fun manualFootballSelectionSuppressesLyricsUntilLockExpiresAndAlertsOverrideIt() = runTest {
        var nowMs = 0L
        val coordinator = HyperIslandCoordinator(this) { nowMs }
        coordinator.registerModules(listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule))
        coordinator.setModuleAvailable("lyrics", true)
        coordinator.setModuleAvailable("football", true)
        coordinator.selectCompactModule("football", manualOverride = true)

        assertTrue(coordinator.shouldSuppressBaseNotificationUpdates())
        val updatedLyrics = IslandContent.Music("Next lyric line", "Artist", isPlaying = true)
        coordinator.updateBase(updatedLyrics)
        assertEquals(updatedLyrics, coordinator.state.value.moduleContent["lyrics"])

        coordinator.enqueueAlert(
            content = IslandContent.Alert("location", "Arrivo", "Casa"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_ALERT,
            durationMs = 8_000
        )
        assertTrue(coordinator.shouldSuppressBaseNotificationUpdates())
        advanceTimeBy(8_000)
        runCurrent()
        assertTrue(coordinator.shouldSuppressBaseNotificationUpdates())

        nowMs = 60_001L
        assertFalse(coordinator.shouldSuppressBaseNotificationUpdates())
        assertEquals("lyrics", coordinator.state.value.selectedModuleId)
    }

    @Test
    fun moduleRotationFollowsStrictSequentialOrderAndSkipsDisabled() = runTest {
        val coordinator = HyperIslandCoordinator(this)
        coordinator.registerModules(
            listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule, WaterIslandModule, WeatherIslandModule, TrackerIslandModule)
        )
        listOf("lyrics", "football", "location", "water", "weather", "tracker").forEach {
            coordinator.setModuleAvailable(it, true)
        }

        assertEquals(
            listOf("lyrics", "football", "location", "water", "weather", "tracker"),
            coordinator.state.value.modules
        )
        assertEquals("football", coordinator.nextAvailableModuleId("lyrics"))
        assertEquals("location", coordinator.nextAvailableModuleId("football"))
        assertEquals("water", coordinator.nextAvailableModuleId("location"))
        assertEquals("weather", coordinator.nextAvailableModuleId("water"))
        assertEquals("tracker", coordinator.nextAvailableModuleId("weather"))
        assertEquals("lyrics", coordinator.nextAvailableModuleId("tracker"))

        // Skip disabled water module: location -> weather
        coordinator.setModuleAvailable("water", false)
        assertEquals("weather", coordinator.nextAvailableModuleId("location"))
    }
}
