package com.dynamiccore.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

private val GlassPrimaryText = Color.White.copy(alpha = 0.96f)
private val GlassSecondaryText = Color.White.copy(alpha = 0.72f)
private val GlassCaptionText = Color.White.copy(alpha = 0.52f)

private val DynamicCoreDarkColors = darkColorScheme(
    primary = Color(0xFFDCE6F5),
    onPrimary = Color(0xFF10141E),
    secondary = Color(0xFF9BAFC4),
    onSecondary = Color(0xFF10141E),
    tertiary = Color(0xFFC1CCD8),
    background = Color(0xFF090C12),
    surface = Color(0xFF111622),
    surfaceVariant = Color(0xFF1A202C),
    onBackground = GlassPrimaryText,
    onSurface = GlassPrimaryText,
    onSurfaceVariant = GlassSecondaryText,
    outline = Color(0xFF465064)
)

private val DynamicCoreTypography = Typography().run {
    copy(
        bodyMedium = bodyMedium.copy(color = GlassSecondaryText),
        bodySmall = bodySmall.copy(color = GlassCaptionText),
        labelMedium = labelMedium.copy(color = GlassSecondaryText),
        labelSmall = labelSmall.copy(color = GlassCaptionText)
    )
}

@Composable
fun DynamicCoreTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides GlassPrimaryText) {
        MaterialTheme(
            colorScheme = DynamicCoreDarkColors,
            typography = DynamicCoreTypography,
            content = content
        )
    }
}
