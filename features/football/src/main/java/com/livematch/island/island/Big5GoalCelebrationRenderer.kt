package com.livematch.island.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.livematch.island.crests.Big5ClubProfile
import com.livematch.island.crests.Big5ClubRegistry
import com.livematch.island.crests.Big5League
import com.livematch.island.crests.CitySymbolType
import com.livematch.island.crests.ClubGoalTheme
import com.livematch.island.crests.CrestPattern
import com.livematch.island.crests.GoalMotionArchetype
import com.livematch.island.crests.StadiumArchType
import com.livematch.island.model.LiveMatch
import com.livematch.island.model.MatchEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Renderer off-main-thread per la scena gol "Broadcast Premier / Apple Sports" nella pillola HyperIsland.
 *
 * Priorità 1: carica dinamicamente l'asset reale `res/drawable-nodpi/goal_art_<clubId>` (PNG/WebP),
 * renderizzandolo sul lato destro sfumato in trasparenza verso il centro tramite maschera gradiente.
 * Priorità 2: fallback elegante con lo stemma ufficiale della squadra ingrandito a destra (opacità 15-20%).
 */
object Big5GoalCelebrationRenderer {

    private const val FRAME_WIDTH = 560
    private const val FRAME_HEIGHT = 248
    private const val CORNER_RADIUS_PX = 42f
    private const val FRAME_COUNT = 2
    private const val FALLBACK_CREST_WATERMARK_ALPHA = 44 // ~17% (range 15-20%)

    private val frameCache = LruCache<String, List<Bitmap>>(24)
    private val goalArtResCache = ConcurrentHashMap<String, Int>()
    private val leadingMinutePrefixRegex = Regex("""^\s*(\d{1,3}(?:\+\d{1,2})?'?)\s*(?:•|-|–|:)?\s*""")

    fun resolveGoalArtResId(context: Context, club: Big5ClubProfile): Int {
        val normId = club.normalizedClubId
        if (normId.isBlank()) return 0
        val cacheKey = "${context.packageName}|$normId|${club.id}"
        goalArtResCache[cacheKey]?.let { return it }

        val res = context.resources
        val pkg = context.packageName
        var resId = res.getIdentifier("goal_art_$normId", "drawable", pkg)
        if (resId == 0 && club.id.isNotBlank() && club.id != normId && !club.id.startsWith("fallback_")) {
            resId = res.getIdentifier("goal_art_${club.id}", "drawable", pkg)
        }
        goalArtResCache[cacheKey] = resId
        return resId
    }

    /**
     * Formatta una singola riga pulita per marcatore e minuto (es. `36' • Pedri`),
     * evitando duplicazioni tipo `36' • 36' • Pedri`.
     */
    fun formatGoalScorerLine(
        match: LiveMatch,
        clockLabel: String,
        fallbackTeamName: String
    ): String {
        val latest = match.timeline.firstOrNull()
        if (latest != null && (latest.type == MatchEventType.GOAL || latest.type == MatchEventType.PENALTY_SCORED)) {
            val minute = latest.minuteDisplay.trim().ifBlank { clockLabel.trim() }
            var desc = latest.description.trim()
            val leadingMatch = leadingMinutePrefixRegex.find(desc)
            if (leadingMatch != null) {
                val foundMin = leadingMatch.groupValues[1].trimEnd('\'')
                val expectedMin = minute.trimEnd('\'')
                if (foundMin.isNotBlank() && (foundMin == expectedMin || minute.isBlank())) {
                    desc = desc.removeRange(leadingMatch.range).trim()
                }
            }
            val cleanDesc = desc.ifBlank { fallbackTeamName.ifBlank { "Gol" } }
            return if (minute.isNotBlank()) "$minute • $cleanDesc" else cleanDesc
        }

        val summary = match.latestEventSummary().trim()
        if (summary.isNotBlank()) {
            val cleanClock = clockLabel.trim()
            val leadingMatch = leadingMinutePrefixRegex.find(summary)
            if (leadingMatch != null || cleanClock.isBlank() || summary.startsWith(cleanClock)) {
                return summary
            }
            return "$cleanClock • $summary"
        }

        val fallback = fallbackTeamName.ifBlank { "Gol" }
        return if (clockLabel.isNotBlank()) "$clockLabel • $fallback" else fallback
    }

