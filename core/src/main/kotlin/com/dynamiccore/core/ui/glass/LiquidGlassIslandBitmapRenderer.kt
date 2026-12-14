package com.dynamiccore.core.ui.glass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache

/**
 * Shared generator for HyperOS 4 Soft Light Glass rounded mesh-glow RemoteViews backgrounds.
 * Keeps all 4 outer corners 100% transparent and draws a delicate inner specular rim inside 27dp roundRect.
 */
object LiquidGlassIslandBitmapRenderer {

    private const val WIDTH = 320
    private const val HEIGHT = 120
    private const val CORNER_RADIUS_PX = 27f
    private val cache = LruCache<String, Bitmap>(24)

    fun getOrCreateMeshGlowBitmap(primaryColor: Int, secondaryColor: Int): Bitmap {
        val key = "${primaryColor}_${secondaryColor}"
        cache.get(key)?.let { if (!it.isRecycled) return it }

        val brightPrimary = liftLuminanceForGlass(primaryColor)
        val brightSecondary = liftLuminanceForGlass(secondaryColor)

        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val rect = RectF(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat())
        val clipPath = Path().apply {
            addRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val glow1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH * 0.82f,
                HEIGHT * 0.84f,
                WIDTH * 0.62f,
                intArrayOf(
                    withAlpha(brightPrimary, 0x66),
                    withAlpha(brightPrimary, 0x2E),
                    withAlpha(brightPrimary, 0x00)
                ),
                floatArrayOf(0f, 0.46f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, glow1)

        val glow2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH * 0.16f,
                HEIGHT * 0.80f,
                WIDTH * 0.58f,
                intArrayOf(
                    withAlpha(brightSecondary, 0x4D),
                    withAlpha(brightSecondary, 0x20),
                    withAlpha(brightSecondary, 0x00)
                ),
                floatArrayOf(0f, 0.46f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, glow2)

        // Nessun bordo bitmap disegnato manualmente: HyperOS 4 SystemUI applica la cornice glass nativa
        // come nel modulo Musica, evitando artefatti da scaling fitXY sui bordi.
        canvas.restore()

        cache.put(key, bmp)
        return bmp
    }

    private fun liftLuminanceForGlass(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = (hsv[1] * 1.05f).coerceIn(0.25f, 0.88f)
        hsv[2] = hsv[2].coerceIn(0.56f, 0.86f)
        return Color.HSVToColor(hsv)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)
}
