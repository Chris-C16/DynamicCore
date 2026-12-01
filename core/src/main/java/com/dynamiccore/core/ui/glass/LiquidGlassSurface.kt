package com.dynamiccore.core.ui.glass

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val LocalHazeState = compositionLocalOf<HazeState?> { null }
private val LocalCompactGlassWindow = compositionLocalOf { false }

@Composable
fun ProvideLiquidGlassCompactWindow(
    compact: Boolean,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalCompactGlassWindow provides compact, content = content)
}

@Composable
fun LiquidGlassBackdropLayout(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
    overlay: @Composable BoxScope.() -> Unit
) {
    val state = rememberHazeState()
    CompositionLocalProvider(LocalHazeState provides state) {
        Box(modifier) {
            Box(
                Modifier
                    .fillMaxSize()
                    .hazeSource(state)
            ) {
                content()
            }
            overlay()
        }
    }
}

@Composable
fun Modifier.liquidGlassBackdropEffect(tintColor: Color): Modifier {
    val hazeState = LocalHazeState.current ?: return this
    return hazeEffect(state = hazeState) {
        blurRadius = 22.dp
        noiseFactor = 0.02f
        backgroundColor = tintColor.copy(alpha = 0.08f)
    }
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    tintColor: Color = Color.White.copy(alpha = 0.08f),
    onClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val hazeState = LocalHazeState.current
    val useBackdropGlass = hazeState != null
    val border = BorderStroke(
        1.dp,
        Brush.linearGradient(listOf(Color(0x85FFFFFF), Color(0x1AFFFFFF)))
    )
    Box(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .border(border, shape),
        contentAlignment = contentAlignment
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    if (useBackdropGlass) {
                        Modifier.hazeEffect(state = hazeState) {
                            blurRadius = 22.dp
                            noiseFactor = 0.02f
                            backgroundColor = tintColor
                        }
                    } else {
                        Modifier.background(tintColor)
                    }
                )
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.015f),
                            Color.Transparent
                        )
                    )
                )
        )
        content()
    }
}
