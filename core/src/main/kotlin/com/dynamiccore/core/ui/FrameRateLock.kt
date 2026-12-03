package com.dynamiccore.core.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.lang.reflect.Method
import kotlin.math.abs

private object CoreFrameRateReflection {
    val layoutParamsBoostMethod: Method? by lazy {
        runCatching {
            WindowManager.LayoutParams::class.java.getMethod(
                "setFrameRateBoostOnTouchEnabled",
                Boolean::class.javaPrimitiveType
            )
        }.getOrNull()
    }

    val windowBoostMethod: Method? by lazy {
        runCatching {
            Window::class.java.getMethod(
                "setFrameRateBoostOnTouchEnabled",
                Boolean::class.javaPrimitiveType
            )
        }.getOrNull()
    }

    val setRequestedFrameRateMethod: Method? by lazy {
        runCatching {
            View::class.java.getMethod(
                "setRequestedFrameRate",
                Float::class.javaPrimitiveType
            )
        }.getOrNull()
    }

    val getRequestedFrameRateMethod: Method? by lazy {
        runCatching {
            View::class.java.getMethod("getRequestedFrameRate")
        }.getOrNull()
    }
}

private fun selectDesiredDisplayMode(display: Display?, targetFps: Int): Display.Mode? {
    return try {
        val currentMode = display?.mode ?: return null
        val modes = display.supportedModes ?: return null
        if (modes.isEmpty()) return null

        val sameRes = modes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }
        val pool = sameRes.ifEmpty { modes.toList() }
        if (targetFps <= 30) {
            val closest30 = pool.minByOrNull { abs(it.refreshRate - 30f) }
            if (closest30 != null && closest30.refreshRate <= 35f) {
                closest30
            } else {
                pool.minByOrNull { abs(it.refreshRate - 60f) }
            }
        } else {
            pool.minByOrNull { abs(it.refreshRate - targetFps.toFloat()) }
        }
    } catch (_: Throwable) {
        null
    }
}

@SuppressLint("NewApi")
private fun applyWindowLayoutParamsFrameRate(activity: Activity, targetFps: Int) {
    try {
        val window = activity.window ?: return
        val lp = window.attributes ?: return

        val desiredMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { selectDesiredDisplayMode(activity.display, targetFps) }.getOrNull()
        } else {
            null
        }

        if (desiredMode != null) {
            lp.preferredDisplayModeId = desiredMode.modeId
        }
        lp.preferredRefreshRate = when {
            targetFps <= 30 -> if (desiredMode != null && desiredMode.refreshRate <= 35f) desiredMode.refreshRate else 30f
            desiredMode != null -> desiredMode.refreshRate
            else -> targetFps.toFloat()
        }

        val allowTouchBoost = targetFps >= 120
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                lp.setFrameRateBoostOnTouchEnabled(allowTouchBoost)
            } catch (_: Throwable) {
                runCatching { CoreFrameRateReflection.layoutParamsBoostMethod?.invoke(lp, allowTouchBoost) }
            }
        } else {
            runCatching { CoreFrameRateReflection.layoutParamsBoostMethod?.invoke(lp, allowTouchBoost) }
        }

        window.attributes = lp
        runCatching { CoreFrameRateReflection.windowBoostMethod?.invoke(window, allowTouchBoost) }
    } catch (_: Throwable) {
    }
}

@SuppressLint("NewApi")
private fun applyFrameRateRecursive(view: View, fps: Float) {
    if (fps.isNaN() || fps <= 0f) return
    try {
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                val current = view.getRequestedFrameRate()
                if (current.isNaN() || abs(current - fps) > 0.1f) {
                    view.setRequestedFrameRate(fps)
                }
            } catch (_: Throwable) {
                runCatching {
                    val current = CoreFrameRateReflection.getRequestedFrameRateMethod?.invoke(view) as? Float
                    if (current == null || current.isNaN() || abs(current - fps) > 0.1f) {
                        CoreFrameRateReflection.setRequestedFrameRateMethod?.invoke(view, fps)
                    }
                }
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                view.getChildAt(i)?.let { child -> applyFrameRateRecursive(child, fps) }
            }
        }
    } catch (_: Throwable) {
    }
}

private fun applyFrameRateToWindowAndViews(composeView: View, activity: Activity, targetFps: Int) {
    try {
        applyWindowLayoutParamsFrameRate(activity, targetFps)
        if (Build.VERSION.SDK_INT >= 35) {
            val fpsFloat = targetFps.toFloat()
            activity.window?.peekDecorView()?.let { decor ->
                applyFrameRateRecursive(decor, fpsFloat)
            }
            applyFrameRateRecursive(composeView, fpsFloat)
        }
    } catch (_: Throwable) {
    }
}

/**
 * Aggancia il blocco ARR Android 15/16 su finestra/view (solo su cambio FPS e ON_RESUME)
 * insieme a un frame pacer leggero in OnPreDrawListener per 30 e 60 FPS (disattivato a 120 FPS).
 */
@Composable
fun BindFrameRateLock(targetFps: Int) {
    val context = LocalContext.current
    val composeView = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = context as? Activity
    val currentTargetFps by rememberUpdatedState(targetFps)

    LaunchedEffect(activity, composeView, targetFps) {
        if (activity != null) {
            applyFrameRateToWindowAndViews(composeView, activity, targetFps)
            composeView.post {
                applyFrameRateToWindowAndViews(composeView, activity, currentTargetFps)
            }
        }
    }

    DisposableEffect(activity, composeView, lifecycleOwner, targetFps) {
        if (activity == null) {
            return@DisposableEffect onDispose {}
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                applyFrameRateToWindowAndViews(composeView, activity, currentTargetFps)
            }
        }
        runCatching { lifecycleOwner.lifecycle.addObserver(lifecycleObserver) }

        val minDrawIntervalNs = when {
            targetFps <= 30 -> 28_000_000L
            targetFps <= 60 -> 14_500_000L
            else -> 0L
        }

        val preDrawListener = if (minDrawIntervalNs > 0L) {
            object : ViewTreeObserver.OnPreDrawListener {
                private var lastDrawNs = 0L
                private var skippedConsecutive = 0

                override fun onPreDraw(): Boolean {
                    val nowNs = System.nanoTime()
                    if (lastDrawNs > 0L) {
                        val elapsedNs = nowNs - lastDrawNs
                        if (elapsedNs < minDrawIntervalNs && skippedConsecutive < 5) {
                            skippedConsecutive++
                            return false
                        }
                    }
                    skippedConsecutive = 0
                    lastDrawNs = nowNs
                    return true
                }
            }
        } else {
            null
        }

        if (preDrawListener != null) {
            runCatching {
                val vto = composeView.viewTreeObserver
                if (vto.isAlive) vto.addOnPreDrawListener(preDrawListener)
            }
        }

        onDispose {
            runCatching { lifecycleOwner.lifecycle.removeObserver(lifecycleObserver) }
            if (preDrawListener != null) {
                runCatching {
                    val vto = composeView.viewTreeObserver
                    if (vto.isAlive) vto.removeOnPreDrawListener(preDrawListener)
                }
            }
        }
    }
}
