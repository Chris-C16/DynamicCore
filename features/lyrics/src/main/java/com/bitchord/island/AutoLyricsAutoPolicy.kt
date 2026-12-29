package com.bitchord.island

import kotlin.math.roundToInt

/**
 * Pure JVM policy & layout calculations for Android Auto 18.3+ (Material 3 Expressive)
 * and the BitChord Live Lyrics Dashboard/Home Widget.
 * Kept free of Android framework runtime calls so it can be verified directly by JVM unit tests.
 */
object AutoLyricsAutoPolicy {

    const val ROOT_ID = "bitchord_auto_lyrics_root"
    const val ITEM_ID_LIVE = "bitchord_auto_lyrics_live"

    const val DEFAULT_ART_SIZE_PX = 512
    const val MIN_ART_SIZE_PX = 256
    const val MAX_ART_SIZE_PX = 512
    const val FALLBACK_INLINE_ART_SIZE_PX = 256

    const val GEARHEAD_PACKAGE = "com.google.android.projection.gearhead"
    const val DHU_PACKAGE = "com.google.android.autosimulator"

    const val EXTRA_MEDIA_ART_SIZE_HINT_IN_PIXELS = "android.media.extras.MEDIA_ART_SIZE_HINT_IN_PIXELS"
    const val CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
    const val CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
    const val CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
    const val CONTENT_STYLE_LIST_ITEM_HINT_VALUE = 1
    const val EXTRA_RESERVE_SKIP_TO_PREV =
        "android.media.playback.ALWAYS_RESERVE_SPACE_FOR.ACTION_SKIP_TO_PREVIOUS"
    const val EXTRA_RESERVE_SKIP_TO_NEXT =
        "android.media.playback.ALWAYS_RESERVE_SPACE_FOR.ACTION_SKIP_TO_NEXT"

    const val WIDGET_IDLE_SUBTITLE = "In ascolto su BitChord..."
    const val COMPACT_HEIGHT_THRESHOLD_DP = 165
    const val COMPACT_WIDTH_THRESHOLD_DP = 220

    enum class WidgetLayoutMode {
        FULL,
        COMPACT
    }

    data class MediaCardMetadata(
        val mediaId: String,
        val title: String,
        val artist: String,
        val album: String,
        val displayTitle: String,
        val displaySubtitle: String,
        val artUri: String
    )

    private val ALLOWED_RELEASE_PACKAGES = setOf(
        GEARHEAD_PACKAGE,
        DHU_PACKAGE,
        "com.google.android.gms",
        "com.google.android.googlequicksearchbox",
        "com.android.systemui",
        "com.android.bluetooth",
        "com.google.android.bluetooth",
        "com.android.car.media",
        "com.android.car.systemui"
    )

    data class SquareSafeInsets(
        val sizePx: Int,
        val horizontalMargin: Float,
        val topMargin: Float,
        val bottomMargin: Float,
        val usableWidth: Int,
        val safeHeight: Float
    )

    data class ThemeSpec(
        val isDarkMode: Boolean,
        val bgTopColor: Int,
        val bgMidColor: Int,
        val bgBottomColor: Int,
        val coverScrimTop: Int,
        val coverScrimMid: Int,
        val coverScrimBottom: Int,
        val primaryTextColor: Int,
        val secondaryTextColor: Int,
        val tertiaryTextColor: Int,
        val primaryShadowColor: Int,
        val secondaryShadowColor: Int,
        val badgeBgColor: Int,
        val badgeBorderColor: Int,
        val badgeTextColor: Int
    )

    data class WidgetLyricsLines(
        val prevLine: String,
        val activeLine: String,
        val nextLine1: String,
        val nextLine2: String,
        val isIdle: Boolean,
        val showActiveIndicator: Boolean = false
    )

