package com.dynamiccore.tracker.ui.tracker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.util.LruCache
import com.dynamiccore.tracker.data.tracker.TrackerState
import kotlin.math.cos
import kotlin.math.sin

object TrackerIconRenderer {
    private const val ICON_SIZE_PX = 96
    private val cache = LruCache<String, Bitmap>(16)

    fun getIconBitmap(iconKey: String, tintColor: Int): Bitmap {
        val key = "${iconKey}_$tintColor"
        cache.get(key)?.let { if (!it.isRecycled) return it }

        val bmp = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        when (iconKey) {
            TrackerState.ICON_COFFEE -> drawCoffee(canvas, paint, strokePaint)
            TrackerState.ICON_BOOK -> drawBook(canvas, strokePaint)
            TrackerState.ICON_BOLT -> drawBolt(canvas, paint)
            TrackerState.ICON_SPORT -> drawDumbbell(canvas, paint, strokePaint)
            TrackerState.ICON_CHECK -> drawCheckCircle(canvas, strokePaint)
            else -> drawStar(canvas, paint)
        }

        cache.put(key, bmp)
        return bmp
    }

    private fun drawStar(canvas: Canvas, paint: Paint) {
        val cx = 48f
        val cy = 48f
        val outer = 30f
        val inner = 13f
        val path = Path()
        for (i in 0 until 8) {
            val r = if (i % 2 == 0) outer else inner
            val angle = Math.toRadians((i * 45.0) - 90.0)
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawCoffee(canvas: Canvas, fill: Paint, stroke: Paint) {
        val cup = RectF(24f, 36f, 64f, 70f)
        canvas.drawRoundRect(cup, 10f, 10f, stroke)
        val handle = RectF(64f, 42f, 76f, 60f)
        canvas.drawArc(handle, -90f, 180f, false, stroke)
        canvas.drawLine(34f, 20f, 34f, 28f, stroke)
        canvas.drawLine(46f, 18f, 46f, 28f, stroke)
        canvas.drawLine(20f, 76f, 68f, 76f, stroke)
    }

    private fun drawBook(canvas: Canvas, stroke: Paint) {
        val leftPage = Path().apply {
            moveTo(48f, 30f)
            quadTo(32f, 24f, 18f, 28f)
            lineTo(18f, 68f)
            quadTo(32f, 64f, 48f, 70f)
            close()
        }
        val rightPage = Path().apply {
            moveTo(48f, 30f)
            quadTo(64f, 24f, 78f, 28f)
            lineTo(78f, 68f)
            quadTo(64f, 64f, 48f, 70f)
            close()
        }
        canvas.drawPath(leftPage, stroke)
        canvas.drawPath(rightPage, stroke)
    }

    private fun drawBolt(canvas: Canvas, fill: Paint) {
        val path = Path().apply {
            moveTo(54f, 16f)
            lineTo(28f, 52f)
            lineTo(46f, 52f)
            lineTo(40f, 80f)
            lineTo(68f, 42f)
            lineTo(50f, 42f)
            close()
        }
        canvas.drawPath(path, fill)
    }

    private fun drawDumbbell(canvas: Canvas, fill: Paint, stroke: Paint) {
        canvas.drawLine(28f, 48f, 68f, 48f, stroke)
        canvas.drawRoundRect(RectF(18f, 32f, 28f, 64f), 4f, 4f, fill)
        canvas.drawRoundRect(RectF(68f, 32f, 78f, 64f), 4f, 4f, fill)
        canvas.drawRoundRect(RectF(12f, 38f, 18f, 58f), 3f, 3f, fill)
        canvas.drawRoundRect(RectF(78f, 38f, 84f, 58f), 3f, 3f, fill)
    }

    private fun drawCheckCircle(canvas: Canvas, stroke: Paint) {
        canvas.drawCircle(48f, 48f, 28f, stroke)
        val check = Path().apply {
            moveTo(34f, 49f)
            lineTo(44f, 59f)
            lineTo(63f, 38f)
        }
        canvas.drawPath(check, stroke)
    }
}
