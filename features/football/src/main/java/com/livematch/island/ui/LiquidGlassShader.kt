package com.livematch.island.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.livematch.island.AppPreferences
import com.livematch.island.TargetFps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import java.lang.reflect.Method
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object LiquidGlassDiagnostics {
    val shaderStatus = MutableStateFlow("AGSL non inizializzato")

    @Volatile
    var shaderFrameVerified = false

    fun updateStatus(status: String) {
        if (shaderStatus.value != status) {
            shaderStatus.value = status
        }
    }
}

private object FrameRateReflection {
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
            View::class.java.getMethod("setRequestedFrameRate", Float::class.javaPrimitiveType)
        }.getOrNull()
    }

    val getRequestedFrameRateMethod: Method? by lazy {
        runCatching {
            View::class.java.getMethod("getRequestedFrameRate")
        }.getOrNull()
    }
}

private object AppFrameRateTracker {
    private const val CAPACITY = 180
    private val timestampsNs = LongArray(CAPACITY)
    private var head = 0
    private var count = 0

    @Synchronized
    fun recordFrame(nowNs: Long) {
        timestampsNs[head] = nowNs
        head = (head + 1) % CAPACITY
        if (count < CAPACITY) count++
    }

    @Synchronized
    fun measureAppFps(nowNs: Long = System.nanoTime()): Int {
        if (count < 2) return 0
        val cutoffNs = nowNs - 1_000_000_000L
        var framesInWindow = 0
        var oldestNs = Long.MAX_VALUE
        var newestNs = 0L

        for (i in 0 until count) {
            val ts = timestampsNs[i]
            if (ts >= cutoffNs) {
                framesInWindow++
                if (ts < oldestNs) oldestNs = ts
                if (ts > newestNs) newestNs = ts
            }
        }
        if (framesInWindow < 2) return 0
        val spanNs = newestNs - oldestNs
        if (spanNs <= 50_000_000L) return 0
        return (((framesInWindow - 1) * 1_000_000_000.0) / spanNs)
            .roundToInt()
            .coerceAtLeast(1)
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
                runCatching { FrameRateReflection.layoutParamsBoostMethod?.invoke(lp, allowTouchBoost) }
            }
        } else {
            runCatching { FrameRateReflection.layoutParamsBoostMethod?.invoke(lp, allowTouchBoost) }
        }

        window.attributes = lp
        runCatching { FrameRateReflection.windowBoostMethod?.invoke(window, allowTouchBoost) }
    } catch (_: Throwable) {
    }
}

@SuppressLint("NewApi")
fun applyFrameRateRecursive(view: View, fps: Float) {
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
                    val current = FrameRateReflection.getRequestedFrameRateMethod?.invoke(view) as? Float
                    if (current == null || current.isNaN() || abs(current - fps) > 0.1f) {
                        FrameRateReflection.setRequestedFrameRateMethod?.invoke(view, fps)
                    }
                }
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                view.getChildAt(i)?.let { applyFrameRateRecursive(it, fps) }
            }
        }
    } catch (_: Throwable) {
    }
}

fun applyWindowFrameRate(activity: Activity, targetFps: Int) {
    try {
        applyWindowLayoutParamsFrameRate(activity, targetFps)
        if (Build.VERSION.SDK_INT >= 35) {
            activity.window?.peekDecorView()?.let { decor ->
                applyFrameRateRecursive(decor, targetFps.toFloat())
            }
        }
    } catch (_: Throwable) {
    }
}

fun applyFrameRateToComposeView(composeView: View, activity: Activity, targetFps: Int) {
    try {
        applyWindowFrameRate(activity, targetFps)
        if (Build.VERSION.SDK_INT >= 35) {
            applyFrameRateRecursive(composeView, targetFps.toFloat())
        }
    } catch (_: Throwable) {
    }
}

