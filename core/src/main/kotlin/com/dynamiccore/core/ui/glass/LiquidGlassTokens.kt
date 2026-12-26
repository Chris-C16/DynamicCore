package com.dynamiccore.core.ui.glass

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The three official Liquid Glass material tiers for DynamicCore.
 */
enum class LiquidGlassMaterial {
    ClearGlass,
    RegularGlass,
    FrostedSheetGlass
}

/**
 * Immutable material specification defining optical blur, lens refraction, crystal tint,
 * specular edge border, highlight, shadow, and corner radius for a single material tier.
 */
@Immutable
data class LiquidGlassToken(
    val material: LiquidGlassMaterial,
    val blur: Dp,
    val refractionHeight: Dp,
    val refractionAmount: Dp,
    val tintColor: Color,
    val pressedTintAlpha: Float,
    val borderWidth: Dp,
    val specularAlpha: Float,
    val highlightAlpha: Float,
    val shadowAlpha: Float,
    val cornerRadius: Dp,
    val useChromaticAberration: Boolean,
    val useDepthEffect: Boolean
) {
    val defaultShape: RoundedCornerShape = RoundedCornerShape(cornerRadius)
}

/**
 * Single source of truth for Liquid Glass 1:1 materials, double-cut specular borders,
 * concentric corner radii, and crystalline surface constants across DynamicCore.
 */
object LiquidGlassTokens {

    /**
     * Clear crystal glass for top floating pills, bottom dock, buttons, and action chips.
     */
    val ClearGlass = LiquidGlassToken(
        material = LiquidGlassMaterial.ClearGlass,
        blur = 1.dp,
        refractionHeight = 16.dp,
        refractionAmount = 32.dp,
        tintColor = Color(0xFF070C16).copy(alpha = 0.14f),
        pressedTintAlpha = 0.24f,
        borderWidth = 0.6.dp,
        specularAlpha = 0.75f,
        highlightAlpha = 0.88f,
        shadowAlpha = 0.22f,
        cornerRadius = 999.dp,
        useChromaticAberration = true,
        useDepthEffect = true
    )

    /**
     * Satin glass for the main content cards.
     */
    val RegularGlass = LiquidGlassToken(
        material = LiquidGlassMaterial.RegularGlass,
        blur = 9.dp,
        refractionHeight = 22.dp,
        refractionAmount = 42.dp,
        tintColor = Color(0xFF070C16).copy(alpha = 0.34f),
        pressedTintAlpha = 0.42f,
        borderWidth = 0.6.dp,
        specularAlpha = 0.08f,
        highlightAlpha = 0.78f,
        shadowAlpha = 0.22f,
        cornerRadius = 24.dp,
        useChromaticAberration = true,
        useDepthEffect = true
    )

    /**
     * Frosted sheet glass for SettingsSheet, modals, and bottom dialogs.
     */
    val FrostedSheetGlass = LiquidGlassToken(
        material = LiquidGlassMaterial.FrostedSheetGlass,
        blur = 16.dp,
        refractionHeight = 14.dp,
        refractionAmount = 18.dp,
        tintColor = Color(0xFF090E1A).copy(alpha = 0.78f),
        pressedTintAlpha = 0.80f,
        borderWidth = 0.5.dp,
        specularAlpha = 0.22f,
        highlightAlpha = 0.58f,
        shadowAlpha = 0.22f,
        cornerRadius = 36.dp,
        useChromaticAberration = false,
        useDepthEffect = false
    )

    val AmbientBackgroundColor: Color = Color(0xFF060911)
    val ModalScrimColor: Color = Color.Black.copy(alpha = 0.52f)

    // Unified interactive chrome colors
    val ControlTrackRestColor: Color = Color(0xFF141E30).copy(alpha = 0.42f)
    val ControlThumbRestColor: Color = Color.White.copy(alpha = 0.94f)
    val InnerFieldTintColor: Color = Color.White.copy(alpha = 0.08f)

    /**
     * Computes a concentric inner corner radius from an outer container radius and padding.
     */
    fun concentricRadius(outerRadius: Dp, padding: Dp): Dp =
        (outerRadius - padding).coerceAtLeast(10.dp)

    /**
     * Convenience helper returning a [RoundedCornerShape] with concentric radius.
     */
    fun concentricShape(outerRadius: Dp, padding: Dp): RoundedCornerShape =
        RoundedCornerShape(concentricRadius(outerRadius, padding))

    /**
     * Double-cut specular border brush: bright top-left edge, soft lateral falloff,
     * and crisp secondary catchlight at bottom-right.
     */
    fun specularBorderBrush(specularAlpha: Float): Brush {
        val a = specularAlpha.coerceIn(0f, 1f)
        return Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = a),
                0.18f to Color.White.copy(alpha = (a * 0.28f).coerceIn(0f, 1f)),
                0.45f to Color.White.copy(alpha = (a * 0.03f).coerceIn(0f, 1f)),
                0.58f to Color.White.copy(alpha = (a * 0.03f).coerceIn(0f, 1f)),
                0.84f to Color.White.copy(alpha = (a * 0.24f).coerceIn(0f, 1f)),
                1.00f to Color.White.copy(alpha = (a * 0.72f).coerceIn(0f, 1f))
            )
        )
    }

    private val SurfaceSheenBrush: Brush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Color.White.copy(alpha = 0.04f),
            0.18f to Color.Transparent,
            1.00f to Color.Transparent
        )
    )

    private val ClearSpecularBorderBrush: Brush by lazy { specularBorderBrush(ClearGlass.specularAlpha) }
    private val RegularSpecularBorderBrush: Brush by lazy { specularBorderBrush(RegularGlass.specularAlpha) }
    private val FrostedSpecularBorderBrush: Brush by lazy { specularBorderBrush(FrostedSheetGlass.specularAlpha) }

    /**
     * Barely perceptible top-edge sheen (max 0.04 alpha) so dark crystal glass never looks milky.
     */
    fun surfaceSheenBrush(
        @Suppress("UNUSED_PARAMETER") specularAlpha: Float = 0.64f,
        @Suppress("UNUSED_PARAMETER") tintAlphaScale: Float = 0.22f
    ): Brush = SurfaceSheenBrush

    fun specularBorderBrush(token: LiquidGlassToken): Brush = when {
        token.material == LiquidGlassMaterial.ClearGlass && token.specularAlpha == ClearGlass.specularAlpha -> ClearSpecularBorderBrush
        token.material == LiquidGlassMaterial.RegularGlass && token.specularAlpha == RegularGlass.specularAlpha -> RegularSpecularBorderBrush
        token.material == LiquidGlassMaterial.FrostedSheetGlass && token.specularAlpha == FrostedSheetGlass.specularAlpha -> FrostedSpecularBorderBrush
        else -> specularBorderBrush(token.specularAlpha)
    }

    fun surfaceSheenBrush(
        @Suppress("UNUSED_PARAMETER") token: LiquidGlassToken,
        @Suppress("UNUSED_PARAMETER") tintAlphaScale: Float = 0.22f
    ): Brush = SurfaceSheenBrush
}
