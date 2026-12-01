package com.dynamiccore.core.ui.glass

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val LocalHazeState = compositionLocalOf<HazeState?> { null }
private val LocalCompactGlassWindow = compositionLocalOf { false }

@Composable
fun Modifier.liquidPressEffect(
    onClick: (() -> Unit)? = null,
    pressedScale: Float = 0.97f,
    interactionSource: MutableInteractionSource? = null,
    hapticFeedbackType: HapticFeedbackType = HapticFeedbackType.TextHandleMove,
    enabled: Boolean = true,
    role: Role? = null
): Modifier {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquidPressScale"
    )
    val hapticFeedback = LocalHapticFeedback.current
    val clickModifier = if (onClick == null) {
        Modifier
    } else {
        Modifier.clickable(
            enabled = enabled,
            interactionSource = source,
            indication = null,
            role = role
        ) {
            hapticFeedback.performHapticFeedback(hapticFeedbackType)
            onClick()
        }
    }
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.then(clickModifier)
}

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
        blurRadius = 24.dp
        noiseFactor = 0.02f
        backgroundColor = tintColor.copy(alpha = 0.08f)
    }
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    tintColor: Color = Color(0xFF10141F).copy(alpha = 0.34f),
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = null,
    pressedScale: Float = 0.97f,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val hazeState = LocalHazeState.current
    val useBackdropGlass = hazeState != null
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressBoost by animateFloatAsState(
        targetValue = if (pressed) 0.08f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "liquidPressBrightness"
    )
    val glassTint = tintColor.copy(alpha = (tintColor.alpha + pressBoost).coerceIn(0f, 1f))
    val border = BorderStroke(
        1.dp,
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = (0.55f + pressBoost).coerceAtMost(1f)),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = (0.25f + pressBoost).coerceAtMost(1f))
            )
        )
    )
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.liquidPressEffect(
                        onClick = onClick,
                        pressedScale = pressedScale,
                        interactionSource = interactionSource,
                        enabled = enabled,
                        role = role
                    )
                } else {
                    Modifier
                }
            )
            .border(border, shape),
        contentAlignment = contentAlignment
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    if (useBackdropGlass) {
                        Modifier.hazeEffect(state = hazeState) {
                            blurRadius = 24.dp
                            noiseFactor = 0.02f
                            backgroundColor = glassTint
                        }
                    } else {
                        Modifier.background(glassTint)
                    }
                )
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = (0.16f + pressBoost).coerceAtMost(1f)),
                        0.35f to Color.Transparent,
                        1f to Color.Transparent
                    )
                )
        )
        CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = 0.96f)) {
            content()
        }
    }

}

@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        tintColor = Color.White.copy(alpha = if (outlined) 0.06f else 0.12f),
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        pressedScale = 0.90f
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}
