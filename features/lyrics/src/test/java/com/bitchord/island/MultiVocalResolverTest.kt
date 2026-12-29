package com.bitchord.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiVocalResolverTest {

    @Test
    fun withBackgroundVocals_splitsInlineParenthesesWithoutDroppingText() {
        val raw = listOf(
            LyricLine(
                startMs = 1000L,
                endMs = 4000L,
                fullText = "I am falling down (falling down)",
                words = listOf(
                    LyricWord("I ", 1000L, 1300L),
                    LyricWord("am ", 1300L, 1600L),
                    LyricWord("falling ", 1600L, 2100L),
                    LyricWord("down ", 2100L, 2600L),
                    LyricWord("(falling ", 2700L, 3300L),
                    LyricWord("down)", 3300L, 3900L)
                ),
                hasWordTimestamps = true
            )
        )

        val processed = raw.withBackgroundVocals()
        assertEquals(2, processed.size)

        val primary = processed.first { it.vocalRole == VocalRole.PRIMARY }
        val secondary = processed.first { it.vocalRole == VocalRole.SECONDARY }

        assertEquals("I am falling down", primary.fullText)
        assertEquals("falling down", primary.subText)
        assertEquals(2600L, primary.endTimeMs)
        assertEquals("falling down", secondary.fullText)
        assertEquals(2700L, secondary.startMs)
        assertEquals(3900L, secondary.endTimeMs)

        // Quando parte la secondaria (3000ms), la primaria (finita a 2600ms) NON deve essere attiva né ri-animarsi!
        val frameDuringSec = resolveActiveVocalFrame(processed, 3000L)
        assertNull(frameDuringSec.primary)
        assertEquals("falling down", frameDuringSec.background?.fullText)
        assertTrue(frameDuringSec.isOnlySecondaryOrDuet)
    }

    @Test
    fun withBackgroundVocals_detectsDuetMarkersAndFullParenLines() {
        val raw = listOf(
            LyricLine(1000L, 3000L, "First verse line", emptyList()),
            LyricLine(3200L, 5200L, "[v2] Second singer answers", emptyList()),
            LyricLine(3500L, 4800L, "(yeah, yeah)", emptyList())
        )

        val processed = raw.withBackgroundVocals()
        assertEquals(3, processed.size)
        assertEquals(VocalRole.PRIMARY, processed[0].vocalRole)
        assertEquals(VocalRole.DUET_ALT, processed[1].vocalRole)
        assertEquals("Second singer answers", processed[1].fullText)
        assertEquals(VocalRole.SECONDARY, processed[2].vocalRole)
        assertEquals("yeah, yeah", processed[2].fullText)
    }

    @Test
    fun resolveActiveVocalFrame_handlesSoloAndOverlappingVocals() {
        val lines = listOf(
            LyricLine(1000L, 4000L, "Primary one", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 4000L),
            LyricLine(2500L, 4500L, "oh yeah", emptyList(), vocalRole = VocalRole.SECONDARY, endTimeMs = 4500L),
            LyricLine(5000L, 7500L, "Duet solo line", emptyList(), vocalRole = VocalRole.DUET_ALT, endTimeMs = 7500L),
            LyricLine(8000L, 10000L, "Primary two", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 10000L)
        )

        // 1. Solo PRIMARY
        val f1 = resolveActiveVocalFrame(lines, 1500L)
        assertEquals("Primary one", f1.primary?.fullText)
        assertNull(f1.duet)
        assertNull(f1.background)
        assertFalse(f1.hasOverlap)
        assertEquals("Duet solo line", f1.nextLine?.fullText)

        // 2. Sovrapposizione PRIMARY + SECONDARY
        val f2 = resolveActiveVocalFrame(lines, 3000L)
        assertEquals("Primary one", f2.primary?.fullText)
        assertEquals("oh yeah", f2.background?.fullText)
        assertTrue(f2.hasOverlap)

        // 3. Solo SECONDARY dopo fine PRIMARY
        val f3 = resolveActiveVocalFrame(lines, 4200L)
        assertNull(f3.primary)
        assertEquals("oh yeah", f3.background?.fullText)
        assertTrue(f3.isOnlySecondaryOrDuet)

        // 4. Solo DUET_ALT
        val f4 = resolveActiveVocalFrame(lines, 6000L)
        assertNull(f4.primary)
        assertNotNull(f4.duet)
        assertEquals("Duet solo line", f4.duet?.fullText)
        assertTrue(f4.isOnlySecondaryOrDuet)
        assertEquals("Primary one", f4.prevLine?.fullText)
        assertEquals("Primary two", f4.nextLine?.fullText)
    }

    @Test
    fun resolveActiveVocalFrame_transitionsImmediatelyToNewPrimaryEvenIfPreviousSecondaryOverruns() {
        val lines = listOf(
            LyricLine(1000L, 3800L, "Old primary line", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 3800L),
            // La secondaria precedente ha endTimeMs che sforerebbe di 1.5s dentro la nuova strofa primaria
            LyricLine(2800L, 5500L, "lingering background tail", emptyList(), vocalRole = VocalRole.SECONDARY, endTimeMs = 5500L),
            LyricLine(4000L, 7000L, "New primary starts now", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 7000L)
        )

        // 1 ms prima della nuova primaria: la secondaria precedente è ancora attiva
        val justBefore = resolveActiveVocalFrame(lines, 3999L)
        assertNull(justBefore.primary)
        assertEquals("lingering background tail", justBefore.background?.fullText)

        // Esattamente a newPrimary.startMs (0 ms di ritardo): nuova primaria attiva, vecchia secondaria scartata!
        val exactStart = resolveActiveVocalFrame(lines, 4000L)
        assertEquals("New primary starts now", exactStart.primary?.fullText)
        assertNull(exactStart.background)
        assertNull(exactStart.duet)
        assertFalse(exactStart.hasOverlap)
    }

    @Test
    fun resolveActiveVocalFrame_overlappingConsecutivePrimaryLinesSwitchImmediatelyAtNextStart() {
        val lines = listOf(
            LyricLine(
                startMs = 1_000L,
                endMs = 4_800L,
                endTimeMs = 4_800L,
                fullText = "Previous lead verse with long tail",
                words = listOf(
                    LyricWord("Previous ", 1_000L, 1_800L),
                    LyricWord("lead ", 1_800L, 2_600L),
                    LyricWord("verse ", 2_600L, 3_600L),
                    LyricWord("tail", 3_600L, 4_800L)
                ),
                hasWordTimestamps = true,
                vocalRole = VocalRole.PRIMARY
            ),
            LyricLine(
                startMs = 3_200L,
                endMs = 6_400L,
                endTimeMs = 6_400L,
                fullText = "Incoming lead verse starts early",
                words = listOf(
                    LyricWord("Incoming ", 3_200L, 3_800L),
                    LyricWord("lead ", 3_800L, 4_500L),
                    LyricWord("verse ", 4_500L, 5_300L),
                    LyricWord("early", 5_300L, 6_400L)
                ),
                hasWordTimestamps = true,
                vocalRole = VocalRole.PRIMARY
            )
        )

        // 1 ms prima dell'inizio della nuova strofa: resta la precedente
        val beforeNext = resolveActiveVocalFrame(lines, 3_199L)
        assertEquals("Previous lead verse with long tail", beforeNext.primary?.fullText)
        assertEquals(0, beforeNext.primaryIndex)

        // Esattamente a nextLine.startMs (anche se prevLine.endMs = 4800 > 3200):
        // la nuova strofa prende IMMEDIATAMENTE il focus (0 ms ritardo)
        val atNextStart = resolveActiveVocalFrame(lines, 3_200L)
        assertEquals("Incoming lead verse starts early", atNextStart.primary?.fullText)
        assertEquals(1, atNextStart.primaryIndex)
        assertEquals("Previous lead verse with long tail", atNextStart.prevLine?.fullText)
        assertFalse(atNextStart.hasOverlap)

        // Anche per strofe consecutive con testo identico (es. ritornello ripetuto),
        // RenderFingerprint distingue il cambio tramite currentLineStartMs per bypassare il cooldown.
        val fp1 = HyperIslandNotifier.RenderFingerprint(
            trackKey = "1|Chorus|Artist",
            prevLyric = "",
            currentLyric = "Repeated chorus line",
            nextLyric = "Repeated chorus line",
            isPlaying = true,
            outputPillText = "SPEAKER",
            chronometerAnchorBucket = 0L,
            ringProgressStep = 0,
            currentLineStartMs = 1_000L
        )
        val fp2 = fp1.copy(currentLineStartMs = 3_200L)
        assertNotEquals("Consecutive identical lines must differ by currentLineStartMs", fp1, fp2)
    }

    @Test
    fun resolveActiveVocalFrame_noTextLostInFirst200MsOfNewPrimaryAfterSecondary() {
        val lines = listOf(
            LyricLine(1000L, 3500L, "First verse", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 3500L),
            LyricLine(2600L, 5200L, "echo echo", emptyList(), vocalRole = VocalRole.SECONDARY, endTimeMs = 5200L),
            LyricLine(
                startMs = 4000L,
                endMs = 6800L,
                endTimeMs = 6800L,
                fullText = "Opening words of next verse",
                words = listOf(
                    LyricWord("Opening ", 4000L, 4250L),
                    LyricWord("words ", 4250L, 4500L),
                    LyricWord("of ", 4500L, 4700L),
                    LyricWord("next ", 4700L, 5000L),
                    LyricWord("verse", 5000L, 5600L)
                ),
                hasWordTimestamps = true,
                vocalRole = VocalRole.PRIMARY
            )
        )

        for (offsetMs in longArrayOf(0L, 50L, 100L, 150L, 200L)) {
            val frame = resolveActiveVocalFrame(lines, 4000L + offsetMs)
            assertEquals("Failed at +${offsetMs}ms", "Opening words of next verse", frame.primary?.fullText)
            assertNull("Previous secondary leaked at +${offsetMs}ms", frame.background)
            assertNull("Previous duet leaked at +${offsetMs}ms", frame.duet)
            assertEquals("First verse", frame.prevLine?.fullText)
        }
    }

    @Test
    fun resolveActiveVocalFrame_secondaryStartingAloneOrMidPrimaryDoesNotStartOrRestartPrimary() {
        val lines = listOf(
            // Secondary prima della prima PRIMARY (es. intro ad-lib)
            LyricLine(500L, 1800L, "yeah uh", emptyList(), vocalRole = VocalRole.SECONDARY, endTimeMs = 1800L),
            // PRIMARY indipendente [2000..6000]
            LyricLine(2000L, 6000L, "Main chorus line", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 6000L),
            // Secondary entra a metà PRIMARY [4000..7500]
            LyricLine(4000L, 7500L, "party hard, I party hard", emptyList(), vocalRole = VocalRole.SECONDARY, endTimeMs = 7500L),
            // Prossima PRIMARY [8000..11000]
            LyricLine(8000L, 11000L, "Next main line", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 11000L)
        )

        // 1. Secondary parte da sola prima della PRIMARY -> PRIMARY deve restare null (non anticipata!)
        val soloBefore = resolveActiveVocalFrame(lines, 1000L)
        assertNull(soloBefore.primary)
        assertEquals("yeah uh", soloBefore.background?.fullText)
        assertTrue(soloBefore.isOnlySecondaryOrDuet)

        // 2. PRIMARY in corso prima della secondary -> solo PRIMARY
        val midPrimaryBeforeSec = resolveActiveVocalFrame(lines, 3000L)
        assertEquals("Main chorus line", midPrimaryBeforeSec.primary?.fullText)
        assertEquals(2000L, midPrimaryBeforeSec.primary?.startMs)
        assertNull(midPrimaryBeforeSec.background)

        // 3. Secondary entra a metà PRIMARY -> PRIMARY mantiene stessa identità/startMs/endTimeMs (non riparte!)
        val midOverlap = resolveActiveVocalFrame(lines, 4500L)
        assertEquals("Main chorus line", midOverlap.primary?.fullText)
        assertEquals(2000L, midOverlap.primary?.startMs)
        assertEquals(6000L, midOverlap.primary?.endTimeMs)
        assertEquals("party hard, I party hard", midOverlap.background?.fullText)
        assertTrue(midOverlap.hasOverlap)

        // 4. Dopo la fine di PRIMARY (6000ms), la secondary continua da sola fino a 7500ms senza attivare la prossima PRIMARY (8000ms)
        val soloAfter = resolveActiveVocalFrame(lines, 6500L)
        assertNull(soloAfter.primary)
        assertEquals("party hard, I party hard", soloAfter.background?.fullText)
        assertTrue(soloAfter.isOnlySecondaryOrDuet)

        // 5. Lingue LTR vs RTL
        assertFalse(isRtlText("Party hard, I party hard"))
        assertFalse(isRtlText("Ciao mondo"))
        assertTrue(isRtlText("مرحبا بالعالم"))
    }

    @Test
    fun lyricsRepository_normalizedCacheKeyAndTwoLevelDiskCacheHit() {
        // 1. Normalizzazione chiave: badge, parentesi, accenti e durata ±1s mappano sulla stessa chiave
        val k1 = LyricsRepository.buildNormalizedCacheKey("🅴 Café del Mar (Remastered 2024)", "Energy 52 feat. Guest", 211L)
        val k2 = LyricsRepository.buildNormalizedCacheKey("Cafe del Mar", "Energy 52", 210L)
        assertEquals(k1, k2)

        // 2. Round-trip cache L1 (RAM) + L2 (Disco) con preservazione di VocalRole, subText, endTimeMs e words
        val tempDir = java.nio.file.Files.createTempDirectory("lyrics_cache_test").toFile()
        try {
            LyricsRepository.initDiskCache(tempDir)
            LyricsRepository.clearAllCachesForTest()

            val sampleLines = listOf(
                LyricLine(
                    startMs = 1000L,
                    endMs = 2600L,
                    endTimeMs = 2600L,
                    fullText = "I am falling down",
                    words = listOf(
                        LyricWord("I ", 1000L, 1400L),
                        LyricWord("am ", 1400L, 1800L),
                        LyricWord("falling ", 1800L, 2200L),
                        LyricWord("down", 2200L, 2600L)
                    ),
                    hasWordTimestamps = true,
                    vocalRole = VocalRole.PRIMARY,
                    subText = "falling down"
                ),
                LyricLine(
                    startMs = 2700L,
                    endMs = 3900L,
                    endTimeMs = 3900L,
                    fullText = "falling down",
                    words = listOf(LyricWord("falling down", 2700L, 3900L)),
                    hasWordTimestamps = true,
                    vocalRole = VocalRole.SECONDARY
                )
            )

            LyricsRepository.putInCache("Cafe del Mar", "Energy 52", 210L, sampleLines, "BetterLyrics", true)

            // L1 hit immediato anche con titolo sporco e durata +1s
            val l1Hit = LyricsRepository.getCachedLyrics("🅴 Café del Mar (Live)", "Energy 52", 211L)
            assertNotNull(l1Hit)
            assertEquals(2, l1Hit!!.size)
            assertEquals(VocalRole.SECONDARY, l1Hit[1].vocalRole)

            // L2 disk cache hit
            val l2Hit = LyricsRepository.getDiskCachedLyrics("Cafe del Mar", "Energy 52", 210L)
            assertNotNull(l2Hit)
            assertEquals(2, l2Hit!!.size)
            assertEquals("falling down", l2Hit[0].subText)
            assertEquals(2600L, l2Hit[0].endTimeMs)
            assertEquals(VocalRole.SECONDARY, l2Hit[1].vocalRole)
            assertEquals(4, l2Hit[0].words.size)
        } finally {
            LyricsRepository.clearAllCachesForTest()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun albumVoicePalette_assignsDistinctReadableColorsFor2_3_4PlusVoicesWithNoCollisions() {
        val bg = 0xFF14111C.toInt()
        val singleSeed = listOf(0xFFE05297.toInt())

        for (voiceCount in intArrayOf(2, 3, 4, 6)) {
            val pal = AlbumPaletteExtractor.albumVoicePalette(
                count = voiceCount,
                extractedSeeds = singleSeed,
                backgroundArgb = bg
            )
            assertEquals(voiceCount, pal.slots.size)
            // Zero collisioni tra tutti gli slot
            assertEquals("Collision detected for count=$voiceCount", voiceCount, pal.slots.toSet().size)
            // Tutti gli slot devono essere leggibili sullo sfondo (WCAG >= 4.5)
            for (slot in 0 until voiceCount) {
                val c = pal.colorForSlot(slot)
                val ratio = AlbumPaletteExtractor.contrastRatioPure(c, bg)
                assertTrue("Low contrast $ratio on slot=$slot (count=$voiceCount)", ratio >= 4.5)
            }
        }

        // Verifica override configurabile per slot v3 (index 2) ed estensione on-demand v5 (index 4)
        val customV3 = 0xFF7CE8FF.toInt()
        val palWithOverride = AlbumPaletteExtractor.albumVoicePalette(
            count = 3,
            extractedSeeds = singleSeed,
            backgroundArgb = bg,
            overrides = mapOf(2 to customV3)
        )
        assertEquals(customV3, palWithOverride.colorForSlot(2))
        val onDemandV5 = palWithOverride.colorForSlot(4)
        assertTrue(onDemandV5 != palWithOverride.colorForSlot(0))
        assertTrue(onDemandV5 != customV3)
    }

    @Test
    fun monotonicWordSweepTracker_preventsShortWordSkipOnForwardTickAndJitter() {
        val rawWords = listOf(
            LyricWord("We ", 1000L, 1280L),
            // Micro-buco di 40ms e parola breve ("go ") di soli 50ms
            LyricWord("go ", 1320L, 1370L),
            LyricWord("fast", 1420L, 1900L)
        )
        val normalized = normalizeContiguousWordTimings(rawWords, 1900L)
        // Nessun buco tra parole consecutive e durata minima rispettata
        assertEquals(normalized[1].startMs, normalized[0].endMs)
        assertTrue((normalized[1].endMs - normalized[1].startMs) >= 90L)

        val line = LyricLine(
            startMs = 1000L,
            endMs = 1900L,
            fullText = "We go fast",
            words = normalized,
            hasWordTimestamps = true
        )

        val tracker = MonotonicWordSweepTracker()
        // Frame 1: inizio parola 0 ("We")
        val r1 = tracker.step(line, 1100L, 1.0f)
        assertEquals(1.0f, r1, 0.01f)

        // Frame 2: un singolo tick salta di colpo a 1500ms (scavalcando interamente "go" [3..5] fino a "fast" [6..10])
        val r2 = tracker.step(line, 1260L, 7.5f)
        // Deve fermarsi dentro la parola intermedia "go" (reveal garantito, zero skip!)
        assertTrue("Expected intermediate reveal inside 'go', got $r2", r2 in 3.0f..5.5f)

        // Frame 3: micro-jitter backward (<= 250ms) non deve mai tornare indietro
        val r3 = tracker.step(line, 1220L, 2.0f)
        assertEquals(r2, r3, 0.001f)

        // Frame 4: consolidamento immediato sul frame successivo (reattività 5x)
        val r4 = tracker.step(line, 1500L, 7.5f)
        assertEquals(7.5f, r4, 0.01f)
    }

    @Test
    fun monotonicTrackClock_preventsMicroRollbackAndAllowsExplicitSeekAndTrackChange() {
        val clock = MonotonicTrackClock()
        val lines = listOf(
            LyricLine(1000L, 3500L, "Line one", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 3500L),
            LyricLine(4000L, 6500L, "Line two", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 6500L),
            LyricLine(7000L, 9500L, "Line three", emptyList(), vocalRole = VocalRole.PRIMARY, endTimeMs = 9500L)
        )

        // Avanzamento normale fino a 4200ms (Line two attiva)
        val p1 = clock.sample("trackA", 4200L)
        assertEquals(4200L, p1)
        assertEquals("Line two", resolveActiveVocalFrame(lines, p1).primary?.fullText)

        // Jitter indietro di 350ms e poi di 1000ms: il clock NON torna indietro, la riga resta Line two
        val pJitterSmall = clock.sample("trackA", 3850L)
        assertEquals(4200L, pJitterSmall)
        assertEquals("Line two", resolveActiveVocalFrame(lines, pJitterSmall).primary?.fullText)

        val pJitterOneSec = clock.sample("trackA", 3200L)
        assertEquals(4200L, pJitterOneSec)
        assertEquals("Line two", resolveActiveVocalFrame(lines, pJitterOneSec).primary?.fullText)

        // Avanzamento a Line three (7100ms) -> transizione immediata senza stallo
        val pAdvance = clock.sample("trackA", 7100L)
        assertEquals(7100L, pAdvance)
        assertEquals("Line three", resolveActiveVocalFrame(lines, pAdvance).primary?.fullText)

        // Seek esplicito indietro a 1500ms -> reset immediato a Line one
        val pSeek = clock.sample("trackA", 1500L, explicitSeek = true)
        assertEquals(1500L, pSeek)
        assertEquals("Line one", resolveActiveVocalFrame(lines, pSeek).primary?.fullText)

        // Cambio brano reale -> reset immediato a 0ms
        val pNewTrack = clock.sample("trackB", 200L)
        assertEquals(200L, pNewTrack)
    }

    @Test
    fun normalizeWordTimings_closesSub80msGapsPreservesRealPausesAndEnforcesMin150msDuration() {
        assertEquals(-20L, PRE_ROLL_OFFSET_MS)
        assertEquals(80L, WORD_GAP_CLOSE_THRESHOLD_MS)
        assertEquals(150L, WORD_MIN_VISUAL_DURATION_MS)

        val rawWords = listOf(
            // Micro-gap di 40ms prima della parola 1 (< 80ms -> deve chiudersi a 1340ms)
            LyricWord("Hold ", 1000L, 1300L),
            // Pausa reale di 80ms prima della parola 2 (>= 80ms -> preservata)
            LyricWord("on ", 1340L, 1540L),
            // Parola monosillabica brevissima (50ms) -> estesa a minDuration 150ms (1620..1770)
            LyricWord("to ", 1620L, 1670L),
            // Pausa reale di 130ms dopo la parola 2 (1900 - 1770 = 130ms >= 80ms -> preservata)
            LyricWord("me", 1900L, 2150L)
        )

        val normalized = normalizeWordTimings(rawWords, lineEndMs = 2190L)
        assertEquals(4, normalized.size)

        // 1. Micro-gap 40ms chiuso
        assertEquals(1000L, normalized[0].startMs)
        assertEquals(1340L, normalized[0].endMs)

        // 2. Pausa esatta di 80ms preservata
        assertEquals(1340L, normalized[1].startMs)
        assertEquals(1540L, normalized[1].endMs)
        assertEquals(80L, normalized[2].startMs - normalized[1].endMs)

        // 3. Parola monosillabica 50ms estesa a 150ms senza inversioni
        assertEquals(1620L, normalized[2].startMs)
        assertEquals(1770L, normalized[2].endMs)
        assertEquals(150L, normalized[2].endMs - normalized[2].startMs)

        // 4. Pausa >= 80ms dopo parola estesa preservata; tail gap 40ms (< 80ms) verso lineEndMs chiuso
        assertEquals(1900L, normalized[3].startMs)
        assertEquals(2190L, normalized[3].endMs)

        // Invariante globale: startMs non decrescenti e nessuna inversione endMs < startMs
        for (i in normalized.indices) {
            assertTrue("Inversion at index $i", normalized[i].endMs >= normalized[i].startMs)
            assertTrue("Duration < 150ms at index $i", (normalized[i].endMs - normalized[i].startMs) >= 150L)
            if (i > 0) {
                assertTrue("Non-monotonic startMs at index $i", normalized[i].startMs >= normalized[i - 1].startMs)
            }
        }
    }

    @Test
    fun computeWordVisualState_appliesPreRollSmoothstepAttackReleaseAnd350msDecay() {
        val word = LyricWord("shine", startMs = 1000L, endMs = 2000L)
        val density = 1.5f

        // 1. Pre-roll (-20ms): a trackMs = 1010ms, t = 990ms -> ancora UPCOMING
        val upcoming = computeWordVisualState(word, trackMs = 1010L, density = density)
        assertEquals(WordVisualPhase.UPCOMING, upcoming.phase)
        assertEquals(990L, upcoming.effectiveTimeMs)
        assertEquals(0f, upcoming.rawProgress, 0.0001f)
        assertEquals(0f, upcoming.fillProgress, 0.0001f)
        assertEquals(0f, upcoming.pulse, 0.0001f)
        assertEquals(0f, upcoming.translateY, 0.0001f)
        assertEquals(1f, upcoming.scale, 0.0001f)
        assertEquals(0f, upcoming.glowAlpha, 0.0001f)

        // 2. ACTIVE — fase attack (rawProgress = 0.10 -> t = 1100ms -> trackMs = 1120ms)
        val attackMid = computeWordVisualState(word, trackMs = 1120L, density = density)
        assertEquals(WordVisualPhase.ACTIVE, attackMid.phase)
        assertEquals(0.10f, attackMid.rawProgress, 0.0001f)
        assertEquals(smoothstep(0f, 1f, 0.10f), attackMid.fillProgress, 0.0001f)
        assertEquals(0.50f, attackMid.pulse, 0.001f)
        assertEquals(-2.0f * density * attackMid.pulse, attackMid.translateY, 0.0001f)
        assertEquals(1f + 0.03f * attackMid.pulse, attackMid.scale, 0.0001f)
        assertEquals(attackMid.pulse, attackMid.glowAlpha, 0.0001f)

        // 3. ACTIVE — plateau centrale tra 0.20 e 0.55 (rawProgress = 0.35 -> trackMs = 1370ms)
        val plateau = computeWordVisualState(word, trackMs = 1370L, density = density)
        assertEquals(WordVisualPhase.ACTIVE, plateau.phase)
        assertEquals(0.35f, plateau.rawProgress, 0.0001f)
        assertEquals(smoothstep(0f, 1f, 0.35f), plateau.fillProgress, 0.0001f)
        assertEquals(1.0f, plateau.pulse, 0.0001f)
        assertEquals(-3.0f, plateau.translateY, 0.0001f)
        assertEquals(1.03f, plateau.scale, 0.0001f)
        assertEquals(1.0f, plateau.glowAlpha, 0.0001f)

        // 4. ACTIVE — fase release (rawProgress = 0.775, metà di 0.55..1.0 -> trackMs = 1795ms)
        val releaseMid = computeWordVisualState(word, trackMs = 1795L, density = density)
        assertEquals(WordVisualPhase.ACTIVE, releaseMid.phase)
        assertEquals(0.775f, releaseMid.rawProgress, 0.001f)
        assertEquals(smoothstep(0f, 1f, releaseMid.rawProgress), releaseMid.fillProgress, 0.001f)
        assertEquals(0.50f, releaseMid.pulse, 0.01f)

        // 5. SUNG — decay 350ms da 0.25f -> 0f
        // Appena dopo endMs (t = 2001ms -> trackMs = 2021ms)
        val sungStart = computeWordVisualState(word, trackMs = 2021L, density = density)
        assertEquals(WordVisualPhase.SUNG, sungStart.phase)
        assertEquals(1f, sungStart.fillProgress, 0.0001f)
        assertEquals(0.25f * (1f - 1f / 350f), sungStart.pulse, 0.001f)
        assertEquals(-2.0f * density * sungStart.pulse, sungStart.translateY, 0.0001f)
        assertEquals(1f + 0.03f * sungStart.pulse, sungStart.scale, 0.0001f)
        assertEquals(sungStart.pulse, sungStart.glowAlpha, 0.0001f)

        // A metà decay (+175ms dopo endMs -> t = 2175ms -> trackMs = 2195ms)
        val sungHalf = computeWordVisualState(word, trackMs = 2195L, density = density)
        assertEquals(WordVisualPhase.SUNG, sungHalf.phase)
        assertEquals(0.125f, sungHalf.pulse, 0.001f)

        // A fine decay (+350ms dopo endMs -> t = 2350ms -> trackMs = 2370ms)
        val sungDone = computeWordVisualState(word, trackMs = 2370L, density = density)
        assertEquals(WordVisualPhase.SUNG, sungDone.phase)
        assertEquals(0f, sungDone.pulse, 0.0001f)
        assertEquals(0f, sungDone.translateY, 0.0001f)
        assertEquals(1f, sungDone.scale, 0.0001f)
        assertEquals(0f, sungDone.glowAlpha, 0.0001f)
    }

    @Test
    fun monotonicTrackLatch_neverRegressesOnJitterAndResetsOnlyOnTrackChangeOrSeekOver1500ms() {
        assertEquals(1_500L, EXPLICIT_BACKWARD_SEEK_RESET_MS)
        val latch = MonotonicTrackLatch()

        // 1. Avanzamento normale su trackA
        assertEquals(10_000L, latch.latchTrackMs("trackA", 10_000L))
        assertEquals(4, latch.latchLineIndex("trackA", 4, linesCount = 10))
        assertEquals(0.65f, latch.latchWordProgress("trackA", "line4", "s0", 0.65f), 0.0001f)

        // 2. Jitter / drift negativi <= 1500ms: highWaterMarkMs, activeLineIndex e fillProgress NON arretrano MAI
        assertEquals(10_000L, latch.latchTrackMs("trackA", 9_850L))
        assertEquals(10_000L, latch.latchTrackMs("trackA", 8_900L))
        assertEquals(10_000L, latch.latchTrackMs("trackA", 8_500L)) // esatto 1500ms -> ancora bloccato
        assertEquals(4, latch.latchLineIndex("trackA", 2, linesCount = 10))
        assertEquals(0.65f, latch.latchWordProgress("trackA", "line4", "s0", 0.20f), 0.0001f)

        // 3. Avanzamento in avanti funziona subito
        assertEquals(10_450L, latch.latchTrackMs("trackA", 10_450L))
        assertEquals(0.85f, latch.latchWordProgress("trackA", "line4", "s0", 0.85f), 0.0001f)
        assertEquals(5, latch.latchLineIndex("trackA", 5, linesCount = 10))

        // 4. Seek indietro confermato > 3000ms (10450 - 7000 = 3450 > 3000): reset completo del latch
        assertEquals(7_000L, latch.latchTrackMs("trackA", 7_000L))
        assertEquals(-1, latch.lastRenderedLineIndex)
        assertEquals(0f, latch.lastWordProgress, 0.0001f)
        assertEquals(2, latch.latchLineIndex("trackA", 2, linesCount = 10))

        // 5. Cambio traccia reale -> reset completo del latch
        assertEquals(150L, latch.latchTrackMs("trackB", 150L))
        assertEquals("trackB", latch.currentTrackKey)
        assertEquals(150L, latch.highWaterMarkMs)
        assertEquals(-1, latch.lastRenderedLineIndex)
        assertEquals(0f, latch.lastWordProgress, 0.0001f)
    }

    @Test
    fun symmetricAdjacentTextSize_prevAndNextAlwaysEqualOnSingleAndTwoWrappedLines() {
        // Verifica +15% sulla PRIMARY base (13.2 -> 15.2sp, 12.6 -> 14.5sp)
        assertEquals(15.2f, PRIMARY_BASE_TEXT_SIZE_SP, 0.01f)
        assertEquals(14.5f, PRIMARY_WRAPPED_TEXT_SIZE_SP, 0.01f)

        // 1 riga attiva (senza overlap): prev e next usano la stessa dimensione piena (~72% della primaria)
        val prevSingle = computeSymmetricAdjacentTextSizeSp(activeLineCount = 1, hasSecondaryLine = false)
        val nextSingle = computeSymmetricAdjacentTextSizeSp(activeLineCount = 1, hasSecondaryLine = false)
        assertEquals(prevSingle, nextSingle, 0.0001f)
        assertEquals(PRIMARY_BASE_TEXT_SIZE_SP * 0.72f, prevSingle, 0.01f)

        // 2 righe wrapped: prev e next restano identiche tra loro, leggermente ridotte ma sopra il floor leggibile (60%)
        val prevTwoLines = computeSymmetricAdjacentTextSizeSp(activeLineCount = 2, hasSecondaryLine = false)
        val nextTwoLines = computeSymmetricAdjacentTextSizeSp(activeLineCount = 2, hasSecondaryLine = false)
        assertEquals(prevTwoLines, nextTwoLines, 0.0001f)
        assertTrue(prevTwoLines < prevSingle)
        assertTrue(prevTwoLines >= PRIMARY_BASE_TEXT_SIZE_SP * 0.60f - 0.001f)

        // 1 riga primaria + secondaria sotto (overlap): stessa dimensione simmetrica compatta
        val prevOverlap = computeSymmetricAdjacentTextSizeSp(activeLineCount = 1, hasSecondaryLine = true)
        val nextOverlap = computeSymmetricAdjacentTextSizeSp(activeLineCount = 1, hasSecondaryLine = true)
        assertEquals(prevOverlap, nextOverlap, 0.0001f)
        assertEquals(prevTwoLines, prevOverlap, 0.0001f)
    }

    @Test
    fun monotonicTrackLatch_ignoresIsolatedForwardSpikeAndResetsAt1500msBackward() {
        assertEquals(1_500L, EXPLICIT_BACKWARD_SEEK_RESET_MS)
        assertEquals(4_500L, HyperIslandNotifier.PRE_SCHEDULE_WINDOW_MS)
        assertEquals(1_800L, HyperIslandNotifier.MIN_NOTIFY_INTERVAL_MS)

        val latch = MonotonicTrackLatch()
        assertEquals(10_000L, latch.latchTrackMs("trackS", 10_000L))

        // Spike isolato in avanti (+2500ms > 1200ms): NON viene promosso su highWaterMarkMs
        assertEquals(10_000L, latch.latchTrackMs("trackS", 12_500L))
        assertEquals(10_000L, latch.highWaterMarkMs)

        // Tick successivo coerente con lo spike (+2550ms): confermato e promosso
        assertEquals(12_550L, latch.latchTrackMs("trackS", 12_550L))
        assertEquals(12_550L, latch.highWaterMarkMs)

        // Salto indietro > 1500ms (12550 - 10900 = 1650 > 1500): reset del latch
        assertEquals(10_900L, latch.latchTrackMs("trackS", 10_900L))
        assertEquals(10_900L, latch.highWaterMarkMs)
    }

    @Test
    fun renderFingerprint_isSensitiveToCanSpinDiscAndThemeColorKey() {
        val settling = HyperIslandNotifier.RenderFingerprint(
            trackKey = "123|Song|Artist",
            prevLyric = "",
            currentLyric = "First line",
            nextLyric = "Second line",
            isPlaying = true,
            outputPillText = "SPEAKER",
            chronometerAnchorBucket = 0L,
            ringProgressStep = 0,
            deferDiscSpin = false,
            canSpinDisc = false,
            themeColorKey = 0x112233
        )
        val spinning = settling.copy(canSpinDisc = true)
        val rethemed = spinning.copy(themeColorKey = 0x445566)

        assertNotEquals("canSpinDisc transition 0->1 must invalidate RenderFingerprint", settling, spinning)
        assertNotEquals("Async palette extraction must invalidate RenderFingerprint", spinning, rethemed)
        assertEquals(spinning, spinning.copy())
    }

    @Test
    fun boundedSliceScheduler_neverAccumulatesDriftBeyondLineEndOnConsecutiveShortWords() {
        // 6 parole brevi consecutive (180..220ms ciascuna) in una strofa da 1200ms complessivi (start=1000, end=2200)
        val lyricPosMs = 1000L
        val wordBounds = listOf(
            1000L to 1180L,
            1180L to 1370L,
            1370L to 1560L,
            1560L to 1760L,
            1760L to 1980L,
            1980L to 2200L
        )
        val lineEndMs = 2200L
        val rawLineEndOffsetMs = lineEndMs - lyricPosMs // 1200ms
        val guardedCeilingMs = rawLineEndOffsetMs - LyricSweepLayoutRegistry.LAST_SLICE_TAIL_GUARD_MS // 1200 - 137 = 1063ms

        var lastScheduledEndOffsetMs = 0L
        val scheduled = ArrayList<LyricSweepLayoutRegistry.ScheduledSlice>(wordBounds.size)

        for (i in wordBounds.indices) {
            val (wStart, wEnd) = wordBounds[i]
            val isLast = i == wordBounds.lastIndex
            val nextStart = if (!isLast) wordBounds[i + 1].first else lineEndMs
            val delayMs = (wStart - lyricPosMs).coerceAtLeast(0L)
            val durMs = (wEnd - wStart).coerceAtLeast(150L)
            val sel = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
                delayMs = delayMs,
                durMs = durMs,
                minDelayMs = if (i == 0) 0L else lastScheduledEndOffsetMs,
                rawTargetEndOffsetMs = nextStart - lyricPosMs,
                rawLineEndOffsetMs = rawLineEndOffsetMs,
                isHeld = false,
                maxDelayMs = HyperIslandNotifier.PRE_SCHEDULE_WINDOW_MS,
                isLastSlice = isLast
            )
            scheduled.add(sel)
            val endOffset = sel.chosenDelayMs + sel.chosenDurMs
            assertTrue(
                "Word $i drifted past guarded line ceiling ($endOffset > $guardedCeilingMs)",
                endOffset <= guardedCeilingMs
            )
            // Anche sommando startOffset del layer f3 (52ms), lo sweep finisce prima del notify() anticipato di 85ms!
            assertTrue(
                "Word $i f3 layer exceeds next notify lead (${endOffset + LyricSweepLayoutRegistry.FEATHER_F3_START_OFFSET_MS} > ${rawLineEndOffsetMs - LyricSweepLayoutRegistry.PILL_LEAD_GUARD_MS})",
                endOffset + LyricSweepLayoutRegistry.FEATHER_F3_START_OFFSET_MS <= rawLineEndOffsetMs - LyricSweepLayoutRegistry.PILL_LEAD_GUARD_MS
            )
            lastScheduledEndOffsetMs = maxOf(lastScheduledEndOffsetMs, endOffset)
        }

        // Verifica anche il caso classico di parola/frase singola da 860ms: deve scegliere 680ms (DENTRO il budget) e MAI 1000ms (che tagliava all'~80%)
        val single860 = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
            delayMs = 0L,
            durMs = 860L,
            minDelayMs = 0L,
            rawTargetEndOffsetMs = 860L,
            rawLineEndOffsetMs = 860L,
            isHeld = false,
            isLastSlice = true
        )
        assertTrue(
            "Expected bucket <= 860 - 137 = 723ms (680ms), got ${single860.chosenDurMs}",
            single860.chosenDurMs <= 723L
        )
        assertEquals(680L, single860.chosenDurMs)
    }

    @Test
    fun proactiveEdgeCases_timerWindowCleanReinflatePlaybackStoreAndDiagnostics() {
        // 1. vf_timer_live ha 32 child x 250ms = 8000ms: la finestra di refill DEVE essere strettamente < 8000ms
        assertTrue(HyperIslandNotifier.TIMER_WINDOW_MS < 32L * 250L)
        assertEquals(7_500L, HyperIslandNotifier.TIMER_WINDOW_MS)

        // 2. Soglia periodica re-inflate pulito a 20 minuti esatti (mai prima, sempre da 20m in poi)
        assertFalse(HyperIslandNotifier.shouldTriggerPeriodicReinflate(0L, 25L * 60_000L))
        assertFalse(HyperIslandNotifier.shouldTriggerPeriodicReinflate(1_000L, 1_000L + 19L * 60_000L + 59_999L))
        assertTrue(HyperIslandNotifier.shouldTriggerPeriodicReinflate(1_000L, 1_000L + 20L * 60_000L))

        // 3. LyricsPlaybackStore: variazioni di maiuscole/spazi nei metadati dello stesso brano NON resettano il floor monotono
        val prevTitle = LyricsPlaybackStore.title.value
        val prevArtist = LyricsPlaybackStore.artist.value
        val prevPlaying = LyricsPlaybackStore.isPlaying.value
        val prevBasePos = LyricsPlaybackStore.basePositionMs.value
        val prevOffset = LyricsPlaybackStore.syncOffsetMs.value
        try {
            LyricsPlaybackStore.isPlaying.value = false
            LyricsPlaybackStore.syncOffsetMs.value = 0L
            LyricsPlaybackStore.title.value = "Snowman"
            LyricsPlaybackStore.artist.value = "Sia"
            LyricsPlaybackStore.basePositionMs.value = 45_000L
            LyricsPlaybackStore.resetMonotonicFloor("Snowman|Sia", 45_000L)
            assertEquals(45_000L, LyricsPlaybackStore.currentPositionMs())

            // Aggiornamento metadati con spazi/case diversi + micro-jitter indietro di 400ms (< 2500ms) -> floor preservato a 45_000ms!
            LyricsPlaybackStore.title.value = "  SNOWMAN  "
            LyricsPlaybackStore.artist.value = "sia "
            LyricsPlaybackStore.basePositionMs.value = 44_600L
            assertEquals(45_000L, LyricsPlaybackStore.currentPositionMs())

            // Seek indietro reale (> 2500ms) in pausa -> accettato subito
            LyricsPlaybackStore.basePositionMs.value = 12_000L
            assertEquals(12_000L, LyricsPlaybackStore.currentPositionMs())
        } finally {
            LyricsPlaybackStore.title.value = prevTitle
            LyricsPlaybackStore.artist.value = prevArtist
            LyricsPlaybackStore.isPlaying.value = prevPlaying
            LyricsPlaybackStore.basePositionMs.value = prevBasePos
            LyricsPlaybackStore.syncOffsetMs.value = prevOffset
        }

        // 4. Pill7901Diagnostics: finestra mobile 60s, contatore cooldown e stato re-inflate
        Pill7901Diagnostics.resetForTest()
        try {
            Pill7901Diagnostics.recordCleanReinflate(10_000L, "initial")
            Pill7901Diagnostics.recordNotifySubmitted(10_000L, canSpinDisc = false, trackTitle = "Track 1")
            Pill7901Diagnostics.recordNotifySubmitted(10_670L, canSpinDisc = true, trackTitle = "Track 1")
            Pill7901Diagnostics.recordSkippedByCooldown(11_200L)
            Pill7901Diagnostics.updateTrackSyncState(11_200L, LyricsSyncMode.WORD_SYNCED, "Track 1")

            val snap1 = Pill7901Diagnostics.state.value
            assertEquals(2, snap1.notifyCountLastMin)
            assertEquals(1L, snap1.skippedByCooldownCount)
            assertEquals(1, snap1.cleanReinflateCount)
            assertEquals("initial", snap1.lastReinflateReason)
            assertTrue(snap1.canSpinDisc)
            assertEquals(LyricsSyncMode.WORD_SYNCED, snap1.syncMode)

            // Dopo > 60s dalla prima notify (70_500ms): resta solo la seconda nella finestra mobile 60s
            Pill7901Diagnostics.refreshRollingWindow(70_500L)
            assertEquals(1, Pill7901Diagnostics.state.value.notifyCountLastMin)
        } finally {
            Pill7901Diagnostics.resetForTest()
        }
    }
}
