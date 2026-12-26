package com.bitchord.island

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LyricsSyncMode(val label: String) {
    WORD_SYNCED("WORD_SYNCED"),
    LINE_SYNCED("LINE_SYNCED"),
    NONE("NONE")
}

data class Pill7901DiagnosticSnapshot(
    val notifyCountLastMin: Int = 0,
    val skippedByCooldownCount: Long = 0L,
    val lastCleanReinflateElapsedMs: Long = 0L,
    val cleanReinflateCount: Int = 0,
    val lastReinflateReason: String = "init",
    val highWaterMarkMs: Long = 0L,
    val lastRenderedLineIndex: Int = -1,
    val syncMode: LyricsSyncMode = LyricsSyncMode.NONE,
    val canSpinDisc: Boolean = false,
    val trackTitle: String = "",
    val hyperOs3CompatMode: HyperOs3CompatMode = HyperOs3CompatMode.AUTO,
    val hyperOs3CompatActive: Boolean = false
) {
    val hyperOs3CompatStatusLabel: String
        get() = "${if (hyperOs3CompatActive) "ACTIVE" else "INACTIVE"} (${hyperOs3CompatMode.label})"
}

/**
 * Stato diagnostico leggero puramente in-memory (zero I/O disco, zero timer in background)
 * per il monitoraggio in tempo reale della pillola Focus Island 7901.
 */
object Pill7901Diagnostics {
    private const val WINDOW_60S_MS = 60_000L
    private const val MAX_TIMESTAMPS = 180

    private val lock = Any()
    private val notifyTimestampsElapsedMs = ArrayDeque<Long>(MAX_TIMESTAMPS)
    private var skippedCooldownTotal: Long = 0L
    private var lastReinflateElapsed: Long = 0L
    private var reinflateTotal: Int = 0
    private var lastReason: String = "init"
    private var currentSyncMode: LyricsSyncMode = LyricsSyncMode.NONE
    private var currentCanSpinDisc: Boolean = false
    private var currentTitle: String = ""
    private var currentHyperOs3CompatMode: HyperOs3CompatMode = HyperOs3CompatMode.AUTO
    private var currentHyperOs3CompatActive: Boolean = false

    private val _state = MutableStateFlow(Pill7901DiagnosticSnapshot())
    val state: StateFlow<Pill7901DiagnosticSnapshot> = _state.asStateFlow()

    fun recordNotifySubmitted(
        nowElapsedMs: Long,
        canSpinDisc: Boolean,
        trackTitle: String
    ) {
        synchronized(lock) {
            pruneOldLocked(nowElapsedMs)
            if (notifyTimestampsElapsedMs.size >= MAX_TIMESTAMPS) {
                notifyTimestampsElapsedMs.removeFirst()
            }
            notifyTimestampsElapsedMs.addLast(nowElapsedMs)
            currentCanSpinDisc = canSpinDisc
            if (trackTitle.isNotBlank()) currentTitle = trackTitle
            emitLocked(nowElapsedMs)
        }
    }

    fun recordSkippedByCooldown(nowElapsedMs: Long) {
        synchronized(lock) {
            skippedCooldownTotal += 1L
            pruneOldLocked(nowElapsedMs)
            emitLocked(nowElapsedMs)
        }
    }

    fun recordCleanReinflate(nowElapsedMs: Long, reason: String) {
        synchronized(lock) {
            lastReinflateElapsed = nowElapsedMs
            reinflateTotal += 1
            lastReason = reason
            pruneOldLocked(nowElapsedMs)
            emitLocked(nowElapsedMs)
        }
    }

    fun updateTrackSyncState(
        nowElapsedMs: Long,
        syncMode: LyricsSyncMode,
        trackTitle: String,
        canSpinDisc: Boolean? = null
    ) {
        synchronized(lock) {
            currentSyncMode = syncMode
            currentTitle = trackTitle
            if (canSpinDisc != null) {
                currentCanSpinDisc = canSpinDisc
            }
            pruneOldLocked(nowElapsedMs)
            emitLocked(nowElapsedMs)
        }
    }

    fun updateHyperOs3CompatState(
        mode: HyperOs3CompatMode,
        active: Boolean,
        nowElapsedMs: Long = 0L
    ) {
        synchronized(lock) {
            currentHyperOs3CompatMode = mode
            currentHyperOs3CompatActive = active
            if (nowElapsedMs > 0L) {
                pruneOldLocked(nowElapsedMs)
            }
            emitLocked(nowElapsedMs)
        }
    }

    fun refreshRollingWindow(nowElapsedMs: Long) {
        synchronized(lock) {
            pruneOldLocked(nowElapsedMs)
            emitLocked(nowElapsedMs)
        }
    }

    internal fun resetForTest() {
        synchronized(lock) {
            notifyTimestampsElapsedMs.clear()
            skippedCooldownTotal = 0L
            lastReinflateElapsed = 0L
            reinflateTotal = 0
            lastReason = "init"
            currentSyncMode = LyricsSyncMode.NONE
            currentCanSpinDisc = false
            currentTitle = ""
            currentHyperOs3CompatMode = HyperOs3CompatMode.AUTO
            currentHyperOs3CompatActive = false
            _state.value = Pill7901DiagnosticSnapshot()
        }
    }

    private fun pruneOldLocked(nowElapsedMs: Long) {
        while (notifyTimestampsElapsedMs.isNotEmpty()) {
            val oldest = notifyTimestampsElapsedMs.first()
            if (nowElapsedMs - oldest > WINDOW_60S_MS || oldest > nowElapsedMs) {
                notifyTimestampsElapsedMs.removeFirst()
            } else {
                break
            }
        }
    }

    private fun emitLocked(nowElapsedMs: Long) {
        _state.value = Pill7901DiagnosticSnapshot(
            notifyCountLastMin = notifyTimestampsElapsedMs.size,
            skippedByCooldownCount = skippedCooldownTotal,
            lastCleanReinflateElapsedMs = lastReinflateElapsed,
            cleanReinflateCount = reinflateTotal,
            lastReinflateReason = lastReason,
            highWaterMarkMs = SharedMonotonicTrackLatch.highWaterMarkMs,
            lastRenderedLineIndex = SharedMonotonicTrackLatch.lastRenderedLineIndex,
            syncMode = currentSyncMode,
            canSpinDisc = currentCanSpinDisc,
            trackTitle = currentTitle,
            hyperOs3CompatMode = currentHyperOs3CompatMode,
            hyperOs3CompatActive = currentHyperOs3CompatActive
        )
    }
}
