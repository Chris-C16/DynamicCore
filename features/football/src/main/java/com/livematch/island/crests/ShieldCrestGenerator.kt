package com.livematch.island.crests

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import com.livematch.island.model.TeamIdentityHelper
import kotlin.math.min

object ShieldCrestGenerator {

    fun generateShield(teamName: String): Pair<Bitmap, String> {
        val size = CrestBitmapProcessor.CREST_SIZE_PX
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val accentHex = CrestBitmapProcessor.deterministicTeamColorHex(teamName)
        val w = size.toFloat()
        val h = size.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.5f
        val radius = min(w, h) * 0.44f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, cy - radius,
                0f, cy + radius,
                Color.parseColor("#162033"),
                Color.parseColor("#0A0F1A"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, fillPaint)

        // Subtle glass sheen across upper hemisphere
        val circlePath = Path().apply {
            addCircle(cx, cy, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(circlePath)
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, cy - radius,
                0f, cy,
                Color.argb(46, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(cx - radius, cy - radius, cx + radius, cy, sheenPaint)
        canvas.restore()

        // Colored outer ring matching the club's deterministic accent
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.8f
            color = Color.parseColor(accentHex)
        }
        canvas.drawCircle(cx, cy, radius, borderPaint)

        // Delicate specular inner rim
        val innerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            color = Color.argb(55, 255, 255, 255)
        }
        canvas.drawCircle(cx, cy, radius - 3.2f, innerBorderPaint)

        // Crisp 3-letter team monogram
        val code = TeamIdentityHelper.generateTeamCode(teamName)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = if (code.length >= 3) 26f else 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.05f
            setShadowLayer(4f, 0f, 2f, Color.argb(150, 0, 0, 0))
        }
        val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(code, cx, textY, textPaint)

        return bitmap to accentHex
    }
}