@Composable
fun BindFrameRateLock(targetFps: TargetFps) {
    val context = LocalContext.current
    val composeView = LocalView.current
    val activity = context as? Activity

    LaunchedEffect(activity, composeView, targetFps) {
        if (activity != null) {
            applyFrameRateToComposeView(composeView, activity, targetFps.fps)
            composeView.post {
                applyFrameRateToComposeView(composeView, activity, targetFps.fps)
            }
        }
    }

    DisposableEffect(activity, composeView, targetFps) {
        if (activity == null) return@DisposableEffect onDispose {}

        val owner = context as? LifecycleOwner
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                applyFrameRateToComposeView(composeView, activity, AppPreferences.targetFps.value.fps)
            }
        }
        runCatching { owner?.lifecycle?.addObserver(lifecycleObserver) }

        val minDrawIntervalNs = when (targetFps) {
            TargetFps.FPS_30 -> 28_000_000L
            TargetFps.FPS_60 -> 14_500_000L
            TargetFps.FPS_120 -> 0L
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
                    AppFrameRateTracker.recordFrame(nowNs)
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
            runCatching { owner?.lifecycle?.removeObserver(lifecycleObserver) }
            if (preDrawListener != null) {
                runCatching {
                    if (composeView.viewTreeObserver.isAlive) {
                        composeView.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
                    }
                }
            }
        }
    }
}

private fun readActiveDisplayHz(context: Context): Int {
    return try {
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = runCatching { (context as? Activity)?.display }.getOrNull()
            ?: dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val rate = display?.refreshRate ?: display?.mode?.refreshRate ?: 60f
        rate.roundToInt().coerceAtLeast(1)
    } catch (_: Throwable) {
        60
    }
}

@Composable
fun rememberFrameRateTelemetry(targetFps: TargetFps): Pair<Int, Int> {
    val context = LocalContext.current
    val composeView = LocalView.current
    var appFps by remember { mutableIntStateOf(0) }
    var displayHz by remember { mutableIntStateOf(readActiveDisplayHz(context)) }

    DisposableEffect(context) {
        val dm = runCatching { context.getSystemService(DisplayManager::class.java) }.getOrNull()
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                displayHz = readActiveDisplayHz(context)
            }

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                displayHz = readActiveDisplayHz(context)
            }
        }
        runCatching { dm?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { dm?.unregisterDisplayListener(displayListener) } }
    }

    LaunchedEffect(composeView, targetFps) {
        var lastReportMs = SystemClock.uptimeMillis()
        while (isActive) {
            withFrameNanos {
                runCatching { composeView.invalidate() }
            }
            val nowMs = SystemClock.uptimeMillis()
            if (nowMs - lastReportMs >= 450L) {
                appFps = AppFrameRateTracker.measureAppFps()
                displayHz = readActiveDisplayHz(context)
                lastReportMs = nowMs
            }
        }
    }

    return appFps to displayHz
}

data class GlassShapeSpec(
    val rect: Rect = Rect.Zero,
    val cornerRadiusPx: Float = 0f,
    val style: Float = 0f
)

@Suppress("UNUSED_PARAMETER")
@Composable
fun rememberLiquidGlassRenderEffect(
    shape0: GlassShapeSpec = GlassShapeSpec(),
    shape1: GlassShapeSpec = GlassShapeSpec(),
    shape2: GlassShapeSpec = GlassShapeSpec(),
    shape3: GlassShapeSpec = GlassShapeSpec(),
    shape4: GlassShapeSpec = GlassShapeSpec(),
    shape5: GlassShapeSpec = GlassShapeSpec(),
    densityPx: Float
): androidx.compose.ui.graphics.RenderEffect? = null
fun Modifier.reportBoundsInRoot(onBounds: (Rect) -> Unit): Modifier =
    this.onGloballyPositioned { coords -> onBounds(coords.boundsInRoot()) }

