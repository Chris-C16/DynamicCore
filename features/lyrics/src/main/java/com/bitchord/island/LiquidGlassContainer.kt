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
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.toToken

@Suppress("UNUSED_PARAMETER")
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    cover: Bitmap?,
    tintColor: Color = Color.Unspecified,
    shape: Shape = LiquidGlassTokens.ClearGlass.defaultShape,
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
        token = preset.toToken(),
        shape = shape,
        accentTintColor = null,
        onClick = onClick,
        onLongClick = onLongClick,
        pressedScale = pressedScale,
        contentAlignment = contentAlignment,
        content = content
    )
}
