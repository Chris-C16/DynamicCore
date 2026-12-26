package com.bitchord.island

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Matematica pura, deterministica e priva di dipendenze Android Framework per
 * lo sweep word/syllable-synced in stile Apple Music / BitChord (testabile via JVM unit test).
 */
internal object AppleMusicSweepMath {
    const val FEATHER_WIDTH_PX_DEFAULT = 28f
    const val UNLIT_ALPHA = 0.40f
    const val MAX_WORD_LIFT_DP = 2.5f
    const val MAX_WORD_SCALE = 1.025f

    private const val LIFT_ATTACK_END = 0.35f
    private const val LIFT_RELEASE_START = 0.60f
    private const val MAX_HEAD_GLOW_ALPHA = 0.58f

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge0 == edge1) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun computeFeatheredSweepAlpha(
        xPx: Float,
        sweepFrontPx: Float,
        featherWidthPx: Float = FEATHER_WIDTH_PX_DEFAULT,
        rtl: Boolean = false,
        unlitAlpha: Float = UNLIT_ALPHA
    ): Float {
        val baseAlpha = unlitAlpha.coerceIn(0f, 1f)
        val halfFeather = featherWidthPx.coerceAtLeast(1f) * 0.5f
        val s = smoothstep(sweepFrontPx - halfFeather, sweepFrontPx + halfFeather, xPx)
        val litFactor = if (rtl) s else (1f - s)
        return baseAlpha + (1f - baseAlpha) * litFactor
    }

    fun computeWordLiftDp(wordProgress: Float, isActiveLine: Boolean): Float {
        val env = computeActiveWordEnvelope(wordProgress, isActiveLine)
        return -MAX_WORD_LIFT_DP * env
    }

    fun computeWordScale(wordProgress: Float, isActiveLine: Boolean): Float {
        val env = computeActiveWordEnvelope(wordProgress, isActiveLine)
        return 1f + (MAX_WORD_SCALE - 1f) * env
    }

    fun computeSweepHeadGlowAlpha(wordProgress: Float, isActiveLine: Boolean): Float {
        val env = computeActiveWordEnvelope(wordProgress, isActiveLine)
        return MAX_HEAD_GLOW_ALPHA * env
    }

    private fun computeActiveWordEnvelope(wordProgress: Float, isActiveLine: Boolean): Float {
        if (!isActiveLine) return 0f
        if (wordProgress <= 0f || wordProgress >= 1f) return 0f
        return when {
            wordProgress < LIFT_ATTACK_END -> smoothstep(0f, LIFT_ATTACK_END, wordProgress)
            wordProgress <= LIFT_RELEASE_START -> 1f
            else -> 1f - smoothstep(LIFT_RELEASE_START, 1f, wordProgress)
        }
    }
}

private const val SWEEP_AGSL_SRC = """
    uniform float uFrontX;
    uniform float uHalfFeather;
    uniform float uRtl;
    uniform float uUnlitAlpha;
    half4 main(float2 fragCoord) {
        float s = smoothstep(uFrontX - uHalfFeather, uFrontX + uHalfFeather, fragCoord.x);
        float lit = mix(1.0 - s, s, uRtl);
        float a = mix(uUnlitAlpha, 1.0, lit);
        return half4(1.0, 1.0, 1.0, a);
    }
"""

private val SweepSettleCurve = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)
private const val SWEEP_SETTLE_DURATION_MS = 400
private val SweepRowInset = 10.dp
private const val LIT_BLOOM_PEAK_ALPHA = 0.36f

private class SweepWordSpan(
    val start: Int,
    val end: Int,
    val word: LyricWord
)

/**
 * Buffer pre-allocato in `drawWithCache` per il calcolo frame-by-frame dello stato
 * della testa dello sweep senza alcuna allocazione in `onDraw`.
 */
private class SweepHeadSample {
    var hasHead: Boolean = false
    var xPx: Float = 0f
    var centerYPx: Float = 0f
    var lineHeightPx: Float = 0f
    var activeWordWidthPx: Float = 0f
    var activeWordProgress: Float = 0f
}

