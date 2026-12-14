package com.dynamiccore.weather.ui.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.util.LruCache
import com.dynamiccore.weather.data.weather.WeatherCodeMapper
import com.dynamiccore.weather.data.weather.WeatherConditionCategory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates lightweight 4-frame weather icon sequences for low-FPS RemoteViews ViewFlipper
 * (200 ms/frame = 5 FPS) and provides frame 0 as the static compact-pill icon.
 */
object WeatherFrameAnimator {
    const val FRAME_COUNT = 4
    private const val ICON_SIZE_PX = 96

    private val frameCache = LruCache<String, List<Bitmap>>(16)

    fun getFrames(weatherCode: Int, isNight: Boolean, accentColor: Int): List<Bitmap> {
        val category = WeatherCodeMapper.classify(weatherCode)
        val thunder = WeatherCodeMapper.isThunderstorm(weatherCode)
        val key = "${weatherCode}_${category.name}_${isNight}_${thunder}_$accentColor"
        frameCache.get(key)?.let { cached ->
            if (cached.all { !it.isRecycled }) return cached
        }
        val generated = (0 until FRAME_COUNT).map { frameIndex ->
            renderFrame(category, isNight, thunder, accentColor, frameIndex, ICON_SIZE_PX)
        }
        frameCache.put(key, generated)
        return generated
    }

    fun getCompactIcon(weatherCode: Int, isNight: Boolean, accentColor: Int): Bitmap {
        val category = WeatherCodeMapper.classify(weatherCode)
        val thunder = WeatherCodeMapper.isThunderstorm(weatherCode)
        val key = "compact_${weatherCode}_${category.name}_${isNight}_${thunder}_$accentColor"
        frameCache.get(key)?.firstOrNull()?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        val bmp = renderFrame(category, isNight, thunder, accentColor, frameIndex = 0, sizePx = ICON_SIZE_PX)
        frameCache.put(key, listOf(bmp))
        return bmp
    }

    private fun renderFrame(
        category: WeatherConditionCategory,
        isNight: Boolean,
        isThunder: Boolean,
        accentColor: Int,
        frameIndex: Int,
        sizePx: Int = ICON_SIZE_PX
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val scale = sizePx.toFloat() / ICON_SIZE_PX.toFloat()
        canvas.save()
        canvas.scale(scale, scale)
        when (category) {
            WeatherConditionCategory.CLEAR -> if (isNight) {
                drawNightMoonFrame(canvas, frameIndex)
            } else {
                drawSunFrame(canvas, frameIndex, accentColor)
            }
            WeatherConditionCategory.CLOUDY -> drawCloudFrame(canvas, frameIndex, isNight)
            WeatherConditionCategory.RAIN_STORM -> drawRainOrStormFrame(canvas, frameIndex, isThunder)
            WeatherConditionCategory.SNOW -> drawSnowFrame(canvas, frameIndex)
        }
        canvas.restore()
        return bmp
    }

