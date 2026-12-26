package com.bitchord.island

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class Pill7901DiagnosticsTest {

    @Before
    fun setUp() {
        Pill7901Diagnostics.resetForTest()
        SharedMonotonicTrackLatch.reset("", 0L)
    }

    @After
    fun tearDown() {
        Pill7901Diagnostics.resetForTest()
        SharedMonotonicTrackLatch.reset("", 0L)
    }

    @Test
    fun initialStateAfterResetIsClean() {
        val snap = Pill7901Diagnostics.state.value
        assertEquals(0, snap.notifyCountLastMin)
        assertEquals(0L, snap.skippedByCooldownCount)
        assertEquals(0L, snap.lastCleanReinflateElapsedMs)
        assertEquals(0, snap.cleanReinflateCount)
        assertEquals("init", snap.lastReinflateReason)
        assertEquals(0L, snap.highWaterMarkMs)
        assertEquals(-1, snap.lastRenderedLineIndex)
        assertEquals(LyricsSyncMode.NONE, snap.syncMode)
        assertFalse(snap.canSpinDisc)
        assertEquals("", snap.trackTitle)
    }

    @Test
    fun recordNotifySubmitted_capsBufferAt180AndPreservesTitleOnBlank() {
        val baseTime = 100_000L
        Pill7901Diagnostics.recordNotifySubmitted(baseTime, canSpinDisc = true, trackTitle = "Bohemian Rhapsody")

        // Submit 220 notifications within 22 seconds (< 60s window) with blank title
        for (i in 1..220) {
            Pill7901Diagnostics.recordNotifySubmitted(
                nowElapsedMs = baseTime + (i * 100L),
                canSpinDisc = (i % 2 == 0),
                trackTitle = "   "
            )
        }

        val snap = Pill7901Diagnostics.state.value
        assertEquals(180, snap.notifyCountLastMin)
        assertEquals("Bohemian Rhapsody", snap.trackTitle)
        assertTrue(snap.canSpinDisc)
    }

    @Test
    fun rollingWindow_keepsExact60sBoundaryPrunesOlderAndPrunesFutureClockSkew() {
        Pill7901Diagnostics.recordNotifySubmitted(10_000L, canSpinDisc = false, trackTitle = "Song A")
        Pill7901Diagnostics.recordNotifySubmitted(25_000L, canSpinDisc = true, trackTitle = "Song A")
        Pill7901Diagnostics.recordNotifySubmitted(50_000L, canSpinDisc = true, trackTitle = "Song A")

        // At 70_000ms: 70_000 - 10_000 == 60_000 (not > 60_000) -> all 3 remain
        Pill7901Diagnostics.refreshRollingWindow(70_000L)
        assertEquals(3, Pill7901Diagnostics.state.value.notifyCountLastMin)

        // At 70_001ms: first entry evicted -> 2 remain
        Pill7901Diagnostics.refreshRollingWindow(70_001L)
        assertEquals(2, Pill7901Diagnostics.state.value.notifyCountLastMin)

        // At 120_000ms: all entries older than 60s -> 0 remain
        Pill7901Diagnostics.refreshRollingWindow(120_000L)
        assertEquals(0, Pill7901Diagnostics.state.value.notifyCountLastMin)

        // Clock skew backward (oldest > nowElapsedMs) is pruned cleanly
        Pill7901Diagnostics.recordNotifySubmitted(500_000L, canSpinDisc = true, trackTitle = "Song B")
        assertEquals(1, Pill7901Diagnostics.state.value.notifyCountLastMin)
        Pill7901Diagnostics.refreshRollingWindow(1_000L)
        assertEquals(0, Pill7901Diagnostics.state.value.notifyCountLastMin)
    }

    @Test
    fun cooldownReinflateSyncModeAndSharedLatchProjectionAreTrackedAccurately() {
        SharedMonotonicTrackLatch.latchTrackMs("trackX", 42_500L)
        SharedMonotonicTrackLatch.latchLineIndex("trackX", 9, linesCount = 30)

        Pill7901Diagnostics.recordCleanReinflate(5_000L, "periodic_20m")
        Pill7901Diagnostics.recordCleanReinflate(12_000L, "track_switch")
        Pill7901Diagnostics.recordSkippedByCooldown(12_100L)
        Pill7901Diagnostics.recordSkippedByCooldown(12_200L)
        Pill7901Diagnostics.updateTrackSyncState(
            nowElapsedMs = 12_300L,
            syncMode = LyricsSyncMode.LINE_SYNCED,
            trackTitle = "Track X",
            canSpinDisc = true
        )
        // Updating sync mode with canSpinDisc = null preserves previous canSpinDisc = true
        Pill7901Diagnostics.updateTrackSyncState(
            nowElapsedMs = 12_400L,
            syncMode = LyricsSyncMode.WORD_SYNCED,
            trackTitle = "Track X (Remaster)",
            canSpinDisc = null
        )

        val snap = Pill7901Diagnostics.state.value
        assertEquals(2, snap.cleanReinflateCount)
        assertEquals(12_000L, snap.lastCleanReinflateElapsedMs)
        assertEquals("track_switch", snap.lastReinflateReason)
        assertEquals(2L, snap.skippedByCooldownCount)
        assertEquals(LyricsSyncMode.WORD_SYNCED, snap.syncMode)
        assertEquals("Track X (Remaster)", snap.trackTitle)
        assertTrue(snap.canSpinDisc)
        assertEquals(42_500L, snap.highWaterMarkMs)
        assertEquals(9, snap.lastRenderedLineIndex)
    }

    @Test
    fun concurrentUpdatesMaintainConsistentCountersWithoutRaceConditions() {
        val threads = 4
        val iterationsPerThread = 100
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threads)
        val failure = AtomicReference<Throwable?>(null)

        try {
            repeat(threads) { worker ->
                pool.submit {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        for (i in 1..iterationsPerThread) {
                            val ts = 50_000L
                            Pill7901Diagnostics.recordNotifySubmitted(ts, canSpinDisc = true, trackTitle = "Concurrent")
                            Pill7901Diagnostics.recordSkippedByCooldown(ts)
                            if (i % 10 == 0) {
                                Pill7901Diagnostics.recordCleanReinflate(ts, "stress_$worker")
                            }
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
            assertEquals(null, failure.get())

            val snap = Pill7901Diagnostics.state.value
            assertEquals((threads * iterationsPerThread).toLong(), snap.skippedByCooldownCount)
            assertEquals(threads * (iterationsPerThread / 10), snap.cleanReinflateCount)
            assertTrue(snap.notifyCountLastMin in 1..180)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun hyperOs3CompatMode_resolvesAutoOnOffAcrossSdkAndVendors() {
        assertEquals(HyperOs3CompatMode.AUTO, HyperOs3CompatMode.fromId(null))
        assertEquals(HyperOs3CompatMode.AUTO, HyperOs3CompatMode.fromId("unknown"))
        assertEquals(HyperOs3CompatMode.AUTO, HyperOs3CompatMode.fromId("auto"))
        assertEquals(HyperOs3CompatMode.ON, HyperOs3CompatMode.fromId("on"))
        assertEquals(HyperOs3CompatMode.OFF, HyperOs3CompatMode.fromId("off"))

        // ON always forces compat active (even on Android 17+ / non-Xiaomi)
        assertTrue(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.ON, sdkInt = 37, manufacturer = "Google", brand = "google"))
        assertTrue(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.ON, sdkInt = 36, manufacturer = "Xiaomi", brand = "POCO"))

        // OFF always disables compat (even on POCO / Android 16)
        assertFalse(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.OFF, sdkInt = 36, manufacturer = "Xiaomi", brand = "POCO"))
        assertFalse(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.OFF, sdkInt = 35, manufacturer = "Xiaomi", brand = "Redmi"))

        // AUTO activates only on Xiaomi/POCO/Redmi with SDK <= 36 (Android 16 / HyperOS 3)
        assertTrue(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 36, manufacturer = "Xiaomi", brand = "POCO"))
        assertTrue(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 36, manufacturer = "Xiaomi", brand = "Xiaomi"))
        assertTrue(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 35, manufacturer = "Xiaomi", brand = "Redmi"))
        assertTrue(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 36, manufacturer = "POCO", brand = "poco"))

        // AUTO disables on Android 17+ (HyperOS 4) and on non-Xiaomi devices
        assertFalse(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 37, manufacturer = "Xiaomi", brand = "POCO"))
        assertFalse(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 37, manufacturer = "Xiaomi", brand = "Xiaomi"))
        assertFalse(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 36, manufacturer = "Google", brand = "google"))
        assertFalse(AppPreferences.resolveHyperOs3CompatActive(HyperOs3CompatMode.AUTO, sdkInt = 36, manufacturer = "Samsung", brand = "samsung"))
    }

    @Test
    fun hyperOs3CompatState_exposedInDiagnosticsAndAntiThrottleCooldownGuard() {
        Pill7901Diagnostics.updateHyperOs3CompatState(HyperOs3CompatMode.AUTO, active = true)
        assertEquals("ACTIVE (AUTO)", Pill7901Diagnostics.state.value.hyperOs3CompatStatusLabel)
        assertTrue(Pill7901Diagnostics.state.value.hyperOs3CompatActive)
        assertEquals(HyperOs3CompatMode.AUTO, Pill7901Diagnostics.state.value.hyperOs3CompatMode)

        Pill7901Diagnostics.updateHyperOs3CompatState(HyperOs3CompatMode.OFF, active = false)
        assertEquals("INACTIVE (OFF)", Pill7901Diagnostics.state.value.hyperOs3CompatStatusLabel)
        assertFalse(Pill7901Diagnostics.state.value.hyperOs3CompatActive)

        Pill7901Diagnostics.updateHyperOs3CompatState(HyperOs3CompatMode.ON, active = true)
        assertEquals("ACTIVE (ON)", Pill7901Diagnostics.state.value.hyperOs3CompatStatusLabel)

        // Normal path (!compatActive) keeps MIN_NOTIFY_INTERVAL_MS untouched
        assertEquals(
            HyperIslandNotifier.MIN_NOTIFY_INTERVAL_MS,
            HyperIslandNotifier.resolveEffectiveNotifyCooldownMs(hyperOs3CompatActive = false, notifyCountLastMin = 0)
        )
        // Compat path uses controlled step interval below budget ceiling
        assertEquals(
            HyperIslandNotifier.HYPEROS3_COMPAT_STEP_INTERVAL_MS,
            HyperIslandNotifier.resolveEffectiveNotifyCooldownMs(
                hyperOs3CompatActive = true,
                notifyCountLastMin = HyperIslandNotifier.HYPEROS3_COMPAT_MAX_NOTIFIES_PER_MIN - 1
            )
        )
        // Compat path backs off to MIN_NOTIFY_INTERVAL_MS at or above anti-throttle ceiling
        assertEquals(
            HyperIslandNotifier.MIN_NOTIFY_INTERVAL_MS,
            HyperIslandNotifier.resolveEffectiveNotifyCooldownMs(
                hyperOs3CompatActive = true,
                notifyCountLastMin = HyperIslandNotifier.HYPEROS3_COMPAT_MAX_NOTIFIES_PER_MIN
            )
        )
    }
}
