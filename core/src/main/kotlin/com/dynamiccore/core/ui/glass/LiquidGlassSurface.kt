package com.dynamiccore.core.ui.glass

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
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
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

@Composable
fun LiquidGlassLayerHost(
    modifier: Modifier = Modifier,
    backgroundContent: @Composable BoxScope.() -> Unit,
    overlayContent: @Composable BoxScope.() -> Unit
) {
    val parentBackdrop = LocalLiquidGlassBackdrop.current
    val localBackdrop = rememberLayerBackdrop()
    val combinedBackdrop = if (parentBackdrop != null) {
        rememberCombinedBackdrop(parentBackdrop, localBackdrop)
    } else {
        localBackdrop
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(localBackdrop),
            content = backgroundContent
        )
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides combinedBackdrop) {
            overlayContent()
        }
    }
}

object LiquidGlassPalette {
    val Background = Color(0xFF050811)
    val Surface = Color(0xFF121824)
    val PrimaryText = Color(0xFFF7F8FA)
    val SecondaryText = Color(0xFFB8C2D0)
    val MutedText = Color(0xFF8793A4)
    val Accent = Color(0xFFA8BDD5)
    val Success = Color(0xFF9BC8B1)
}

private val LocalLiquidGlassBackdrop = compositionLocalOf<Backdrop?> { null }
private val LocalCompactGlassWindow = compositionLocalOf { false }
private val LocalLiquidGlassDepth = compositionLocalOf { 0 }
private val LocalLiquidGlassParentPreset = compositionLocalOf<LiquidGlassPreset?> { null }

private val IdleGlassBorderStroke = BorderStroke(
    width = 1.dp,
    Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = 0.38f),
            Color.White.copy(alpha = 0.10f),
            Color.White.copy(alpha = 0.22f)
        )
    )
)

private val NestedGlassBorderStroke = BorderStroke(
    width = 1.dp,
    Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = 0.44f),
            Color.White.copy(alpha = 0.14f),
            Color.White.copy(alpha = 0.28f)
        )
    )
)

private val IdleSurfaceTopBrush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.14f),
    0.42f to Color.White.copy(alpha = 0.02f),
    1f to Color.Transparent
)

private val FloatingHighlight = Highlight.Default.copy(alpha = 0.58f)
private val CardHighlight = Highlight.Default.copy(alpha = 0.72f)
private val FloatingShadow = Shadow(alpha = 0.18f)
private val CardShadow = Shadow(alpha = 0.16f)

enum class LiquidGlassPreset {
    FloatingGlass,
    CardGlass,
    SheetGlass
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.liquidPressEffect(
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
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
            dampingRatio = 0.48f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "liquidPressScale"
    )
    val hapticFeedback = LocalHapticFeedback.current
    val clickModifier = when {
        onClick == null && onLongClick == null -> Modifier
        onLongClick != null -> Modifier.combinedClickable(
            enabled = enabled,
            interactionSource = source,
            indication = null,
            role = role,
            onLongClick = {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongClick()
            },
            onClick = {
                onClick?.let {
                    hapticFeedback.performHapticFeedback(hapticFeedbackType)
                    it()
                }
            }
        )
        else -> Modifier.clickable(
            enabled = enabled,
            interactionSource = source,
            indication = null,
            role = role
        ) {
            hapticFeedback.performHapticFeedback(hapticFeedbackType)
            onClick?.invoke()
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
    overlay: @Composable BoxScope.(Backdrop) -> Unit = {}
) {
    val ambientBackdrop = rememberLayerBackdrop()
    val contentBackdrop = rememberLayerBackdrop()
    val combinedOverlayBackdrop = rememberCombinedBackdrop(ambientBackdrop, contentBackdrop)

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
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides combinedOverlayBackdrop) {
            overlay(combinedOverlayBackdrop)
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
    tintColor: Color = LiquidGlassPalette.Surface.copy(alpha = 0.08f),
    accentTintColor: Color? = null,
    preset: LiquidGlassPreset = LiquidGlassPreset.CardGlass,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = null,
    pressedScale: Float = 0.97f,
    contentAlignment: Alignment = Alignment.Center,
    backdropEffectsEnabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalLiquidGlassBackdrop.current
    val depth = LocalLiquidGlassDepth.current
    val parentPreset = LocalLiquidGlassParentPreset.current
    val useBackdropGlass = backdropEffectsEnabled &&
        backdrop != null &&
        (depth == 0 || (depth == 1 && preset == LiquidGlassPreset.FloatingGlass && parentPreset != LiquidGlassPreset.CardGlass))

    val pressProgress: Float
    val clickModifier: Modifier
    if (onClick != null || onLongClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val animatedPress by animateFloatAsState(
            targetValue = if (pressed) 1f else 0f,
            animationSpec = spring(
                dampingRatio = 0.48f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "liquidPressProgress"
        )
        pressProgress = animatedPress
        clickModifier = Modifier.liquidPressEffect(
            onClick = onClick,
            onLongClick = onLongClick,
            pressedScale = pressedScale,
            interactionSource = interactionSource,
            enabled = enabled,
            role = role
        )
    } else {
        pressProgress = 0f
        clickModifier = Modifier
    }

    val baseBlurDp = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 4.dp
        LiquidGlassPreset.CardGlass -> 3.dp
        LiquidGlassPreset.SheetGlass -> 22.dp
    }
    val baseRefractionHeightDp = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 14.dp
        LiquidGlassPreset.CardGlass -> 20.dp
        LiquidGlassPreset.SheetGlass -> 16.dp
    }
    val baseRefractionAmountDp = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 22.dp
        LiquidGlassPreset.CardGlass -> 28.dp
        LiquidGlassPreset.SheetGlass -> 24.dp
    }
    val baseHighlightAlpha = when (preset) {
        LiquidGlassPreset.FloatingGlass -> 0.16f
        LiquidGlassPreset.CardGlass -> 0.12f
        LiquidGlassPreset.SheetGlass -> 0.08f
    }

