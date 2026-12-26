package com.dynamiccore.core.ui.glass

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val SCROLL_TICK_MIN_DELTA_PX = 24f
private const val SCROLL_TICK_COOLDOWN_MS = 28L
private val DefaultInnerShadow = InnerShadow(radius = 3.dp, alpha = 0.22f)
private val DefaultLiquidButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
private val LiquidPressScaleSpring = spring<Float>(dampingRatio = 0.50f, stiffness = 450f)
private val LiquidPressTintSpring = spring<Float>(dampingRatio = 0.50f, stiffness = 300f)
private val ConvexLensBrush = Brush.verticalGradient(
    0.00f to Color.White.copy(alpha = 0.16f),
    0.55f to Color.White.copy(alpha = 0.02f),
    1.00f to Color.White.copy(alpha = 0.06f)
)

private fun createThrottledScrollObserver(tickState: MutableIntState): NestedScrollConnection =
    object : NestedScrollConnection {
        private var accumulatedDelta = 0f
        private var lastTickMs = 0L

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            val delta = abs(consumed.x) + abs(consumed.y)
            if (delta == 0f) return Offset.Zero
            accumulatedDelta += delta
            val nowMs = SystemClock.uptimeMillis()
            if (accumulatedDelta >= SCROLL_TICK_MIN_DELTA_PX && (nowMs - lastTickMs) >= SCROLL_TICK_COOLDOWN_MS) {
                accumulatedDelta = 0f
                lastTickMs = nowMs
                tickState.intValue++
            }
            return Offset.Zero
        }
    }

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
    val localScrollTick = remember { mutableIntStateOf(0) }
    val scrollObserver = remember(localScrollTick) {
        createThrottledScrollObserver(localScrollTick)
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollObserver)
                .layerBackdrop(localBackdrop),
            content = backgroundContent
        )
        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides combinedBackdrop,
            LocalLiquidGlassContentTick provides localScrollTick
        ) {
            overlayContent()
        }
    }
}

object LiquidGlassPalette {
    val Background = LiquidGlassTokens.AmbientBackgroundColor
    val Surface = LiquidGlassTokens.RegularGlass.tintColor
    val PrimaryText = Color(0xFFF7F8FA)
    val SecondaryText = Color(0xFFB8C2D0)
    val MutedText = Color(0xFF8793A4)
    val Accent = Color(0xFFA8BDD5)
    val Success = Color(0xFF9BC8B1)
}

private val LocalLiquidGlassBackdrop = compositionLocalOf<Backdrop?> { null }
private val LocalLiquidGlassAmbientBackdrop = compositionLocalOf<Backdrop?> { null }
private val LocalLiquidGlassContentTick = compositionLocalOf<MutableIntState?> { null }
private val LocalCompactGlassWindow = compositionLocalOf { false }
private val LocalLiquidGlassDepth = compositionLocalOf { 0 }
private val LocalLiquidGlassParentPreset = compositionLocalOf<LiquidGlassPreset?> { null }
private val LocalLiquidGlassParentToken = compositionLocalOf<LiquidGlassToken?> { null }

enum class LiquidGlassPreset {
    FloatingGlass,
    CardGlass,
    SheetGlass
}

fun LiquidGlassPreset.toToken(): LiquidGlassToken = when (this) {
    LiquidGlassPreset.FloatingGlass -> LiquidGlassTokens.ClearGlass
    LiquidGlassPreset.CardGlass -> LiquidGlassTokens.RegularGlass
    LiquidGlassPreset.SheetGlass -> LiquidGlassTokens.FrostedSheetGlass
}

fun LiquidGlassMaterial.toPreset(): LiquidGlassPreset = when (this) {
    LiquidGlassMaterial.ClearGlass -> LiquidGlassPreset.FloatingGlass
    LiquidGlassMaterial.RegularGlass -> LiquidGlassPreset.CardGlass
    LiquidGlassMaterial.FrostedSheetGlass -> LiquidGlassPreset.SheetGlass
}

