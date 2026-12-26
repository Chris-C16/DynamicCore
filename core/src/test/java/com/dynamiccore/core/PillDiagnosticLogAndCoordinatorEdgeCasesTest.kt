package com.dynamiccore.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalCoroutinesApi::class)
class PillDiagnosticLogAndCoordinatorEdgeCasesTest {

    @Before
    fun setUp() {
        PillDiagnosticLog.clear()
    }

    @After
    fun tearDown() {
        PillDiagnosticLog.clear()
    }

    // -------------------------------------------------------------------------
    // PillDiagnosticLog Ring Buffer & Thread Safety
    // -------------------------------------------------------------------------

    @Test
    fun pillDiagnosticLog_formatsPreservesOrderAndClears() {
        assertEquals("", PillDiagnosticLog.dump())

        PillDiagnosticLog.log("NOTIFY", "mod=lyrics kb=12")
        PillDiagnosticLog.log("REINFLATE", "id=7901")

        val lines = PillDiagnosticLog.dump().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].matches(Regex("""^\[\d{2}:\d{2}:\d{2}\.\d{3}] \[NOTIFY] mod=lyrics kb=12$""")))
        assertTrue(lines[1].matches(Regex("""^\[\d{2}:\d{2}:\d{2}\.\d{3}] \[REINFLATE] id=7901$""")))

        PillDiagnosticLog.clear()
        assertEquals("", PillDiagnosticLog.dump())
    }

    @Test
    fun pillDiagnosticLog_enforces120LineRingBufferCap() {
        for (i in 0 until 150) {
            PillDiagnosticLog.log("EVENT", "entry-$i")
        }

        val lines = PillDiagnosticLog.dump().lines()
        assertEquals(120, lines.size)
        assertTrue("Expected oldest retained entry to be entry-30, got ${lines.first()}", lines.first().endsWith("entry-30"))
        assertTrue("Expected newest entry to be entry-149, got ${lines.last()}", lines.last().endsWith("entry-149"))
        assertFalse(lines.any { it.endsWith("entry-29") })
    }

    @Test
    fun pillDiagnosticLog_isThreadSafeUnderConcurrentLoggingAndDumping() {
        val pool = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        val done = CountDownLatch(4)
        val failure = AtomicReference<Throwable?>(null)

        try {
            repeat(4) { worker ->
                pool.submit {
                    try {
                        start.await(5, TimeUnit.SECONDS)
                        for (i in 0 until 60) {
                            PillDiagnosticLog.log("W$worker", "msg-$i")
                            if (i % 10 == 0) {
                                val snapshot = PillDiagnosticLog.dump()
                                assertTrue(snapshot.isNotEmpty())
                            }
                        }
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    } finally {
                        done.countDown()
                    }
                }
            }
            start.countDown()
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertEquals(120, PillDiagnosticLog.dump().lines().size)
        } finally {
            pool.shutdownNow()
        }
    }

    // -------------------------------------------------------------------------
    // HyperIslandCoordinator Edge Cases
    // -------------------------------------------------------------------------

    @Test(expected = IllegalArgumentException::class)
    fun coordinator_registerModulesRejectsDuplicateIds() = runTest {
        val coordinator = HyperIslandCoordinator(this) { 0L }
        coordinator.registerModules(listOf(LyricsIslandModule, LyricsIslandModule))
    }

    @Test(expected = IllegalArgumentException::class)
    fun coordinator_enqueueAlertRejectsNonPositiveDuration() = runTest {
        val coordinator = HyperIslandCoordinator(this) { 0L }
        coordinator.enqueueAlert(
            content = IslandContent.Alert("football", "Goal", "1-0"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_GOAL,
            durationMs = 0L
        )
    }

    @Test
    fun coordinator_shouldSuppressBaseNotificationUpdatesForAllowsSelectedModuleAndBlocksOthers() = runTest {
        var nowMs = 0L
        val coordinator = HyperIslandCoordinator(this) { nowMs }
        coordinator.registerModules(listOf(LyricsIslandModule, FootballIslandModule, LocationIslandModule))
        coordinator.setModuleAvailable("lyrics", true)
        coordinator.setModuleAvailable("football", true)
        coordinator.selectCompactModule("football", manualOverride = true)

        // During manual lock on football: football itself is allowed, lyrics is suppressed
        assertFalse(coordinator.shouldSuppressBaseNotificationUpdatesFor("football"))
        assertTrue(coordinator.shouldSuppressBaseNotificationUpdatesFor("lyrics"))

        // While an alert is active: ALL base updates (including selected module) are suppressed
        coordinator.enqueueAlert(
            content = IslandContent.Alert("location", "Arrivo", "Casa"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_LOCATION,
            durationMs = 2_000L
        )
        assertTrue(coordinator.shouldSuppressBaseNotificationUpdatesFor("football"))
        assertTrue(coordinator.shouldSuppressBaseNotificationUpdatesFor("lyrics"))

        // Once alert expires (still inside 60s manual lock): football allowed again, lyrics still suppressed
        advanceTimeBy(2_000L)
        runCurrent()
        assertFalse(coordinator.shouldSuppressBaseNotificationUpdatesFor("football"))
        assertTrue(coordinator.shouldSuppressBaseNotificationUpdatesFor("lyrics"))

        // After manual lock expires: nobody suppressed
        nowMs = 60_000L
        assertFalse(coordinator.shouldSuppressBaseNotificationUpdatesFor("lyrics"))
        assertFalse(coordinator.shouldSuppressBaseNotificationUpdatesFor("football"))
    }

    @Test
    fun coordinator_sameModulePreemptionDoesNotRequeueOldAlertAndDismissClearsQueue() = runTest {
        val coordinator = HyperIslandCoordinator(this) { 0L }
        coordinator.updateBase(IslandContent.Music("Track", "Artist", isPlaying = true))
        coordinator.selectCompactModule("lyrics")

        coordinator.enqueueAlert(
            content = IslandContent.Alert("football", "1-0", "Goal 1"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_GOAL,
            durationMs = 5_000L
        )
        // Second alert from same module with equal priority replaces without requeuing first
        coordinator.enqueueAlert(
            content = IslandContent.Alert("football", "2-0", "Goal 2"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_GOAL,
            durationMs = 1_000L
        )
        assertEquals("2-0", coordinator.state.value.activeAlert?.content?.title)

        advanceTimeBy(1_000L)
        runCurrent()
        // First football alert was NOT requeued, so activeAlert returns to null
        assertNull(coordinator.state.value.activeAlert)

        // Enqueue two distinct-module alerts and test dismissActiveAlert vs dismissAllAlertsForUserAction
        coordinator.enqueueAlert(
            content = IslandContent.Alert("location", "Arrival", "Home"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_LOCATION,
            durationMs = 4_000L
        )
        coordinator.enqueueAlert(
            content = IslandContent.Alert("football", "Yellow", "Midfielder"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_MATCH,
            durationMs = 2_000L
        )
        assertEquals("Arrival", coordinator.state.value.activeAlert?.content?.title)

        coordinator.dismissActiveAlert()
        assertEquals("Yellow", coordinator.state.value.activeAlert?.content?.title)

        coordinator.enqueueAlert(
            content = IslandContent.Alert("water", "Drink", "200ml"),
            priority = HyperIslandCoordinator.ALERT_PRIORITY_INFO,
            durationMs = 2_000L
        )
        coordinator.dismissAllAlertsForUserAction()
        assertNull(coordinator.state.value.activeAlert)
    }

    @Test
    fun coordinator_clearModuleContentAndUnknownModuleGuards() = runTest {
        val coordinator = HyperIslandCoordinator(this) { 0L }
        coordinator.registerModules(listOf(LyricsIslandModule, FootballIslandModule))
        val music = IslandContent.Music("Title", "Artist", isPlaying = true)
        coordinator.updateBase(music)

        // Unknown module ignored safely
        coordinator.setModuleAvailable("unknown_mod", true)
        assertEquals(listOf("lyrics"), coordinator.state.value.modules)

        // Unavailable module cannot be selected for expanded view
        coordinator.selectExpandedModule("football")
        assertEquals("lyrics", coordinator.state.value.expandedModuleId)

        // Clear module content removes payload without crashing
        coordinator.clearModuleContent("lyrics")
        assertNull(coordinator.state.value.moduleContent["lyrics"])
    }

    // -------------------------------------------------------------------------
    // Auto Priority & Module Switch Edge Cases
    // -------------------------------------------------------------------------

    @Test
    fun computeAutoPriorityScore_coversIdlePausedAndBoundaryCases() {
        val emptyState = HyperIslandState()
        assertEquals(0, computeAutoPriorityScore("", emptyState, hasBaseNotification = true))
        assertEquals(0, computeAutoPriorityScore("   ", emptyState, hasBaseNotification = true))
        assertEquals(10, computeAutoPriorityScore("unknown", emptyState, hasBaseNotification = true))
        assertEquals(10, computeAutoPriorityScore("lyrics", emptyState, hasBaseNotification = false))
        assertEquals(90, computeAutoPriorityScore("lyrics", emptyState, hasBaseNotification = true))
        assertEquals(10, computeAutoPriorityScore("football", emptyState, hasBaseNotification = true))
        assertEquals(15, computeAutoPriorityScore("water", emptyState, hasBaseNotification = false))
        assertEquals(25, computeAutoPriorityScore("water", emptyState, hasBaseNotification = true))

        val contextualState = HyperIslandState(
            moduleContent = mapOf(
                "lyrics" to IslandContent.Music("Song", "Artist", isPlaying = false),
                "weather" to IslandContent.Custom("weather", "22° · Soleggiato", "Roma", listOf("Cielo sereno")),
                "anti-reels" to IslandContent.Custom("anti-reels", "Pausa temporanea", "Instagram"),
                "location" to IslandContent.Location("In attesa", "Casa")
            )
        )
        assertEquals(90, computeAutoPriorityScore("lyrics", contextualState, hasBaseNotification = true))
        assertEquals(50, computeAutoPriorityScore("weather", contextualState, hasBaseNotification = true))
        assertEquals(35, computeAutoPriorityScore("anti-reels", contextualState, hasBaseNotification = true))
        assertEquals(20, computeAutoPriorityScore("location", contextualState, hasBaseNotification = true))
    }

    @Test(expected = IllegalStateException::class)
    fun nextIslandModuleId_throwsOnUnknownModule() {
        nextIslandModuleId("nonexistent")
    }
}
