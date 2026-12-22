package com.bitchord.island

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlin.math.abs
import kotlin.math.min

data class ExtractedAlbumTheme(
    val bgColor1: Int,
    val bgColor2: Int,
    val lyricColor: Int,
    val ringAccentColor: Int,
    val hasDistinctSecondColor: Boolean = false,
    val isAchromatic: Boolean = false,
    val voiceSeedColors: List<Int> = emptyList()
)

/**
 * Palette estensibile per N voci (v1, v2, v3, v4, ...):
 * supporta colori estratti dalla cover, varianti deterministiche anti-collisione
 * e override configurabili per singolo slot.
 */
data class VoiceColorPalette(
    val slots: List<Int>,
    val overrides: Map<Int, Int> = emptyMap()
) {
    fun colorForSlot(slot: Int): Int {
        val safeSlot = slot.coerceAtLeast(0)
        overrides[safeSlot]?.let { return it }
        if (slots.isEmpty()) return 0xFFFFFFFF.toInt()
        if (safeSlot < slots.size) return slots[safeSlot]
        return AlbumPaletteExtractor.albumVoicePalette(
            count = safeSlot + 1,
            extractedSeeds = slots,
            overrides = overrides
        ).slots[safeSlot]
    }
}

/**
 * Estrae palette reali dalla copertina tramite AndroidX Palette senza mai ricadere
 * sul fallback viola quando è presente un Bitmap valido (incluse cover B&N, scure o poco sature).
 */
object AlbumPaletteExtractor {

    private const val MIN_BG_LIGHTNESS = 0.10f
    private const val MAX_BG_LIGHTNESS = 0.26f
    private const val MONOCHROME_SATURATION_THRESHOLD = 0.14f
    private const val MIN_WCAG_LYRIC_CONTRAST = 6.0

    fun extract(bitmap: Bitmap?): ExtractedAlbumTheme? {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return null
        }

        val palette = Palette.from(bitmap)
            .maximumColorCount(24)
            .clearFilters()
            .generate()

        val orderedSwatches = palette.swatches.sortedByDescending { it.population }
        if (orderedSwatches.isEmpty()) {
            val centerPixel = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
            val opaqueCenter = Color.rgb(
                Color.red(centerPixel),
                Color.green(centerPixel),
                Color.blue(centerPixel)
            )
            return buildMonochromeTheme(opaqueCenter, lighterHint = null)
        }

        val hsl = FloatArray(3)
        // Filtra gli swatch cromatici validi: saturation >= 0.22f e lightness in 0.12f..0.88f
        val chromaticSwatches = orderedSwatches.filter { swatch ->
            ColorUtils.colorToHSL(swatch.rgb, hsl)
            hsl[1] >= 0.22f && hsl[2] in 0.12f..0.88f
        }
        val totalAllPop = orderedSwatches.sumOf { it.population.toLong() }.coerceAtLeast(1L)
        val totalColoredPop = chromaticSwatches.sumOf { it.population.toLong() }

        // Se la copertina è acromatica (< 3% di pixel cromatici), usa coppia neutra ghiaccio/ardesia
        if (chromaticSwatches.isEmpty() || totalColoredPop.toFloat() < totalAllPop.toFloat() * 0.03f) {
            val dominantRgb = palette.dominantSwatch?.rgb ?: orderedSwatches.first().rgb
            val lighterRgb = (palette.lightMutedSwatch ?: orderedSwatches.maxByOrNull { s ->
                ColorUtils.colorToHSL(s.rgb, hsl)
                hsl[2]
            })?.rgb
            return buildMonochromeTheme(dominantRgb, lighterRgb)
        }

        // Colore 1 (Primario): miglior punteggio combinato population * (0.4f + saturation)
        val scoredSwatches = chromaticSwatches.map { swatch ->
            val swatchHsl = FloatArray(3).also { ColorUtils.colorToHSL(swatch.rgb, it) }
            val score = swatch.population.toFloat() * (0.4f + swatchHsl[1])
            Triple(swatch, swatchHsl, score)
        }.sortedByDescending { it.third }

        val (primarySwatch, rawHsl1, _) = scoredSwatches.first()

        // Colore 2 (Secondario reale): distanza Hue >= 42° e presenza reale nella copertina (>=12% pop. cromatica e >=18% del primario)
        val distinctSecond = scoredSwatches.drop(1).firstOrNull { (candSwatch, candHsl, _) ->
            hueDistance(rawHsl1[0], candHsl[0]) >= 42f &&
                candSwatch.population.toFloat() >= totalColoredPop.toFloat() * 0.12f &&
                candSwatch.population.toFloat() >= primarySwatch.population.toFloat() * 0.18f
        }

