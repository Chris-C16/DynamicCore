package com.dynamiccore.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DynamicCoreDarkColors = darkColorScheme(
    primary = Color(0xFFDCE6F5),
    onPrimary = Color(0xFF10141E),
    secondary = Color(0xFF9BAFC4),
    onSecondary = Color(0xFF10141E),
    tertiary = Color(0xFFC1CCD8),
    background = Color(0xFF090C12),
    surface = Color(0xFF111622),
    surfaceVariant = Color(0xFF1A202C),
    onBackground = Color(0xFFF5F7FA),
    onSurface = Color(0xFFF5F7FA),
    onSurfaceVariant = Color(0xFFA7B0C0),
    outline = Color(0xFF465064)
)

@Composable
fun DynamicCoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DynamicCoreDarkColors,
        content = content
    )
}
