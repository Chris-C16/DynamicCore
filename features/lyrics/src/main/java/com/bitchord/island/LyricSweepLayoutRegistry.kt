package com.bitchord.island

import kotlin.math.abs

/**
 * Griglia fine 15 delay x 10 durate (150 preset) + 15 x 5 held (75 preset) per sweep 120fps nativo.
 */
object LyricSweepLayoutRegistry {

    val DELAYS_MS = intArrayOf(0, 150, 300, 500, 700, 950, 1250, 1600, 2000, 2500, 3100, 3800, 4700, 5800, 7200)
    val DURS_MS = intArrayOf(260, 440, 680, 1000, 1400, 1850, 2450, 3300, 4600, 6200)
    val HELD_DURS_MS = intArrayOf(1000, 1400, 1850, 2450, 3300)

    // Guardrail anti-taglio (~20%) sull'ultima slice: anticipo reattività pillola (85 ms) + startOffset layer f3 (52 ms).
    const val PILL_LEAD_GUARD_MS = 85L
    const val FEATHER_F3_START_OFFSET_MS = 52L
    const val LAST_SLICE_TAIL_GUARD_MS = PILL_LEAD_GUARD_MS + FEATHER_F3_START_OFFSET_MS
    // Tolleranza micro-overlap su slice NON finali (< FEATHER_F3_START_OFFSET_MS) per eliminare pause morte tra parole.
    const val NON_LAST_SLICE_OVERLAP_TOLERANCE_MS = 35L
    // Massimo bucket reale in DELAYS_MS raggiungibile entro PRE_SCHEDULE_WINDOW_MS (4_500 ms).
    const val MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS = 3_800L

