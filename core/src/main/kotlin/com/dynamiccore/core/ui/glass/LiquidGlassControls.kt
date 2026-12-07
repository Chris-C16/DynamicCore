package com.dynamiccore.core.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class LiquidGlassEdge {
    Top,
    Bottom
}

/**
 * Soft progressive scroll-edge blur and fade for content passing underneath top/bottom bars.
 * When [backdrop] is null, renders only the lightweight vector gradient fade without offscreen passes.
 */
@Composable
fun LiquidGlassScrollEdgeFade(
    backdrop: Backdrop?,
    edge: LiquidGlassEdge,
    height: Dp,
    modifier: Modifier = Modifier,
    blurRadius: Dp = 12.dp,
    tintColor: Color = LiquidGlassTokens.AmbientBackgroundColor,
    maxTintAlpha: Float = 0.48f
) {
    val maskBrush = remember(edge) {
        when (edge) {
            LiquidGlassEdge.Top -> Brush.verticalGradient(
                0f to Color.Black,
                0.42f to Color.Black.copy(alpha = 0.88f),
                0.76f to Color.Black.copy(alpha = 0.34f),
                1f to Color.Transparent
            )
            LiquidGlassEdge.Bottom -> Brush.verticalGradient(
                0f to Color.Transparent,
                0.24f to Color.Black.copy(alpha = 0.34f),
                0.58f to Color.Black.copy(alpha = 0.88f),
                1f to Color.Black
            )
        }
    }
    val tintBrush = remember(edge, tintColor, maxTintAlpha) {
        when (edge) {
            LiquidGlassEdge.Top -> Brush.verticalGradient(
                0f to tintColor.copy(alpha = maxTintAlpha),
                0.55f to tintColor.copy(alpha = maxTintAlpha * 0.42f),
                1f to Color.Transparent
            )
            LiquidGlassEdge.Bottom -> Brush.verticalGradient(
                0f to Color.Transparent,
                0.45f to tintColor.copy(alpha = maxTintAlpha * 0.42f),
                1f to tintColor.copy(alpha = maxTintAlpha)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        if (backdrop != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = maskBrush, blendMode = BlendMode.DstIn)
                    }
                    .drawPlainBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            blur(blurRadius.toPx(), TileMode.Clamp)
                        }
                    )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tintBrush)
        )
    }
}

/**
 * Lightweight vector Switch at rest (zero drawBackdrop passes during list scroll).
 * Activates translucent Liquid Glass + Shader 2 + velocity jelly stretch during press/drag.
 */