private fun createFeatheredFallbackGradient(
    halfFeatherPx: Float,
    unlitAlpha: Float,
    rtl: Boolean
): LinearGradient {
    val stops = floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1f)
    val colors = IntArray(stops.size)
    for (i in stops.indices) {
        val x = -halfFeatherPx + stops[i] * (halfFeatherPx * 2f)
        val alpha = AppleMusicSweepMath.computeFeatheredSweepAlpha(
            xPx = x,
            sweepFrontPx = 0f,
            featherWidthPx = halfFeatherPx * 2f,
            rtl = rtl,
            unlitAlpha = unlitAlpha
        )
        colors[i] = android.graphics.Color.argb((alpha * 255f + 0.5f).toInt().coerceIn(0, 255), 255, 255, 255)
    }
    return LinearGradient(
        -halfFeatherPx,
        0f,
        halfFeatherPx,
        0f,
        colors,
        stops,
        Shader.TileMode.CLAMP
    )
}

private fun tryCreateSweepRuntimeShader(): RuntimeShader? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return try {
        RuntimeShader(SWEEP_AGSL_SRC)
    } catch (_: Throwable) {
        null
    }
}

private fun computeWordLiftProgress(word: LyricWord, posMs: Long): Float {
    if (posMs <= word.startMs) return 0f
    val dur = (word.endMs - word.startMs).coerceAtLeast(150L).toFloat()
    val settleTail = (dur * 0.35f).coerceIn(140f, 340f)
    val totalWindow = dur + settleTail
    val elapsed = (posMs - word.startMs).toFloat()
    if (elapsed >= totalWindow) return 1f
    return (elapsed / totalWindow).coerceIn(0f, 1f)
}

private fun computeCharProgressForLine(
    line: LyricLine,
    wordSpans: List<SweepWordSpan>,
    posMs: Long
): Float {
    val lineEndMs = line.effectiveEndMs
    if (posMs <= line.startMs) return 0f
    if (posMs >= lineEndMs) return line.fullText.length.toFloat()
    if (wordSpans.isEmpty()) {
        val dur = (lineEndMs - line.startMs).coerceAtLeast(150L).toFloat()
        return ((posMs - line.startMs) / dur).coerceIn(0f, 1f) * line.fullText.length
    }
    var charPos = 0f
    for (i in 0 until wordSpans.size) {
        val span = wordSpans[i]
        val w = span.word
        if (posMs < w.startMs) return charPos
        if (posMs < w.endMs) {
            return span.start + w.charsSungAt(posMs).coerceIn(0f, (span.end - span.start).toFloat())
        }
        charPos = span.end.toFloat()
        if (i + 1 < wordSpans.size) {
            val next = wordSpans[i + 1]
            if (posMs < next.word.startMs) {
                val pause = (next.word.startMs - w.endMs).coerceAtLeast(1L).toFloat()
                val frac = ((posMs - w.endMs) / pause).coerceIn(0f, 1f)
                return span.end + frac * (next.start - span.end)
            }
        }
    }
    return line.fullText.length.toFloat()
}

private fun resolveBoundaryX(
    layout: TextLayoutResult,
    vLine: Int,
    lStart: Int,
    lEndVis: Int,
    lineLeft: Float,
    lineRight: Float,
    revealed: Float,
    sweepRtl: Boolean
): Float {
    if (sweepRtl) {
        val lineChars = (lEndVis - lStart).coerceAtLeast(1).toFloat()
        val lineFrac = ((revealed - lStart) / lineChars).coerceIn(0f, 1f)
        return (lineRight - (lineRight - lineLeft) * lineFrac).coerceIn(lineLeft, lineRight)
    }
    val idx = revealed.toInt().coerceIn(lStart, (lEndVis - 1).coerceAtLeast(lStart))
    val frac = (revealed - idx).coerceIn(0f, 1f)
    val x0 = if (idx <= lStart) {
        lineLeft
    } else {
        layout.getHorizontalPosition(idx, true).coerceIn(lineLeft, lineRight)
    }
    val x1 = if (idx + 1 >= lEndVis) {
        lineRight
    } else {
        layout.getHorizontalPosition(idx + 1, true).coerceIn(lineLeft, lineRight)
    }
    return (x0 + (x1 - x0) * frac).coerceIn(lineLeft, lineRight)
}

/**
 * Composable Apple Music / BitChord word-synced & syllable-synced a 120 FPS:
 * - Feathered sub-pixel sweep (~28 px) tramite AGSL `RuntimeShader` (con fallback `LinearGradient` + `Matrix` pre-allocati)
 * - Luminous bloom attorno ai glifi illuminati e sulla testa dello sweep (`accentGlowColor`)
 * - Micro-lift verticale elastico (`-2.5 dp`) e micro-scale (`1.00f -> 1.025f`) per parola in fase `draw`
 * - ZERO allocazioni per frame in `onDraw` e lettura di `positionProvider()` esclusivamente in fase `draw`.
 */
