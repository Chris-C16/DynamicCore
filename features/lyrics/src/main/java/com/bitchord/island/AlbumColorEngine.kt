package com.bitchord.island

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class SixColorAlbumTheme(
    val bgColors: IntArray,
    val lyricColor: Int,
    val accentColor: Int
)

/**
 * Motore a 6 colori per HyperOS 4 Live Blur:
 * - 5 swatch reali separati per tinta (zero fango)
 * - 1 colore lyric dedicato (vero colore album luminoso)
 * - Mesh 64x32 -> 256x128 con IDW (esponente 2.6) e alpha uniforme 98
 */
object AlbumColorEngine {

    private const val SMALL_W = 32
    private const val SMALL_H = 16
    private const val MESH_ALPHA = 98
    private const val WARM_WHITE = 0xFFFFFDF7.toInt()

    private val ANCHOR_X = floatArrayOf(0.10f, 0.90f, 0.50f, 0.12f, 0.88f)
    private val ANCHOR_Y = floatArrayOf(0.15f, 0.15f, 0.50f, 0.88f, 0.88f)

    fun extract(coverBitmap: Bitmap?): SixColorAlbumTheme? {
        if (coverBitmap == null || coverBitmap.isRecycled || coverBitmap.width <= 0 || coverBitmap.height <= 0) {
            return null
        }

        val palette = Palette.from(coverBitmap)
            .maximumColorCount(32)
            .clearFilters()
            .generate()

        val hsl = FloatArray(3)
        val filteredSwatches = palette.swatches.filter { swatch ->
            ColorUtils.colorToHSL(swatch.rgb, hsl)
            hsl[2] in 0.07f..0.94f
        }.sortedByDescending { swatch ->
            swatch.population.toFloat().pow(0.45f) * (0.25f + swatch.hsl[1] * 1.8f)
        }

        val selectedColors = mutableListOf<Int>()
        val selectedHues = mutableListOf<Float>()
        for (swatch in filteredSwatches) {
            val h = swatch.hsl[0]
            if (selectedHues.none { hueDistance(it, h) < 28f }) {
                selectedColors += swatch.rgb
                selectedHues += h
                if (selectedColors.size == 5) break
            }
        }

        if (selectedColors.size < 5) {
            val remainingByLightness = filteredSwatches
                .filter { it.rgb !in selectedColors }
                .sortedByDescending { cand ->
                    val ch = cand.hsl[2]
                    selectedColors.minOfOrNull { sel ->
                        ColorUtils.colorToHSL(sel, hsl)
                        abs(ch - hsl[2])
                    } ?: 1f
                }
            for (swatch in remainingByLightness) {
                selectedColors += swatch.rgb
                if (selectedColors.size == 5) break
            }
        }

        val baseColor = selectedColors.firstOrNull() ?: palette.dominantSwatch?.rgb ?: 0xFF283244.toInt()
        var stepIdx = 0
        while (selectedColors.size < 5) {
            ColorUtils.colorToHSL(baseColor, hsl)
            val delta = if (stepIdx % 2 == 0) 0.10f * ((stepIdx / 2) + 1) else -0.10f * ((stepIdx / 2) + 1)
            hsl[2] = (hsl[2] + delta).coerceIn(0.18f, 0.68f)
            selectedColors += ColorUtils.HSLToColor(hsl)
            stepIdx++
        }

        val bgColors = IntArray(5) { idx -> normalizeBgColor(selectedColors[idx]) }
        val (lyricColor, accentColor) = extractLyricAndAccentColors(palette, selectedColors.first())
        return SixColorAlbumTheme(
            bgColors = bgColors,
            lyricColor = lyricColor,
            accentColor = accentColor
        )
    }

    fun renderFiveColorGlassBitmap(bgColors: IntArray): Bitmap {
        val rArr = IntArray(5)
        val gArr = IntArray(5)
        val bArr = IntArray(5)
        for (i in 0 until 5) {
            val c = bgColors.getOrElse(i) { bgColors.firstOrNull() ?: 0xFF283244.toInt() }
            rArr[i] = Color.red(c)
            gArr[i] = Color.green(c)
            bArr[i] = Color.blue(c)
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
                    val dx = nx - ANCHOR_X[i]
                    val dy = ny - ANCHOR_Y[i]
                    val d2 = dx * dx + dy * dy
                    val weight = 1f / (d2.pow(1.3f) + 0.018f)
                    wSum += weight
                    rSum += rArr[i] * weight
                    gSum += gArr[i] * weight
                    bSum += bArr[i] * weight
                }
                val vignette = if (nx < 0.65f) {
                    0.78f
                } else {
                    0.78f + 0.22f * ((nx - 0.65f) / 0.35f)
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
        if (hsl[1] >= 0.10f) {
            hsl[1] = (hsl[1] * 1.18f).coerceIn(0.45f, 0.95f)
            hsl[2] = hsl[2].coerceIn(0.28f, 0.54f)
        }
        return ColorUtils.HSLToColor(hsl)
    }

    private fun extractLyricAndAccentColors(palette: Palette, fallbackColor: Int): Pair<Int, Int> {
        val hsl = FloatArray(3)
        val iconicColor = palette.vibrantSwatch?.rgb
            ?: palette.lightVibrantSwatch?.rgb
            ?: fallbackColor

        ColorUtils.colorToHSL(iconicColor, hsl)
        if (hsl[1] < 0.10f) {
            return WARM_WHITE to 0xFF9CA3AF.toInt()
        }

        val hue = hsl[0]
        val sat = hsl[1].coerceIn(0.75f, 0.98f)
        val lyricLightness = hsl[2].coerceIn(0.66f, 0.76f)

        val lyricColor = ColorUtils.HSLToColor(floatArrayOf(hue, sat, lyricLightness))
        val accentColor = ColorUtils.HSLToColor(floatArrayOf(hue, sat, 0.48f))
        return lyricColor to accentColor
    }

    private fun hueDistance(h1: Float, h2: Float): Float {
        val raw = abs(h1 - h2)
        return min(raw, 360f - raw)
    }
}
