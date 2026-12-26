package com.dynamiccore.core.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Interactive additive touch highlight inspired by Kyant0/AndroidLiquidGlass.
 * Tracks exact pointer coordinates and draws an additive radial glow + base luminance boost
 * using [BlendMode.Plus] without any opaque Material ripple.
 */
@Stable
class InteractiveHighlight(
    private val scope: CoroutineScope
) {
    private val pressAnim = Animatable(0f)
    private val offsetAnim = Animatable(Offset.Zero, Offset.VectorConverter)
    private var pressJob: Job? = null
    private var offsetJob: Job? = null

    val pressProgress: Float
        get() = pressAnim.value

    val pressOffset: Offset
        get() = offsetAnim.value

    private val pressSpringSpec = spring<Float>(
        dampingRatio = 0.5f,
        stiffness = 300f
    )

    private val offsetSpringSpec = spring<Offset>(
        dampingRatio = 0.65f,
        stiffness = 400f
    )

    fun press(position: Offset) {
        offsetJob?.cancel()
        offsetJob = scope.launch {
            offsetAnim.snapTo(position)
        }
        pressJob?.cancel()
        pressJob = scope.launch {
            pressAnim.animateTo(1f, pressSpringSpec)
        }
    }

    fun moveTo(position: Offset) {
        offsetJob?.cancel()
        offsetJob = scope.launch {
            offsetAnim.animateTo(position, offsetSpringSpec)
        }
    }

    fun release() {
        pressJob?.cancel()
        pressJob = scope.launch {
            // Ensure a quick tap visibly peaks (>= 0.85f) before relaxing
            if (pressAnim.value < 0.85f) {
                pressAnim.animateTo(0.92f, pressSpringSpec)
            }
            pressAnim.animateTo(0f, pressSpringSpec)
        }
    }

    val gestureModifier: Modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            press(down.position)
            while (true) {
                val event = awaitPointerEvent()
                val pointer = event.changes.firstOrNull { it.id == down.id }
                if (pointer == null || !pointer.pressed) {
                    release()
                    break
                }
                moveTo(pointer.position)
            }
        }
    }

    private var cachedRadialCenter: Offset = Offset.Unspecified
    private var cachedRadialRadius: Float = -1f
    private var cachedRadialBrush: Brush? = null

    val drawOverlayModifier: Modifier = Modifier.drawWithContent {
        drawContent()
        val p = pressAnim.value
        if (p > 0.005f) {
            val clampedP = p.coerceIn(0f, 1f)
            // Additive base luminance
            drawRect(
                color = Color.White.copy(alpha = (0.08f * clampedP).coerceIn(0f, 1f)),
                blendMode = BlendMode.Plus
            )
            // Radial finger-tracked highlight (cached per center/radius to avoid per-frame Brush allocations)
            val center = offsetAnim.value.let { pos ->
                if (pos == Offset.Zero) Offset(size.width * 0.5f, size.height * 0.5f) else pos
            }
            val radius = (size.maxDimension * 0.75f).coerceAtLeast(24f)
            val brush = if (
                cachedRadialBrush != null &&
                cachedRadialCenter == center &&
                cachedRadialRadius == radius
            ) {
                cachedRadialBrush!!
            } else {
                Brush.radialGradient(
                    0.0f to Color.White.copy(alpha = 0.18f),
                    0.55f to Color.White.copy(alpha = 0.06f),
                    1.0f to Color.Transparent,
                    center = center,
                    radius = radius
                ).also {
                    cachedRadialCenter = center
                    cachedRadialRadius = radius
                    cachedRadialBrush = it
                }
            }
            drawRect(
                brush = brush,
                alpha = clampedP,
                blendMode = BlendMode.Plus
            )
        }
    }
}

@Composable
fun rememberInteractiveHighlight(): InteractiveHighlight {
    val scope = rememberCoroutineScope()
    return remember(scope) { InteractiveHighlight(scope) }
}