@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkedTrackColor: Color = Color(0xFF34C759),
    uncheckedTrackColor: Color = LiquidGlassTokens.ControlTrackRestColor
) {
    val haptic = LocalHapticFeedback.current
    val trackShape = remember { Capsule() }
    val thumbShape = remember { Capsule() }
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)

    val scope = rememberCoroutineScope()
    val pressingState = remember { mutableStateOf(false) }
    val draggingState = remember { mutableStateOf(false) }
    var useLiveGlass by remember { mutableStateOf(false) }
    val dragPreviewChecked = remember { mutableStateOf(checked) }

    val fractionAnim = remember { Animatable(if (checked) 1f else 0f) }
    val morphAnim = remember { Animatable(0f) }
    val morphJobRef = remember { arrayOfNulls<Job>(1) }

    LaunchedEffect(checked) {
        if (!draggingState.value) {
            fractionAnim.animateTo(
                targetValue = if (checked) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = 0.56f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    fun updateActiveMorph(active: Boolean, activateGlass: Boolean = false) {
        if (activateGlass) useLiveGlass = true
        morphJobRef[0]?.cancel()
        morphJobRef[0] = scope.launch {
            morphAnim.animateTo(
                targetValue = if (active && enabled) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = 0.52f,
                    stiffness = 360f
                )
            )
            if (!draggingState.value) {
                useLiveGlass = false
            }
        }
    }

    val isVisualChecked = if (draggingState.value) dragPreviewChecked.value else checked
    val trackColor by animateColorAsState(
        targetValue = if (isVisualChecked) checkedTrackColor else uncheckedTrackColor,
        animationSpec = tween(180),
        label = "liquidSwitchTrackColor"
    )

    val trackWidth = 58.dp
    val trackHeight = 30.dp
    val thumbWidth = 34.dp
    val thumbHeight = 24.dp
    val horizontalPadding = 3.dp

    val density = LocalDensity.current
    val maxTravelPx = with(density) { (trackWidth - thumbWidth - horizontalPadding * 2).toPx() }.coerceAtLeast(1f)
    val trackWidthPx = with(density) { trackWidth.toPx() }.coerceAtLeast(1f)

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                stateDescription = if (checked) "Attivo" else "Disattivo"
            }
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        pressingState.value = true
                        updateActiveMorph(active = true, activateGlass = false)
                        tryAwaitRelease()
                        pressingState.value = false
                        if (!draggingState.value) updateActiveMorph(active = false)
                    },
                    onTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnCheckedChange(!currentChecked)
                    }
                )
            }
            .pointerInput(enabled, maxTravelPx, trackWidthPx) {
                if (!enabled) return@pointerInput
                var currentFrac = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        draggingState.value = true
                        updateActiveMorph(active = true, activateGlass = true)
                        currentFrac = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        dragPreviewChecked.value = currentFrac >= 0.5f
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            fractionAnim.snapTo(currentFrac)
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        currentFrac = (currentFrac + dragAmount / maxTravelPx).coerceIn(0f, 1f)
                        dragPreviewChecked.value = currentFrac >= 0.5f
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            fractionAnim.snapTo(currentFrac)
                        }
                    },
                    onDragEnd = {
                        val nextChecked = currentFrac >= 0.5f
                        draggingState.value = false
                        if (!pressingState.value) updateActiveMorph(false)
                        if (nextChecked != currentChecked) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnCheckedChange(nextChecked)
                        }
                        scope.launch {
                            fractionAnim.animateTo(
                                targetValue = if (nextChecked) 1f else 0f,
                                animationSpec = spring(dampingRatio = 0.52f, stiffness = 360f)
                            )
                        }
                    },
                    onDragCancel = {
                        draggingState.value = false
                        if (!pressingState.value) updateActiveMorph(false)
                        scope.launch {
                            fractionAnim.animateTo(
                                targetValue = if (currentChecked) 1f else 0f,
                                animationSpec = spring(dampingRatio = 0.52f, stiffness = 360f)
                            )
                        }
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        if (useLiveGlass) {
            val ambientBackdrop = currentLiquidGlassAmbientBackdrop() ?: currentLiquidGlassBackdrop()
            val trackBackdrop = rememberLayerBackdrop()
            val thumbBackdrop = if (ambientBackdrop != null) {
                rememberCombinedBackdrop(ambientBackdrop, trackBackdrop)
            } else {
                trackBackdrop
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(trackBackdrop)
                    .clip(trackShape)
                    .background(trackColor)
                    .border(
                        width = LiquidGlassTokens.ClearGlass.borderWidth * 0.7f,
                        brush = LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.ClearGlass.specularAlpha * 0.7f),
                        shape = trackShape
                    )
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = horizontalPadding)
                    .offset { IntOffset((maxTravelPx * fractionAnim.value).roundToInt(), 0) }
                    .size(width = thumbWidth, height = thumbHeight)
                    .drawBackdrop(
                        backdrop = thumbBackdrop,
                        shape = { thumbShape },
                        effects = {
                            val m = morphAnim.value
                            vibrancy()
                            lens(
                                refractionHeight = (7.dp + 3.dp * m).toPx(),
                                refractionAmount = (10.dp + 6.dp * m).toPx(),
                                depthEffect = true,
                                chromaticAberration = false
                            )
                        },
                        highlight = { Highlight.Default.copy(alpha = 0.78f) },
                        shadow = { Shadow(alpha = 0.20f) },
                        layerBlock = {
                            val m = morphAnim.value
                            scaleX = 1f + m * 0.14f
                            scaleY = 1f + m * 0.12f
                        },
                        onDrawSurface = {
                            val m = morphAnim.value
                            drawRect(Color.White.copy(alpha = 0.94f - m * 0.78f))
                        }
                    )
                    .border(
                        width = 0.75.dp,
                        brush = LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.ClearGlass),
                        shape = thumbShape
                    )
            )
        } else {
            // Fast vector path at rest: zero backdrop captures or shaders
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(trackShape)
                    .background(trackColor)
                    .border(
                        width = LiquidGlassTokens.ClearGlass.borderWidth * 0.7f,
                        brush = LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.ClearGlass.specularAlpha * 0.7f),
                        shape = trackShape
                    )
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = horizontalPadding)
                    .offset { IntOffset((maxTravelPx * fractionAnim.value).roundToInt(), 0) }
                    .size(width = thumbWidth, height = thumbHeight)
                    .graphicsLayer {
                        val m = morphAnim.value
                        scaleX = 1f + m * 0.10f
                        scaleY = 1f + m * 0.08f
                    }
                    .shadow(3.dp, thumbShape, clip = false)
                    .clip(thumbShape)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.White,
                            0.65f to LiquidGlassTokens.ControlThumbRestColor,
                            1f to Color(0xFFE6ECF5)
                        )
                    )
                    .border(
                        width = LiquidGlassTokens.ClearGlass.borderWidth * 0.65f,
                        brush = LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.ClearGlass),
                        shape = thumbShape
                    )
            )
        }
    }
}

