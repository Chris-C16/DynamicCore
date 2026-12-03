package com.bitchord.island

import android.graphics.Bitmap
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dynamiccore.core.ui.glass.LiquidGlassPreset
import com.dynamiccore.core.ui.glass.LiquidGlassSurface

@Suppress("UNUSED_PARAMETER")
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    cover: Bitmap?,
    tintColor: Color,
    shape: Shape = RoundedCornerShape(24.dp),
    cornerRadius: Dp = 24.dp,
    preset: LiquidGlassPreset = LiquidGlassPreset.FloatingGlass,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    pressedScale: Float = 0.97f,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier,
        shape = shape,
        tintColor = Color(0xFF111722).copy(alpha = 0.14f), // prima era 0.10f
        accentTintColor = null,                            // prima era tintColor
        preset = preset,
        onClick = onClick,
        onLongClick = onLongClick,
        pressedScale = pressedScale,
        contentAlignment = contentAlignment,
        content = content
    )
}