    private fun drawSunFrame(canvas: Canvas, frameIndex: Int, accentColor: Int) {
        val cx = ICON_SIZE_PX / 2f
        val cy = ICON_SIZE_PX / 2f
        val pulse = 1f + 0.08f * sin(frameIndex * (PI / 2.0)).toFloat()
        val angleOffset = frameIndex * 11.25f

        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFE082.toInt()
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
        }
        val innerR = 23f * pulse
        val outerR = 34f * pulse
        for (i in 0 until 8) {
            val rad = Math.toRadians((i * 45f + angleOffset).toDouble())
            val sx = cx + (innerR * cos(rad)).toFloat()
            val sy = cy + (innerR * sin(rad)).toFloat()
            val ex = cx + (outerR * cos(rad)).toFloat()
            val ey = cy + (outerR * sin(rad)).toFloat()
            canvas.drawLine(sx, sy, ex, ey, rayPaint)
        }

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (accentColor and 0x00FFFFFF) or 0x44000000
        }
        canvas.drawCircle(cx, cy, 22f * pulse, glowPaint)

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFDE047.toInt()
        }
        canvas.drawCircle(cx, cy, 17f * pulse, corePaint)
    }

    private fun drawNightMoonFrame(canvas: Canvas, frameIndex: Int) {
        val cx = ICON_SIZE_PX / 2f - 4f
        val cy = ICON_SIZE_PX / 2f + 2f
        val moonPath = Path().apply {
            addCircle(cx, cy, 20f, Path.Direction.CW)
        }
        val cutout = Path().apply {
            addCircle(cx + 10f, cy - 8f, 16f, Path.Direction.CW)
        }
        moonPath.op(cutout, Path.Op.DIFFERENCE)

        val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE0E7FF.toInt()
        }
        canvas.drawPath(moonPath, moonPaint)

        // Twinkling stars across the 4 frames
        val starAlphas = when (frameIndex) {
            0 -> intArrayOf(255, 130, 200)
            1 -> intArrayOf(160, 255, 120)
            2 -> intArrayOf(110, 170, 255)
            else -> intArrayOf(210, 140, 170)
        }
        val stars = arrayOf(70f to 24f, 76f to 44f, 24f to 26f)
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        stars.forEachIndexed { idx, (sx, sy) ->
            starPaint.color = Color.argb(starAlphas[idx], 224, 231, 255)
            canvas.drawCircle(sx, sy, if (idx == 0) 3.5f else 2.5f, starPaint)
        }
    }

    private fun drawCloudFrame(canvas: Canvas, frameIndex: Int, isNight: Boolean) {
        val driftX = when (frameIndex) {
            0 -> -3f
            1 -> 0f
            2 -> 3f
            else -> 0f
        }
        val backCloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isNight) 0x9994A3B8.toInt() else 0xB3CBD5E1.toInt()
        }
        drawCloudShape(canvas, 44f - driftX, 42f, 0.78f, backCloudPaint)

        val frontCloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isNight) 0xFFE2E8F0.toInt() else 0xFFF8FAFC.toInt()
        }
        drawCloudShape(canvas, 50f + driftX, 54f, 1.0f, frontCloudPaint)
    }

    private fun drawRainOrStormFrame(canvas: Canvas, frameIndex: Int, isThunder: Boolean) {
        val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isThunder) 0xFFCBD5E1.toInt() else 0xFFE2E8F0.toInt()
        }
        drawCloudShape(canvas, 48f, 40f, 0.95f, cloudPaint)

        val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF7DD3FC.toInt()
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
        }
        val dropOffsets = floatArrayOf(0f, 6f, 12f, 18f)
        val shift = dropOffsets[frameIndex % dropOffsets.size]
        val dropXs = floatArrayOf(32f, 48f, 64f)
        dropXs.forEachIndexed { idx, x ->
            val yStart = 58f + ((shift + idx * 6f) % 16f)
            canvas.drawLine(x, yStart, x - 3f, yStart + 10f, dropPaint)
        }

        if (isThunder && (frameIndex == 1 || frameIndex == 2)) {
            val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFDE047.toInt()
                style = Paint.Style.FILL
            }
            val bolt = Path().apply {
                moveTo(50f, 48f)
                lineTo(42f, 64f)
                lineTo(49f, 64f)
                lineTo(44f, 82f)
                lineTo(58f, 60f)
                lineTo(51f, 60f)
                close()
            }
            canvas.drawPath(bolt, boltPaint)
        }
    }

    private fun drawSnowFrame(canvas: Canvas, frameIndex: Int) {
        val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE0F2FE.toInt()
        }
        drawCloudShape(canvas, 48f, 38f, 0.92f, cloudPaint)

        val flakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        val shift = frameIndex * 4.5f
        val flakes = arrayOf(32f to 58f, 48f to 66f, 64f to 56f, 40f to 74f)
        flakes.forEachIndexed { idx, (fx, fy) ->
            val sway = if ((frameIndex + idx) % 2 == 0) 2.5f else -2.5f
            val y = 56f + ((fy - 56f + shift) % 24f)
            canvas.drawCircle(fx + sway, y, 3.6f, flakePaint)
        }
    }

    private fun drawCloudShape(canvas: Canvas, cx: Float, cy: Float, scale: Float, paint: Paint) {
        canvas.drawCircle(cx - 14f * scale, cy + 4f * scale, 12f * scale, paint)
        canvas.drawCircle(cx, cy - 4f * scale, 15f * scale, paint)
        canvas.drawCircle(cx + 14f * scale, cy + 4f * scale, 11f * scale, paint)
        val base = RectF(
            cx - 20f * scale,
            cy + 2f * scale,
            cx + 20f * scale,
            cy + 16f * scale
        )
        canvas.drawRoundRect(base, 8f * scale, 8f * scale, paint)
    }
}
