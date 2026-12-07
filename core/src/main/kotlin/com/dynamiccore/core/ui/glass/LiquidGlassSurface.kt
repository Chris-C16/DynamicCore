package com.dynamiccore.core.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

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
    val scrollObserver = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (consumed.x != 0f || consumed.y != 0f) {
                    localScrollTick.intValue++
                }
                return Offset.Zero
            }
        }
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
    pressedScale: Float = 0.97f,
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
                    animationSpec = spring(
                        dampingRatio = 0.48f,
                        stiffness = Spring.StiffnessMediumLow
                    )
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
    val contentScrollObserver = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (consumed.x != 0f || consumed.y != 0f) {
                    contentScrollTick.intValue++
                }
                return Offset.Zero
            }
        }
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
    pressedScale: Float = 0.97f,
    contentAlignment: Alignment = Alignment.Center,
    backdropEffectsEnabled: Boolean = true,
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
    val parentPreset = LocalLiquidGlassParentPreset.current
    @Suppress("UNUSED_VARIABLE")
    val parentToken = LocalLiquidGlassParentToken.current
    val useBackdropGlass = backdropEffectsEnabled &&
        backdrop != null &&
        (depth == 0 ||
            (depth == 1 && effectivePreset == LiquidGlassPreset.FloatingGlass) ||
            (depth == 2 && effectivePreset == LiquidGlassPreset.FloatingGlass && parentPreset == LiquidGlassPreset.CardGlass))

    val interactionSource = remember { MutableInteractionSource() }
    val pressAnim = remember { Animatable(0f) }
    LaunchedEffect(interactionSource) {
        val activePresses = mutableListOf<PressInteraction.Press>()
        var animJob: Job? = null
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> activePresses.add(interaction)
                is PressInteraction.Release -> activePresses.remove(interaction.press)
                is PressInteraction.Cancel -> activePresses.remove(interaction.press)
            }
            val target = if (activePresses.isNotEmpty()) 1f else 0f
            animJob?.cancel()
            animJob = launch {
                pressAnim.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMediumLow)
                )
            }
        }
    }
    val pressState = pressAnim.asState()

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

    val resolvedTintColor = if (tintColor != Color.Unspecified) tintColor else activeToken.tintColor
    val blurDp = activeToken.blur
    val refractionHeightDp = activeToken.refractionHeight
    val refractionAmountDp = activeToken.refractionAmount
    val chromatic = activeToken.useChromaticAberration
    val depthEffect = activeToken.useDepthEffect
    val highlightAlpha = activeToken.highlightAlpha
    val shadowAlpha = activeToken.shadowAlpha

    val shapeProvider = remember(shape) { { shape } }

    val resolvedContentTick = contentTick ?: LocalLiquidGlassContentTick.current
    val effectsProvider = remember(blurDp, refractionHeightDp, refractionAmountDp, chromatic, depthEffect, resolvedContentTick) {
        val block: com.kyant.backdrop.BackdropEffectScope.() -> Unit = {
            @Suppress("UNUSED_VARIABLE")
            val tick = layoutTick.intValue
            @Suppress("UNUSED_VARIABLE")
            val scrollTick = resolvedContentTick?.value ?: 0
            val p = pressState.value
            vibrancy()
            blur((blurDp.toPx() * (1f - p * 0.20f)).coerceAtLeast(0.5f))
            lens(
                refractionHeight = refractionHeightDp.toPx() * (1f + p * 0.25f),
                refractionAmount = refractionAmountDp.toPx() * (1f + p * 0.35f),
                depthEffect = depthEffect,
                chromaticAberration = chromatic
            )
        }
        block
    }

    val highlightProvider = remember(highlightAlpha) {
        { Highlight.Default.copy(alpha = (highlightAlpha + pressState.value * 0.16f).coerceAtMost(0.95f)) }
    }
    val shadowProvider = remember(shadowAlpha) { { Shadow(alpha = shadowAlpha) } }

    val surfaceDrawProvider = remember(resolvedTintColor, accentTintColor, activeToken, resolvedContentTick) {
        val subtleSheen = LiquidGlassTokens.surfaceSheenBrush(activeToken)
        val pressedTargetAlpha = activeToken.pressedTintAlpha.coerceAtLeast(resolvedTintColor.alpha)
        val block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
            @Suppress("UNUSED_VARIABLE")
            val tick = layoutTick.intValue
            @Suppress("UNUSED_VARIABLE")
            val scrollTick = resolvedContentTick?.value ?: 0
            val p = pressState.value
            drawRect(
                resolvedTintColor.copy(
                    alpha = resolvedTintColor.alpha + (pressedTargetAlpha - resolvedTintColor.alpha) * p
                )
            )
            accentTintColor?.let { drawRect(it.copy(alpha = 0.11f + p * 0.06f)) }
            drawRect(subtleSheen)
        }
        block
    }

    val borderStroke = remember(activeToken) {
        BorderStroke(
            activeToken.borderWidth,
            LiquidGlassTokens.specularBorderBrush(activeToken)
        )
    }

    Box(
        modifier = modifier
            .then(scrollTrackModifier)
            .then(clickModifier)
            .then(
                if (useBackdropGlass) {
                    Modifier.drawBackdrop(
                        backdrop = requireNotNull(backdrop),
                        exportedBackdrop = exportedBackdrop,
                        shape = shapeProvider,
                        effects = effectsProvider,
                        highlight = highlightProvider,
                        shadow = shadowProvider,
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
                }
            )
            .border(borderStroke, shape),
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
        token = LiquidGlassTokens.ClearGlass,
        shape = RoundedCornerShape(50),
        tintColor = if (outlined) LiquidGlassTokens.InnerFieldTintColor else LiquidGlassTokens.ClearGlass.tintColor,
        accentTintColor = if (outlined) null else Color.White.copy(alpha = 0.04f),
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