        val bgColor1 = normalizeGlassColor(rawHsl1)
        val hasDistinctSecond = distinctSecond != null
        val bgColor2 = if (distinctSecond != null) {
            normalizeGlassColor(distinctSecond.second)
        } else {
            // Fallback monocolore fedele: stessa Hue del Colore 1 (zero rotazione +30°), variante più profonda e scura
            ColorUtils.HSLToColor(
                floatArrayOf(
                    rawHsl1[0],
                    (rawHsl1[1] * 0.75f).coerceIn(0.35f, 0.70f),
                    0.26f
                )
            )
        }

        val rawLyricColor = selectThirdAccentColor(
            palette = palette,
            orderedSwatches = orderedSwatches,
            bgColor1 = bgColor1,
            bgColor2 = bgColor2
        )
        val lyricColor = enforceDualContrastRatio(
            fgColor = rawLyricColor,
            bgColor1 = bgColor1,
            bgColor2 = bgColor2,
            minRatio = MIN_WCAG_LYRIC_CONTRAST
        )

        val voiceSeeds = buildList {
            add(lyricColor)
            for ((candSwatch, _, _) in scoredSwatches) {
                if (size >= 6) break
                val c = candSwatch.rgb
                if (none { it == c }) add(c)
            }
            if (size < 2) add(bgColor2)
        }