fun Modifier.iosGlassSurfaceBorder(
    shape: Shape,
    elevated: Boolean = false,
    pressed: Boolean = false,
    tintColor: Color = Color.Transparent
): Modifier {
    val token = if (elevated) {
        com.dynamiccore.core.ui.glass.LiquidGlassTokens.ClearGlass
    } else {
        com.dynamiccore.core.ui.glass.LiquidGlassTokens.RegularGlass
    }
    val resolvedTint = if (tintColor != Color.Transparent) tintColor else token.tintColor
    val specularAlpha = if (pressed) {
        (token.specularAlpha * 1.6f).coerceAtMost(0.92f)
    } else {
        token.specularAlpha
    }
    return this
        .clip(shape)
        .background(resolvedTint, shape)
        .background(
            com.dynamiccore.core.ui.glass.LiquidGlassTokens.surfaceSheenBrush(
                specularAlpha = specularAlpha,
                tintAlphaScale = if (pressed) 0.24f else 0.14f
            )
        )
        .border(
            width = token.borderWidth,
            brush = com.dynamiccore.core.ui.glass.LiquidGlassTokens.specularBorderBrush(specularAlpha),
            shape = shape
        )
}

fun Modifier.iosGlassFallbackSurface(
    active: Boolean,
    shape: Shape,
    tintAlpha: Float = 0.48f
): Modifier = if (!active) {
    this
} else {
    val token = com.dynamiccore.core.ui.glass.LiquidGlassTokens.RegularGlass
    this
        .clip(shape)
        .background(token.tintColor, shape)
        .background(com.dynamiccore.core.ui.glass.LiquidGlassTokens.surfaceSheenBrush(token))
        .border(
            token.borderWidth,
            com.dynamiccore.core.ui.glass.LiquidGlassTokens.specularBorderBrush(token),
            shape
        )
}

@Composable
fun LiquidFootballBackdrop(
    homeAccentHex: String,
    awayAccentHex: String
) {
    val homeColor = remember(homeAccentHex) {
        runCatching { Color(android.graphics.Color.parseColor(homeAccentHex)) }
            .getOrDefault(Color(0xFF2563EB))
    }
    val awayColor = remember(awayAccentHex) {
        runCatching { Color(android.graphics.Color.parseColor(awayAccentHex)) }
            .getOrDefault(Color(0xFFEC4899))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(com.dynamiccore.core.ui.glass.LiquidGlassTokens.AmbientBackgroundColor)
            .drawWithCache {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) {
                    return@drawWithCache onDrawBehind { }
                }
                val r1 = (w * 0.92f).coerceAtLeast(1f)
                val r2 = (w * 0.95f).coerceAtLeast(1f)
                val c1 = Offset(w * 0.14f, h * 0.18f)
                val c2 = Offset(w * 0.86f, h * 0.72f)
                val brush1 = Brush.radialGradient(
                    colors = listOf(
                        homeColor.copy(alpha = 0.56f),
                        homeColor.copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = c1,
                    radius = r1
                )
                val brush2 = Brush.radialGradient(
                    colors = listOf(
                        awayColor.copy(alpha = 0.52f),
                        awayColor.copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = c2,
                    radius = r2
                )
                val beamH = (h * 0.24f).coerceAtLeast(2f)
                val beamPivot = Offset(w * 0.5f, h * 0.25f)
                val beamTopLeft = Offset(-w * 0.25f, h * 0.08f)
                val beamSize = androidx.compose.ui.geometry.Size(w * 1.6f, beamH)
                val beamBrush = Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.30f to Color(0xFF10B981).copy(alpha = 0.14f),
                    0.50f to Color(0xFF38BDF8).copy(alpha = 0.16f),
                    0.75f to Color(0xFF6366F1).copy(alpha = 0.10f),
                    1.0f to Color.Transparent
                )
                onDrawBehind {
                    drawCircle(brush = brush1, center = c1, radius = r1)
                    drawCircle(brush = brush2, center = c2, radius = r2)
                    rotate(degrees = -22f, pivot = beamPivot) {
                        drawRoundRect(
                            brush = beamBrush,
                            topLeft = beamTopLeft,
                            size = beamSize
                        )
                    }
                }
            }
    )
}