    private val LAYOUT_GRID: Array<IntArray> = arrayOf(
        intArrayOf(R.layout.island_sweep_slice_d0_t260, R.layout.island_sweep_slice_d0_t440, R.layout.island_sweep_slice_d0_t680, R.layout.island_sweep_slice_d0_t1000, R.layout.island_sweep_slice_d0_t1400, R.layout.island_sweep_slice_d0_t1850, R.layout.island_sweep_slice_d0_t2450, R.layout.island_sweep_slice_d0_t3300, R.layout.island_sweep_slice_d0_t4600, R.layout.island_sweep_slice_d0_t6200),
        intArrayOf(R.layout.island_sweep_slice_d150_t260, R.layout.island_sweep_slice_d150_t440, R.layout.island_sweep_slice_d150_t680, R.layout.island_sweep_slice_d150_t1000, R.layout.island_sweep_slice_d150_t1400, R.layout.island_sweep_slice_d150_t1850, R.layout.island_sweep_slice_d150_t2450, R.layout.island_sweep_slice_d150_t3300, R.layout.island_sweep_slice_d150_t4600, R.layout.island_sweep_slice_d150_t6200),
        intArrayOf(R.layout.island_sweep_slice_d300_t260, R.layout.island_sweep_slice_d300_t440, R.layout.island_sweep_slice_d300_t680, R.layout.island_sweep_slice_d300_t1000, R.layout.island_sweep_slice_d300_t1400, R.layout.island_sweep_slice_d300_t1850, R.layout.island_sweep_slice_d300_t2450, R.layout.island_sweep_slice_d300_t3300, R.layout.island_sweep_slice_d300_t4600, R.layout.island_sweep_slice_d300_t6200),
        intArrayOf(R.layout.island_sweep_slice_d500_t260, R.layout.island_sweep_slice_d500_t440, R.layout.island_sweep_slice_d500_t680, R.layout.island_sweep_slice_d500_t1000, R.layout.island_sweep_slice_d500_t1400, R.layout.island_sweep_slice_d500_t1850, R.layout.island_sweep_slice_d500_t2450, R.layout.island_sweep_slice_d500_t3300, R.layout.island_sweep_slice_d500_t4600, R.layout.island_sweep_slice_d500_t6200),
        intArrayOf(R.layout.island_sweep_slice_d700_t260, R.layout.island_sweep_slice_d700_t440, R.layout.island_sweep_slice_d700_t680, R.layout.island_sweep_slice_d700_t1000, R.layout.island_sweep_slice_d700_t1400, R.layout.island_sweep_slice_d700_t1850, R.layout.island_sweep_slice_d700_t2450, R.layout.island_sweep_slice_d700_t3300, R.layout.island_sweep_slice_d700_t4600, R.layout.island_sweep_slice_d700_t6200),
        intArrayOf(R.layout.island_sweep_slice_d950_t260, R.layout.island_sweep_slice_d950_t440, R.layout.island_sweep_slice_d950_t680, R.layout.island_sweep_slice_d950_t1000, R.layout.island_sweep_slice_d950_t1400, R.layout.island_sweep_slice_d950_t1850, R.layout.island_sweep_slice_d950_t2450, R.layout.island_sweep_slice_d950_t3300, R.layout.island_sweep_slice_d950_t4600, R.layout.island_sweep_slice_d950_t6200),
        intArrayOf(R.layout.island_sweep_slice_d1250_t260, R.layout.island_sweep_slice_d1250_t440, R.layout.island_sweep_slice_d1250_t680, R.layout.island_sweep_slice_d1250_t1000, R.layout.island_sweep_slice_d1250_t1400, R.layout.island_sweep_slice_d1250_t1850, R.layout.island_sweep_slice_d1250_t2450, R.layout.island_sweep_slice_d1250_t3300, R.layout.island_sweep_slice_d1250_t4600, R.layout.island_sweep_slice_d1250_t6200),
        intArrayOf(R.layout.island_sweep_slice_d1600_t260, R.layout.island_sweep_slice_d1600_t440, R.layout.island_sweep_slice_d1600_t680, R.layout.island_sweep_slice_d1600_t1000, R.layout.island_sweep_slice_d1600_t1400, R.layout.island_sweep_slice_d1600_t1850, R.layout.island_sweep_slice_d1600_t2450, R.layout.island_sweep_slice_d1600_t3300, R.layout.island_sweep_slice_d1600_t4600, R.layout.island_sweep_slice_d1600_t6200),
        intArrayOf(R.layout.island_sweep_slice_d2000_t260, R.layout.island_sweep_slice_d2000_t440, R.layout.island_sweep_slice_d2000_t680, R.layout.island_sweep_slice_d2000_t1000, R.layout.island_sweep_slice_d2000_t1400, R.layout.island_sweep_slice_d2000_t1850, R.layout.island_sweep_slice_d2000_t2450, R.layout.island_sweep_slice_d2000_t3300, R.layout.island_sweep_slice_d2000_t4600, R.layout.island_sweep_slice_d2000_t6200),
        intArrayOf(R.layout.island_sweep_slice_d2500_t260, R.layout.island_sweep_slice_d2500_t440, R.layout.island_sweep_slice_d2500_t680, R.layout.island_sweep_slice_d2500_t1000, R.layout.island_sweep_slice_d2500_t1400, R.layout.island_sweep_slice_d2500_t1850, R.layout.island_sweep_slice_d2500_t2450, R.layout.island_sweep_slice_d2500_t3300, R.layout.island_sweep_slice_d2500_t4600, R.layout.island_sweep_slice_d2500_t6200),
        intArrayOf(R.layout.island_sweep_slice_d3100_t260, R.layout.island_sweep_slice_d3100_t440, R.layout.island_sweep_slice_d3100_t680, R.layout.island_sweep_slice_d3100_t1000, R.layout.island_sweep_slice_d3100_t1400, R.layout.island_sweep_slice_d3100_t1850, R.layout.island_sweep_slice_d3100_t2450, R.layout.island_sweep_slice_d3100_t3300, R.layout.island_sweep_slice_d3100_t4600, R.layout.island_sweep_slice_d3100_t6200),
        intArrayOf(R.layout.island_sweep_slice_d3800_t260, R.layout.island_sweep_slice_d3800_t440, R.layout.island_sweep_slice_d3800_t680, R.layout.island_sweep_slice_d3800_t1000, R.layout.island_sweep_slice_d3800_t1400, R.layout.island_sweep_slice_d3800_t1850, R.layout.island_sweep_slice_d3800_t2450, R.layout.island_sweep_slice_d3800_t3300, R.layout.island_sweep_slice_d3800_t4600, R.layout.island_sweep_slice_d3800_t6200),
        intArrayOf(R.layout.island_sweep_slice_d4700_t260, R.layout.island_sweep_slice_d4700_t440, R.layout.island_sweep_slice_d4700_t680, R.layout.island_sweep_slice_d4700_t1000, R.layout.island_sweep_slice_d4700_t1400, R.layout.island_sweep_slice_d4700_t1850, R.layout.island_sweep_slice_d4700_t2450, R.layout.island_sweep_slice_d4700_t3300, R.layout.island_sweep_slice_d4700_t4600, R.layout.island_sweep_slice_d4700_t6200),
        intArrayOf(R.layout.island_sweep_slice_d5800_t260, R.layout.island_sweep_slice_d5800_t440, R.layout.island_sweep_slice_d5800_t680, R.layout.island_sweep_slice_d5800_t1000, R.layout.island_sweep_slice_d5800_t1400, R.layout.island_sweep_slice_d5800_t1850, R.layout.island_sweep_slice_d5800_t2450, R.layout.island_sweep_slice_d5800_t3300, R.layout.island_sweep_slice_d5800_t4600, R.layout.island_sweep_slice_d5800_t6200),
        intArrayOf(R.layout.island_sweep_slice_d7200_t260, R.layout.island_sweep_slice_d7200_t440, R.layout.island_sweep_slice_d7200_t680, R.layout.island_sweep_slice_d7200_t1000, R.layout.island_sweep_slice_d7200_t1400, R.layout.island_sweep_slice_d7200_t1850, R.layout.island_sweep_slice_d7200_t2450, R.layout.island_sweep_slice_d7200_t3300, R.layout.island_sweep_slice_d7200_t4600, R.layout.island_sweep_slice_d7200_t6200)
    )

