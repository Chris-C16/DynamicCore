package com.bitchord.island

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

data class SixColorAlbumTheme(
    val bgColors: IntArray,
    val lyricColor: Int,
    val accentColor: Int,
    val bgWeights: FloatArray = floatArrayOf(0.2f, 0.2f, 0.2f, 0.2f, 0.2f)
)

/**
 * Motore a 6 colori per HyperOS 4 Live Blur:
 * - 5 cluster reali pesati tramite K-Means su bucket RGB 4-bit (inclusi bianco, nero e grigi)
 * - 1 colore lyric dedicato (vero colore album luminoso, fallback bianco per B&W)
 * - Mesh 48x24 ARGB_8888 con IDW proporzionale al peso e coordinate randomizzate deterministiche per brano
 */
object AlbumColorEngine {

    private const val SAMPLE_SIZE = 48
    private const val SMALL_W = 48
    private const val SMALL_H = 24
    private const val MESH_ALPHA = 104
    private const val MAX_BUCKETS = 64
    private const val KMEANS_ITERATIONS = 4
    private const val WARM_WHITE = 0xFFFFFDF7.toInt()
    private const val DEFAULT_FALLBACK_BG = 0xFF283244.toInt()

    private val DEFAULT_WEIGHTS = floatArrayOf(0.2f, 0.2f, 0.2f, 0.2f, 0.2f)

    private class ColorBucket(
        var count: Int = 0,
        var sumR: Long = 0L,
        var sumG: Long = 0L,
        var sumB: Long = 0L
    ) {
        val avgR: Float get() = if (count > 0) sumR.toFloat() / count else 0f
        val avgG: Float get() = if (count > 0) sumG.toFloat() / count else 0f
        val avgB: Float get() = if (count > 0) sumB.toFloat() / count else 0f
    }

