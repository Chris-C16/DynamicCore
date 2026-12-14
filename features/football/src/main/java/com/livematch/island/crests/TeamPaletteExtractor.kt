package com.livematch.island.crests

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlin.math.abs

data class TeamGlassColors(
    val primary: Int,
    val secondary: Int,
    val pastelTextColor: Int
)

object TeamPaletteExtractor {
    private const val BG_WIDTH = 320
    private const val BG_HEIGHT = 144
    private const val CORNER_RADIUS_PX = 27f
    private const val MIN_AWAY_HUE_DISTANCE_DEG = 35f

    private val swatchesCache = LruCache<Int, List<Palette.Swatch>>(40)
    private val dualGlassCache = LruCache<String, Bitmap>(24)

    fun extractDualTeamColors(
        homeCrestBitmap: Bitmap,
        awayCrestBitmap: Bitmap
    ): Pair<TeamGlassColors, TeamGlassColors> {
        val homeSwatches = extractValidSwatches(homeCrestBitmap)
        val awaySwatches = extractValidSwatches(awayCrestBitmap)

        val homeColors = buildTeamColors(
            validSwatches = homeSwatches,
            avoidHue = null,
            fallbackColor = 0xFF60A5FA.toInt()
        )
        val homeHue = hueOf(homeColors.primary)
        val awayColors = buildTeamColors(
            validSwatches = awaySwatches,
            avoidHue = homeHue,
            fallbackColor = differentiateHue(homeColors.primary)
        )
        return homeColors to awayColors
    }

    fun extractTeamColors(crestBitmap: Bitmap): TeamGlassColors {
        return extractTeamColorsOrNull(crestBitmap)
            ?: buildTeamColors(emptyList(), avoidHue = null, fallbackColor = 0xFF38BDF8.toInt())
    }

    fun extractTeamColorsOrNull(crestBitmap: Bitmap): TeamGlassColors? {
        val swatches = extractValidSwatches(crestBitmap)
        if (swatches.isEmpty()) return null
        return buildTeamColors(swatches, avoidHue = null, fallbackColor = 0xFF38BDF8.toInt())
    }

    private fun extractValidSwatches(crestBitmap: Bitmap): List<Palette.Swatch> {
        val key = System.identityHashCode(crestBitmap)
        swatchesCache.get(key)?.let { return it }

        val palette = Palette.from(crestBitmap)
            .maximumColorCount(24)
            .clearFilters()
            .generate()

        val prioritySet = linkedSetOf<Palette.Swatch>()
        listOfNotNull(
            palette.vibrantSwatch,
            palette.lightVibrantSwatch,
            palette.darkVibrantSwatch,
            palette.mutedSwatch,
            palette.darkMutedSwatch
        ).forEach { prioritySet.add(it) }
        prioritySet.addAll(palette.swatches)

        val valid = prioritySet.filter { swatch ->
            val hsl = swatch.hsl
            hsl[1] >= 0.20f && hsl[2] in 0.12f..0.88f
        }
        swatchesCache.put(key, valid)
        return valid
    }