fun LiquidGlassMaterial.toToken(): LiquidGlassToken = when (this) {
    LiquidGlassMaterial.ClearGlass -> LiquidGlassTokens.ClearGlass
    LiquidGlassMaterial.RegularGlass -> LiquidGlassTokens.RegularGlass
    LiquidGlassMaterial.FrostedSheetGlass -> LiquidGlassTokens.FrostedSheetGlass
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.liquidPressEffect(
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    pressedScale: Float = 0.94f,
    interactionSource: MutableInteractionSource? = null,
    hapticFeedbackType: HapticFeedbackType = HapticFeedbackType.TextHandleMove,
    enabled: Boolean = true,
    role: Role? = null
): Modifier {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val scaleAnim = remember { Animatable(1f) }
    LaunchedEffect(source, pressedScale) {
        val activePresses = mutableListOf<PressInteraction.Press>()
        var animJob: Job? = null
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> activePresses.add(interaction)
                is PressInteraction.Release -> activePresses.remove(interaction.press)
                is PressInteraction.Cancel -> activePresses.remove(interaction.press)
            }
            val target = if (activePresses.isNotEmpty()) pressedScale else 1f
            animJob?.cancel()
            animJob = launch {
                scaleAnim.animateTo(
                    targetValue = target,
                    animationSpec = LiquidPressScaleSpring
                )
            }
        }
    }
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
        val s = scaleAnim.value
        scaleX = s
        scaleY = s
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
    val contentScrollTick = remember { mutableIntStateOf(0) }
    val contentScrollObserver = remember(contentScrollTick) {
        createThrottledScrollObserver(contentScrollTick)
    }

    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(ambientBackdrop)
        ) {
            ambientContent()
        }
        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides ambientBackdrop,
            LocalLiquidGlassAmbientBackdrop provides ambientBackdrop
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .nestedScroll(contentScrollObserver)
                    .layerBackdrop(contentBackdrop)
            ) {
                content()
            }
        }
        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides combinedOverlayBackdrop,
            LocalLiquidGlassAmbientBackdrop provides ambientBackdrop,
            LocalLiquidGlassContentTick provides contentScrollTick
        ) {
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
fun ProvideLiquidGlassBackdrop(
    backdrop: Backdrop?,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdrop, content = content)
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    token: LiquidGlassToken? = null,
    preset: LiquidGlassPreset = LiquidGlassPreset.CardGlass,
    shape: Shape = (token ?: preset.toToken()).defaultShape,
    tintColor: Color = Color.Unspecified,
    accentTintColor: Color? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = null,
    pressedScale: Float = 0.94f,
    contentAlignment: Alignment = Alignment.Center,
    backdropEffectsEnabled: Boolean = true,
    forceClearGlassBackdrop: Boolean = false,
    backdropOverride: Backdrop? = null,
    exportedBackdrop: LayerBackdrop? = null,
    contentTick: State<Int>? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val activeToken = token ?: preset.toToken()
    val effectivePreset = activeToken.material.toPreset()
    val ambientBackdrop = LocalLiquidGlassAmbientBackdrop.current
    val overlayBackdrop = LocalLiquidGlassBackdrop.current
    val backdrop = backdropOverride ?: overlayBackdrop ?: ambientBackdrop

    val depth = LocalLiquidGlassDepth.current
    val isFloatingAtDepth1 = effectivePreset == LiquidGlassPreset.FloatingGlass && depth == 1
    val allowDirectClearBackdrop = isFloatingAtDepth1 ||
        (forceClearGlassBackdrop && effectivePreset == LiquidGlassPreset.FloatingGlass && depth >= 2)
    val resolvedBackdrop = when {
        backdropOverride != null -> backdropOverride
        allowDirectClearBackdrop -> ambientBackdrop
        else -> backdrop
    }
    val useBackdropGlass = backdropEffectsEnabled &&
        resolvedBackdrop != null &&
        (depth < 2 || forceClearGlassBackdrop) &&
        (depth == 0 || isFloatingAtDepth1 || backdropOverride != null || exportedBackdrop != null || forceClearGlassBackdrop)

    val isInteractive = onClick != null || onLongClick != null
    val interactionSource = if (isInteractive) remember { MutableInteractionSource() } else null
    val interactiveHighlight = if (isInteractive) rememberInteractiveHighlight() else null
    val pressState: State<Float>? = if (isInteractive && interactionSource != null) {
        val pressAnim = remember { Animatable(0f) }
        LaunchedEffect(interactionSource) {
            val activePresses = mutableListOf<PressInteraction.Press>()
            var animJob: Job? = null
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        activePresses.add(interaction)
                    }
                    is PressInteraction.Release -> activePresses.remove(interaction.press)
                    is PressInteraction.Cancel -> activePresses.remove(interaction.press)
                }
                val target = if (activePresses.isNotEmpty()) 1f else 0f
                animJob?.cancel()
                animJob = launch {
                    pressAnim.animateTo(
                        targetValue = target,
                        animationSpec = LiquidPressTintSpring
                    )
                }
            }
        }
        pressAnim.asState()
    } else {
        null
    }

    // Scroll freeze prevention: incremented only when root position changes >= 0.5 px and read ONLY in draw.
    val layoutTick = remember { mutableIntStateOf(0) }
    val lastRootPos = remember {
        object {
            var x = Float.NaN
            var y = Float.NaN
        }
    }

    val clickModifier = if (onClick != null || onLongClick != null) {
        Modifier.liquidPressEffect(
            onClick = onClick,
            onLongClick = onLongClick,
            pressedScale = pressedScale,
            interactionSource = interactionSource,
            enabled = enabled,
            role = role
        )
    } else Modifier

    val scrollTrackModifier = if (useBackdropGlass) {
        Modifier.onGloballyPositioned { coords ->
            val pos = coords.positionInRoot()
            if (lastRootPos.x.isNaN()) {
                lastRootPos.x = pos.x
                lastRootPos.y = pos.y
            } else if (abs(pos.x - lastRootPos.x) >= 0.5f || abs(pos.y - lastRootPos.y) >= 0.5f) {
                lastRootPos.x = pos.x
                lastRootPos.y = pos.y
                layoutTick.intValue++
            }
        }
    } else Modifier

    val resolvedTintColor = when {
        tintColor != Color.Unspecified -> tintColor
        !useBackdropGlass && (onClick != null || onLongClick != null) -> Color.White.copy(alpha = 0.08f)
        else -> activeToken.tintColor
    }
    val blurDp = activeToken.blur
    val refractionHeightDp = activeToken.refractionHeight
    val refractionAmountDp = activeToken.refractionAmount
    val chromatic = activeToken.useChromaticAberration
    val depthEffect = activeToken.useDepthEffect
    val highlightAlpha = activeToken.highlightAlpha
    val shadowAlpha = activeToken.shadowAlpha

    val shapeProvider = remember(shape) { { shape } }

    val resolvedContentTick = contentTick ?: LocalLiquidGlassContentTick.current
    val useCompactClearLens = allowDirectClearBackdrop
    val effectsProvider = remember(blurDp, refractionHeightDp, refractionAmountDp, chromatic, depthEffect, useCompactClearLens, resolvedContentTick) {
        val block: com.kyant.backdrop.BackdropEffectScope.() -> Unit = {
            @Suppress("UNUSED_VARIABLE")
            val tick = layoutTick.intValue
            @Suppress("UNUSED_VARIABLE")
            val scrollTick = resolvedContentTick?.value ?: 0
            vibrancy()
            blur(if (useCompactClearLens) 1.dp.toPx() else blurDp.toPx())
            lens(
                refractionHeight = if (useCompactClearLens) 14.dp.toPx() else refractionHeightDp.toPx(),
                refractionAmount = if (useCompactClearLens) 26.dp.toPx() else refractionAmountDp.toPx(),
                depthEffect = if (useCompactClearLens) true else depthEffect,
                chromaticAberration = if (useCompactClearLens) true else chromatic
            )
        }
        block
    }

    val highlightProvider: () -> Highlight = remember(highlightAlpha, useCompactClearLens) {
        val cachedHighlight = Highlight.Default.copy(
            alpha = if (useCompactClearLens) 0.86f else highlightAlpha
        )
        val provider: () -> Highlight = { cachedHighlight }
        provider
    }
    val shadowProvider: () -> Shadow = remember(shadowAlpha) {
        val cachedShadow = Shadow(alpha = shadowAlpha)
        val provider: () -> Shadow = { cachedShadow }
        provider
    }
    val innerShadowProvider: () -> InnerShadow = remember { { DefaultInnerShadow } }

    val surfaceDrawProvider = remember(resolvedTintColor, accentTintColor, activeToken, resolvedContentTick, isInteractive, useBackdropGlass, pressState, interactiveHighlight) {
        val subtleSheen = LiquidGlassTokens.surfaceSheenBrush(activeToken)
        val pressedTargetAlpha = activeToken.pressedTintAlpha.coerceAtLeast(resolvedTintColor.alpha)
        val block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
            @Suppress("UNUSED_VARIABLE")
            val tick = layoutTick.intValue
            @Suppress("UNUSED_VARIABLE")
            val scrollTick = resolvedContentTick?.value ?: 0
            val p = if (isInteractive) {
                maxOf(pressState?.value ?: 0f, interactiveHighlight?.pressProgress ?: 0f)
            } else {
                0f
            }
            val currentAlpha = resolvedTintColor.alpha + (pressedTargetAlpha - resolvedTintColor.alpha) * p
            drawRect(resolvedTintColor.copy(alpha = currentAlpha))
            accentTintColor?.let {
                // Never draw an opaque 100% solid accent tint even if a caller passes an un-alpha'd color
                val baseAlpha = if (it.alpha >= 0.85f) 0.16f else it.alpha
                drawRect(it.copy(alpha = (baseAlpha + p * 0.06f).coerceAtMost(0.32f)))
            }
            if (!useBackdropGlass && isInteractive) {
                drawRect(ConvexLensBrush)
            } else {
                drawRect(subtleSheen)
            }
        }
        block
    }

    val fallbackBorderStroke = remember(activeToken, isInteractive) {
        BorderStroke(
            width = 0.75.dp,
            brush = LiquidGlassTokens.specularBorderBrush(if (isInteractive) 0.50f else 0.28f)
        )
    }

    val interactiveGestureModifier = if (isInteractive && enabled && interactiveHighlight != null) {
        interactiveHighlight.gestureModifier
    } else Modifier
    val interactiveDrawModifier = if (isInteractive && enabled && interactiveHighlight != null) {
        interactiveHighlight.drawOverlayModifier
    } else Modifier

    Box(
        modifier = modifier
            .then(scrollTrackModifier)
            .then(interactiveGestureModifier)
            .then(clickModifier)
            .then(
                if (useBackdropGlass) {
                    Modifier.drawBackdrop(
                        backdrop = requireNotNull(resolvedBackdrop),
                        exportedBackdrop = exportedBackdrop,
                        shape = shapeProvider,
                        effects = effectsProvider,
                        highlight = highlightProvider,
                        shadow = shadowProvider,
                        innerShadow = innerShadowProvider,
                        onDrawSurface = surfaceDrawProvider
                    )
                } else {
                    Modifier
                        .then(
                            if (depth == 0) Modifier.shadow(
                                elevation = if (effectivePreset == LiquidGlassPreset.FloatingGlass) 6.dp else 4.dp,
                                shape = shape,
                                clip = false
                            ) else Modifier
                        )
                        .clip(shape)
                        .drawWithCache {
                            onDrawBehind {
                                surfaceDrawProvider()
                            }
                        }
                        .border(fallbackBorderStroke, shape)
                }
            )
            .then(interactiveDrawModifier),
        contentAlignment = contentAlignment
    ) {
        CompositionLocalProvider(
            LocalContentColor provides Color.White,
            LocalLiquidGlassDepth provides (depth + 1),
            LocalLiquidGlassParentPreset provides effectivePreset,
            LocalLiquidGlassParentToken provides activeToken
        ) {
            content()
        }
    }
}

