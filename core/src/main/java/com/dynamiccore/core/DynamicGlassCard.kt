package com.dynamiccore.core

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassTokens

@Composable
fun DynamicGlassCard(
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    shape: Shape = LiquidGlassTokens.RegularGlass.defaultShape,
    onClick: (() -> Unit)? = null,
    pressedScale: Float = 0.97f,
    content: @Composable ColumnScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier,
        token = LiquidGlassTokens.RegularGlass,
        shape = shape,
        onClick = onClick,
        pressedScale = pressedScale,
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().then(contentModifier),
            content = content
        )
    }
}