    /**
     * Estrae minuto (es. "5'") e nome marcatore pulito (es. "Pedri") per la pillola Broadcast.
     */
    fun formatScorerMinuteAndName(
        match: LiveMatch,
        clockLabel: String,
        fallbackTeamName: String
    ): Pair<String, String> {
        val raw = formatGoalScorerLine(match, clockLabel, fallbackTeamName)
        val parts = raw.split("•", limit = 2)
        if (parts.size == 2) {
            return parts[0].trim() to parts[1].trim()
        }
        val leadingMatch = leadingMinutePrefixRegex.find(raw)
        if (leadingMatch != null) {
            val min = leadingMatch.groupValues[1].trim().let { if (it.endsWith("'")) it else "$it'" }
            val name = raw.removeRange(leadingMatch.range).trim().ifBlank { fallbackTeamName.ifBlank { "Gol" } }
            return min to name
        }
        val fallbackMin = clockLabel.trim()
        return fallbackMin to raw.trim().ifBlank { fallbackTeamName.ifBlank { "Gol" } }
    }

    fun prewarmGoalFramesAsync(
        context: Context,
        scope: CoroutineScope,
        club: Big5ClubProfile,
        scoringCrest: Bitmap? = null
    ) {
        val appContext = context.applicationContext
        val artResId = resolveGoalArtResId(appContext, club)
        val key = buildCacheKey(club, artResId, scoringCrest)
        synchronized(frameCache) {
            if (frameCache.get(key)?.all { !it.isRecycled } == true) return
        }
        scope.launch(Dispatchers.Default) {
            getOrRenderGoalFrames(appContext, club, scoringCrest)
        }
    }

    fun buildFallbackProfile(
        teamName: String,
        shortCode: String,
        primaryColorHex: String,
        secondaryColorHex: String,
        stadiumHint: String? = null
    ): Big5ClubProfile {
        val cleanName = teamName.ifBlank { "Club" }
        val cleanCode = shortCode.ifBlank { cleanName.take(3).uppercase() }
        val normalized = Big5ClubRegistry.normalizeClubId(cleanName).ifBlank { cleanCode.lowercase() }
        return Big5ClubProfile(
            id = "fallback_$normalized",
            league = Big5League.PREMIER_LEAGUE,
            officialName = cleanName,
            aliases = emptyList(),
            shortCode = cleanCode,
            primaryColorHex = primaryColorHex,
            secondaryColorHex = secondaryColorHex,
            accentColorHex = "#FFF8FAFC",
            crestPattern = CrestPattern.CREST_SHIELD,
            city = "",
            citySymbol = CitySymbolType.SUNBURST,
            citySymbolLabel = "",
            stadiumName = stadiumHint?.takeIf { it.isNotBlank() } ?: "",
            stadiumCapacity = 0,
            stadiumArch = StadiumArchType.MODERN_ARENA,
            goalChantTagline = "GOAL!",
            motionArchetype = GoalMotionArchetype.EMBLEM_SWEEP
        )
    }

    fun getOrRenderGoalFrames(
        context: Context,
        club: Big5ClubProfile,
        scoringCrest: Bitmap? = null
    ): List<Bitmap> {
        val appContext = context.applicationContext
        val artResId = resolveGoalArtResId(appContext, club)
        val key = buildCacheKey(club, artResId, scoringCrest)
        synchronized(frameCache) {
            frameCache.get(key)?.takeIf { frames -> frames.all { !it.isRecycled } }?.let { return it }
        }
        val theme = club.toGoalTheme()
        val goalArtBitmap = if (artResId != 0) decodeGoalArtBitmap(appContext, artResId) else null
        val rendered = List(FRAME_COUNT) { frameIndex ->
            renderFrame(
                theme = theme,
                frameIndex = frameIndex,
                goalArtBitmap = goalArtBitmap,
                scoringCrest = scoringCrest
            )
        }
        synchronized(frameCache) {
            frameCache.put(key, rendered)
        }
        return rendered
    }

    private fun buildCacheKey(
        club: Big5ClubProfile,
        artResId: Int,
        scoringCrest: Bitmap?
    ): String {
        val crestSig = scoringCrest?.takeUnless { it.isRecycled }?.let { "${it.width}x${it.height}_${it.generationId}" } ?: "none"
        return "${club.normalizedClubId}|${club.primaryColorHex}|${club.secondaryColorHex}|${club.accentColorHex}|art=$artResId|crest=$crestSig"
    }