@Composable
fun currentLiquidGlassBackdrop(): Backdrop? = LocalLiquidGlassBackdrop.current

@Composable
fun currentLiquidGlassAmbientBackdrop(): Backdrop? = LocalLiquidGlassAmbientBackdrop.current

@Composable
fun currentLiquidGlassContentTick(): Int = LocalLiquidGlassContentTick.current?.intValue ?: 0

@Composable
fun liquidGlassContentTickState(): androidx.compose.runtime.State<Int>? =
    LocalLiquidGlassContentTick.current

enum class LiquidButtonStyle {
    Neutral,
    Accent,
    Destructive
}

@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false,
    style: LiquidButtonStyle = LiquidButtonStyle.Neutral,
    accentColor: Color = Color(0xFF38BDF8),
    contentPadding: PaddingValues = DefaultLiquidButtonPadding,
    backdropEffectsEnabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val depth = LocalLiquidGlassDepth.current
    val resolvedTint = when {
        outlined -> Color.White.copy(alpha = 0.06f)
        depth == 1 -> when (style) {
            LiquidButtonStyle.Neutral -> Color.White.copy(alpha = 0.10f)
            LiquidButtonStyle.Accent -> accentColor.copy(alpha = 0.20f)
            LiquidButtonStyle.Destructive -> Color(0xFFFF453A).copy(alpha = 0.18f)
        }
        depth >= 2 -> Color.White.copy(alpha = 0.09f)
        else -> LiquidGlassTokens.ClearGlass.tintColor
    }
    val resolvedAccent = when {
        outlined || depth == 1 -> null
        style == LiquidButtonStyle.Accent -> accentColor.copy(alpha = 0.14f)
        style == LiquidButtonStyle.Destructive -> Color(0xFFFF453A).copy(alpha = 0.14f)
        else -> null
    }
    val resolvedContentColor = when {
        style == LiquidButtonStyle.Destructive -> Color(0xFFFF7A72)
        !enabled -> Color.White.copy(alpha = 0.62f)
        else -> Color.White
    }
    LiquidGlassSurface(
        modifier = modifier.graphicsLayer { alpha = if (enabled) 1f else 0.78f },
        token = LiquidGlassTokens.ClearGlass,
        shape = CircleShape,
        tintColor = resolvedTint,
        accentTintColor = resolvedAccent,
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        pressedScale = 0.95f,
        backdropEffectsEnabled = backdropEffectsEnabled
    ) {
        CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}