    private val HELD_LAYOUT_GRID: Array<IntArray> = arrayOf(
        intArrayOf(R.layout.island_sweep_slice_held_d0_t1000, R.layout.island_sweep_slice_held_d0_t1400, R.layout.island_sweep_slice_held_d0_t1850, R.layout.island_sweep_slice_held_d0_t2450, R.layout.island_sweep_slice_held_d0_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d150_t1000, R.layout.island_sweep_slice_held_d150_t1400, R.layout.island_sweep_slice_held_d150_t1850, R.layout.island_sweep_slice_held_d150_t2450, R.layout.island_sweep_slice_held_d150_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d300_t1000, R.layout.island_sweep_slice_held_d300_t1400, R.layout.island_sweep_slice_held_d300_t1850, R.layout.island_sweep_slice_held_d300_t2450, R.layout.island_sweep_slice_held_d300_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d500_t1000, R.layout.island_sweep_slice_held_d500_t1400, R.layout.island_sweep_slice_held_d500_t1850, R.layout.island_sweep_slice_held_d500_t2450, R.layout.island_sweep_slice_held_d500_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d700_t1000, R.layout.island_sweep_slice_held_d700_t1400, R.layout.island_sweep_slice_held_d700_t1850, R.layout.island_sweep_slice_held_d700_t2450, R.layout.island_sweep_slice_held_d700_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d950_t1000, R.layout.island_sweep_slice_held_d950_t1400, R.layout.island_sweep_slice_held_d950_t1850, R.layout.island_sweep_slice_held_d950_t2450, R.layout.island_sweep_slice_held_d950_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d1250_t1000, R.layout.island_sweep_slice_held_d1250_t1400, R.layout.island_sweep_slice_held_d1250_t1850, R.layout.island_sweep_slice_held_d1250_t2450, R.layout.island_sweep_slice_held_d1250_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d1600_t1000, R.layout.island_sweep_slice_held_d1600_t1400, R.layout.island_sweep_slice_held_d1600_t1850, R.layout.island_sweep_slice_held_d1600_t2450, R.layout.island_sweep_slice_held_d1600_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d2000_t1000, R.layout.island_sweep_slice_held_d2000_t1400, R.layout.island_sweep_slice_held_d2000_t1850, R.layout.island_sweep_slice_held_d2000_t2450, R.layout.island_sweep_slice_held_d2000_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d2500_t1000, R.layout.island_sweep_slice_held_d2500_t1400, R.layout.island_sweep_slice_held_d2500_t1850, R.layout.island_sweep_slice_held_d2500_t2450, R.layout.island_sweep_slice_held_d2500_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d3100_t1000, R.layout.island_sweep_slice_held_d3100_t1400, R.layout.island_sweep_slice_held_d3100_t1850, R.layout.island_sweep_slice_held_d3100_t2450, R.layout.island_sweep_slice_held_d3100_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d3800_t1000, R.layout.island_sweep_slice_held_d3800_t1400, R.layout.island_sweep_slice_held_d3800_t1850, R.layout.island_sweep_slice_held_d3800_t2450, R.layout.island_sweep_slice_held_d3800_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d4700_t1000, R.layout.island_sweep_slice_held_d4700_t1400, R.layout.island_sweep_slice_held_d4700_t1850, R.layout.island_sweep_slice_held_d4700_t2450, R.layout.island_sweep_slice_held_d4700_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d5800_t1000, R.layout.island_sweep_slice_held_d5800_t1400, R.layout.island_sweep_slice_held_d5800_t1850, R.layout.island_sweep_slice_held_d5800_t2450, R.layout.island_sweep_slice_held_d5800_t3300),
        intArrayOf(R.layout.island_sweep_slice_held_d7200_t1000, R.layout.island_sweep_slice_held_d7200_t1400, R.layout.island_sweep_slice_held_d7200_t1850, R.layout.island_sweep_slice_held_d7200_t2450, R.layout.island_sweep_slice_held_d7200_t3300)
    )

