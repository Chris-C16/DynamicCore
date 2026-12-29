package com.bitchord.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.min

class AutoLyricsCanvasRenderer(
    context: Context,
    private val bitmapPool: LyricsBitmapPool = LyricsBitmapPool.shared,
    private val onFontReady: () -> Unit
) {
    private val context: Context = context.applicationContext

    companion object {
        private const val BASE_SIZE = 360f
        private const val BADGE_TEXT = "LIVE LYRICS"
        private const val COMFORTAA_VAR_URL =
            "https://raw.githubusercontent.com/google/fonts/main/ofl/comfortaa/Comfortaa%5Bwght%5D.ttf"
        private const val COMFORTAA_FALLBACK_URL =
            "https://fonts.gstatic.com/s/comfortaa/v47/1Pt_g8LJRfWJmhDAuUsSQamb1W0lwk4S4Y_LPrQVIT9c2c8.ttf"

        private data class LayoutTier(
            val currSize: Float,
            val adjSize: Float,
            val next2Size: Float,
            val includePrev: Boolean,
            val includeNext1: Boolean,
            val includeNext2: Boolean
        )

        private val LAYOUT_TIERS = listOf(
            LayoutTier(21.5f, 15.5f, 14.0f, includePrev = true, includeNext1 = true, includeNext2 = true),
            LayoutTier(19.0f, 14.0f, 12.8f, includePrev = true, includeNext1 = true, includeNext2 = true),
            LayoutTier(17.0f, 12.8f, 11.8f, includePrev = true, includeNext1 = true, includeNext2 = true),
            LayoutTier(18.5f, 13.8f, 12.5f, includePrev = true, includeNext1 = true, includeNext2 = false),
            LayoutTier(17.5f, 13.5f, 12.0f, includePrev = false, includeNext1 = true, includeNext2 = false),
            LayoutTier(16.0f, 12.5f, 11.5f, includePrev = false, includeNext1 = false, includeNext2 = false)
        )
    }

    private data class LineSpec(
        val text: String,
        val textSize: Float,
        val color: Int,
        val isCurrent: Boolean,
        val hasIndicator: Boolean = false
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    @Volatile
    private var comfortaaRegular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    @Volatile
    private var comfortaaBold: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)

    private var cachedCoverRef: Bitmap? = null
    private var cachedAccent: Int = 0
    private var cachedSizePx: Int = 0
    private var cachedDarkMode: Boolean = true
    private var cachedBackground: Bitmap? = null

    init {
        loadOrDownloadComfortaa()
    }

    private fun loadOrDownloadComfortaa() {
        val fontDir = File(context.filesDir, "fonts")
        val fontFile = File(fontDir, "Comfortaa.ttf")

        if (fontFile.exists() && fontFile.length() > 10_000L) {
            applyFontFile(fontFile)
            return
        }

        thread(name = "ComfortaaFontLoader", isDaemon = true) {
            try {
                if (!fontDir.exists()) fontDir.mkdirs()
                val tmpFile = File(fontDir, "Comfortaa.ttf.tmp")
                val downloaded = downloadToFile(COMFORTAA_VAR_URL, tmpFile) ||
                    downloadToFile(COMFORTAA_FALLBACK_URL, tmpFile)
                if (downloaded && tmpFile.length() > 10_000L) {
                    if (fontFile.exists()) fontFile.delete()
                    if (tmpFile.renameTo(fontFile) && applyFontFile(fontFile)) {
                        mainHandler.post { onFontReady() }
                    }
                } else {
                    tmpFile.delete()
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun downloadToFile(urlStr: String, target: File): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) {
                return false
            }
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun applyFontFile(file: File): Boolean {
        return try {
            val regular = Typeface.Builder(file)
                .setFontVariationSettings("'wght' 600")
                .build()
            val bold = Typeface.Builder(file)
                .setFontVariationSettings("'wght' 700")
                .build()
            if (regular != null && bold != null) {
                comfortaaRegular = regular
                comfortaaBold = bold
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            try {
                val fallback = Typeface.createFromFile(file)
                comfortaaRegular = fallback
                comfortaaBold = Typeface.create(fallback, Typeface.BOLD)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    @Synchronized
    fun clearCache() {
        mainHandler.removeCallbacksAndMessages(null)
        cachedCoverRef = null
        cachedAccent = 0
        cachedSizePx = 0
        cachedBackground = null
    }

    @Synchronized
    fun render(
        state: AutoLyricsState,
        targetSizePx: Int = AutoLyricsAutoPolicy.DEFAULT_ART_SIZE_PX,
        isDarkMode: Boolean = true
    ): Bitmap {
        val insets = AutoLyricsAutoPolicy.computeSquareSafeInsets(targetSizePx)
        val sizePx = insets.sizePx
        val scale = sizePx / BASE_SIZE
        val accentColor = boostAccentForCar(state.palette.accent.toArgb())
        val theme = AutoLyricsAutoPolicy.resolveThemeSpec(isDarkMode, accentColor)
        val bg = getOrCreateBackground(state.cover, accentColor, sizePx, theme)
        // Fresh unaliased ARGB_8888 output safe for ContentProvider / RemoteViews consumption
        val output = bitmapPool.acquireFreshOrPooled(sizePx, sizePx, allowPoolReuse = false)
        val canvas = Canvas(output)
        canvas.drawBitmap(bg, 0f, 0f, null)

        // Compact LIVE LYRICS pill badge at top of safe area
        val badgeBottomY = drawLiveLyricsBadge(canvas, insets, scale, theme)
        val lyricsTopY = badgeBottomY + 12f * scale
        val lyricsBottomY = sizePx - insets.bottomMargin
        val lyricsSafeHeight = (lyricsBottomY - lyricsTopY).coerceAtLeast(1f)

        val usableWidth = insets.usableWidth
        val rawCurr = AutoLyricsAutoPolicy.cleanActiveLineText(state.curr)
        val hasActiveIndicator = rawCurr.isNotEmpty()
        val currText = when {
            hasActiveIndicator -> rawCurr
            !state.isPlaying -> "In pausa"
            else -> "• • •"
        }

        val regularFont = comfortaaRegular
        val boldFont = comfortaaBold
        val lineGap = 10f * scale
        val indicatorSlotPx = (14f * scale).toInt().coerceAtLeast(1)

        fun buildSpecs(tier: LayoutTier): List<LineSpec> {
            val list = ArrayList<LineSpec>(4)
            if (tier.includePrev && state.prev1.isNotBlank()) {
                list.add(LineSpec(state.prev1.trim(), tier.adjSize * scale, theme.secondaryTextColor, false))
            }
            list.add(
                LineSpec(
                    text = currText,
                    textSize = tier.currSize * scale,
                    color = theme.primaryTextColor,
                    isCurrent = true,
                    hasIndicator = hasActiveIndicator
                )
            )
            if (tier.includeNext1 && state.next1.isNotBlank()) {
                list.add(LineSpec(state.next1.trim(), tier.adjSize * scale, theme.secondaryTextColor, false))
            }
            if (tier.includeNext2 && state.next2.isNotBlank()) {
                list.add(LineSpec(state.next2.trim(), tier.next2Size * scale, theme.tertiaryTextColor, false))
            }
            return list
        }

        fun makeLayouts(specs: List<LineSpec>): List<Pair<LineSpec, StaticLayout>> {
            return specs.map { spec ->
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = spec.textSize
                    color = spec.color
                    typeface = if (spec.isCurrent) boldFont else regularFont
                    if (spec.isCurrent) {
                        setShadowLayer(7f * scale, 0f, 2f * scale, theme.primaryShadowColor)
                    } else {
                        setShadowLayer(3.5f * scale, 0f, 1f * scale, theme.secondaryShadowColor)
                    }
                }
                val layoutWidth = if (spec.hasIndicator) {
                    (usableWidth - indicatorSlotPx).coerceAtLeast(1)
                } else {
                    usableWidth
                }
                val staticLayout = StaticLayout.Builder
                    .obtain(spec.text, 0, spec.text.length, paint, layoutWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
                    .setIncludePad(false)
                    .setMaxLines(if (spec.isCurrent) 3 else 2)
                    .setLineSpacing(0f, 1.08f)
                    .build()
                spec to staticLayout
            }
        }

        fun totalHeight(layouts: List<Pair<LineSpec, StaticLayout>>): Float {
            var total = 0f
            for (i in layouts.indices) {
                total += layouts[i].second.height
                if (i < layouts.lastIndex) total += lineGap
            }
            return total
        }

        fun fitsCleanly(layouts: List<Pair<LineSpec, StaticLayout>>, maxHeight: Float): Boolean {
            if (totalHeight(layouts) > maxHeight) return false
            for ((spec, layout) in layouts) {
                val maxLineWidth = if (spec.hasIndicator) usableWidth - indicatorSlotPx else usableWidth
                for (line in 0 until layout.lineCount) {
                    if (layout.getLineWidth(line) > maxLineWidth + 1f) return false
                }
            }
            return true
        }

        var chosenLayouts: List<Pair<LineSpec, StaticLayout>>? = null
        for (tier in LAYOUT_TIERS) {
            val candidate = makeLayouts(buildSpecs(tier))
            chosenLayouts = candidate
            if (fitsCleanly(candidate, lyricsSafeHeight)) {
                break
            }
        }

        val layouts = chosenLayouts ?: return output
        val blockHeight = totalHeight(layouts)
        var y = lyricsTopY + ((lyricsSafeHeight - blockHeight) / 2f).coerceAtLeast(0f)

        val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.primaryTextColor
            style = Paint.Style.FILL
        }

        for (i in layouts.indices) {
            val (spec, layout) = layouts[i]
            val textLeft = if (spec.hasIndicator) {
                drawActivePlayTriangle(
                    canvas = canvas,
                    leftX = insets.horizontalMargin,
                    firstLineTopY = y + layout.getLineTop(0),
                    firstLineBottomY = y + layout.getLineBottom(0),
                    scale = scale,
                    paint = indicatorPaint
                )
                insets.horizontalMargin + indicatorSlotPx
            } else {
                insets.horizontalMargin
            }
            canvas.save()
            canvas.translate(textLeft, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height
            if (i < layouts.lastIndex) {
                y += lineGap
            }
        }

        return output
    }

    private fun drawActivePlayTriangle(
        canvas: Canvas,
        leftX: Float,
        firstLineTopY: Float,
        firstLineBottomY: Float,
        scale: Float,
        paint: Paint
    ) {
        val centerY = (firstLineTopY + firstLineBottomY) / 2f
        val triH = 9.5f * scale
        val triW = 8.2f * scale
        val path = Path().apply {
            moveTo(leftX, centerY - triH / 2f)
            lineTo(leftX + triW, centerY)
            lineTo(leftX, centerY + triH / 2f)
            close()
        }
        canvas.drawPath(path, paint)
    }

    private fun drawLiveLyricsBadge(
        canvas: Canvas,
        insets: AutoLyricsAutoPolicy.SquareSafeInsets,
        scale: Float,
        theme: AutoLyricsAutoPolicy.ThemeSpec
    ): Float {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.5f * scale
            color = theme.badgeTextColor
            typeface = comfortaaBold
            letterSpacing = 0.08f
        }
        val textWidth = textPaint.measureText(BADGE_TEXT)
        val fm = textPaint.fontMetrics
        val textHeight = fm.descent - fm.ascent
        val padH = 9f * scale
        val padV = 4.5f * scale
        val pillWidth = textWidth + padH * 2f
        val pillHeight = textHeight + padV * 2f
        val left = insets.horizontalMargin
        val top = insets.topMargin
        val rect = RectF(left, top, left + pillWidth, top + pillHeight)
        val radius = pillHeight / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.badgeBgColor
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.badgeBorderColor
            style = Paint.Style.STROKE
            strokeWidth = 1f * scale
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        val baseline = top + padV - fm.ascent
        canvas.drawText(BADGE_TEXT, left + padH, baseline, textPaint)
        return rect.bottom
    }

    fun createCompactFallbackBitmap(
        fullArt: Bitmap,
        fallbackSizePx: Int = AutoLyricsAutoPolicy.FALLBACK_INLINE_ART_SIZE_PX
    ): Bitmap {
        if (fullArt.width <= fallbackSizePx && fullArt.height <= fallbackSizePx) {
            return fullArt
        }
        val scaled = bitmapPool.acquireFreshOrPooled(
            fallbackSizePx,
            fallbackSizePx,
            allowPoolReuse = false
        )
        Canvas(scaled).drawBitmap(
            fullArt,
            null,
            RectF(0f, 0f, fallbackSizePx.toFloat(), fallbackSizePx.toFloat()),
            imgPaint
        )
        return scaled
    }

    private fun getOrCreateBackground(
        cover: Bitmap?,
        accentColor: Int,
        sizePx: Int,
        theme: AutoLyricsAutoPolicy.ThemeSpec
    ): Bitmap {
        val existing = cachedBackground
        if (
            existing != null &&
            cachedCoverRef === cover &&
            cachedAccent == accentColor &&
            cachedSizePx == sizePx &&
            cachedDarkMode == theme.isDarkMode
        ) {
            return existing
        }

        val bmp = bitmapPool.acquireFreshOrPooled(sizePx, sizePx, allowPoolReuse = false)
        val canvas = Canvas(bmp)
        val sizeF = sizePx.toFloat()
        val fullDstRect = RectF(0f, 0f, sizeF, sizeF)

        val extracted = AlbumPaletteExtractor.extract(cover)

        if (theme.isDarkMode) {
            val primaryColor = extracted?.bgColor1 ?: theme.bgTopColor
            val secondaryColor = extracted?.bgColor2 ?: theme.bgMidColor

            val baseGradient = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    sizeF,
                    sizeF,
                    intArrayOf(
                        blendTowardsDark(primaryColor, 0.35f),
                        blendTowardsDark(secondaryColor, 0.56f),
                        theme.bgBottomColor
                    ),
                    floatArrayOf(0f, 0.56f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(fullDstRect, baseGradient)

            val radialBloom = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    sizeF * 0.24f,
                    sizeF * 0.20f,
                    sizeF * 0.85f,
                    intArrayOf(
                        Color.argb(138, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                        Color.argb(48, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(fullDstRect, radialBloom)
        } else {
            val bgGradient = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    sizeF,
                    sizeF,
                    intArrayOf(theme.bgTopColor, theme.bgMidColor, theme.bgBottomColor),
                    floatArrayOf(0f, 0.56f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(fullDstRect, bgGradient)
        }

        if (cover != null && !cover.isRecycled && cover.width > 0 && cover.height > 0) {
            val minDim = min(cover.width, cover.height)
            val left = (cover.width - minDim) / 2
            val top = (cover.height - minDim) / 2
            val srcRect = Rect(left, top, left + minDim, top + minDim)
            val tiny = bitmapPool.acquire(44, 44)
            val blurred = bitmapPool.acquire(22, 22)
            try {
                Canvas(tiny).drawBitmap(cover, srcRect, RectF(0f, 0f, 44f, 44f), imgPaint)
                Canvas(blurred).drawBitmap(tiny, null, RectF(0f, 0f, 22f, 22f), imgPaint)
                val coverOverlayPaint = Paint(imgPaint).apply {
                    alpha = if (theme.isDarkMode) 115 else 68
                }
                canvas.drawBitmap(blurred, null, fullDstRect, coverOverlayPaint)
            } finally {
                bitmapPool.release(tiny)
                bitmapPool.release(blurred)
            }

            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    sizeF,
                    intArrayOf(
                        theme.coverScrimTop,
                        theme.coverScrimMid,
                        theme.coverScrimBottom
                    ),
                    floatArrayOf(0f, 0.65f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(fullDstRect, scrimPaint)
        }

        cachedCoverRef = cover
        cachedAccent = accentColor
        cachedSizePx = sizePx
        cachedDarkMode = theme.isDarkMode
        cachedBackground = bmp
        return bmp
    }

    private fun blendTowardsDark(color: Int, darkWeight: Float): Int {
        val keep = (1f - darkWeight).coerceIn(0f, 1f)
        val r = (Color.red(color) * keep + 10f * darkWeight).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * keep + 11f * darkWeight).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * keep + 16f * darkWeight).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun boostAccentForCar(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        if (hsv[1] < 0.16f) {
            return Color.rgb(165, 220, 255)
        }
        hsv[2] = hsv[2].coerceAtLeast(0.96f)
        hsv[1] = hsv[1].coerceIn(0.36f, 0.78f)
        return Color.HSVToColor(255, hsv)
    }
}