        return ExtractedAlbumTheme(
            bgColor1 = bgColor1,
            bgColor2 = bgColor2,
            lyricColor = lyricColor,
            ringAccentColor = bgColor1,
            hasDistinctSecondColor = hasDistinctSecond,
            isAchromatic = false,
            voiceSeedColors = voiceSeeds
        )
    }

    private fun normalizeGlassColor(rawHsl: FloatArray): Int {
        val normalized = floatArrayOf(
            rawHsl[0],
            rawHsl[1].coerceIn(0.60f, 0.94f),
            rawHsl[2].coerceIn(0.42f, 0.58f)
        )
        return ColorUtils.HSLToColor(normalized)
    }

    private fun buildMonochromeTheme(
        dominantRgb: Int,
        lighterHint: Int?
    ): ExtractedAlbumTheme {
        val hsl1 = FloatArray(3).also { ColorUtils.colorToHSL(dominantRgb, it) }
        val neutralHue = if (hsl1[1] > 0.01f) hsl1[0] else 212f
        val bgColor1 = ColorUtils.HSLToColor(floatArrayOf(neutralHue, 0.05f, 0.55f))
        val bgColor2 = ColorUtils.HSLToColor(floatArrayOf(neutralHue, 0.05f, 0.28f))

        val lyricHsl = FloatArray(3)
        if (lighterHint != null) {
            ColorUtils.colorToHSL(lighterHint, lyricHsl)
        } else {
            lyricHsl[0] = neutralHue
        }
        lyricHsl[1] = 0.05f
        lyricHsl[2] = 0.91f
        val lyricCandidate = ColorUtils.HSLToColor(lyricHsl)
        val lyricColor = enforceDualContrastRatio(
            fgColor = lyricCandidate,
            bgColor1 = bgColor1,
            bgColor2 = bgColor2,
            minRatio = MIN_WCAG_LYRIC_CONTRAST
        )

        return ExtractedAlbumTheme(
            bgColor1 = bgColor1,
            bgColor2 = bgColor2,
            lyricColor = lyricColor,
            ringAccentColor = lyricColor,
            hasDistinctSecondColor = false,
            isAchromatic = true
        )
    }

    private fun selectPrimaryBgSwatch(
        palette: Palette,
        orderedSwatches: List<Palette.Swatch>,
        totalPopulation: Long
    ): Palette.Swatch {
        val top = orderedSwatches.first()
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(top.rgb, hsl)
        // Se lo swatch più popolato è quasi nero/bianco neutro da bordo, preferisci il primo swatch cromatico rappresentativo
        if ((hsl[2] < 0.05f || hsl[2] > 0.94f) && hsl[1] < 0.14f) {
            val chromaticDominant = orderedSwatches.firstOrNull { s ->
                ColorUtils.colorToHSL(s.rgb, hsl)
                val share = s.population.toFloat() / totalPopulation.toFloat()
                share >= 0.06f && hsl[1] >= 0.14f && hsl[2] in 0.06f..0.88f
            }
            if (chromaticDominant != null) return chromaticDominant
        }
        return palette.darkMutedSwatch?.takeIf { it.population >= top.population * 0.25f }
            ?: palette.dominantSwatch
            ?: top
    }

    private fun selectDistinctSecondaryBgSwatch(
        orderedSwatches: List<Palette.Swatch>,
        primary: Palette.Swatch,
        primaryHsl: FloatArray
    ): Palette.Swatch? {
        val hsl = FloatArray(3)
        return orderedSwatches.firstOrNull { candidate ->
            if (candidate.rgb == primary.rgb) return@firstOrNull false
            ColorUtils.colorToHSL(candidate.rgb, hsl)
            val hueDist = hueDistance(primaryHsl[0], hsl[0])
            val lightDist = abs(primaryHsl[2] - hsl[2])
            val isChromaticDistinct = hsl[1] >= 0.14f && hueDist >= 28f
            val isToneDistinct = lightDist >= 0.16f && (hsl[1] >= 0.10f || primaryHsl[1] >= 0.10f)
            isChromaticDistinct || isToneDistinct
        }
    }

    private fun normalizeBackgroundColor(rgb: Int, preferDarker: Boolean): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rgb, hsl)
        hsl[1] = if (hsl[1] < 0.12f) {
            hsl[1].coerceIn(0f, 0.10f)
        } else {
            hsl[1].coerceIn(0.24f, 0.72f)
        }
        hsl[2] = if (preferDarker) {
            hsl[2].coerceIn(MIN_BG_LIGHTNESS, 0.20f)
        } else {
            hsl[2].coerceIn(0.14f, MAX_BG_LIGHTNESS)
        }
        return ColorUtils.HSLToColor(hsl)
    }

    private fun ensureDistinctBackgroundPair(bgColor1: Int, bgColor2: Int): Int {
        val hsl1 = FloatArray(3).also { ColorUtils.colorToHSL(bgColor1, it) }
        val hsl2 = FloatArray(3).also { ColorUtils.colorToHSL(bgColor2, it) }
        if (hueDistance(hsl1[0], hsl2[0]) < 18f && abs(hsl1[2] - hsl2[2]) < 0.05f) {
            hsl2[2] = if (hsl1[2] >= 0.18f) {
                (hsl1[2] - 0.07f).coerceIn(MIN_BG_LIGHTNESS, MAX_BG_LIGHTNESS)
            } else {
                (hsl1[2] + 0.07f).coerceIn(MIN_BG_LIGHTNESS, MAX_BG_LIGHTNESS)
            }
            return ColorUtils.HSLToColor(hsl2)
        }
        return bgColor2
    }

    private fun deriveSecondaryBackground(bgColor1: Int): Int {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(bgColor1, it) }
        hsl[0] = (hsl[0] + 16f) % 360f
        hsl[1] = (hsl[1] * 0.85f).coerceIn(0f, 0.65f)
        hsl[2] = if (hsl[2] >= 0.18f) {
            (hsl[2] - 0.065f).coerceIn(MIN_BG_LIGHTNESS, MAX_BG_LIGHTNESS)
        } else {
            (hsl[2] + 0.075f).coerceIn(MIN_BG_LIGHTNESS, MAX_BG_LIGHTNESS)
        }
        return ColorUtils.HSLToColor(hsl)
    }

    private fun selectThirdAccentColor(
        palette: Palette,
        orderedSwatches: List<Palette.Swatch>,
        bgColor1: Int,
        bgColor2: Int
    ): Int {
        val hsl1 = FloatArray(3).also { ColorUtils.colorToHSL(bgColor1, it) }
        val hsl2 = FloatArray(3).also { ColorUtils.colorToHSL(bgColor2, it) }
        val candidateHsl = FloatArray(3)

        val prioritized = buildList<Palette.Swatch> {
            palette.lightVibrantSwatch?.let(::add)
            palette.vibrantSwatch?.let(::add)
            palette.lightMutedSwatch?.let(::add)
            addAll(orderedSwatches)
        }

        // Cerca un 3° colore distinto dai 2 colori di sfondo e preferibilmente luminoso/accentato
        val distinctThird = prioritized.firstOrNull { swatch ->
            ColorUtils.colorToHSL(swatch.rgb, candidateHsl)
            val dist1 = hueDistance(candidateHsl[0], hsl1[0])
            val dist2 = hueDistance(candidateHsl[0], hsl2[0])
            candidateHsl[1] >= 0.18f &&
                candidateHsl[2] >= 0.25f &&
                dist1 >= 24f &&
                dist2 >= 24f
        }

        val chosenRgb = distinctThird?.rgb
            ?: palette.lightVibrantSwatch?.rgb
            ?: palette.vibrantSwatch?.rgb
            ?: palette.lightMutedSwatch?.rgb
            ?: orderedSwatches.maxByOrNull { s ->
                ColorUtils.colorToHSL(s.rgb, candidateHsl)
                candidateHsl[1] * 0.6f + candidateHsl[2] * 0.4f
            }?.rgb
            ?: Color.WHITE

        ColorUtils.colorToHSL(chosenRgb, candidateHsl)
        if (candidateHsl[1] >= 0.14f) {
            candidateHsl[1] = candidateHsl[1].coerceIn(0.30f, 0.88f)
        } else {
            candidateHsl[1] = candidateHsl[1].coerceIn(0.02f, 0.10f)
        }
        candidateHsl[2] = candidateHsl[2].coerceAtLeast(0.74f)
        return ColorUtils.HSLToColor(candidateHsl)
    }

    fun enforceDualContrastRatio(
        fgColor: Int,
        bgColor1: Int,
        bgColor2: Int,
        minRatio: Double = MIN_WCAG_LYRIC_CONTRAST
    ): Int {
        val initialMin = min(
            ColorUtils.calculateContrast(fgColor, bgColor1),
            ColorUtils.calculateContrast(fgColor, bgColor2)
        )
        if (initialMin >= minRatio) return fgColor

        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(fgColor, hsl)
        var lightness = hsl[2].coerceAtLeast(0.62f)
        var saturation = hsl[1]

        for (step in 1..24) {
            lightness = (lightness + 0.022f).coerceAtMost(0.94f)
            if (lightness > 0.85f) {
                saturation = (saturation * 0.90f).coerceAtLeast(0.06f)
            }
            hsl[1] = saturation
            hsl[2] = lightness
            val candidate = ColorUtils.HSLToColor(hsl)
            val contrast = min(
                ColorUtils.calculateContrast(candidate, bgColor1),
                ColorUtils.calculateContrast(candidate, bgColor2)
            )
            if (contrast >= minRatio) {
                return candidate
            }
        }

        val baseHighL = ColorUtils.HSLToColor(hsl)
        for (step in 1..10) {
            val blended = ColorUtils.blendARGB(baseHighL, Color.WHITE, step / 10f)
            val contrast = min(
                ColorUtils.calculateContrast(blended, bgColor1),
                ColorUtils.calculateContrast(blended, bgColor2)
            )
            if (contrast >= minRatio) {
                return blended
            }
        }
        return Color.WHITE
    }

    private fun hueDistance(h1: Float, h2: Float): Float {
        val raw = abs(h1 - h2) % 360f
        return min(raw, 360f - raw)
    }

    // Conversioni pure Kotlin RGB <-> HSL e contrasto WCAG (100% JVM-safe)
    internal fun rgbToHslPure(argb: Int, outHsl: FloatArray) {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val l = (max + min) / 2f
        val s: Float
        val h: Float
        if (delta < 1e-5f) {
            h = 0f
            s = 0f
        } else {
            s = delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
            val rawH = when (max) {
                r -> ((g - b) / delta) % 6f
                g -> ((b - r) / delta) + 2f
                else -> ((r - g) / delta) + 4f
            } * 60f
            h = if (rawH < 0f) rawH + 360f else rawH
        }
        outHsl[0] = h.coerceIn(0f, 360f)
        outHsl[1] = s.coerceIn(0f, 1f)
        outHsl[2] = l.coerceIn(0f, 1f)
    }

    internal fun hslToArgbPure(hDeg: Float, sIn: Float, lIn: Float): Int {
        val h = ((hDeg % 360f) + 360f) % 360f
        val s = sIn.coerceIn(0f, 1f)
        val l = lIn.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (rf, gf, bf) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rf + m) * 255f).toInt().coerceIn(0, 255)
        val g = ((gf + m) * 255f).toInt().coerceIn(0, 255)
        val b = ((bf + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    internal fun relativeLuminancePure(argb: Int): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val r = lin((argb ushr 16) and 0xFF)
        val g = lin((argb ushr 8) and 0xFF)
        val b = lin(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    internal fun contrastRatioPure(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminancePure(fgArgb)
        val l2 = relativeLuminancePure(bgArgb)
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun ensureReadableOnBg(h: Float, s: Float, l: Float, bgArgb: Int, minContrast: Double = 4.6): Int {
        var curL = l.coerceIn(0.68f, 0.94f)
        var curS = s.coerceIn(0.45f, 0.92f)
        var candidate = hslToArgbPure(h, curS, curL)
        var guard = 0
        while (contrastRatioPure(candidate, bgArgb) < minContrast && curL < 0.96f && guard < 12) {
            curL = (curL + 0.04f).coerceAtMost(0.96f)
            curS = (curS * 0.95f).coerceAtLeast(0.30f)
            candidate = hslToArgbPure(h, curS, curL)
            guard++
        }
        return candidate
    }

    /**
     * Genera una palette dinamica estensibile per N voci (v1, v2, v3, v4, ...):
     * - Usa i colori reali estratti dalla cover (se distinguibili e leggibili).
     * - Per voci oltre i colori estratti, genera varianti deterministiche tramite shift controllato
     *   di hue (angolo aureo 137.5°), saturazione e lightness, garantendo contrasto WCAG e zero collisioni.
     */
    fun albumVoicePalette(
        count: Int,
        extractedSeeds: List<Int>,
        backgroundArgb: Int = 0xFF14111C.toInt(),
        overrides: Map<Int, Int> = emptyMap()
    ): VoiceColorPalette {
        val targetCount = count.coerceAtLeast(2)
        val chosenColors = ArrayList<Int>(targetCount)
        val chosenHues = ArrayList<Float>(targetCount)
        val hsl = FloatArray(3)

        val validSeeds = extractedSeeds.ifEmpty { listOf(0xFFFFFFFF.toInt(), 0xFF8EC5FC.toInt()) }
        rgbToHslPure(validSeeds.first(), hsl)
        val baseHue = if (hsl[1] < 0.08f) 210f else hsl[0]
        val baseSat = hsl[1].coerceIn(0.55f, 0.88f)

        val slot0 = overrides[0] ?: run {
            rgbToHslPure(validSeeds.first(), hsl)
            if (hsl[1] < 0.08f) {
                0xFFFFFFFF.toInt()
            } else {
                ensureReadableOnBg(hsl[0], hsl[1].coerceIn(0.28f, 0.72f), hsl[2].coerceAtLeast(0.86f), backgroundArgb, minContrast = 6.0)
            }
        }
        chosenColors.add(slot0)
        rgbToHslPure(slot0, hsl)
        chosenHues.add(if (hsl[1] < 0.08f) baseHue else hsl[0])

        val usedSeedIndices = HashSet<Int>().apply { add(0) }
        val goldenStep = 137.508f
        for (slotIdx in 1 until targetCount) {
            val ov = overrides[slotIdx]
            if (ov != null) {
                chosenColors.add(ov)
                rgbToHslPure(ov, hsl)
                chosenHues.add(hsl[0])
                continue
            }

            var pickedFromSeed: Int? = null
            var pickedHue = 0f
            for (sIdx in validSeeds.indices) {
                if (sIdx in usedSeedIndices) continue
                rgbToHslPure(validSeeds[sIdx], hsl)
                if (hsl[1] < 0.14f) continue
                val distinctEnough = chosenHues.all { hueDistance(it, hsl[0]) >= 38f }
                if (distinctEnough) {
                    usedSeedIndices.add(sIdx)
                    pickedHue = hsl[0]
                    pickedFromSeed = ensureReadableOnBg(
                        h = hsl[0],
                        s = hsl[1].coerceIn(0.56f, 0.90f),
                        l = hsl[2].coerceIn(0.74f, 0.86f),
                        bgArgb = backgroundArgb
                    )
                    break
                }
            }

            if (pickedFromSeed != null) {
                chosenColors.add(pickedFromSeed)
                chosenHues.add(pickedHue)
            } else {
                var candidateHue = (baseHue + goldenStep * slotIdx) % 360f
                var tries = 0
                while (chosenHues.any { hueDistance(it, candidateHue) < 34f } && tries < 10) {
                    candidateHue = (candidateHue + 41f) % 360f
                    tries++
                }
                val satShift = if (slotIdx % 2 == 1) 0.78f else 0.66f
                val lightShift = when (slotIdx % 3) {
                    1 -> 0.78f
                    2 -> 0.83f
                    else -> 0.75f
                }
                val generated = ensureReadableOnBg(
                    h = candidateHue,
                    s = (baseSat * 0.5f + satShift * 0.5f).coerceIn(0.55f, 0.90f),
                    l = lightShift,
                    bgArgb = backgroundArgb
                )
                chosenColors.add(generated)
                chosenHues.add(candidateHue)
            }
        }

        return VoiceColorPalette(slots = chosenColors, overrides = overrides)
    }
}