    fun selectSliceLayout(delayMs: Long, durMs: Long, maxFinishMs: Long): Int {
        var delayIdx = 0
        var bestDelayDiff = Long.MAX_VALUE
        for (i in DELAYS_MS.indices) {
            val diff = abs(DELAYS_MS[i].toLong() - delayMs)
            if (diff < bestDelayDiff) {
                bestDelayDiff = diff
                delayIdx = i
            }
        }
        val chosenDelay = DELAYS_MS[delayIdx].toLong()
        val adjDur = ((delayMs + durMs) - chosenDelay).coerceAtLeast(220L)

        var durIdx = 0
        var bestDurDiff = Long.MAX_VALUE
        for (j in DURS_MS.indices) {
            val diff = abs(DURS_MS[j].toLong() - adjDur)
            if (diff < bestDurDiff) {
                bestDurDiff = diff
                durIdx = j
            }
        }

        // Guardrail anti-taglio ultime parole: termina sempre prima del cambio strofa
        while (durIdx > 0 && (chosenDelay + DURS_MS[durIdx].toLong()) > (maxFinishMs + 40L)) {
            durIdx--
        }
        return LAYOUT_GRID[delayIdx][durIdx]
    }

    data class SliceLayoutSelection(
        val layoutId: Int,
        val chosenDelayMs: Long,
        val chosenDurMs: Long,
        val isHeldLayout: Boolean = false
    )

    fun selectChainedSliceLayout(
        delayMs: Long,
        durMs: Long,
        minDelayMs: Long,
        maxFinishMs: Long,
        isHeld: Boolean = false,
        maxDelayMs: Long = Long.MAX_VALUE,
        isLastSlice: Boolean = false
    ): SliceLayoutSelection {
        val effectiveMinDelay = (minDelayMs - 50L).coerceAtLeast(0L)
        val clampedTarget = maxOf(delayMs, minDelayMs).coerceAtMost(maxDelayMs)

        var delayIdx = -1
        var bestDelayDiff = Long.MAX_VALUE
        for (i in DELAYS_MS.indices) {
            val d = DELAYS_MS[i].toLong()
            if (d in effectiveMinDelay..maxDelayMs) {
                val diff = abs(d - clampedTarget)
                if (diff < bestDelayDiff) {
                    bestDelayDiff = diff
                    delayIdx = i
                }
            }
        }
        if (delayIdx < 0) {
            delayIdx = DELAYS_MS.indexOfLast { it.toLong() <= maxDelayMs }.coerceAtLeast(0)
        }

        val durs = if (isHeld) HELD_DURS_MS else DURS_MS
        val chosenDelay = DELAYS_MS[delayIdx].toLong()
        val targetEnd = maxOf(delayMs + durMs, chosenDelay + 220L)
        val adjDur = (targetEnd - chosenDelay).coerceAtLeast(220L)

        var durIdx = 0
        var bestDurDiff = Long.MAX_VALUE
        for (j in durs.indices) {
            val diff = abs(durs[j].toLong() - adjDur)
            if (diff < bestDurDiff) {
                bestDurDiff = diff
                durIdx = j
            }
        }

        val hardCeiling = maxFinishMs + 40L
        while (durIdx > 0 && (DELAYS_MS[delayIdx].toLong() + durs[durIdx].toLong()) > hardCeiling) {
            durIdx--
        }
        if (isLastSlice) {
            while ((DELAYS_MS[delayIdx].toLong() + durs[durIdx].toLong()) > hardCeiling && delayIdx > 0) {
                delayIdx--
            }
        }
        val finalDelay = DELAYS_MS[delayIdx].toLong()
        return if (isHeld) {
            SliceLayoutSelection(
                layoutId = HELD_LAYOUT_GRID[delayIdx][durIdx],
                chosenDelayMs = finalDelay,
                chosenDurMs = HELD_DURS_MS[durIdx].toLong(),
                isHeldLayout = true
            )
        } else {
            SliceLayoutSelection(
                layoutId = LAYOUT_GRID[delayIdx][durIdx],
                chosenDelayMs = finalDelay,
                chosenDurMs = DURS_MS[durIdx].toLong(),
                isHeldLayout = false
            )
        }
    }

