package com.livematch.island.engine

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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class PendingKickoffSchedulerTest {

    @Before
    fun setUp() {
        PendingKickoffScheduler.resetForTests()
    }

    @After
    fun tearDown() {
        PendingKickoffScheduler.resetForTests()
    }

    @Test
    fun computeScheduleDelayMs_returnsNullWhenOutsideLookaheadOrTooOld() {
        val nowMs = 1_000_000_000L

        // Too far in future (> 2h)
        val tooFarKickoff = nowMs + PendingKickoffScheduler.MAX_LOOKAHEAD_MS + 1L
        assertNull(PendingKickoffScheduler.computeScheduleDelayMs(tooFarKickoff, nowMs))

        // Too far in past (> 10 minutes after kickoff)
        val tooOldKickoff = nowMs - (PendingKickoffScheduler.KICKOFF_OFFSET_MS * 10L) - 1L
        assertNull(PendingKickoffScheduler.computeScheduleDelayMs(tooOldKickoff, nowMs))
    }

    @Test
    fun computeScheduleDelayMs_schedulesBeforeWindowAndRetriesInsideKickoffWindow() {
        val nowMs = 1_000_000_000L

        // Exactly at 2h lookahead boundary -> targets kickoff - 60s
        val atBoundary = nowMs + PendingKickoffScheduler.MAX_LOOKAHEAD_MS
        assertEquals(
            PendingKickoffScheduler.MAX_LOOKAHEAD_MS - PendingKickoffScheduler.KICKOFF_OFFSET_MS,
            PendingKickoffScheduler.computeScheduleDelayMs(atBoundary, nowMs)
        )

        // 30 minutes before kickoff -> schedules 29 minutes from now
        val thirtyMinAhead = nowMs + 30L * 60_000L
        assertEquals(
            29L * 60_000L,
            PendingKickoffScheduler.computeScheduleDelayMs(thirtyMinAhead, nowMs)
        )

        // 62s before kickoff -> target is 2s ahead, clamped up to MIN_ALARM_DELAY_MS (10s)
        val sixtyTwoSecAhead = nowMs + PendingKickoffScheduler.KICKOFF_OFFSET_MS + 2_000L
        assertEquals(
            PendingKickoffScheduler.MIN_ALARM_DELAY_MS,
            PendingKickoffScheduler.computeScheduleDelayMs(sixtyTwoSecAhead, nowMs)
        )

        // Inside [-1m .. +10m] active kickoff window -> uses RETRY_DELAY_MS (30s)
        val atKickoff = nowMs
        assertEquals(30_000L, PendingKickoffScheduler.computeScheduleDelayMs(atKickoff, nowMs))

        val fiveMinAfterKickoff = nowMs - 5L * 60_000L
        assertEquals(30_000L, PendingKickoffScheduler.computeScheduleDelayMs(fiveMinAfterKickoff, nowMs))

        // Exact +10m upper boundary still returns 30s retry
        val exactTenMinAfter = nowMs - (PendingKickoffScheduler.KICKOFF_OFFSET_MS * 10L)
        assertEquals(30_000L, PendingKickoffScheduler.computeScheduleDelayMs(exactTenMinAfter, nowMs))
    }

    @Test
    fun slotLifecycle_deduplicatesWithinTtlPrunesStaleAndClearsIndividually() {
        val baseNow = 50_000_000L
        val keyA = PendingKickoffScheduler.buildMatchKey("Inter", "Milan")
        val keyB = PendingKickoffScheduler.buildMatchKey("Roma", "Lazio")

        // First claim succeeds, immediate duplicate fails
        assertTrue(PendingKickoffScheduler.tryClaimScheduleSlot(keyA, triggerAtMs = baseNow, nowMs = baseNow))
        assertFalse(PendingKickoffScheduler.tryClaimScheduleSlot(keyA, triggerAtMs = baseNow + 30_000L, nowMs = baseNow + 10_000L))
        assertEquals(1, PendingKickoffScheduler.scheduledCountForTests())

        // Independent match key claims cleanly
        assertTrue(PendingKickoffScheduler.tryClaimScheduleSlot(keyB, triggerAtMs = baseNow + 60_000L, nowMs = baseNow + 10_000L))
        assertEquals(2, PendingKickoffScheduler.scheduledCountForTests())

        // Clearing keyB removes only keyB
        PendingKickoffScheduler.clearSlot(keyB)
        assertEquals(1, PendingKickoffScheduler.scheduledCountForTests())
        assertTrue(PendingKickoffScheduler.tryClaimScheduleSlot(keyB, triggerAtMs = baseNow + 2L * 3600_000L, nowMs = baseNow + 10_000L))
        assertEquals(2, PendingKickoffScheduler.scheduledCountForTests())

        // Once STALE_ENTRY_TTL_MS (3h) passes from keyA's triggerAtMs, keyA is pruned while fresher keyB stays
        val afterThreeHours = baseNow + PendingKickoffScheduler.STALE_ENTRY_TTL_MS
        PendingKickoffScheduler.pruneStaleEntries(afterThreeHours)
        assertEquals(1, PendingKickoffScheduler.scheduledCountForTests())

        // keyA can now be reclaimed
        assertTrue(PendingKickoffScheduler.tryClaimScheduleSlot(keyA, triggerAtMs = afterThreeHours + 30_000L, nowMs = afterThreeHours))
        assertEquals(2, PendingKickoffScheduler.scheduledCountForTests())
    }

    @Test
    fun buildMatchKey_normalizesAliasesConsistently() {
        val k1 = PendingKickoffScheduler.buildMatchKey("Inter", "Milan")
        val k2 = PendingKickoffScheduler.buildMatchKey("FC Inter", "AC Milan")
        val k3 = PendingKickoffScheduler.buildMatchKey("Internazionale", "milan")
        assertEquals(k1, k2)
        assertEquals(k1, k3)
    }

    @Test
    fun tryClaimScheduleSlot_isAtomicUnderConcurrentContention() {
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threads)
        val wins = AtomicInteger(0)
        val failure = AtomicReference<Throwable?>(null)
        val sharedKey = PendingKickoffScheduler.buildMatchKey("Juventus", "Napoli")
        val baseNow = 100_000_000L

        try {
            repeat(threads) { idx ->
                pool.submit {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        if (PendingKickoffScheduler.tryClaimScheduleSlot(
                                matchKey = sharedKey,
                                triggerAtMs = baseNow + idx * 1_000L,
                                nowMs = baseNow
                            )
                        ) {
                            wins.incrementAndGet()
                        }
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    } finally {
                        doneGate.countDown()
                    }
                }
            }
            startGate.countDown()
            assertTrue(doneGate.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertEquals("Exactly one thread must win the slot claim", 1, wins.get())
            assertEquals(1, PendingKickoffScheduler.scheduledCountForTests())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun tryClaimScheduleSlot_handlesDistinctKeysAndConcurrentPruneSafely() {
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threads)
        val wins = AtomicInteger(0)
        val failure = AtomicReference<Throwable?>(null)
        val baseNow = 200_000_000L

        try {
            repeat(threads) { idx ->
                pool.submit {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        val key = "match_concurrent_$idx"
                        if (PendingKickoffScheduler.tryClaimScheduleSlot(key, baseNow + 60_000L, baseNow)) {
                            wins.incrementAndGet()
                        }
                        PendingKickoffScheduler.pruneStaleEntries(baseNow + 1_000L)
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    } finally {
                        doneGate.countDown()
                    }
                }
            }
            startGate.countDown()
            assertTrue(doneGate.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertEquals(threads, wins.get())
            assertEquals(threads, PendingKickoffScheduler.scheduledCountForTests())
        } finally {
            pool.shutdownNow()
        }
    }
}
