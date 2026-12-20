package com.dynamiccore.weather.ui.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import com.dynamiccore.weather.data.weather.WeatherCodeMapper
import com.dynamiccore.weather.data.weather.WeatherConditionCategory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object WeatherGlassRenderer {

    private const val MESH_ALPHA = 98 // ~38% (98 / 255)
    private const val CACHE_MAX_ENTRIES = 24

    private val bitmapCache = object : LruCache<String, Bitmap>(CACHE_MAX_ENTRIES) {}

    private data class MeshSpot(
        val cxFraction: Float,
        val cyFraction: Float,
        val radiusFraction: Float,
        val color: Int
    )

    fun renderMeshBackground(
        weatherCode: Int,
        isNight: Boolean = WeatherCodeMapper.isNightNow(),
        width: Int = 640,
        height: Int = 360
    ): Bitmap {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val cacheKey = "mesh_${weatherCode}_${isNight}_${safeW}x${safeH}"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)

        val rect = RectF(0f, 0f, safeW.toFloat(), safeH.toFloat())
        val cornerRadiusPx = 27f
        val clipPath = Path().apply {
            addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val colors = meshPaletteFor(weatherCode, isNight)
        val spots = listOf(
            MeshSpot(0.16f, 0.22f, 0.62f, colors[0]),
            MeshSpot(0.84f, 0.18f, 0.58f, colors[1]),
            MeshSpot(0.50f, 0.52f, 0.66f, colors[2]),
            MeshSpot(0.20f, 0.86f, 0.55f, colors[3]),
            MeshSpot(0.82f, 0.84f, 0.60f, colors[4])
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val maxDim = maxOf(safeW, safeH).toFloat()

        for (spot in spots) {
            val cx = safeW * spot.cxFraction
            val cy = safeH * spot.cyFraction
            val radius = (maxDim * spot.radiusFraction).coerceAtLeast(1f)
            val centerColor = withAlpha(spot.color, MESH_ALPHA)
            val midColor = withAlpha(spot.color, MESH_ALPHA / 2)
            val edgeColor = withAlpha(spot.color, 0)

            paint.shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(centerColor, midColor, edgeColor),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, paint)
        }

        // Subtle top glass specular highlight (keeps overall glass alpha translucent for HyperOS 4 live blur)
        paint.shader = RadialGradient(
            safeW * 0.5f,
            0f,
            safeW * 0.75f,
            intArrayOf(Color.argb(24, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, safeW.toFloat(), safeH * 0.45f, paint)
        canvas.restore()

        bitmapCache.put(cacheKey, bitmap)
        return bitmap
    }

    fun renderSwitchArrowsGlyph(
        sizePx: Int = 48,
        color: Int = Color.WHITE
    ): Bitmap {
        val safeSize = sizePx.coerceAtLeast(16)
        val cacheKey = "switch_${safeSize}_${color}"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val bitmap = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = safeSize.toFloat()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = (s * 0.085f).coerceAtLeast(1.8f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // Top arrow pointing right: --->
        val topY = s * 0.34f
        val leftX = s * 0.20f
        val rightX = s * 0.80f
        val head = s * 0.16f

        val topPath = Path().apply {
            moveTo(leftX, topY)
            lineTo(rightX, topY)
            moveTo(rightX - head, topY - head * 0.75f)
            lineTo(rightX, topY)
            lineTo(rightX - head, topY + head * 0.75f)
        }
        canvas.drawPath(topPath, paint)

        // Bottom arrow pointing left: <---
        val botY = s * 0.66f
        val botPath = Path().apply {
            moveTo(rightX, botY)
            lineTo(leftX, botY)
            moveTo(leftX + head, botY - head * 0.75f)
            lineTo(leftX, botY)
            lineTo(leftX + head, botY + head * 0.75f)
        }
        canvas.drawPath(botPath, paint)

        bitmapCache.put(cacheKey, bitmap)
        return bitmap
    }

    fun renderWeatherGlyph(
        weatherCode: Int,
        isNight: Boolean = WeatherCodeMapper.isNightNow(),
        sizePx: Int = 96
    ): Bitmap {
        val safeSize = sizePx.coerceAtLeast(16)
        val cacheKey = "glyph_${weatherCode}_${isNight}_${safeSize}"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val bitmap = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = safeSize.toFloat()

        when {
            weatherCode == 0 || weatherCode == 1 -> {
                if (isNight) {
                    drawCrescentMoon(canvas, s * 0.50f, s * 0.50f, s * 0.27f)
                } else {
                    drawSun(canvas, s * 0.50f, s * 0.50f, s * 0.23f)
                }
            }
            weatherCode == 2 -> {
                if (isNight) {
                    drawCrescentMoon(canvas, s * 0.70f, s * 0.28f, s * 0.19f)
                } else {
                    drawSun(canvas, s * 0.68f, s * 0.30f, s * 0.19f)
                }
                drawCloud(canvas, s * 0.08f, s * 0.42f, s * 0.74f, s * 0.40f, bright = true)
            }
            weatherCode == 3 -> {
                drawCloud(canvas, s * 0.10f, s * 0.34f, s * 0.80f, s * 0.44f, bright = false)
            }
            weatherCode == 45 || weatherCode == 48 -> {
                drawFog(canvas, s)
            }
            WeatherCodeMapper.isThunderstorm(weatherCode) -> {
                drawCloud(canvas, s * 0.12f, s * 0.20f, s * 0.76f, s * 0.40f, bright = false)
                drawLightning(canvas, s)
            }
            WeatherCodeMapper.classify(weatherCode) == WeatherConditionCategory.SNOW -> {
                drawCloud(canvas, s * 0.12f, s * 0.20f, s * 0.76f, s * 0.40f, bright = true)
                drawSnowflakes(canvas, s)
            }
            else -> {
                // Rain / Drizzle / Showers
                drawCloud(canvas, s * 0.12f, s * 0.20f, s * 0.76f, s * 0.40f, bright = false)
                drawRainDrops(canvas, s)
            }
        }

        bitmapCache.put(cacheKey, bitmap)
        return bitmap
    }

    private fun meshPaletteFor(weatherCode: Int, isNight: Boolean): IntArray {
        return when (WeatherCodeMapper.classify(weatherCode)) {
            WeatherConditionCategory.CLEAR -> if (isNight) {
                intArrayOf(
                    0xFF6366F1.toInt(),
                    0xFF3B82F6.toInt(),
                    0xFF1E3A8A.toInt(),
                    0xFF8B5CF6.toInt(),
                    0xFF0EA5E9.toInt()
                )
            } else {
                intArrayOf(
                    0xFFF59E0B.toInt(),
                    0xFFFB923C.toInt(),
                    0xFF38BDF8.toInt(),
                    0xFFEA580C.toInt(),
                    0xFFFBBF24.toInt()
                )
            }
            WeatherConditionCategory.CLOUDY -> if (isNight) {
                intArrayOf(
                    0xFF475569.toInt(),
                    0xFF334155.toInt(),
                    0xFF64748B.toInt(),
                    0xFF1E293B.toInt(),
                    0xFF38BDF8.toInt()
                )
            } else {
                intArrayOf(
                    0xFF38BDF8.toInt(),
                    0xFF7DD3FC.toInt(),
                    0xFF64748B.toInt(),
                    0xFF0EA5E9.toInt(),
                    0xFF94A3B8.toInt()
                )
            }
            WeatherConditionCategory.RAIN_STORM -> if (WeatherCodeMapper.isThunderstorm(weatherCode)) {
                intArrayOf(
                    0xFF8B5CF6.toInt(),
                    0xFF6366F1.toInt(),
                    0xFF1E40AF.toInt(),
                    0xFFA855F7.toInt(),
                    0xFF0EA5E9.toInt()
                )
            } else {
                intArrayOf(
                    0xFF06B6D4.toInt(),
                    0xFF38BDF8.toInt(),
                    0xFF1D4ED8.toInt(),
                    0xFF0EA5E9.toInt(),
                    0xFF2563EB.toInt()
                )
            }
            WeatherConditionCategory.SNOW -> intArrayOf(
                0xFF7DD3FC.toInt(),
                0xFFBAE6FD.toInt(),
                0xFF38BDF8.toInt(),
                0xFFE0F2FE.toInt(),
                0xFF60A5FA.toInt()
            )
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )
    }

    private fun drawSun(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float
    ) {
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                r * 1.9f,
                intArrayOf(Color.argb(140, 253, 224, 71), Color.TRANSPARENT),
                floatArrayOf(0.25f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, r * 1.9f, glowPaint)

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx - r * 0.25f,
                cy - r * 0.25f,
                r * 1.3f,
                intArrayOf(0xFFFEF08A.toInt(), 0xFFF59E0B.toInt()),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, r, corePaint)

        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFDE047.toInt()
            strokeWidth = (r * 0.19f).coerceAtLeast(1.5f)
            strokeCap = Paint.Cap.ROUND
        }
        val inner = r * 1.28f
        val outer = r * 1.62f
        for (i in 0 until 8) {
            val angle = (i * PI / 4.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            canvas.drawLine(
                cx + inner * cosA,
                cy + inner * sinA,
                cx + outer * cosA,
                cy + outer * sinA,
                rayPaint
            )
        }
    }

    private fun drawCrescentMoon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float
    ) {
        val haloRadius = r * 1.45f
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                haloRadius,
                intArrayOf(Color.argb(70, 253, 224, 71), Color.TRANSPARENT),
                floatArrayOf(0.2f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, haloRadius, haloPaint)

        val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx - r * 0.2f,
                cy - r * 0.2f,
                r * 1.3f,
                intArrayOf(0xFFFEF9C3.toInt(), 0xFFE2E8F0.toInt()),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        val moonPath = Path().apply {
            addCircle(cx, cy, r, Path.Direction.CW)
        }
        val cutPath = Path().apply {
            addCircle(cx + r * 0.42f, cy - r * 0.26f, r * 0.85f, Path.Direction.CW)
        }
        moonPath.op(cutPath, Path.Op.DIFFERENCE)
        canvas.drawPath(moonPath, moonPaint)

        // Small stars
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 224, 242, 254)
        }
        canvas.drawCircle(cx + r * 0.95f, cy - r * 0.72f, (r * 0.09f).coerceAtLeast(1.2f), starPaint)
        canvas.drawCircle(cx - r * 0.92f, cy + r * 0.65f, (r * 0.075f).coerceAtLeast(1.0f), starPaint)
    }

    private fun drawCloud(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        bright: Boolean = true
    ) {
        val baseTop = y + h * 0.36f
        val baseBottom = y + h
        val baseRadius = (baseBottom - baseTop) * 0.5f

        val cloudPath = Path().apply {
            addRoundRect(RectF(x, baseTop, x + w, baseBottom), baseRadius, baseRadius, Path.Direction.CW)
        }
        val leftLobe = Path().apply {
            addCircle(x + w * 0.28f, y + h * 0.42f, h * 0.34f, Path.Direction.CW)
        }
        val midLobe = Path().apply {
            addCircle(x + w * 0.52f, y + h * 0.28f, h * 0.44f, Path.Direction.CW)
        }
        val rightLobe = Path().apply {
            addCircle(x + w * 0.76f, y + h * 0.44f, h * 0.30f, Path.Direction.CW)
        }
        cloudPath.op(leftLobe, Path.Op.UNION)
        cloudPath.op(midLobe, Path.Op.UNION)
        cloudPath.op(rightLobe, Path.Op.UNION)

        // Soft shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(45, 15, 23, 42)
        }
        canvas.save()
        canvas.translate(0f, h * 0.08f)
        canvas.drawPath(cloudPath, shadowPaint)
        canvas.restore()

        val topColor = if (bright) Color.argb(252, 255, 255, 255) else Color.argb(235, 241, 245, 249)
        val bottomColor = if (bright) Color.argb(225, 226, 232, 240) else Color.argb(200, 148, 163, 184)
        val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                x + w * 0.45f,
                y + h * 0.18f,
                w * 0.95f,
                intArrayOf(topColor, bottomColor),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(cloudPath, cloudPaint)
    }

    private fun drawRainDrops(canvas: Canvas, s: Float) {
        val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF38BDF8.toInt()
            strokeWidth = (s * 0.048f).coerceAtLeast(1.8f)
            strokeCap = Paint.Cap.ROUND
        }
        val startY = s * 0.68f
        val endY = s * 0.84f
        val dx = -s * 0.05f
        val xs = floatArrayOf(s * 0.34f, s * 0.50f, s * 0.66f)
        for (x in xs) {
            canvas.drawLine(x, startY, x + dx, endY, rainPaint)
        }
    }

    private fun drawLightning(canvas: Canvas, s: Float) {
        val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFACC15.toInt()
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            moveTo(s * 0.52f, s * 0.58f)
            lineTo(s * 0.41f, s * 0.74f)
            lineTo(s * 0.50f, s * 0.74f)
            lineTo(s * 0.45f, s * 0.90f)
            lineTo(s * 0.61f, s * 0.70f)
            lineTo(s * 0.52f, s * 0.70f)
            close()
        }
        canvas.drawPath(path, boltPaint)
    }

    private fun drawSnowflakes(canvas: Canvas, s: Float) {
        val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE0F2FE.toInt()
            style = Paint.Style.FILL
        }
        val r = (s * 0.036f).coerceAtLeast(1.5f)
        canvas.drawCircle(s * 0.35f, s * 0.75f, r, snowPaint)
        canvas.drawCircle(s * 0.50f, s * 0.82f, r, snowPaint)
        canvas.drawCircle(s * 0.65f, s * 0.75f, r, snowPaint)
    }

    private fun drawFog(canvas: Canvas, s: Float) {
        val fogPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 226, 232, 240)
            strokeWidth = (s * 0.065f).coerceAtLeast(2.2f)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(s * 0.22f, s * 0.34f, s * 0.78f, s * 0.34f, fogPaint)
        canvas.drawLine(s * 0.16f, s * 0.50f, s * 0.84f, s * 0.50f, fogPaint)
        canvas.drawLine(s * 0.26f, s * 0.66f, s * 0.74f, s * 0.66f, fogPaint)
    }
}