/**
 * Lightweight vector Slider at rest (zero drawBackdrop passes during list scroll).
 * Activates translucent Liquid Glass + Shader 2 + velocity jelly stretch during press/drag.
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    activeTrackColor: Color = Color(0xFF38BDF8),
    inactiveTrackColor: Color = LiquidGlassTokens.ControlTrackRestColor
) {
    val trackShape = remember { Capsule() }
    val thumbShape = remember { Capsule() }
    val currentValueRange by rememberUpdatedState(valueRange)
    val currentSteps by rememberUpdatedState(steps)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    val scope = rememberCoroutineScope()
    val pressingState = remember { mutableStateOf(false) }
    val draggingState = remember { mutableStateOf(false) }
    var useLiveGlass by remember { mutableStateOf(false) }
    val morphAnim = remember { Animatable(0f) }
    val morphJobRef = remember { arrayOfNulls<Job>(1) }

    fun updateActiveMorph(active: Boolean, activateGlass: Boolean = false) {
        if (activateGlass) useLiveGlass = true
        morphJobRef[0]?.cancel()
        morphJobRef[0] = scope.launch {
            morphAnim.animateTo(
                targetValue = if (active && enabled) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = 0.52f,
                    stiffness = 360f
                )
            )
            if (!draggingState.value) {
                useLiveGlass = false
            }
        }
    }

    fun snapValue(fraction: Float): Float {
        val range = currentValueRange
        val clamped = fraction.coerceIn(0f, 1f)
        val snappedFraction = if (currentSteps > 0) {
            val segments = currentSteps + 1
            (clamped * segments).roundToInt().toFloat() / segments.toFloat()
        } else {
            clamped
        }
        return range.start + snappedFraction * (range.endInclusive - range.start)
    }

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        pressingState.value = true
                        updateActiveMorph(active = true, activateGlass = false)
                        tryAwaitRelease()
                        pressingState.value = false
                        if (!draggingState.value) updateActiveMorph(active = false)
                    },
                    onTap = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        currentOnValueChange(snapValue(offset.x / w))
                    }
                )
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var dragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        draggingState.value = true
                        updateActiveMorph(active = true, activateGlass = true)
                        dragX = offset.x
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        currentOnValueChange(snapValue(dragX / w))
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        currentOnValueChange(snapValue(dragX / w))
                    },
                    onDragEnd = {
                        draggingState.value = false
                        if (!pressingState.value) updateActiveMorph(false)
                    },
                    onDragCancel = {
                        draggingState.value = false
                        if (!pressingState.value) updateActiveMorph(false)
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val thumbWidth = 34.dp
        val thumbHeight = 22.dp
        val travel = (maxWidth - thumbWidth).coerceAtLeast(0.dp)
        val travelPx = with(density) { travel.toPx() }

        if (useLiveGlass) {
            val ambientBackdrop = currentLiquidGlassAmbientBackdrop() ?: currentLiquidGlassBackdrop()
            val trackBackdrop = rememberLayerBackdrop()
            val thumbBackdrop = if (ambientBackdrop != null) {
                rememberCombinedBackdrop(ambientBackdrop, trackBackdrop)
            } else {
                trackBackdrop
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .layerBackdrop(trackBackdrop),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(trackShape)
                        .background(inactiveTrackColor)
                )
                Box(
                    modifier = Modifier
                        .width(thumbWidth / 2 + travel * fraction)
                        .height(6.dp)
                        .clip(trackShape)
                        .background(activeTrackColor)
                )
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset((travelPx * fraction).roundToInt(), 0) }
                    .size(width = thumbWidth, height = thumbHeight)
                    .drawBackdrop(
                        backdrop = thumbBackdrop,
                        shape = { thumbShape },
                        effects = {
                            val m = morphAnim.value
                            vibrancy()
                            lens(
                                refractionHeight = (8.dp + 3.dp * m).toPx(),
                                refractionAmount = (10.dp + 6.dp * m).toPx(),
                                depthEffect = true,
                                chromaticAberration = false
                            )
                        },
                        highlight = { Highlight.Default.copy(alpha = 0.80f) },
                        shadow = { Shadow(alpha = 0.20f) },
                        layerBlock = {
                            val m = morphAnim.value
                            scaleX = 1f + m * 0.14f
                            scaleY = 1f + m * 0.12f
                        },
                        onDrawSurface = {
                            val m = morphAnim.value
                            drawRect(Color.White.copy(alpha = 0.94f - m * 0.80f))
                        }
                    )
                    .border(
                        width = 0.75.dp,
                        brush = LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.ClearGlass),
                        shape = thumbShape
                    )
            )
        } else {
            // Fast vector path at rest
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(trackShape)
                        .background(inactiveTrackColor)
                )
                Box(
                    modifier = Modifier
                        .width(thumbWidth / 2 + travel * fraction)
                        .height(6.dp)
                        .clip(trackShape)
                        .background(activeTrackColor)
                )
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset((travelPx * fraction).roundToInt(), 0) }
                    .size(width = thumbWidth, height = thumbHeight)
                    .graphicsLayer {
                        val m = morphAnim.value
                        scaleX = 1f + m * 0.10f
                        scaleY = 1f + m * 0.08f
                    }
                    .shadow(3.dp, thumbShape, clip = false)
                    .clip(thumbShape)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.White,
                            0.65f to LiquidGlassTokens.ControlThumbRestColor,
                            1f to Color(0xFFE6ECF5)
                        )
                    )
                    .border(
                        width = LiquidGlassTokens.ClearGlass.borderWidth * 0.65f,
                        brush = LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.ClearGlass),
                        shape = thumbShape
                    )
            )
        }
    }
}

/**
 * Clean Segmented Control with crisp labels on top and smooth spring indicator behind them
 * (zero lens distortion or tearing on segment text).
 */
