package com.dynamiccore.core.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Underdamped spring physics controller for Liquid Glass draggable thumbs (Switch, Slider, TabBar),
 * modeled after Kyant0/AndroidLiquidGlass DampedDragAnimation.
 */
@Stable
class DampedDragAnimation(
    private val scope: CoroutineScope,
    initialValue: Float = 0f,
    private val onDragStopped: ((finalValue: Float) -> Unit)? = null
) {
    private val valueAnim = Animatable(initialValue)
    private val pressAnim = Animatable(0f)
    private val velocityState = mutableFloatStateOf(0f)
    private val draggingState = mutableStateOf(false)
    private val pressingState = mutableStateOf(false)

    private var valueJob: Job? = null
    private var pressJob: Job? = null

    private val pressSpringSpec = spring<Float>(
        dampingRatio = 0.55f,
        stiffness = 340f
    )

    private val settleSpringSpec = spring<Float>(
        dampingRatio = 0.64f,
        stiffness = 300f
    )

    val value: Float
        get() = valueAnim.value

    val pressProgress: Float
        get() = pressAnim.value

    val velocity: Float
        get() = velocityState.floatValue

    val isDragging: Boolean
        get() = draggingState.value

    val isPressing: Boolean
        get() = pressingState.value

    val isAnimating: Boolean
        get() = valueAnim.isRunning || pressAnim.isRunning || draggingState.value || pressingState.value

    val scaleX: Float
        get() {
            val base = lerp(1f, 1.24f, pressAnim.value)
            val velStretch = (abs(velocityState.floatValue) * 0.045f).coerceIn(0f, 0.10f)
            return base + velStretch
        }

    val scaleY: Float
        get() {
            val base = lerp(1f, 1.14f, pressAnim.value)
            val velSquash = (abs(velocityState.floatValue) * 0.03f).coerceIn(0f, 0.06f)
            return (base - velSquash).coerceAtLeast(0.95f)
        }

    fun press() {
        pressingState.value = true
        pressJob?.cancel()
        pressJob = scope.launch {
            pressAnim.animateTo(1f, pressSpringSpec)
        }
    }

    fun release() {
        pressingState.value = false
        pressJob?.cancel()
        pressJob = scope.launch {
            // Ensure quick tap reaches >= 0.85f peak before relaxing so the glass drop effect is clearly visible
            if (pressAnim.value < 0.85f) {
                pressAnim.animateTo(0.95f, pressSpringSpec)
            }
            pressAnim.animateTo(0f, pressSpringSpec)
        }
    }

    fun snapValue(target: Float) {
        valueJob?.cancel()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            valueAnim.snapTo(target.coerceIn(0f, 1f))
        }
    }

    fun animateToValue(target: Float, initialVelocity: Float = 0f) {
        val clamped = target.coerceIn(0f, 1f)
        valueJob?.cancel()
        valueJob = scope.launch {
            if (!draggingState.value && pressAnim.value < 0.85f && abs(clamped - valueAnim.value) > 0.05f) {
                // Ensure programmatic/tap toggle also triggers a visible glass drop pulse
                pressJob?.cancel()
                pressJob = launch {
                    pressAnim.animateTo(0.95f, pressSpringSpec)
                    pressAnim.animateTo(0f, pressSpringSpec)
                }
            }
            valueAnim.animateTo(
                targetValue = clamped,
                animationSpec = settleSpringSpec,
                initialVelocity = initialVelocity
            )
        }
    }

    fun modifier(
        enabled: Boolean,
        travelPx: Float,
        trackWidthPx: Float,
        onTapToggle: () -> Unit,
        onValueChangedDuringDrag: ((Float) -> Unit)? = null
    ): Modifier {
        if (!enabled) return Modifier
        val safeTravel = travelPx.coerceAtLeast(1f)
        val safeWidth = trackWidthPx.coerceAtLeast(1f)

        return Modifier
            .pointerInput(enabled) {
                detectTapGestures(
                    onPress = {
                        press()
                        tryAwaitRelease()
                        if (!draggingState.value) release()
                    },
                    onTap = {
                        onTapToggle()
                    }
                )
            }
            .pointerInput(enabled, safeTravel, safeWidth) {
                var currentFrac = valueAnim.value
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        draggingState.value = true
                        press()
                        currentFrac = (offset.x / safeWidth).coerceIn(0f, 1f)
                        velocityState.floatValue = 0f
                        snapValue(currentFrac)
                        onValueChangedDuringDrag?.invoke(currentFrac)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val deltaFrac = dragAmount / safeTravel
                        velocityState.floatValue = (velocityState.floatValue * 0.6f + deltaFrac * 12f).coerceIn(-2f, 2f)
                        currentFrac = (currentFrac + deltaFrac).coerceIn(0f, 1f)
                        snapValue(currentFrac)
                        onValueChangedDuringDrag?.invoke(currentFrac)
                    },
                    onDragEnd = {
                        draggingState.value = false
                        val settleTarget = if (currentFrac >= 0.5f) 1f else 0f
                        val releaseVel = velocityState.floatValue
                        velocityState.floatValue = 0f
                        release()
                        onDragStopped?.invoke(currentFrac)
                        animateToValue(settleTarget, releaseVel)
                    },
                    onDragCancel = {
                        draggingState.value = false
                        val settleTarget = if (valueAnim.value >= 0.5f) 1f else 0f
                        velocityState.floatValue = 0f
                        release()
                        onDragStopped?.invoke(valueAnim.value)
                        animateToValue(settleTarget)
                    }
                )
            }
    }
}

@Composable
fun rememberDampedDragAnimation(
    initialValue: Float = 0f,
    onDragStopped: ((finalValue: Float) -> Unit)? = null
): DampedDragAnimation {
    val scope = rememberCoroutineScope()
    val updatedCallback = rememberUpdatedState(onDragStopped)
    return remember(scope) {
        DampedDragAnimation(
            scope = scope,
            initialValue = initialValue,
            onDragStopped = { updatedCallback.value?.invoke(it) }
        )
    }
}
