package com.bitchord.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {

    @Suppress("UNCHECKED_CAST")
    private fun invokeParseTtmlLyrics(ttml: String): List<LyricLine> {
        val method = LyricsRepository::class.java.getDeclaredMethod("parseTtmlLyrics", String::class.java)
        method.isAccessible = true
        return method.invoke(LyricsRepository, ttml) as List<LyricLine>
    }

    private fun invokeParseTtmlTimestampMs(raw: String): Long? {
        val method = LyricsRepository::class.java.getDeclaredMethod("parseTtmlTimestampMs", String::class.java)
        method.isAccessible = true
        return method.invoke(LyricsRepository, raw) as Long?
    }

    @Suppress("UNCHECKED_CAST")
    private fun invokeParseQrcOrMixedLyrics(raw: String): List<LyricLine> {
        val method = LyricsRepository::class.java.getDeclaredMethod("parseQrcOrMixedLyrics", String::class.java)
        method.isAccessible = true
        return method.invoke(LyricsRepository, raw) as List<LyricLine>
    }

    // -------------------------------------------------------------------------
    // LRC Parser Tests
    // -------------------------------------------------------------------------

    @Test
    fun parseLrc_standardTimestampsAndMetadataIgnored() {
        val lrc = """
            [ar:Test Artist]
            [ti:Test Song]
            [al:Test Album]
            [offset:0]
            [00:01.5]Decisecond line
            [00:03.25]Centisecond line
            [00:06.125]Millisecond line
            [00:09:50]Colon separator line
            [01:02]Whole second line
        """.trimIndent()

        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(5, lines.size)

        assertEquals(1_500L, lines[0].startMs)
        assertEquals(3_250L, lines[0].endMs)
        assertEquals("Decisecond line", lines[0].fullText)
        assertFalse(lines[0].hasWordTimestamps)

        assertEquals(3_250L, lines[1].startMs)
        assertEquals(6_125L, lines[1].endMs)
        assertEquals("Centisecond line", lines[1].fullText)

        assertEquals(6_125L, lines[2].startMs)
        assertEquals(9_500L, lines[2].endMs)
        assertEquals("Millisecond line", lines[2].fullText)

        assertEquals(9_500L, lines[3].startMs)
        assertEquals(62_000L, lines[3].endMs)
        assertEquals("Colon separator line", lines[3].fullText)

        assertEquals(62_000L, lines[4].startMs)
        assertEquals(66_500L, lines[4].endMs) // default +4500ms on last line
        assertEquals("Whole second line", lines[4].fullText)
    }

    @Test
    fun parseLrc_multipleTimestampsPerLineAreExpandedAndSorted() {
        val lrc = """
            [00:30.00]Bridge line
            [00:10.00][00:45.50]Repeated chorus
            [00:20.00]Verse two
        """.trimIndent()

        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(4, lines.size)
        assertEquals(listOf(10_000L, 20_000L, 30_000L, 45_500L), lines.map { it.startMs })
        assertEquals("Repeated chorus", lines[0].fullText)
        assertEquals("Verse two", lines[1].fullText)
        assertEquals("Bridge line", lines[2].fullText)
        assertEquals("Repeated chorus", lines[3].fullText)
    }

    @Test
    fun parseLrc_enhancedWordSyncedFormatParsesWordsAndLeadingText() {
        val lrc = """
            [00:05.00]Lead <00:05.30>me <00:05.80>into <00:06.40>light
            [00:08.00]<00:08.00>Stay <00:08.50>here
        """.trimIndent()

        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(2, lines.size)

        val first = lines[0]
        assertTrue(first.hasWordTimestamps)
        assertEquals("Lead me into light", first.fullText)
        assertEquals(4, first.words.size)
        assertEquals("Lead ", first.words[0].text)
        assertEquals(5_000L, first.words[0].startMs)
        assertEquals(5_300L, first.words[0].endMs)
        assertEquals("me ", first.words[1].text)
        assertEquals(5_300L, first.words[1].startMs)
        assertEquals(5_800L, first.words[1].endMs)
        assertEquals("light", first.words[3].text)
        assertEquals(6_400L, first.words[3].startMs)
        assertEquals(8_000L, first.words[3].endMs)

        val second = lines[1]
        assertTrue(second.hasWordTimestamps)
        assertEquals("Stay here", second.fullText)
        assertEquals(2, second.words.size)
        assertEquals(8_000L, second.words[0].startMs)
        assertEquals(8_500L, second.words[0].endMs)
    }

    @Test
    fun parseLrc_inlineTranslationCaretSeparator() {
        val lrc = """
            [00:02.00]L'amore è così ^ Love is like this
            [00:06.00]Solo testo ^   
            [00:10.00]Senza traduzione
        """.trimIndent()

        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(3, lines.size)
        assertEquals("L'amore è così", lines[0].fullText)
        assertEquals("Love is like this", lines[0].translation)
        assertEquals("Solo testo", lines[1].fullText)
        assertNull(lines[1].translation)
        assertEquals("Senza traduzione", lines[2].fullText)
        assertNull(lines[2].translation)
    }

    @Test
    fun parseLrc_preservesAccentsUnicodeScriptsAndEmojis() {
        val lrc = """
            [00:01.00]Café crème à l'été 🔥✨
            [00:04.00]Perché così già più virtù 🎶
            [00:07.00]夜に駆ける 🌙
            [00:10.00]مرحبا بالعالم ❤️
        """.trimIndent()

        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(4, lines.size)
        assertEquals("Café crème à l'été 🔥✨", lines[0].fullText)
        assertEquals("Perché così già più virtù 🎶", lines[1].fullText)
        assertEquals("夜に駆ける 🌙", lines[2].fullText)
        assertEquals("مرحبا بالعالم ❤️", lines[3].fullText)
        assertTrue(isRtlText(lines[3].fullText))
        assertFalse(isRtlText(lines[0].fullText))
    }

    @Test
    fun parseLrc_instrumentalBlankLinesAndMalformedInputs() {
        // Pure instrumental / empty timestamps produce empty list
        val emptyTimestamps = """
            [00:05.00]
            [00:10.00]   
            [00:15.50]
        """.trimIndent()
        assertTrue(LyricsRepository.parseLrc(emptyTimestamps).isEmpty())

        // Instrumental symbol & section marker remain parseable without crashing
        val instrumentalMarkers = """
            [00:10.00]♪
            [00:20.00](Instrumental)
            [00:35.00]Final vocal line
        """.trimIndent()
        val parsed = LyricsRepository.parseLrc(instrumentalMarkers)
        assertEquals(3, parsed.size)
        assertEquals("♪", parsed[0].fullText)
        assertEquals("(Instrumental)", parsed[1].fullText)

        // Section header (Instrumental) must NOT be reclassified as SECONDARY by withBackgroundVocals()
        val processed = parsed.withBackgroundVocals()
        assertEquals(VocalRole.PRIMARY, processed[1].vocalRole)

        // Completely empty / malformed inputs never throw
        assertTrue(LyricsRepository.parseLrc("").isEmpty())
        assertTrue(LyricsRepository.parseLrc("   \n\t\n  ").isEmpty())
        assertTrue(LyricsRepository.parseLrc("plain text without any timestamps\nsecond line").isEmpty())
        assertTrue(LyricsRepository.parseLrc("[xx:yy.zz]Invalid numbers\n[99:99:99:99]Too many parts").isEmpty())
    }

    // -------------------------------------------------------------------------
    // TTML Parser Tests
    // -------------------------------------------------------------------------

    @Test
    fun parseTtml_wordSyncedWithSpacesAndXmlEntities() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:01.000" end="00:04.000" ttm:agent="v1">
                    <span begin="00:01.000" end="00:01.600">Don&apos;t</span>
                    <span begin="00:01.650" end="00:02.300">stop</span>
                    <span begin="00:02.350" end="00:03.900">&quot;believin&#39;&quot; &amp; café 🎵</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val lines = invokeParseTtmlLyrics(ttml)
        assertEquals(1, lines.size)
        val line = lines.single()
        assertTrue(line.hasWordTimestamps)
        assertEquals(VocalRole.PRIMARY, line.vocalRole)
        assertEquals(0, line.voiceSlot)
        assertEquals(1_000L, line.startMs)
        assertEquals(4_000L, line.endMs)
        assertEquals("Don't stop \"believin'\" & café 🎵", line.fullText)
        assertEquals(3, line.words.size)
        assertEquals("Don't", line.words[0].text)
        assertEquals(1_000L, line.words[0].startMs)
        assertEquals(1_600L, line.words[0].endMs)
    }

    @Test
    fun parseTtml_mergesAdjacentSyllablesIntoSingleWordWithCharsSungInterpolation() {
        val ttml = """
            <p begin="1.0s" end="3.5s">
              <span begin="1.0s" end="1.4s">Beau</span><span begin="1.4s" end="1.8s">ti</span><span begin="1.8s" end="2.4s">ful</span> <span begin="2.5s" end="3.4s">day</span>
            </p>
        """.trimIndent()

        val lines = invokeParseTtmlLyrics(ttml)
        assertEquals(1, lines.size)
        val words = lines.single().words
        assertEquals(2, words.size)

        val beautiful = words[0]
        assertEquals("Beautiful", beautiful.text)
        assertEquals(1_000L, beautiful.startMs)
        assertEquals(2_400L, beautiful.endMs)
        assertEquals(3, beautiful.syllables.size)
        assertEquals(0, beautiful.syllables[0].startChar)
        assertEquals(4, beautiful.syllables[0].endChar)
        assertEquals(4, beautiful.syllables[1].startChar)
        assertEquals(6, beautiful.syllables[1].endChar)
        assertEquals(6, beautiful.syllables[2].startChar)
        assertEquals(9, beautiful.syllables[2].endChar)

        // Verify charsSungAt across boundaries and mid-syllable
        assertEquals(0f, beautiful.charsSungAt(999L), 0.001f)
        assertEquals(0f, beautiful.charsSungAt(1_000L), 0.001f)
        assertEquals(2f, beautiful.charsSungAt(1_200L), 0.01f) // half of "Beau" (4 chars)
        assertEquals(5f, beautiful.charsSungAt(1_600L), 0.01f) // "Beau" (4) + half of "ti" (1)
        assertEquals(9f, beautiful.charsSungAt(2_400L), 0.001f)
        assertEquals(9f, beautiful.charsSungAt(5_000L), 0.001f)
    }

    @Test
    fun parseTtml_duetAgentsBackgroundVocalsAndStripsTranslationRoman() {
        val ttml = """
            <p begin="00:10.000" end="00:15.000" ttm:agent="v1">
              <span begin="00:10.000" end="00:11.500">Main</span>
              <span begin="00:11.500" end="00:13.000">line</span>
              <span ttm:role="x-bg" begin="00:12.500" end="00:14.800">(echo now)</span>
              <span ttm:role="x-translation">Linea principale</span>
              <span ttm:role="x-roman">mein rain</span>
            </p>
            <p begin="00:15.500" end="00:18.500" ttm:agent="v2">
              <span begin="00:15.500" end="00:17.000">Duet</span>
              <span begin="00:17.000" end="00:18.500">answer</span>
            </p>
            <p begin="00:19.000" end="00:21.000" agent="v3">Third voice solo</p>
        """.trimIndent()

        val lines = invokeParseTtmlLyrics(ttml)
        assertEquals(4, lines.size)

        val primary = lines[0]
        assertEquals(VocalRole.PRIMARY, primary.vocalRole)
        assertEquals(0, primary.voiceSlot)
        assertEquals("Main line", primary.fullText)
        assertEquals("echo now", primary.subText)
        assertFalse(primary.fullText.contains("Linea principale"))
        assertFalse(primary.fullText.contains("mein rain"))

        val bg = lines[1]
        assertEquals(VocalRole.SECONDARY, bg.vocalRole)
        assertEquals("echo now", bg.fullText)
        assertTrue(bg.hasWordTimestamps)
        assertEquals(12_500L, bg.startMs)
        assertEquals(14_800L, bg.endTimeMs)

        val duetV2 = lines[2]
        assertEquals(VocalRole.DUET_ALT, duetV2.vocalRole)
        assertEquals(1, duetV2.voiceSlot)
        assertEquals("Duet answer", duetV2.fullText)
        assertTrue(duetV2.hasWordTimestamps)

        val duetV3 = lines[3]
        assertEquals(VocalRole.DUET_ALT, duetV3.vocalRole)
        assertEquals(2, duetV3.voiceSlot)
        assertEquals("Third voice solo", duetV3.fullText)
        assertFalse(duetV3.hasWordTimestamps)
    }

    @Test
    fun parseTtml_timestampFormatsDurFallbackAndMalformedXml() {
        assertEquals(750L, invokeParseTtmlTimestampMs("750ms"))
        assertEquals(2_500L, invokeParseTtmlTimestampMs("2.5s"))
        assertEquals(12_340L, invokeParseTtmlTimestampMs("12.34"))
        assertEquals(90_500L, invokeParseTtmlTimestampMs("01:30.500"))
        assertEquals(90_500L, invokeParseTtmlTimestampMs("01:30,500"))
        assertEquals(3_661_250L, invokeParseTtmlTimestampMs("01:01:01.250"))
        assertNull(invokeParseTtmlTimestampMs(""))
        assertNull(invokeParseTtmlTimestampMs("   "))
        assertNull(invokeParseTtmlTimestampMs("not-a-time"))
        assertNull(invokeParseTtmlTimestampMs("1:2:3:4"))

        // dur fallback when end attribute is omitted, plus empty instrumental <p>
        val ttml = """
            <p begin="00:05.000" dur="00:02.500">With duration</p>
            <p begin="00:08.000" end="00:10.000">   </p>
            <p end="00:12.000">Missing begin</p>
        """.trimIndent()
        val lines = invokeParseTtmlLyrics(ttml)
        assertEquals(1, lines.size)
        assertEquals("With duration", lines[0].fullText)
        assertEquals(5_000L, lines[0].startMs)
        assertEquals(7_500L, lines[0].endMs)

        // Malformed / empty XML returns empty list safely
        assertTrue(invokeParseTtmlLyrics("").isEmpty())
        assertTrue(invokeParseTtmlLyrics("<tt><body><p begin='bad'>broken").isEmpty())
    }

    // -------------------------------------------------------------------------
    // QRC & Mixed Format Tests (non-JSON paths, pure JVM)
    // -------------------------------------------------------------------------

    @Test
    fun parseQrcOrMixedLyrics_parsesQrcTokensAndXmlLyricContentWrapper() {
        val qrc = """
            [1000,2000]Ciao (1000,500)mondo(1500,1000)
            [4000,1800]Buona (4000,600)sera(4600,900)
        """.trimIndent()

        val lines = invokeParseQrcOrMixedLyrics(qrc)
        assertEquals(2, lines.size)
        assertTrue(lines[0].hasWordTimestamps)
        assertEquals("Ciao mondo", lines[0].fullText)
        assertEquals(1_000L, lines[0].startMs)
        assertEquals(3_000L, lines[0].endMs)
        assertEquals(2, lines[0].words.size)
        assertEquals(1_500L, lines[0].words[1].startMs)
        assertEquals(2_500L, lines[0].words[1].endMs)

        // XML LyricContent="..." wrapper containing QRC lines separated by &#10;
        val xmlWrapped = """
            <QrcInfos><Lyric_1 LyricContent="[2000,1500]Hey (2000,400)you(2400,700)&#10;[4000,1200]Now(4000,900)"/></QrcInfos>
        """.trimIndent()
        val wrappedLines = invokeParseQrcOrMixedLyrics(xmlWrapped)
        assertEquals(2, wrappedLines.size)
        assertEquals("Hey you", wrappedLines[0].fullText)
        assertEquals("Now", wrappedLines[1].fullText)

        assertTrue(invokeParseQrcOrMixedLyrics("").isEmpty())
        assertTrue(invokeParseQrcOrMixedLyrics("   ").isEmpty())
    }

    // -------------------------------------------------------------------------
    // Multi-Vocal Post-Pass & Voice Slot Tagging Tests
    // -------------------------------------------------------------------------

    @Test
    fun withBackgroundVocals_handlesDuetPrefixesVoiceSlotsAndOverlappingAdLibs() {
        val raw = listOf(
            LyricLine(1_000L, 4_500L, "Main singer verse", emptyList()),
            LyricLine(3_000L, 4_000L, "yeah ooh", emptyList()),
            LyricLine(5_000L, 7_500L, "v2: Second singer enters", emptyList()),
            LyricLine(8_000L, 10_500L, "(v3) Third singer joins", emptyList()),
            LyricLine(11_000L, 13_000L, ">> Alternate duet", emptyList()),
            LyricLine(14_000L, 16_000L, "[Chorus]", emptyList())
        )

        val processed = raw.withBackgroundVocals()
        assertEquals(6, processed.size)

        assertEquals(VocalRole.PRIMARY, processed[0].vocalRole)
        assertEquals(VocalRole.SECONDARY, processed[1].vocalRole)
        assertEquals("yeah ooh", processed[1].fullText)

        assertEquals(VocalRole.DUET_ALT, processed[2].vocalRole)
        assertEquals(1, processed[2].voiceSlot)
        assertEquals("Second singer enters", processed[2].fullText)

        assertEquals(VocalRole.DUET_ALT, processed[3].vocalRole)
        assertEquals(2, processed[3].voiceSlot)
        assertEquals("Third singer joins", processed[3].fullText)

        assertEquals(VocalRole.DUET_ALT, processed[4].vocalRole)
        assertEquals(1, processed[4].voiceSlot)
        assertEquals("Alternate duet", processed[4].fullText)

        // Section header should stay PRIMARY, not SECONDARY
        assertEquals(VocalRole.PRIMARY, processed[5].vocalRole)
    }

    @Test
    fun resolveVoiceSlotFromTag_mapsAllSupportedTagsDeterministically() {
        assertEquals(0, resolveVoiceSlotFromTag(""))
        assertEquals(0, resolveVoiceSlotFromTag("v1"))
        assertEquals(0, resolveVoiceSlotFromTag("main"))
        assertEquals(0, resolveVoiceSlotFromTag("v1000"))
        assertEquals(1, resolveVoiceSlotFromTag("v2"))
        assertEquals(2, resolveVoiceSlotFromTag("v3"))
        assertEquals(3, resolveVoiceSlotFromTag("v4"))
        assertEquals(1, resolveVoiceSlotFromTag("duet"))
        assertEquals(1, resolveVoiceSlotFromTag("female"))
        assertNotNull(resolveActiveVocalFrame(emptyList(), 0L))
    }

    @Test
    fun normalizeWordTimings_handlesEmptyOutOfOrderOverlapsAndEffectiveEndMs() {
        assertTrue(normalizeWordTimings(emptyList()).isEmpty())

        // Out-of-order startMs and overlapping endMs are clamped monotonically without inversions
        val messy = listOf(
            LyricWord("First ", 2_000L, 2_500L),
            LyricWord("second ", 1_800L, 2_100L), // start < prevStart
            LyricWord("third", 2_200L, 2_250L)    // short duration < 150ms
        )
        val norm = normalizeWordTimings(messy, lineEndMs = 2_400L)
        assertEquals(3, norm.size)
        assertEquals(2_000L, norm[0].startMs)
        assertEquals(2_000L, norm[1].startMs)
        assertTrue(norm[0].endMs >= norm[0].startMs + WORD_MIN_VISUAL_DURATION_MS)
        assertTrue(norm[1].endMs >= norm[1].startMs + WORD_MIN_VISUAL_DURATION_MS)
        assertEquals(2_200L, norm[2].startMs)
        // 2200 + 150 = 2350; tail gap to lineEndMs (2400) is 50ms < 80ms -> closed to 2400
        assertEquals(2_400L, norm[2].endMs)

        // gapThresholdMs = 0 disables micro-gap closing
        val noGapClose = normalizeWordTimings(
            words = listOf(LyricWord("A ", 1_000L, 1_200L), LyricWord("B", 1_240L, 1_500L)),
            gapThresholdMs = 0L,
            minDurationMs = 150L
        )
        assertEquals(1_200L, noGapClose[0].endMs)
        assertEquals(1_240L, noGapClose[1].startMs)

        // LyricLine.effectiveEndMs respects max(endMs, endTimeMs, max word endMs, startMs + 250)
        val shortLine = LyricLine(startMs = 5_000L, endMs = 5_050L, fullText = "Hey", words = emptyList())
        assertEquals(5_250L, shortLine.effectiveEndMs)

        val wordExtendedLine = LyricLine(
            startMs = 5_000L,
            endMs = 5_500L,
            endTimeMs = 5_400L,
            fullText = "Hey there",
            words = listOf(LyricWord("Hey ", 5_000L, 5_300L), LyricWord("there", 5_300L, 6_100L))
        )
        assertEquals(6_100L, wordExtendedLine.effectiveEndMs)
    }

    @Test
    fun buildNormalizedCacheKey_handlesDiacriticsFeatTagsAndParentheticalMetadata() {
        val base = LyricsRepository.buildNormalizedCacheKey("È Sempre Bello", "Coez", 204L)
        val decorated = LyricsRepository.buildNormalizedCacheKey(
            "🅴 E Sempre Bello (Deluxe Edition) [Remastered]",
            "Coez feat. Special Guest",
            205L
        )
        assertEquals(base, decorated)
    }
}