    fun extract(coverBitmap: Bitmap?): SixColorAlbumTheme? {
        if (coverBitmap == null || coverBitmap.isRecycled || coverBitmap.width <= 0 || coverBitmap.height <= 0) {
            return null
        }

        return try {
            val sourceBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                coverBitmap.config == Bitmap.Config.HARDWARE
            ) {
                coverBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            } else {
                coverBitmap
            }

            val topBuckets: List<ColorBucket>
            var scaled: Bitmap? = null
            try {
                scaled = Bitmap.createScaledBitmap(sourceBmp, SAMPLE_SIZE, SAMPLE_SIZE, true)
                val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
                scaled.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
                val buckets = HashMap<Int, ColorBucket>(128)
                for (px in pixels) {
                    if (Color.alpha(px) < 128) continue
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                    val bucket = buckets.getOrPut(key) { ColorBucket() }
                    bucket.count++
                    bucket.sumR += r
                    bucket.sumG += g
                    bucket.sumB += b
                }
                topBuckets = buckets.values
                    .sortedByDescending { it.count }
                    .take(MAX_BUCKETS)
            } finally {
                if (scaled != null && scaled !== sourceBmp && scaled !== coverBitmap && !scaled.isRecycled) {
                    scaled.recycle()
                }
                if (sourceBmp !== coverBitmap && !sourceBmp.isRecycled) {
                    sourceBmp.recycle()
                }
            }

            val (bgColors, bgWeights) = if (topBuckets.isEmpty()) {
                IntArray(5) { DEFAULT_FALLBACK_BG } to DEFAULT_WEIGHTS.copyOf()
            } else {
                computeWeightedClusters(topBuckets)
            }

            val (lyricColor, accentColor) = extractLyricAndAccentColors(bgColors, bgWeights)

            SixColorAlbumTheme(
                bgColors = bgColors,
                lyricColor = lyricColor,
                accentColor = accentColor,
                bgWeights = bgWeights
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun computeWeightedClusters(buckets: List<ColorBucket>): Pair<IntArray, FloatArray> {
        val cR = FloatArray(5)
        val cG = FloatArray(5)
        val cB = FloatArray(5)
        var centroidCount = 0
        val usedIndices = HashSet<Int>(8)

        val thresholds = floatArrayOf(48f, 28f, 14f)
        for (threshold in thresholds) {
            if (centroidCount >= 5) break
            val minD2 = threshold * threshold
            for (idx in buckets.indices) {
                if (idx in usedIndices) continue
                val b = buckets[idx]
                var farEnough = true
                for (c in 0 until centroidCount) {
                    val dr = b.avgR - cR[c]
                    val dg = b.avgG - cG[c]
                    val db = b.avgB - cB[c]
                    if (dr * dr + dg * dg + db * db < minD2) {
                        farEnough = false
                        break
                    }
                }
                if (farEnough) {
                    cR[centroidCount] = b.avgR
                    cG[centroidCount] = b.avgG
                    cB[centroidCount] = b.avgB
                    usedIndices.add(idx)
                    centroidCount++
                    if (centroidCount == 5) break
                }
            }
        }

        val realClusterCount = centroidCount.coerceAtLeast(1)
        val hsl = FloatArray(3)
        if (centroidCount == 0) {
            val first = buckets.first()
            cR[0] = first.avgR
            cG[0] = first.avgG
            cB[0] = first.avgB
            centroidCount = 1
        }
        val baseRgb = Color.rgb(
            cR[centroidCount - 1].roundToInt().coerceIn(0, 255),
            cG[centroidCount - 1].roundToInt().coerceIn(0, 255),
            cB[centroidCount - 1].roundToInt().coerceIn(0, 255)
        )
        var syntheticIdx = 0
        while (centroidCount < 5) {
            ColorUtils.colorToHSL(baseRgb, hsl)
            val sign = if (syntheticIdx % 2 == 0) 1f else -1f
            val step = ((syntheticIdx / 2) + 1) * 0.08f
            hsl[2] = (hsl[2] + sign * step).coerceIn(0.05f, 0.90f)
            val variant = ColorUtils.HSLToColor(hsl)
            cR[centroidCount] = Color.red(variant).toFloat()
            cG[centroidCount] = Color.green(variant).toFloat()
            cB[centroidCount] = Color.blue(variant).toFloat()
            centroidCount++
            syntheticIdx++
        }

        val clusterCounts = LongArray(5)
        val sumR = DoubleArray(5)
        val sumG = DoubleArray(5)
        val sumB = DoubleArray(5)

        repeat(KMEANS_ITERATIONS) {
            for (c in 0 until 5) {
                clusterCounts[c] = 0L
                sumR[c] = 0.0
                sumG[c] = 0.0
                sumB[c] = 0.0
            }
            for (bucket in buckets) {
                val br = bucket.avgR
                val bg = bucket.avgG
                val bb = bucket.avgB
                var best = 0
                var bestD2 = Float.MAX_VALUE
                for (c in 0 until realClusterCount) {
                    val dr = br - cR[c]
                    val dg = bg - cG[c]
                    val db = bb - cB[c]
                    val d2 = dr * dr + dg * dg + db * db
                    if (d2 < bestD2) {
                        bestD2 = d2
                        best = c
                    }
                }
                val cnt = bucket.count.toLong()
                clusterCounts[best] += cnt
                sumR[best] += bucket.sumR.toDouble()
                sumG[best] += bucket.sumG.toDouble()
                sumB[best] += bucket.sumB.toDouble()
            }
            for (c in 0 until realClusterCount) {
                val cnt = clusterCounts[c]
                if (cnt > 0L) {
                    cR[c] = (sumR[c] / cnt).toFloat()
                    cG[c] = (sumG[c] / cnt).toFloat()
                    cB[c] = (sumB[c] / cnt).toFloat()
                }
            }
        }

        val totalPixels = buckets.sumOf { it.count.toLong() }.coerceAtLeast(1L)
        val order = (0 until 5).sortedByDescending { idx ->
            if (idx < realClusterCount) clusterCounts[idx].toFloat() / totalPixels.toFloat() else 0.01f
        }

        val outColors = IntArray(5)
        val outWeights = FloatArray(5)
        var weightSum = 0f
        for (i in 0 until 5) {
            val src = order[i]
            val rgb = Color.rgb(
                cR[src].roundToInt().coerceIn(0, 255),
                cG[src].roundToInt().coerceIn(0, 255),
                cB[src].roundToInt().coerceIn(0, 255)
            )
            outColors[i] = normalizeBgColor(rgb)
            val rawW = if (src < realClusterCount) {
                (clusterCounts[src].toFloat() / totalPixels.toFloat()).coerceAtLeast(0.03f)
            } else {
                0.02f
            }
            outWeights[i] = rawW
            weightSum += rawW
        }

        val safeSum = if (weightSum > 0f) weightSum else 1f
        for (i in 0 until 5) {
            outWeights[i] = outWeights[i] / safeSum
        }
        return outColors to outWeights
    }

    fun renderFiveColorGlassBitmap(
        bgColors: IntArray,
        bgWeights: FloatArray = DEFAULT_WEIGHTS,
        seed: Long = 0L
    ): Bitmap {
        val rArr = IntArray(5)
        val gArr = IntArray(5)
        val bArr = IntArray(5)
        val areaFactor = FloatArray(5)
        val spread = FloatArray(5)

        for (i in 0 until 5) {
            val c = bgColors.getOrElse(i) { bgColors.firstOrNull() ?: DEFAULT_FALLBACK_BG }
            rArr[i] = Color.red(c)
            gArr[i] = Color.green(c)
            bArr[i] = Color.blue(c)
            val wNorm = bgWeights.getOrElse(i) { 0.2f }.coerceAtLeast(0.02f)
            areaFactor[i] = wNorm.pow(1.40f)
            spread[i] = 0.012f + 0.045f * wNorm
        }

        val rng = Random(seed)
        val anchorX = FloatArray(5)
        val anchorY = FloatArray(5)
        anchorX[0] = rng.nextFloat() * 0.88f + 0.06f
        anchorY[0] = rng.nextFloat() * 0.84f + 0.08f
        for (i in 1 until 5) {
            var bestX = rng.nextFloat() * 0.88f + 0.06f
            var bestY = rng.nextFloat() * 0.84f + 0.08f
            var bestMinDist = -1f
            for (attempt in 0 until 24) {
                val cx = rng.nextFloat() * 0.88f + 0.06f
                val cy = rng.nextFloat() * 0.84f + 0.08f
                var minDist = Float.MAX_VALUE
                for (j in 0 until i) {
                    val dx = cx - anchorX[j]
                    val dy = cy - anchorY[j]
                    val d = sqrt(dx * dx + dy * dy)
                    if (d < minDist) minDist = d
                }
                if (minDist >= 0.28f) {
                    anchorX[i] = cx
                    anchorY[i] = cy
                    bestMinDist = minDist
                    break
                }
                if (minDist > bestMinDist) {
                    bestMinDist = minDist
                    bestX = cx
                    bestY = cy
                }
            }
            if (bestMinDist < 0.28f) {
                anchorX[i] = bestX
                anchorY[i] = bestY
            }
        }

        val pixels = IntArray(SMALL_W * SMALL_H)
        for (py in 0 until SMALL_H) {
            val ny = py / (SMALL_H - 1f)
            for (px in 0 until SMALL_W) {
                val nx = px / (SMALL_W - 1f)
                var wSum = 0f
                var rSum = 0f
                var gSum = 0f
                var bSum = 0f
                for (i in 0 until 5) {
                    val dx = nx - anchorX[i]
                    val dy = ny - anchorY[i]
                    val d2 = dx * dx + dy * dy
                    val weight = areaFactor[i] / (d2.pow(1.35f) + spread[i])
                    wSum += weight
                    rSum += rArr[i] * weight
                    gSum += gArr[i] * weight
                    bSum += bArr[i] * weight
                }
                val vignette = if (nx < 0.65f) {
                    0.82f
                } else {
                    0.82f + 0.18f * ((nx - 0.65f) / 0.35f)
                }
                val r = ((rSum / wSum) * vignette).roundToInt().coerceIn(0, 255)
                val g = ((gSum / wSum) * vignette).roundToInt().coerceIn(0, 255)
                val b = ((bSum / wSum) * vignette).roundToInt().coerceIn(0, 255)
                pixels[py * SMALL_W + px] = Color.argb(MESH_ALPHA, r, g, b)
            }
        }

        return Bitmap.createBitmap(pixels, SMALL_W, SMALL_H, Bitmap.Config.ARGB_8888)
    }

    private fun normalizeBgColor(rgb: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rgb, hsl)
        val s = hsl[1]
        val l = hsl[2]
        when {
            l < 0.14f -> {
                // Nero / molto scuro: mantienilo scuro vero
                hsl[2] = l.coerceIn(0.03f, 0.12f)
            }
            l > 0.82f && s < 0.18f -> {
                // Bianco / argento chiaro: mantienilo luminoso senza bruciare il testo
                hsl[2] = l.coerceIn(0.76f, 0.90f)
            }
            s < 0.14f -> {
                // Grigio intermedio
                hsl[2] = l.coerceIn(0.18f, 0.72f)
            }
            else -> {
                // Colore cromatico
                hsl[1] = (s * 1.12f).coerceAtMost(0.95f)
                hsl[2] = l.coerceIn(0.18f, 0.72f)
            }
        }
        return ColorUtils.HSLToColor(hsl)
    }

    private fun extractLyricAndAccentColors(bgColors: IntArray, bgWeights: FloatArray): Pair<Int, Int> {
        val hsl = FloatArray(3)
        var bestScore = -1f
        var bestHue = 0f
        var bestSat = 0f
        var bestLight = 0.72f
        var foundChromatic = false

        for (i in bgColors.indices) {
            ColorUtils.colorToHSL(bgColors[i], hsl)
            val sat = hsl[1]
            if (sat >= 0.14f) {
                val weight = bgWeights.getOrElse(i) { 0.2f }
                val score = sat * (0.4f + weight)
                if (score > bestScore) {
                    bestScore = score
                    bestHue = hsl[0]
                    bestSat = sat
                    bestLight = hsl[2]
                    foundChromatic = true
                }
            }
        }

        if (!foundChromatic) {
            return WARM_WHITE to 0xFFD1D5DB.toInt()
        }

        val targetSat = bestSat.coerceIn(0.72f, 0.96f)
        val lyricLight = bestLight.coerceIn(0.68f, 0.78f)
        val lyricColor = ColorUtils.HSLToColor(floatArrayOf(bestHue, targetSat, lyricLight))
        val accentColor = ColorUtils.HSLToColor(floatArrayOf(bestHue, targetSat, 0.50f))
        return lyricColor to accentColor
    }
}
