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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

private val LocalLiquidGlassBackdrop = compositionLocalOf<Backdrop?> { null }
private val LocalCompactGlassWindow = compositionLocalOf { false }
private val LocalLiquidGlassDepth = compositionLocalOf { 0 }

enum class LiquidGlassPreset {
    FloatingGlass,
    CardGlass
}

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
fun LiquidGlassBackdropLayout(
    modifier: Modifier = Modifier,
    ambientContent: @Composable () -> Unit,
    content: @Composable () -> Unit,
    overlay: @Composable BoxScope.(Backdrop) -> Unit
) {
    val ambientBackdrop = rememberLayerBackdrop()
    val contentBackdrop = rememberLayerBackdrop()

    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(ambientBackdrop)
        ) {
            ambientContent()
        }
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides ambientBackdrop) {
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(contentBackdrop)
            ) {
                content()
            }
        }
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides contentBackdrop) {
            overlay(contentBackdrop)
        }
    }
}

@Composable
fun ProvideLiquidGlassCompactWindow(
    compact: Boolean,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalCompactGlassWindow provides compact, content = content)
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    tintColor: Color = Color(0xFF0E121B).copy(alpha = 0.20f),
    accentTintColor: Color? = null,
    preset: LiquidGlassPreset = LiquidGlassPreset.CardGlass,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = null,
    pressedScale: Float = 0.97f,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalLiquidGlassBackdrop.current
    val isNestedGlass = LocalLiquidGlassDepth.current > 0
    val useBackdropGlass = backdrop != null && !isNestedGlass
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressBoost by animateFloatAsState(
        targetValue = if (pressed) 0.08f else 0f,
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquidPressBrightness"
    )
    val glassTint = tintColor.copy(
        alpha = when (preset) {
            LiquidGlassPreset.FloatingGlass -> tintColor.alpha.coerceIn(0.08f, 0.12f)
            LiquidGlassPreset.CardGlass -> tintColor.alpha.coerceIn(0.14f, 0.20f)
        }
    )
    val blurRadius = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 5.dp
        LiquidGlassPreset.CardGlass -> 12.dp
    }
    val refractionHeight = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 14.dp
        LiquidGlassPreset.CardGlass -> 8.dp
    }
    val refractionAmount = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 22.dp
        LiquidGlassPreset.CardGlass -> 12.dp
    }
    val highlightAlpha = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 0.16f
        LiquidGlassPreset.CardGlass -> 0.10f
    }
    val border = BorderStroke(
        1.2.dp,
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
            .then(
                if (useBackdropGlass) {
                    Modifier.drawBackdrop(
                        backdrop = requireNotNull(backdrop),
                        shape = { shape },
                        effects = {
                            vibrancy()
                            blur(blurRadius.toPx())
                            lens(
                                refractionHeight = refractionHeight.toPx(),
                                refractionAmount = refractionAmount.toPx(),
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            Highlight.Default.copy(
                                alpha = if (preset == LiquidGlassPreset.FloatingGlass) 0.55f else 0.42f
                            )
                        },
                        shadow = {
                            Shadow(alpha = if (preset == LiquidGlassPreset.FloatingGlass) 0.20f else 0.16f)
                        },
                        onDrawSurface = {
                            drawRect(glassTint)
                            accentTintColor?.let { drawRect(it.copy(alpha = 0.10f)) }
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = highlightAlpha),
                                    0.42f to Color.Transparent,
                                    1f to Color.Transparent
                                )
                            )
                        }
                    )
                } else {
                    Modifier
                        .background(glassTint)
                        .then(
                            accentTintColor?.let {
                                Modifier.background(it.copy(alpha = 0.10f))
                            } ?: Modifier
                        )
                        .drawBehind {
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = highlightAlpha),
                                    0.42f to Color.Transparent,
                                    1f to Color.Transparent
                                )
                            )
                        }
                }
            )
            .border(border, shape),
        contentAlignment = contentAlignment
    ) {
        CompositionLocalProvider(
            LocalContentColor provides Color.White,
            LocalLiquidGlassDepth provides (LocalLiquidGlassDepth.current + 1)
        ) {
            content()
        }
    }
}

@Composable
fun currentLiquidGlassBackdrop(): Backdrop? = LocalLiquidGlassBackdrop.current

@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressBoost by animateFloatAsState(
        targetValue = if (pressed) 0.08f else 0f,
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquidButtonBrightness"
    )
    val shape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .clip(shape)
            .liquidPressEffect(
                onClick = onClick,
                pressedScale = 0.90f,
                interactionSource = interactionSource,
                enabled = enabled,
                role = Role.Button
            )
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.14f + pressBoost),
                    0.38f to Color.White.copy(alpha = if (outlined) 0.04f else 0.08f),
                    1f to Color(0xFF0E121B).copy(alpha = 0.14f)
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = (0.50f + pressBoost).coerceAtMost(1f)),
                        Color.White.copy(alpha = 0.08f),
                        Color.White.copy(alpha = (0.23f + pressBoost).coerceAtMost(1f))
                    )
                ),
                shape
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}
