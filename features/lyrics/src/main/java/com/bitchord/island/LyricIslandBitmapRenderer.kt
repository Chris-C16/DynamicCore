package com.bitchord.island

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Fase visiva della singola parola rispetto alla posizione di riproduzione effettiva (`trackMs + offsetMs`).
 */
enum class WordVisualPhase {
    UPCOMING,
    ACTIVE,
    SUNG
}

/**
 * Stato tipografico puro (privo di dipendenze Android runtime, testabile direttamente in JVM)
 * per il rendering per singola parola in stile Apple Music.
 */
data class WordVisualState(
    val phase: WordVisualPhase,
    val effectiveTimeMs: Long,
    val rawProgress: Float,
    val fillProgress: Float,
    val pulse: Float,
    val translateY: Float,
    val scale: Float,
    val glowAlpha: Float
)

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (edge1 <= edge0) return if (x < edge0) 0f else 1f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Calcola lo stato visivo deterministico di una parola al timestamp [trackMs].
 *
 * - `t = trackMs + offsetMs` (default [PRE_ROLL_OFFSET_MS] = -20 ms)
 * - `rawProgress = clamp01((t - startMs) / max(endMs - startMs, 1))`
 * - `fillProgress = smoothstep(0f, 1f, rawProgress)`
 * - `pulse`:
 *   - `UPCOMING` (`t < startMs`): `0f`
 *   - `ACTIVE` (`t in startMs..endMs`): `smoothstep(0f, 0.2f, rawProgress) * (1f - smoothstep(0.55f, 1f, rawProgress))`
 *   - `SUNG` (`t > endMs`): decay residuo `0.25f * (1f - clamp01((t - endMs) / 350f))`
 * - `translateY = -2.0f * density * pulse`
 * - `scale = 1f + 0.03f * pulse`
 * - `glowAlpha = pulse`
 */
