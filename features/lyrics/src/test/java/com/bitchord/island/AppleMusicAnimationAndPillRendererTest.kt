package com.bitchord.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AppleMusicAnimationAndPillRendererTest {

    // -------------------------------------------------------------------------
    // 1. AppleMusicSweepMath
    // -------------------------------------------------------------------------

    @Test
    fun featheredSweep_ltrAndRtlTransitionSmoothlyWithoutHardCutoff() {
        val front = 200f
        val feather = AppleMusicSweepMath.FEATHER_WIDTH_PX_DEFAULT
        val half = feather * 0.5f

        // LTR: sinistra = lit (1.0), centro = medio, destra = unlit (0.40)
        assertEquals(
            1.0f,
            AppleMusicSweepMath.computeFeatheredSweepAlpha(front - half - 4f, front, feather, rtl = false),
            1e-4f
        )
        assertEquals(
            0.70f,
            AppleMusicSweepMath.computeFeatheredSweepAlpha(front, front, feather, rtl = false),
            1e-4f
        )
        assertEquals(
            AppleMusicSweepMath.UNLIT_ALPHA,
            AppleMusicSweepMath.computeFeatheredSweepAlpha(front + half + 4f, front, feather, rtl = false),
            1e-4f
        )

        // RTL: destra = lit (1.0), centro = medio, sinistra = unlit (0.40)
        assertEquals(
            AppleMusicSweepMath.UNLIT_ALPHA,
            AppleMusicSweepMath.computeFeatheredSweepAlpha(front - half - 4f, front, feather, rtl = true),
            1e-4f
        )
        assertEquals(
            0.70f,
            AppleMusicSweepMath.computeFeatheredSweepAlpha(front, front, feather, rtl = true),
            1e-4f
        )
        assertEquals(
            1.0f,
            AppleMusicSweepMath.computeFeatheredSweepAlpha(front + half + 4f, front, feather, rtl = true),
            1e-4f
        )

        // Verifica continuità smoothstep punto per punto (monotonia e nessuno scalino netto)
        val steps = 28
        var prevLtr = AppleMusicSweepMath.computeFeatheredSweepAlpha(front - half, front, feather, rtl = false)
        var prevRtl = AppleMusicSweepMath.computeFeatheredSweepAlpha(front - half, front, feather, rtl = true)
        for (i in 1..steps) {
            val x = (front - half) + (feather * i / steps)
            val curLtr = AppleMusicSweepMath.computeFeatheredSweepAlpha(x, front, feather, rtl = false)
            val curRtl = AppleMusicSweepMath.computeFeatheredSweepAlpha(x, front, feather, rtl = true)
            assertTrue("LTR deve essere monotonicamente decrescente", curLtr <= prevLtr + 1e-5f)
            assertTrue("RTL deve essere monotonicamente crescente", curRtl >= prevRtl - 1e-5f)
            assertTrue("LTR non deve avere salti bruschi", abs(curLtr - prevLtr) < 0.08f)
            assertTrue("RTL non deve avere salti bruschi", abs(curRtl - prevRtl) < 0.08f)
            prevLtr = curLtr
            prevRtl = curRtl
        }
    }

    @Test
    fun wordLiftScaleAndHeadGlow_followSmoothEnvelope() {
        // Riga non attiva: sempre a riposo
        assertEquals(0f, AppleMusicSweepMath.computeWordLiftDp(0.5f, isActiveLine = false), 1e-5f)
        assertEquals(1.0f, AppleMusicSweepMath.computeWordScale(0.5f, isActiveLine = false), 1e-5f)
        assertEquals(0f, AppleMusicSweepMath.computeSweepHeadGlowAlpha(0.5f, isActiveLine = false), 1e-5f)

        // Estremi 0 e 1: ritorno a riposo
        assertEquals(0f, AppleMusicSweepMath.computeWordLiftDp(0f, isActiveLine = true), 1e-5f)
        assertEquals(0f, AppleMusicSweepMath.computeWordLiftDp(1f, isActiveLine = true), 1e-5f)
        assertEquals(1.0f, AppleMusicSweepMath.computeWordScale(0f, isActiveLine = true), 1e-5f)
        assertEquals(1.0f, AppleMusicSweepMath.computeWordScale(1f, isActiveLine = true), 1e-5f)
        assertEquals(0f, AppleMusicSweepMath.computeSweepHeadGlowAlpha(0f, isActiveLine = true), 1e-5f)
        assertEquals(0f, AppleMusicSweepMath.computeSweepHeadGlowAlpha(1f, isActiveLine = true), 1e-5f)

        // Plateau centrale (0.35..0.60): picco lift -2.5dp, scale 1.025, glow > 0.5
        assertEquals(-2.5f, AppleMusicSweepMath.computeWordLiftDp(0.45f, isActiveLine = true), 1e-4f)
        assertEquals(1.025f, AppleMusicSweepMath.computeWordScale(0.45f, isActiveLine = true), 1e-4f)
        assertEquals(0.58f, AppleMusicSweepMath.computeSweepHeadGlowAlpha(0.45f, isActiveLine = true), 1e-4f)

        // Attack (0.175) e release (0.80): valori intermedi
        val liftAttack = AppleMusicSweepMath.computeWordLiftDp(0.175f, isActiveLine = true)
        val liftRelease = AppleMusicSweepMath.computeWordLiftDp(0.80f, isActiveLine = true)
        assertTrue(liftAttack < 0f && liftAttack > -2.5f)
        assertTrue(liftRelease < 0f && liftRelease > -2.5f)

        val scaleAttack = AppleMusicSweepMath.computeWordScale(0.175f, isActiveLine = true)
        val glowAttack = AppleMusicSweepMath.computeSweepHeadGlowAlpha(0.175f, isActiveLine = true)
        assertTrue(scaleAttack > 1.0f && scaleAttack < 1.025f)
        assertTrue(glowAttack > 0f && glowAttack < 0.58f)
    }

    // -------------------------------------------------------------------------
    // 2. AppleMusicScrollPhysics
    // -------------------------------------------------------------------------

    @Test
    fun scrollPhysics_staggerDelayIsProgressiveAndCapped() {
        assertEquals(0f, AppleMusicScrollPhysics.computeStaggerDelayMs(0), 1e-4f)
        assertEquals(36f, AppleMusicScrollPhysics.computeStaggerDelayMs(1), 1e-4f)
        assertEquals(72f, AppleMusicScrollPhysics.computeStaggerDelayMs(2), 1e-4f)
        assertEquals(108f, AppleMusicScrollPhysics.computeStaggerDelayMs(-3), 1e-4f)
        assertEquals(144f, AppleMusicScrollPhysics.computeStaggerDelayMs(4), 1e-4f)
        assertEquals(180f, AppleMusicScrollPhysics.computeStaggerDelayMs(5), 1e-4f)
        // Cap a maxStaggerRows = 5
        assertEquals(180f, AppleMusicScrollPhysics.computeStaggerDelayMs(8), 1e-4f)
        assertEquals(180f, AppleMusicScrollPhysics.computeStaggerDelayMs(-12), 1e-4f)
    }

    @Test
    fun scrollPhysics_depthBlurAndAlphaRespectScrollingAndDistance() {
        // Depth-of-field blur: 0 / 1.5 / 3.5 / 5.5 / 7.5 dp
        assertEquals(0f, AppleMusicScrollPhysics.computeDepthBlurDp(0, isUserScrolling = false), 1e-4f)
        assertEquals(1.5f, AppleMusicScrollPhysics.computeDepthBlurDp(1, isUserScrolling = false), 1e-4f)
        assertEquals(3.5f, AppleMusicScrollPhysics.computeDepthBlurDp(-2, isUserScrolling = false), 1e-4f)
        assertEquals(5.5f, AppleMusicScrollPhysics.computeDepthBlurDp(3, isUserScrolling = false), 1e-4f)
        assertEquals(7.5f, AppleMusicScrollPhysics.computeDepthBlurDp(4, isUserScrolling = false), 1e-4f)
        assertEquals(7.5f, AppleMusicScrollPhysics.computeDepthBlurDp(-9, isUserScrolling = false), 1e-4f)

        // Durante lo scroll manuale dell'utente il blur è sempre 0f
        for (d in -5..5) {
            assertEquals(0f, AppleMusicScrollPhysics.computeDepthBlurDp(d, isUserScrolling = true), 1e-4f)
        }

        // Depth alpha
        assertEquals(1.0f, AppleMusicScrollPhysics.computeDepthAlpha(0, isUserScrolling = false), 1e-4f)
        assertEquals(0.45f, AppleMusicScrollPhysics.computeDepthAlpha(1, isUserScrolling = false), 1e-4f)
        assertEquals(0.30f, AppleMusicScrollPhysics.computeDepthAlpha(-2, isUserScrolling = false), 1e-4f)
        assertEquals(0.20f, AppleMusicScrollPhysics.computeDepthAlpha(3, isUserScrolling = false), 1e-4f)
        assertEquals(0.13f, AppleMusicScrollPhysics.computeDepthAlpha(4, isUserScrolling = false), 1e-4f)

        assertEquals(1.0f, AppleMusicScrollPhysics.computeDepthAlpha(0, isUserScrolling = true), 1e-4f)
        assertEquals(0.85f, AppleMusicScrollPhysics.computeDepthAlpha(2, isUserScrolling = true), 1e-4f)
        assertEquals(0.85f, AppleMusicScrollPhysics.computeDepthAlpha(-4, isUserScrolling = true), 1e-4f)
    }

    @Test
    fun scrollPhysics_blurBucketQuantizationAndTopAnchor25Percent() {
        assertEquals(0f, AppleMusicScrollPhysics.quantizeBlurBucketPx(0f), 1e-4f)
        assertEquals(0f, AppleMusicScrollPhysics.quantizeBlurBucketPx(0.49f), 1e-4f)
        assertEquals(0f, AppleMusicScrollPhysics.quantizeBlurBucketPx(Float.NaN), 1e-4f)
        assertEquals(0f, AppleMusicScrollPhysics.quantizeBlurBucketPx(Float.POSITIVE_INFINITY), 1e-4f)
        assertEquals(1f, AppleMusicScrollPhysics.quantizeBlurBucketPx(0.6f), 1e-4f)
        assertEquals(5f, AppleMusicScrollPhysics.quantizeBlurBucketPx(4.8f), 1e-4f)
        assertEquals(32f, AppleMusicScrollPhysics.quantizeBlurBucketPx(45f), 1e-4f)

        assertEquals(0.25f, AppleMusicScrollPhysics.ACTIVE_LINE_TOP_ANCHOR_FRACTION, 1e-5f)
        assertEquals(250, AppleMusicScrollPhysics.computeTopAnchorOffsetPx(1000))
        assertEquals(0, AppleMusicScrollPhysics.computeTopAnchorOffsetPx(-200))
    }

    // -------------------------------------------------------------------------
    // 3. LyricIslandBitmapRenderer
    // -------------------------------------------------------------------------

    @Test
    fun bitmapRenderer_buildBalancedTwoLineTextBalancesWithoutEllipsis() {
        val text = "When the night has come and the land is dark"
        val balanced = LyricIslandBitmapRenderer.buildBalancedTwoLineText(
            displayText = text,
            maxWidthPx = 280f,
            measureText = { s -> s.length * 10f }
        )

        val parts = balanced.split('\n')
        assertEquals("Deve dividere esattamente in 2 righe", 2, parts.size)
        assertFalse("Mai troncare con '...'", balanced.contains("..."))
        assertFalse("Mai troncare con ellissi Unicode", balanced.contains("\u2026"))
        assertEquals(text, parts.joinToString(" "))
        assertTrue(
            "Le due righe devono essere bilanciate (differenza <= 6 caratteri)",
            abs(parts[0].length - parts[1].length) <= 6
        )
    }

    @Test
    fun bitmapRenderer_selectAutoFitSizeSpScalesDownToHardMinWithoutEllipsis() {
        val veryLongLine =
            "Questa è una strofa estremamente lunga che richiede riduzione progressiva fino al floor senza mai troncare neanche una parola finale nella pillola"

        // Simulazione deterministica: larghezza proporzionale a sp * chars, maxWidth = 306px
        val chosenLong = LyricIslandBitmapRenderer.selectAutoFitSizeSp(
            displayText = veryLongLine,
            measureLineCount = { sp, s ->
                val charsPerLine = (306f / (sp * 0.90f)).toInt().coerceAtLeast(1)
                ((s.length + charsPerLine - 1) / charsPerLine)
            }
        )
        assertEquals(
            LyricIslandBitmapRenderer.HARD_MIN_AUTO_FIT_TEXT_SIZE_SP,
            chosenLong,
            1e-4f
        )

        // Strofa media che entra in 2 righe a 11.4sp
        val mediumLine = "Stiamo correndo veloci sotto la pioggia di Milano"
        val chosenMedium = LyricIslandBitmapRenderer.selectAutoFitSizeSp(
            displayText = mediumLine,
            measureLineCount = { sp, s ->
                val charsPerLine = (306f / (sp * 0.90f)).toInt().coerceAtLeast(1)
                ((s.length + charsPerLine - 1) / charsPerLine)
            }
        )
        assertTrue(
            "Deve scegliere una dimensione intermedia tra HARD_MIN e MAX",
            chosenMedium > LyricIslandBitmapRenderer.HARD_MIN_AUTO_FIT_TEXT_SIZE_SP &&
                chosenMedium < LyricIslandBitmapRenderer.AUTO_FIT_SIZES_SP.first()
        )
    }

    @Test
    fun bitmapRenderer_invariantsAutoFitSizesAndAdjacentAlpha() {
        val sizes = LyricIslandBitmapRenderer.AUTO_FIT_SIZES_SP
        assertTrue("AUTO_FIT_SIZES_SP deve contenere 14.5f", sizes.any { abs(it - 14.5f) < 1e-4f })
        assertTrue("AUTO_FIT_SIZES_SP deve contenere 13.8f", sizes.any { abs(it - 13.8f) < 1e-4f })

        val adjacentAlpha = LyricIslandBitmapRenderer.ADJACENT_LINE_ALPHA_BYTE / 255f
        assertTrue(
            "ADJACENT_LINE_ALPHA_BYTE ($adjacentAlpha) deve stare nel range 0.38..0.44",
            adjacentAlpha in 0.38f..0.44f
        )
    }

    // -------------------------------------------------------------------------
    // 4. LyricSweepLayoutRegistry
    // -------------------------------------------------------------------------

    @Test
    fun sweepLayoutRegistry_lastSliceBoundedToBudgetAndFallbackD0T150() {
        // Caso normale: ultima slice vincolata al budget (rawLineEndOffsetMs - LAST_SLICE_TAIL_GUARD_MS)
        val rawLineEnd = 2200L
        val lastBounded = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
            delayMs = 1100L,
            durMs = 1100L,
            minDelayMs = 950L,
            rawTargetEndOffsetMs = rawLineEnd,
            rawLineEndOffsetMs = rawLineEnd,
            isHeld = false,
            isLastSlice = true
        )
        assertFalse("Lo sweep deve completarsi con animazione fino al 100%, non instantLit", lastBounded.isInstantLit)
        val ceiling = rawLineEnd - LyricSweepLayoutRegistry.LAST_SLICE_TAIL_GUARD_MS
        assertTrue(
            "Ultima slice (${lastBounded.chosenDelayMs} + ${lastBounded.chosenDurMs}) non deve sforare $ceiling",
            lastBounded.chosenDelayMs + lastBounded.chosenDurMs <= ceiling
        )

        // Caso budget strettissimo (< 260ms): fallback obbligatorio a d0_t150
        val tightFallback = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
            delayMs = 0L,
            durMs = 180L,
            minDelayMs = 0L,
            rawTargetEndOffsetMs = 300L,
            rawLineEndOffsetMs = 300L,
            isHeld = false,
            isLastSlice = true
        )
        assertFalse(tightFallback.isInstantLit)
        assertEquals(R.layout.island_sweep_slice_d0_t150, tightFallback.layoutId)
        assertEquals(0L, tightFallback.chosenDelayMs)
        assertEquals(150L, tightFallback.chosenDurMs)
    }

    @Test
    fun sweepLayoutRegistry_nonLastSliceEliminatesDeadPausesWithinLineCeiling() {
        // Slice non finale con budget 420ms: grazie a NON_LAST_SLICE_OVERLAP_TOLERANCE_MS (35ms)
        // può selezionare il bucket 440ms evitando una pausa morta di 160ms (260ms vs 420ms),
        // restando comunque dentro lineCeilingMs.
        val nonLast = LyricSweepLayoutRegistry.selectBoundedSliceLayout(
            delayMs = 0L,
            durMs = 420L,
            minDelayMs = 0L,
            rawTargetEndOffsetMs = 420L,
            rawLineEndOffsetMs = 2400L,
            isHeld = false,
            isLastSlice = false
        )
        assertFalse(nonLast.isInstantLit)
        assertEquals(0L, nonLast.chosenDelayMs)
        assertEquals(440L, nonLast.chosenDurMs)
        assertTrue(
            "Non deve mai sforare lineCeilingMs",
            nonLast.chosenDelayMs + nonLast.chosenDurMs <= 2400L - LyricSweepLayoutRegistry.LAST_SLICE_TAIL_GUARD_MS
        )
    }
}
