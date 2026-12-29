package com.bitchord.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SweepSchedulingAndRefillTest {

    @Test
    fun fastTenWordTwoRowLine_isStrictlyMonotonicAndRow1NeverStartsBeforeRow0() {
        val lineStartMs = 10_000L
        val rowWidth = 300

        // 10 parole rapide (~220 ms ciascuna) su 2 righe: 5 su row0, 5 su row1
        val rawRow0 = (0 until 5).map { i ->
            val s = lineStartMs + i * 220L
            LyricIslandBitmapRenderer.PixelSegment(
                x0 = i * 60,
                x1 = (i + 1) * 60,
                startMs = s,
                endMs = s + 200L,
                isHeld = false
            )
        }
        val rawRow1 = (0 until 5).map { i ->
            val s = lineStartMs + (5 + i) * 220L
            LyricIslandBitmapRenderer.PixelSegment(
                x0 = i * 60,
                x1 = (i + 1) * 60,
                startMs = s,
                endMs = s + 200L,
                isHeld = false
            )
        }

        val row0 = LyricIslandBitmapRenderer.coalesceRowSegmentsForXmlGrid(rawRow0, lineStartMs, rowWidth)
        val row1 = LyricIslandBitmapRenderer.coalesceRowSegmentsForXmlGrid(rawRow1, lineStartMs, rowWidth)

        assertTrue("row0 deve essere accorpata in meno di 5 slice", row0.size in 1..3)
        assertTrue("row1 deve essere accorpata in meno di 5 slice", row1.size in 1..3)

        val allSlices = row0 + row1
        val lineEndMs = allSlices.last().endMs
        val effectivePosMs = lineStartMs
        val maxReachable = LyricSweepLayoutRegistry.MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS

        var lastEndOffsetMs = 0L
        var barrierReached = false
        val scheduledDelaysRow0 = mutableListOf<Long>()
        val scheduledEndsRow0 = mutableListOf<Long>()
        val scheduledDelaysRow1 = mutableListOf<Long>()
        val allScheduled = mutableListOf<LyricSweepLayoutRegistry.ScheduledSlice>()

        for (idx in allSlices.indices) {
            val slice = allSlices[idx]
            val isRow0 = idx < row0.size
            val nextStartBound = if (idx + 1 < allSlices.size) allSlices[idx + 1].startMs else lineEndMs
            val futureDelay = (slice.startMs - effectivePosMs).coerceAtLeast(0L)
            val durMs = (slice.endMs - slice.startMs).coerceAtLeast(150L)

            if (idx == 0) {
                val sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                    delayMs = 0L,
                    durMs = durMs,
                    minDelayMs = 0L,
                    rawTargetEndOffsetMs = nextStartBound - effectivePosMs,
                    rawLineEndOffsetMs = lineEndMs - effectivePosMs,
                    isHeld = slice.isHeld,
                    maxDelayMs = maxReachable,
                    isLastSlice = idx == allSlices.lastIndex
                )
                assertTrue(sel.isSchedulable)
                lastEndOffsetMs = sel.chosenDelayMs + sel.chosenDurMs
                allScheduled.add(sel)
                scheduledDelaysRow0.add(sel.chosenDelayMs)
                scheduledEndsRow0.add(lastEndOffsetMs)
            } else {
                val canSchedule = !barrierReached &&
                    futureDelay <= maxReachable &&
                    LyricSweepLayoutRegistry.canScheduleAfter(futureDelay, lastEndOffsetMs, maxReachable)
                if (!canSchedule) {
                    barrierReached = true
                    continue
                }
                val sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                    delayMs = futureDelay,
                    durMs = durMs,
                    minDelayMs = lastEndOffsetMs,
                    rawTargetEndOffsetMs = nextStartBound - effectivePosMs,
                    rawLineEndOffsetMs = lineEndMs - effectivePosMs,
                    isHeld = slice.isHeld,
                    maxDelayMs = maxReachable,
                    isLastSlice = idx == allSlices.lastIndex
                )
                if (!sel.isSchedulable) {
                    barrierReached = true
                    continue
                }
                val endOffset = sel.chosenDelayMs + sel.chosenDurMs
                lastEndOffsetMs = maxOf(lastEndOffsetMs, endOffset)
                allScheduled.add(sel)
                if (isRow0) {
                    scheduledDelaysRow0.add(sel.chosenDelayMs)
                    scheduledEndsRow0.add(endOffset)
                } else {
                    scheduledDelaysRow1.add(sel.chosenDelayMs)
                }
            }
        }

        // Invariante 1: delay strettamente monotoni (0 contemporaneità) e zero sovrapposizioni oltre tolleranza
        assertTrue("Almeno 2 slice devono essere schedulate", allScheduled.size >= 2)
        for (i in 1 until allScheduled.size) {
            val prev = allScheduled[i - 1]
            val curr = allScheduled[i]
            assertTrue(
                "chosenDelayMs deve crescere strettamente: prev=${prev.chosenDelayMs}, curr=${curr.chosenDelayMs}",
                curr.chosenDelayMs > prev.chosenDelayMs
            )
            val prevEnd = prev.chosenDelayMs + prev.chosenDurMs
            assertTrue(
                "Nessuna sovrapposizione oltre 35ms: prevEnd=$prevEnd, currDelay=${curr.chosenDelayMs}",
                curr.chosenDelayMs >= prevEnd - LyricSweepLayoutRegistry.NON_LAST_SLICE_OVERLAP_TOLERANCE_MS
            )
        }

        // row1 non parte mai prima della fine di row0
        if (scheduledDelaysRow1.isNotEmpty()) {
            val row0LastEnd = scheduledEndsRow0.max()
            val row1FirstDelay = scheduledDelaysRow1.first()
            assertTrue(
                "row1 non deve mai partire prima che row0 sia finita: row0LastEnd=$row0LastEnd, row1FirstDelay=$row1FirstDelay",
                row1FirstDelay >= row0LastEnd - LyricSweepLayoutRegistry.NON_LAST_SLICE_OVERLAP_TOLERANCE_MS
            )
        }
    }

    @Test
    fun coalescedRowSlices_cover100PercentWidthWithoutGapsAndRespectHeldAndPauses() {
        val lineStartMs = 5_000L
        val rowWidth = 306

        // Parole con: rapida+rapida, pausa vocale > 180ms, parola held, rapida+rapida
        val input = listOf(
            LyricIslandBitmapRenderer.PixelSegment(0, 50, 5_000L, 5_180L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(50, 105, 5_200L, 5_380L, isHeld = false),
            // Pausa vocale di 300ms (> 180ms): non deve fondersi con la precedente
            LyricIslandBitmapRenderer.PixelSegment(105, 160, 5_680L, 5_850L, isHeld = false),
            // Parola held: deve restare dedicata
            LyricIslandBitmapRenderer.PixelSegment(160, 225, 5_870L, 6_950L, isHeld = true),
            LyricIslandBitmapRenderer.PixelSegment(225, 265, 7_000L, 7_220L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(265, 306, 7_240L, 7_480L, isHeld = false)
        )

        val result = LyricIslandBitmapRenderer.coalesceRowSegmentsForXmlGrid(input, lineStartMs, rowWidth)

        assertTrue("Deve esserci una slice held dedicata", result.any { it.isHeld })
        assertEquals("Copertura deve iniziare esattamente a pixel 0", 0, result.first().x0)
        assertEquals("Copertura deve terminare esattamente a rowWidth", rowWidth, result.last().x1)

        var totalPx = 0
        for (i in result.indices) {
            val seg = result[i]
            assertTrue("Larghezza slice deve essere > 0", seg.x1 > seg.x0)
            totalPx += (seg.x1 - seg.x0)
            if (i > 0) {
                assertEquals("Nessun buco o sovrapposizione tra slice adiacenti", result[i - 1].x1, seg.x0)
            }
        }
        assertEquals("La somma delle larghezze deve coprire il 100% della riga", rowWidth, totalPx)
    }

    @Test
    fun dimBarrierOrBeyond3800Ms_alwaysGuaranteesValidRefillWakeup() {
        val effectivePosMs = 20_000L
        val maxReachable = LyricSweepLayoutRegistry.MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS

        // Caso A: slice oltre 3800 ms non schedulabile -> barriera dim
        assertFalse(
            LyricSweepLayoutRegistry.canScheduleAfter(
                delayMs = 4_100L,
                minDelayMs = 2_400L,
                maxDelayMs = maxReachable
            )
        )
        val unschedSel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
            delayMs = 4_100L,
            durMs = 600L,
            minDelayMs = 2_400L,
            rawTargetEndOffsetMs = 4_700L,
            rawLineEndOffsetMs = 6_000L,
            maxDelayMs = maxReachable
        )
        assertFalse("Slice oltre 3800ms deve tornare isSchedulable=false", unschedSel.isSchedulable)

        val wakeupA = HyperIslandNotifier.computeEarlyRefillWakeupFromStage(
            effectiveLyricPosMs = effectivePosMs,
            firstDimSliceStartMs = effectivePosMs + 4_100L,
            lastScheduledSliceEndMs = effectivePosMs + 3_500L
        )
        assertTrue("Wakeup deve essere < Long.MAX_VALUE", wakeupA < Long.MAX_VALUE)
        assertEquals(
            "Wakeup deve essere ancorato a min(firstDim, lastScheduledEnd) - SLICE_REFILL_LEAD_MS",
            effectivePosMs + 3_500L - HyperIslandNotifier.SLICE_REFILL_LEAD_MS,
            wakeupA
        )

        // Caso B: slice entro 3800 ms ma bloccata da minDelayMs che ha già saturato 3800 ms
        assertFalse(
            LyricSweepLayoutRegistry.canScheduleAfter(
                delayMs = 3_600L,
                minDelayMs = 3_950L,
                maxDelayMs = maxReachable
            )
        )
        val wakeupB = HyperIslandNotifier.computeEarlyRefillWakeupFromStage(
            effectiveLyricPosMs = effectivePosMs,
            firstDimSliceStartMs = effectivePosMs + 3_600L,
            lastScheduledSliceEndMs = effectivePosMs + 3_950L
        )
        assertTrue("Wakeup su barriera monotonicità deve essere < Long.MAX_VALUE", wakeupB < Long.MAX_VALUE)
        assertEquals(
            effectivePosMs + 3_600L - HyperIslandNotifier.SLICE_REFILL_LEAD_MS,
            wakeupB
        )
    }

    @Test
    fun refillDeferredByCooldown_isNotConsumedAndPublishesOnNextAttempt() {
        val normalCooldown = HyperIslandNotifier.MIN_NOTIFY_INTERVAL_MS
        val refillCooldown = HyperIslandNotifier.resolveCooldownForPublish(
            effectiveCooldownMs = normalCooldown,
            isSliceRefill = true,
            bypassCooldown = false
        )
        assertEquals(
            "Il refill reale deve usare il cooldown ridotto SLICE_REFILL_COOLDOWN_MS",
            HyperIslandNotifier.SLICE_REFILL_COOLDOWN_MS,
            refillCooldown
        )

        // Simulazione dello stato di BitChordListenerService + HyperIslandNotifier
        val sliceWakeup = 23_150L
        var lastTriggeredSliceWakeupMs = Long.MIN_VALUE
        var sliceStageEpoch = 1
        var lastSubmitElapsedMs = 10_000L

        fun tryPublishRefill(nowElapsedMs: Long): Boolean {
            val sliceTriggerDue = sliceWakeup < Long.MAX_VALUE && sliceWakeup != lastTriggeredSliceWakeupMs
            if (!sliceTriggerDue) return false
            val candidateEpoch = sliceStageEpoch + 1
            val reqCooldown = HyperIslandNotifier.resolveCooldownForPublish(
                effectiveCooldownMs = normalCooldown,
                isSliceRefill = true,
                bypassCooldown = false
            )
            val published = (nowElapsedMs - lastSubmitElapsedMs) >= reqCooldown
            if (published) {
                lastSubmitElapsedMs = nowElapsedMs
                lastTriggeredSliceWakeupMs = sliceWakeup
                sliceStageEpoch = candidateEpoch
            }
            return published
        }

        // Tentativo 1 a +300 ms: bloccato dal cooldown di sicurezza 600 ms
        val firstAttempt = tryPublishRefill(nowElapsedMs = 10_300L)
        assertFalse("Primo tentativo entro 600ms deve essere rimandato", firstAttempt)
        assertEquals(
            "lastTriggeredSliceWakeupMs NON deve essere marcato come consumato",
            Long.MIN_VALUE,
            lastTriggeredSliceWakeupMs
        )
        assertEquals("sliceStageEpoch non deve avanzare se non pubblicato", 1, sliceStageEpoch)

        // Tentativo 2 a +650 ms: supera i 600 ms e pubblica il refill
        val secondAttempt = tryPublishRefill(nowElapsedMs = 10_650L)
        assertTrue("Secondo tentativo oltre 600ms deve pubblicare", secondAttempt)
        assertEquals("lastTriggeredSliceWakeupMs deve ora essere consumato", sliceWakeup, lastTriggeredSliceWakeupMs)
        assertEquals("sliceStageEpoch deve avanzare a 2", 2, sliceStageEpoch)
    }

    @Test
    fun earlyDimBarrierBefore1800Ms_refillsBeforeFirstDimSliceWithoutSkipping() {
        val effectivePosMs = 30_000L

        // Barriera dim a +1350ms (< MIN_NOTIFY_INTERVAL_MS = 1800ms):
        // il refill DEVE scattare prima di firstDimSliceStartMs - 150ms, mai clampato a +1800ms.
        val firstDimEarly = effectivePosMs + 1_350L
        val lastSchedEndEarly = effectivePosMs + 1_450L
        val wakeupEarly = HyperIslandNotifier.computeEarlyRefillWakeupFromStage(
            effectiveLyricPosMs = effectivePosMs,
            firstDimSliceStartMs = firstDimEarly,
            lastScheduledSliceEndMs = lastSchedEndEarly
        )
        assertTrue(
            "Wakeup deve precedere firstDimSliceStartMs - 150ms: wakeup=$wakeupEarly, limit=${firstDimEarly - 150L}",
            wakeupEarly <= firstDimEarly - 150L
        )
        assertTrue(
            "Wakeup non deve essere clampato a MIN_NOTIFY_INTERVAL_MS (1800ms): wakeup=$wakeupEarly",
            wakeupEarly < effectivePosMs + HyperIslandNotifier.MIN_NOTIFY_INTERVAL_MS
        )
        assertEquals(
            effectivePosMs + 1_350L - HyperIslandNotifier.SLICE_REFILL_LEAD_MS,
            wakeupEarly
        )

        // Barriera dim molto vicina (+900ms): rispetta comunque il floor di sicurezza SLICE_REFILL_COOLDOWN_MS (600ms)
        // restando prima di firstDimSliceStartMs - 150ms (+750ms).
        val firstDimVeryClose = effectivePosMs + 900L
        val wakeupClose = HyperIslandNotifier.computeEarlyRefillWakeupFromStage(
            effectiveLyricPosMs = effectivePosMs,
            firstDimSliceStartMs = firstDimVeryClose,
            lastScheduledSliceEndMs = effectivePosMs + 950L
        )
        assertEquals(effectivePosMs + HyperIslandNotifier.SLICE_REFILL_COOLDOWN_MS, wakeupClose)
        assertTrue("Wakeup deve restare < firstDim - 150ms", wakeupClose <= firstDimVeryClose - 150L)
    }

    @Test
    fun denseTwoRowLine_minimizesDriftAcrossRow0ToRow1WhilePreservingStrictMonotonicity() {
        // Strofa densa su 2 righe (3 slice su row0, 3 slice su row1) con durate reali ~340..400ms
        val lineStartMs = 40_000L
        val slices = listOf(
            LyricIslandBitmapRenderer.PixelSegment(0, 100, 40_000L, 40_380L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(100, 200, 40_400L, 40_750L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(200, 300, 40_770L, 41_120L, isHeld = false),
            // row1
            LyricIslandBitmapRenderer.PixelSegment(0, 100, 41_150L, 41_520L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(100, 200, 41_540L, 41_920L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(200, 300, 41_950L, 42_500L, isHeld = false)
        )
        val lineEndMs = 42_500L
        val maxReachable = LyricSweepLayoutRegistry.MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS

        var lastEndOffsetMs = 0L
        val scheduled = mutableListOf<LyricSweepLayoutRegistry.ScheduledSlice>()

        for (i in slices.indices) {
            val s = slices[i]
            val nextStart = if (i + 1 < slices.size) slices[i + 1].startMs else lineEndMs
            val delayMs = (s.startMs - lineStartMs).coerceAtLeast(0L)
            val durMs = (s.endMs - s.startMs).coerceAtLeast(150L)
            val sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                delayMs = delayMs,
                durMs = durMs,
                minDelayMs = if (i == 0) 0L else lastEndOffsetMs,
                rawTargetEndOffsetMs = nextStart - lineStartMs,
                rawLineEndOffsetMs = lineEndMs - lineStartMs,
                isHeld = s.isHeld,
                maxDelayMs = maxReachable,
                isLastSlice = i == slices.lastIndex
            )
            assertTrue("Slice $i deve restare schedulabile senza barriera dim prematura", sel.isSchedulable)
            scheduled.add(sel)
            lastEndOffsetMs = maxOf(lastEndOffsetMs, sel.chosenDelayMs + sel.chosenDurMs)
        }

        // Monotonicità stretta e zero sovrapposizioni oltre tolleranza
        for (i in 1 until scheduled.size) {
            val prev = scheduled[i - 1]
            val curr = scheduled[i]
            assertTrue(
                "chosenDelayMs deve crescere strettamente: prev=${prev.chosenDelayMs}, curr=${curr.chosenDelayMs}",
                curr.chosenDelayMs > prev.chosenDelayMs
            )
            val prevEnd = prev.chosenDelayMs + prev.chosenDurMs
            assertTrue(
                "Overlap oltre tolleranza 35ms: prevEnd=$prevEnd, currDelay=${curr.chosenDelayMs}",
                curr.chosenDelayMs >= prevEnd - LyricSweepLayoutRegistry.NON_LAST_SLICE_OVERLAP_TOLERANCE_MS
            )
        }

        // Deriva contenuta al passaggio row0 -> row1 (slice index 3, idealStart = 1150ms)
        val row0LastEnd = scheduled[2].chosenDelayMs + scheduled[2].chosenDurMs
        val row1FirstDelay = scheduled[3].chosenDelayMs
        assertTrue(
            "row1 non deve partire prima della fine di row0",
            row1FirstDelay >= row0LastEnd - LyricSweepLayoutRegistry.NON_LAST_SLICE_OVERLAP_TOLERANCE_MS
        )
        val row1DriftMs = row1FirstDelay - (slices[3].startMs - lineStartMs)
        assertTrue(
            "Deriva al passaggio row0->row1 deve restare contenuta (<= 250ms), era ${row1DriftMs}ms",
            row1DriftMs <= 250L
        )

        // Preset rapido d0_t150 usato correttamente per slice iniziale breve
        val shortFirst = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
            delayMs = 0L,
            durMs = 180L,
            minDelayMs = 0L,
            rawTargetEndOffsetMs = 220L,
            rawLineEndOffsetMs = 2_000L,
            isHeld = false,
            isLastSlice = false
        )
        assertEquals(0L, shortFirst.chosenDelayMs)
        assertEquals(150L, shortFirst.chosenDurMs)
    }
}
