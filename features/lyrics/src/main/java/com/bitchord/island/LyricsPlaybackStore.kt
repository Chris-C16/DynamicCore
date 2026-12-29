package com.bitchord.island

import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object LyricsPlaybackStore {
    const val DEFAULT_SYNC_OFFSET_MS = 0L
    const val MIN_SYNC_OFFSET_MS = -5_000L
    const val MAX_SYNC_OFFSET_MS = 5_000L
    private val trackKeyWhitespace = Regex("\\s+")

    val title = MutableStateFlow("")
    val artist = MutableStateFlow("")
    val cover = MutableStateFlow<Bitmap?>(null)
    val palette = MutableStateFlow(CoverPalette())
    val lines = MutableStateFlow<List<LyricLine>>(emptyList())
    val isPlaying = MutableStateFlow(false)
    val durationMs = MutableStateFlow(0L)
    val basePositionMs = MutableStateFlow(0L)
    val baseRealtimeMs = MutableStateFlow(0L)
    val speed = MutableStateFlow(1f)
    val syncOffsetMs = MutableStateFlow(DEFAULT_SYNC_OFFSET_MS)
    val activePlayerPackage = MutableStateFlow("")
    val audioCodecBadge = MutableStateFlow("")
    val audioSpecBadge = MutableStateFlow("")
    val lyricsSource = MutableStateFlow("")
    val lastAccessibilityPackage = MutableStateFlow("")
    val lastAccessibilityRawMatch = MutableStateFlow("")

    private val _reducedVisualEffects = MutableStateFlow(false)
    val reducedVisualEffects: StateFlow<Boolean> = _reducedVisualEffects.asStateFlow()

    @Volatile
    private var reducedVisualEffectsOverride: Boolean? = null

    private val clockLock = Any()
    @Volatile
    private var steeredPosMs: Double = 0.0
    @Volatile
    private var steeredLastNano: Long = 0L
    @Volatile
    private var steeredTrackKey: String = ""
    @Volatile
    private var monotonicFloorMs: Long = 0L
    private const val BACKWARD_SEEK_THRESHOLD_MS = 2_500L

    var onPlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null
    var onSeekTo: ((Long) -> Unit)? = null

    fun rawPositionMs(): Long {
        val base = basePositionMs.value
        if (!isPlaying.value) return base.coerceAtLeast(0L)
        val elapsed = (SystemClock.elapsedRealtime() - baseRealtimeMs.value).coerceAtLeast(0L)
        return (base + (elapsed * speed.value).toLong()).coerceAtLeast(0L)
    }

    fun currentTrackOffsetMs(): Long = syncOffsetMs.value

    /**
     * Aggiorna l'offset di sincronizzazione per il brano corrente (clamped in [-5000, +5000] ms)
     * e notifica una discontinuità al clock monotono così da applicare immediatamente anche
     * regolazioni negative senza ritardo di clamp.
     */
    fun applyTrackOffsetMs(offsetMs: Long): Long {
        val clamped = offsetMs.coerceIn(MIN_SYNC_OFFSET_MS, MAX_SYNC_OFFSET_MS)
        syncOffsetMs.value = clamped
        announceDiscontinuity()
        return clamped
    }

    /**
     * Annuncia una discontinuità esplicita al clock interno (seek / cambio offset / resync)
     * riallineando istantaneamente lo stato steered e il latch monotono condiviso.
     */
    fun announceDiscontinuity(newPosMs: Long? = null) {
        val resolvedPos = (newPosMs ?: (rawPositionMs() + syncOffsetMs.value)).coerceAtLeast(0L)
        val trackKey = buildTrackQualityKey(title.value, artist.value)
        synchronized(clockLock) {
            steeredTrackKey = trackKey
            steeredPosMs = resolvedPos.toDouble()
            monotonicFloorMs = resolvedPos
            steeredLastNano = System.nanoTime()
        }
        val latchKey = SharedMonotonicTrackLatch.currentTrackKey.ifEmpty { trackKey }
        if (latchKey.isNotEmpty()) {
            SharedMonotonicTrackLatch.reset(latchKey, resolvedPos)
        }
    }

    /**
     * Profilo Adaptive Quality / Battery Saver: rispetta eventuale override manuale,
     * altrimenti interroga [PowerManager.isPowerSaveMode] e aggiorna [reducedVisualEffects].
     */
    fun isBatterySaverVisualMode(context: Context): Boolean {
        val override = reducedVisualEffectsOverride
        val active = override ?: runCatching {
            val pm = context.applicationContext.getSystemService(PowerManager::class.java)
            pm?.isPowerSaveMode == true
        }.getOrDefault(false)
        if (_reducedVisualEffects.value != active) {
            _reducedVisualEffects.value = active
        }
        return active
    }

    fun setReducedVisualEffectsOverride(enabled: Boolean?, context: Context? = null) {
        reducedVisualEffectsOverride = enabled
        if (enabled != null) {
            _reducedVisualEffects.value = enabled
        } else if (context != null) {
            isBatterySaverVisualMode(context)
        } else {
            _reducedVisualEffects.value = false
        }
    }

    fun refreshAdaptiveQuality(context: Context): Boolean = isBatterySaverVisualMode(context)

    fun resetMonotonicFloor(trackKey: String, newPosMs: Long = 0L) {
        synchronized(clockLock) {
            val safePos = newPosMs.coerceAtLeast(0L)
            val parts = trackKey.split('|', limit = 2)
            val normalizedKey = if (parts.size == 2) {
                buildTrackQualityKey(parts[0], parts[1]).ifEmpty { trackKey.trim().lowercase() }
            } else {
                trackKey.trim().lowercase()
            }
            steeredTrackKey = normalizedKey
            steeredPosMs = safePos.toDouble()
            monotonicFloorMs = safePos
            steeredLastNano = System.nanoTime()
        }
    }

    fun currentPositionMs(): Long = synchronized(clockLock) {
        val targetLong = (rawPositionMs() + syncOffsetMs.value).coerceAtLeast(0L)
        val target = targetLong.toDouble()
        val nowNano = System.nanoTime()
        val key = buildTrackQualityKey(title.value, artist.value)

        if (key != steeredTrackKey || steeredLastNano == 0L) {
            steeredTrackKey = key
            steeredPosMs = target
            monotonicFloorMs = targetLong
            steeredLastNano = nowNano
            return targetLong
        }

        if (!isPlaying.value) {
            // In pausa: consenti seek esplicito ma evita micro-rimbalzi < 2.5s
            val clamped = if (targetLong < monotonicFloorMs && (monotonicFloorMs - targetLong) <= BACKWARD_SEEK_THRESHOLD_MS) {
                monotonicFloorMs
            } else {
                targetLong
            }
            steeredPosMs = clamped.toDouble()
            monotonicFloorMs = clamped
            steeredLastNano = nowNano
            return clamped
        }

        val dtMs = ((nowNano - steeredLastNano) / 1_000_000.0).coerceIn(0.0, 10_000.0)
        steeredLastNano = nowNano

        // Seek backward reale da player esterno (> 2.5s): reset esplicito della soglia monotona
        if (targetLong + BACKWARD_SEEK_THRESHOLD_MS < monotonicFloorMs) {
            steeredPosMs = target
            monotonicFloorMs = targetLong
            return targetLong
        }

        // Clamp monotono stretto: nessun micro-ritorno di millisecondi o 1-2s può far tornare indietro il clock!
        val monotonicTarget = maxOf(targetLong, monotonicFloorMs).toDouble()
        val gap = monotonicTarget - steeredPosMs

        // Se il chiamante dormiva (> 250ms, es. ticker background) o avanzamento rapido (> 450ms): aggancio immediato in avanti
        if (dtMs > 250.0 || gap > 450.0) {
            val next = maxOf(monotonicTarget.toLong(), monotonicFloorMs)
            steeredPosMs = next.toDouble()
            monotonicFloorMs = next
            return next
        }

        val rate = when {
            gap > 40.0 -> (1.0 + (gap / 600.0)).coerceAtMost(1.22)
            gap < -60.0 -> (1.0 + (gap / 900.0)).coerceAtLeast(0.84)
            else -> 1.0
        }
        val advanced = (steeredPosMs + dtMs * speed.value.toDouble() * rate).toLong().coerceAtLeast(monotonicFloorMs)
        steeredPosMs = advanced.toDouble()
        monotonicFloorMs = advanced
        return advanced
    }

    fun buildTrackQualityKey(title: String, artist: String): String {
        val cleanTitle = title.trim().replace(trackKeyWhitespace, " ").lowercase()
        if (cleanTitle.isEmpty()) return ""
        val cleanArtist = artist.trim().replace(trackKeyWhitespace, " ").lowercase()
        return "$cleanTitle|$cleanArtist"
    }

    fun resetTrackArtworkAndQuality() {
        cover.value = null
        palette.value = CoverPalette()
        audioCodecBadge.value = ""
        audioSpecBadge.value = ""
    }
}