fun computeWordVisualState(
    trackMs: Long,
    startMs: Long,
    endMs: Long,
    offsetMs: Long = PRE_ROLL_OFFSET_MS,
    density: Float = 1f
): WordVisualState {
    val t = trackMs + offsetMs
    val durationMs = (endMs - startMs).coerceAtLeast(1L)
    val rawProgress = ((t - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val fillProgress = smoothstep(0f, 1f, rawProgress)

    val phase: WordVisualPhase
    val pulse: Float
    when {
        t < startMs -> {
            phase = WordVisualPhase.UPCOMING
            pulse = 0f
        }
        t <= endMs -> {
            phase = WordVisualPhase.ACTIVE
            val attack = smoothstep(0f, 0.2f, rawProgress)
            val release = 1f - smoothstep(0.55f, 1f, rawProgress)
            pulse = (attack * release).coerceIn(0f, 1f)
        }
        else -> {
            phase = WordVisualPhase.SUNG
            val decay = ((t - endMs).toFloat() / 350f).coerceIn(0f, 1f)
            pulse = (0.25f * (1f - decay)).coerceIn(0f, 1f)
        }
    }

    val translateY = -2.0f * density * pulse
    val scale = 1f + 0.03f * pulse
    val glowAlpha = pulse
    return WordVisualState(
        phase = phase,
        effectiveTimeMs = t,
        rawProgress = rawProgress,
        fillProgress = fillProgress,
        pulse = pulse,
        translateY = translateY,
        scale = scale,
        glowAlpha = glowAlpha
    )
}

fun computeWordVisualState(
    word: LyricWord,
    trackMs: Long,
    offsetMs: Long = PRE_ROLL_OFFSET_MS,
    density: Float = 1f
): WordVisualState = computeWordVisualState(
    trackMs = trackMs,
    startMs = word.startMs,
    endMs = word.endMs,
    offsetMs = offsetMs,
    density = density
)

internal const val PRIMARY_BASE_TEXT_SIZE_SP: Float = 15.2f // +15% rispetto a 13.2sp
internal const val PRIMARY_WRAPPED_TEXT_SIZE_SP: Float = 14.5f // +15% rispetto a 12.6sp
internal const val ADJACENT_SINGLE_LINE_RATIO: Float = 0.72f
internal const val ADJACENT_WRAPPED_MIN_RATIO: Float = 0.60f

/**
 * Calcola UNA SOLA dimensione condivisa e identica (`sp`) per strofa precedente e successiva:
 * - strofa attiva su 1 riga (senza overlap): ~72% della primaria (`10.944sp` su base `15.2sp`).
 * - strofa attiva su 2 righe wrapped o con secondaria sotto: ridotta proporzionalmente con floor leggibile al 60% (`9.12sp`).
 */
internal fun computeSymmetricAdjacentTextSizeSp(
    activeLineCount: Int,
    hasSecondaryLine: Boolean = false,
    primaryTextSizeSp: Float = PRIMARY_BASE_TEXT_SIZE_SP
): Float {
    val isCompact = activeLineCount >= 2 || hasSecondaryLine
    val ratio = if (isCompact) ADJACENT_WRAPPED_MIN_RATIO else ADJACENT_SINGLE_LINE_RATIO
    val floorSp = primaryTextSizeSp * ADJACENT_WRAPPED_MIN_RATIO
    return (primaryTextSizeSp * ratio).coerceAtLeast(floorSp)
}

/**
 * Renderer software (ARGB_8888 trasparente, density=320) per le strofe della pillola musicale HyperIsland:
 * - righe prev/next identiche e simmetriche con blur leggibile
 * - auto-fit font (15.0..11.4sp) per eliminare l'ellissi "..."
 * - slicing multi-slice pulito in passata singola nitida + fallback statico per pausa.
 *
 * Non chiama mai Bitmap.recycle() perché le bitmap vengono inviate a RemoteViews via Binder.
 */
object LyricIslandBitmapRenderer {

    data class ActiveSweepResult(
        val bitmap: Bitmap,
        val activeRow: Int,
        val cursorX: Float,
        val progressFraction: Float
    )

    data class TimedSlice(
        val dim: Bitmap,
        val lit: Bitmap,
        val startMs: Long,
        val endMs: Long,
        val isHeld: Boolean = false,
        val isRtl: Boolean = false
    )

    data class MultiSliceActiveResult(
        val row0Slices: List<TimedSlice>,
        val row1Slices: List<TimedSlice>?,
        val lineCount: Int,
        val vocalEndMs: Long
    )

    private data class CharToken(
        val charStart: Int,
        val charEnd: Int,
        val startMs: Long,
        val endMs: Long,
        val isSyllable: Boolean,
        val isHeld: Boolean = false
    )

    internal data class PixelSegment(
        var x0: Int,
        var x1: Int,
        var startMs: Long,
        var endMs: Long,
        var isHeld: Boolean = false
    )

    internal const val COALESCE_MIN_DUR_EARLY_MS = 360L
    internal const val COALESCE_MIN_DUR_LATE_MS = 550L
    internal const val COALESCE_LATE_OFFSET_MS = 1_800L
    internal const val COALESCE_MAX_VOCAL_GAP_MS = 180L

    /**
     * Accorpa parole rapide adiacenti nella stessa riga visiva per restare entro la risoluzione
     * affidabile dei bucket XML, preservando pause vocali reali (> 180 ms) e parole tenute (isHeld).
     * Garantisce copertura contigua esatta [0, rowWidthPx] senza buchi.
     */
    internal fun coalesceRowSegmentsForXmlGrid(
        input: List<PixelSegment>,
        lineStartMs: Long,
        rowWidthPx: Int
    ): MutableList<PixelSegment> {
        val safeW = rowWidthPx.coerceAtLeast(2)
        if (input.isEmpty()) return mutableListOf()
        val segments = input.mapTo(ArrayList(input.size)) {
            PixelSegment(it.x0, it.x1, it.startMs, maxOf(it.endMs, it.startMs + 40L), it.isHeld)
        }

        fun normalizeCoverage() {
            segments.removeAll { it.x1 <= it.x0 }
            if (segments.isEmpty()) return
            segments.first().x0 = 0
            segments.last().x1 = safeW
            for (i in 0 until segments.lastIndex) {
                val minX1 = (segments[i].x0 + 2).coerceAtMost(safeW)
                val maxX1 = (safeW - (segments.lastIndex - i) * 2).coerceAtLeast(minX1)
                val snapped = (segments[i].x1 and 1.inv()).coerceIn(minX1, maxX1)
                segments[i].x1 = snapped
                segments[i + 1].x0 = snapped
            }
            segments.last().x1 = safeW
        }

        normalizeCoverage()
        if (segments.size <= 1) return segments

        var idx = 0
        while (idx < segments.lastIndex) {
            val curr = segments[idx]
            val next = segments[idx + 1]
            val gapMs = (next.startMs - curr.endMs).coerceAtLeast(0L)
            val currDur = (curr.endMs - curr.startMs).coerceAtLeast(0L)
            val nextDur = (next.endMs - next.startMs).coerceAtLeast(0L)
            val minTargetDur = if ((curr.startMs - lineStartMs) >= COALESCE_LATE_OFFSET_MS) {
                COALESCE_MIN_DUR_LATE_MS
            } else {
                COALESCE_MIN_DUR_EARLY_MS
            }
            val nextIsShortTail = (idx + 1 == segments.lastIndex) && nextDur < minTargetDur
            val shouldCoalesce = !curr.isHeld &&
                !next.isHeld &&
                gapMs <= COALESCE_MAX_VOCAL_GAP_MS &&
                (currDur < minTargetDur || nextIsShortTail)

            if (shouldCoalesce) {
                curr.x1 = next.x1
                curr.endMs = maxOf(curr.endMs, next.endMs)
                segments.removeAt(idx + 1)
            } else {
                idx++
            }
        }

        normalizeCoverage()
        return segments
    }

    private data class RowBitmaps(
        val dim: Bitmap,
        val lit: Bitmap,
        val litHeld: Bitmap,
        val left: Float
    )

    private data class WordLayoutBox(
        val text: String,
        val startMs: Long,
        val endMs: Long,
        val rowIdx: Int,
        val x: Float,
        val baselineY: Float,
        val width: Float,
        val topY: Float,
        val bottomY: Float
    )

    // Larghezza sicura <= colonna sinistra reale della pillola (evita compressione orizzontale fitXY sulle slice!)
    private const val REF_COLUMN_WIDTH_DP = 204f
    private const val EFF_DENSITY = 1.5f
    private const val TARGET_BITMAP_DENSITY = 240
    internal const val CONTENT_WIDTH_PX = 306

    // BitChord LyricsShareCard.kt constants (1:1 ratios) + Apple Music word typography alphas
    private const val UNSUNG_ALPHA_BYTE = 115 // round(0.45f * 255) (line-only)
    private const val UNSUNG_WORD_ALPHA_BYTE = 87 // round(0.34f * 255) (word-synced base layer)
    private const val LIT_WORD_ALPHA_BYTE = 250 // round(0.98f * 255) (word-synced highlight layer)
    private const val WORD_FEATHER_FRACTION = 0.18f // 15%–22% della larghezza parola
    internal const val ADJACENT_LINE_ALPHA_BYTE = 106 // ~0.415f (range 0.38–0.44) per depth-of-field prev/next
    private const val ADJACENT_LINE_SHARP_ALPHA_BYTE = 98 // ~0.384f quando blur=0%
    private const val SUBTLE_LIT_BLOOM_ALPHA_BYTE = 92 // ~0.36f: bloom singola passata pulito (zero ombre sporche)
    private const val HELD_LIT_BLOOM_ALPHA_BYTE = 148 // ~0.58f: aura piu' intensa per parole tenute (singola passata)
    private const val GLOW_RATIO = 6f / 34f
    private const val FEATHER_RATIO = 30f / 34f

    private val BOLD_SANS_TYPEFACE: Typeface by lazy { Typeface.create("sans-serif", Typeface.BOLD) }
    private val DST_IN_XFERMODE: PorterDuffXfermode by lazy { PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val blurMaskFilterCache = java.util.concurrent.ConcurrentHashMap<Int, BlurMaskFilter>()
    private val verticalFadeShaderCache = java.util.concurrent.ConcurrentHashMap<Long, LinearGradient>()
    private val rightEdgeFadeShaderCache = java.util.concurrent.ConcurrentHashMap<Long, LinearGradient>()
    private val cachedTextPaint = ThreadLocal.withInitial {
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = BOLD_SANS_TYPEFACE
            letterSpacing = -0.015f
            textScaleX = 1f
        }
    }
    private val cachedMaskPaint = ThreadLocal.withInitial {
        Paint(Paint.ANTI_ALIAS_FLAG)
    }
    private val PREV_FADE_COLORS = intArrayOf(0x88FFFFFF.toInt(), Color.WHITE, Color.WHITE)
    private val NEXT_FADE_COLORS = intArrayOf(Color.WHITE, Color.WHITE, 0x88FFFFFF.toInt())
    private val PREV_FADE_STOPS = floatArrayOf(0f, 0.44f, 1f)
    private val NEXT_FADE_STOPS = floatArrayOf(0f, 0.56f, 1f)
    private val SWEEP_FEATHER_LTR_COLORS = intArrayOf(Color.WHITE, 0xB8FFFFFF.toInt(), Color.TRANSPARENT)
    private val SWEEP_FEATHER_RTL_COLORS = intArrayOf(Color.TRANSPARENT, 0xB8FFFFFF.toInt(), Color.WHITE)
    private val SWEEP_FEATHER_STOPS = floatArrayOf(0f, 0.52f, 1f)

    private fun obtainTextPaint(): TextPaint {
        return cachedTextPaint.get()!!.apply {
            typeface = BOLD_SANS_TYPEFACE
            letterSpacing = -0.015f
            textScaleX = 1f
            shader = null
            maskFilter = null
            clearShadowLayer()
        }
    }

    private fun obtainMaskPaint(): Paint {
        return cachedMaskPaint.get()!!.apply {
            xfermode = DST_IN_XFERMODE
            shader = null
        }
    }

    private fun obtainVerticalFadeShader(isPrev: Boolean, bmpH: Int): LinearGradient {
        val key = (if (isPrev) 1L else 0L) shl 32 or (bmpH.toLong() and 0xFFFFFFFFL)
        return verticalFadeShaderCache.getOrPut(key) {
            LinearGradient(
                0f,
                0f,
                0f,
                bmpH.toFloat(),
                if (isPrev) PREV_FADE_COLORS else NEXT_FADE_COLORS,
                if (isPrev) PREV_FADE_STOPS else NEXT_FADE_STOPS,
                Shader.TileMode.CLAMP
            )
        }
    }

    private fun obtainRightEdgeFadeShader(fadeStartX: Float, fadeEndX: Float): LinearGradient {
        val key = (fadeStartX.roundToInt().toLong() shl 32) or (fadeEndX.roundToInt().toLong() and 0xFFFFFFFFL)
        return rightEdgeFadeShaderCache.getOrPut(key) {
            LinearGradient(
                fadeStartX,
                0f,
                fadeEndX,
                0f,
                Color.WHITE,
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
    }

    private fun obtainBlurMaskFilter(radius: Float): BlurMaskFilter {
        val safeRadius = radius.coerceAtLeast(0.25f)
        val key = (safeRadius * 100f).roundToInt()
        return blurMaskFilterCache.getOrPut(key) {
            BlurMaskFilter(safeRadius, BlurMaskFilter.Blur.NORMAL)
        }
    }

    @Volatile
    private var cachedLitColorInput: Int = Int.MIN_VALUE
    @Volatile
    private var cachedLitColorPair: Pair<Int, Int>? = null

    private fun deriveAlbumLitColors(activeColor: Int): Pair<Int, Int> {
        val prevPair = cachedLitColorPair
        if (prevPair != null && cachedLitColorInput == activeColor) {
            return prevPair
        }
        val baseHsl = FloatArray(3)
        ColorUtils.colorToHSL(activeColor, baseHsl)
        if (baseHsl[1] < 0.08f) {
            return (Color.WHITE to Color.WHITE).also {
                cachedLitColorInput = activeColor
                cachedLitColorPair = it
            }
        }
        val accentHsl = floatArrayOf(
            baseHsl[0],
            baseHsl[1].coerceIn(0.45f, 1.0f),
            baseHsl[2].coerceAtLeast(0.60f)
        )
        val albumAccentBright = ColorUtils.HSLToColor(accentHsl)

        // Nucleo testo lit: luminosissimo con lieve tinta album (HSL L >= 0.93f)
        val litRaw = ColorUtils.blendARGB(albumAccentBright, Color.WHITE, 0.84f)
        val litHsl = FloatArray(3)
        ColorUtils.colorToHSL(litRaw, litHsl)
        if (litHsl[2] < 0.93f) litHsl[2] = 0.93f
        val litTextColor = ColorUtils.HSLToColor(litHsl)

        // Aura/Bloom lit e held: tinta molto chiara dell'album (HSL L >= 0.85f, zero ombra fangosa)
        val bloomRaw = ColorUtils.blendARGB(albumAccentBright, Color.WHITE, 0.68f)
        val bloomHsl = FloatArray(3)
        ColorUtils.colorToHSL(bloomRaw, bloomHsl)
        if (bloomHsl[2] < 0.85f) bloomHsl[2] = 0.85f
        val bloomColor = ColorUtils.HSLToColor(bloomHsl)

        return (litTextColor to bloomColor).also {
            cachedLitColorInput = activeColor
            cachedLitColorPair = it
        }
    }

    internal val AUTO_FIT_SIZES_SP = floatArrayOf(
        PRIMARY_BASE_TEXT_SIZE_SP,
        PRIMARY_WRAPPED_TEXT_SIZE_SP,
        13.8f,
        13.0f,
        12.2f,
        11.4f,
        10.6f,
        9.8f,
        9.2f,
        8.6f
    )
    private const val MIN_AUTO_FIT_TEXT_SIZE_SP = 8.6f
    internal const val HARD_MIN_AUTO_FIT_TEXT_SIZE_SP = 6.2f
    private const val AUTO_FIT_STEP_DOWN_SP = 0.6f

    private const val BLUR_CACHE_CAPACITY = 24
    private const val ADAPTIVE_POOL_SIZE = 3

    private val adaptivePoolLock = Any()
    private val adaptiveBitmapPool = arrayOfNulls<Bitmap>(ADAPTIVE_POOL_SIZE)
    private var adaptivePoolCursor = 0

    /**
     * Riusa un ring buffer di Bitmap ARGB_8888 trasparenti (ZERO .recycle()).
     */
    private fun acquireReusableAdaptiveBitmap(width: Int, height: Int): Bitmap {
        synchronized(adaptivePoolLock) {
            val slot = adaptivePoolCursor
            adaptivePoolCursor = (adaptivePoolCursor + 1) % ADAPTIVE_POOL_SIZE
            val existing = adaptiveBitmapPool[slot]
            if (existing != null && !existing.isRecycled && existing.width == width && existing.height == height) {
                existing.density = TARGET_BITMAP_DENSITY
                existing.eraseColor(Color.TRANSPARENT)
                return existing
            }
            val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                this.density = TARGET_BITMAP_DENSITY
            }
            adaptiveBitmapPool[slot] = created
            return created
        }
    }

    private fun computeSungCharFloat(line: LyricLine?, displayText: String, trackMs: Long): Float {
        if (displayText.isEmpty()) return 0f
        if (line != null && trackMs <= line.startMs) return 0f
        if (line != null && trackMs >= line.effectiveEndMs) return displayText.length.toFloat()
        if (line != null && line.hasWordTimestamps && line.words.isNotEmpty()) {
            val lastWordEndMs = line.words.maxOf { it.endMs }
            if (trackMs >= lastWordEndMs) return displayText.length.toFloat()
            var acc = 0f
            var searchCursor = 0
            val totalWords = line.words.size.coerceAtLeast(1)
            for (wIdx in line.words.indices) {
                val word = line.words[wIdx]
                val wordClean = word.text.trim()
                if (wordClean.isEmpty()) continue
                val rawIdx = displayText.indexOf(wordClean, searchCursor, ignoreCase = true)
                val foundIdx = if (rawIdx >= 0) {
                    rawIdx
                } else {
                    ((wIdx.toFloat() / totalWords) * displayText.length)
                        .toInt()
                        .coerceAtLeast(searchCursor)
                        .coerceAtMost(displayText.length)
                }
                val wordEndIdx = (foundIdx + wordClean.length).coerceAtMost(displayText.length)
                if (trackMs <= word.startMs) break
                if (trackMs >= word.endMs) {
                    acc = wordEndIdx.toFloat()
                    searchCursor = wordEndIdx
                    continue
                }
                val charsInWord = word.charsSungAt(trackMs).coerceIn(0f, wordClean.length.toFloat())
                acc = (foundIdx + charsInWord).coerceAtMost(displayText.length.toFloat())
                break
            }
            return acc
        }
        if (line != null && line.effectiveEndMs > line.startMs) {
            val frac = ((trackMs - line.startMs).toFloat() / (line.effectiveEndMs - line.startMs).toFloat())
                .coerceIn(0f, 1f)
            return frac * displayText.length
        }
        return displayText.length.toFloat()
    }

    private fun buildMultiLineAutoFitLayout(
        displayText: String,
        textPaint: TextPaint,
        candidateSizesSp: FloatArray,
        maxWidthPx: Int = (CONTENT_WIDTH_PX - 6).coerceAtLeast(120),
        maxLines: Int = 2,
        maxHeightPx: Int = (64f * EFF_DENSITY).roundToInt()
    ): StaticLayout {
        textPaint.typeface = BOLD_SANS_TYPEFACE
        textPaint.letterSpacing = -0.015f
        textPaint.textScaleX = 1f
        for (sp in candidateSizesSp) {
            textPaint.textSize = sp * EFF_DENSITY
            val probe = StaticLayout.Builder
                .obtain(displayText, 0, displayText.length, textPaint, maxWidthPx)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.0f)
                .setIncludePad(false)
                .build()
            if (probe.lineCount <= maxLines && probe.height <= maxHeightPx) {
                return probe
            }
        }
        var stepSp = ((candidateSizesSp.lastOrNull() ?: PRIMARY_WRAPPED_TEXT_SIZE_SP) - AUTO_FIT_STEP_DOWN_SP)
        while (stepSp >= HARD_MIN_AUTO_FIT_TEXT_SIZE_SP - 0.05f) {
            val clampedSp = stepSp.coerceAtLeast(HARD_MIN_AUTO_FIT_TEXT_SIZE_SP)
            textPaint.textSize = clampedSp * EFF_DENSITY
            val probe = StaticLayout.Builder
                .obtain(displayText, 0, displayText.length, textPaint, maxWidthPx)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.0f)
                .setIncludePad(false)
                .build()
            if (probe.lineCount <= maxLines && probe.height <= maxHeightPx) {
                return probe
            }
            if (clampedSp <= HARD_MIN_AUTO_FIT_TEXT_SIZE_SP) break
            stepSp -= AUTO_FIT_STEP_DOWN_SP
        }
        textPaint.textSize = HARD_MIN_AUTO_FIT_TEXT_SIZE_SP * EFF_DENSITY
        return StaticLayout.Builder
            .obtain(displayText, 0, displayText.length, textPaint, maxWidthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setLineSpacing(0f, 1.0f)
            .setIncludePad(false)
            .build()
    }

    /**
     * Pre-calcola le coordinate X/Y reali di ogni singola parola dentro [layout] (anche su 2 righe wrapped),
     * garantendo sempre `textScaleX = 1f` (draw 1:1 senza schiacciamento geometrico).
     */
    private fun layoutWordBoxes(
        layout: StaticLayout,
        line: LyricLine,
        textPaint: TextPaint,
        originX: Float,
        originY: Float
    ): List<WordLayoutBox> {
        val layoutText = layout.text.toString()
        if (layoutText.isEmpty() || line.words.isEmpty()) return emptyList()
        textPaint.textScaleX = 1f

        val lastRow = (layout.lineCount - 1).coerceAtLeast(0)
        val visibleEnd = layout.getLineVisibleEnd(lastRow).coerceIn(0, layoutText.length)
        if (visibleEnd <= 0) return emptyList()

        val boxes = ArrayList<WordLayoutBox>(line.words.size)
        var searchCursor = 0
        val totalWords = line.words.size.coerceAtLeast(1)

        for (wIdx in line.words.indices) {
            val word = line.words[wIdx]
            val wordClean = word.text.trim()
            if (wordClean.isEmpty()) continue

            val rawIdx = layoutText.indexOf(wordClean, searchCursor, ignoreCase = true)
            val foundIdx: Int
            val wordEndIdx: Int
            if (rawIdx >= 0) {
                foundIdx = rawIdx
                wordEndIdx = (rawIdx + wordClean.length).coerceAtMost(visibleEnd)
            } else {
                val stripped = wordClean.trim { !it.isLetterOrDigit() }
                val strippedIdx = if (stripped.isNotEmpty()) {
                    layoutText.indexOf(stripped, searchCursor, ignoreCase = true)
                } else {
                    -1
                }
                if (strippedIdx >= 0) {
                    var s = strippedIdx
                    var e = (strippedIdx + stripped.length).coerceAtMost(visibleEnd)
                    while (s > searchCursor && !layoutText[s - 1].isWhitespace() && !layoutText[s - 1].isLetterOrDigit()) {
                        s--
                    }
                    while (e < visibleEnd && !layoutText[e].isWhitespace() && !layoutText[e].isLetterOrDigit()) {
                        e++
                    }
                    foundIdx = s
                    wordEndIdx = e
                } else {
                    foundIdx = ((wIdx.toFloat() / totalWords) * visibleEnd)
                        .toInt()
                        .coerceIn(searchCursor, visibleEnd)
                    wordEndIdx = (foundIdx + wordClean.length).coerceAtMost(visibleEnd)
                }
            }
            if (foundIdx >= visibleEnd || wordEndIdx <= foundIdx) continue
            searchCursor = wordEndIdx

            val wStartMs = if (word.syllables.isNotEmpty()) word.syllables.minOf { it.startMs } else word.startMs
            val wEndMs = (if (word.syllables.isNotEmpty()) word.syllables.maxOf { it.endMs } else word.endMs)
                .coerceAtLeast(wStartMs + 1L)

            val startRow = layout.getLineForOffset(foundIdx).coerceIn(0, lastRow)
            val endRow = layout.getLineForOffset((wordEndIdx - 1).coerceAtLeast(foundIdx)).coerceIn(startRow, lastRow)
            val totalChars = (wordEndIdx - foundIdx).coerceAtLeast(1).toFloat()

            for (r in startRow..endRow) {
                val segStart = maxOf(foundIdx, layout.getLineStart(r))
                val segEnd = minOf(wordEndIdx, layout.getLineVisibleEnd(r))
                if (segEnd <= segStart) continue

                val segText = layoutText.substring(segStart, segEnd)
                if (segText.isBlank()) continue

                val segX = originX + layout.getPrimaryHorizontal(segStart)
                val segBaselineY = originY + layout.getLineBaseline(r)
                val segTopY = originY + layout.getLineTop(r)
                val segBottomY = originY + layout.getLineBottom(r)
                val segWidth = textPaint.measureText(segText).coerceAtLeast(1f)

                val frac0 = (segStart - foundIdx).toFloat() / totalChars
                val frac1 = (segEnd - foundIdx).toFloat() / totalChars
                val segStartMs = wStartMs + ((wEndMs - wStartMs) * frac0).roundToLong()
                val segEndMs = (wStartMs + ((wEndMs - wStartMs) * frac1).roundToLong()).coerceAtLeast(segStartMs + 1L)

                boxes.add(
                    WordLayoutBox(
                        text = segText,
                        startMs = segStartMs,
                        endMs = segEndMs,
                        rowIdx = r,
                        x = segX,
                        baselineY = segBaselineY,
                        width = segWidth,
                        topY = segTopY,
                        bottomY = segBottomY
                    )
                )
            }
        }
        return boxes
    }

    /**
     * Disegna ogni singola parola in stile Apple Music su [canvas]:
     * - `textScaleX = 1f` fisso (mai animato `textSize` o `textScaleX`)
     * - Base layer spento/traslucido (~0.34f alpha)
     * - Highlight layer luminoso (~0.98f alpha) con `LinearGradient` orizzontale `TileMode.CLAMP`
     *   e feathering 18% (entro 15%–22%) guidato da `fillProgress`
     * - Micro-lift (`translateY`) + micro-scala (`scale` ancorata a 50% X, 80% Y)
     * - Singola passata bloom pulita modulata da `glowAlpha` (zero doppia passata sporca).
     */
    private fun drawWordsAppleStyle(
        canvas: Canvas,
        boxes: List<WordLayoutBox>,
        textPaint: TextPaint,
        trackMs: Long,
        litColor: Int,
        albumBloomColor: Int,
        roleAlphaScale: Float,
        clipTop: Float,
        clipBottom: Float,
        clipWidth: Float
    ) {
        if (boxes.isEmpty()) return
        textPaint.textScaleX = 1f

        val baseAlpha = (UNSUNG_WORD_ALPHA_BYTE * roleAlphaScale).roundToInt().coerceIn(40, 255)
        val highlightAlpha = (LIT_WORD_ALPHA_BYTE * roleAlphaScale).roundToInt().coerceIn(96, 255)
        val baseColor = ColorUtils.setAlphaComponent(litColor, baseAlpha)
        val highlightColor = ColorUtils.setAlphaComponent(litColor, highlightAlpha)
        val glowBlurRadius = (textPaint.textSize * (3.5f / 34f)).coerceAtLeast(1.2f)

        canvas.save()
        canvas.clipRect(0f, clipTop, clipWidth, clipBottom)
        for (box in boxes) {
            val state = computeWordVisualState(
                trackMs = trackMs,
                startMs = box.startMs,
                endMs = box.endMs,
                offsetMs = PRE_ROLL_OFFSET_MS,
                density = EFF_DENSITY
            )
            val pivotX = box.x + box.width * 0.50f
            val pivotY = box.topY + (box.bottomY - box.topY) * 0.80f

            canvas.save()
            if (state.translateY != 0f) {
                canvas.translate(0f, state.translateY)
            }
            if (state.scale != 1f) {
                canvas.scale(state.scale, state.scale, pivotX, pivotY)
            }

            // 1. Base layer spento/traslucido
            textPaint.shader = null
            textPaint.maskFilter = null
            textPaint.color = baseColor
            textPaint.setShadowLayer(1.4f * EFF_DENSITY, 0f, 0.9f * EFF_DENSITY, 0x44000000)
            canvas.drawText(box.text, box.x, box.baselineY, textPaint)

            // 2. Highlight layer con feathering 18% guidato da fillProgress + singola passata bloom pulita
            if (state.fillProgress > 0.001f) {
                val featherW = (box.width * WORD_FEATHER_FRACTION).coerceAtLeast(4f * EFF_DENSITY)
                val gradStart = (box.x - featherW) + (box.width + featherW) * state.fillProgress
                val gradEnd = gradStart + featherW
                val fullyLit = state.fillProgress >= 0.999f

                // Singola passata bloom pulita via setShadowLayer (zero doppia passata, zero ombre sporche)
                textPaint.maskFilter = null
                val wordBloomAlpha = (SUBTLE_LIT_BLOOM_ALPHA_BYTE * roleAlphaScale * (0.45f + 0.55f * state.glowAlpha))
                    .roundToInt()
                    .coerceIn(24, 150)
                val wordBloomColor = ColorUtils.setAlphaComponent(albumBloomColor, wordBloomAlpha)
                textPaint.setShadowLayer(glowBlurRadius, 0f, 0f, wordBloomColor)
                if (fullyLit) {
                    textPaint.shader = null
                    textPaint.color = highlightColor
                } else {
                    val midHighlightColor = ColorUtils.setAlphaComponent(litColor, (highlightAlpha * 0.72f).roundToInt().coerceIn(0, 255))
                    textPaint.color = Color.WHITE
                    textPaint.shader = LinearGradient(
                        gradStart,
                        0f,
                        gradEnd,
                        0f,
                        intArrayOf(highlightColor, midHighlightColor, Color.TRANSPARENT),
                        SWEEP_FEATHER_STOPS,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawText(box.text, box.x, box.baselineY, textPaint)
            }

            canvas.restore()
        }
        canvas.restore()
        textPaint.shader = null
        textPaint.maskFilter = null
        textPaint.clearShadowLayer()
    }

    private fun drawSweptSingleLineBand(
        canvas: Canvas,
        bmpWidth: Int,
        bandTop: Float,
        bandHeight: Float,
        padX: Int,
        line: LyricLine?,
        displayText: String,
        trackMs: Long,
        fontSizeSp: Float,
        alignRight: Boolean,
        sweepRtl: Boolean,
        roleAlphaScale: Float,
        litColor: Int,
        albumBloomColor: Int
    ): Pair<Float, Float> {
        val safeMaxW = (bmpWidth - padX * 2).coerceAtLeast(120)
        val textPaint = obtainTextPaint()
        val fixedSizes = floatArrayOf(fontSizeSp, (fontSizeSp - 0.6f).coerceAtLeast(9.0f))
        val layout = buildMultiLineAutoFitLayout(
            displayText = displayText,
            textPaint = textPaint,
            candidateSizesSp = fixedSizes,
            maxWidthPx = safeMaxW,
            maxLines = 2,
            maxHeightPx = bandHeight.roundToInt().coerceAtLeast(16)
        )

        val layoutText = layout.text.toString()
        val lastRow = (layout.lineCount - 1).coerceAtLeast(0)
        val visibleEnd = layout.getLineVisibleEnd(lastRow).coerceIn(0, layoutText.length)
        val sungChar = computeSungCharFloat(line, layoutText, trackMs).coerceIn(0f, visibleEnd.toFloat())
        val progress = if (visibleEnd > 0) (sungChar / visibleEnd.toFloat()).coerceIn(0f, 1f) else 1f

        val lineLeft = (0..lastRow).minOf { layout.getLineLeft(it) }
        val lineRight = (0..lastRow).maxOf { layout.getLineRight(it) }
        val fittedW = (lineRight - lineLeft).coerceIn(1f, safeMaxW.toFloat())
        val rightEdge = (bmpWidth - padX).toFloat()
        val textLeftEdge = if (alignRight) {
            (rightEdge - fittedW).coerceAtLeast(padX.toFloat())
        } else {
            padX.toFloat()
        }
        val textRightEdge = (textLeftEdge + fittedW).coerceAtMost(rightEdge)
        val offsetY = bandTop + ((bandHeight - layout.height) / 2f).coerceAtLeast(0f)

        // Word-synced: motore tipografico per singola parola (Apple Music Style) con textScaleX = 1f.
        // Line-only (!hasWordTimestamps): mantiene intatto il percorso originale.
        if (line != null && line.hasWordTimestamps && line.words.isNotEmpty() && !sweepRtl) {
            val wordBoxes = layoutWordBoxes(
                layout = layout,
                line = line,
                textPaint = textPaint,
                originX = textLeftEdge - lineLeft,
                originY = offsetY
            )
            if (wordBoxes.isNotEmpty()) {
                drawWordsAppleStyle(
                    canvas = canvas,
                    boxes = wordBoxes,
                    textPaint = textPaint,
                    trackMs = trackMs,
                    litColor = litColor,
                    albumBloomColor = albumBloomColor,
                    roleAlphaScale = roleAlphaScale,
                    clipTop = bandTop,
                    clipBottom = bandTop + bandHeight,
                    clipWidth = bmpWidth.toFloat()
                )
                val edgeX = (textLeftEdge + fittedW * progress).coerceIn(textLeftEdge, textRightEdge)
                return (edgeX - padX) to progress
            }
        }

        val unsungAlpha = (UNSUNG_ALPHA_BYTE * roleAlphaScale).roundToInt().coerceIn(48, 255)
        val litAlpha = (255f * roleAlphaScale).roundToInt().coerceIn(96, 255)
        val bloomAlpha = (85f * roleAlphaScale).roundToInt().coerceIn(24, 255)

        // 1. Base spenta
        canvas.save()
        canvas.clipRect(0f, bandTop, bmpWidth.toFloat(), bandTop + bandHeight)
        canvas.translate(textLeftEdge - lineLeft, offsetY)
        textPaint.maskFilter = null
        textPaint.color = ColorUtils.setAlphaComponent(litColor, unsungAlpha)
        textPaint.setShadowLayer(1.5f * EFF_DENSITY, 0f, 1f * EFF_DENSITY, 0x55000000)
        layout.draw(canvas)
        canvas.restore()

        val featherFront = textPaint.textSize * FEATHER_RATIO
        val featherBack = 4f * EFF_DENSITY
        // Ancora esplicitamente l'origine RTL al bordo destro reale del testo (textRightEdge -> textLeftEdge)
        // e LTR al bordo sinistro reale del testo (textLeftEdge -> textRightEdge).
        val edgeX = if (sweepRtl) {
            (textRightEdge - (fittedW + featherFront) * progress).coerceIn(textLeftEdge - featherFront, textRightEdge)
        } else {
            (textLeftEdge + (fittedW + featherFront) * progress).coerceIn(textLeftEdge, textRightEdge + featherFront)
        }

        // 2. Passata illuminata con feather LTR o RTL (TileMode.CLAMP) + bloom singola passata pulito
        if (progress > 0.001f) {
            val glowBlurRadius = (textPaint.textSize * (3.2f / 34f)).coerceIn(1.2f, 2.8f)
            val softBloomColor = ColorUtils.setAlphaComponent(albumBloomColor, bloomAlpha)
            val litDrawColor = ColorUtils.setAlphaComponent(litColor, litAlpha)
            val rTop = bandTop
            val rBot = bandTop + bandHeight

            if (progress >= 0.985f) {
                canvas.save()
                canvas.clipRect(0f, rTop, bmpWidth.toFloat(), rBot)
                canvas.translate(textLeftEdge - lineLeft, offsetY)
                textPaint.maskFilter = null
                textPaint.color = litDrawColor
                textPaint.setShadowLayer(glowBlurRadius, 0f, 0f, softBloomColor)
                layout.draw(canvas)
                canvas.restore()
            } else {
                val layerId = canvas.saveLayer(0f, rTop, bmpWidth.toFloat(), rBot, null)
                canvas.clipRect(0f, rTop, bmpWidth.toFloat(), rBot)
                canvas.save()
                canvas.translate(textLeftEdge - lineLeft, offsetY)
                // Strofa attiva nitida con bloom singola passata pulito (zero doppia passata sporca)
                textPaint.maskFilter = null
                textPaint.color = litDrawColor
                textPaint.setShadowLayer(glowBlurRadius, 0f, 0f, softBloomColor)
                layout.draw(canvas)
                canvas.restore()

                val shader = if (sweepRtl) {
                    // RTL ancorato a textRightEdge: a progress=0 tutto il testo (<= textRightEdge) è TRANSPARENT;
                    // avanzando verso textLeftEdge illumina dal bordo destro verso sinistra.
                    LinearGradient(
                        edgeX,
                        0f,
                        edgeX + featherFront,
                        0f,
                        SWEEP_FEATHER_RTL_COLORS,
                        SWEEP_FEATHER_STOPS,
                        Shader.TileMode.CLAMP
                    )
                } else {
                    LinearGradient(
                        edgeX - featherFront,
                        0f,
                        edgeX + featherBack,
                        0f,
                        SWEEP_FEATHER_LTR_COLORS,
                        SWEEP_FEATHER_STOPS,
                        Shader.TileMode.CLAMP
                    )
                }
                val maskPaint = obtainMaskPaint().apply {
                    this.shader = shader
                }
                canvas.drawRect(0f, rTop, bmpWidth.toFloat(), rBot, maskPaint)
                canvas.restoreToCount(layerId)
            }
        }

        return (edgeX - padX) to progress
    }

    /**
     * Rendering adattivo multi-voce sulla stessa Bitmap ARGB_8888 riusata (ZERO .recycle(), ZERO XML):
     * - Solo PRIMARY: 1 riga centrata, allineata a sinistra, sweep LTR.
     * - Solo DUET_ALT o SECONDARY: 1 riga centrata, allineata a destra, sweep RTL, font compatto (~78%), alpha attenuato per cori.
     * - Sovrapposizione (PRIMARY + BACKGROUND/DUET): 2 bande verticali nella stessa Bitmap (~58% sopra LTR, ~42% sotto RTL a destra),
     *   entrambi gli avanzamenti calcolati allo stesso [trackMs].
     */
    fun renderAdaptiveVocalFrame(
        frame: ActiveVocalFrame,
        fallbackText: String,
        trackMs: Long,
        activeColor: Int = Color.WHITE,
        voicePalette: VoiceColorPalette? = null
    ): ActiveSweepResult {
        val padX = (3f * EFF_DENSITY).roundToInt()
        val bmpW = CONTENT_WIDTH_PX + padX * 2
        // <= 48dp (maxHeight di island_sweep_row_static.xml) per evitare qualsiasi compressione verticale!
        val bmpH = (46f * EFF_DENSITY).roundToInt()
        val bmp = acquireReusableAdaptiveBitmap(bmpW, bmpH)
        val canvas = Canvas(bmp).apply { setMatrix(null) }

        val primary = frame.primary
        val secondary = frame.secondaryOrDuet

        fun resolveSlotColors(slot: Int): Pair<Int, Int> {
            val base = if (voicePalette != null && slot > 0) {
                voicePalette.colorForSlot(slot)
            } else {
                activeColor
            }
            return deriveAlbumLitColors(base)
        }

        return when {
            primary != null && secondary != null -> {
                // Sovrapposizione: PRIMARY sopra col proprio colore slot + SECONDARY/DUET sotto col proprio colore distinto
                val topBandH = bmpH * 0.58f
                val botBandH = bmpH - topBandH
                val primaryText = primary.fullText.trim().ifEmpty { fallbackText.trim() }
                val secText = secondary.fullText.trim()
                val isDuet = secondary.vocalRole == VocalRole.DUET_ALT
                val secAlphaScale = if (isDuet) 0.94f else 0.74f
                val (pLit, pBloom) = resolveSlotColors(primary.voiceSlot)
                val (sLit, sBloom) = resolveSlotColors(secondary.voiceSlot)

                val (pCursor, pProg) = if (primaryText.isNotEmpty()) {
                    drawSweptSingleLineBand(
                        canvas = canvas,
                        bmpWidth = bmpW,
                        bandTop = 0f,
                        bandHeight = topBandH,
                        padX = padX,
                        line = primary,
                        displayText = primaryText,
                        trackMs = trackMs,
                        fontSizeSp = 13.0f,
                        alignRight = false,
                        sweepRtl = false,
                        roleAlphaScale = 1.0f,
                        litColor = pLit,
                        albumBloomColor = pBloom
                    )
                } else {
                    0f to 0f
                }

                if (secText.isNotEmpty()) {
                    drawSweptSingleLineBand(
                        canvas = canvas,
                        bmpWidth = bmpW,
                        bandTop = topBandH,
                        bandHeight = botBandH,
                        padX = padX,
                        line = secondary,
                        displayText = secText,
                        trackMs = trackMs,
                        fontSizeSp = 10.0f,
                        alignRight = false,
                        sweepRtl = false,
                        roleAlphaScale = secAlphaScale,
                        litColor = sLit,
                        albumBloomColor = sBloom
                    )
                }
                ActiveSweepResult(bmp, 0, pCursor, pProg)
            }

            primary == null && secondary != null -> {
                // Feat/duetto a turni (DUET_ALT): font pieno (14.0sp) + colore del proprio slot;
                // Coro/ad-lib (SECONDARY): scala ridotta (10.6sp) + alpha attenuato.
                val secText = secondary.fullText.trim().ifEmpty { fallbackText.trim() }
                val isDuet = secondary.vocalRole == VocalRole.DUET_ALT
                val secAlphaScale = if (isDuet) 1.0f else 0.74f
                val secFontSp = if (isDuet) 14.0f else 10.6f
                val (sLit, sBloom) = resolveSlotColors(secondary.voiceSlot)
                val (cursor, prog) = if (secText.isNotEmpty()) {
                    drawSweptSingleLineBand(
                        canvas = canvas,
                        bmpWidth = bmpW,
                        bandTop = 0f,
                        bandHeight = bmpH.toFloat(),
                        padX = padX,
                        line = secondary,
                        displayText = secText,
                        trackMs = trackMs,
                        fontSizeSp = secFontSp,
                        alignRight = false,
                        sweepRtl = false,
                        roleAlphaScale = secAlphaScale,
                        litColor = sLit,
                        albumBloomColor = sBloom
                    )
                } else {
                    0f to 0f
                }
                ActiveSweepResult(bmp, 0, cursor, prog)
            }

            else -> {
                val (pLit, pBloom) = resolveSlotColors(primary?.voiceSlot ?: 0)
                val text = (primary?.fullText?.takeIf { it.isNotBlank() } ?: fallbackText).trim()
                val (cursor, prog) = if (text.isNotEmpty()) {
                    drawSweptSingleLineBand(
                        canvas = canvas,
                        bmpWidth = bmpW,
                        bandTop = 0f,
                        bandHeight = bmpH.toFloat(),
                        padX = padX,
                        line = primary,
                        displayText = text,
                        trackMs = trackMs,
                        fontSizeSp = 14.5f,
                        alignRight = false,
                        sweepRtl = false,
                        roleAlphaScale = 1.0f,
                        litColor = pLit,
                        albumBloomColor = pBloom
                    )
                } else {
                    0f to 0f
                }
                ActiveSweepResult(bmp, 0, cursor, prog)
            }
        }
    }

    /**
     * Pipeline multi-slice UNIFICATA per Focus Island 7901 (ZERO modifiche XML, ZERO .recycle(), ZERO spam IPC):
     * - Solo PRIMARY: usa renderMultiSliceActiveRows originale 1:1.
     * - Solo DUET_ALT / SECONDARY: 1 riga allineata a destra con auto-fit (zero clipping a sinistra) e slice RTL.
     * - Sovrapposizione (PRIMARY + SECONDARY/DUET): 2 bande verticali nella stessa pipeline multi-slice
     *   (row0Slices = PRIMARY ~58% LTR a sinistra; row1Slices = SECONDARY/DUET ~42% RTL a destra),
     *   entrambe pre-schedulate insieme in un singolo notify() entro PRE_SCHEDULE_WINDOW_MS.
     */
    fun renderMultiSliceVocalFrame(
        frame: ActiveVocalFrame?,
        fallbackText: String,
        lyricPosMs: Long,
        activeColor: Int = Color.WHITE,
        voicePalette: VoiceColorPalette? = null
    ): MultiSliceActiveResult {
        if (frame == null || (!frame.hasOverlap && !frame.isOnlySecondaryOrDuet)) {
            val slotColor = if (voicePalette != null && (frame?.primary?.voiceSlot ?: 0) > 0) {
                voicePalette.colorForSlot(frame!!.primary!!.voiceSlot)
            } else {
                activeColor
            }
            return renderMultiSliceActiveRows(
                line = frame?.primary,
                fallbackText = fallbackText,
                lyricPosMs = lyricPosMs,
                activeColor = slotColor
            )
        }

        val padX = (3f * EFF_DENSITY).roundToInt()

        fun renderBandMultiSlice(
            line: LyricLine,
            candidateSizesSp: FloatArray,
            topPadDp: Float,
            botPadDp: Float,
            roleAlphaScale: Float,
            maxSlices: Int,
            bandColor: Int,
            allowTwoVisualRows: Boolean = false
        ): Pair<List<TimedSlice>, List<TimedSlice>?> {
            val (litColor, albumBloomColor) = deriveAlbumLitColors(bandColor)
            val displayText = line.fullText.trim()
            val topPad = (topPadDp * EFF_DENSITY).roundToInt()
            val botPad = (botPadDp * EFF_DENSITY).roundToInt()
            val safeMaxW = CONTENT_WIDTH_PX.coerceAtLeast(120)
            val textPaint = obtainTextPaint()
            val maxHForBand = if (allowTwoVisualRows) (56f * EFF_DENSITY).roundToInt() else (32f * EFF_DENSITY).roundToInt()
            val layout = buildMultiLineAutoFitLayout(
                displayText = displayText,
                textPaint = textPaint,
                candidateSizesSp = candidateSizesSp,
                maxWidthPx = safeMaxW,
                maxLines = 2,
                maxHeightPx = maxHForBand
            )
            val visualLines = layout.lineCount.coerceIn(1, 2)

            val isWordSyncedBand = line.hasWordTimestamps && line.words.isNotEmpty()
            val unsungBaseByte = if (isWordSyncedBand) UNSUNG_WORD_ALPHA_BYTE else UNSUNG_ALPHA_BYTE
            val litBaseByte = if (isWordSyncedBand) LIT_WORD_ALPHA_BYTE else 255
            val unsungAlpha = (unsungBaseByte * roleAlphaScale).roundToInt().coerceIn(40, 255)
            val litAlpha = (litBaseByte * roleAlphaScale).roundToInt().coerceIn(96, 255)
            val bandBloomAlpha = (SUBTLE_LIT_BLOOM_ALPHA_BYTE * roleAlphaScale).roundToInt().coerceIn(28, 128)
            val bandBloomColor = ColorUtils.setAlphaComponent(albumBloomColor, bandBloomAlpha)
            val bandBloomRadius = (textPaint.textSize * (3.0f / 34f)).coerceIn(1.2f, 2.6f)

            val startMs = line.startMs
            val wordMaxEnd = if (line.hasWordTimestamps && line.words.isNotEmpty()) {
                line.words.maxOf { it.endMs }.coerceAtLeast(startMs + 240L)
            } else {
                line.effectiveEndMs
            }
            val endMs = minOf(line.effectiveEndMs, wordMaxEnd).coerceAtLeast(startMs + 240L)

            fun sliceVisualRow(rowIdx: Int, rowStartMs: Long, rowEndMs: Long, rTopPad: Int, rBotPad: Int): List<TimedSlice> {
                val fm = textPaint.fontMetrics
                val baseline = layout.getLineBaseline(rowIdx)
                val rowTop = baseline + floor(fm.ascent).toInt()
                val rowBot = baseline + ceil(fm.descent).toInt()
                val rowH = (rowBot - rowTop).coerceAtLeast(14)

                val lineLeft = layout.getLineLeft(rowIdx)
                val lineRight = layout.getLineRight(rowIdx)
                val fittedW = ceil(lineRight - lineLeft).toInt().coerceIn(24, safeMaxW)
                val bmpW = ((fittedW + padX * 2) and 1.inv()).coerceAtLeast(24)
                val bmpH = rowH + rTopPad + rBotPad
                val startX = padX.toFloat()

                val dimBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
                    this.density = TARGET_BITMAP_DENSITY
                }
                val litBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
                    this.density = TARGET_BITMAP_DENSITY
                }

                val clipTop = if (visualLines > 1) (rTopPad - 1).toFloat().coerceAtLeast(0f) else 0f
                val clipBot = if (visualLines > 1) (rTopPad + rowH + 1).toFloat().coerceAtMost(bmpH.toFloat()) else bmpH.toFloat()

                val dimCanvas = Canvas(dimBmp)
                textPaint.maskFilter = null
                textPaint.color = ColorUtils.setAlphaComponent(litColor, unsungAlpha)
                textPaint.setShadowLayer(1.5f * EFF_DENSITY, 0f, 1f * EFF_DENSITY, 0x55000000)
                dimCanvas.save()
                dimCanvas.clipRect(0f, clipTop, bmpW.toFloat(), clipBot)
                dimCanvas.translate(startX - lineLeft, (rTopPad - rowTop).toFloat())
                layout.draw(dimCanvas)
                dimCanvas.restore()

                val litCanvas = Canvas(litBmp)
                litCanvas.save()
                litCanvas.clipRect(0f, clipTop, bmpW.toFloat(), clipBot)
                litCanvas.translate(startX - lineLeft, (rTopPad - rowTop).toFloat())
                textPaint.maskFilter = null
                textPaint.color = ColorUtils.setAlphaComponent(litColor, litAlpha)
                textPaint.setShadowLayer(bandBloomRadius, 0f, 0f, bandBloomColor)
                layout.draw(litCanvas)
                litCanvas.restore()

                val textStartX = (startX.roundToInt() and 1.inv()).coerceIn(0, bmpW - 2)
                val textEndX = ((startX + fittedW).roundToInt() and 1.inv()).coerceIn(textStartX + 2, bmpW)
                val textSpanPx = (textEndX - textStartX).coerceAtLeast(2)

                val sliceCount = when {
                    textSpanPx < 64 || (rowEndMs - rowStartMs) < 420L -> 1
                    else -> (textSpanPx / 88).coerceIn(2, maxSlices)
                }
                if (sliceCount <= 1) {
                    return listOf(TimedSlice(dimBmp, litBmp, rowStartMs, rowEndMs, isHeld = false, isRtl = false))
                }

                val boundaries = IntArray(sliceCount + 1)
                boundaries[0] = 0
                boundaries[sliceCount] = bmpW
                for (k in 1 until sliceCount) {
                    val frac = k.toFloat() / sliceCount.toFloat()
                    val rawX = textStartX + (textSpanPx * frac).roundToInt()
                    val snapped = (rawX and 1.inv()).coerceIn(boundaries[k - 1] + 2, bmpW - 2)
                    boundaries[k] = snapped
                }

                val totalDur = (rowEndMs - rowStartMs).coerceAtLeast(240L)
                val slices = ArrayList<TimedSlice>(sliceCount)
                var prevEnd = rowStartMs
                for (k in 0 until sliceCount) {
                    val x0 = boundaries[k]
                    val w = (boundaries[k + 1] - x0).coerceAtLeast(0)
                    if (w <= 0) continue
                    val sStart = prevEnd
                    val sEnd = if (k == sliceCount - 1) {
                        maxOf(rowEndMs, sStart + 90L)
                    } else {
                        (rowStartMs + ((totalDur * (k + 1)) / sliceCount)).coerceAtLeast(sStart + 90L)
                    }
                    prevEnd = sEnd
                    val dimSlice = Bitmap.createBitmap(dimBmp, x0, 0, w, bmpH).apply {
                        this.density = TARGET_BITMAP_DENSITY
                    }
                    val litSlice = Bitmap.createBitmap(litBmp, x0, 0, w, bmpH).apply {
                        this.density = TARGET_BITMAP_DENSITY
                    }
                    slices.add(TimedSlice(dimSlice, litSlice, sStart, sEnd, isHeld = false, isRtl = false))
                }
                return slices.ifEmpty { listOf(TimedSlice(dimBmp, litBmp, rowStartMs, rowEndMs, isHeld = false, isRtl = false)) }
            }

            if (visualLines == 2 && allowTwoVisualRows) {
                val c0 = (layout.getLineVisibleEnd(0) - layout.getLineStart(0)).coerceAtLeast(1)
                val c1 = (layout.getLineVisibleEnd(1) - layout.getLineStart(1)).coerceAtLeast(1)
                val ratio = (c0.toFloat() / (c0 + c1).toFloat()).coerceIn(0.35f, 0.70f)
                val splitMs = startMs + ((endMs - startMs) * ratio).roundToLong()
                val padCompact = (1.5f * EFF_DENSITY).roundToInt()
                val r0 = sliceVisualRow(0, startMs, splitMs, topPad, padCompact)
                val r1 = sliceVisualRow(1, splitMs, endMs, padCompact, botPad)
                return r0 to r1
            }

            // Se 2 righe dentro una singola banda (overlap), disegna entrambe le righe pulite in un'unica bitmap
            if (visualLines == 2) {
                val fittedW = (0..1).maxOf { ceil(layout.getLineRight(it) - layout.getLineLeft(it)).toInt() }.coerceIn(24, safeMaxW)
                val bmpW = ((fittedW + padX * 2) and 1.inv()).coerceAtLeast(24)
                val bmpH = layout.height + topPad + botPad
                val dimBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply { this.density = TARGET_BITMAP_DENSITY }
                val litBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply { this.density = TARGET_BITMAP_DENSITY }
                val dc = Canvas(dimBmp)
                textPaint.maskFilter = null
                textPaint.color = ColorUtils.setAlphaComponent(litColor, unsungAlpha)
                textPaint.setShadowLayer(1.5f * EFF_DENSITY, 0f, 1f * EFF_DENSITY, 0x55000000)
                dc.save(); dc.translate(padX.toFloat(), topPad.toFloat()); layout.draw(dc); dc.restore()
                val lc = Canvas(litBmp)
                textPaint.maskFilter = null
                textPaint.color = ColorUtils.setAlphaComponent(litColor, litAlpha)
                textPaint.setShadowLayer(bandBloomRadius, 0f, 0f, bandBloomColor)
                lc.save(); lc.translate(padX.toFloat(), topPad.toFloat()); layout.draw(lc); lc.restore()
                return listOf(TimedSlice(dimBmp, litBmp, startMs, endMs, isHeld = false, isRtl = false)) to null
            }

            return sliceVisualRow(0, startMs, endMs, topPad, botPad) to null
        }

        val primary = frame.primary
        val secondary = frame.secondaryOrDuet

        return when {
            primary != null && secondary != null -> {
                val isDuet = secondary.vocalRole == VocalRole.DUET_ALT
                val secAlpha = if (isDuet) 0.94f else 0.74f
                val pColor = if (voicePalette != null && primary.voiceSlot > 0) voicePalette.colorForSlot(primary.voiceSlot) else activeColor
                val sColor = voicePalette?.colorForSlot(secondary.voiceSlot) ?: activeColor
                val (r0, _) = renderBandMultiSlice(
                    line = primary,
                    candidateSizesSp = floatArrayOf(13.8f, 13.1f),
                    topPadDp = 3f,
                    botPadDp = 1f,
                    roleAlphaScale = 1.0f,
                    maxSlices = 4,
                    bandColor = pColor,
                    allowTwoVisualRows = false
                )
                val (r1, _) = renderBandMultiSlice(
                    line = secondary,
                    candidateSizesSp = floatArrayOf(9.4f, 9.0f),
                    topPadDp = 1f,
                    botPadDp = 3f,
                    roleAlphaScale = secAlpha,
                    maxSlices = 4,
                    bandColor = sColor,
                    allowTwoVisualRows = false
                )
                val vocalEnd = maxOf(primary.effectiveEndMs, secondary.effectiveEndMs)
                MultiSliceActiveResult(
                    row0Slices = r0,
                    row1Slices = r1,
                    lineCount = 2,
                    vocalEndMs = vocalEnd
                )
            }

            primary == null && secondary != null -> {
                // Feat/duetto a turni (DUET_ALT) o coro (SECONDARY): wrap pulito fino a 2 righe!
                val isDuet = secondary.vocalRole == VocalRole.DUET_ALT
                val secAlpha = if (isDuet) 1.0f else 0.74f
                val sColor = voicePalette?.colorForSlot(secondary.voiceSlot) ?: activeColor
                val sizes = if (isDuet) {
                    floatArrayOf(15.0f, 14.3f)
                } else {
                    floatArrayOf(10.2f, 9.6f)
                }
                val (r0, r1) = renderBandMultiSlice(
                    line = secondary,
                    candidateSizesSp = sizes,
                    topPadDp = 4f,
                    botPadDp = 4f,
                    roleAlphaScale = secAlpha,
                    maxSlices = 4,
                    bandColor = sColor,
                    allowTwoVisualRows = true
                )
                MultiSliceActiveResult(
                    row0Slices = r0,
                    row1Slices = r1,
                    lineCount = if (r1 != null) 2 else 1,
                    vocalEndMs = secondary.effectiveEndMs
                )
            }

            else -> renderMultiSliceActiveRows(primary, fallbackText, lyricPosMs, activeColor)
        }
    }

    /**
     * Calcola il prossimo evento strutturale reale (fine finestra voce o prossima slice oltre [maxWindowMs])
     * senza mai generare wakeup ad alta frequenza.
     */
    fun computeNextAdaptiveWakeupMs(
        frame: ActiveVocalFrame,
        trackMs: Long,
        maxWindowMs: Long
    ): Long {
        val candidates = ArrayList<Long>(4)
        frame.primary?.effectiveEndMs?.takeIf { it > trackMs }?.let { candidates.add(it) }
        frame.secondaryOrDuet?.effectiveEndMs?.takeIf { it > trackMs }?.let { candidates.add(it) }
        val earliest = candidates.minOrNull() ?: return Long.MAX_VALUE
        return if ((earliest - trackMs) > maxWindowMs) trackMs + maxWindowMs else earliest
    }

    private val blurCacheLock = Any()
    private val blurCache = object : LinkedHashMap<String, Bitmap>(BLUR_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            return size > BLUR_CACHE_CAPACITY
        }
    }

    fun clearCache() {
        synchronized(blurCacheLock) {
            blurCache.clear()
        }
    }

    /**
     * Helper puro (testabile via JVM unit test) che bilancia una strofa su 2 righe
     * minimizzando la differenza di larghezza tra riga 0 e riga 1 entro [maxWidthPx].
     */
    internal fun buildBalancedTwoLineText(
        displayText: String,
        maxWidthPx: Float,
        measureText: (String) -> Float
    ): String {
        val clean = displayText.trim()
        if (!clean.contains(' ')) return clean
        val words = clean.split(' ').filter { it.isNotEmpty() }
        if (words.size < 3) return clean
        var bestSplit = -1
        var bestDiff = Float.MAX_VALUE
        for (i in 1 until words.size) {
            val l0 = words.subList(0, i).joinToString(" ")
            val l1 = words.subList(i, words.size).joinToString(" ")
            val w0 = measureText(l0)
            val w1 = measureText(l1)
            if (w0 <= maxWidthPx && w1 <= maxWidthPx) {
                val diff = abs(w0 - w1)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestSplit = i
                }
            }
        }
        return if (bestSplit > 0) {
            words.subList(0, bestSplit).joinToString(" ") + "\n" +
                words.subList(bestSplit, words.size).joinToString(" ")
        } else {
            clean
        }
    }

    /**
     * Helper puro (testabile via JVM unit test) che seleziona la massima dimensione font (`sp`)
     * che permette alla riga attiva di stare entro [maxLines] e [maxHeightPx] senza mai troncare con `...`.
     */
    internal fun selectAutoFitSizeSp(
        displayText: String,
        candidateSizesSp: FloatArray = AUTO_FIT_SIZES_SP,
        minSizeSp: Float = HARD_MIN_AUTO_FIT_TEXT_SIZE_SP,
        maxLines: Int = 2,
        maxHeightPx: Int = Int.MAX_VALUE,
        stepDownSp: Float = AUTO_FIT_STEP_DOWN_SP,
        measureLineCount: (sp: Float, text: String) -> Int,
        measureHeightPx: (sp: Float, text: String) -> Int = { _, _ -> 0 }
    ): Float {
        for (sp in candidateSizesSp) {
            val lc = measureLineCount(sp, displayText)
            if (lc <= maxLines && measureHeightPx(sp, displayText) <= maxHeightPx) {
                return sp
            }
        }
        var stepSp = ((candidateSizesSp.lastOrNull() ?: MIN_AUTO_FIT_TEXT_SIZE_SP) - stepDownSp)
        while (stepSp >= minSizeSp - 0.05f) {
            val clampedSp = stepSp.coerceAtLeast(minSizeSp)
            val lc = measureLineCount(clampedSp, displayText)
            if (lc <= maxLines && measureHeightPx(clampedSp, displayText) <= maxHeightPx) {
                return clampedSp
            }
            if (clampedSp <= minSizeSp) break
            stepSp -= stepDownSp
        }
        return minSizeSp
    }

    private fun buildBalancedTwoLineText(
        displayText: String,
        textPaint: TextPaint
    ): String = buildBalancedTwoLineText(
        displayText = displayText,
        maxWidthPx = CONTENT_WIDTH_PX.toFloat(),
        measureText = { textPaint.measureText(it) }
    )

    private fun buildAutoFitLayout(
        displayText: String,
        textPaint: TextPaint,
        @Suppress("UNUSED_PARAMETER") padY: Int = (2f * EFF_DENSITY).roundToInt()
    ): StaticLayout {
        textPaint.typeface = BOLD_SANS_TYPEFACE
        textPaint.letterSpacing = -0.015f
        textPaint.textScaleX = 1f
        val maxActiveHeightPx = (62f * EFF_DENSITY).roundToInt()
        val twoLineTotalPadPx = (10f * EFF_DENSITY).roundToInt()

        fun tryFitAtSize(sp: Float): StaticLayout? {
            textPaint.textSize = sp * EFF_DENSITY
            val probe = StaticLayout.Builder
                .obtain(displayText, 0, displayText.length, textPaint, CONTENT_WIDTH_PX)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.0f)
                .setIncludePad(false)
                .build()
            if (probe.lineCount == 1) {
                return probe
            }
            if (probe.lineCount == 2) {
                val balanced = buildBalancedTwoLineText(displayText, textPaint)
                val balancedProbe = if (balanced != displayText) {
                    StaticLayout.Builder
                        .obtain(balanced, 0, balanced.length, textPaint, CONTENT_WIDTH_PX)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(0f, 1.0f)
                        .setIncludePad(false)
                        .build()
                } else {
                    probe
                }
                if (balancedProbe.lineCount == 2 && (balancedProbe.height + twoLineTotalPadPx) <= maxActiveHeightPx) {
                    return balancedProbe
                }
                if ((probe.height + twoLineTotalPadPx) <= maxActiveHeightPx) {
                    return probe
                }
            }
            return null
        }

        for (sp in AUTO_FIT_SIZES_SP) {
            tryFitAtSize(sp)?.let { return it }
        }

        // Continua a scalare dolcemente il font (textScaleX = 1f) per strofe molto lunghe:
        // mai troncare con "..." e mai tagliare parole finali.
        var stepSp = MIN_AUTO_FIT_TEXT_SIZE_SP - AUTO_FIT_STEP_DOWN_SP
        while (stepSp >= HARD_MIN_AUTO_FIT_TEXT_SIZE_SP - 0.05f) {
            val clampedSp = stepSp.coerceAtLeast(HARD_MIN_AUTO_FIT_TEXT_SIZE_SP)
            tryFitAtSize(clampedSp)?.let { return it }
            if (clampedSp <= HARD_MIN_AUTO_FIT_TEXT_SIZE_SP) break
            stepSp -= AUTO_FIT_STEP_DOWN_SP
        }

        textPaint.textSize = HARD_MIN_AUTO_FIT_TEXT_SIZE_SP * EFF_DENSITY
        val balancedFallback = buildBalancedTwoLineText(displayText, textPaint)
        return StaticLayout.Builder
            .obtain(balancedFallback, 0, balancedFallback.length, textPaint, CONTENT_WIDTH_PX)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(2)
            .setLineSpacing(0f, 1.0f)
            .setIncludePad(false)
            .build()
    }

    fun renderBlurredLine(
        text: String,
        @Suppress("UNUSED_PARAMETER") widthPx: Int,
        @Suppress("UNUSED_PARAMETER") density: Float,
        isPrev: Boolean,
        cacheKey: String,
        compactMode: Boolean = false,
        blurIntensityPercent: Int = 100,
        tintColor: Int = Color.WHITE
    ): Bitmap {
        val clampedBlurPercent = blurIntensityPercent.coerceIn(0, 150)
        val (adjTint, _) = deriveAlbumLitColors(tintColor)
        val trimmed = text.trim()
        val fontSizeSp = computeSymmetricAdjacentTextSizeSp(
            activeLineCount = if (compactMode) 2 else 1
        )
        val padX = (3f * EFF_DENSITY).roundToInt()
        val bmpW = CONTENT_WIDTH_PX + padX * 2
        val bmpH = (fontSizeSp * 1.45f * EFF_DENSITY).roundToInt().coerceAtLeast((14f * EFF_DENSITY).roundToInt())

        val key = if (trimmed.isEmpty()) {
            "__empty__|$bmpW|$bmpH"
        } else {
            "$cacheKey|$CONTENT_WIDTH_PX|$isPrev|$compactMode|$clampedBlurPercent|$adjTint|$trimmed"
        }
        synchronized(blurCacheLock) {
            blurCache[key]?.let { cached ->
                if (!cached.isRecycled) return cached
            }
        }

        if (trimmed.isEmpty()) {
            val emptyBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
                this.density = TARGET_BITMAP_DENSITY
            }
            synchronized(blurCacheLock) {
                blurCache[key] = emptyBmp
            }
            return emptyBmp
        }

        val fontSize = fontSizeSp * EFF_DENSITY
        val blurRadius = (0.35f * (clampedBlurPercent / 100f)) * EFF_DENSITY

        val paint = obtainTextPaint().apply {
            textSize = fontSize
            if (blurRadius >= 0.25f) {
                color = ColorUtils.setAlphaComponent(adjTint, ADJACENT_LINE_ALPHA_BYTE)
                maskFilter = obtainBlurMaskFilter(blurRadius)
            } else {
                color = ColorUtils.setAlphaComponent(adjTint, ADJACENT_LINE_SHARP_ALPHA_BYTE)
                maskFilter = null
            }
            setShadowLayer(1.1f * EFF_DENSITY, 0f, 0.7f * EFF_DENSITY, 0x38000000)
        }

        val layout = StaticLayout.Builder
            .obtain(trimmed, 0, trimmed.length, paint, CONTENT_WIDTH_PX)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(1)
            .setIncludePad(false)
            .build()

        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
            this.density = TARGET_BITMAP_DENSITY
        }
        val canvas = Canvas(bmp)
        val offsetY = ((bmpH - layout.height) / 2f).coerceAtLeast(0f)
        val layerId = canvas.saveLayer(0f, 0f, bmpW.toFloat(), bmpH.toFloat(), null)
        canvas.save()
        canvas.translate(padX.toFloat(), offsetY)
        layout.draw(canvas)
        canvas.restore()

        // Edge fade verticale simmetrico (prev sfuma sul bordo superiore esterno, next su quello inferiore)
        val fadeMaskPaint = obtainMaskPaint().apply {
            shader = obtainVerticalFadeShader(isPrev, bmpH)
        }
        canvas.drawRect(0f, 0f, bmpW.toFloat(), bmpH.toFloat(), fadeMaskPaint)

        // Edge fade morbido sul bordo destro quando la riga adiacente si avvicina al margine o viene troncata
        val rightEdgeFadeW = 18f * EFF_DENSITY
        if (layout.getLineRight(0) >= CONTENT_WIDTH_PX - 12f * EFF_DENSITY || layout.getEllipsisCount(0) > 0) {
            val fadeEndX = (bmpW - padX).toFloat()
            val fadeStartX = (fadeEndX - rightEdgeFadeW).coerceAtLeast(padX.toFloat())
            fadeMaskPaint.shader = obtainRightEdgeFadeShader(fadeStartX, fadeEndX)
            canvas.drawRect(fadeStartX, 0f, bmpW.toFloat(), bmpH.toFloat(), fadeMaskPaint)
        }
        canvas.restoreToCount(layerId)

        synchronized(blurCacheLock) {
            blurCache[key] = bmp
        }
        return bmp
    }

    fun renderActiveSweepLine(
        line: LyricLine?,
        fallbackText: String,
        positionMs: Long,
        @Suppress("UNUSED_PARAMETER") widthPx: Int,
        @Suppress("UNUSED_PARAMETER") density: Float,
        activeColor: Int = Color.WHITE
    ): ActiveSweepResult {
        val displayText = (line?.fullText?.takeIf { it.isNotBlank() } ?: fallbackText).trim()
        val padX = (3f * EFF_DENSITY).roundToInt()
        val padY = (4f * EFF_DENSITY).roundToInt()
        val bmpW = CONTENT_WIDTH_PX + padX * 2
        val minBmpH = (19f * EFF_DENSITY).roundToInt().coerceAtLeast(1)

        if (displayText.isBlank()) {
            val emptyBmp = Bitmap.createBitmap(bmpW, minBmpH, Bitmap.Config.ARGB_8888).apply {
                this.density = TARGET_BITMAP_DENSITY
            }
            return ActiveSweepResult(emptyBmp, 0, 0f, 0f)
        }

        val textPaint = obtainTextPaint()
        val layout = buildAutoFitLayout(displayText, textPaint, padY)

        val sungCharFloat: Float = if (line != null && line.hasWordTimestamps && line.words.isNotEmpty()) {
            val lastWordEndMs = line.words.maxOf { it.endMs }
            if (positionMs >= lastWordEndMs) {
                displayText.length.toFloat()
            } else {
                var acc = 0f
                var searchCursor = 0
                val totalWords = line.words.size.coerceAtLeast(1)
                for (wIdx in line.words.indices) {
                    val word = line.words[wIdx]
                    val wordClean = word.text.trim()
                    if (wordClean.isEmpty()) continue
                    val rawIdx = displayText.indexOf(wordClean, searchCursor, ignoreCase = true)
                    val foundIdx = if (rawIdx >= 0) {
                        rawIdx
                    } else {
                        ((wIdx.toFloat() / totalWords) * displayText.length)
                            .toInt()
                            .coerceAtLeast(searchCursor)
                            .coerceAtMost(displayText.length)
                    }
                    val wordEndIdx = (foundIdx + wordClean.length).coerceAtMost(displayText.length)
                    if (positionMs <= word.startMs) break
                    if (positionMs >= word.endMs) {
                        acc = wordEndIdx.toFloat()
                        searchCursor = wordEndIdx
                        continue
                    }
                    val charsInWord = word.charsSungAt(positionMs).coerceIn(0f, wordClean.length.toFloat())
                    acc = (foundIdx + charsInWord).coerceAtMost(displayText.length.toFloat())
                    break
                }
                acc
            }
        } else if (line != null && line.endMs > line.startMs) {
            val frac = ((positionMs - line.startMs).toFloat() / (line.endMs - line.startMs).toFloat())
                .coerceIn(0f, 1f)
            frac * displayText.length
        } else {
            displayText.length.toFloat()
        }

        val lastRow = (layout.lineCount - 1).coerceAtLeast(0)
        val visibleEnd = layout.getLineVisibleEnd(lastRow).coerceIn(0, displayText.length)
        val clampedChar = sungCharFloat.coerceIn(0f, visibleEnd.toFloat())
        val progressFraction = if (visibleEnd > 0) (clampedChar / visibleEnd).coerceIn(0f, 1f) else 1f

        val activeRow: Int
        val cursorX: Float
        if (visibleEnd == 0) {
            activeRow = 0
            cursorX = 0f
        } else if (clampedChar >= visibleEnd - 0.01f || progressFraction >= 0.985f) {
            activeRow = lastRow
            cursorX = layout.getLineRight(lastRow)
        } else {
            val charFloor = floor(clampedChar).toInt().coerceIn(0, (visibleEnd - 1).coerceAtLeast(0))
            val charFrac = clampedChar - charFloor
            activeRow = layout.getLineForOffset(charFloor)
            val rowStart = layout.getLineStart(activeRow)
            val rowEnd = layout.getLineVisibleEnd(activeRow).coerceAtLeast(rowStart)
            val x0 = layout.getPrimaryHorizontal(charFloor.coerceIn(rowStart, rowEnd))
            val nextOffset = (charFloor + 1).coerceAtMost(rowEnd)
            val rawX1 = if (nextOffset > charFloor) {
                layout.getPrimaryHorizontal(nextOffset)
            } else {
                layout.getLineRight(activeRow)
            }
            val x1 = if (rawX1 >= x0) rawX1 else layout.getLineRight(activeRow)
            cursorX = (x0 + (x1 - x0) * charFrac).coerceIn(0f, layout.getLineRight(activeRow))
        }

        val bmpH = (layout.height + padY * 2).coerceAtLeast(minBmpH)
        val offsetY = padY.toFloat()
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
            this.density = TARGET_BITMAP_DENSITY
        }
        val canvas = Canvas(bmp)

        val (litColor, albumBloomColor) = deriveAlbumLitColors(activeColor)

        // Word-synced: motore tipografico per singola parola (Apple Music Style, textScaleX = 1f).
        // Line-only (!hasWordTimestamps): percorso originale invariato.
        if (line != null && line.hasWordTimestamps && line.words.isNotEmpty()) {
            val wordBoxes = layoutWordBoxes(
                layout = layout,
                line = line,
                textPaint = textPaint,
                originX = padX.toFloat(),
                originY = offsetY
            )
            if (wordBoxes.isNotEmpty()) {
                drawWordsAppleStyle(
                    canvas = canvas,
                    boxes = wordBoxes,
                    textPaint = textPaint,
                    trackMs = positionMs,
                    litColor = litColor,
                    albumBloomColor = albumBloomColor,
                    roleAlphaScale = 1.0f,
                    clipTop = 0f,
                    clipBottom = bmpH.toFloat(),
                    clipWidth = bmpW.toFloat()
                )
                return ActiveSweepResult(bmp, activeRow, cursorX, progressFraction)
            }
        }

        textPaint.maskFilter = null
        textPaint.color = Color.argb(UNSUNG_ALPHA_BYTE, 255, 255, 255)
        textPaint.setShadowLayer(1.6f * EFF_DENSITY, 0f, 1f * EFF_DENSITY, 0x55000000)
        canvas.save()
        canvas.translate(padX.toFloat(), offsetY)
        layout.draw(canvas)
        canvas.restore()

        val glowBlurRadius = (textPaint.textSize * (3.2f / 34f)).coerceIn(1.2f, 2.8f)
        val softBloomColor = ColorUtils.setAlphaComponent(albumBloomColor, SUBTLE_LIT_BLOOM_ALPHA_BYTE)

        for (r in 0 until activeRow) {
            val rTop = if (r == 0) 0f else (offsetY + layout.getLineTop(r)).coerceIn(0f, bmp.height.toFloat())
            val rBot = if (r == lastRow) bmp.height.toFloat() else (offsetY + layout.getLineBottom(r)).coerceIn(rTop, bmp.height.toFloat())
            canvas.save()
            canvas.clipRect(0f, rTop, bmp.width.toFloat(), rBot)
            canvas.translate(padX.toFloat(), offsetY)
            // Bloom singola passata pulito (M7.2j: zero doppia passata sporca)
            textPaint.maskFilter = null
            textPaint.color = litColor
            textPaint.setShadowLayer(glowBlurRadius, 0f, 0f, softBloomColor)
            layout.draw(canvas)
            canvas.restore()
        }

        if (clampedChar > 0.001f) {
            val rTop = if (activeRow == 0) 0f else (offsetY + layout.getLineTop(activeRow)).coerceIn(0f, bmp.height.toFloat())
            val rBot = if (activeRow == lastRow) bmp.height.toFloat() else (offsetY + layout.getLineBottom(activeRow)).coerceIn(rTop, bmp.height.toFloat())
            if (clampedChar >= visibleEnd - 0.01f || progressFraction >= 0.985f) {
                canvas.save()
                canvas.clipRect(0f, rTop, bmp.width.toFloat(), rBot)
                canvas.translate(padX.toFloat(), offsetY)
                textPaint.maskFilter = null
                textPaint.color = litColor
                textPaint.setShadowLayer(glowBlurRadius, 0f, 0f, softBloomColor)
                layout.draw(canvas)
                canvas.restore()
            } else {
                val featherBack = 5f * EFF_DENSITY
                val featherFront = textPaint.textSize * FEATHER_RATIO
                val tailBoost = if (progressFraction >= 0.90f) {
                    ((progressFraction - 0.90f) / 0.10f).coerceIn(0f, 1f) * (featherBack + 6f * EFF_DENSITY)
                } else {
                    0f
                }
                val edgeX = padX + cursorX + tailBoost
                val layerId = canvas.saveLayer(0f, rTop, bmp.width.toFloat(), rBot, null)
                canvas.clipRect(0f, rTop, bmp.width.toFloat(), rBot)
                canvas.save()
                canvas.translate(padX.toFloat(), offsetY)
                textPaint.maskFilter = null
                textPaint.color = litColor
                textPaint.setShadowLayer(glowBlurRadius, 0f, 0f, softBloomColor)
                layout.draw(canvas)
                canvas.restore()
                val maskPaint = obtainMaskPaint().apply {
                    shader = LinearGradient(
                        edgeX - featherBack,
                        0f,
                        edgeX + featherFront,
                        0f,
                        SWEEP_FEATHER_LTR_COLORS,
                        SWEEP_FEATHER_STOPS,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, rTop, bmp.width.toFloat(), rBot, maskPaint)
                canvas.restoreToCount(layerId)
            }
        }

        return ActiveSweepResult(bmp, activeRow, cursorX, progressFraction)
    }

    fun renderMultiSliceActiveRows(
        line: LyricLine?,
        fallbackText: String,
        lyricPosMs: Long,
        activeColor: Int = Color.WHITE
    ): MultiSliceActiveResult {
        val displayText = (line?.fullText?.takeIf { it.isNotBlank() } ?: fallbackText).trim()
        val padX = (3f * EFF_DENSITY).roundToInt()
        val padY = (4f * EFF_DENSITY).roundToInt()

        if (displayText.isBlank()) {
            val emptyH = (18f * EFF_DENSITY).roundToInt().coerceAtLeast(16)
            val d = Bitmap.createBitmap(16, emptyH, Bitmap.Config.ARGB_8888).apply {
                this.density = TARGET_BITMAP_DENSITY
            }
            val l = Bitmap.createBitmap(16, emptyH, Bitmap.Config.ARGB_8888).apply {
                this.density = TARGET_BITMAP_DENSITY
            }
            return MultiSliceActiveResult(
                row0Slices = listOf(TimedSlice(d, l, lyricPosMs, lyricPosMs + 500L)),
                row1Slices = null,
                lineCount = 1,
                vocalEndMs = lyricPosMs + 500L
            )
        }

        val textPaint = obtainTextPaint()
        val layout = buildAutoFitLayout(displayText, textPaint, padY)
        val lineCount = layout.lineCount.coerceIn(1, 2)

        val (litColor, albumBloomColor) = deriveAlbumLitColors(activeColor)
        val isWordSyncedRow = line != null && line.hasWordTimestamps && line.words.isNotEmpty()
        val rowDimAlpha = if (isWordSyncedRow) UNSUNG_WORD_ALPHA_BYTE else UNSUNG_ALPHA_BYTE
        val rowLitColor = if (isWordSyncedRow) ColorUtils.setAlphaComponent(litColor, LIT_WORD_ALPHA_BYTE) else litColor
        val softBloomColor = ColorUtils.setAlphaComponent(albumBloomColor, SUBTLE_LIT_BLOOM_ALPHA_BYTE)
        val heldBloomColor = ColorUtils.setAlphaComponent(albumBloomColor, HELD_LIT_BLOOM_ALPHA_BYTE)
        val subtleBloomRadius = (textPaint.textSize * (3.2f / 34f)).coerceIn(1.3f, 2.8f)
        val heldBloomRadius = (textPaint.textSize * (4.8f / 34f)).coerceIn(2.0f, 4.0f)
        val singleRowPadY = (5f * EFF_DENSITY).roundToInt()
        val twoLineTopPad0 = (4f * EFF_DENSITY).roundToInt()
        val twoLineBotPad0 = (1f * EFF_DENSITY).roundToInt()
        val twoLineTopPad1 = (1f * EFF_DENSITY).roundToInt()
        val twoLineBotPad1 = (4f * EFF_DENSITY).roundToInt()
        val heldPadX = (4f * EFF_DENSITY).roundToInt()

        fun renderWholeRow(rowIdx: Int, rowPadX: Int = padX, needsHeldBitmap: Boolean = false): RowBitmaps {
            val left = layout.getLineLeft(rowIdx)
            val right = layout.getLineRight(rowIdx)
            val rowTextW = ceil(right - left).toInt().coerceIn(24, CONTENT_WIDTH_PX)
            val topPad = when {
                lineCount == 1 -> singleRowPadY
                rowIdx == 0 -> twoLineTopPad0
                else -> twoLineTopPad1
            }
            val botPad = when {
                lineCount == 1 -> singleRowPadY
                rowIdx == 0 -> twoLineBotPad0
                else -> twoLineBotPad1
            }
            val rowTop: Int
            val rowBot: Int
            if (lineCount > 1) {
                val fm = textPaint.fontMetrics
                val baseline = layout.getLineBaseline(rowIdx)
                rowTop = baseline + floor(fm.ascent).toInt()
                rowBot = baseline + ceil(fm.descent).toInt()
            } else {
                rowTop = layout.getLineTop(rowIdx)
                rowBot = layout.getLineBottom(rowIdx)
            }
            val rowH = (rowBot - rowTop).coerceAtLeast(16)
            val bmpW = (rowTextW + rowPadX * 2) and 1.inv()
            val safeBmpW = bmpW.coerceAtLeast(24)
            val bmpH = rowH + topPad + botPad

            val dimBmp = Bitmap.createBitmap(safeBmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
                this.density = TARGET_BITMAP_DENSITY
            }
            val litBmp = Bitmap.createBitmap(safeBmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
                this.density = TARGET_BITMAP_DENSITY
            }

            val clipTop = if (lineCount > 1) (topPad - 1).toFloat().coerceAtLeast(0f) else 0f
            val clipBot = if (lineCount > 1) (topPad + rowH + 1).toFloat().coerceAtMost(bmpH.toFloat()) else bmpH.toFloat()

            val dimCanvas = Canvas(dimBmp)
            textPaint.textScaleX = 1f
            textPaint.maskFilter = null
            textPaint.color = ColorUtils.setAlphaComponent(litColor, rowDimAlpha)
            textPaint.setShadowLayer(1.6f * EFF_DENSITY, 0f, 1f * EFF_DENSITY, 0x55000000)
            dimCanvas.save()
            dimCanvas.clipRect(0f, clipTop, safeBmpW.toFloat(), clipBot)
            dimCanvas.translate(rowPadX - left, (topPad - rowTop).toFloat())
            layout.draw(dimCanvas)
            dimCanvas.restore()

            val litCanvas = Canvas(litBmp)
            litCanvas.save()
            litCanvas.clipRect(0f, clipTop, safeBmpW.toFloat(), clipBot)
            litCanvas.translate(rowPadX - left, (topPad - rowTop).toFloat())
            // Bloom singola passata pulito (M7.2j): zero doppia passata, zero ombre scure nei 3 layer feather
            textPaint.textScaleX = 1f
            textPaint.maskFilter = null
            textPaint.color = rowLitColor
            textPaint.setShadowLayer(subtleBloomRadius, 0f, 0f, softBloomColor)
            layout.draw(litCanvas)
            litCanvas.restore()

            val litHeldBmp = if (needsHeldBitmap) {
                val heldBmp = Bitmap.createBitmap(safeBmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
                    this.density = TARGET_BITMAP_DENSITY
                }
                val heldCanvas = Canvas(heldBmp)
                heldCanvas.save()
                heldCanvas.clipRect(0f, clipTop, safeBmpW.toFloat(), clipBot)
                heldCanvas.translate(rowPadX - left, (topPad - rowTop).toFloat())
                // Bloom singola passata elevato per parole tenute (zero doppia passata sporca)
                textPaint.textScaleX = 1f
                textPaint.maskFilter = null
                textPaint.color = rowLitColor
                textPaint.setShadowLayer(heldBloomRadius, 0f, 0f, heldBloomColor)
                layout.draw(heldCanvas)
                heldCanvas.restore()
                heldBmp
            } else {
                litBmp
            }

            return RowBitmaps(dimBmp, litBmp, litHeldBmp, left)
        }

        fun buildSlicesForRow(
            rowIdx: Int,
            tokens: List<CharToken>,
            rowBitmaps: RowBitmaps,
            rowPadX: Int = padX
        ): List<TimedSlice> {
            val rowDim = rowBitmaps.dim
            val rowLit = rowBitmaps.lit
            val rowLitHeld = rowBitmaps.litHeld
            val rowLeft = rowBitmaps.left
            val rowBmpW = rowDim.width
            val rowBmpH = rowDim.height
            val rowStartChar = layout.getLineStart(rowIdx)
            val rowEndChar = layout.getLineVisibleEnd(rowIdx).coerceAtLeast(rowStartChar + 1)

            val rowTokens = tokens.filter { it.charEnd > rowStartChar && it.charStart < rowEndChar }
            if (rowTokens.isEmpty()) {
                val s = line?.startMs ?: lyricPosMs
                val e = (line?.endMs ?: (s + 2200L)).coerceAtLeast(s + 300L)
                return listOf(TimedSlice(rowDim, rowLit, s, e))
            }

            val segments = ArrayList<PixelSegment>(rowTokens.size)
            for (tok in rowTokens) {
                val c0 = tok.charStart.coerceIn(rowStartChar, rowEndChar)
                val c1 = tok.charEnd.coerceIn(c0, rowEndChar)
                val x0Raw = (layout.getPrimaryHorizontal(c0) - rowLeft + rowPadX).roundToInt().coerceIn(0, rowBmpW)
                val x1Raw = (layout.getPrimaryHorizontal(c1) - rowLeft + rowPadX).roundToInt().coerceIn(x0Raw, rowBmpW)
                if (x1Raw <= x0Raw) continue
                segments.add(PixelSegment(x0Raw, x1Raw, tok.startMs, tok.endMs.coerceAtLeast(tok.startMs + 40L), tok.isHeld))
            }
            if (segments.isEmpty()) {
                val s = line?.startMs ?: lyricPosMs
                val e = (line?.endMs ?: (s + 2200L)).coerceAtLeast(s + 300L)
                return listOf(TimedSlice(rowDim, rowLit, s, e))
            }

            val lineStartAnchorMs = line?.startMs ?: segments.first().startMs
            val coalesced = coalesceRowSegmentsForXmlGrid(
                input = segments,
                lineStartMs = lineStartAnchorMs,
                rowWidthPx = rowBmpW
            )
            segments.clear()
            segments.addAll(coalesced)

            fun mergeCost(a: PixelSegment, b: PixelSegment): Float {
                val gapMs = (b.startMs - a.endMs).coerceAtLeast(0L).toFloat()
                val mergedDur = (b.endMs - a.startMs).coerceAtLeast(1L).toFloat()
                val fracX = (a.x1 - a.x0).toFloat() / (b.x1 - a.x0).coerceAtLeast(1).toFloat()
                val predBoundary = a.startMs + fracX * mergedDur
                val errMs = abs(predBoundary - a.endMs) + abs(predBoundary - b.startMs) * 0.5f
                val heldPenalty = if (a.isHeld != b.isHeld) 100_000f else 0f
                return errMs + gapMs * 2.5f + heldPenalty
            }

            fun mergeAt(idx: Int) {
                val a = segments[idx]
                val b = segments[idx + 1]
                a.x1 = b.x1
                a.endMs = maxOf(a.endMs, b.endMs)
                a.isHeld = a.isHeld || b.isHeld
                segments.removeAt(idx + 1)
            }

            while (segments.size > 1) {
                val narrowIdx = segments.indices.firstOrNull { i ->
                    val seg = segments[i]
                    val w = seg.x1 - seg.x0
                    if (w >= 26) return@firstOrNull false
                    if (w < 18) return@firstOrNull true
                    val canMergeLeft = i > 0 && segments[i - 1].isHeld == seg.isHeld
                    val canMergeRight = i < segments.lastIndex && segments[i + 1].isHeld == seg.isHeld
                    canMergeLeft || canMergeRight
                } ?: -1
                if (narrowIdx < 0) break
                val mergeIdx = when {
                    narrowIdx == 0 -> 0
                    narrowIdx == segments.lastIndex -> narrowIdx - 1
                    else -> {
                        val cLeft = mergeCost(segments[narrowIdx - 1], segments[narrowIdx])
                        val cRight = mergeCost(segments[narrowIdx], segments[narrowIdx + 1])
                        if (cLeft <= cRight) narrowIdx - 1 else narrowIdx
                    }
                }
                mergeAt(mergeIdx)
            }

            val maxSlicesBeforeHeld = if (lineCount == 1) 5 else 4
            while (segments.size > maxSlicesBeforeHeld) {
                var bestIdx = 0
                var bestCost = Float.MAX_VALUE
                for (i in 0 until segments.lastIndex) {
                    val c = mergeCost(segments[i], segments[i + 1])
                    if (c < bestCost) {
                        bestCost = c
                        bestIdx = i
                    }
                }
                mergeAt(bestIdx)
            }

            // Al massimo 1 parola tenuta per riga (quella con ms/px più alto)
            val heldIndices = segments.indices.filter { segments[it].isHeld }
            if (heldIndices.size > 1) {
                val winnerIdx = heldIndices.maxByOrNull { idx ->
                    val s = segments[idx]
                    (s.endMs - s.startMs).toFloat() / (s.x1 - s.x0).coerceAtLeast(1).toFloat()
                } ?: heldIndices.first()
                for (idx in heldIndices) {
                    if (idx != winnerIdx) segments[idx].isHeld = false
                }
            }

            val rowHasHeld = segments.any { it.isHeld }
            val maxSlicesForRow = if (lineCount == 1) 4 else 3
            while (segments.size > maxSlicesForRow) {
                var bestIdx = 0
                var bestCost = Float.MAX_VALUE
                for (i in 0 until segments.lastIndex) {
                    val c = mergeCost(segments[i], segments[i + 1])
                    if (c < bestCost) {
                        bestCost = c
                        bestIdx = i
                    }
                }
                mergeAt(bestIdx)
            }

            while (segments.size > 1) {
                var bestIdx = 0
                var bestCost = Float.MAX_VALUE
                for (i in 0 until segments.lastIndex) {
                    val c = mergeCost(segments[i], segments[i + 1])
                    if (c < bestCost) {
                        bestCost = c
                        bestIdx = i
                    }
                }
                if (bestCost >= 75f) break
                mergeAt(bestIdx)
            }

            for (i in 1 until segments.size) {
                if (segments[i].startMs < segments[i - 1].endMs) {
                    segments[i].startMs = segments[i - 1].endMs
                    segments[i].endMs = maxOf(segments[i].endMs, segments[i].startMs + 80L)
                }
            }

            // Garantisci copertura contigua esatta [0, rowBmpW] dopo tutti i merge
            if (segments.isNotEmpty()) {
                segments.first().x0 = 0
                for (i in 0 until segments.lastIndex) {
                    val minX1 = (segments[i].x0 + 2).coerceAtMost(rowBmpW)
                    val maxX1 = (rowBmpW - (segments.lastIndex - i) * 2).coerceAtLeast(minX1)
                    val snapped = (segments[i].x1 and 1.inv()).coerceIn(minX1, maxX1)
                    segments[i].x1 = snapped
                    segments[i + 1].x0 = snapped
                }
                segments.last().x1 = rowBmpW
            }

            if (segments.size == 1) {
                val single = segments[0]
                return listOf(
                    TimedSlice(
                        dim = rowDim,
                        lit = if (single.isHeld) rowLitHeld else rowLit,
                        startMs = single.startMs,
                        endMs = single.endMs,
                        isHeld = single.isHeld
                    )
                )
            }

            return segments.mapNotNull { seg ->
                val w = (seg.x1 - seg.x0).coerceAtLeast(0)
                if (w <= 0 || seg.x0 >= rowBmpW) return@mapNotNull null
                val safeW = w.coerceAtMost(rowBmpW - seg.x0)
                if (safeW <= 0) return@mapNotNull null
                val dimSlice = Bitmap.createBitmap(rowDim, seg.x0, 0, safeW, rowBmpH).apply {
                    this.density = TARGET_BITMAP_DENSITY
                }
                val litSource = if (seg.isHeld) rowLitHeld else rowLit
                val litSlice = Bitmap.createBitmap(litSource, seg.x0, 0, safeW, rowBmpH).apply {
                    this.density = TARGET_BITMAP_DENSITY
                }
                TimedSlice(dimSlice, litSlice, seg.startMs, seg.endMs, isHeld = seg.isHeld)
            }.ifEmpty {
                val first = segments.first()
                listOf(
                    TimedSlice(
                        dim = rowDim,
                        lit = if (first.isHeld) rowLitHeld else rowLit,
                        startMs = first.startMs,
                        endMs = segments.last().endMs,
                        isHeld = first.isHeld
                    )
                )
            }
        }

        if (line != null && line.hasWordTimestamps && line.words.isNotEmpty()) {
            data class MatchedWord(
                val foundIdx: Int,
                val wordEndIdx: Int,
                val wordLen: Int,
                val wordStartMs: Long,
                val wordEndMs: Long,
                val word: LyricWord,
                val leadingSpaces: Int
            )
            val matchedWords = ArrayList<MatchedWord>(line.words.size)
            var searchCursor = 0
            val totalWords = line.words.size.coerceAtLeast(1)
            for (wIdx in line.words.indices) {
                val word = line.words[wIdx]
                val wordClean = word.text.trim()
                if (wordClean.isEmpty()) continue
                val rawIdx = displayText.indexOf(wordClean, searchCursor, ignoreCase = true)
                val foundIdx: Int
                val wordEndIdx: Int
                if (rawIdx >= 0) {
                    foundIdx = rawIdx
                    wordEndIdx = (rawIdx + wordClean.length).coerceAtMost(displayText.length)
                } else {
                    val stripped = wordClean.trim { !it.isLetterOrDigit() }
                    val strippedIdx = if (stripped.isNotEmpty()) {
                        displayText.indexOf(stripped, searchCursor, ignoreCase = true)
                    } else {
                        -1
                    }
                    if (strippedIdx >= 0) {
                        var s = strippedIdx
                        var e = (strippedIdx + stripped.length).coerceAtMost(displayText.length)
                        while (s > searchCursor && !displayText[s - 1].isWhitespace() && !displayText[s - 1].isLetterOrDigit()) {
                            s--
                        }
                        while (e < displayText.length && !displayText[e].isWhitespace() && !displayText[e].isLetterOrDigit()) {
                            e++
                        }
                        foundIdx = s
                        wordEndIdx = e
                    } else {
                        foundIdx = ((wIdx.toFloat() / totalWords) * displayText.length)
                            .toInt()
                            .coerceAtLeast(searchCursor)
                            .coerceAtMost(displayText.length)
                        wordEndIdx = (foundIdx + wordClean.length).coerceAtMost(displayText.length)
                    }
                }
                searchCursor = wordEndIdx
                val leadingSpaces = word.text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                val wordStartMs = if (word.syllables.isNotEmpty()) word.syllables.minOf { it.startMs } else word.startMs
                val wordEndMs = (if (word.syllables.isNotEmpty()) word.syllables.maxOf { it.endMs } else word.endMs)
                    .coerceAtLeast(wordStartMs + 40L)
                matchedWords.add(
                    MatchedWord(
                        foundIdx = foundIdx,
                        wordEndIdx = wordEndIdx,
                        wordLen = wordClean.length.coerceAtLeast(1),
                        wordStartMs = wordStartMs,
                        wordEndMs = wordEndMs,
                        word = word,
                        leadingSpaces = leadingSpaces
                    )
                )
            }

            if (matchedWords.isNotEmpty()) {
                val prevWords = if (matchedWords.size > 1) matchedWords.dropLast(1) else emptyList()
                val avgMsPerChar = if (prevWords.isNotEmpty()) {
                    val totalMs = prevWords.sumOf { (it.wordEndMs - it.wordStartMs).coerceAtLeast(20L) }.toFloat()
                    val totalChars = prevWords.sumOf { it.wordLen }.toFloat()
                    (totalMs / totalChars).coerceIn(55f, 180f)
                } else {
                    95f
                }
                val lastMw = matchedWords.last()
                val lastHasSyllables = lastMw.word.syllables.size >= 2
                val lastWordDur = lastMw.wordEndMs - lastMw.wordStartMs
                // Clamp runaway tails (> 4.5s); only allow extended held clamp for real held candidates.
                val lastWasClampedTail = !lastHasSyllables && lastMw.wordEndMs >= line.endMs - 20L && lastWordDur > 4500L
                if (lastWasClampedTail) {
                    val lastMsPerChar = lastWordDur.toFloat() / lastMw.wordLen.coerceAtLeast(1)
                    val isRealHeldTail = lastMw.wordLen <= 14 &&
                        (lastMsPerChar >= 155f || (matchedWords.size >= 3 && lastMsPerChar >= avgMsPerChar * 1.60f))
                    val maxTailDur = if (isRealHeldTail) {
                        ((lastMw.wordLen * avgMsPerChar * 2.2f).roundToLong()).coerceIn(800L, 2100L)
                    } else {
                        ((lastMw.wordLen * avgMsPerChar * 1.35f).roundToLong()).coerceIn(240L, 750L)
                    }
                    val clampedEnd = minOf(lastMw.wordEndMs, lastMw.wordStartMs + maxTailDur)
                        .coerceAtLeast(lastMw.wordStartMs + 120L)
                    matchedWords[matchedWords.lastIndex] = lastMw.copy(wordEndMs = clampedEnd)
                }

                val tokens = ArrayList<CharToken>(matchedWords.size * 2)
                for (mwIdx in matchedWords.indices) {
                    val mw = matchedWords[mwIdx]
                    val wordDur = mw.wordEndMs - mw.wordStartMs
                    val hasHeldSyllable = mw.word.syllables.any { (it.endMs - it.startMs) >= 750L }
                    val msPerChar = wordDur.toFloat() / mw.wordLen.coerceAtLeast(1)
                    val isClampedTail = (mwIdx == matchedWords.lastIndex) && lastWasClampedTail
                    val qualifiesHeld = !isClampedTail &&
                        (hasHeldSyllable || (wordDur >= 800L && mw.wordLen <= 14 &&
                            (msPerChar >= 155f || (matchedWords.size >= 3 && msPerChar >= avgMsPerChar * 1.60f))))
                    if (qualifiesHeld) {
                        tokens.add(
                            CharToken(
                                charStart = mw.foundIdx,
                                charEnd = mw.wordEndIdx,
                                startMs = mw.wordStartMs,
                                endMs = mw.wordEndMs,
                                isSyllable = mw.word.syllables.isNotEmpty(),
                                isHeld = true
                            )
                        )
                    } else if (mw.word.syllables.size >= 2) {
                        for (syl in mw.word.syllables) {
                            val s0 = (mw.foundIdx + syl.startChar - mw.leadingSpaces).coerceIn(mw.foundIdx, mw.wordEndIdx)
                            val s1 = (mw.foundIdx + syl.endChar - mw.leadingSpaces).coerceIn(s0, mw.wordEndIdx)
                            if (s1 > s0) {
                                tokens.add(CharToken(s0, s1, syl.startMs, syl.endMs.coerceAtLeast(syl.startMs + 40L), true, false))
                            }
                        }
                    } else {
                        tokens.add(CharToken(mw.foundIdx, mw.wordEndIdx, mw.wordStartMs, mw.wordEndMs, false, false))
                    }
                }

                if (tokens.isNotEmpty()) {
                    tokens.sortBy { it.charStart }
                    for (i in 1 until tokens.size) {
                        if (tokens[i].startMs < tokens[i - 1].endMs) {
                            val fixedStart = tokens[i - 1].endMs
                            val fixedEnd = maxOf(tokens[i].endMs, fixedStart + 60L)
                            tokens[i] = tokens[i].copy(startMs = fixedStart, endMs = fixedEnd)
                        }
                    }

                    val vocalEndMs = tokens.maxOf { it.endMs }
                    val r0Start = layout.getLineStart(0)
                    val r0End = layout.getLineVisibleEnd(0).coerceAtLeast(r0Start + 1)
                    val r0HasHeld = tokens.any { it.isHeld && it.charEnd > r0Start && it.charStart < r0End }
                    val r0PadX = if (r0HasHeld) heldPadX else padX
                    val r0Bitmaps = renderWholeRow(0, r0PadX, needsHeldBitmap = r0HasHeld)
                    val row0Slices = buildSlicesForRow(0, tokens, r0Bitmaps, r0PadX)
                    val row1SlicesRaw = if (lineCount > 1) {
                        val r1Start = layout.getLineStart(1)
                        val r1End = layout.getLineVisibleEnd(1).coerceAtLeast(r1Start + 1)
                        val r1HasHeld = tokens.any { it.isHeld && it.charEnd > r1Start && it.charStart < r1End }
                        val r1PadX = if (r1HasHeld) heldPadX else padX
                        val r1Bitmaps = renderWholeRow(1, r1PadX, needsHeldBitmap = r1HasHeld)
                        buildSlicesForRow(1, tokens, r1Bitmaps, r1PadX)
                    } else {
                        null
                    }
                    // Keep slice windows strictly monotonic across row 0 -> row 1 so pre-scheduling never overlaps.
                    val row1Slices = if (row1SlicesRaw != null && row0Slices.isNotEmpty()) {
                        var prevEnd = row0Slices.last().endMs
                        row1SlicesRaw.map { slice ->
                            if (slice.startMs < prevEnd) {
                                val fixedStart = prevEnd
                                val fixedEnd = maxOf(slice.endMs, fixedStart + 80L)
                                prevEnd = fixedEnd
                                slice.copy(startMs = fixedStart, endMs = fixedEnd)
                            } else {
                                prevEnd = slice.endMs
                                slice
                            }
                        }
                    } else {
                        row1SlicesRaw
                    }
                    val finalVocalEndMs = maxOf(
                        vocalEndMs,
                        row0Slices.maxOfOrNull { it.endMs } ?: vocalEndMs,
                        row1Slices?.maxOfOrNull { it.endMs } ?: vocalEndMs
                    )
                    return MultiSliceActiveResult(row0Slices, row1Slices, lineCount, finalVocalEndMs)
                }
            }
        }

        val r0Bitmaps = renderWholeRow(0, padX)
        val r1Bitmaps = if (lineCount > 1) renderWholeRow(1, padX) else null

        val startMs = line?.startMs ?: lyricPosMs
        val rawEnd = if (line != null && line.endMs > line.startMs) line.endMs else lyricPosMs + 2200L
        val maxVocalSpan = maxOf(6500L, displayText.length * 145L)
        val effEnd = if (line != null && (rawEnd - line.startMs) > maxVocalSpan) {
            line.startMs + (displayText.length * 125L).coerceIn(2000L, 6200L)
        } else {
            rawEnd - 120L
        }
        val vocalEndMs = effEnd.coerceAtLeast(lyricPosMs + 500L)

        return if (r1Bitmaps == null) {
            MultiSliceActiveResult(
                row0Slices = listOf(TimedSlice(r0Bitmaps.dim, r0Bitmaps.lit, startMs, vocalEndMs)),
                row1Slices = null,
                lineCount = 1,
                vocalEndMs = vocalEndMs
            )
        } else {
            val c0 = (layout.getLineVisibleEnd(0) - layout.getLineStart(0)).coerceAtLeast(1)
            val c1 = (layout.getLineVisibleEnd(1) - layout.getLineStart(1)).coerceAtLeast(1)
            val ratio = (c0.toFloat() / (c0 + c1).toFloat()).coerceIn(0.35f, 0.72f)
            val splitMs = startMs + ((vocalEndMs - startMs) * ratio).roundToLong()
            MultiSliceActiveResult(
                row0Slices = listOf(TimedSlice(r0Bitmaps.dim, r0Bitmaps.lit, startMs, splitMs)),
                row1Slices = listOf(TimedSlice(r1Bitmaps.dim, r1Bitmaps.lit, splitMs, vocalEndMs)),
                lineCount = 2,
                vocalEndMs = vocalEndMs
            )
        }
    }
}