    data class SliceTimingSpec(
        val idealStartMs: Long,
        val idealEndMs: Long,
        val wantsHeld: Boolean
    )

    data class ScheduledSlice(
        val isInstantLit: Boolean,
        val layoutId: Int,
        val chosenDelayMs: Long,
        val chosenDurMs: Long,
        val isHeldLayout: Boolean,
        val isSchedulable: Boolean = true
    )

    /**
     * Verifica se esiste almeno un bucket in [DELAYS_MS] che rispetti la monotonicità stretta
     * rispetto a [minDelayMs] senza superare [maxDelayMs].
     */
    fun canScheduleAfter(
        delayMs: Long,
        minDelayMs: Long,
        maxDelayMs: Long = MAX_REACHABLE_PRE_SCHEDULE_DELAY_MS
    ): Boolean {
        val effectiveMaxDelay = maxDelayMs.coerceAtMost(DELAYS_MS.last().toLong())
        val minAllowedDelay = (minDelayMs - NON_LAST_SLICE_OVERLAP_TOLERANCE_MS).coerceAtLeast(0L)
        if (delayMs > effectiveMaxDelay || minAllowedDelay > effectiveMaxDelay) return false
        return DELAYS_MS.any { d ->
            val dl = d.toLong()
            dl in minAllowedDelay..effectiveMaxDelay
        }
    }

