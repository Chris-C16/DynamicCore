package com.bitchord.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class MonotonicTrackLatchAndClockTest {

    @Test
    fun latchTrackMs_advancesMonotonicallyAndClampsNegativeValues() {
        val latch = MonotonicTrackLatch()
        assertEquals("", latch.currentTrackKey)
        assertEquals(0L, latch.highWaterMarkMs)
        assertEquals(-1, latch.lastRenderedLineIndex)
        assertEquals(0f, latch.lastWordProgress, 0.0001f)

        assertEquals(0L, latch.latchTrackMs("track1", -500L))
        assertEquals(500L, latch.latchTrackMs("track1", 500L))
        assertEquals(1_200L, latch.latchTrackMs("track1", 1_200L))
        assertEquals(2_000L, latch.latchTrackMs("track1", 2_000L))
        assertEquals(2_000L, latch.highWaterMarkMs)
    }

    @Test
    fun latchTrackMs_blocksBackwardJitterUpToThresholdAndAllowsConfirmedBackwardSeek() {
        val latch = MonotonicTrackLatch(backwardSeekResetThresholdMs = 1_500L)
        assertEquals(10_000L, latch.latchTrackMs("trackA", 10_000L))
        assertEquals(3, latch.latchLineIndex("trackA", 3, linesCount = 10))
        assertEquals(0.75f, latch.latchWordProgress("trackA", "l3", "s1", 0.75f), 0.0001f)

        // Micro-jitter (-100ms) and exact threshold boundary (-1500ms) remain blocked
        assertEquals(10_000L, latch.latchTrackMs("trackA", 9_900L))
        assertEquals(10_000L, latch.latchTrackMs("trackA", 8_500L))
        assertEquals(3, latch.lastRenderedLineIndex)
        assertEquals(0.75f, latch.lastWordProgress, 0.0001f)

        // 1ms beyond threshold (-1501ms): confirmed backward seek resets latch completely
        assertEquals(8_499L, latch.latchTrackMs("trackA", 8_499L))
        assertEquals(8_499L, latch.highWaterMarkMs)
        assertEquals(-1, latch.lastRenderedLineIndex)
        assertEquals(0f, latch.lastWordProgress, 0.0001f)
    }

    @Test
    fun latchTrackMs_explicitSeekResetsEvenForSmallBackwardOrForwardJump() {
        val latch = MonotonicTrackLatch()
        latch.latchTrackMs("trackA", 20_000L)
        latch.latchLineIndex("trackA", 5, linesCount = 12)
        latch.latchWordProgress("trackA", "l5", "s0", 0.9f)

        // Small backward seek with explicitSeek = true bypasses threshold
        val afterSmallBack = latch.latchTrackMs("trackA", 19_700L, explicitSeek = true)
        assertEquals(19_700L, afterSmallBack)
        assertEquals(-1, latch.lastRenderedLineIndex)
        assertEquals(0f, latch.lastWordProgress, 0.0001f)

        // Large forward seek with explicitSeek = true bypasses forward spike filter immediately
        val afterBigForward = latch.latchTrackMs("trackA", 45_000L, explicitSeek = true)
        assertEquals(45_000L, afterBigForward)
        assertEquals(45_000L, latch.highWaterMarkMs)
    }

    @Test
    fun latchTrackMs_filtersIsolatedForwardSpikeAndAcceptsConfirmedSpike() {
        val latch = MonotonicTrackLatch()
        assertEquals(5_000L, latch.latchTrackMs("trackA", 5_000L))

        // Isolated forward spike (> 1200ms): held back on first tick
        assertEquals(5_000L, latch.latchTrackMs("trackA", 9_000L))
        assertEquals(5_000L, latch.highWaterMarkMs)

        // Next tick returns to normal progression -> spike discarded
        assertEquals(5_250L, latch.latchTrackMs("trackA", 5_250L))
        assertEquals(5_250L, latch.highWaterMarkMs)

        // New forward spike followed by coherent confirmation tick -> promoted
        assertEquals(5_250L, latch.latchTrackMs("trackA", 12_000L))
        assertEquals(12_300L, latch.latchTrackMs("trackA", 12_300L))
        assertEquals(12_300L, latch.highWaterMarkMs)
    }

    @Test
    fun latchTrackMs_trackChangeAndManualResetClearAllState() {
        val latch = MonotonicTrackLatch()
        latch.latchTrackMs("trackA", 30_000L)
        latch.latchLineIndex("trackA", 7, linesCount = 20)
        latch.latchWordProgress("trackA", "l7", "s2", 0.6f)
        // Arm a pending forward spike on trackA
        assertEquals(30_000L, latch.latchTrackMs("trackA", 35_000L))

        // Switch to trackB -> complete reset
        assertEquals(100L, latch.latchTrackMs("trackB", 100L))
        assertEquals("trackB", latch.currentTrackKey)
        assertEquals(100L, latch.highWaterMarkMs)
        assertEquals(-1, latch.lastRenderedLineIndex)
        assertEquals(0f, latch.lastWordProgress, 0.0001f)

        // Manual reset with negative position clamps to 0
        latch.reset("trackC", -42L)
        assertEquals("trackC", latch.currentTrackKey)
        assertEquals(0L, latch.highWaterMarkMs)
        assertEquals(-1, latch.lastRenderedLineIndex)
        assertEquals(0f, latch.lastWordProgress, 0.0001f)
    }

    @Test
    fun latchLineIndex_enforcesMonotonicityHandlesNegativeAndShrinkingLinesCount() {
        val latch = MonotonicTrackLatch()
        latch.reset("trackA", 1_000L)

        // Empty lines returns candidate directly
        assertEquals(-1, latch.latchLineIndex("trackA", -1, linesCount = 0))

        // Normal advance
        assertEquals(2, latch.latchLineIndex("trackA", 2, linesCount = 10))
        latch.latchWordProgress("trackA", "l2", "s0", 0.8f)

        // Backward candidate blocked and word progress preserved
        assertEquals(2, latch.latchLineIndex("trackA", 1, linesCount = 10))
        assertEquals(0.8f, latch.lastWordProgress, 0.0001f)

        // Negative candidate preserves valid lastRenderedLineIndex
        assertEquals(2, latch.latchLineIndex("trackA", -1, linesCount = 10))

        // Advancing line resets word progress
        assertEquals(5, latch.latchLineIndex("trackA", 5, linesCount = 10))
        assertEquals(0f, latch.lastWordProgress, 0.0001f)

        // If linesCount shrinks below lastRenderedLineIndex, clamps safely without IndexOutOfBounds
        assertEquals(3, latch.latchLineIndex("trackA", 2, linesCount = 4))

        // Track change resets line index
        assertEquals(0, latch.latchLineIndex("trackB", 0, linesCount = 10))
        assertEquals("trackB", latch.currentTrackKey)
    }

    @Test
    fun latchWordProgress_monotonicWithinSliceResetsOnNewSliceOrLineAndClampsBounds() {
        val latch = MonotonicTrackLatch()
        latch.reset("trackA", 0L)

        // Out-of-bounds clamped to [0, 1]
        assertEquals(0f, latch.latchWordProgress("trackA", "l0", "s0", -0.5f), 0.0001f)
        assertEquals(0.4f, latch.latchWordProgress("trackA", "l0", "s0", 0.4f), 0.0001f)
        // Regression blocked
        assertEquals(0.4f, latch.latchWordProgress("trackA", "l0", "s0", 0.1f), 0.0001f)
        // Advance beyond 1.0 clamped to 1.0
        assertEquals(1f, latch.latchWordProgress("trackA", "l0", "s0", 1.7f), 0.0001f)

        // New slice resets progress cleanly
        assertEquals(0.15f, latch.latchWordProgress("trackA", "l0", "s1", 0.15f), 0.0001f)
        // New line resets progress cleanly
        assertEquals(0.05f, latch.latchWordProgress("trackA", "l1", "s0", 0.05f), 0.0001f)
        // New track resets progress and line index
        latch.latchLineIndex("trackA", 4, linesCount = 10)
        assertEquals(0.2f, latch.latchWordProgress("trackB", "l0", "s0", 0.2f), 0.0001f)
        assertEquals(-1, latch.lastRenderedLineIndex)
    }

    @Test
    fun latch_isThreadSafeUnderConcurrentUpdates() {
        val latch = MonotonicTrackLatch()
        latch.reset("concurrentTrack", 10_000L)
        val pool = Executors.newFixedThreadPool(4)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(4)
        val failure = AtomicReference<Throwable?>(null)

        try {
            repeat(4) { workerId ->
                pool.submit {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        // All timestamps stay within [10_000..11_000] (< 1500ms backward seek & < 1200ms forward spike)
                        for (step in 1..250) {
                            val pos = 10_000L + (step * 4L)
                            val latched = latch.latchTrackMs("concurrentTrack", pos)
                            assertTrue("Latched position must be >= 10_000L, got $latched", latched >= 10_000L)
                            latch.latchLineIndex("concurrentTrack", step / 10, linesCount = 50)
                            latch.latchWordProgress("concurrentTrack", "l${step / 10}", "s$workerId", (step % 10) / 10f)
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
            assertEquals(11_000L, latch.highWaterMarkMs)
            assertEquals(25, latch.lastRenderedLineIndex)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun resolveClockDrift_classifiesLerpSoftAlignAndHardSeekBoundaries() {
        // |drift| < 25ms -> LERP
        val lerpPos = resolveClockDrift(currentPosMs = 1_000L, incomingPosMs = 1_020L)
        assertEquals(ClockSyncAction.LERP, lerpPos.action)
        assertEquals(1_005L, lerpPos.resolvedPosMs) // 1000 + 20 * 0.25
        assertFalse(lerpPos.resetLineAndFloor)

        val lerpNeg = resolveClockDrift(currentPosMs = 1_000L, incomingPosMs = 980L)
        assertEquals(ClockSyncAction.LERP, lerpNeg.action)
        assertEquals(995L, lerpNeg.resolvedPosMs)
        assertFalse(lerpNeg.resetLineAndFloor)

        // Exact lower boundary 25ms -> SOFT_ALIGN
        val softLow = resolveClockDrift(currentPosMs = 1_000L, incomingPosMs = 1_025L)
        assertEquals(ClockSyncAction.SOFT_ALIGN, softLow.action)
        assertEquals(1_025L, softLow.resolvedPosMs)
        assertFalse(softLow.resetLineAndFloor)

        // Exact upper boundary 120ms -> SOFT_ALIGN
        val softHigh = resolveClockDrift(currentPosMs = 1_000L, incomingPosMs = 880L)
        assertEquals(ClockSyncAction.SOFT_ALIGN, softHigh.action)
        assertEquals(880L, softHigh.resolvedPosMs)
        assertFalse(softHigh.resetLineAndFloor)

        // |drift| > 120ms -> HARD_SEEK
        val hardFwd = resolveClockDrift(currentPosMs = 1_000L, incomingPosMs = 1_121L)
        assertEquals(ClockSyncAction.HARD_SEEK, hardFwd.action)
        assertEquals(1_121L, hardFwd.resolvedPosMs)
        assertTrue(hardFwd.resetLineAndFloor)

        val hardBack = resolveClockDrift(currentPosMs = 1_000L, incomingPosMs = 500L)
        assertEquals(ClockSyncAction.HARD_SEEK, hardBack.action)
        assertEquals(500L, hardBack.resolvedPosMs)
        assertTrue(hardBack.resetLineAndFloor)
    }

    @Test
    fun resolveMonotonicLineIndex_preventsBackwardBounceWhilePlayingAndAllowsExplicitSeek() {
        val lines = listOf(
            LyricLine(1_000L, 3_000L, "One", emptyList()),
            LyricLine(3_500L, 6_000L, "Two", emptyList()),
            LyricLine(6_500L, 9_000L, "Three", emptyList())
        )

        assertEquals(-1, resolveMonotonicLineIndex(emptyList(), 2_000L, -1, isPlaying = true))
        assertEquals(1, resolveMonotonicLineIndex(lines, 4_000L, lastLineIndex = 0, isPlaying = true))
        // Playing with backward clock jitter: stays locked at line 1
        assertEquals(1, resolveMonotonicLineIndex(lines, 2_000L, lastLineIndex = 1, isPlaying = true, allowBackward = false))
        // Playing with allowBackward = true (confirmed seek): jumps back to line 0
        assertEquals(0, resolveMonotonicLineIndex(lines, 2_000L, lastLineIndex = 1, isPlaying = true, allowBackward = true))
        // Paused: jumps back to line 0
        assertEquals(0, resolveMonotonicLineIndex(lines, 2_000L, lastLineIndex = 1, isPlaying = false))
    }
}
