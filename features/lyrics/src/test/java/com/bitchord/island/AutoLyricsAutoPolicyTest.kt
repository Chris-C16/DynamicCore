package com.bitchord.island

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AutoLyricsAutoPolicyTest {

    @Before
    fun setUp() {
        AutoLyricsBridge.resetForTests()
    }

    @After
    fun tearDown() {
        AutoLyricsBridge.resetForTests()
    }

    @Test
    fun clientValidator_allowsAndroidAutoAndDhuInRelease() {
        assertTrue(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "com.google.android.projection.gearhead",
                clientUid = 10200,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = false
            )
        )
        assertTrue(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "com.google.android.autosimulator",
                clientUid = 10201,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = false
            )
        )
        assertTrue(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "com.android.systemui",
                clientUid = 10202,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = false
            )
        )
        assertTrue(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "com.dynamiccore.app",
                clientUid = 10203,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = false
            )
        )
        assertTrue(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "unknown.system.caller",
                clientUid = 1000,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = false
            )
        )
    }

    @Test
    fun clientValidator_rejectsUnknownCallerInReleaseButAllowsInDebug() {
        assertFalse(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "com.untrusted.random.app",
                clientUid = 10999,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = false
            )
        )
        assertFalse(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "",
                clientUid = 10999,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = false
            )
        )
        assertTrue(
            AutoLyricsAutoPolicy.isAllowedMediaClient(
                clientPackageName = "com.untrusted.random.app",
                clientUid = 10999,
                ownPackageName = "com.dynamiccore.app",
                isDebugBuild = true
            )
        )
    }

    @Test
    fun artSizeHint_clampsToCrispSquareRange() {
        assertEquals(AutoLyricsAutoPolicy.DEFAULT_ART_SIZE_PX, AutoLyricsAutoPolicy.resolveArtSizePx(null))
        assertEquals(AutoLyricsAutoPolicy.DEFAULT_ART_SIZE_PX, AutoLyricsAutoPolicy.resolveArtSizePx(0))
        assertEquals(AutoLyricsAutoPolicy.DEFAULT_ART_SIZE_PX, AutoLyricsAutoPolicy.resolveArtSizePx(-128))
        assertEquals(AutoLyricsAutoPolicy.MIN_ART_SIZE_PX, AutoLyricsAutoPolicy.resolveArtSizePx(120))
        assertEquals(384, AutoLyricsAutoPolicy.resolveArtSizePx(384))
        assertEquals(AutoLyricsAutoPolicy.MAX_ART_SIZE_PX, AutoLyricsAutoPolicy.resolveArtSizePx(1024))
    }

    @Test
    fun squareSafeInsets_leaveRoundedCornerClearanceForFloatingMediaCard() {
        val insets = AutoLyricsAutoPolicy.computeSquareSafeInsets(512)
        assertEquals(512, insets.sizePx)
        assertTrue(insets.horizontalMargin >= 50f)
        assertTrue(insets.topMargin >= 60f)
        assertTrue(insets.bottomMargin >= 60f)
        assertTrue(insets.usableWidth in 380..410)
        assertTrue(insets.safeHeight in 370f..390f)
    }

    @Test
    fun themeSpec_adaptsContrastBetweenDarkAndLightMode() {
        val accent = 0xFF3388FF.toInt()
        val dark = AutoLyricsAutoPolicy.resolveThemeSpec(isDarkMode = true, accentColor = accent)
        val light = AutoLyricsAutoPolicy.resolveThemeSpec(isDarkMode = false, accentColor = accent)

        assertTrue(dark.isDarkMode)
        assertFalse(light.isDarkMode)
        assertNotEquals(dark.bgMidColor, light.bgMidColor)
        assertNotEquals(dark.primaryTextColor, light.primaryTextColor)

        // Dark mode: dark background + bright text
        assertTrue(luminance(dark.bgBottomColor) < 30)
        assertTrue(luminance(dark.primaryTextColor) > 240)

        // Light mode: light background + dark ink text
        assertTrue(luminance(light.bgBottomColor) > 220)
        assertTrue(luminance(light.primaryTextColor) < 40)
    }

    @Test
    fun artUriAndMetadataHelpers_formatCleanlyAndAvoidInlineBitmapConflict() {
        val authority = AutoLyricsAutoPolicy.buildArtAuthority("com.dynamiccore.app")
        assertEquals("com.dynamiccore.app.autolyrics.art", authority)
        assertEquals(
            "content://com.dynamiccore.app.autolyrics.art/art/7",
            AutoLyricsAutoPolicy.buildArtUriString(authority, 7L)
        )
        assertEquals(
            "content://com.dynamiccore.app.autolyrics.art/art/1",
            AutoLyricsAutoPolicy.buildArtUriString(authority, 0L)
        )
        assertFalse(
            AutoLyricsAutoPolicy.hasInlineBitmapConflict(hasArtUri = true, hasInlineBitmap = false)
        )
        assertTrue(
            AutoLyricsAutoPolicy.hasInlineBitmapConflict(hasArtUri = true, hasInlineBitmap = true)
        )

        assertEquals("BitChord Lyrics", AutoLyricsAutoPolicy.resolveDisplayTitle("   "))
        assertEquals("BitChord", AutoLyricsAutoPolicy.resolveDisplaySubtitle(null))
        assertEquals("Starboy", AutoLyricsAutoPolicy.resolveDisplayTitle("  Starboy "))
        assertEquals("The Weeknd", AutoLyricsAutoPolicy.resolveDisplaySubtitle("The Weeknd"))
        assertEquals("Starboy • The Weeknd", AutoLyricsAutoPolicy.formatTrackAlbum("Starboy", "The Weeknd"))

        // AA 18.3+ Media Card metadata: title/artist MUST stay real track info, NEVER lyric text
        val cardV1 = AutoLyricsAutoPolicy.buildMediaCardMetadata(
            trackKey = "starboy|the weeknd",
            lineIndex = 0,
            trackTitle = "Starboy",
            artist = "The Weeknd",
            activeLyric = "I'm a motherfuckin' starboy",
            artAuthority = authority,
            artVersion = 1L
        )
        assertEquals("Starboy", cardV1.title)
        assertEquals("Starboy", cardV1.displayTitle)
        assertEquals("The Weeknd", cardV1.artist)
        assertEquals("I'm a motherfuckin' starboy", cardV1.displaySubtitle)
        assertEquals("I'm a motherfuckin' starboy", cardV1.album)
        assertNotEquals(cardV1.title, cardV1.displaySubtitle)
        assertEquals("starboy|the weeknd|0|1", cardV1.mediaId)
        assertEquals("content://com.dynamiccore.app.autolyrics.art/art/1", cardV1.artUri)

        // Verse transition rotates MEDIA_ID and versioned URI while keeping real title/artist
        val cardV2 = AutoLyricsAutoPolicy.buildMediaCardMetadata(
            trackKey = "starboy|the weeknd",
            lineIndex = 1,
            trackTitle = "Starboy",
            artist = "The Weeknd",
            activeLyric = "▶ Look what you've done",
            artAuthority = authority,
            artVersion = 2L
        )
        assertEquals("Starboy", cardV2.title)
        assertEquals("The Weeknd", cardV2.artist)
        assertEquals("Look what you've done", cardV2.displaySubtitle)
        assertEquals("Look what you've done", cardV2.album)
        assertFalse(cardV2.displaySubtitle.contains("▶"))
        assertNotEquals(cardV1.mediaId, cardV2.mediaId)
        assertNotEquals(cardV1.artUri, cardV2.artUri)
        assertEquals("starboy|the weeknd|1|2", cardV2.mediaId)
        assertEquals("content://com.dynamiccore.app.autolyrics.art/art/2", cardV2.artUri)

        // Blank active lyric falls back cleanly to track • artist in subtitle/album
        val cardBlank = AutoLyricsAutoPolicy.buildMediaCardMetadata(
            trackKey = "starboy|the weeknd",
            lineIndex = 2,
            trackTitle = "Starboy",
            artist = "The Weeknd",
            activeLyric = "   ",
            artAuthority = authority,
            artVersion = 3L
        )
        assertEquals("Starboy", cardBlank.title)
        assertEquals("The Weeknd", cardBlank.artist)
        assertEquals("Starboy • The Weeknd", cardBlank.displaySubtitle)
        assertEquals("Starboy • The Weeknd", cardBlank.album)
    }

    @Test
    fun widgetLayoutMode_selectsFullForHome4x3AndCompactForShortOrDashboardSlots() {
        // Home 4x3 typical sizes -> FULL
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.FULL,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 280, minHeightDp = 220)
        )
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.FULL,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 250, minHeightDp = 180)
        )
        // Unmeasured default -> FULL
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.FULL,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 0, minHeightDp = 0)
        )

        // Short slots / Android Auto Dashboard widgets -> COMPACT
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.COMPACT,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 280, minHeightDp = 140)
        )
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.COMPACT,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 320, minHeightDp = 160)
        )
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.COMPACT,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 250, minHeightDp = 110)
        )

        // Narrow slots -> COMPACT
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.COMPACT,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 180, minHeightDp = 200)
        )
        assertEquals(
            AutoLyricsAutoPolicy.WidgetLayoutMode.COMPACT,
            AutoLyricsAutoPolicy.selectWidgetLayoutMode(minWidthDp = 210, minHeightDp = 180)
        )
    }

    @Test
    fun bridgePropagation_continuesAcrossLines0To3WhenScreenOffWithAutoOrWidgetActive() {
        // Screen off, not in Android car UI mode, but Android Auto connected -> ticker MUST stay alive
        AutoLyricsBridge.setAutoConnected(true)
        assertTrue(
            AutoLyricsBridge.shouldKeepBackgroundTickerAlive(
                isPlaying = true,
                isScreenOn = false,
                isCarMode = false
            )
        )
        assertTrue(
            AutoLyricsAutoPolicy.shouldRunAutoLyricsScreenOffTicker(
                isPlaying = true,
                isScreenOn = false,
                isAutoConnected = true,
                hasActiveWidgets = false
            )
        )

        // Screen off, Auto disconnected, but Widget active -> ticker MUST still stay alive
        AutoLyricsBridge.setAutoConnected(false)
        AutoLyricsBridge.setActiveWidgetCount(1)
        assertTrue(
            AutoLyricsBridge.shouldKeepBackgroundTickerAlive(
                isPlaying = true,
                isScreenOn = false,
                isCarMode = false
            )
        )
        assertTrue(
            AutoLyricsAutoPolicy.shouldRunAutoLyricsScreenOffTicker(
                isPlaying = true,
                isScreenOn = false,
                isAutoConnected = false,
                hasActiveWidgets = true
            )
        )

        // Screen off, no Auto and no Widgets -> ticker stops to save battery
        AutoLyricsBridge.setActiveWidgetCount(0)
        assertFalse(
            AutoLyricsBridge.shouldKeepBackgroundTickerAlive(
                isPlaying = true,
                isScreenOn = false,
                isCarMode = false
            )
        )

        // Verify continuous propagation lineIndex 0 -> 1 -> 2 -> 3 to multiple consumers (Auto + Widget)
        val autoReceived = mutableListOf<Int>()
        val widgetReceived = mutableListOf<Int>()
        val autoListener: (AutoLyricsState?) -> Unit = { it?.let { s -> autoReceived.add(s.lineIndex) } }
        val widgetListener: (AutoLyricsState?) -> Unit = { it?.let { s -> widgetReceived.add(s.lineIndex) } }
        AutoLyricsBridge.registerListener(autoListener)
        AutoLyricsBridge.registerListener(widgetListener)

        val verses = listOf("Strofa 1", "Strofa 2", "Strofa 3", "Strofa 4", "Strofa 5")
        for (idx in 0..3) {
            AutoLyricsBridge.publish(
                AutoLyricsState(
                    trackKey = "starboy|the weeknd",
                    lineIndex = idx,
                    title = "Starboy",
                    artist = "The Weeknd",
                    durationMs = 195_000L,
                    positionMs = (idx + 1) * 4_000L,
                    isPlaying = true,
                    prev2 = verses.getOrElse(idx - 2) { "" },
                    prev1 = verses.getOrElse(idx - 1) { "" },
                    curr = verses[idx],
                    next1 = verses.getOrElse(idx + 1) { "" },
                    next2 = verses.getOrElse(idx + 2) { "" },
                    cover = null,
                    palette = CoverPalette(),
                    accentColor = 0xFFE53935.toInt()
                )
            )
        }

        assertEquals(listOf(0, 1, 2, 3), autoReceived)
        assertEquals(listOf(0, 1, 2, 3), widgetReceived)
        assertEquals(3, AutoLyricsBridge.currentState?.lineIndex)
        assertEquals("Strofa 4", AutoLyricsBridge.currentState?.currentLine)
        assertEquals("Strofa 3", AutoLyricsBridge.currentState?.prevLine)
        assertEquals("Strofa 5", AutoLyricsBridge.currentState?.nextLine1)
    }

    @Test
    fun widgetFormatting_formatsFourLinesAndProgressCleanly() {
        val state = AutoLyricsState(
            trackKey = "track|artist",
            lineIndex = 2,
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 195_000L, // 3:15
            positionMs = 48_000L,  // 0:48
            isPlaying = true,
            prev2 = "I've been tryna call",
            prev1 = "I've been on my own for long enough",
            curr = "Maybe you can show me how to love",
            next1 = "Maybe I'm going through withdrawals",
            next2 = "You don't even have to do too much",
            cover = null,
            palette = CoverPalette(),
            accentColor = 0xFFFF5722.toInt()
        )

        val lines = AutoLyricsAutoPolicy.formatWidgetLines(state)
        assertFalse(lines.isIdle)
        assertTrue(lines.showActiveIndicator)
        assertEquals("I've been on my own for long enough", lines.prevLine)
        assertEquals("Maybe you can show me how to love", lines.activeLine)
        assertFalse(lines.activeLine.contains("▶"))
        assertEquals("Maybe I'm going through withdrawals", lines.nextLine1)
        assertEquals("You don't even have to do too much", lines.nextLine2)

        assertEquals("0:48", AutoLyricsAutoPolicy.formatTimeMs(48_000L))
        assertEquals("3:15", AutoLyricsAutoPolicy.formatTimeMs(195_000L))
        assertEquals("0:48 / 3:15", AutoLyricsAutoPolicy.formatWidgetProgressRight(48_000L, 195_000L))
        assertEquals(246, AutoLyricsAutoPolicy.computeProgressPermille(48_000L, 195_000L))

        val idleLines = AutoLyricsAutoPolicy.formatWidgetLines(null)
        assertTrue(idleLines.isIdle)
        assertFalse(idleLines.showActiveIndicator)
        assertEquals(AutoLyricsAutoPolicy.WIDGET_IDLE_SUBTITLE, idleLines.activeLine)
    }

    private fun luminance(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return ((299 * r + 587 * g + 114 * b) / 1000)
    }
}