    private fun decodeGoalArtBitmap(context: Context, resId: Int): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            BitmapFactory.decodeResource(context.resources, resId, opts)?.let { return@runCatching it }
            val drawable = ContextCompat.getDrawable(context, resId) ?: return@runCatching null
            val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 320
            val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: FRAME_HEIGHT
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            drawable.setBounds(0, 0, w, h)
            drawable.draw(c)
            bmp
        }.getOrNull()
    }

    private fun renderFrame(
        theme: ClubGoalTheme,
        frameIndex: Int,
        goalArtBitmap: Bitmap?,
        scoringCrest: Bitmap?
    ): Bitmap {
        val bmp = Bitmap.createBitmap(FRAME_WIDTH, FRAME_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val primary = runCatching { Color.parseColor(theme.primaryColorHex) }.getOrDefault(0xFF1E3A8A.toInt())
        val secondary = runCatching { Color.parseColor(theme.secondaryColorHex) }.getOrDefault(0xFF0F172A.toInt())
        val accent = runCatching { Color.parseColor(theme.accentColorHex) }.getOrDefault(Color.WHITE)
        val isImpactFrame = frameIndex == 0

        val rect = RectF(0f, 0f, FRAME_WIDTH.toFloat(), FRAME_HEIGHT.toFloat())
        val clipPath = Path().apply {
            addRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        if (isImpactFrame) {
            // Frame 0 (Impatto): sfondo acceso nei colori del club (135°)
            val hslPrimary = FloatArray(3)
            ColorUtils.colorToHSL(primary, hslPrimary)
            hslPrimary[2] = hslPrimary[2].coerceIn(0.42f, 0.58f)
            val vibrantPrimary = ColorUtils.HSLToColor(hslPrimary)

            val hslSec = FloatArray(3)
            ColorUtils.colorToHSL(secondary, hslSec)
            hslSec[2] = hslSec[2].coerceIn(0.24f, 0.40f)
            val vibrantSecondary = ColorUtils.HSLToColor(hslSec)

            val impactBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, FRAME_WIDTH.toFloat(), FRAME_HEIGHT.toFloat(),
                    intArrayOf(vibrantPrimary, accent, vibrantSecondary),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, impactBgPaint)
            // Scurimento leggero ai bordi per leggibilità testo bianco/oro
            val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    FRAME_WIDTH * 0.5f, FRAME_HEIGHT * 0.5f, FRAME_WIDTH * 0.65f,
                    intArrayOf(0x1A070A12, 0x80070A12.toInt()),
                    floatArrayOf(0.2f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, vignettePaint)
            drawBroadcastLightBeams(canvas)
        } else {
            // Frame 1 (Hero Completo Backdrop Cinematografico Full-Bleed):
            // Base scura traslucida #D607090F (~84%) per preservare blur e bordo nativo HyperOS 4
            canvas.drawColor(0xD607090F.toInt())

            // Artwork Club full-bleed (x = 22%..102%, 100% altezza, alpha = 205)
            if (goalArtBitmap != null && !goalArtBitmap.isRecycled) {
                drawRightGoalArtWithMask(canvas, goalArtBitmap)
            } else if (scoringCrest != null && !scoringCrest.isRecycled) {
                drawRightCrestWatermark(canvas, scoringCrest, accent, frameIndex)
            }

            // Gradiente di integrazione orizzontale a 4 stop nei colori scuri del club (max 22% luminosità)
            val hslPrimary = FloatArray(3)
            ColorUtils.colorToHSL(primary, hslPrimary)
            hslPrimary[2] = hslPrimary[2].coerceAtMost(0.22f)
            val darkClub = ColorUtils.blendARGB(0xFF07090F.toInt(), ColorUtils.HSLToColor(hslPrimary), 0.78f)
            val integrationPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, FRAME_WIDTH.toFloat(), 0f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(darkClub, 0xEB), // 0.00 -> 92%
                        ColorUtils.setAlphaComponent(darkClub, 0xEB), // 0.36 -> 92%
                        ColorUtils.setAlphaComponent(darkClub, 0x85), // 0.52 -> 52%
                        ColorUtils.setAlphaComponent(darkClub, 0x24), // 0.68 -> 14%
                        ColorUtils.setAlphaComponent(darkClub, 0x0A)  // 1.00 -> 4%
                    ),
                    floatArrayOf(0f, 0.36f, 0.52f, 0.68f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, integrationPaint)

            // Nebbia / Fumo Atmosferico Simmetrico (top e bottom) con base ossidiana + 25% primary scurito
            val mistColor = ColorUtils.blendARGB(0xFF07090F.toInt(), darkClub, 0.25f)

            // Nebbia Superiore (y = 0 -> 22% altezza)
            val topMistEnd = FRAME_HEIGHT * 0.22f
            val topMistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f,
                    0f, topMistEnd,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(mistColor, 158), // 62%
                        ColorUtils.setAlphaComponent(mistColor, 77),  // 30%
                        ColorUtils.setAlphaComponent(mistColor, 23),  // 9%
                        ColorUtils.setAlphaComponent(mistColor, 0)    // 0%
                    ),
                    floatArrayOf(0f, 0.35f, 0.70f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, FRAME_WIDTH.toFloat(), topMistEnd, topMistPaint)

            // Nebbia Inferiore (y = 100% -> 78% altezza)
            val bottomMistStart = FRAME_HEIGHT * 0.78f
            val bottomMistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, FRAME_HEIGHT.toFloat(),
                    0f, bottomMistStart,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(mistColor, 163), // 64%
                        ColorUtils.setAlphaComponent(mistColor, 82),  // 32%
                        ColorUtils.setAlphaComponent(mistColor, 26),  // 10%
                        ColorUtils.setAlphaComponent(mistColor, 0)    // 0%
                    ),
                    floatArrayOf(0f, 0.35f, 0.70f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, bottomMistStart, FRAME_WIDTH.toFloat(), FRAME_HEIGHT.toFloat(), bottomMistPaint)

            // Sottilissimo riflesso speculare sul bordo superiore (1.5px, trasparente -> #24FFFFFF -> trasparente)
            val topGlintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, FRAME_WIDTH.toFloat(), 0f,
                    intArrayOf(0x00FFFFFF, 0x24FFFFFF, 0x00FFFFFF),
                    floatArrayOf(0.05f, 0.36f, 0.92f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, FRAME_WIDTH.toFloat(), 1.5f, topGlintPaint)
        }

        canvas.restore()
        return bmp
    }

    private fun drawGiantGoalWatermark(canvas: Canvas) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x0AFFFFFF // 4% bianco
            textSize = 184f // ~96sp @ 2x
            typeface = Typeface.create("sans-serif-black", Typeface.ITALIC)
            letterSpacing = 0.04f
        }
        canvas.save()
        canvas.rotate(-8f, FRAME_WIDTH * 0.28f, FRAME_HEIGHT * 0.56f)
        canvas.drawText("GOAL", -18f, FRAME_HEIGHT * 0.78f, textPaint)
        canvas.restore()
    }

    private fun drawBroadcastLightBeams(canvas: Canvas) {
        val tan25 = tan(Math.toRadians(25.0)).toFloat()
        val slant = FRAME_HEIGHT * tan25
        val beams = listOf(
            FRAME_WIDTH * 0.22f to 78f,
            FRAME_WIDTH * 0.56f to 64f
        )
        for ((centerX, beamWidth) in beams) {
            val beamPath = Path().apply {
                moveTo(centerX - beamWidth * 0.5f + slant, 0f)
                lineTo(centerX + beamWidth * 0.5f + slant, 0f)
                lineTo(centerX + beamWidth * 0.5f - slant, FRAME_HEIGHT.toFloat())
                lineTo(centerX - beamWidth * 0.5f - slant, FRAME_HEIGHT.toFloat())
                close()
            }
            val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    centerX - beamWidth * 0.5f, 0f,
                    centerX + beamWidth * 0.5f, 0f,
                    intArrayOf(
                        0x00FFFFFF,
                        0x17FFFFFF, // 9% bianco
                        0x17FFFFFF,
                        0x00FFFFFF
                    ),
                    floatArrayOf(0f, 0.35f, 0.65f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(beamPath, beamPaint)
        }
    }

    private fun trimTransparentBorders(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 2 || h <= 2) return bitmap
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var top = 0
        var bottom = h - 1
        var left = 0
        var right = w - 1

        loopTop@ while (top <= bottom) {
            val rowOffset = top * w
            for (x in 0 until w) {
                if (((pixels[rowOffset + x] ushr 24) and 0xFF) >= 10) break@loopTop
            }
            top++
        }
        loopBottom@ while (bottom >= top) {
            val rowOffset = bottom * w
            for (x in 0 until w) {
                if (((pixels[rowOffset + x] ushr 24) and 0xFF) >= 10) break@loopBottom
            }
            bottom--
        }
        loopLeft@ while (left <= right) {
            for (y in top..bottom) {
                if (((pixels[y * w + left] ushr 24) and 0xFF) >= 10) break@loopLeft
            }
            left++
        }
        loopRight@ while (right >= left) {
            for (y in top..bottom) {
                if (((pixels[y * w + right] ushr 24) and 0xFF) >= 10) break@loopRight
            }
            right--
        }

        val trimW = right - left + 1
        val trimH = bottom - top + 1
        if (trimW <= 0 || trimH <= 0 || (left == 0 && top == 0 && trimW == w && trimH == h)) {
            return bitmap
        }
        return Bitmap.createBitmap(bitmap, left, top, trimW, trimH)
    }

    private fun isRectangularOpaqueArtwork(artBitmap: Bitmap): Boolean {
        val w = artBitmap.width
        val h = artBitmap.height
        if (w <= 2 || h <= 2) return false
        var alphaSum = 0L
        var samples = 0
        val stepX = (w / 12).coerceAtLeast(1)
        val stepY = (h / 12).coerceAtLeast(1)
        var x = 0
        while (x < w) {
            alphaSum += (artBitmap.getPixel(x, 0) ushr 24) and 0xFF
            samples++
            x += stepX
        }
        var y = 0
        while (y < h) {
            alphaSum += (artBitmap.getPixel(w - 1, y) ushr 24) and 0xFF
            samples++
            y += stepY
        }
        return samples > 0 && (alphaSum / samples) > 180L
    }

    private fun drawRightGoalArtWithMask(
        canvas: Canvas,
        artBitmap: Bitmap
    ) {
        val trimmed = trimTransparentBorders(artBitmap)
        val isOpaqueRect = isRectangularOpaqueArtwork(trimmed)

        val leftBound = FRAME_WIDTH * 0.26f
        val rightBound = FRAME_WIDTH.toFloat()
        val dstW = (rightBound - leftBound).coerceAtLeast(1f)
        val dstH = FRAME_HEIGHT.toFloat().coerceAtLeast(1f)

        val scale = if (isOpaqueRect) {
            kotlin.math.max(dstW / trimmed.width.coerceAtLeast(1), dstH / trimmed.height.coerceAtLeast(1))
        } else {
            kotlin.math.max(dstW / trimmed.width.coerceAtLeast(1), dstH / trimmed.height.coerceAtLeast(1))
        }
        val drawW = (trimmed.width * scale).coerceAtLeast(1f)
        val drawH = (trimmed.height * scale).coerceAtLeast(1f)
        val drawLeft = rightBound - drawW
        val drawTop = if (isOpaqueRect) 0f else (FRAME_HEIGHT - drawH)

        val maskedW = drawW.toInt().coerceAtLeast(1)
        val maskedH = drawH.toInt().coerceAtLeast(1)
        val maskedBitmap = Bitmap.createBitmap(maskedW, maskedH, Bitmap.Config.ARGB_8888)
        val maskCanvas = Canvas(maskedBitmap)

        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        maskCanvas.drawBitmap(
            trimmed,
            Rect(0, 0, trimmed.width, trimmed.height),
            RectF(0f, 0f, maskedW.toFloat(), maskedH.toFloat()),
            artPaint
        )

        // 1. Bordo sinistro: fade morbido 0% -> 34%
        val leftFadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, 0f, maskedW * 0.34f, 0f,
                intArrayOf(0x00000000, 0xFF000000.toInt()),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        maskCanvas.drawRect(0f, 0f, maskedW.toFloat(), maskedH.toFloat(), leftFadePaint)

        // 2. Bordo inferiore: fade morbido ultimi 16% di altezza
        val bottomFadePx = (maskedH * 0.16f).coerceAtLeast(1f)
        val bottomFadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, maskedH - bottomFadePx, 0f, maskedH.toFloat(),
                intArrayOf(0xFF000000.toInt(), 0x00000000),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        maskCanvas.drawRect(0f, maskedH - bottomFadePx, maskedW.toFloat(), maskedH.toFloat(), bottomFadePaint)

        // 3. Bordo superiore: fade simmetrico 8% (o 22% se artwork rettangolare opaco)
        val topFadePct = if (isOpaqueRect) 0.22f else 0.08f
        val topFadePx = (maskedH * topFadePct).coerceAtLeast(1f)
        val topFadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, 0f, 0f, topFadePx,
                intArrayOf(0x00000000, 0xFF000000.toInt()),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        maskCanvas.drawRect(0f, 0f, maskedW.toFloat(), topFadePx, topFadePaint)

        // 4. Auto-feather bordo destro (10%) per artwork rettangolari opachi (es. Napoli cielo azzurro)
        if (isOpaqueRect) {
            val rightFadePx = (maskedW * 0.10f).coerceAtLeast(1f)
            val rightFadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(
                    maskedW - rightFadePx, 0f, maskedW.toFloat(), 0f,
                    intArrayOf(0xFF000000.toInt(), 0x00000000),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            maskCanvas.drawRect(maskedW - rightFadePx, 0f, maskedW.toFloat(), maskedH.toFloat(), rightFadePaint)
        }

        val compPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 235 // ~92%
        }
        canvas.drawBitmap(maskedBitmap, drawLeft, drawTop, compPaint)
        maskedBitmap.recycle()
        if (trimmed !== artBitmap) {
            trimmed.recycle()
        }
    }

    private fun drawRightCrestWatermark(
        canvas: Canvas,
        crestBitmap: Bitmap,
        accent: Int,
        frameIndex: Int
    ) {
        val glowAlpha = if (frameIndex == 0) 82 else 52
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                FRAME_WIDTH * 0.84f, FRAME_HEIGHT * 0.50f, 150f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(accent, glowAlpha),
                    ColorUtils.setAlphaComponent(accent, 0)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(FRAME_WIDTH * 0.84f, FRAME_HEIGHT * 0.50f, 150f, glow)

        val size = FRAME_HEIGHT * 1.25f
        val cx = FRAME_WIDTH * 0.78f
        val cy = FRAME_HEIGHT * 0.50f
        val dest = RectF(cx - size * 0.5f, cy - size * 0.5f, cx + size * 0.5f, cy + size * 0.5f)
        val watermarkAlpha = if (frameIndex == 0) 44 else 36 // ~14%
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = watermarkAlpha
        }
        canvas.save()
        canvas.rotate(-8f, cx, cy)
        canvas.drawBitmap(
            crestBitmap,
            Rect(0, 0, crestBitmap.width, crestBitmap.height),
            dest,
            paint
        )
        canvas.restore()
    }

    private fun drawBroadcastLightSweep(canvas: Canvas, frameIndex: Int) {
        val progress = if (frameIndex == 0) 0.32f else 0.68f
        val centerX = -60f + progress * (FRAME_WIDTH + 120f)
        val sweepWidth = 96f
        val slant = 100f // ~22 gradi su 248px di altezza

        val sweepPath = Path().apply {
            moveTo(centerX - sweepWidth * 0.5f + slant, 0f)
            lineTo(centerX + sweepWidth * 0.5f + slant, 0f)
            lineTo(centerX + sweepWidth * 0.5f - slant, FRAME_HEIGHT.toFloat())
            lineTo(centerX - sweepWidth * 0.5f - slant, FRAME_HEIGHT.toFloat())
            close()
        }
        val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                centerX - sweepWidth * 0.5f, 0f,
                centerX + sweepWidth * 0.5f, 0f,
                intArrayOf(
                    0x00FFFFFF,
                    0x1AFFFFFF,
                    0x1AFFFFFF,
                    0x00FFFFFF
                ),
                floatArrayOf(0f, 0.35f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(sweepPath, sweepPaint)
    }

    fun createBroadcastBarBitmap(accentColor: Int): Bitmap {
        val w = 14
        val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(accentColor, 90)
        }
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 7f, 7f, glowPaint)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
        }
        canvas.drawRoundRect(RectF(3f, 3f, w - 3f, h - 3f), 4f, 4f, barPaint)
        return bmp
    }
}
