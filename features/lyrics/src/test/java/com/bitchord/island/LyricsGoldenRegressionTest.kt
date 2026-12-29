package com.bitchord.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Golden Regression Test Suite per la pipeline testi word-synced,
 * scheduling/refill Focus Island 7901, pause strumentali e auto-offset LRU.
 */
class LyricsGoldenRegressionTest {

    @Before
    fun setUp() {
        LyricsOffsetStore.resetForTests()
        SharedMonotonicTrackLatch.reset("golden_setup", 0L)
    }

    // -------------------------------------------------------------------------
    // GOLDEN CASE 1: Strofa densa 10+ parole su 2 righe
    // Verifica monotonicità timestamp/indici e copertura 100% parole/pixel.
    // -------------------------------------------------------------------------

    @Test
    fun golden1_denseTwelveWordTwoRowLine_monotonicTimestampsAnd100PercentCoverage() {
        val lineStartMs = 12_000L
        val rowWidth = 312

        val rawWords = (0 until 12).map { i ->
            val s = lineStartMs + i * 210L
            LyricWord(
                text = "word$i ",
                startMs = s,
                endMs = s + 190L
            )
        }
        val normalizedWords = normalizeWordTimings(rawWords, lineEndMs = lineStartMs + 12 * 210L)
        assertEquals("Tutte e 12 le parole devono essere preservate", 12, normalizedWords.size)
        for (i in 1 until normalizedWords.size) {
            assertTrue(
                "startMs deve essere monotono crescente tra parola ${i - 1} e $i",
                normalizedWords[i].startMs >= normalizedWords[i - 1].startMs
            )
            assertTrue(
                "Ogni parola deve avere endMs > startMs",
                normalizedWords[i].endMs > normalizedWords[i].startMs
            )
        }

        // 6 parole su riga 0, 6 parole su riga 1
        val segWidth = rowWidth / 6
        val row0Raw = (0 until 6).map { i ->
            val w = normalizedWords[i]
            LyricIslandBitmapRenderer.PixelSegment(
                x0 = i * segWidth,
                x1 = if (i == 5) rowWidth else (i + 1) * segWidth,
                startMs = w.startMs,
                endMs = w.endMs,
                isHeld = false
            )
        }
        val row1Raw = (6 until 12).map { i ->
            val localIdx = i - 6
            val w = normalizedWords[i]
            LyricIslandBitmapRenderer.PixelSegment(
                x0 = localIdx * segWidth,
                x1 = if (localIdx == 5) rowWidth else (localIdx + 1) * segWidth,
                startMs = w.startMs,
                endMs = w.endMs,
                isHeld = false
            )
        }

        val row0 = LyricIslandBitmapRenderer.coalesceRowSegmentsForXmlGrid(row0Raw, lineStartMs, rowWidth)
        val row1 = LyricIslandBitmapRenderer.coalesceRowSegmentsForXmlGrid(row1Raw, lineStartMs, rowWidth)

        // Copertura 100% pixel senza buchi su entrambe le righe
        listOf(row0, row1).forEachIndexed { rowIdx, slices ->
            assertTrue("Riga $rowIdx deve produrre almeno 1 slice", slices.isNotEmpty())
            assertEquals("Riga $rowIdx deve partire da x=0", 0, slices.first().x0)
            assertEquals("Riga $rowIdx deve finire a rowWidth", rowWidth, slices.last().x1)
            var coveredPx = 0
            for (i in slices.indices) {
                coveredPx += (slices[i].x1 - slices[i].x0)
                if (i > 0) {
                    assertEquals("Riga $rowIdx: nessun buco tra slice ${i - 1} e $i", slices[i - 1].x1, slices[i].x0)
                    assertTrue("Riga $rowIdx: startMs monotono", slices[i].startMs >= slices[i - 1].startMs)
                }
            }
            assertEquals("Riga $rowIdx deve coprire il 100% della larghezza", rowWidth, coveredPx)
        }

        // Scheduling su tutte le slice row0 + row1: monotonicità stretta dei delay
        // (con refill automatico se una barriera dim scatta per saturazione finestra)
        val allSlices = row0 + row1
        val lineEndMs = allSlices.last().endMs
        val maxReachable = minOf(
            HyperIslandNotifier.PRE_SCHEDULE_WINDOW_MS,
            LyricSweepLayoutRegistry.MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS
        )

        var stageBasePosMs = lineStartMs
        var stageLastEndOffsetMs = 0L
        val absoluteDelaysMs = mutableListOf<Long>()
        val absoluteEndsMs = mutableListOf<Long>()
        var row0LastAbsEndMs = 0L
        var row1FirstAbsStartMs = Long.MAX_VALUE

        for (idx in allSlices.indices) {
            val s = allSlices[idx]
            val nextStart = if (idx + 1 < allSlices.size) allSlices[idx + 1].startMs else lineEndMs
            val durMs = (s.endMs - s.startMs).coerceAtLeast(150L)

            var delayMs = (s.startMs - stageBasePosMs).coerceAtLeast(0L)
            var sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                delayMs = delayMs,
                durMs = durMs,
                minDelayMs = if (idx == 0) 0L else stageLastEndOffsetMs,
                rawTargetEndOffsetMs = nextStart - stageBasePosMs,
                rawLineEndOffsetMs = lineEndMs - stageBasePosMs,
                isHeld = s.isHeld,
                maxDelayMs = maxReachable,
                isLastSlice = idx == allSlices.lastIndex
            )

            if (!sel.isSchedulable) {
                // Simula refill sullo stage successivo ancorato prima della slice dim
                val refillPosMs = HyperIslandNotifier.computeEarlyRefillWakeupFromStage(
                    effectiveLyricPosMs = stageBasePosMs,
                    firstDimSliceStartMs = s.startMs,
                    lastScheduledSliceEndMs = stageBasePosMs + stageLastEndOffsetMs
                )
                assertTrue("Refill wakeup deve essere finito per slice $idx", refillPosMs < Long.MAX_VALUE)
                stageBasePosMs = refillPosMs
                stageLastEndOffsetMs = 0L
                delayMs = (s.startMs - stageBasePosMs).coerceAtLeast(0L)
                sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                    delayMs = delayMs,
                    durMs = durMs,
                    minDelayMs = 0L,
                    rawTargetEndOffsetMs = nextStart - stageBasePosMs,
                    rawLineEndOffsetMs = lineEndMs - stageBasePosMs,
                    isHeld = s.isHeld,
                    maxDelayMs = maxReachable,
                    isLastSlice = idx == allSlices.lastIndex
                )
            }