@Composable
internal fun AppleMusicSweptLine(
    line: LyricLine,
    positionProvider: () -> Long,
    isActive: Boolean,
    isPast: Boolean,
    fontSizeSp: Float = 28f,
    textAlign: TextAlign = TextAlign.Start,
    sweepRtl: Boolean = false,
    voiceColor: Color = Color.White,
    accentGlowColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    var layoutResult by remember(line.startMs, line.fullText) { mutableStateOf<TextLayoutResult?>(null) }
    val sweepTracker = remember(line.startMs) { MonotonicWordSweepTracker() }

    val textStyle = remember(fontSizeSp, textAlign) {
        TextStyle(
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.24f).sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.45).sp,
            textAlign = textAlign
        )
    }

    val dimTailAlpha by animateFloatAsState(
        targetValue = if (isPast) 1f else AppleMusicSweepMath.UNLIT_ALPHA,
        animationSpec = tween(SWEEP_SETTLE_DURATION_MS, easing = SweepSettleCurve),
        label = "appleSweepDimTail"
    )

    val litBloomAlpha by animateFloatAsState(
        targetValue = if (isActive) LIT_BLOOM_PEAK_ALPHA else 0f,
        animationSpec = tween(durationMillis = 360, easing = SweepSettleCurve),
        label = "appleSweepLitBloom"
    )

    val wordSpans = remember(line.fullText, line.words) {
        if (line.words.isEmpty()) {
            emptyList()
        } else {
            val out = ArrayList<SweepWordSpan>(line.words.size)
            var offset = 0
            val full = line.fullText
            for (i in 0 until line.words.size) {
                val w = line.words[i]
                val token = w.text.trim()
                if (token.isEmpty()) continue
                val found = full.indexOf(token, startIndex = offset)
                val start = if (found >= 0) found else offset.coerceAtMost(full.length)
                val end = (start + token.length).coerceAtMost(full.length)
                out.add(SweepWordSpan(start, end, w))
                offset = end
            }
            out
        }
    }

    val wordLiftModifier = Modifier.drawWithCache {
        val liftPeakPx = AppleMusicSweepMath.MAX_WORD_LIFT_DP.dp.toPx()
        val insetPx = SweepRowInset.toPx()
        val firstStart = if (wordSpans.isNotEmpty()) wordSpans[0].word.startMs else Long.MAX_VALUE
        val lastSpan = if (wordSpans.isNotEmpty()) wordSpans[wordSpans.size - 1] else null
        val lastEndWindow = if (lastSpan != null) {
            val dur = (lastSpan.word.endMs - lastSpan.word.startMs).coerceAtLeast(150L)
            val tail = (dur * 0.35f).toLong().coerceIn(140L, 340L)
            lastSpan.word.endMs + tail
        } else {
            Long.MIN_VALUE
        }

        onDrawWithContent {
            val layout = layoutResult
            if (!isActive || layout == null || wordSpans.isEmpty()) {
                drawContent()
                return@onDrawWithContent
            }
            val posMs = positionProvider()
            if (posMs <= firstStart || posMs >= lastEndWindow) {
                drawContent()
                return@onDrawWithContent
            }

            for (vLine in 0 until layout.lineCount) {
                val lStart = layout.getLineStart(vLine)
                val lEnd = layout.getLineEnd(vLine, visibleEnd = true)
                val top = layout.getLineTop(vLine) + insetPx
                val bottom = layout.getLineBottom(vLine) + insetPx
                val lineLeft = layout.getLineLeft(vLine) + insetPx
                val lineRight = layout.getLineRight(vLine) + insetPx
                var cursor = lStart
                var leftEdge = 0f

                for (idx in 0 until wordSpans.size) {
                    val span = wordSpans[idx]
                    val s = maxOf(span.start, lStart)
                    val e = minOf(span.end, lEnd)
                    if (s >= e) continue

                    val progress = computeWordLiftProgress(span.word, posMs)
                    val liftDp = AppleMusicSweepMath.computeWordLiftDp(progress, isActiveLine = true)
                    val wordScale = AppleMusicSweepMath.computeWordScale(progress, isActiveLine = true)
                    if (liftDp >= -0.01f && wordScale <= 1.0005f) continue

                    val xFrom = if (s <= lStart) {
                        lineLeft
                    } else {
                        (layout.getHorizontalPosition(s, true) + insetPx).coerceIn(lineLeft, lineRight)
                    }
                    val xTo = if (e >= lEnd) {
                        lineRight
                    } else {
                        (layout.getHorizontalPosition(e, true) + insetPx).coerceIn(lineLeft, lineRight)
                    }
                    if (xTo <= xFrom) continue

                    if (s > cursor && xFrom > leftEdge) {
                        clipRect(leftEdge, top, xFrom, bottom + 2f) {
                            this@onDrawWithContent.drawContent()
                        }
                    }

                    val dyPx = (liftDp / AppleMusicSweepMath.MAX_WORD_LIFT_DP) * liftPeakPx
                    val overhang = (xTo - xFrom) * (wordScale - 1f) * 0.5f
                    val clipLeft = (xFrom - overhang).coerceAtLeast(0f)
                    val clipRight = (xTo + overhang).coerceAtMost(size.width)
                    val clipTop = (top - liftPeakPx * 1.6f).coerceAtLeast(0f)

                    clipRect(clipLeft, clipTop, clipRight, bottom + 2f) {
                        translate(top = dyPx) {
                            scale(
                                scaleX = wordScale,
                                scaleY = wordScale,
                                pivot = Offset((xFrom + xTo) * 0.5f, (top + bottom) * 0.5f)
                            ) {
                                this@onDrawWithContent.drawContent()
                            }
                        }
                    }

                    cursor = e
                    leftEdge = xTo
                }

                if (cursor < lEnd && size.width > leftEdge) {
                    clipRect(leftEdge, top, size.width, bottom + 2f) {
                        this@onDrawWithContent.drawContent()
                    }
                }
            }
        }
    }

    val headGlowModifier = Modifier.drawWithCache {
        val insetPx = SweepRowInset.toPx()
        val featherPx = AppleMusicSweepMath.FEATHER_WIDTH_PX_DEFAULT
        val glowArgb = accentGlowColor.toArgb()
        val glowR = android.graphics.Color.red(glowArgb)
        val glowG = android.graphics.Color.green(glowArgb)
        val glowB = android.graphics.Color.blue(glowArgb)

        val radialShader = RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(
                android.graphics.Color.argb(220, glowR, glowG, glowB),
                android.graphics.Color.argb(96, glowR, glowG, glowB),
                android.graphics.Color.argb(0, glowR, glowG, glowB)
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        val shaderMatrix = Matrix()
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = radialShader
        }
        val ovalRect = RectF()
        val sample = SweepHeadSample()

        onDrawBehind {
            if (!isActive) return@onDrawBehind
            val layout = layoutResult ?: return@onDrawBehind
            val posMs = positionProvider()
            val lineEndMs = line.effectiveEndMs
            if (posMs <= line.startMs || posMs >= lineEndMs) return@onDrawBehind

            val rawRevealed = computeCharProgressForLine(line, wordSpans, posMs)
            val revealed = rawRevealed.coerceIn(0f, line.fullText.length.toFloat())
            if (revealed <= 0f || revealed >= line.fullText.length) return@onDrawBehind

            sample.hasHead = false
            for (vLine in 0 until layout.lineCount) {
                val lStart = layout.getLineStart(vLine)
                val lEndVis = layout.getLineEnd(vLine, visibleEnd = true)
                val lEndAll = layout.getLineEnd(vLine, visibleEnd = false)
                if (revealed < lEndAll) {
                    val lineLeft = layout.getLineLeft(vLine)
                    val lineRight = layout.getLineRight(vLine)
                    val boundaryX = resolveBoundaryX(
                        layout = layout,
                        vLine = vLine,
                        lStart = lStart,
                        lEndVis = lEndVis,
                        lineLeft = lineLeft,
                        lineRight = lineRight,
                        revealed = revealed,
                        sweepRtl = sweepRtl
                    )
                    val lTop = layout.getLineTop(vLine)
                    val lBot = layout.getLineBottom(vLine)
                    sample.hasHead = true
                    sample.xPx = boundaryX + insetPx
                    sample.centerYPx = (lTop + lBot) * 0.5f + insetPx
                    sample.lineHeightPx = (lBot - lTop).coerceAtLeast(16f)
                    break
                }
            }
            if (!sample.hasHead) return@onDrawBehind

            var activeProgress = 0.5f
            var activeWordWidth = featherPx * 2f
            for (idx in 0 until wordSpans.size) {
                val span = wordSpans[idx]
                if (posMs >= span.word.startMs && posMs <= span.word.endMs) {
                    val dur = (span.word.endMs - span.word.startMs).coerceAtLeast(1L).toFloat()
                    activeProgress = ((posMs - span.word.startMs) / dur).coerceIn(0f, 1f)
                    val vLine = layout.getLineForOffset(span.start.coerceAtMost(line.fullText.length - 1).coerceAtLeast(0))
                    val lStart = layout.getLineStart(vLine)
                    val lEndVis = layout.getLineEnd(vLine, visibleEnd = true)
                    val lineLeft = layout.getLineLeft(vLine)
                    val lineRight = layout.getLineRight(vLine)
                    val x0 = if (span.start <= lStart) lineLeft else layout.getHorizontalPosition(span.start, true).coerceIn(lineLeft, lineRight)
                    val x1 = if (span.end >= lEndVis) lineRight else layout.getHorizontalPosition(span.end, true).coerceIn(lineLeft, lineRight)
                    activeWordWidth = (x1 - x0).coerceAtLeast(featherPx * 1.4f)
                    break
                }
            }

            val glowAlpha = AppleMusicSweepMath.computeSweepHeadGlowAlpha(activeProgress, isActiveLine = true)
            if (glowAlpha <= 0.01f) return@onDrawBehind

            val rx = maxOf(featherPx * 1.9f, activeWordWidth * 0.65f)
            val ry = sample.lineHeightPx * 0.78f
            val cx = sample.xPx
            val cy = sample.centerYPx

            shaderMatrix.reset()
            shaderMatrix.postScale(rx, ry)
            shaderMatrix.postTranslate(cx, cy)
            radialShader.setLocalMatrix(shaderMatrix)
            glowPaint.alpha = (glowAlpha * 255f + 0.5f).toInt().coerceIn(0, 255)
            ovalRect.set(cx - rx, cy - ry, cx + rx, cy + ry)

            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawOval(ovalRect, glowPaint)
            }
        }
    }

    val mainSweepModifier = Modifier.drawWithCache {
        val insetPx = SweepRowInset.toPx()
        val featherPx = AppleMusicSweepMath.FEATHER_WIDTH_PX_DEFAULT
        val halfFeatherPx = featherPx * 0.5f
        val liftMarginPx = AppleMusicSweepMath.MAX_WORD_LIFT_DP.dp.toPx() * 1.5f
        val dstInMode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)

        val agslShader = tryCreateSweepRuntimeShader()
        val fallbackGradient = if (agslShader == null) {
            createFeatheredFallbackGradient(
                halfFeatherPx = halfFeatherPx,
                unlitAlpha = AppleMusicSweepMath.UNLIT_ALPHA,
                rtl = sweepRtl
            )
        } else {
            null
        }
        val fallbackMatrix = Matrix()

        val sweepMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = dstInMode
            shader = agslShader ?: fallbackGradient
        }
        val unlitSolidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = dstInMode
        }
        val maskRect = RectF()

        onDrawWithContent {
            drawContent()
            val layout = layoutResult ?: return@onDrawWithContent
            val unlitAlpha = dimTailAlpha.coerceIn(0f, 1f)
            if (!isActive && isPast && unlitAlpha >= 0.995f) return@onDrawWithContent

            val posMs = positionProvider()
            val lineEndMs = line.effectiveEndMs
            if (posMs >= lineEndMs) return@onDrawWithContent

            val unlitAlphaInt = (unlitAlpha * 255f + 0.5f).toInt().coerceIn(0, 255)
            unlitSolidPaint.color = android.graphics.Color.argb(unlitAlphaInt, 255, 255, 255)

            if (posMs <= line.startMs) {
                maskRect.set(0f, 0f, size.width, size.height)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(maskRect, unlitSolidPaint)
                }
                return@onDrawWithContent
            }

            val rawRevealed = computeCharProgressForLine(line, wordSpans, posMs)
            val revealed = sweepTracker.step(line, posMs, rawRevealed)
            val totalLen = line.fullText.length
            if (revealed >= totalLen) return@onDrawWithContent

            if (revealed <= 0f) {
                maskRect.set(0f, 0f, size.width, size.height)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(maskRect, unlitSolidPaint)
                }
                return@onDrawWithContent
            }

            val rtlUniform = if (sweepRtl) 1f else 0f
            val lineCount = layout.lineCount

            drawIntoCanvas { canvas ->
                val nativeCanvas = canvas.nativeCanvas
                for (vLine in 0 until lineCount) {
                    val lStart = layout.getLineStart(vLine)
                    val lEndVis = layout.getLineEnd(vLine, visibleEnd = true)
                    val lEndAll = layout.getLineEnd(vLine, visibleEnd = false)

                    val rawTop = layout.getLineTop(vLine) + insetPx
                    val rawBottom = layout.getLineBottom(vLine) + insetPx
                    val top = if (vLine == 0) {
                        0f
                    } else {
                        maxOf(rawTop - liftMarginPx, ((layout.getLineBottom(vLine - 1) + insetPx) + rawTop) * 0.5f)
                    }
                    val bottom = if (vLine == lineCount - 1) {
                        size.height
                    } else {
                        minOf(rawBottom + 2f, (rawBottom + (layout.getLineTop(vLine + 1) + insetPx)) * 0.5f)
                    }

                    if (revealed >= lEndAll) {
                        // Riga visiva già completamente illuminata: nessuna maschera necessaria
                        continue
                    }

                    if (revealed <= lStart) {
                        maskRect.set(0f, top, size.width, bottom)
                        nativeCanvas.drawRect(maskRect, unlitSolidPaint)
                        continue
                    }

                    // Riga visiva di frontiera: applica lo sweep feathered sub-pixel
                    val lineLeft = layout.getLineLeft(vLine)
                    val lineRight = layout.getLineRight(vLine)
                    val lineWidth = (lineRight - lineLeft).coerceAtLeast(1f)
                    val rawBoundaryX = resolveBoundaryX(
                        layout = layout,
                        vLine = vLine,
                        lStart = lStart,
                        lEndVis = lEndVis,
                        lineLeft = lineLeft,
                        lineRight = lineRight,
                        revealed = revealed,
                        sweepRtl = sweepRtl
                    )

                    val localLeft = lineLeft + insetPx
                    val localRight = lineRight + insetPx
                    val sweepFrontPx = if (sweepRtl) {
                        val frac = ((lineRight - rawBoundaryX) / lineWidth).coerceIn(0f, 1f)
                        (localRight + halfFeatherPx) - frac * (lineWidth + featherPx)
                    } else {
                        val frac = ((rawBoundaryX - lineLeft) / lineWidth).coerceIn(0f, 1f)
                        (localLeft - halfFeatherPx) + frac * (lineWidth + featherPx)
                    }

                    if (agslShader != null) {
                        agslShader.setFloatUniform("uFrontX", sweepFrontPx)
                        agslShader.setFloatUniform("uHalfFeather", halfFeatherPx)
                        agslShader.setFloatUniform("uRtl", rtlUniform)
                        agslShader.setFloatUniform("uUnlitAlpha", unlitAlpha)
                    } else if (fallbackGradient != null) {
                        fallbackMatrix.setTranslate(sweepFrontPx, 0f)
                        fallbackGradient.setLocalMatrix(fallbackMatrix)
                    }

                    maskRect.set(0f, top, size.width, bottom)
                    nativeCanvas.drawRect(maskRect, sweepMaskPaint)
                }
            }
        }
    }

    val bloomSweepModifier = Modifier.drawWithCache {
        val insetPx = SweepRowInset.toPx()
        val featherPx = AppleMusicSweepMath.FEATHER_WIDTH_PX_DEFAULT
        val halfFeatherPx = featherPx * 0.5f
        val dstInMode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)

        val agslShader = tryCreateSweepRuntimeShader()
        val fallbackGradient = if (agslShader == null) {
            createFeatheredFallbackGradient(
                halfFeatherPx = halfFeatherPx,
                unlitAlpha = 0f,
                rtl = sweepRtl
            )
        } else {
            null
        }
        val fallbackMatrix = Matrix()

        val sweepMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = dstInMode
            shader = agslShader ?: fallbackGradient
        }
        val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = dstInMode
            color = android.graphics.Color.TRANSPARENT
        }
        val maskRect = RectF()

        onDrawWithContent {
            val layout = layoutResult ?: return@onDrawWithContent
            val posMs = positionProvider()
            if (posMs <= line.startMs) return@onDrawWithContent

            drawContent()

            val lineEndMs = line.effectiveEndMs
            if (posMs >= lineEndMs) return@onDrawWithContent

            val rawRevealed = computeCharProgressForLine(line, wordSpans, posMs)
            val revealed = rawRevealed.coerceIn(0f, line.fullText.length.toFloat())
            if (revealed >= line.fullText.length) return@onDrawWithContent

            val rtlUniform = if (sweepRtl) 1f else 0f
            val lineCount = layout.lineCount

            drawIntoCanvas { canvas ->
                val nativeCanvas = canvas.nativeCanvas
                for (vLine in 0 until lineCount) {
                    val lStart = layout.getLineStart(vLine)
                    val lEndVis = layout.getLineEnd(vLine, visibleEnd = true)
                    val lEndAll = layout.getLineEnd(vLine, visibleEnd = false)

                    if (revealed >= lEndAll) continue

                    val top = if (vLine == 0) {
                        0f
                    } else {
                        ((layout.getLineBottom(vLine - 1) + layout.getLineTop(vLine)) * 0.5f) + insetPx
                    }
                    val bottom = if (vLine == lineCount - 1) {
                        size.height
                    } else {
                        ((layout.getLineBottom(vLine) + layout.getLineTop(vLine + 1)) * 0.5f) + insetPx
                    }

                    if (revealed <= lStart) {
                        maskRect.set(0f, top, size.width, bottom)
                        nativeCanvas.drawRect(maskRect, clearPaint)
                        continue
                    }

                    val lineLeft = layout.getLineLeft(vLine)
                    val lineRight = layout.getLineRight(vLine)
                    val lineWidth = (lineRight - lineLeft).coerceAtLeast(1f)
                    val rawBoundaryX = resolveBoundaryX(
                        layout = layout,
                        vLine = vLine,
                        lStart = lStart,
                        lEndVis = lEndVis,
                        lineLeft = lineLeft,
                        lineRight = lineRight,
                        revealed = revealed,
                        sweepRtl = sweepRtl
                    )

                    val localLeft = lineLeft + insetPx
                    val localRight = lineRight + insetPx
                    val sweepFrontPx = if (sweepRtl) {
                        val frac = ((lineRight - rawBoundaryX) / lineWidth).coerceIn(0f, 1f)
                        (localRight + halfFeatherPx) - frac * (lineWidth + featherPx)
                    } else {
                        val frac = ((rawBoundaryX - lineLeft) / lineWidth).coerceIn(0f, 1f)
                        (localLeft - halfFeatherPx) + frac * (lineWidth + featherPx)
                    }

                    if (agslShader != null) {
                        agslShader.setFloatUniform("uFrontX", sweepFrontPx)
                        agslShader.setFloatUniform("uHalfFeather", halfFeatherPx)
                        agslShader.setFloatUniform("uRtl", rtlUniform)
                        agslShader.setFloatUniform("uUnlitAlpha", 0f)
                    } else if (fallbackGradient != null) {
                        fallbackMatrix.setTranslate(sweepFrontPx, 0f)
                        fallbackGradient.setLocalMatrix(fallbackMatrix)
                    }

                    maskRect.set(0f, top, size.width, bottom)
                    nativeCanvas.drawRect(maskRect, sweepMaskPaint)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxWidth().then(headGlowModifier)) {
        // 1. Luminous bloom attorno ai caratteri già illuminati (solo quando la riga è attiva)
        if (litBloomAlpha > 0.01f) {
            Text(
                text = line.fullText,
                style = textStyle,
                color = accentGlowColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = litBloomAlpha
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .then(bloomSweepModifier)
                    .blur(6.dp, BlurredEdgeTreatment.Unbounded)
                    .padding(SweepRowInset)
            )
        }

        // 2. Testo principale con sweep feathered sub-pixel (AGSL/fallback) e micro-lift/scale elastico
        Text(
            text = line.fullText,
            style = textStyle,
            color = voiceColor,
            onTextLayout = { layoutResult = it },
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    compositingStrategy = if (isActive || !isPast) {
                        CompositingStrategy.Offscreen
                    } else {
                        CompositingStrategy.Auto
                    }
                }
                .then(mainSweepModifier)
                .then(wordLiftModifier)
                .padding(SweepRowInset)
        )
    }
}
