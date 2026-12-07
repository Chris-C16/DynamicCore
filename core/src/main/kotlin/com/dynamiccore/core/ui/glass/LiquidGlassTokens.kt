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
 * Immutable material specification defining optical blur, lens refraction, dark crystal tint,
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
    val defaultShape: RoundedCornerShape
        get() = RoundedCornerShape(cornerRadius)
}

/**
 * Single source of truth for all Dark Mode iOS 26 Liquid Glass materials, specular brushes,
 * concentric corner radii, and neutral dark surface constants across the entire app.
 */
object LiquidGlassTokens {

    /**
     * Clear crystal glass for top floating pills, bottom navigation bar, and floating action buttons.
     */
    val ClearGlass = LiquidGlassToken(
        material = LiquidGlassMaterial.ClearGlass,
        blur = 2.5.dp,
        refractionHeight = 14.dp,
        refractionAmount = 26.dp,
        tintColor = Color(0xFF05080E).copy(alpha = 0.32f),
        pressedTintAlpha = 0.44f,
        borderWidth = 0.8.dp,
        specularAlpha = 0.46f,
        highlightAlpha = 0.75f,
        shadowAlpha = 0.18f,
        cornerRadius = 999.dp,
        useChromaticAberration = true,
        useDepthEffect = true
    )

    /**
     * Crystalline dark glass for Hub, Football, Location, Water cards and Music dock.
     */
    val RegularGlass = LiquidGlassToken(
        material = LiquidGlassMaterial.RegularGlass,
        blur = 2.5.dp,
        refractionHeight = 16.dp,
        refractionAmount = 32.dp,
        tintColor = Color(0xFF060A12).copy(alpha = 0.26f),
        pressedTintAlpha = 0.38f,
        borderWidth = 0.8.dp,
        specularAlpha = 0.42f,
        highlightAlpha = 0.75f,
        shadowAlpha = 0.16f,
        cornerRadius = 24.dp,
        useChromaticAberration = false,
        useDepthEffect = true
    )

    /**
     * Frosted dark sheet glass for SettingsSheet, modals, and bottom dialogs.
     */
    val FrostedSheetGlass = LiquidGlassToken(
        material = LiquidGlassMaterial.FrostedSheetGlass,
        blur = 18.dp,
        refractionHeight = 14.dp,
        refractionAmount = 18.dp,
        tintColor = Color(0xFF090D14).copy(alpha = 0.78f),
        pressedTintAlpha = 0.84f,
        borderWidth = 0.8.dp,
        specularAlpha = 0.40f,
        highlightAlpha = 0.75f,
        shadowAlpha = 0.24f,
        cornerRadius = 36.dp,
        useChromaticAberration = false,
        useDepthEffect = false
    )

    val AmbientBackgroundColor: Color = Color(0xFF05070C)
    val ModalScrimColor: Color = Color.Black.copy(alpha = 0.56f)

    // Unified Dark Mode interactive chrome colors
    val ControlTrackRestColor: Color = Color(0xFF0A0E16).copy(alpha = 0.55f)
    val ControlThumbRestColor: Color = Color.White.copy(alpha = 0.94f)
    val InnerFieldTintColor: Color = Color(0xFF060A12).copy(alpha = 0.34f)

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
     * Crisp top-left-to-bottom-right specular border brush for Dark Mode Liquid Glass.
     */
    fun specularBorderBrush(specularAlpha: Float): Brush {
        val a = specularAlpha.coerceIn(0f, 1f)
        return Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = a),
                0.30f to Color.White.copy(alpha = (a * 0.28f).coerceIn(0f, 1f)),
                0.70f to Color.White.copy(alpha = (a * 0.12f).coerceIn(0f, 1f)),
                1.00f to Color.White.copy(alpha = (a * 0.46f).coerceIn(0f, 1f))
            )
        )
    }

    /**
     * Imperceptible top-edge specular sheen (max 0.04 -> 0) so Dark Mode glass centers stay jet crystal.
     */
    fun surfaceSheenBrush(
        specularAlpha: Float = 0.40f,
        tintAlphaScale: Float = 0.10f
    ): Brush {
        val topAlpha = (specularAlpha * tintAlphaScale).coerceIn(0f, 0.04f)
        return Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = topAlpha),
                0.22f to Color.Transparent,
                1.00f to Color.Transparent
            )
        )
    }

    fun specularBorderBrush(token: LiquidGlassToken): Brush =
        specularBorderBrush(token.specularAlpha)

    fun surfaceSheenBrush(
        token: LiquidGlassToken,
        tintAlphaScale: Float = 0.10f
    ): Brush = surfaceSheenBrush(token.specularAlpha, tintAlphaScale)
}