    fun selectImmediateSliceLayout(
        durMs: Long,
        maxDurMs: Long,
        isHeld: Boolean
    ): ScheduledSlice {
        if (!isHeld && durMs <= 205L) {
            return ScheduledSlice(
                isInstantLit = false,
                layoutId = R.layout.island_sweep_slice_d0_t150,
                chosenDelayMs = 0L,
                chosenDurMs = 150L,
                isHeldLayout = false
            )
        }
        val minDur = DURS_MS.first().toLong()
        val minHeldDur = HELD_DURS_MS.first().toLong()
        val safeMax = maxDurMs.coerceAtLeast(minDur)
        val clampedTarget = durMs.coerceIn(minDur, safeMax)
        val useHeld = isHeld && safeMax >= minHeldDur && clampedTarget >= 800L
        val durs = if (useHeld) HELD_DURS_MS else DURS_MS
        var bestDurIdx = 0
        var bestDiff = Long.MAX_VALUE
        for (j in durs.indices) {
            val cand = durs[j].toLong()
            if (cand <= safeMax + 60L) {
                val diff = abs(cand - clampedTarget)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestDurIdx = j
                }
            }
        }
        val grid = if (useHeld) HELD_LAYOUT_GRID else LAYOUT_GRID
        return ScheduledSlice(
            isInstantLit = false,
            layoutId = grid[0][bestDurIdx],
            chosenDelayMs = 0L,
            chosenDurMs = durs[bestDurIdx].toLong(),
            isHeldLayout = useHeld
        )
    }

    /**
     * Seleziona il layout XML di una slice ancorando rigorosamente la fine massima al timestamp reale
     * (`rawTargetEndOffsetMs = nextStartBound - lyricPosMs`) senza accumulare drift oltre `rawLineEndOffsetMs`:
     * - calcola `remainingBudgetMs = targetEndOffsetMs - chosenDelay` e sceglie il bucket XML che sta DENTRO
     *   `remainingBudgetMs` (preferendo il bucket leggermente più corto invece di sforare `line.endMs`);
     * - sull'ultima slice della strofa sottrae `LAST_SLICE_TAIL_GUARD_MS` (`85 ms + 52 ms = 137 ms`) così
     *   lo sweep (incluso il layer `f3`) completa il 100% appena prima del `notify()` della strofa successiva.
     */
    fun selectBoundedSliceLayout(
        delayMs: Long,
        durMs: Long,
        minDelayMs: Long,
        rawTargetEndOffsetMs: Long,
        rawLineEndOffsetMs: Long = rawTargetEndOffsetMs,
        isHeld: Boolean = false,
        maxDelayMs: Long = Long.MAX_VALUE,
        isLastSlice: Boolean = false
    ): ScheduledSlice {
        val minGridDur = DURS_MS.first().toLong() // 260 ms
        val minHeldDur = HELD_DURS_MS.first().toLong() // 1000 ms
        val lineCeilingMs = (rawLineEndOffsetMs - LAST_SLICE_TAIL_GUARD_MS).coerceAtLeast(150L)
        val targetEndOffsetMs = if (isLastSlice) {
            minOf(rawTargetEndOffsetMs - LAST_SLICE_TAIL_GUARD_MS, lineCeilingMs).coerceAtLeast(150L)
        } else {
            minOf(rawTargetEndOffsetMs, lineCeilingMs).coerceAtLeast(150L)
        }

        // Slice immediata (delay == 0)
        if (delayMs <= 40L && minDelayMs <= 40L) {
            val remainingBudgetMs = targetEndOffsetMs
            val desiredDur = durMs.coerceAtLeast(150L).coerceAtMost(remainingBudgetMs)
            if (remainingBudgetMs < minGridDur || (!isHeld && desiredDur <= 205L)) {
                return ScheduledSlice(
                    isInstantLit = false,
                    layoutId = R.layout.island_sweep_slice_d0_t150,
                    chosenDelayMs = 0L,
                    chosenDurMs = 150L,
                    isHeldLayout = false
                )
            }
            val useHeld = isHeld && remainingBudgetMs >= minHeldDur && desiredDur >= 800L
            val durs = if (useHeld) HELD_DURS_MS else DURS_MS
            val maxCandMs = if (isLastSlice) {
                remainingBudgetMs
            } else {
                minOf(remainingBudgetMs + NON_LAST_SLICE_OVERLAP_TOLERANCE_MS, lineCeilingMs)
                    .coerceAtLeast(remainingBudgetMs)
            }
            var bestDurIdx = 0
            var bestDiff = Long.MAX_VALUE
            for (j in durs.indices) {
                val cand = durs[j].toLong()
                if (cand <= maxCandMs) {
                    val diff = abs(cand - desiredDur)
                    if (diff < bestDiff) {
                        bestDiff = diff
                        bestDurIdx = j
                    }
                }
            }
            val grid = if (useHeld) HELD_LAYOUT_GRID else LAYOUT_GRID
            return ScheduledSlice(
                isInstantLit = false,
                layoutId = grid[0][bestDurIdx],
                chosenDelayMs = 0L,
                chosenDurMs = durs[bestDurIdx].toLong(),
                isHeldLayout = useHeld
            )
        }

        // Slice concatenata: monotonicità stretta senza mai arretrare sotto minAllowedDelay né sforare lineCeilingMs
        val minAllowedDelay = (minDelayMs - NON_LAST_SLICE_OVERLAP_TOLERANCE_MS).coerceAtLeast(0L)
        if (minAllowedDelay == 0L && !isHeld && delayMs <= maxDelayMs && lineCeilingMs in 150L until minGridDur) {
            return ScheduledSlice(
                isInstantLit = false,
                layoutId = R.layout.island_sweep_slice_d0_t150,
                chosenDelayMs = 0L,
                chosenDurMs = 150L,
                isHeldLayout = false,
                isSchedulable = true
            )
        }
        val maxDelayForLine = lineCeilingMs - minGridDur
        val effectiveMaxDelay = minOf(maxDelayMs, DELAYS_MS.last().toLong(), maxDelayForLine)
        if (effectiveMaxDelay < 0L || delayMs > maxDelayMs || minAllowedDelay > effectiveMaxDelay) {
            return ScheduledSlice(
                isInstantLit = false,
                layoutId = R.layout.island_sweep_slice_dim,
                chosenDelayMs = 0L,
                chosenDurMs = 0L,
                isHeldLayout = false,
                isSchedulable = false
            )
        }

        val desiredStartDelay = delayMs.coerceIn(minAllowedDelay, effectiveMaxDelay)
        var delayIdx = -1
        var bestDelayDiff = Long.MAX_VALUE
        for (i in DELAYS_MS.indices) {
            val d = DELAYS_MS[i].toLong()
            if (d in minAllowedDelay..effectiveMaxDelay) {
                val diff = abs(d - desiredStartDelay)
                if (diff < bestDelayDiff) {
                    bestDelayDiff = diff
                    delayIdx = i
                }
            }
        }
        if (delayIdx < 0) {
            return ScheduledSlice(
                isInstantLit = false,
                layoutId = R.layout.island_sweep_slice_dim,
                chosenDelayMs = 0L,
                chosenDurMs = 0L,
                isHeldLayout = false,
                isSchedulable = false
            )
        }

        val chosenDelay = DELAYS_MS[delayIdx].toLong()
        val rawRemainingBudgetMs = targetEndOffsetMs - chosenDelay
        if (chosenDelay == 0L && !isHeld && (rawRemainingBudgetMs < minGridDur || durMs <= 205L)) {
            return ScheduledSlice(
                isInstantLit = false,
                layoutId = R.layout.island_sweep_slice_d0_t150,
                chosenDelayMs = 0L,
                chosenDurMs = 150L,
                isHeldLayout = false,
                isSchedulable = true
            )
        }
        val remainingBudgetMs = rawRemainingBudgetMs.coerceAtLeast(minGridDur)

        val desiredEnd = minOf(delayMs.coerceAtLeast(0L) + durMs.coerceAtLeast(150L), targetEndOffsetMs)
        val desiredDur = (desiredEnd - chosenDelay).coerceIn(minGridDur, maxOf(minGridDur, remainingBudgetMs))
        val useHeld = isHeld && remainingBudgetMs >= minHeldDur && desiredDur >= 800L
        val durs = if (useHeld) HELD_DURS_MS else DURS_MS
        val strictMaxCandMs = rawRemainingBudgetMs.coerceAtMost(lineCeilingMs - chosenDelay)
        val maxCandMs = if (isLastSlice) {
            remainingBudgetMs
        } else if (durs.first().toLong() <= strictMaxCandMs) {
            strictMaxCandMs
        } else {
            minOf(
                remainingBudgetMs + NON_LAST_SLICE_OVERLAP_TOLERANCE_MS,
                (lineCeilingMs - chosenDelay).coerceAtLeast(remainingBudgetMs)
            )
        }
        var bestDurIdx = 0
        var bestDurDiff = Long.MAX_VALUE
        for (j in durs.indices) {
            val cand = durs[j].toLong()
            if (cand <= maxCandMs) {
                val diff = abs(cand - desiredDur)
                if (diff < bestDurDiff) {
                    bestDurDiff = diff
                    bestDurIdx = j
                }
            }
        }
        val grid = if (useHeld) HELD_LAYOUT_GRID else LAYOUT_GRID
        return ScheduledSlice(
            isInstantLit = false,
            layoutId = grid[delayIdx][bestDurIdx],
            chosenDelayMs = chosenDelay,
            chosenDurMs = durs[bestDurIdx].toLong(),
            isHeldLayout = useHeld
        )
    }

    /**
     * Scheduler congiunto a 2 passate sull'intera strofa:
     * garantisce sempre chosenDelay[k] + chosenDur[k] <= chosenDelay[k + 1] (zero sovrapposizioni).
     */
    fun scheduleLineSlices(
        specs: List<SliceTimingSpec>,
        lineMaxFinishMs: Long
    ): List<ScheduledSlice> {
        if (specs.isEmpty()) return emptyList()

        val minDur = DURS_MS.first().toLong()
        val minHeldDur = HELD_DURS_MS.first().toLong()
        val result = MutableList<ScheduledSlice?>(specs.size) { null }

        // Slice iniziali già cantati (isInstantLit)
        var firstAnim = 0
        while (firstAnim < specs.size && specs[firstAnim].idealEndMs <= 110L) {
            result[firstAnim] = ScheduledSlice(
                isInstantLit = true,
                layoutId = R.layout.island_sweep_slice_instant_lit,
                chosenDelayMs = 0L,
                chosenDurMs = 0L,
                isHeldLayout = false
            )
            firstAnim++
        }
        if (firstAnim >= specs.size) return result.filterNotNull()

        // Passata 1A — Calcolo all'indietro di maxDelayIdx (riserva spazio reale agli slice successivi)
        val lastIdx = specs.lastIndex
        val hardLineCeiling = lineMaxFinishMs.coerceAtLeast(minDur)
        val maxDelayIdx = IntArray(specs.size)
        var tailMax = DELAYS_MS.indexOfLast { it.toLong() + minDur <= hardLineCeiling }
        if (tailMax < 0) tailMax = 0
        maxDelayIdx[lastIdx] = tailMax
        for (k in (lastIdx - 1) downTo firstAnim) {
            val nextMaxMs = DELAYS_MS[maxDelayIdx[k + 1]].toLong()
            var idx = DELAYS_MS.indexOfLast { it.toLong() + minDur <= nextMaxMs }
            if (idx < 0) idx = 0
            maxDelayIdx[k] = idx
        }

        // Passata 1B — Assegnazione in avanti di chosenDelayIdx (strettamente crescente, gap >= minDur)
        val chosenDelayIdx = IntArray(specs.size)
        for (k in firstAnim..lastIdx) {
            val minIdx = if (k == firstAnim) {
                0
            } else {
                val prevDelayMs = DELAYS_MS[chosenDelayIdx[k - 1]].toLong()
                val found = DELAYS_MS.indexOfFirst { it.toLong() >= prevDelayMs + minDur }
                if (found >= 0) found else DELAYS_MS.lastIndex
            }
            val hi = maxDelayIdx[k]
            chosenDelayIdx[k] = if (minIdx <= hi) {
                var bestIdx = minIdx
                var bestDiff = Long.MAX_VALUE
                val targetStart = specs[k].idealStartMs.coerceAtLeast(0L)
                for (i in minIdx..hi) {
                    val diff = abs(DELAYS_MS[i].toLong() - targetStart)
                    if (diff < bestDiff) {
                        bestDiff = diff
                        bestIdx = i
                    }
                }
                bestIdx
            } else {
                minIdx
            }
        }

        // Passata 2 — Scelta durata vincolata a chosenDelay[k + 1] (zero sovrapposizioni)
        for (k in firstAnim..lastIdx) {
            val dIdx = chosenDelayIdx[k]
            val dMs = DELAYS_MS[dIdx].toLong()
            val hardEndMs = if (k < lastIdx) {
                val nextDMs = DELAYS_MS[chosenDelayIdx[k + 1]].toLong()
                minOf(nextDMs, hardLineCeiling)
            } else {
                hardLineCeiling
            }
            val maxAllowedDur = (hardEndMs - dMs).coerceAtLeast(minDur)
            val rawTargetDur = (specs[k].idealEndMs - dMs).coerceAtLeast(minDur)
            val targetDur = rawTargetDur.coerceAtMost(maxAllowedDur)
            val useHeld = specs[k].wantsHeld && maxAllowedDur >= minHeldDur
            val durs = if (useHeld) HELD_DURS_MS else DURS_MS
            var bestDurIdx = 0
            var bestDurDiff = Long.MAX_VALUE
            for (j in durs.indices) {
                val cand = durs[j].toLong()
                if (cand <= maxAllowedDur) {
                    val diff = abs(cand - targetDur)
                    if (diff < bestDurDiff) {
                        bestDurDiff = diff
                        bestDurIdx = j
                    }
                }
            }
            val grid = if (useHeld) HELD_LAYOUT_GRID else LAYOUT_GRID
            result[k] = ScheduledSlice(
                isInstantLit = false,
                layoutId = grid[dIdx][bestDurIdx],
                chosenDelayMs = dMs,
                chosenDurMs = durs[bestDurIdx].toLong(),
                isHeldLayout = useHeld
            )
        }
        return result.filterNotNull()
    }
}