    private fun buildTeamColors(
        validSwatches: List<Palette.Swatch>,
        avoidHue: Float?,
        fallbackColor: Int
    ): TeamGlassColors {
        if (validSwatches.isEmpty()) {
            return TeamGlassColors(
                primary = fallbackColor,
                secondary = deriveDeeperShade(fallbackColor),
                pastelTextColor = derivePastelTextColor(fallbackColor)
            )
        }

        val totalPop = validSwatches.sumOf { it.population }.coerceAtLeast(1)

        // Score swatches by chromatic vibrancy + population so distinctive hues (e.g. purple)
        // are not drowned out by dark borders.
        fun score(s: Palette.Swatch): Float {
            val sat = s.hsl[1]
            val lightBonus = if (s.hsl[2] in 0.24f..0.72f) 1.25f else 0.85f
            return s.population * (0.25f + sat * 1.45f) * lightBonus
        }

        val primarySwatch = if (avoidHue != null) {
            val distinctFromHome = validSwatches.filter {
                hueDistance(avoidHue, it.hsl[0]) >= MIN_AWAY_HUE_DISTANCE_DEG
            }
            // Prefer a strong chromatic swatch >= 35° away from Home; otherwise fall back to top swatch
            distinctFromHome
                .filter { it.population >= totalPop * 0.05f || it.hsl[1] >= 0.45f }
                .maxByOrNull(::score)
                ?: distinctFromHome.maxByOrNull(::score)
                ?: validSwatches.maxByOrNull(::score)
        } else {
            validSwatches.maxByOrNull(::score)
        }

        var primaryColor = primarySwatch?.rgb ?: fallbackColor
        if (avoidHue != null && hueDistance(avoidHue, hueOf(primaryColor)) < MIN_AWAY_HUE_DISTANCE_DEG) {
            primaryColor = differentiateHue(primaryColor)
        }

        val primaryHue = hueOf(primaryColor)
        val secondarySwatch = validSwatches
            .filter { candidate ->
                candidate !== primarySwatch &&
                    hueDistance(primaryHue, candidate.hsl[0]) >= 35f &&
                    (avoidHue == null || hueDistance(avoidHue, candidate.hsl[0]) >= 25f) &&
                    (candidate.population >= totalPop * 0.08f ||
                        (primarySwatch != null && candidate.population >= primarySwatch.population * 0.12f))
            }
            .maxByOrNull(::score)

        val secondaryColor = secondarySwatch?.rgb ?: deriveDeeperShade(primaryColor)
        return TeamGlassColors(
            primary = primaryColor,
            secondary = secondaryColor,
            pastelTextColor = derivePastelTextColor(primaryColor)
        )
    }

    fun getOrCreateDualTeamGlassBitmap(home: TeamGlassColors, away: TeamGlassColors): Bitmap {
        val key = "${home.primary}_${home.secondary}_${away.primary}_${away.secondary}"
        dualGlassCache.get(key)?.let { if (!it.isRecycled) return it }

        val w = BG_WIDTH
        val h = BG_HEIGHT
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val clipPath = Path().apply {
            addRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // Left half (Home): anchored on left edge/crest area, fading to 0x00 before midfield (x = 0.50w)
        val homePrimaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.12f,
                h * 0.48f,
                w * 0.38f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(home.primary, 0x66),
                    ColorUtils.setAlphaComponent(home.primary, 0x26),
                    ColorUtils.setAlphaComponent(home.primary, 0x00)
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, homePrimaryPaint)

        val homeSecondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.20f,
                h * 0.88f,
                w * 0.34f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(home.secondary, 0x45),
                    ColorUtils.setAlphaComponent(home.secondary, 0x00)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, homeSecondaryPaint)

        // Right half (Away): mirrored on right edge/crest area, fading to 0x00 before midfield (x = 0.50w)
        val awayPrimaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.88f,
                h * 0.48f,
                w * 0.38f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(away.primary, 0x66),
                    ColorUtils.setAlphaComponent(away.primary, 0x26),
                    ColorUtils.setAlphaComponent(away.primary, 0x00)
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, awayPrimaryPaint)

        val awaySecondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.80f,
                h * 0.88f,
                w * 0.34f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(away.secondary, 0x45),
                    ColorUtils.setAlphaComponent(away.secondary, 0x00)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, awaySecondaryPaint)

        canvas.restore()
        dualGlassCache.put(key, bmp)
        return bmp
    }

    private fun hueOf(color: Int): Float {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        return hsl[0]
    }

    private fun hueDistance(h1: Float, h2: Float): Float {
        val diff = abs(h1 - h2)
        return minOf(diff, 360f - diff)
    }

    private fun differentiateHue(baseColor: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(baseColor, hsl)
        // Shift hue by 150° into a contrasting cool/distinctive tone while preserving glass balance
        hsl[0] = (hsl[0] + 150f) % 360f
        hsl[1] = hsl[1].coerceIn(0.45f, 0.82f)
        hsl[2] = hsl[2].coerceIn(0.40f, 0.62f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun deriveDeeperShade(baseColor: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(baseColor, hsl)
        hsl[2] = (hsl[2] * 0.72f).coerceIn(0.12f, 0.75f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun derivePastelTextColor(baseColor: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(baseColor, hsl)
        hsl[1] = 0.42f
        hsl[2] = 0.92f
        return ColorUtils.HSLToColor(hsl)
    }
}
