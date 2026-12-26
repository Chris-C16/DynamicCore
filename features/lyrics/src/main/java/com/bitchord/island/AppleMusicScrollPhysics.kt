package com.bitchord.island

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure, JVM-testable scroll cascade physics, depth-of-field blur/alpha curves,
 * and cross-morph timing constants for the Apple Music-style lyrics viewport.
 */
internal object AppleMusicScrollPhysics {
    const val STAGGER_STEP_MS = 36f
    const val SPRING_DAMPING_RATIO = 0.82f
    const val SPRING_STIFFNESS = 260f
    const val CROSS_MORPH_DURATION_MS = 380
    const val ACTIVE_LINE_TOP_ANCHOR_FRACTION = 0.25f

    const val MAX_BLUR_BUCKET_PX = 32f
    const val BLUR_BUCKET_STEP_PX = 1f

    fun computeStaggerDelayMs(
        distanceFromActive: Int,
        maxStaggerRows: Int = 5
    ): Float {
        val clampedRows = abs(distanceFromActive).coerceIn(0, maxStaggerRows.coerceAtLeast(0))
        return clampedRows * STAGGER_STEP_MS
    }

    fun computeDepthBlurDp(
        distanceFromActive: Int,
        isUserScrolling: Boolean
    ): Float {
        val distance = abs(distanceFromActive)
        if (isUserScrolling || distance == 0) return 0f
        return when (distance) {
            1 -> 1.5f
            2 -> 3.5f
            3 -> 5.5f
            else -> 7.5f
        }
    }

    fun computeDepthAlpha(
        distanceFromActive: Int,
        isUserScrolling: Boolean
    ): Float {
        val distance = abs(distanceFromActive)
        if (distance == 0) return 1.0f
        if (isUserScrolling) return 0.85f
        return when (distance) {
            1 -> 0.45f
            2 -> 0.30f
            3 -> 0.20f
            else -> 0.13f
        }
    }

    fun quantizeBlurBucketPx(blurPx: Float): Float {
        if (!blurPx.isFinite() || blurPx < 0.5f) return 0f
        val clamped = blurPx.coerceAtMost(MAX_BLUR_BUCKET_PX)
        return (clamped / BLUR_BUCKET_STEP_PX).roundToInt() * BLUR_BUCKET_STEP_PX
    }

    fun computeTopAnchorOffsetPx(viewportHeightPx: Int): Int {
        return (viewportHeightPx.coerceAtLeast(0) * ACTIVE_LINE_TOP_ANCHOR_FRACTION).roundToInt()
    }
}
