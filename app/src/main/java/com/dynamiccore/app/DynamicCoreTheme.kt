package com.dynamiccore.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassTokens

private val DynamicCoreDarkColors = darkColorScheme(
    primary = LiquidGlassPalette.Accent,
    onPrimary = LiquidGlassPalette.Background,
    secondary = Color(0xFF9BAFC4),
    onSecondary = LiquidGlassPalette.Background,
    tertiary = Color(0xFFC1CCD8),
    background = LiquidGlassPalette.Background,
    surface = LiquidGlassTokens.RegularGlass.tintColor,
    surfaceVariant = LiquidGlassTokens.FrostedSheetGlass.tintColor,
    onBackground = LiquidGlassPalette.PrimaryText,
    onSurface = LiquidGlassPalette.PrimaryText,
    onSurfaceVariant = LiquidGlassPalette.SecondaryText,
    outline = Color.White.copy(alpha = LiquidGlassTokens.RegularGlass.specularAlpha * 0.55f)
)

private val DynamicCoreTypography = Typography().run {
    copy(
        bodyMedium = bodyMedium.copy(color = LiquidGlassPalette.SecondaryText),
        bodySmall = bodySmall.copy(color = LiquidGlassPalette.MutedText),
        labelMedium = labelMedium.copy(color = LiquidGlassPalette.SecondaryText),
        labelSmall = labelSmall.copy(color = LiquidGlassPalette.MutedText)
    )
}

@Composable
fun DynamicCoreTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides LiquidGlassPalette.PrimaryText) {
        MaterialTheme(
            colorScheme = DynamicCoreDarkColors,
            typography = DynamicCoreTypography,
            content = content
        )
    }
}