    fun isAllowedMediaClient(
        clientPackageName: String?,
        clientUid: Int,
        ownPackageName: String,
        isDebugBuild: Boolean
    ): Boolean {
        if (isDebugBuild) return true
        if (clientUid == 0 || clientUid == 1000) return true
        val pkg = clientPackageName?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg == ownPackageName) return true
        return pkg in ALLOWED_RELEASE_PACKAGES
    }

    fun resolveArtSizePx(hintPx: Int?): Int {
        if (hintPx == null || hintPx <= 0) return DEFAULT_ART_SIZE_PX
        return hintPx.coerceIn(MIN_ART_SIZE_PX, MAX_ART_SIZE_PX)
    }

    fun computeSquareSafeInsets(sizePx: Int): SquareSafeInsets {
        val clampedSize = sizePx.coerceIn(MIN_ART_SIZE_PX, MAX_ART_SIZE_PX)
        val horizontal = clampedSize * 0.11f
        val top = clampedSize * 0.125f
        val bottom = clampedSize * 0.125f
        val usableWidth = (clampedSize - horizontal * 2f).roundToInt().coerceAtLeast(1)
        val safeHeight = (clampedSize - top - bottom).coerceAtLeast(1f)
        return SquareSafeInsets(
            sizePx = clampedSize,
            horizontalMargin = horizontal,
            topMargin = top,
            bottomMargin = bottom,
            usableWidth = usableWidth,
            safeHeight = safeHeight
        )
    }

    fun resolveThemeSpec(isDarkMode: Boolean, accentColor: Int): ThemeSpec {
        val r = (accentColor ushr 16) and 0xFF
        val g = (accentColor ushr 8) and 0xFF
        val b = accentColor and 0xFF

        return if (isDarkMode) {
            val darkTop = argb(
                255,
                (r * 0.34f).toInt().coerceIn(22, 92),
                (g * 0.30f).toInt().coerceIn(18, 82),
                (b * 0.30f).toInt().coerceIn(22, 86)
            )
            val darkMid = argb(
                255,
                (r * 0.16f).toInt().coerceIn(14, 46),
                (g * 0.14f).toInt().coerceIn(13, 42),
                (b * 0.16f).toInt().coerceIn(16, 48)
            )
            ThemeSpec(
                isDarkMode = true,
                bgTopColor = darkTop,
                bgMidColor = darkMid,
                bgBottomColor = argb(255, 10, 11, 16),
                coverScrimTop = argb(176, 10, 10, 15),
                coverScrimMid = argb(196, 8, 9, 14),
                coverScrimBottom = argb(228, 6, 7, 11),
                primaryTextColor = argb(255, 255, 255, 255),
                secondaryTextColor = argb(178, 255, 255, 255), // 70% white
                tertiaryTextColor = argb(130, 255, 255, 255),  // 51% white
                primaryShadowColor = argb(210, 0, 0, 0),
                secondaryShadowColor = argb(170, 0, 0, 0),
                badgeBgColor = argb(52, 255, 255, 255),
                badgeBorderColor = argb(76, 255, 255, 255),
                badgeTextColor = argb(245, 255, 255, 255)
            )
        } else {
            val lightTop = argb(
                255,
                blendChannel(246, r, 0.18f),
                blendChannel(247, g, 0.18f),
                blendChannel(251, b, 0.20f)
            )
            ThemeSpec(
                isDarkMode = false,
                bgTopColor = lightTop,
                bgMidColor = argb(255, 238, 242, 248),
                bgBottomColor = argb(255, 229, 235, 244),
                coverScrimTop = argb(218, 246, 248, 252),
                coverScrimMid = argb(226, 241, 244, 250),
                coverScrimBottom = argb(238, 234, 239, 247),
                primaryTextColor = argb(255, 16, 19, 28),
                secondaryTextColor = argb(178, 16, 19, 28), // 70% dark ink
                tertiaryTextColor = argb(138, 16, 19, 28),  // 54% dark ink
                primaryShadowColor = argb(72, 255, 255, 255),
                secondaryShadowColor = argb(52, 255, 255, 255),
                badgeBgColor = argb(30, 16, 19, 28),
                badgeBorderColor = argb(52, 16, 19, 28),
                badgeTextColor = argb(236, 16, 19, 28)
            )
        }
    }

    fun buildArtAuthority(packageName: String): String = "$packageName.autolyrics.art"

    fun buildArtUriString(authority: String, version: Long): String {
        val safeVersion = version.coerceAtLeast(1L)
        return "content://$authority/art/$safeVersion"
    }

    /**
     * AA 18.3+ Media Card policy: never send both inline METADATA_KEY_ALBUM_ART bitmap
     * and versioned *_URI fields together, as inline bitmaps can get cached/throttled
     * over Binder and freeze artwork updates after verse 1-2.
     */
    fun hasInlineBitmapConflict(hasArtUri: Boolean, hasInlineBitmap: Boolean): Boolean {
        return hasArtUri && hasInlineBitmap
    }

    fun resolveDisplayTitle(title: String?): String =
        title?.trim().takeUnless { it.isNullOrEmpty() } ?: "BitChord Lyrics"

    fun resolveDisplaySubtitle(artist: String?): String =
        artist?.trim().takeUnless { it.isNullOrEmpty() } ?: "BitChord"

    fun formatTrackAlbum(title: String?, artist: String?): String {
        val cleanTitle = title?.trim().orEmpty()
        val cleanArtist = artist?.trim().orEmpty()
        return when {
            cleanTitle.isNotEmpty() && cleanArtist.isNotEmpty() -> "$cleanTitle • $cleanArtist"
            cleanTitle.isNotEmpty() -> cleanTitle
            cleanArtist.isNotEmpty() -> cleanArtist
            else -> "BitChord Lyrics"
        }
    }

    fun buildMediaCardId(trackKey: String, lineIndex: Int, artVersion: Long): String {
        val safeKey = trackKey.trim().ifEmpty { "idle" }
        val safeVersion = artVersion.coerceAtLeast(1L)
        return "$safeKey|$lineIndex|$safeVersion"
    }

    /**
     * AA 18.3+ Media Card title policy: ALWAYS use the real track title
     * (never place lyric text inside METADATA_KEY_TITLE).
     */
    fun resolveMediaCardTitle(trackTitle: String?): String = resolveDisplayTitle(trackTitle)

    /**
     * AA 18.3+ Media Card artist policy: ALWAYS use the real track artist.
     */
    fun resolveMediaCardArtist(artist: String?): String = resolveDisplaySubtitle(artist)

    /**
     * AA 18.3+ Media Card lyric slot (DISPLAY_SUBTITLE / ALBUM):
     * shows the active lyric line cleanly, falling back to track/artist when no lyric is active.
     */
    fun resolveMediaCardLyricSubtitle(
        activeLyric: String?,
        trackTitle: String?,
        artist: String?
    ): String {
        val cleanActive = cleanActiveLineText(activeLyric.orEmpty())
        if (cleanActive.isNotEmpty()) return cleanActive
        return formatTrackAlbum(trackTitle, artist)
    }

    fun buildMediaCardMetadata(
        trackKey: String,
        lineIndex: Int,
        trackTitle: String?,
        artist: String?,
        activeLyric: String?,
        artAuthority: String,
        artVersion: Long
    ): MediaCardMetadata {
        val cleanTitle = resolveMediaCardTitle(trackTitle)
        val cleanArtist = resolveMediaCardArtist(artist)
        val lyricSlot = resolveMediaCardLyricSubtitle(activeLyric, trackTitle, artist)
        return MediaCardMetadata(
            mediaId = buildMediaCardId(trackKey, lineIndex, artVersion),
            title = cleanTitle,
            artist = cleanArtist,
            album = lyricSlot,
            displayTitle = cleanTitle,
            displaySubtitle = lyricSlot,
            artUri = buildArtUriString(artAuthority, artVersion)
        )
    }

    fun cleanActiveLineText(currLyric: String): String {
        return currLyric.trim().removePrefix("▶").trim()
    }

    fun selectWidgetLayoutMode(minWidthDp: Int, minHeightDp: Int): WidgetLayoutMode {
        if (minWidthDp <= 0 && minHeightDp <= 0) return WidgetLayoutMode.FULL
        val isShort = minHeightDp in 1..COMPACT_HEIGHT_THRESHOLD_DP
        val isNarrow = minWidthDp in 1..COMPACT_WIDTH_THRESHOLD_DP
        return if (isShort || isNarrow) WidgetLayoutMode.COMPACT else WidgetLayoutMode.FULL
    }

    fun formatTimeMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return "$minutes:${seconds.toString().padStart(2, '0')}"
    }

    fun formatWidgetProgressRight(positionMs: Long, durationMs: Long): String {
        val safeDur = durationMs.coerceAtLeast(0L)
        val safePos = if (safeDur > 0L) positionMs.coerceIn(0L, safeDur) else positionMs.coerceAtLeast(0L)
        val elapsed = formatTimeMs(safePos)
        return if (safeDur > 0L) {
            "$elapsed / ${formatTimeMs(safeDur)}"
        } else {
            "$elapsed / 0:00"
        }
    }

    fun computeProgressPermille(positionMs: Long, durationMs: Long): Int {
        if (durationMs <= 0L) return 0
        val clamped = positionMs.coerceIn(0L, durationMs)
        return ((clamped * 1000L) / durationMs).toInt().coerceIn(0, 1000)
    }

    fun formatWidgetLines(state: AutoLyricsState?): WidgetLyricsLines {
        if (state == null || (state.title.isBlank() && state.curr.isBlank())) {
            return WidgetLyricsLines(
                prevLine = "",
                activeLine = WIDGET_IDLE_SUBTITLE,
                nextLine1 = "Avvia un brano per i testi sincronizzati",
                nextLine2 = "",
                isIdle = true,
                showActiveIndicator = false
            )
        }

        val prev = state.prev1.trim()
        val curr = cleanActiveLineText(state.curr)
        val next1 = state.next1.trim()
        val next2 = state.next2.trim()

        if (curr.isEmpty() && prev.isEmpty() && next1.isEmpty()) {
            val statusText = if (state.isPlaying) {
                WIDGET_IDLE_SUBTITLE
            } else {
                "In pausa"
            }
            return WidgetLyricsLines(
                prevLine = "",
                activeLine = statusText,
                nextLine1 = formatTrackAlbum(state.title, state.artist),
                nextLine2 = "",
                isIdle = true,
                showActiveIndicator = false
            )
        }

        val hasActiveLyric = curr.isNotEmpty()
        val activeDisplay = if (hasActiveLyric) {
            curr
        } else if (!state.isPlaying) {
            "In pausa"
        } else {
            "• • •"
        }

        return WidgetLyricsLines(
            prevLine = prev,
            activeLine = activeDisplay,
            nextLine1 = next1,
            nextLine2 = next2,
            isIdle = false,
            showActiveIndicator = hasActiveLyric
        )
    }

    fun shouldRunAutoLyricsScreenOffTicker(
        isPlaying: Boolean,
        isScreenOn: Boolean,
        isAutoConnected: Boolean,
        hasActiveWidgets: Boolean
    ): Boolean {
        return isPlaying && !isScreenOn && (isAutoConnected || hasActiveWidgets)
    }

    private fun blendChannel(base: Int, tint: Int, weight: Float): Int {
        return (base * (1f - weight) + tint * weight).roundToInt().coerceIn(0, 255)
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int {
        return ((a and 0xFF) shl 24) or
            ((r and 0xFF) shl 16) or
            ((g and 0xFF) shl 8) or
            (b and 0xFF)
    }
}