@Composable
fun LiquidGlassSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val shape = remember { RoundedCornerShape(14.dp) }
    val pillShape = remember { LiquidGlassTokens.concentricShape(14.dp, 2.dp) }
    val count = options.size.coerceAtLeast(1)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex.coerceIn(0, count - 1))
    val currentOnSelect by rememberUpdatedState(onSelect)

    val scope = rememberCoroutineScope()
    val draggingState = remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(shape)
            .background(LiquidGlassTokens.RegularGlass.tintColor)
            .border(
                width = LiquidGlassTokens.RegularGlass.borderWidth,
                brush = LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.RegularGlass),
                shape = shape
            )
            .padding(2.dp)
    ) {
        val slotWidth = maxWidth / count
        val density = LocalDensity.current
        val slotWidthPx = with(density) { slotWidth.toPx() }.coerceAtLeast(1f)
        val maxOffsetPx = (slotWidthPx * (count - 1)).coerceAtLeast(0f)

        val offsetAnim = remember { Animatable(slotWidthPx * currentSelectedIndex) }

        LaunchedEffect(currentSelectedIndex, slotWidthPx) {
            if (!draggingState.value) {
                offsetAnim.animateTo(
                    targetValue = slotWidthPx * currentSelectedIndex,
                    animationSpec = spring(
                        dampingRatio = 0.56f,
                        stiffness = 340f
                    )
                )
            }
        }

        val dragModifier = Modifier.pointerInput(count, slotWidthPx, maxOffsetPx) {
            fun selectForX(centerX: Float) {
                val idx = (centerX / slotWidthPx).toInt().coerceIn(0, count - 1)
                if (idx != currentSelectedIndex) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnSelect(idx)
                }
            }
            var currentDragPx = 0f
            detectHorizontalDragGestures(
                onDragStart = { offset ->
                    draggingState.value = true
                    currentDragPx = (offset.x - slotWidthPx / 2f).coerceIn(0f, maxOffsetPx)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        offsetAnim.snapTo(currentDragPx)
                    }
                    selectForX(offset.x)
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    currentDragPx = (currentDragPx + dragAmount).coerceIn(0f, maxOffsetPx)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        offsetAnim.snapTo(currentDragPx)
                    }
                    selectForX(currentDragPx + slotWidthPx / 2f)
                },
                onDragEnd = {
                    draggingState.value = false
                    scope.launch {
                        offsetAnim.animateTo(
                            targetValue = slotWidthPx * currentSelectedIndex,
                            animationSpec = spring(dampingRatio = 0.56f, stiffness = 340f)
                        )
                    }
                },
                onDragCancel = {
                    draggingState.value = false
                    scope.launch {
                        offsetAnim.animateTo(
                            targetValue = slotWidthPx * currentSelectedIndex,
                            animationSpec = spring(dampingRatio = 0.56f, stiffness = 340f)
                        )
                    }
                }
            )
        }

        // Pillola attiva SEMPRE dietro le label per zero deformazioni/sdoppiamenti del testo
        Box(
            modifier = Modifier
                .offset { IntOffset(offsetAnim.value.roundToInt(), 0) }
                .width(slotWidth)
                .fillMaxHeight()
                .clip(pillShape)
                .background(Color.White.copy(alpha = 0.16f))
                .border(
                    width = 0.8.dp,
                    brush = LiquidGlassTokens.specularBorderBrush(0.46f),
                    shape = pillShape
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .then(dragModifier)
        ) {
            options.forEachIndexed { index, label ->
                val active = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (index != selectedIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(index)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        letterSpacing = (-0.15).sp,
                        color = if (active) Color.White else Color.White.copy(alpha = 0.68f)
                    )
                }
            }
        }
    }
}
