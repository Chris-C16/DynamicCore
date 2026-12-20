package com.bitchord.island

import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

object LyricsPlaybackStore {
    const val DEFAULT_SYNC_OFFSET_MS = 0L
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
    val lastAccessibilityPackage = MutableStateFlow("")
    val lastAccessibilityRawMatch = MutableStateFlow("")

    @Volatile
    private var steeredPosMs: Double = 0.0
    @Volatile
    private var steeredLastNano: Long = 0L
    @Volatile
    private var steeredTrackKey: String = ""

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

    fun resetMonotonicFloor(trackKey: String, newPosMs: Long = 0L) {
        steeredTrackKey = trackKey
        steeredPosMs = newPosMs.coerceAtLeast(0L).toDouble()
        steeredLastNano = System.nanoTime()
    }

    fun currentPositionMs(): Long {
        val target = (rawPositionMs() + syncOffsetMs.value).coerceAtLeast(0L).toDouble()
        val nowNano = System.nanoTime()
        val key = "${title.value}|${artist.value}"

        if (key != steeredTrackKey || steeredLastNano == 0L) {
            steeredTrackKey = key
            steeredPosMs = target
            steeredLastNano = nowNano
            return target.toLong()
        }

        if (!isPlaying.value) {
            steeredPosMs = target
            steeredLastNano = nowNano
            return target.toLong()
        }

        val dtMs = ((nowNano - steeredLastNano) / 1_000_000.0).coerceIn(0.0, 120.0)
        steeredLastNano = nowNano

        val gap = target - steeredPosMs
        // Vero seek (avanti o indietro > 1.2s): aggancio immediato
        if (kotlin.math.abs(gap) > 1_200.0) {
            steeredPosMs = target
            return target.toLong()
        }

        // Slew morbido stile BitChord: mai indietro, mai congelato
        val rate = when {
            gap > 40.0 -> (1.0 + (gap / 600.0)).coerceAtMost(1.22)
            gap < -60.0 -> (1.0 + (gap / 900.0)).coerceAtLeast(0.84)
            else -> 1.0
        }
        steeredPosMs += dtMs * rate
        return steeredPosMs.toLong().coerceAtLeast(0L)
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