    val pressedTintColor = remember(tintColor, pressProgress) {
        if (pressProgress == 0f) {
            tintColor
        } else {
            tintColor.copy(
                alpha = tintColor.alpha +
                    (0.40f - tintColor.alpha).coerceAtLeast(0f) * pressProgress
            )
        }
    }
    val accentOverlayColor = remember(accentTintColor, pressProgress) {
        accentTintColor?.copy(alpha = 0.11f + pressProgress * 0.06f)
    }
    val surfaceTopBrush = if (pressProgress == 0f) {
        IdleSurfaceTopBrush
    } else {
        remember(pressProgress) {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.14f + pressProgress * 0.08f),
                0.42f to Color.White.copy(alpha = 0.02f + pressProgress * 0.02f),
                1f to Color.Transparent
            )
        }
    }
    val border = if (pressProgress == 0f) {
        if (!useBackdropGlass && depth >= 1) NestedGlassBorderStroke else IdleGlassBorderStroke
    } else {
        remember(pressProgress, useBackdropGlass, depth) {
            val topAlpha = if (!useBackdropGlass && depth >= 1) 0.44f else 0.38f
            BorderStroke(
                width = 1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = topAlpha + pressProgress * 0.10f),
                        Color.White.copy(alpha = 0.10f + pressProgress * 0.04f),
                        Color.White.copy(alpha = 0.22f + pressProgress * 0.06f)
                    )
                )
            )
        }
    }
    val useChromaticAberration = preset != LiquidGlassPreset.CardGlass
    val backdropHighlight = if (pressProgress == 0f) {
        if (preset == LiquidGlassPreset.FloatingGlass) FloatingHighlight else CardHighlight
    } else {
        remember(preset, pressProgress) {
            val baseAlpha = if (preset == LiquidGlassPreset.FloatingGlass) 0.58f else 0.72f
            Highlight.Default.copy(
                alpha = (baseAlpha + pressProgress * 0.22f).coerceAtMost(0.94f)
            )
        }
    }
    val backdropShadow = if (preset == LiquidGlassPreset.FloatingGlass) FloatingShadow else CardShadow

    val shapeProvider = remember(shape) { { shape } }
    val highlightProvider = remember(backdropHighlight) { { backdropHighlight } }
    val shadowProvider = remember(backdropShadow) { { backdropShadow } }
    val effectsProvider = remember(
        baseBlurDp,
        baseRefractionHeightDp,
        baseRefractionAmountDp,
        pressProgress,
        useChromaticAberration
    ) {
        val block: com.kyant.backdrop.BackdropEffectScope.() -> Unit = {
            vibrancy()
            blur((baseBlurDp.toPx() * (1f - pressProgress * 0.2f)).coerceAtLeast(1f))
            lens(
                refractionHeight = baseRefractionHeightDp.toPx() * (1f + pressProgress * 0.35f),
                refractionAmount = baseRefractionAmountDp.toPx() * (1f + pressProgress * 0.45f),
                chromaticAberration = useChromaticAberration
            )
        }
        block
    }
    val surfaceDrawProvider = remember(pressedTintColor, accentOverlayColor, surfaceTopBrush) {
        val block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
            drawRect(pressedTintColor)
            if (accentOverlayColor != null) {
                drawRect(accentOverlayColor)
            }
            drawRect(surfaceTopBrush)
        }
        block
    }

    Box(
        modifier = modifier
            .then(clickModifier)
            .then(
                if (useBackdropGlass) {
                    Modifier.drawBackdrop(
                        backdrop = requireNotNull(backdrop),
                        shape = shapeProvider,
                        effects = effectsProvider,
                        highlight = highlightProvider,
                        shadow = shadowProvider,
                        onDrawSurface = surfaceDrawProvider
                    )
                } else {
                    Modifier
                        .then(
                            if (depth == 0) {
                                Modifier.shadow(
                                    elevation = if (preset == LiquidGlassPreset.FloatingGlass) 6.dp else 4.dp,
                                    shape = shape,
                                    clip = false
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clip(shape)
                        .background(pressedTintColor)
                        .then(
                            accentOverlayColor?.let {
                                Modifier.background(it)
                            } ?: Modifier
                        )
                        .drawWithCache {
                            val verticalHighlight = Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.18f + pressProgress * 0.06f),
                                0.45f to Color.White.copy(alpha = 0.04f),
                                1f to Color.White.copy(alpha = 0.09f)
                            )
                            val edgeHighlight = Brush.linearGradient(
                                0f to Color.White.copy(alpha = baseHighlightAlpha + pressProgress * 0.06f),
                                0.42f to Color.Transparent,
                                1f to Color.White.copy(alpha = 0.06f)
                            )
                            onDrawBehind {
                                drawRect(verticalHighlight)
                                drawRect(edgeHighlight)
                            }
                        }
                }
            )
            .border(border, shape),
        contentAlignment = contentAlignment
    ) {
        CompositionLocalProvider(
            LocalContentColor provides Color.White,
            LocalLiquidGlassDepth provides (depth + 1),
            LocalLiquidGlassParentPreset provides preset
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
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        tintColor = LiquidGlassPalette.Surface.copy(alpha = if (outlined) 0.08f else 0.13f),
        accentTintColor = if (outlined) null else Color.White.copy(alpha = 0.06f),
        preset = LiquidGlassPreset.FloatingGlass,
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        pressedScale = 0.97f
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}