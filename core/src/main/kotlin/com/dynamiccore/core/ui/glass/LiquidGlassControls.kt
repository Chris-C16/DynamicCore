package com.dynamiccore.core.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.shadow.InnerShadow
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
 * 1:1 Kyant0/AndroidLiquidGlass LiquidToggle implementation:
 * crisp iOS track & thumb at rest (zero overhead during scroll), transforming on tap or drag
 * into a refracting crystal-clear liquid drop via DampedDragAnimation + rememberCombinedBackdrop.
 */
@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkedTrackColor: Color = Color(0xFF34C759),
    uncheckedTrackColor: Color = Color(0xFF26334D),
    @Suppress("UNUSED_PARAMETER") containerColor: Color = LiquidGlassTokens.RegularGlass.tintColor
) {
    val haptic = LocalHapticFeedback.current
    val trackShape = remember { Capsule() }
    val thumbShape = remember { Capsule() }
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)

    val trackWidth = 58.dp
    val trackHeight = 30.dp
    val thumbWidth = 38.dp
    val thumbHeight = 24.dp
    val horizontalPadding = 3.dp

    val density = LocalDensity.current
    val maxTravelPx = with(density) { (trackWidth - thumbWidth - horizontalPadding * 2).toPx() }.coerceAtLeast(1f)
    val trackWidthPx = with(density) { trackWidth.toPx() }.coerceAtLeast(1f)

    val dragPreviewChecked = remember { mutableStateOf(checked) }
    val dampedDrag = rememberDampedDragAnimation(
        initialValue = if (checked) 1f else 0f,
        onDragStopped = { finalFrac ->
            val nextChecked = finalFrac >= 0.5f
            if (nextChecked != currentChecked) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                currentOnCheckedChange(nextChecked)
            }
        }
    )

    LaunchedEffect(checked) {
        if (!dampedDrag.isDragging) {
            dragPreviewChecked.value = checked
            dampedDrag.animateToValue(if (checked) 1f else 0f)
        }
    }

    val isVisualChecked = if (dampedDrag.isDragging) dragPreviewChecked.value else checked
    val targetTrackColor = if (isVisualChecked) {
        checkedTrackColor.copy(alpha = 0.90f)
    } else {
        uncheckedTrackColor.copy(alpha = 0.85f)
    }
    val trackColor by animateColorAsState(
        targetValue = targetTrackColor,
        animationSpec = tween(durationMillis = 160),
        label = "switchTrackColor"
    )
    val interactionModifier = dampedDrag.modifier(
        enabled = enabled,
        travelPx = maxTravelPx,
        trackWidthPx = trackWidthPx,
        onTapToggle = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            currentOnCheckedChange(!currentChecked)
        },
        onValueChangedDuringDrag = { frac ->
            dragPreviewChecked.value = frac >= 0.5f
        }
    )

    val trackBackdrop = rememberLayerBackdrop()
    val trackBorderBrush = remember(isVisualChecked) {
        LiquidGlassTokens.specularBorderBrush(if (isVisualChecked) 0.58f else 0.44f)
    }

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                stateDescription = if (checked) "Attivo" else "Disattivo"
            }
            .graphicsLayer { alpha = if (enabled) 1f else 0.65f }
            .then(interactionModifier),
        contentAlignment = Alignment.CenterStart
    ) {
        // Traccia unica persistente catturata in trackBackdrop (nessuno swap di subtree al tap)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(trackBackdrop)
                .clip(trackShape)
                .background(trackColor)
                .border(
                    width = 0.9.dp,
                    brush = trackBorderBrush,
                    shape = trackShape
                )
        )

        // Cursore a goccia Liquid Glass persistente con rifrazione lens() statica e scaling fluido
        Box(
            modifier = Modifier
                .padding(horizontal = horizontalPadding)
                .offset { IntOffset((maxTravelPx * dampedDrag.value).roundToInt(), 0) }
                .size(width = thumbWidth, height = thumbHeight)
                .drawBackdrop(
                    backdrop = trackBackdrop,
                    shape = { thumbShape },
                    effects = {
                        blur(0.dp.toPx())
                        lens(
                            refractionHeight = 9.dp.toPx(),
                            refractionAmount = 20.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = {
                        Highlight.Default.copy(
                            alpha = if (!isVisualChecked) 0.42f else 0.78f
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = if (!isVisualChecked) 4.dp else 7.dp,
                            alpha = if (!isVisualChecked) 0.16f else 0.24f
                        )
                    },
                    layerBlock = {
                        scaleX = dampedDrag.scaleX
                        scaleY = dampedDrag.scaleY
                    },
                    onDrawSurface = {
                        val press = dampedDrag.pressProgress
                        val targetMinAlpha = if (!isVisualChecked) 0.74f else 0.28f
                        drawRect(
                            Color.White.copy(alpha = lerp(0.90f, targetMinAlpha, press))
                        )
                    }
                )
        )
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
            .graphicsLayer { alpha = if (enabled) 1f else 0.72f }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        pressingState.value = true
                        updateActiveMorph(active = true, activateGlass = true)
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
                            scaleX = 1f + m * 0.16f
                            scaleY = 1f + m * 0.10f
                        },
                        onDrawSurface = {
                            val m = morphAnim.value
                            drawRect(Color.White.copy(alpha = 0.94f - m * 0.80f))
                        }
                    )
                    .border(
                        width = 0.9.dp,
                        brush = LiquidGlassTokens.specularBorderBrush(0.86f),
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
                            0.48f to Color.White.copy(alpha = 0.92f),
                            1f to Color(0xFFE2EBF8).copy(alpha = 0.88f)
                        )
                    )
                    .border(
                        width = 0.85.dp,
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

        // Pillola attiva luminosa in vetro SEMPRE dietro le label per zero deformazioni del testo
        Box(
            modifier = Modifier
                .offset { IntOffset(offsetAnim.value.roundToInt(), 0) }
                .width(slotWidth)
                .fillMaxHeight()
                .shadow(2.dp, pillShape, clip = false)
                .clip(pillShape)
                .background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.28f),
                        0.45f to Color.White.copy(alpha = 0.16f),
                        1f to Color.White.copy(alpha = 0.12f)
                    )
                )
                .border(
                    width = 0.9.dp,
                    brush = LiquidGlassTokens.specularBorderBrush(0.72f),
                    shape = pillShape
                )
        )

        val indication = LocalIndication.current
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
                        .clip(pillShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = indication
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