            assertTrue("Slice $idx deve essere schedulabile", sel.isSchedulable)
            val absStart = stageBasePosMs + sel.chosenDelayMs
            val absEnd = absStart + sel.chosenDurMs
            absoluteDelaysMs.add(absStart)
            absoluteEndsMs.add(absEnd)
            stageLastEndOffsetMs = maxOf(stageLastEndOffsetMs, sel.chosenDelayMs + sel.chosenDurMs)
            if (idx < row0.size) {
                row0LastAbsEndMs = maxOf(row0LastAbsEndMs, absEnd)
            } else if (row1FirstAbsStartMs == Long.MAX_VALUE) {
                row1FirstAbsStartMs = absStart
            }
        }

        assertEquals("Tutte le slice di row0+row1 devono essere coperte", allSlices.size, absoluteDelaysMs.size)
        for (i in 1 until absoluteDelaysMs.size) {
            assertTrue(
                "Timestamp assoluti delle slice devono essere monotoni crescenti: idx=$i prev=${absoluteDelaysMs[i - 1]} curr=${absoluteDelaysMs[i]}",
                absoluteDelaysMs[i] > absoluteDelaysMs[i - 1]
            )
        }
        assertTrue(
            "Riga 1 non deve mai partire prima della fine di riga 0 (tolleranza ${LyricSweepLayoutRegistry.NON_LAST_SLICE_OVERLAP_TOLERANCE_MS}ms)",
            row1FirstAbsStartMs >= row0LastAbsEndMs - LyricSweepLayoutRegistry.NON_LAST_SLICE_OVERLAP_TOLERANCE_MS
        )
    }

    // -------------------------------------------------------------------------
    // GOLDEN CASE 2: Due strofe sovrapposte (prev.endMs > next.startMs)
    // Risoluzione deterministica senza regressioni o salti.
    // -------------------------------------------------------------------------

    @Test
    fun golden2_overlappingVerses_deterministicResolutionWithoutRegressionsOrSkips() {
        val line0 = LyricLine(
            startMs = 10_000L,
            endMs = 15_000L,
            fullText = "Prima strofa che sfuma lunga",
            words = listOf(
                LyricWord("Prima ", 10_000L, 12_000L),
                LyricWord("strofa ", 12_000L, 13_500L),
                LyricWord("lunga", 13_500L, 15_000L)
            ),
            vocalRole = VocalRole.PRIMARY
        )
        val bgOfLine0 = LyricLine(
            startMs = 11_500L,
            endMs = 14_800L,
            fullText = "yeah oh",
            words = emptyList(),
            vocalRole = VocalRole.SECONDARY
        )
        // Sovrapposizione reale: line0.endMs (15_000) > line1.startMs (13_500)
        val line1 = LyricLine(
            startMs = 13_500L,
            endMs = 18_000L,
            fullText = "Seconda strofa entra subito",
            words = listOf(
                LyricWord("Seconda ", 13_500L, 15_200L),
                LyricWord("strofa ", 15_200L, 16_600L),
                LyricWord("subito", 16_600L, 18_000L)
            ),
            vocalRole = VocalRole.PRIMARY
        )
        val lines = listOf(line0, bgOfLine0, line1)

        val trackKey = "golden_overlap_track"
        SharedMonotonicTrackLatch.reset(trackKey, 0L)

        // Prima della sovrapposizione: line0 + bgOfLine0 attivi
        val beforeOverlap = resolveActiveVocalFrame(lines, 12_500L)
        assertEquals(0, beforeOverlap.anchorIndex)
        assertEquals(line0.fullText, beforeOverlap.primary?.fullText)
        assertEquals(bgOfLine0.fullText, beforeOverlap.background?.fullText)
        val latchedBefore = SharedMonotonicTrackLatch.latchLineIndex(trackKey, beforeOverlap.anchorIndex, lines.size)
        assertEquals(0, latchedBefore)

        // 1ms prima dell'ingresso di line1: ancora line0
        val justBefore = resolveActiveVocalFrame(lines, 13_499L)
        assertEquals(0, justBefore.anchorIndex)
        assertEquals(line0.fullText, justBefore.primary?.fullText)

        // All'ingresso esatto di line1 (13_500ms) e durante tutta la zona sovrapposta (13_500..15_000):
        // deve vincere immediatamente line1, scartare bgOfLine0 (startMs < line1.startMs) e non regredire mai
        val probePoints = listOf(13_500L, 13_800L, 14_500L, 15_000L, 16_500L, 17_900L)
        var prevLatched = latchedBefore
        for (pos in probePoints) {
            val frame = resolveActiveVocalFrame(lines, pos)
            assertEquals("A ${pos}ms deve essere attiva line1 (index 2)", 2, frame.anchorIndex)
            assertEquals(line1.fullText, frame.primary?.fullText)
            assertNull("A ${pos}ms la voce SECONDARY della strofa precedente deve essere troncata", frame.background)
            val latched = SharedMonotonicTrackLatch.latchLineIndex(trackKey, frame.anchorIndex, lines.size)
            assertTrue("Nessuna regressione d'indice a ${pos}ms: prev=$prevLatched curr=$latched", latched >= prevLatched)
            prevLatched = latched
        }
    }

    // -------------------------------------------------------------------------
    // GOLDEN CASE 3: Coda lunga finale oltre PRE_SCHEDULE_WINDOW_MS (4.5 s)
    // Refill garantito prima che la prima slice dim entri in riproduzione.
    // -------------------------------------------------------------------------

    @Test
    fun golden3_longTailBeyondPreScheduleWindow_guaranteesRefillAndCompletesLine() {
        val lineStartMs = 50_000L
        val lineEndMs = 57_600L
        val windowMs = HyperIslandNotifier.PRE_SCHEDULE_WINDOW_MS
        assertEquals(4_500L, windowMs)

        val maxReachable = minOf(windowMs, LyricSweepLayoutRegistry.MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS)

        // Strofa di 7.6 s con coda finale ben oltre i 4.5 s
        val slices = listOf(
            LyricIslandBitmapRenderer.PixelSegment(0, 100, 50_000L, 51_200L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(100, 200, 51_250L, 52_500L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(200, 300, 52_550L, 53_800L, isHeld = false),
            // Oltre 4.5 s dall'inizio riga: richiedono refill
            LyricIslandBitmapRenderer.PixelSegment(0, 150, 54_700L, 56_000L, isHeld = false),
            LyricIslandBitmapRenderer.PixelSegment(150, 300, 56_050L, 57_600L, isHeld = true)
        )

        // Stage 1 a t = 50_000 ms
        var lastEndOffsetMs = 0L
        var firstDimStartMs = Long.MAX_VALUE
        var lastScheduledEndMs = lineStartMs
        var scheduledCountStage1 = 0

        for (i in slices.indices) {
            val s = slices[i]
            val delayMs = (s.startMs - lineStartMs).coerceAtLeast(0L)
            val durMs = (s.endMs - s.startMs).coerceAtLeast(150L)
            val nextStart = if (i + 1 < slices.size) slices[i + 1].startMs else lineEndMs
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
            if (sel.isSchedulable && firstDimStartMs == Long.MAX_VALUE) {
                scheduledCountStage1++
                lastEndOffsetMs = maxOf(lastEndOffsetMs, sel.chosenDelayMs + sel.chosenDurMs)
                lastScheduledEndMs = lineStartMs + lastEndOffsetMs
            } else if (firstDimStartMs == Long.MAX_VALUE) {
                firstDimStartMs = s.startMs
            }
        }

        assertEquals("Le prime 3 slice rientrano nello stage 1", 3, scheduledCountStage1)
        assertEquals("La quarta slice (+4700ms > 4500ms) apre la barriera dim", 54_700L, firstDimStartMs)

        // Calcolo wakeup refill garantito
        val refillWakeupMs = HyperIslandNotifier.computeEarlyRefillWakeupFromStage(
            effectiveLyricPosMs = lineStartMs,
            firstDimSliceStartMs = firstDimStartMs,
            lastScheduledSliceEndMs = lastScheduledEndMs
        )
        assertTrue("Wakeup refill deve essere finito", refillWakeupMs < Long.MAX_VALUE)
        assertTrue(
            "Wakeup refill deve scattare prima di firstDim - 150ms (wakeup=$refillWakeupMs, firstDim=$firstDimStartMs)",
            refillWakeupMs <= firstDimStartMs - 150L
        )
        assertEquals(
            "Cooldown del refill deve usare SLICE_REFILL_COOLDOWN_MS",
            HyperIslandNotifier.SLICE_REFILL_COOLDOWN_MS,
            HyperIslandNotifier.resolveCooldownForPublish(
                effectiveCooldownMs = HyperIslandNotifier.MIN_NOTIFY_INTERVAL_MS,
                isSliceRefill = true,
                bypassCooldown = false
            )
        )

        // Stage 2 al wakeup refill: tutte le slice rimanenti della coda lunga diventano schedulabili
        val remaining = slices.drop(scheduledCountStage1)
        var stage2LastEnd = 0L
        for (i in remaining.indices) {
            val s = remaining[i]
            val delayMs = (s.startMs - refillWakeupMs).coerceAtLeast(0L)
            val durMs = (s.endMs - s.startMs).coerceAtLeast(150L)
            val nextStart = if (i + 1 < remaining.size) remaining[i + 1].startMs else lineEndMs
            val sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                delayMs = delayMs,
                durMs = durMs,
                minDelayMs = if (i == 0) 0L else stage2LastEnd,
                rawTargetEndOffsetMs = nextStart - refillWakeupMs,
                rawLineEndOffsetMs = lineEndMs - refillWakeupMs,
                isHeld = s.isHeld,
                maxDelayMs = maxReachable,
                isLastSlice = i == remaining.lastIndex
            )
            assertTrue("Stage 2 slice $i della coda finale deve essere schedulabile", sel.isSchedulable)
            stage2LastEnd = maxOf(stage2LastEnd, sel.chosenDelayMs + sel.chosenDurMs)
        }
    }

    // -------------------------------------------------------------------------
    // GOLDEN CASE 4: Pausa strumentale >= 4 s (GAP_DOTS + nessuna falsa attivazione)
    // -------------------------------------------------------------------------

    @Test
    fun golden4_instrumentalPauseAtLeast4s_triggersGapDotsWithoutFalseActivation() {
        val line0 = LyricLine(10_000L, 13_000L, "Fine prima strofa", emptyList())
        // Gap strumentale di 5.0 s (>= 4.0 s) tra 13_000 e 18_000
        val line1 = LyricLine(18_000L, 21_000L, "Ripresa dopo pausa", emptyList())
        // Gap breve di 2.0 s (< 4.0 s) tra 21_000 e 23_000
        val line2 = LyricLine(23_000L, 26_000L, "Strofa ravvicinata", emptyList())
        val lines = listOf(line0, line1, line2)

        val interludeTailHoldMs = 450L
        val gapDotsThresholdMs = 3_500L
        val gapDotsText = "•  •  •"

        fun isInGapDots(posMs: Long, isPlaying: Boolean = true): Boolean {
            if (!isPlaying) return false
            val frame = resolveActiveVocalFrame(lines, posMs)
            val idx = frame.anchorIndex
            if (frame.hasOverlap || frame.isOnlySecondaryOrDuet || idx !in lines.indices || idx + 1 >= lines.size) {
                return false
            }
            val curr = lines[idx]
            val next = lines[idx + 1]
            val tailEndMs = maxOf(curr.endMs, curr.words.maxOfOrNull { it.endMs } ?: curr.endMs)
            val breakStartMs = minOf(tailEndMs + interludeTailHoldMs, next.startMs - 80L)
            return (next.startMs - curr.endMs) >= gapDotsThresholdMs &&
                posMs >= breakStartMs &&
                posMs < next.startMs - 80L
        }

        // Durante line0 e nel tail hold (< 13_450ms): nessuna falsa attivazione GAP_DOTS
        assertFalse(isInGapDots(11_500L))
        assertFalse(isInGapDots(13_200L))

        // Dentro la pausa strumentale di 5s (13_450 .. 17_919): GAP_DOTS attivo e line1 NON ancora attivata
        for (pos in listOf(13_500L, 15_500L, 17_500L)) {
            assertTrue("A ${pos}ms GAP_DOTS deve essere attivo", isInGapDots(pos))
            val frame = resolveActiveVocalFrame(lines, pos)
            assertEquals("Nessuna falsa attivazione anticipata di line1 a ${pos}ms", 0, frame.anchorIndex)
            assertEquals(line1.fullText, frame.nextLine?.fullText)
        }

        // In pausa riproduzione: GAP_DOTS mai attivo
        assertFalse(isInGapDots(15_500L, isPlaying = false))

        // 50ms prima di line1 e all'inizio di line1: uscita pulita da GAP_DOTS
        assertFalse(isInGapDots(17_950L))
        assertFalse(isInGapDots(18_000L))
        assertEquals(1, resolveActiveVocalFrame(lines, 18_000L).anchorIndex)

        // Gap corto di 2.0s tra line1 (21_000) e line2 (23_000): MAI GAP_DOTS
        for (pos in listOf(21_000L, 21_500L, 22_000L, 22_800L)) {
            assertFalse("Gap di 2s non deve mai attivare GAP_DOTS a ${pos}ms", isInGapDots(pos))
        }

        // Verifica che AutoLyricsAutoPolicy gestisca correttamente il testo GAP_DOTS
        val gapState = AutoLyricsState(
            trackKey = "artist|title",
            lineIndex = 0,
            title = "Song",
            artist = "Artist",
            durationMs = 180_000L,
            positionMs = 15_500L,
            isPlaying = true,
            prev2 = "",
            prev1 = line0.fullText,
            curr = gapDotsText,
            next1 = line1.fullText,
            next2 = line2.fullText,
            cover = null,
            palette = CoverPalette()
        )
        val formatted = AutoLyricsAutoPolicy.formatWidgetLines(gapState)
        assertFalse(formatted.isIdle)
        assertEquals(gapDotsText, formatted.activeLine)
        assertEquals(line1.fullText, formatted.nextLine1)
    }

    // -------------------------------------------------------------------------
    // AUTO-OFFSET STORE: priorità (trackKey > provider > 0 ms), clamp, LRU 200, reset
    // -------------------------------------------------------------------------

    @Test
    fun offsetTable_priorityTrackOverProviderOverDefaultAndClamping() {
        val table = LyricsOffsetTable(maxTracks = 200)
        val trackA = LyricsOffsetTable.normalizeTrackKey("Artist A", "Track A")
        val trackB = LyricsOffsetTable.normalizeTrackKey("Artist B", "Track B")

        // Default = 0 ms
        assertEquals(0L, table.resolveOffset(trackA, LyricsSource.LRCLIB))
        assertEquals(LyricsOffsetOrigin.DEFAULT, table.resolveOffsetDetail(trackA, LyricsSource.LRCLIB).origin)

        // Provider offset per LRCLIB vs TTML
        table.setProviderOffset(LyricsSource.LRCLIB, 320L)
        table.setProviderOffset(LyricsSource.TTML, -180L)
        assertEquals(320L, table.resolveOffset(trackA, LyricsSource.LRCLIB))
        assertEquals(LyricsOffsetOrigin.PROVIDER, table.resolveOffsetDetail(trackA, LyricsSource.LRCLIB).origin)
        assertEquals(-180L, table.resolveOffset(trackA, LyricsSource.TTML))
        assertEquals(0L, table.resolveOffset(trackA, LyricsSource.MUSIXMATCH))

        // Track offset ha priorità assoluta sul provider
        table.setTrackOffset(trackA, -450L)
        val detailTrack = table.resolveOffsetDetail(trackA, LyricsSource.LRCLIB)
        assertEquals(-450L, detailTrack.offsetMs)
        assertEquals(LyricsOffsetOrigin.TRACK, detailTrack.origin)
        // Altri brani continuano a risolvere dal provider
        assertEquals(320L, table.resolveOffset(trackB, LyricsSource.LRCLIB))

        // Clamping rigoroso [-5000, +5000]
        assertEquals(5_000L, table.setTrackOffset(trackB, 9_999L))
        assertEquals(-5_000L, table.setProviderOffset(LyricsSource.APPLE_MUSIC, -12_000L))
        assertEquals(5_000L, table.getTrackOffset(trackB))
        assertEquals(-5_000L, table.getProviderOffset(LyricsSource.APPLE_MUSIC))

        // Reset rapido track -> ricade sul provider; reset provider -> ricade a 0 ms
        assertTrue(table.resetTrackOffset(trackA))
        assertEquals(320L, table.resolveOffset(trackA, LyricsSource.LRCLIB))
        assertTrue(table.resetProviderOffset(LyricsSource.LRCLIB))
        assertEquals(0L, table.resolveOffset(trackA, LyricsSource.LRCLIB))

        // Reset totale
        table.resetAll()
        assertEquals(0, table.trackCount())
        assertEquals(0, table.providerCount())
        assertEquals(0L, table.resolveOffset(trackB, LyricsSource.APPLE_MUSIC))
    }

    @Test
    fun offsetTable_lruCap200EvictsLeastRecentlyUsedAndRefreshesOnLookupHit() {
        val table = LyricsOffsetTable(maxTracks = LyricsOffsetTable.MAX_TRACK_ENTRIES)
        assertEquals(200, LyricsOffsetTable.MAX_TRACK_ENTRIES)

        // Inserisce esattamente 200 brani: track_0 (più vecchio) .. track_199 (più recente)
        for (i in 0 until 200) {
            table.setTrackOffset("artist|track_$i", (i * 10L) - 500L)
        }
        assertEquals(200, table.trackCount())

        // Lookup hit su track_0 -> deve aggiornare la recenza di track_0 (ora MRU)
        val hit = table.resolveOffset("artist|track_0", LyricsSource.TTML)
        assertEquals(-500L, hit)

        // Inserisce il 201° brano -> deve rimuovere track_1 (vero LRU), mantenendo track_0
        table.setTrackOffset("artist|track_200", 770L)
        assertEquals(200, table.trackCount())
        assertNotNull("track_0 toccato dal lookup non deve essere stato rimosso", table.getTrackOffset("artist|track_0"))
        assertNull("track_1 (meno usato di recente) deve essere stato rimosso per cap LRU 200", table.getTrackOffset("artist|track_1"))
        assertEquals(770L, table.getTrackOffset("artist|track_200"))

        // Anche LyricsSource.fromRawSource mappa correttamente i provider reali
        assertEquals(LyricsSource.LRCLIB, LyricsSource.fromRawSource("LRCLIB (Word · L1)"))
        assertEquals(LyricsSource.TTML, LyricsSource.fromRawSource("AMLL TTML (Word)"))
        assertEquals(LyricsSource.APPLE_MUSIC, LyricsSource.fromRawSource("Apple Music (Word · Disk)"))
        assertNull(LyricsSource.fromRawSource("   "))
    }
}
