package com.bitchord.island

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.LruCache
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.material3.IconButton
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.dynamiccore.core.ui.glass.LiquidGlassPreset
import com.dynamiccore.core.ui.glass.LiquidGlassLayerHost
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassToken
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.currentLiquidGlassAmbientBackdrop
import com.dynamiccore.core.ui.glass.currentLiquidGlassBackdrop
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.reflect.Method
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

// ------------------------------------------------------------
// 1. Diagnostica & Blocco Frame Rate Reale (30 / 60 / 120 FPS â€” Default 60)
// ------------------------------------------------------------

private object LiquidGlassDiagnostics {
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
        try {
            WindowManager.LayoutParams::class.java.getMethod(
                "setFrameRateBoostOnTouchEnabled",
                Boolean::class.javaPrimitiveType
            )
        } catch (_: Throwable) {
            null
        }
    }

    val windowBoostMethod: Method? by lazy {
        try {
            Window::class.java.getMethod(
                "setFrameRateBoostOnTouchEnabled",
                Boolean::class.javaPrimitiveType
            )
        } catch (_: Throwable) {
            null
        }
    }

    val setRequestedFrameRateMethod: Method? by lazy {
        try {
            View::class.java.getMethod(
                "setRequestedFrameRate",
                Float::class.javaPrimitiveType
            )
        } catch (_: Throwable) {
            null
        }
    }

    val getRequestedFrameRateMethod: Method? by lazy {
        try {
            View::class.java.getMethod("getRequestedFrameRate")
        } catch (_: Throwable) {
            null
        }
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
                // 60 Hz Ã¨ divisore esatto di 30 FPS (mai 120 Hz)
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
            try {
                selectDesiredDisplayMode(activity.display, targetFps)
            } catch (_: Throwable) {
                null
            }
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
            } catch (t: Throwable) {
                try {
                    FrameRateReflection.layoutParamsBoostMethod?.invoke(lp, allowTouchBoost)
                } catch (_: Throwable) {
                    Log.w("LiquidGlassFPS", "LayoutParams touchBoost fallback skipped: ${t.message}")
                }
            }
        } else {
            try {
                FrameRateReflection.layoutParamsBoostMethod?.invoke(lp, allowTouchBoost)
            } catch (_: Throwable) {
            }
        }

        window.attributes = lp

        // Verifica anche eventuale mirror su Window (OEM / Android 15+)
        try {
            FrameRateReflection.windowBoostMethod?.invoke(window, allowTouchBoost)
        } catch (_: Throwable) {
        }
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
                try {
                    val setter = FrameRateReflection.setRequestedFrameRateMethod
                    val getter = FrameRateReflection.getRequestedFrameRateMethod
                    val current = getter?.invoke(view) as? Float
                    if (current == null || current.isNaN() || abs(current - fps) > 0.1f) {
                        setter?.invoke(view, fps)
                    }
                } catch (_: Throwable) {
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

/**
 * Aggancia sia il blocco ARR Android 15/16 sia un vero Frame Pacer lato app in OnPreDrawListener:
 * anche se HyperOS forza il pannello a 120 Hz fissi, 30 FPS e 60 FPS limitano realmente i draw
 * e il carico GPU/CPU al tetto scelto, tracciando gli FPS effettivi resi dall'app.
 */
@Composable
fun BindFrameRateLock(targetFps: TargetFps) {
    val context = LocalContext.current
    val composeView = LocalView.current
    val activity = context as? Activity

    LaunchedEffect(activity, composeView, targetFps) {
        if (activity != null) {
            try {
                applyFrameRateToComposeView(composeView, activity, targetFps.fps)
                composeView.post {
                    try {
                        applyFrameRateToComposeView(composeView, activity, targetFps.fps)
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    DisposableEffect(activity, composeView, targetFps) {
        if (activity == null) {
            return@DisposableEffect onDispose {}
        }

        val owner = context as? LifecycleOwner
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                try {
                    applyFrameRateToComposeView(composeView, activity, AppPreferences.targetFps.value.fps)
                } catch (_: Throwable) {
                }
            }
        }
        try {
            owner?.lifecycle?.addObserver(lifecycleObserver)
        } catch (_: Throwable) {
        }

        val minDrawIntervalNs = when (targetFps) {
            TargetFps.FPS_30 -> 28_000_000L // ~30 FPS (su 60 Hz o 120 Hz)
            TargetFps.FPS_60 -> 14_500_000L // ~60 FPS (su 120 Hz)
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
            try {
                val vto = composeView.viewTreeObserver
                if (vto.isAlive) {
                    vto.addOnPreDrawListener(preDrawListener)
                }
            } catch (_: Throwable) {
            }
        }

        onDispose {
            try {
                owner?.lifecycle?.removeObserver(lifecycleObserver)
            } catch (_: Throwable) {
            }
            if (preDrawListener != null) {
                try {
                    if (composeView.viewTreeObserver.isAlive) {
                        composeView.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }
}

private fun readActiveDisplayHz(context: Context): Int {
    return try {
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = try {
            (context as? Activity)?.display
        } catch (_: Throwable) {
            null
        } ?: dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val rate = display?.refreshRate ?: display?.mode?.refreshRate ?: 60f
        rate.roundToInt().coerceAtLeast(1)
    } catch (_: Throwable) {
        60
    }
}

/**
 * Telemetria in tempo reale per `Impostazioni & Stato`:
 * mantiene vivo un ciclo leggero di invalidazione View (solo mentre il modale Ã¨ visibile)
 * cosÃ¬ `AppFrameRateTracker` misura gli FPS effettivamente renderizzati dall'app sotto il pacer
 * e `displayHz` legge la frequenza hardware attiva del pannello.
 */
@Composable
fun rememberFrameRateTelemetry(targetFps: TargetFps): Pair<Int, Int> {
    val context = LocalContext.current
    val composeView = LocalView.current
    var appFps by remember { mutableIntStateOf(0) }
    var displayHz by remember { mutableIntStateOf(readActiveDisplayHz(context)) }

    DisposableEffect(context) {
        val dm = try {
            context.getSystemService(DisplayManager::class.java)
        } catch (_: Throwable) {
            null
        }
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                displayHz = readActiveDisplayHz(context)
            }

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                displayHz = readActiveDisplayHz(context)
            }
        }
        try {
            dm?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        } catch (_: Throwable) {
        }
        onDispose {
            try {
                dm?.unregisterDisplayListener(displayListener)
            } catch (_: Throwable) {
            }
        }
    }

    val isResumed = rememberIsLifecycleResumed()
    LaunchedEffect(composeView, targetFps, isResumed) {
        if (!isResumed) return@LaunchedEffect
        var lastReportMs = SystemClock.uptimeMillis()
        while (isActive && isResumed) {
            withFrameNanos {
                // Mantiene attivo il flusso di controllo preDraw senza ricomposizioni Compose
                try {
                    composeView.invalidate()
                } catch (_: Throwable) {
                }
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

private data class GlassShapeSpec(
    val rect: Rect = Rect.Zero,
    val cornerRadiusPx: Float = 0f,
    val style: Float = 0f
)

private fun safeBlurRenderEffect(radiusPx: Float): androidx.compose.ui.graphics.RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || radiusPx < 0.5f) return null
    return try {
        RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.DECAL).asComposeRenderEffect()
    } catch (t: Throwable) {
        Log.e("LiquidGlass", "createBlurEffect failed: ${t.message}", t)
        null
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun rememberLiquidGlassRenderEffect(
    shape0: GlassShapeSpec = GlassShapeSpec(),
    shape1: GlassShapeSpec = GlassShapeSpec(),
    shape2: GlassShapeSpec = GlassShapeSpec(),
    shape3: GlassShapeSpec = GlassShapeSpec(),
    shape4: GlassShapeSpec = GlassShapeSpec(),
    shape5: GlassShapeSpec = GlassShapeSpec(),
    densityPx: Float
): androidx.compose.ui.graphics.RenderEffect? = null

private fun Modifier.reportBoundsInRoot(onBounds: (Rect) -> Unit): Modifier =
    this.onGloballyPositioned { coords ->
        onBounds(coords.boundsInRoot())
    }

// ------------------------------------------------------------
// 3. Stili Testo & Modificatore Pulsanti Crystal Glass
// ------------------------------------------------------------
private val GlassTextShadowStyle = TextStyle(
    shadow = Shadow(
        color = Color.Black.copy(alpha = 0.44f),
        offset = Offset(0f, 1.5f),
        blurRadius = 6f
    )
)

private val IosGlassButtonConvexBrush = Brush.verticalGradient(
    0.00f to Color.White.copy(alpha = 0.14f),
    0.48f to Color.White.copy(alpha = 0.06f),
    1.00f to Color.White.copy(alpha = 0.03f)
)
private val SplashBackdropBrush = Brush.verticalGradient(
    listOf(Color(0xFF15122B), Color(0xFF0B0A16), Color(0xFF06060C))
)
private val SplashIconShape = RoundedCornerShape(30.dp)
private val PlayerCoverShape = RoundedCornerShape(10.dp)
private val PlayerCtaShape = RoundedCornerShape(50.dp)
private val PlayerDockShape = RoundedCornerShape(30.dp)
private val PlayerSyncChipShape = RoundedCornerShape(15.dp)
private val PlayerMenuShape = RoundedCornerShape(26.dp)
private val PlayerMenuItemShape = RoundedCornerShape(18.dp)

fun Modifier.iosGlassButton(
    shape: Shape = CircleShape,
    elevated: Boolean = false,
    pressed: Boolean = false,
    tintColor: Color = Color.Transparent
): Modifier {
    val token = if (elevated) LiquidGlassTokens.ClearGlass else LiquidGlassTokens.RegularGlass
    val resolvedTint = if (tintColor != Color.Transparent) tintColor else token.tintColor
    val specularAlpha = if (pressed) 0.95f else token.specularAlpha.coerceAtLeast(0.65f)
    return this
        .clip(shape)
        .background(resolvedTint, shape)
        .background(IosGlassButtonConvexBrush, shape)
        .then(
            if (pressed) Modifier.background(Color.White.copy(alpha = 0.22f), shape)
            else Modifier
        )
        .border(
            width = 1.dp,
            brush = LiquidGlassTokens.specularBorderBrush(specularAlpha),
            shape = shape
        )
}

private fun Modifier.iosGlassFallbackSurface(
    active: Boolean,
    shape: Shape,
    tintAlpha: Float = 0.42f
): Modifier = if (!active) {
    this
} else {
    val token = LiquidGlassTokens.RegularGlass
    this
        .clip(shape)
        .background(token.tintColor, shape)
        .background(LiquidGlassTokens.surfaceSheenBrush(token))
        .border(token.borderWidth, LiquidGlassTokens.specularBorderBrush(token), shape)
}

// ------------------------------------------------------------
// 4. Font stile Apple SF Pro Display (sf_pro.ttf locale o Inter)
// ------------------------------------------------------------
private fun isValidFontFile(file: File): Boolean {
    return try {
        if (!file.exists() || file.length() < 40_000L) return false
        val header = ByteArray(4)
        file.inputStream().use { input ->
            if (input.read(header) != 4) return false
        }
        val isSfnt = header[0] == 0x00.toByte() &&
            header[1] == 0x01.toByte() &&
            header[2] == 0x00.toByte() &&
            header[3] == 0x00.toByte()
        val tag = String(header, Charsets.US_ASCII)
        if (!isSfnt && tag != "OTTO" && tag != "true" && tag != "ttcf") {
            return false
        }
        val tf = android.graphics.Typeface.createFromFile(file)
        tf != null && tf != android.graphics.Typeface.DEFAULT
    } catch (_: Throwable) {
        false
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
fun rememberDynamicFont(): FontFamily {
    val context = LocalContext.current
    val family by produceState<FontFamily>(initialValue = FontFamily.SansSerif) {
        val loaded = withContext(Dispatchers.IO) {
            try {
                val localSfProId = context.resources.getIdentifier("sf_pro", "font", context.packageName)
                if (localSfProId != 0) {
                    try {
                        return@withContext FontFamily(
                            Font(localSfProId, weight = FontWeight.Normal, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
                            Font(localSfProId, weight = FontWeight.Medium, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
                            Font(localSfProId, weight = FontWeight.SemiBold, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
                            Font(localSfProId, weight = FontWeight.Bold, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
                            Font(localSfProId, weight = FontWeight.ExtraBold, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(800)))
                        )
                    } catch (_: Throwable) {
                    }
                }

                val dir = File(context.filesDir, "fonts")
                val file = File(dir, "InterAppleStyle.ttf")
                if (file.exists() && !isValidFontFile(file)) {
                    try {
                        file.delete()
                    } catch (_: Throwable) {
                    }
                }
                if (!file.exists() || file.length() < 40_000L) {
                    if (!dir.exists()) dir.mkdirs()
                    val urls = listOf(
                        "https://raw.githubusercontent.com/google/fonts/main/ofl/inter/Inter%5Bopsz%2Cwght%5D.ttf",
                        "https://raw.githubusercontent.com/google/fonts/main/ofl/inter/Inter%5Bslnt%2Cwght%5D.ttf",
                        "https://github.com/rsms/inter/raw/master/docs/font-files/InterVariable.ttf"
                    )
                    for (urlStr in urls) {
                        var conn: HttpURLConnection? = null
                        try {
                            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 6000
                                readTimeout = 6000
                                instanceFollowRedirects = true
                            }
                            if (conn.responseCode in 200..299) {
                                conn.inputStream.use { input ->
                                    file.outputStream().use { output -> input.copyTo(output) }
                                }
                                if (isValidFontFile(file)) {
                                    break
                                } else {
                                    try {
                                        file.delete()
                                    } catch (_: Throwable) {
                                    }
                                }
                            }
                        } catch (_: Throwable) {
                            try {
                                if (file.exists() && !isValidFontFile(file)) file.delete()
                            } catch (_: Throwable) {
                            }
                        } finally {
                            try {
                                conn?.disconnect()
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
                if (isValidFontFile(file)) {
                    try {
                        FontFamily(
                            Font(file, weight = FontWeight.Normal, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
                            Font(file, weight = FontWeight.Medium, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
                            Font(file, weight = FontWeight.SemiBold, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
                            Font(file, weight = FontWeight.Bold, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
                            Font(file, weight = FontWeight.ExtraBold, style = FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(800)))
                        )
                    } catch (_: Throwable) {
                        try {
                            file.delete()
                        } catch (_: Throwable) {
                        }
                        null
                    }
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }
        if (loaded != null) value = loaded
    }
    return family
}

// ------------------------------------------------------------
// 5. Sfondo Vivido ad Alto Contrasto per Rifrazione Liquid Glass
// ------------------------------------------------------------
private val LyricCurve = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)
private const val LyricSettleDurationMs = 360
private const val UnsungTextAlpha = 0.42f
private const val InactiveRowScale = 0.98f
private const val PressedRowScale = 0.96f
private val RowGlowInset = 10.dp
private val TopEdgeFadeHeight = 56.dp
private val BottomEdgeFadeHeight = 68.dp
private val BottomNavCutoff = 94.dp

private const val AMBIENT_MESH_AGSL = """
    uniform float2 uResolution;
    uniform float uTime;
    uniform float3 uPrimary;
    uniform float3 uSecondary;
    uniform float3 uAccent;

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(uResolution, float2(1.0));
        float2 c1 = float2(0.28 + 0.18 * sin(uTime * 0.7), 0.26 + 0.16 * cos(uTime * 0.55));
        float2 c2 = float2(0.74 + 0.16 * cos(uTime * 0.6), 0.68 + 0.18 * sin(uTime * 0.45));
        float2 c3 = float2(0.50 + 0.20 * sin(uTime * 0.4 + 1.8), 0.48 + 0.18 * cos(uTime * 0.65 + 0.9));

        float d1 = length(uv - c1);
        float d2 = length(uv - c2);
        float d3 = length(uv - c3);

        float w1 = smoothstep(0.95, 0.05, d1);
        float w2 = smoothstep(0.90, 0.05, d2);
        float w3 = smoothstep(0.82, 0.05, d3);

        float3 baseCol = mix(uSecondary * 0.52, uPrimary * 0.68, clamp(uv.y * 0.75 + 0.15, 0.0, 1.0));
        baseCol = mix(baseCol, uPrimary * 0.92, w1 * 0.58);
        baseCol = mix(baseCol, uAccent * 0.85, w2 * 0.48);
        baseCol = mix(baseCol, uSecondary * 0.88, w3 * 0.36);

        return half4(half3(clamp(baseCol, 0.0, 1.0)), 1.0);
    }
"""

private val CoverContrastScrim = Brush.verticalGradient(
    0.0f to Color.Black.copy(alpha = 0.34f),
    0.55f to Color.Black.copy(alpha = 0.48f),
    1.0f to Color.Black.copy(alpha = 0.64f)
)

private val blurredCoverCache = LruCache<Int, Bitmap>(8)

private fun buildBlurredCoverBitmap(source: Bitmap): Bitmap {
    val sizePx = 128
    val small = Bitmap.createScaledBitmap(source, sizePx, sizePx, true)
    val w = small.width
    val h = small.height
    var src = IntArray(w * h)
    var dst = IntArray(w * h)
    small.getPixels(src, 0, w, 0, 0, w, h)
    if (small !== source) small.recycle()

    val radius = (minOf(w, h) / 12).coerceAtLeast(2)
    val window = radius * 2 + 1

    fun blur1D(input: IntArray, output: IntArray, horizontal: Boolean) {
        val outer = if (horizontal) h else w
        val inner = if (horizontal) w else h
        for (fixed in 0 until outer) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            fun readPx(pos: Int): Int {
                val c = pos.coerceIn(0, inner - 1)
                return if (horizontal) input[fixed * w + c] else input[c * w + fixed]
            }
            for (k in -radius..radius) {
                val px = readPx(k)
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (moving in 0 until inner) {
                val idx = if (horizontal) fixed * w + moving else moving * w + fixed
                val r = (rSum + window / 2) / window
                val g = (gSum + window / 2) / window
                val b = (bSum + window / 2) / window
                output[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

                val outPx = readPx(moving - radius)
                val inPx = readPx(moving + radius + 1)
                rSum += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                gSum += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                bSum += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
    }

    repeat(3) {
        blur1D(src, dst, horizontal = true)
        blur1D(dst, src, horizontal = false)
    }

    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        setPixels(src, 0, w, 0, 0, w, h)
    }
}

@Composable
fun LiquidAmbientBackground(
    cover: Bitmap?,
    palette: CoverPalette,
    modifier: Modifier = Modifier
) {
    val coverKey = remember(cover) {
        cover?.let { System.identityHashCode(it) xor (it.width * 31 + it.height) }
    }
    var blurred by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(coverKey) {
        if (cover == null || coverKey == null) {
            blurred = null
            return@LaunchedEffect
        }
        blurredCoverCache.get(coverKey)?.let { cached ->
            blurred = cached
            return@LaunchedEffect
        }
        val computed = withContext(Dispatchers.Default) {
            runCatching { buildBlurredCoverBitmap(cover) }.getOrNull()
        }
        if (computed != null) {
            blurredCoverCache.put(coverKey, computed)
            blurred = computed
        }
    }

    val animPrimary by animateColorAsState(
        targetValue = palette.primary,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambientPrimary"
    )
    val animSecondary by animateColorAsState(
        targetValue = palette.secondary,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambientSecondary"
    )
    val animAccent by animateColorAsState(
        targetValue = palette.accent,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambientAccent"
    )

    val ambientTransition = rememberInfiniteTransition(label = "ambientBreath")
    val breathPhase by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ambientBreathPhase"
    )

    val agslShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(AMBIENT_MESH_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val agslBrush = remember(agslShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
            ShaderBrush(agslShader)
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF101014))
    ) {
        Crossfade(
            targetState = blurred,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "coverBackdropFade"
        ) { bmp ->
            if (bmp != null) {
                val img = remember(bmp) { bmp.asImageBitmap() }
                Image(
                    bitmap = img,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize().background(animSecondary))
            }
        }

        // Respiro ambient dinamico (AGSL su API 33+, radial gradients cached su API < 33) â€” ZERO allocazioni in onDraw
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val useAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        agslShader != null && agslBrush != null
                    val radius1 = size.maxDimension * 0.72f
                    val radius2 = size.maxDimension * 0.64f
                    val orb1Brush = if (!useAgsl) {
                        Brush.radialGradient(
                            colors = listOf(animPrimary.copy(alpha = 0.62f), Color.Transparent),
                            center = Offset(size.width * 0.28f, size.height * 0.26f),
                            radius = radius1.coerceAtLeast(1f)
                        )
                    } else null
                    val orb2Brush = if (!useAgsl) {
                        Brush.radialGradient(
                            colors = listOf(animAccent.copy(alpha = 0.54f), Color.Transparent),
                            center = Offset(size.width * 0.74f, size.height * 0.68f),
                            radius = radius2.coerceAtLeast(1f)
                        )
                    } else null
                    val meshAlpha = if (blurred != null) 0.52f else 0.92f

                    onDrawBehind {
                        val phase = breathPhase
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null && agslBrush != null) {
                            agslShader.setFloatUniform("uResolution", size.width, size.height)
                            agslShader.setFloatUniform("uTime", phase)
                            agslShader.setFloatUniform("uPrimary", animPrimary.red, animPrimary.green, animPrimary.blue)
                            agslShader.setFloatUniform("uSecondary", animSecondary.red, animSecondary.green, animSecondary.blue)
                            agslShader.setFloatUniform("uAccent", animAccent.red, animAccent.green, animAccent.blue)
                            drawRect(brush = agslBrush, alpha = meshAlpha)
                        } else {
                            val driftX = sin(phase.toDouble()).toFloat() * size.width * 0.08f
                            val driftY = cos(phase.toDouble()).toFloat() * size.height * 0.06f
                            if (orb1Brush != null) {
                                translate(left = driftX, top = driftY) {
                                    drawRect(brush = orb1Brush, alpha = meshAlpha)
                                }
                            }
                            if (orb2Brush != null) {
                                translate(left = -driftX, top = -driftY) {
                                    drawRect(brush = orb2Brush, alpha = meshAlpha)
                                }
                            }
                        }
                        drawRect(brush = CoverContrastScrim)
                    }
                }
        )
    }
}

private fun Modifier.verticalFadingEdges(
    topFade: Dp = TopEdgeFadeHeight,
    bottomFade: Dp = BottomEdgeFadeHeight,
    bottomCutoff: Dp = BottomNavCutoff
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithCache {
        val visibleBottom = (size.height - bottomCutoff.toPx()).coerceAtLeast(0f)
        val topPx = topFade.toPx().coerceAtMost(visibleBottom * 0.45f)
        val topBrush = if (topPx > 0f) {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.28f to Color.Transparent,
                0.64f to Color.Black.copy(alpha = 0.55f),
                1.00f to Color.Black,
                startY = 0f,
                endY = topPx
            )
        } else {
            null
        }
        val topSize = Size(size.width, topPx)

        val botPx = bottomFade.toPx().coerceAtMost(visibleBottom * 0.45f)
        val botStart = (visibleBottom - botPx).coerceAtLeast(0f)
        val botBrush = if (botPx > 0f) {
            Brush.verticalGradient(
                0.00f to Color.Black,
                0.45f to Color.Black.copy(alpha = 0.48f),
                0.82f to Color.Transparent,
                1.00f to Color.Transparent,
                startY = botStart,
                endY = visibleBottom
            )
        } else {
            null
        }
        val botOffset = Offset(0f, botStart)
        val botSize = Size(size.width, visibleBottom - botStart)

        onDrawWithContent {
            clipRect(left = 0f, top = 0f, right = size.width, bottom = visibleBottom) {
                this@onDrawWithContent.drawContent()
                if (topBrush != null) {
                    drawRect(
                        brush = topBrush,
                        topLeft = Offset.Zero,
                        size = topSize,
                        blendMode = BlendMode.DstIn
                    )
                }
                if (botBrush != null) {
                    drawRect(
                        brush = botBrush,
                        topLeft = botOffset,
                        size = botSize,
                        blendMode = BlendMode.DstIn
                    )
                }
            }
        }
    }

private data class ScrollWaveState(
    val id: Int = 0,
    val deltaPx: Float = 0f,
    val focusIndex: Int = 0
)

// ------------------------------------------------------------
// 6. Icona Bolla Testi + Splash Screen
// ------------------------------------------------------------
@Composable
fun DynamicLyricsBubbleGlyph(
    wavePhase: Float = 0.8f,
    shimmer: Float = -1f,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val bubbleW = w * 0.64f
        val bubbleH = h * 0.48f
        val bx = (w - bubbleW) / 2f
        val by = (h - bubbleH) / 2f - h * 0.03f
        val br = bubbleH * 0.34f

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFF4D7D), Color(0xFFC026D3), Color(0xFF6366F1)),
                start = Offset(bx, by),
                end = Offset(bx + bubbleW, by + bubbleH)
            ),
            topLeft = Offset(bx, by),
            size = Size(bubbleW, bubbleH),
            cornerRadius = CornerRadius(br, br)
        )

        val tail = Path().apply {
            moveTo(bx + bubbleW * 0.14f, by + bubbleH * 0.82f)
            lineTo(bx + bubbleW * 0.04f, by + bubbleH * 1.14f)
            lineTo(bx + bubbleW * 0.34f, by + bubbleH * 0.94f)
            close()
        }
        drawPath(
            path = tail,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFE0339B), Color(0xFF9333EA)),
                start = Offset(bx, by + bubbleH * 0.7f),
                end = Offset(bx + bubbleW * 0.4f, by + bubbleH * 1.15f)
            )
        )

        val activePulse = (sin(wavePhase) + 1f) * 0.5f
        val lineX = bx + bubbleW * 0.17f
        val widths = floatArrayOf(bubbleW * 0.46f, bubbleW * 0.64f, bubbleW * 0.36f)
        val heights = floatArrayOf(h * 0.052f, h * 0.062f, h * 0.052f)
        val ys = floatArrayOf(by + bubbleH * 0.24f, by + bubbleH * 0.46f, by + bubbleH * 0.70f)
        val alphas = floatArrayOf(
            0.45f + 0.30f * (1f - activePulse),
            0.82f + 0.18f * activePulse,
            0.38f + 0.32f * activePulse
        )

        for (i in 0 until 3) {
            val lh = heights[i]
            drawRoundRect(
                color = Color.White.copy(alpha = alphas[i]),
                topLeft = Offset(lineX, ys[i]),
                size = Size(widths[i], lh),
                cornerRadius = CornerRadius(lh / 2f, lh / 2f)
            )
        }

        if (shimmer >= -0.6f) {
            val sheenX = w * shimmer
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.24f), Color.Transparent),
                    start = Offset(sheenX - w * 0.45f, 0f),
                    end = Offset(sheenX + w * 0.25f, h)
                )
            )
        }
    }
}

@Composable
fun DynamicLyricsSplashScreen(
    font: FontFamily,
    onFinished: () -> Unit
) {
    var entered by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        entered = true
        delay(1200L)
        onFinished()
    }

    val scale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.74f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "splashScale"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "splashAlpha"
    )

    val infinite = rememberInfiniteTransition(label = "splashWave")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val shimmer by infinite.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SplashBackdropBrush),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(250.dp)
                .graphicsLayer { alpha = contentAlpha * 0.78f }
                .drawBehind {
                    if (size.width <= 1f || size.height <= 1f) return@drawBehind
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFE11D48).copy(alpha = 0.42f),
                                Color(0xFF6366F1).copy(alpha = 0.24f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = (size.minDimension / 2f).coerceAtLeast(1f)
                        )
                    )
                }
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer {
                alpha = contentAlpha
                scaleX = scale
                scaleY = scale
            }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(104.dp)
                    .iosGlassButton(
                        shape = SplashIconShape,
                        elevated = true
                    )
            ) {
                DynamicLyricsBubbleGlyph(wavePhase = wavePhase, shimmer = shimmer)
            }

            Spacer(Modifier.height(22.dp))

            Text(
                text = "DynamicLyrics",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 25.sp,
                letterSpacing = (-0.6).sp,
                color = Color.White
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Live Island â€¢ Sync Lyrics",
                fontFamily = font,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                letterSpacing = (-0.1).sp,
                color = Color.White.copy(alpha = 0.58f)
            )
        }
    }
}

// ------------------------------------------------------------
// 7. Schermata Avvio / Permessi in Vero Liquid Glass (Single-Shader)
// ------------------------------------------------------------
@Composable
fun LiquidPermissionsScreen(
    font: FontFamily,
    refreshTick: Int = 0,
    onRequestNotifications: () -> Unit = {},
    onAllReady: () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val densityPx = density.density
    val inMultiWindowMode = remember(context, configuration) {
        (context as? Activity)?.isInMultiWindowMode == true ||
            configuration.screenHeightDp < 650 ||
            configuration.screenWidthDp < 360
    }
    val shaderStatus by LiquidGlassDiagnostics.shaderStatus.collectAsState()
    val shaderSafeMode by AppPreferences.shaderSafeMode.collectAsState()
    val shaderFailed = inMultiWindowMode || shaderSafeMode ||
        (shaderStatus != "AGSL OK" && shaderStatus != "AGSL non inizializzato")

    val appInfoDone by AppPreferences.appInfoStepDone.collectAsState()
    var postNotifOk by remember {
        mutableStateOf(BitChordListenerService.areNotificationsEnabled(context))
    }
    var listenerGranted by remember {
        mutableStateOf(BitChordListenerService.isNotificationAccessGranted(context))
    }
    var awaitingAppInfoReturn by remember { mutableStateOf(false) }

    var rootTopLeft by remember { mutableStateOf(Offset.Zero) }
    var badgeBounds by remember { mutableStateOf(Rect.Zero) }
    var card1Bounds by remember { mutableStateOf(Rect.Zero) }
    var card2Bounds by remember { mutableStateOf(Rect.Zero) }
    var card3Bounds by remember { mutableStateOf(Rect.Zero) }

    val card1Interaction = remember { MutableInteractionSource() }
    val card2Interaction = remember { MutableInteractionSource() }
    val card3Interaction = remember { MutableInteractionSource() }
    val card1Pressed by card1Interaction.collectIsPressedAsState()
    val card2Pressed by card2Interaction.collectIsPressedAsState()
    val card3Pressed by card3Interaction.collectIsPressedAsState()

    val style1 by animateFloatAsState(
        targetValue = if (card1Pressed) 1.5f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "permStyle1"
    )
    val style2 by animateFloatAsState(
        targetValue = if (card2Pressed) 1.5f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "permStyle2"
    )
    val style3 by animateFloatAsState(
        targetValue = if (card3Pressed) 1.5f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "permStyle3"
    )

    val badgeRadiusPx = with(density) { 24.dp.toPx() }
    val cardRadiusPx = with(density) { 28.dp.toPx() }

    val shape0 = if (badgeBounds.isEmpty) GlassShapeSpec() else GlassShapeSpec(
        rect = badgeBounds.translate(-rootTopLeft.x, -rootTopLeft.y),
        cornerRadiusPx = badgeRadiusPx,
        style = 1.0f
    )
    val shape1 = if (card1Bounds.isEmpty) GlassShapeSpec() else GlassShapeSpec(
        rect = card1Bounds.translate(-rootTopLeft.x, -rootTopLeft.y),
        cornerRadiusPx = cardRadiusPx,
        style = style1
    )
    val shape2 = if (card2Bounds.isEmpty) GlassShapeSpec() else GlassShapeSpec(
        rect = card2Bounds.translate(-rootTopLeft.x, -rootTopLeft.y),
        cornerRadiusPx = cardRadiusPx,
        style = style2
    )
    val shape3 = if (card3Bounds.isEmpty) GlassShapeSpec() else GlassShapeSpec(
        rect = card3Bounds.translate(-rootTopLeft.x, -rootTopLeft.y),
        cornerRadiusPx = cardRadiusPx,
        style = style3
    )

    val permRenderEffect = rememberLiquidGlassRenderEffect(
        shape0 = shape0,
        shape1 = shape1,
        shape2 = shape2,
        shape3 = shape3,
        densityPx = densityPx
    )

    fun recheck() {
        val pOk = BitChordListenerService.areNotificationsEnabled(context)
        val lOk = BitChordListenerService.isNotificationAccessGranted(context)
        postNotifOk = pOk
        listenerGranted = lOk
        if (pOk && lOk) {
            BitChordListenerService.ensureConnected(context, forceRepublish = true)
            onAllReady()
        }
    }

    LaunchedEffect(refreshTick) { recheck() }

    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (awaitingAppInfoReturn) {
                    awaitingAppInfoReturn = false
                    AppPreferences.markAppInfoDone(context, true)
                }
                recheck()
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootTopLeft = it.boundsInRoot().topLeft }
    ) {
        // The permission screen keeps its backdrop unfiltered; floating glass uses Haze controls.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { renderEffect = permRenderEffect }
        ) {
            LiquidAmbientBackground(cover = null, palette = CoverPalette())
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(76.dp)
                    .reportBoundsInRoot { badgeBounds = it }
                    .iosGlassFallbackSurface(shaderFailed, RoundedCornerShape(24.dp), tintAlpha = 0.36f)
                    .padding(4.dp)
            ) {
                DynamicLyricsBubbleGlyph()
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = "DynamicLyrics",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                letterSpacing = (-0.7).sp,
                color = Color.White,
                textAlign = TextAlign.Center,
                style = GlassTextShadowStyle
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Attiva i permessi per avviare la pillola Live Island.",
                fontFamily = font,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                letterSpacing = (-0.2).sp,
                color = Color.White.copy(alpha = 0.80f),
                textAlign = TextAlign.Center,
                style = GlassTextShadowStyle
            )

            Spacer(Modifier.height(28.dp))

            PermissionLiquidGlassCard(
                stepNumber = "1",
                title = "Notifiche & Pillola",
                subtitle = "Consenti notifiche e aggiornamenti live per mostrare la pillola.",
                buttonLabel = if (postNotifOk) "Attivo" else "Consenti",
                completed = postNotifOk,
                pressed = card1Pressed,
                interactionSource = card1Interaction,
                shaderFailed = shaderFailed,
                font = font,
                onBounds = { card1Bounds = it },
                onClick = onRequestNotifications
            )

            Spacer(Modifier.height(14.dp))

            PermissionLiquidGlassCard(
                stepNumber = "2",
                title = "Info App",
                subtitle = "Consenti impostazioni con restrizioni e nessuna limitazione batteria.",
                buttonLabel = if (appInfoDone) "Riapri" else "Apri",
                completed = appInfoDone,
                pressed = card2Pressed,
                interactionSource = card2Interaction,
                shaderFailed = shaderFailed,
                font = font,
                onBounds = { card2Bounds = it },
                onClick = {
                    awaitingAppInfoReturn = true
                    openAppInfoSettings(context)
                }
            )

            Spacer(Modifier.height(14.dp))

            PermissionLiquidGlassCard(
                stepNumber = "3",
                title = "Accesso alle notifiche",
                subtitle = "Legge il brano in riproduzione e sincronizza i testi in tempo reale.",
                buttonLabel = if (listenerGranted) "Attivo" else "Attiva",
                completed = listenerGranted,
                pressed = card3Pressed,
                interactionSource = card3Interaction,
                shaderFailed = shaderFailed,
                font = font,
                onBounds = { card3Bounds = it },
                onClick = { openNotificationListenerSettings(context) }
            )
        }
    }
}

@Composable
private fun PermissionLiquidGlassCard(
    stepNumber: String,
    title: String,
    subtitle: String,
    buttonLabel: String,
    completed: Boolean,
    pressed: Boolean,
    interactionSource: MutableInteractionSource,
    shaderFailed: Boolean,
    font: FontFamily,
    onBounds: (Rect) -> Unit,
    onClick: () -> Unit
) {
    val cardScale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "permCardScale"
    )
    val pillScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.60f, stiffness = 560f),
        label = "permPillScale"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            }
            .reportBoundsInRoot(onBounds)
            .iosGlassFallbackSurface(shaderFailed, RoundedCornerShape(28.dp), tintAlpha = 0.38f)
            .clip(RoundedCornerShape(28.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (completed) Color(0xFF22C55E).copy(alpha = 0.24f)
                    else Color.White.copy(alpha = 0.10f)
                )
                .border(
                    width = 0.8.dp,
                    color = if (completed) Color(0xFF86EFAC).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.34f),
                    shape = CircleShape
                )
        ) {
            if (completed) {
                CheckIcon(color = Color(0xFF4ADE80), size = 18.dp)
            } else {
                Text(
                    text = stepNumber,
                    fontFamily = font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = Color.White,
                    style = GlassTextShadowStyle
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                letterSpacing = (-0.3).sp,
                color = Color.White,
                style = GlassTextShadowStyle
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontFamily = font,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = Color.White.copy(alpha = 0.84f),
                style = GlassTextShadowStyle
            )
        }

        Spacer(Modifier.width(10.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 86.dp, height = 38.dp)
                .graphicsLayer {
                    scaleX = pillScale
                    scaleY = pillScale
                }
                .iosGlassButton(
                    shape = RoundedCornerShape(50),
                    elevated = !completed,
                    pressed = pressed,
                    tintColor = if (completed) Color(0xFF22C55E).copy(alpha = 0.26f) else Color.Transparent
                )
        ) {
            Text(
                text = buttonLabel,
                fontFamily = font,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                letterSpacing = (-0.2).sp,
                color = if (completed) Color(0xFF86EFAC) else Color.White,
                style = GlassTextShadowStyle
            )
        }
    }
}

// ------------------------------------------------------------
// 8. Player Lyrics iOS 26 (Capsule Staccate + Maschera StatusBar DstIn)
// ------------------------------------------------------------
private fun findLiquidLineIndex(lines: List<LyricLine>, posMs: Long): Int {
    var low = 0
    var high = lines.lastIndex
    var ans = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].startMs <= posMs) {
            ans = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return ans
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun PlayerDockControl(
    modifier: Modifier,
    shape: androidx.compose.ui.graphics.Shape,
    cornerRadius: Dp,
    cover: Bitmap?,
    tintColor: Color,
    token: LiquidGlassToken = LiquidGlassTokens.ClearGlass,
    backdropOverride: Backdrop? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier,
        token = token,
        shape = shape,
        backdropOverride = backdropOverride,
        onClick = onClick,
        onLongClick = onLongClick
    ) {
        content()
    }
}

private fun formatSyncOffset(offsetMs: Long): String {
    val sign = if (offsetMs >= 0L) "+" else ""
    return String.format(Locale.US, "%s%.2fs", sign, offsetMs / 1000f)
}

@Composable
fun LiquidGlassLyricsPlayerScreen(
    font: FontFamily,
    showCloseButton: Boolean = false,
    onClose: (() -> Unit)? = null,
    onPlayPause: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    onPrevious: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onSeekTo: ((Long) -> Unit)? = null,
    onSyncMinus: (() -> Unit)? = null,
    onSyncPlus: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val compactLayout = configuration.screenHeightDp < 650 || configuration.screenWidthDp < 360
    val compactDock = configuration.screenWidthDp < 390
    val activity = context as? Activity
    val inMultiWindowMode = activity?.isInMultiWindowMode == true || compactLayout

    val title by LyricsPlaybackStore.title.collectAsState()
    val artist by LyricsPlaybackStore.artist.collectAsState()
    val cover by LyricsPlaybackStore.cover.collectAsState()
    val palette by LyricsPlaybackStore.palette.collectAsState()
    val lines by LyricsPlaybackStore.lines.collectAsState()
    val isPlaying by LyricsPlaybackStore.isPlaying.collectAsState()
    val durationMs by LyricsPlaybackStore.durationMs.collectAsState()
    val syncOffsetMs by LyricsPlaybackStore.syncOffsetMs.collectAsState()
    val basePositionMs by LyricsPlaybackStore.basePositionMs.collectAsState()
    val baseRealtimeMs by LyricsPlaybackStore.baseRealtimeMs.collectAsState()
    val speed by LyricsPlaybackStore.speed.collectAsState()
    val preferredPlayer by AppPreferences.preferredPlayer.collectAsState()
    val targetFps by AppPreferences.targetFps.collectAsState()

    var menuExpanded by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var showLyricsView by remember { mutableStateOf(true) }
    var statusBannerText by remember { mutableStateOf<String?>(null) }

    val lyricsMorphProgress by animateFloatAsState(
        targetValue = if (showLyricsView) 1f else 0f,
        animationSpec = tween(
            durationMillis = AppleMusicScrollPhysics.CROSS_MORPH_DURATION_MS,
            easing = FastOutSlowInEasing
        ),
        label = "coverLyricsCrossMorph"
    )
    var lyricsViewportHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val anchorTopDp = remember(lyricsViewportHeightPx, density) {
        if (lyricsViewportHeightPx <= 0) {
            136.dp
        } else {
            val anchorPx = AppleMusicScrollPhysics.computeTopAnchorOffsetPx(lyricsViewportHeightPx)
            with(density) { anchorPx.toDp() }.coerceIn(48.dp, 210.dp)
        }
    }

    val applySyncDelta: (Long) -> Unit = { deltaMs ->
        val currentOffset = LyricsPlaybackStore.syncOffsetMs.value
        val nextOffset = (currentOffset + deltaMs).coerceIn(-5000L, 5000L)
        if (title.isNotBlank()) {
            AppPreferences.setTrackSyncOffsetMs(context, artist, title, nextOffset)
        } else {
            AppPreferences.setDefaultSyncOffsetMs(context, nextOffset)
        }
        BitChordListenerService.forceRepublishIfConnected(context)
    }
    val effectivePlayPause: () -> Unit = {
        onPlayPause?.invoke() ?: BitChordListenerService.dispatchPlayPause(context)
    }
    val effectiveNext: () -> Unit = {
        onNext?.invoke() ?: BitChordListenerService.dispatchNext(context)
    }
    val effectivePrevious: () -> Unit = {
        onPrevious?.invoke() ?: BitChordListenerService.dispatchPrevious(context)
    }
    val effectiveSeekTo: (Long) -> Unit = { posMs ->
        if (onSeekTo != null) {
            onSeekTo.invoke(posMs)
        } else {
            BitChordListenerService.dispatchSeekTo(context, posMs)
        }
    }
    val effectiveSyncMinus: () -> Unit = {
        if (onSyncMinus != null) {
            onSyncMinus.invoke()
        } else {
            applySyncDelta(-10L)
        }
        statusBannerText = "Sync ${formatSyncOffset(LyricsPlaybackStore.syncOffsetMs.value)}"
    }
    val effectiveSyncMinusCoarse: () -> Unit = {
        applySyncDelta(-100L)
        statusBannerText = "Sync ${formatSyncOffset(LyricsPlaybackStore.syncOffsetMs.value)}"
    }
    val effectiveSyncPlus: () -> Unit = {
        if (onSyncPlus != null) {
            onSyncPlus.invoke()
        } else {
            applySyncDelta(10L)
        }
        statusBannerText = "Sync ${formatSyncOffset(LyricsPlaybackStore.syncOffsetMs.value)}"
    }
    val effectiveSyncPlusCoarse: () -> Unit = {
        applySyncDelta(100L)
        statusBannerText = "Sync ${formatSyncOffset(LyricsPlaybackStore.syncOffsetMs.value)}"
    }

    val showCta = !showSettingsSheet && !menuExpanded && lines.isEmpty() && title.isBlank()

    val isResumed = rememberIsLifecycleResumed {
        BitChordListenerService.ensureConnected(context, forceRepublish = true)
    }

    LaunchedEffect(statusBannerText) {
        if (statusBannerText != null) {
            delay(2600L)
            statusBannerText = null
        }
    }

    val coverBitmap = remember(cover) {
        cover?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }?.asImageBitmap()
    }

    val currentPosState = remember { mutableLongStateOf(LyricsPlaybackStore.currentPositionMs()) }
    val framePosMsState = remember(title, artist) { mutableLongStateOf(LyricsPlaybackStore.currentPositionMs()) }
    LaunchedEffect(isResumed, isPlaying, title, artist) {
        if (!isPlaying || !isResumed) {
            framePosMsState.longValue = LyricsPlaybackStore.currentPositionMs()
        } else {
            while (isActive && isResumed && isPlaying) {
                withFrameNanos {
                    framePosMsState.longValue = LyricsPlaybackStore.currentPositionMs()
                }
            }
        }
    }
    var activeIndex by remember(lines) { mutableIntStateOf(-1) }
    var forceNextLineSync by remember { mutableStateOf(true) }

    val trackKey = remember(title, artist) { "$title|$artist" }
    var translationEnabled by remember { mutableStateOf(false) }
    var translatedMap by remember(trackKey) { mutableStateOf<Map<Int, String>>(emptyMap()) }

    LaunchedEffect(translationEnabled, trackKey, lines) {
        if (translationEnabled && lines.isNotEmpty() && translatedMap.isEmpty()) {
            translatedMap = LyricsTranslator.translateToItalian(trackKey, lines)
        }
    }

    val scrollLeadIndex by remember(lines) {
        derivedStateOf {
            val leadPos = framePosMsState.longValue + 380L
            val idx = lines.indexOfLast { it.startMs <= leadPos }
            if (idx < 0) 0 else idx
        }
    }

    LaunchedEffect(syncOffsetMs, basePositionMs, baseRealtimeMs, speed, lines) { forceNextLineSync = true }

    // Pacing agganciato a withFrameNanos allineato in tempo reale a LyricsPlaybackStore (anche a 170+ BPM)
    LaunchedEffect(isResumed, isPlaying, syncOffsetMs, basePositionMs, baseRealtimeMs, speed, lines, targetFps) {
        val initialPos = LyricsPlaybackStore.currentPositionMs()
        currentPosState.longValue = initialPos
        if (lines.isEmpty()) {
            activeIndex = -1
        } else {
            var initIdx = findLiquidLineIndex(lines, initialPos)
            if (isPlaying && !forceNextLineSync && activeIndex in lines.indices && initIdx < activeIndex) {
                val lagMs = lines[activeIndex].startMs - initialPos
                if (lagMs in 0L..1500L) {
                    initIdx = activeIndex
                }
            }
            forceNextLineSync = false
            if (initIdx != activeIndex) {
                activeIndex = initIdx
            }
        }
        if (!isResumed || !isPlaying) return@LaunchedEffect

        val activeFrameIntervalNs = when (targetFps) {
            TargetFps.FPS_30 -> 33_000_000L
            TargetFps.FPS_60 -> 16_000_000L
            TargetFps.FPS_120 -> 0L
        }
        val lineOnlyIntervalNs = when (targetFps) {
            TargetFps.FPS_30 -> 120_000_000L
            TargetFps.FPS_60 -> 80_000_000L
            TargetFps.FPS_120 -> 48_000_000L
        }

        var lastCommitNanos = 0L
        while (isActive && isPlaying && isResumed) {
            withFrameNanos { frameNanos ->
                val isAnimatingActive = activeIndex in lines.indices ||
                    (lines.isNotEmpty() && currentPosState.longValue < lines.first().startMs &&
                        lines.first().startMs >= INSTRUMENTAL_BREAK_THRESHOLD_MS)
                val minIntervalNs = if (isAnimatingActive) activeFrameIntervalNs else lineOnlyIntervalNs
                if (lastCommitNanos == 0L || frameNanos - lastCommitNanos >= minIntervalNs) {
                    lastCommitNanos = frameNanos
                    val committedPos = LyricsPlaybackStore.currentPositionMs()
                    currentPosState.longValue = committedPos

                    if (lines.isEmpty()) {
                        activeIndex = -1
                    } else {
                        var idx = findLiquidLineIndex(lines, committedPos)
                        if (!forceNextLineSync && activeIndex in lines.indices && idx < activeIndex) {
                            val lagMs = lines[activeIndex].startMs - committedPos
                            if (lagMs in 0L..400L) {
                                idx = activeIndex
                            }
                        }
                        forceNextLineSync = false
                        if (idx != activeIndex) {
                            activeIndex = idx
                        }
                    }
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    var isUserBrowsing by remember { mutableStateOf(false) }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                isUserBrowsing = true
            }
        }
    }

    LaunchedEffect(isUserBrowsing, listState.isScrollInProgress) {
        if (isUserBrowsing && !listState.isScrollInProgress) {
            delay(2_500L)
            isUserBrowsing = false
        }
    }

    var waveState by remember(trackKey) { mutableStateOf(ScrollWaveState()) }
    LaunchedEffect(scrollLeadIndex, trackKey, isUserBrowsing, showLyricsView) {
        if (!showLyricsView || isUserBrowsing) return@LaunchedEffect
        if (isUserDragging || lines.isEmpty() || scrollLeadIndex !in lines.indices) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == scrollLeadIndex }
        if (visible != null) {
            val distance = visible.offset.toFloat()
            if (abs(distance) > 2f) {
                waveState = ScrollWaveState(
                    id = waveState.id + 1,
                    deltaPx = distance,
                    focusIndex = scrollLeadIndex
                )
                listState.animateScrollBy(
                    value = distance,
                    animationSpec = spring(
                        dampingRatio = AppleMusicScrollPhysics.SPRING_DAMPING_RATIO,
                        stiffness = AppleMusicScrollPhysics.SPRING_STIFFNESS
                    )
                )
            }
        } else {
            val fallbackDelta = if (scrollLeadIndex >= listState.firstVisibleItemIndex) 96f else -96f
            waveState = ScrollWaveState(
                id = waveState.id + 1,
                deltaPx = fallbackDelta,
                focusIndex = scrollLeadIndex
            )
            listState.animateScrollToItem(index = scrollLeadIndex, scrollOffset = 0)
        }
    }

    val dimAlpha by animateFloatAsState(
        targetValue = if (showSettingsSheet) 0.24f else 0f,
        animationSpec = tween(180),
        label = "sheetDim"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        if (!showSettingsSheet) {
            LiquidGlassLayerHost(
                modifier = Modifier.fillMaxSize(),
                backgroundContent = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                    ) {
                        // 1. HEADER SUPERIORE (cross-morph mini cover + titolo in vista testi)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .graphicsLayer {
                                        alpha = lyricsMorphProgress
                                        translationY = -10.dp.toPx() * (1f - lyricsMorphProgress)
                                    }
                                    .clickable(
                                        enabled = showLyricsView,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { showLyricsView = false },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (coverBitmap != null) {
                                    Image(
                                        bitmap = coverBitmap,
                                        contentDescription = title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(PlayerCoverShape)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title.ifBlank { "Nessun brano" },
                                        color = Color.White,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (artist.isNotBlank()) {
                                        Text(
                                            text = artist,
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { showControls = !showControls }) {
                                Box(modifier = Modifier.graphicsLayer { alpha = if (showControls) 1f else 0.48f }) {
                                    PlayIcon(size = 16.dp)
                                }
                            }
                            IconButton(onClick = { translationEnabled = !translationEnabled }) {
                                Text(
                                    text = "æ–‡A",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (translationEnabled) Color.White else Color.White.copy(alpha = 0.48f)
                                )
                            }
                            IconButton(onClick = onOpenSettings ?: { showSettingsSheet = true }) {
                                Icon(
                                    painter = painterResource(com.dynamiccore.core.R.drawable.ic_settings),
                                    contentDescription = "Impostazioni",
                                    tint = Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }

                        // 2. CROSS-MORPH COVER FULL-BLEED â†” TESTI (380ms fluido)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .onSizeChanged { lyricsViewportHeightPx = it.height }
                        ) {
                            // LAYER A: TESTI SINCRONIZZATI (ancorati al ~25% dall'alto)
                            if (lyricsMorphProgress > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            alpha = lyricsMorphProgress
                                            val lyricsScale = 0.96f + 0.04f * lyricsMorphProgress
                                            scaleX = lyricsScale
                                            scaleY = lyricsScale
                                            renderEffect = LyricBlurEffectCache.forRadiusPx(
                                                (1f - lyricsMorphProgress) * 10.dp.toPx()
                                            )
                                        }
                                ) {
                                    if (lines.isEmpty()) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 32.dp)
                                        ) {
                                            Text(
                                                text = if (title.isBlank()) "Nessun brano attivo" else "Nessun testo sincronizzato",
                                                fontFamily = font,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 21.sp,
                                                letterSpacing = (-0.5).sp,
                                                color = Color.White,
                                                textAlign = TextAlign.Center
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = if (title.isBlank()) {
                                                    "Avvia ${if (preferredPlayer == PreferredPlayer.AUTO) "il tuo player" else preferredPlayer.label} per visualizzare i testi in tempo reale"
                                                } else {
                                                    "Nessun testo sincronizzato trovato per questo brano"
                                                },
                                                fontFamily = font,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 14.sp,
                                                letterSpacing = (-0.2).sp,
                                                color = Color.White.copy(alpha = 0.74f),
                                                textAlign = TextAlign.Center
                                            )
                                            if (showCta) {
                                                val launchLabel = if (preferredPlayer == PreferredPlayer.AUTO) {
                                                    "Avvia Player"
                                                } else {
                                                    "Avvia ${preferredPlayer.label}"
                                                }
                                                Spacer(Modifier.height(18.dp))
                                                LiquidGlassSurface(
                                                    modifier = Modifier.height(50.dp),
                                                    token = LiquidGlassTokens.ClearGlass,
                                                    shape = PlayerCtaShape,
                                                    onClick = effectivePlayPause,
                                                    pressedScale = 0.90f
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 22.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        PlayIcon(size = 16.dp)
                                                        Spacer(Modifier.width(10.dp))
                                                        Text(
                                                            text = launchLabel,
                                                            fontFamily = font,
                                                            fontWeight = FontWeight.SemiBold,
                                                            fontSize = 14.sp,
                                                            letterSpacing = (-0.2).sp,
                                                            color = Color.White,
                                                            style = GlassTextShadowStyle
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        val lineTimings = remember(lines) {
                                            List(lines.size) { idx -> computeLineTimingWindow(lines, idx) }
                                        }
                                        val voicePalette = remember(palette) {
                                            palette.voicePalette(count = 6)
                                        }
                                        val vocalFrame by remember(lines) {
                                            derivedStateOf { resolveActiveVocalFrame(lines, framePosMsState.longValue) }
                                        }
                                        val effectiveAnchorIdx = if (vocalFrame.anchorIndex >= 0) vocalFrame.anchorIndex else activeIndex
                                        LazyColumn(
                                            state = listState,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) { showControls = !showControls }
                                                .verticalFadingEdges(
                                                    topFade = TopEdgeFadeHeight,
                                                    bottomFade = BottomEdgeFadeHeight,
                                                    bottomCutoff = if (showControls) 16.dp else BottomNavCutoff
                                                ),
                                            contentPadding = PaddingValues(
                                                top = anchorTopDp,
                                                bottom = 320.dp,
                                                start = 18.dp,
                                                end = 18.dp
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            itemsIndexed(
                                                items = lines,
                                                key = { idx, line -> "${idx}_${line.startMs}_${line.vocalRole}" }
                                            ) { idx, line ->
                                                val lineIsActive = when (line.vocalRole) {
                                                    VocalRole.PRIMARY -> idx == vocalFrame.primaryIndex
                                                    VocalRole.DUET_ALT -> idx == vocalFrame.duetIndex
                                                    VocalRole.SECONDARY -> idx == vocalFrame.backgroundIndex
                                                }
                                                val lineVoiceColor = if (line.voiceSlot == 0 && line.vocalRole == VocalRole.PRIMARY) {
                                                    Color.White
                                                } else {
                                                    Color(voicePalette.colorForSlot(line.voiceSlot))
                                                }
                                                val lineAccentGlow = lerp(
                                                    lineVoiceColor,
                                                    palette.accent.copy(alpha = 1f),
                                                    0.35f
                                                )
                                                LiquidLyricLineItem(
                                                    line = if (translationEnabled) {
                                                        line.copy(translation = translatedMap[idx] ?: line.translation)
                                                    } else {
                                                        line
                                                    },
                                                    timing = lineTimings[idx],
                                                    isFirstLine = idx == 0,
                                                    isActive = lineIsActive,
                                                    isUserScrolling = isUserBrowsing,
                                                    offsetFromActive = if (lineIsActive) 0 else (idx - effectiveAnchorIdx),
                                                    waveState = waveState,
                                                    index = idx,
                                                    font = font,
                                                    voiceColor = lineVoiceColor,
                                                    accentGlowColor = lineAccentGlow,
                                                    currentPosProvider = { framePosMsState.longValue },
                                                    onClick = {
                                                        forceNextLineSync = true
                                                        activeIndex = idx
                                                        effectiveSeekTo(
                                                            (line.startMs - syncOffsetMs).coerceAtLeast(0L)
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // LAYER B: VISTA COPERTINA FULL-BLEED (crossfade + scale + blur morph)
                            if (lyricsMorphProgress < 0.995f) {
                                val coverShape = remember { RoundedCornerShape(24.dp) }
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val coverAlpha = (1f - lyricsMorphProgress).coerceIn(0f, 1f)
                                            alpha = coverAlpha
                                            val coverScale = 1f - 0.14f * lyricsMorphProgress
                                            scaleX = coverScale
                                            scaleY = coverScale
                                            translationY = -44.dp.toPx() * lyricsMorphProgress
                                            renderEffect = LyricBlurEffectCache.forRadiusPx(
                                                lyricsMorphProgress * 18.dp.toPx()
                                            )
                                        }
                                        .padding(
                                            start = 28.dp,
                                            end = 28.dp,
                                            top = 12.dp,
                                            bottom = if (showControls) 216.dp else 44.dp
                                        ),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(if (compactLayout) 0.72f else 0.86f)
                                            .widthIn(max = 340.dp)
                                            .aspectRatio(1f)
                                            .clip(coverShape)
                                            .background(palette.secondary.copy(alpha = 0.72f))
                                            .border(
                                                width = 1.dp,
                                                color = Color.White.copy(alpha = 0.22f),
                                                shape = coverShape
                                            )
                                            .clickable(
                                                enabled = !showLyricsView,
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) { showLyricsView = true },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (coverBitmap != null) {
                                            Image(
                                                bitmap = coverBitmap,
                                                contentDescription = title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            MiniWaveIcon(size = 48.dp)
                                        }
                                    }

                                    Spacer(Modifier.height(if (compactLayout) 14.dp else 22.dp))

                                    Text(
                                        text = title.ifBlank { "Nessun brano attivo" },
                                        fontFamily = font,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = if (compactLayout) 19.sp else 22.sp,
                                        letterSpacing = (-0.4).sp,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        style = GlassTextShadowStyle,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (artist.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = artist,
                                            fontFamily = font,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = if (compactLayout) 14.sp else 16.sp,
                                            color = Color.White.copy(alpha = 0.76f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                overlayContent = {
                    // 3. DOCK FLOTTANTE IN BASSO
                    val dockBackdrop = rememberLayerBackdrop()
                    val overlayBackdrop = currentLiquidGlassBackdrop() ?: currentLiquidGlassAmbientBackdrop()
                    val dockControlBackdrop = if (overlayBackdrop != null) {
                        rememberCombinedBackdrop(overlayBackdrop, dockBackdrop)
                    } else {
                        dockBackdrop
                    }
                    AnimatedVisibility(
                        visible = showControls,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                        exit = fadeOut(tween(160)) + slideOutVertically { it / 2 }
                    ) {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 86.dp),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = PlayerDockShape,
                            exportedBackdrop = dockBackdrop
                        ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (compactDock) 12.dp else 16.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            PlayerProgressBar(
                                isPlaying = isPlaying,
                                targetFps = targetFps,
                                durationMs = durationMs,
                                basePositionMs = basePositionMs,
                                font = font,
                                onSeekTo = effectiveSeekTo,
                            )

                            Spacer(Modifier.height(5.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val sideButtonSize = if (compactDock) 36.dp else 40.dp
                                val sideGap = if (compactDock) 12.dp else 18.dp

                                PlayerDockControl(
                                    modifier = Modifier
                                        .size(sideButtonSize)
                                        .then(
                                            if (translationEnabled) {
                                                Modifier
                                                    .background(Color.White.copy(alpha = 0.20f), CircleShape)
                                                    .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    shape = CircleShape,
                                    cornerRadius = sideButtonSize / 2f,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = { translationEnabled = !translationEnabled }
                                ) {
                                    Text(
                                        text = "æ–‡A",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (translationEnabled) Color.White else Color.White.copy(alpha = 0.62f)
                                    )
                                }
                                Spacer(Modifier.width(sideGap))
                                PlayerDockControl(
                                    modifier = Modifier.size(if (compactDock) 38.dp else 42.dp),
                                    shape = CircleShape,
                                    cornerRadius = if (compactDock) 19.dp else 21.dp,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = effectivePrevious
                                ) {
                                    SkipPrevIcon(size = 17.dp)
                                }
                                Spacer(Modifier.width(if (compactDock) 16.dp else 22.dp))
                                PlayerDockControl(
                                    modifier = Modifier.size(if (compactDock) 52.dp else 58.dp),
                                    shape = CircleShape,
                                    cornerRadius = if (compactDock) 26.dp else 29.dp,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = effectivePlayPause
                                ) {
                                    if (isPlaying) PauseIcon(size = 21.dp) else PlayIcon(size = 21.dp)
                                }
                                Spacer(Modifier.width(if (compactDock) 16.dp else 22.dp))
                                PlayerDockControl(
                                    modifier = Modifier.size(if (compactDock) 38.dp else 42.dp),
                                    shape = CircleShape,
                                    cornerRadius = if (compactDock) 19.dp else 21.dp,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = effectiveNext
                                ) {
                                    SkipNextIcon(size = 17.dp)
                                }
                                Spacer(Modifier.width(sideGap))
                                PlayerDockControl(
                                    modifier = Modifier
                                        .size(sideButtonSize)
                                        .then(
                                            if (showLyricsView) {
                                                Modifier
                                                    .background(Color.White.copy(alpha = 0.24f), CircleShape)
                                                    .border(1.dp, Color.White.copy(alpha = 0.58f), CircleShape)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    shape = CircleShape,
                                    cornerRadius = sideButtonSize / 2f,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = { showLyricsView = !showLyricsView }
                                ) {
                                    LyricsQuoteIcon(size = 18.dp, active = showLyricsView)
                                }
                            }

                            Spacer(Modifier.height(5.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlayerDockControl(
                                    modifier = Modifier.size(width = 56.dp, height = 30.dp),
                                    shape = PlayerSyncChipShape,
                                    cornerRadius = 15.dp,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = effectiveSyncMinus,
                                    onLongClick = effectiveSyncMinusCoarse
                                ) {
                                    Text(
                                        "-0.01s",
                                        fontFamily = font,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                PlayerDockControl(
                                    modifier = Modifier.size(width = 106.dp, height = 30.dp),
                                    shape = PlayerSyncChipShape,
                                    cornerRadius = 15.dp,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = {
                                        val hadTrackOffset = title.isNotBlank() &&
                                            AppPreferences.getTrackSyncOffsetMs(context, artist, title) != null
                                        val resetOffset = if (hadTrackOffset) {
                                            AppPreferences.clearTrackSyncOffset(context, artist, title)
                                        } else {
                                            AppPreferences.FACTORY_DEFAULT_OFFSET_MS.also {
                                                AppPreferences.setDefaultSyncOffsetMs(context, it)
                                            }
                                        }
                                        LyricsPlaybackStore.syncOffsetMs.value = resetOffset
                                        BitChordListenerService.forceRepublishIfConnected(context)
                                        statusBannerText = if (hadTrackOffset) {
                                            "Sync globale ${formatSyncOffset(resetOffset)}"
                                        } else {
                                            "Sync ripristinato ${formatSyncOffset(resetOffset)}"
                                        }
                                    }
                                ) {
                                    Text(
                                        text = "Sync ${formatSyncOffset(syncOffsetMs)}",
                                        fontFamily = font,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                PlayerDockControl(
                                    modifier = Modifier.size(width = 56.dp, height = 30.dp),
                                    shape = PlayerSyncChipShape,
                                    cornerRadius = 15.dp,
                                    cover = cover,
                                    tintColor = palette.accent,
                                    backdropOverride = dockControlBackdrop,
                                    onClick = effectiveSyncPlus,
                                    onLongClick = effectiveSyncPlusCoarse
                                ) {
                                    Text(
                                        "+0.01s",
                                        fontFamily = font,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            )
        }

        if (dimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dimAlpha))
            )
        }

        // STRATO 3: POPOVER MENU HAMBURGER (rect5 quando aperto)
        if (menuExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { menuExpanded = false }
            )
        }

        AnimatedVisibility(
            visible = menuExpanded,
            enter = fadeIn(tween(150)) + scaleIn(
                initialScale = 0.88f,
                transformOrigin = TransformOrigin(1f, 0f),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f)
            ),
            exit = fadeOut(tween(110)) + scaleOut(
                targetScale = 0.92f,
                transformOrigin = TransformOrigin(1f, 0f)
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(21f)
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                .padding(top = 74.dp, end = 16.dp)
        ) {
            val granted = BitChordListenerService.isNotificationAccessGranted(context)
            val serviceConnected by BitChordListenerService.isServiceConnected.collectAsState()
            val activeNow = granted && serviceConnected

            Column(
                modifier = Modifier.width(238.dp)
            ) {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    token = LiquidGlassTokens.RegularGlass,
                    shape = PlayerMenuShape
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(PlayerMenuItemShape)
                                .background(
                                    if (activeNow) Color(0xFF22C55E).copy(alpha = 0.18f)
                                    else Color(0xFFF59E0B).copy(alpha = 0.20f)
                                )
                                .clickable {
                                    menuExpanded = false
                                    val ok = BitChordListenerService.isNotificationAccessGranted(context)
                                    when {
                                        !ok -> openNotificationListenerSettings(context)
                                        !serviceConnected -> {
                                            BitChordListenerService.forceHardRebind(context)
                                            statusBannerText = "Riaggancio forzato in corsoâ€¦"
                                        }
                                        else -> {
                                            BitChordListenerService.ensureConnected(context, forceRepublish = true)
                                            statusBannerText = "Servizio attivo â€¢ ${targetFps.label}"
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (activeNow) Color(0xFF22C55E).copy(alpha = 0.28f)
                                        else Color(0xFFF59E0B).copy(alpha = 0.28f)
                                    )
                            ) {
                                CheckIcon(
                                    color = if (activeNow) Color(0xFF4ADE80) else Color(0xFFFCD34D),
                                    size = 16.dp
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (activeNow) "Servizio attivo" else "Servizio scollegato",
                                    fontFamily = font,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    letterSpacing = (-0.2).sp,
                                    color = Color.White
                                )
                                Text(
                                    text = if (activeNow) "Tocca per verificare" else "Tocca per attivare",
                                    fontFamily = font,
                                    fontSize = 11.sp,
                                    color = if (activeNow) Color(0xFF86EFAC) else Color(0xFFFDE68A)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable {
                                    menuExpanded = false
                                    showSettingsSheet = true
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .iosGlassButton(CircleShape, elevated = false)
                            ) {
                                GearIcon(color = Color.White, size = 16.dp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Impostazioni",
                                    fontFamily = font,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    letterSpacing = (-0.2).sp,
                                    color = Color.White
                                )
                                Text(
                                    text = "Player, FPS, offset e stato",
                                    fontFamily = font,
                                    fontSize = 11.sp,
                                    color = Color.White.copy(alpha = 0.74f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // TOAST DI CONFERMA
        AnimatedVisibility(
            visible = statusBannerText != null,
            enter = fadeIn(tween(180)) + slideInVertically { -it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(25f)
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                .padding(top = 74.dp, start = 20.dp, end = 20.dp)
        ) {
            LiquidGlassContainer(
                cover = cover,
                tintColor = Color.Unspecified,
                shape = CircleShape,
                cornerRadius = 25.dp,
                preset = LiquidGlassPreset.FloatingGlass
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    CheckIcon(color = Color(0xFF4ADE80), size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = statusBannerText.orEmpty(),
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = Color.White
                    )
                }
            }
        }

        // PANNELLO IMPOSTAZIONI & VERIFICA STATO LIQUID GLASS (rect5 quando aperto)
        AnimatedVisibility(
            visible = showSettingsSheet,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(30f)
        ) {
            LiquidSettingsModal(
                font = font,
                cover = cover,
                tintColor = palette.accent,
                dismissEnabled = showSettingsSheet,
                onDismiss = { showSettingsSheet = false }
            )
        }
    }
}

@Composable
private fun PlayerProgressBar(
    isPlaying: Boolean,
    targetFps: TargetFps,
    durationMs: Long,
    basePositionMs: Long,
    font: FontFamily,
    onSeekTo: (Long) -> Unit
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val rawPositionMs = remember { mutableLongStateOf(LyricsPlaybackStore.rawPositionMs()) }

    val isResumed = rememberIsLifecycleResumed()
    val baseRealtimeMs by LyricsPlaybackStore.baseRealtimeMs.collectAsState()
    val speed by LyricsPlaybackStore.speed.collectAsState()
    LaunchedEffect(isResumed, isPlaying, targetFps, durationMs, basePositionMs, baseRealtimeMs, speed) {
        rawPositionMs.longValue = LyricsPlaybackStore.rawPositionMs()
        if (isResumed && isPlaying) {
            val minIntervalNs = when (targetFps) {
                TargetFps.FPS_30 -> 33_000_000L
                TargetFps.FPS_60 -> 16_000_000L
                TargetFps.FPS_120 -> 0L
            }
            var lastCommitNs = 0L
            while (isActive && isResumed && isPlaying) {
                withFrameNanos { nowNs ->
                    if (lastCommitNs == 0L || nowNs - lastCommitNs >= minIntervalNs) {
                        lastCommitNs = nowNs
                        rawPositionMs.longValue = LyricsPlaybackStore.rawPositionMs()
                    }
                }
            }
        }
    }

    val shownTimeText by remember(safeDuration) {
        derivedStateOf {
            val ms = if (isDragging) (dragFraction * safeDuration).toLong() else rawPositionMs.longValue
            formatPlayerTime(ms)
        }
    }
    val durationText = remember(durationMs) { formatPlayerTime(durationMs) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 2.dp)
        ) {
            Text(
                text = shownTimeText,
                fontFamily = font,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 10.sp,
                style = GlassTextShadowStyle
            )

            Spacer(Modifier.width(8.dp))

            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(safeDuration) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            isDragging = true
                            dragFraction = (down.position.x / w).coerceIn(0f, 1f)

                            var pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    change?.consume()
                                    break
                                }
                                pointerId = change.id
                                if (change.positionChange() != Offset.Zero) {
                                    change.consume()
                                }
                                dragFraction = (change.position.x / w).coerceIn(0f, 1f)
                            }

                            val targetSeekMs = (dragFraction * safeDuration).toLong().coerceIn(0L, safeDuration)
                            isDragging = false
                            rawPositionMs.longValue = targetSeekMs
                            onSeekTo(targetSeekMs)
                        }
                    }
            ) {
                val trackBgColor = Color.White.copy(alpha = 0.24f)
                val thumbHaloColor = Color.White.copy(alpha = 0.28f)
                Canvas(modifier = Modifier.fillMaxWidth().height(18.dp)) {
                    val liveFraction = (rawPositionMs.longValue.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val shownFraction = if (isDragging) dragFraction else liveFraction
                    val trackH = if (isDragging) 6.dp.toPx() else 3.8.dp.toPx()
                    val cy = size.height / 2f
                    val corner = CornerRadius(trackH / 2f, trackH / 2f)

                    drawRoundRect(
                        color = trackBgColor,
                        topLeft = Offset(0f, cy - trackH / 2f),
                        size = Size(size.width, trackH),
                        cornerRadius = corner
                    )
                    val activeW = (size.width * shownFraction).coerceIn(0f, size.width)
                    if (activeW > 0.5f) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(0f, cy - trackH / 2f),
                            size = Size(activeW, trackH),
                            cornerRadius = corner
                        )
                    }
                    val thumbR = if (isDragging) 7.dp.toPx() else 4.2.dp.toPx()
                    val thumbCenter = Offset(
                        activeW.coerceIn(thumbR, (size.width - thumbR).coerceAtLeast(thumbR)),
                        cy
                    )
                    if (isDragging) {
                        drawCircle(
                            color = thumbHaloColor,
                            radius = thumbR * 1.65f,
                            center = thumbCenter
                        )
                    }
                    drawCircle(
                        color = Color.White,
                        radius = thumbR,
                        center = thumbCenter
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Text(
                text = durationText,
                fontFamily = font,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 10.sp,
                style = GlassTextShadowStyle
            )
        }

    }
}

private object LyricBlurEffectCache {
    private val maxBucket = AppleMusicScrollPhysics.MAX_BLUR_BUCKET_PX.toInt()
    private val cache = arrayOfNulls<androidx.compose.ui.graphics.RenderEffect>(maxBucket + 1)

    fun forRadiusPx(radiusPx: Float): androidx.compose.ui.graphics.RenderEffect? {
        val quantized = AppleMusicScrollPhysics.quantizeBlurBucketPx(radiusPx)
        val bucket = quantized.toInt().coerceIn(0, maxBucket)
        if (bucket <= 0) return null
        return cache[bucket] ?: safeBlurRenderEffect(quantized)?.also { cache[bucket] = it }
    }
}

private const val INSTRUMENTAL_BREAK_THRESHOLD_MS = 4500L
private const val HELD_LONG_NOTE_THRESHOLD_MS = 450L
private const val UNLIT_LYRIC_ALPHA = 0.34f
private const val WORD_SWEEP_FEATHER = 0.42f

private data class LineTimingWindow(
    val vocalEndMs: Long,
    val hasExplicitWordSync: Boolean,
    val hasInstrumentalBreakAfter: Boolean,
    val breakStartMs: Long,
    val breakEndMs: Long
)

private fun computeLineTimingWindow(
    lines: List<LyricLine>,
    index: Int
): LineTimingWindow {
    val line = lines[index]
    val nextLine = lines.getOrNull(index + 1)
    if (nextLine == null) {
        return LineTimingWindow(
            vocalEndMs = line.endMs.coerceAtLeast(line.startMs + 800L),
            hasExplicitWordSync = line.words.size >= 2,
            hasInstrumentalBreakAfter = false,
            breakStartMs = 0L,
            breakEndMs = 0L
        )
    }

    val nextStart = nextLine.startMs
    val estimatedVocalMsByText = (line.fullText.trim().length * 75L).coerceIn(900L, 4200L)
    val looksLikeRealWordSync = line.hasWordTimestamps || (
        line.words.size >= 2 &&
            (line.words[line.words.lastIndex - 1].endMs - line.startMs) <= estimatedVocalMsByText + 1200L
        )

    // Se il modello ha giÃ  un endMs esplicito prima della riga successiva, usalo direttamente
    if (line.endMs in (line.startMs + 400L) until nextStart) {
        val gap = nextStart - line.endMs
        return LineTimingWindow(
            vocalEndMs = line.endMs,
            hasExplicitWordSync = looksLikeRealWordSync,
            hasInstrumentalBreakAfter = gap >= INSTRUMENTAL_BREAK_THRESHOLD_MS,
            breakStartMs = line.endMs,
            breakEndMs = nextStart
        )
    }

    // LRC standard (endMs == nextStart): stima la fine del cantato se segue una pausa > 900ms
    val rawSpan = (nextStart - line.startMs).coerceAtLeast(800L)
    val estimatedVocalMs = if (looksLikeRealWordSync && line.words.last().startMs > line.startMs) {
        val lastWord = line.words.last()
        val lastWordEstMs = (lastWord.text.trim().length * 140L).coerceIn(500L, 2200L)
        ((lastWord.startMs - line.startMs) + lastWordEstMs).coerceAtLeast(900L)
    } else {
        estimatedVocalMsByText
    }
    val candidateVocalEnd = (line.startMs + estimatedVocalMs).coerceAtMost(nextStart)
    val gap = nextStart - candidateVocalEnd
    val hasBreak = gap >= INSTRUMENTAL_BREAK_THRESHOLD_MS && rawSpan >= estimatedVocalMs + INSTRUMENTAL_BREAK_THRESHOLD_MS
    val effectiveVocalEnd = if (gap > 900L) candidateVocalEnd else nextStart.coerceAtLeast(line.startMs + 800L)
    return LineTimingWindow(
        vocalEndMs = effectiveVocalEnd,
        hasExplicitWordSync = looksLikeRealWordSync,
        hasInstrumentalBreakAfter = hasBreak,
        breakStartMs = if (hasBreak) candidateVocalEnd else 0L,
        breakEndMs = if (hasBreak) nextStart else 0L
    )
}

private fun buildEffectiveWords(
    line: LyricLine,
    timing: LineTimingWindow
): List<LyricWord> {
    if (line.words.isEmpty()) return emptyList()
    if (timing.vocalEndMs >= line.endMs - 150L && !timing.hasInstrumentalBreakAfter) return line.words

    if (timing.hasExplicitWordSync) {
        return line.words.mapIndexed { idx, w ->
            if (idx == line.words.lastIndex) {
                w.copy(endMs = timing.vocalEndMs.coerceAtLeast(w.startMs + 120L))
            } else {
                w
            }
        }
    }

    // Rimappa le parole sintetiche proporzionalmente dentro [line.startMs .. timing.vocalEndMs]
    val totalChars = line.words.sumOf { it.text.trim().length.coerceAtLeast(1) }.coerceAtLeast(1)
    val vocalDuration = (timing.vocalEndMs - line.startMs).coerceAtLeast(500L)
    var cursor = line.startMs
    return line.words.mapIndexed { idx, w ->
        val slice = (vocalDuration * w.text.trim().length.coerceAtLeast(1)) / totalChars
        val wStart = cursor
        val wEnd = if (idx == line.words.lastIndex) timing.vocalEndMs else (cursor + slice)
        cursor = wEnd
        w.copy(startMs = wStart, endMs = wEnd.coerceAtLeast(wStart + 80L))
    }
}

private fun groupWordsIntoClusters(words: List<LyricWord>): List<List<LyricWord>> {
    if (words.isEmpty()) return emptyList()
    val clusters = ArrayList<List<LyricWord>>(words.size)
    var current = ArrayList<LyricWord>(2)
    for (w in words) {
        if (w.text.isBlank()) continue
        current.add(w)
        if (w.text.last().isWhitespace()) {
            clusters.add(current)
            current = ArrayList(2)
        }
    }
    if (current.isNotEmpty()) {
        clusters.add(current)
    }
    return clusters
}

private fun sweepAlphaAt(u: Float, front: Float, feather: Float): Float {
    val t = ((front + feather * 0.5f - u) / feather).coerceIn(0f, 1f)
    val smooth = t * t * (3f - 2f * t)
    return UNLIT_LYRIC_ALPHA + (1f - UNLIT_LYRIC_ALPHA) * smooth
}

private val UnlitSweepBrush = androidx.compose.ui.graphics.SolidColor(
    Color.White.copy(alpha = UNLIT_LYRIC_ALPHA)
)
private val LitSweepBrush = androidx.compose.ui.graphics.SolidColor(Color.White)

private fun buildSweepBrush(
    progress: Float,
    widthPx: Float
): Brush {
    if (widthPx <= 1f) {
        val alpha = UNLIT_LYRIC_ALPHA + (1f - UNLIT_LYRIC_ALPHA) * progress.coerceIn(0f, 1f)
        return androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = alpha))
    }
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0.001f) return UnlitSweepBrush
    if (p >= 0.999f) return LitSweepBrush

    val feather = WORD_SWEEP_FEATHER
    val front = -feather * 0.5f + p * (1f + feather)
    val u1 = (front - feather * 0.5f).coerceIn(0.01f, 0.97f)
    val u2 = front.coerceIn(u1, 0.98f)
    val u3 = (front + feather * 0.5f).coerceIn(u2, 0.99f)

    return Brush.horizontalGradient(
        0f to Color.White.copy(alpha = sweepAlphaAt(0f, front, feather)),
        u1 to Color.White.copy(alpha = sweepAlphaAt(u1, front, feather)),
        u2 to Color.White.copy(alpha = sweepAlphaAt(u2, front, feather)),
        u3 to Color.White.copy(alpha = sweepAlphaAt(u3, front, feather)),
        1f to Color.White.copy(alpha = sweepAlphaAt(1f, front, feather)),
        startX = 0f,
        endX = widthPx
    )
}

private fun computeHeldNoteEnvelope(rawProgress: Float): Float {
    if (rawProgress <= 0.005f || rawProgress >= 0.995f) return 0f
    return when {
        rawProgress <= 0.42f -> EaseInOutCubic.transform((rawProgress / 0.42f).coerceIn(0f, 1f))
        rawProgress < 0.64f -> 1f
        else -> 1f - EaseInOutCubic.transform(((rawProgress - 0.64f) / 0.36f).coerceIn(0f, 1f))
    }
}

@Composable
private fun LiquidLyricLineItem(
    line: LyricLine,
    timing: LineTimingWindow,
    isFirstLine: Boolean,
    isActive: Boolean,
    isUserScrolling: Boolean = false,
    offsetFromActive: Int,
    waveState: ScrollWaveState,
    index: Int,
    font: FontFamily,
    voiceColor: Color = Color.White,
    accentGlowColor: Color = Color.White,
    currentPosProvider: () -> Long,
    onClick: () -> Unit
) {
    val isInIntroBreak by remember(isFirstLine, line) {
        derivedStateOf {
            isFirstLine &&
                line.startMs >= INSTRUMENTAL_BREAK_THRESHOLD_MS &&
                currentPosProvider() < line.startMs
        }
    }
    val isInPostBreak by remember(isActive, timing) {
        derivedStateOf {
            isActive &&
                timing.hasInstrumentalBreakAfter &&
                currentPosProvider().let { it >= timing.breakStartMs && it < timing.breakEndMs }
        }
    }

    val distance = abs(offsetFromActive)
    val isPast = offsetFromActive < 0

    val targetAlpha = AppleMusicScrollPhysics.computeDepthAlpha(
        distanceFromActive = if (isActive) 0 else distance,
        isUserScrolling = isUserScrolling
    )
    val targetBlurDp = AppleMusicScrollPhysics.computeDepthBlurDp(
        distanceFromActive = if (isActive) 0 else distance,
        isUserScrolling = isUserScrolling
    )

    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()

    val animAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(LyricSettleDurationMs, easing = LyricCurve),
        label = "rowAlpha"
    )
    val animBlurDp by animateFloatAsState(
        targetValue = targetBlurDp,
        animationSpec = tween(LyricSettleDurationMs, easing = FastOutSlowInEasing),
        label = "rowBlurDp"
    )
    val animScale by animateFloatAsState(
        targetValue = when {
            isPressed -> PressedRowScale
            isActive -> 1f
            else -> InactiveRowScale
        },
        animationSpec = spring(
            dampingRatio = AppleMusicScrollPhysics.SPRING_DAMPING_RATIO,
            stiffness = if (isPressed) 520f else AppleMusicScrollPhysics.SPRING_STIFFNESS
        ),
        label = "rowScale"
    )

    val cascadeTranslationY = remember { Animatable(0f) }
    LaunchedEffect(waveState.id, isUserScrolling) {
        if (isUserScrolling) {
            cascadeTranslationY.snapTo(0f)
            return@LaunchedEffect
        }
        if (waveState.id == 0 || abs(waveState.deltaPx) <= 1f) return@LaunchedEffect
        val distanceFromFocus = abs(index - waveState.focusIndex)
        val staggerDelayMs = AppleMusicScrollPhysics.computeStaggerDelayMs(distanceFromFocus)
        if (staggerDelayMs <= 0f) {
            cascadeTranslationY.snapTo(0f)
            return@LaunchedEffect
        }
        val initialOffset = (waveState.deltaPx * 0.36f).coerceIn(-120f, 120f)
        cascadeTranslationY.snapTo(initialOffset)
        delay(staggerDelayMs.roundToLong())
        cascadeTranslationY.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                dampingRatio = AppleMusicScrollPhysics.SPRING_DAMPING_RATIO,
                stiffness = AppleMusicScrollPhysics.SPRING_STIFFNESS
            )
        )
    }

    val isSecondary = line.vocalRole == VocalRole.SECONDARY
    val isDuet = line.vocalRole == VocalRole.DUET_ALT
    val alignOpposite = isSecondary || isDuet
    val roleAlphaMul = if (isSecondary) 0.72f else 1f
    val roleFontSizeSp = if (isSecondary) 20f else 28f
    val lineTextAlign = if (alignOpposite) TextAlign.End else TextAlign.Start
    val lineSweepRtl = isRtlText(line.fullText)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = animScale
                scaleY = animScale
                transformOrigin = TransformOrigin(if (alignOpposite) 1f else 0f, 0.5f)
                alpha = animAlpha * roleAlphaMul
                translationY = cascadeTranslationY.value
                renderEffect = LyricBlurEffectCache.forRadiusPx(animBlurDp.coerceAtLeast(0f).dp.toPx())
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        if (isFirstLine && line.startMs >= INSTRUMENTAL_BREAK_THRESHOLD_MS) {
            AnimatedVisibility(
                visible = isInIntroBreak,
                enter = fadeIn(tween(300)) + scaleIn(
                    initialScale = 0.72f,
                    animationSpec = tween(300, easing = EaseInOutCubic)
                ) + expandVertically(tween(300)),
                exit = fadeOut(tween(300)) + scaleOut(
                    targetScale = 0.72f,
                    animationSpec = tween(300, easing = EaseInOutCubic)
                ) + shrinkVertically(tween(300))
            ) {
                InstrumentalBreakDotsRow(
                    startMs = 0L,
                    endMs = line.startMs.coerceAtLeast(1L),
                    currentPosProvider = currentPosProvider,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }
        }

        if (line.hasWordTimestamps && line.words.isNotEmpty()) {
            AppleMusicSweptLine(
                line = line,
                positionProvider = currentPosProvider,
                isActive = isActive,
                isPast = isPast,
                fontSizeSp = roleFontSizeSp,
                textAlign = lineTextAlign,
                sweepRtl = lineSweepRtl,
                voiceColor = voiceColor,
                accentGlowColor = accentGlowColor
            )
        } else {
            val lineLit by animateFloatAsState(
                targetValue = if (isActive || isPast) 1f else UnsungTextAlpha,
                animationSpec = tween(LyricSettleDurationMs, easing = LyricCurve),
                label = "plainLineLit"
            )
            Text(
                text = line.fullText,
                style = TextStyle(
                    fontSize = roleFontSizeSp.sp,
                    lineHeight = (roleFontSizeSp * 1.24f).sp,
                    fontWeight = if (isSecondary) FontWeight.SemiBold else FontWeight.Bold,
                    letterSpacing = (-0.45).sp,
                    textAlign = lineTextAlign
                ),
                color = voiceColor.copy(alpha = lineLit),
                modifier = Modifier.fillMaxWidth().padding(RowGlowInset)
            )
        }

        val transText = line.translation
        if (!transText.isNullOrBlank()) {
            Text(
                text = transText,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = if (isActive) 0.82f else 0.45f),
                modifier = Modifier.padding(start = RowGlowInset, end = RowGlowInset, bottom = RowGlowInset)
            )
        }

        if (timing.hasInstrumentalBreakAfter) {
            AnimatedVisibility(
                visible = isInPostBreak,
                enter = fadeIn(tween(300)) + scaleIn(
                    initialScale = 0.72f,
                    animationSpec = tween(300, easing = EaseInOutCubic)
                ) + expandVertically(tween(300)),
                exit = fadeOut(tween(300)) + scaleOut(
                    targetScale = 0.72f,
                    animationSpec = tween(300, easing = EaseInOutCubic)
                ) + shrinkVertically(tween(300))
            ) {
                InstrumentalBreakDotsRow(
                    startMs = timing.breakStartMs,
                    endMs = timing.breakEndMs,
                    currentPosProvider = currentPosProvider,
                    modifier = Modifier.padding(top = 18.dp)
                )
            }
        }
    }
}

@Composable
private fun LyricWordSweepText(
    wordText: String,
    startMs: Long,
    endMs: Long,
    currentPosProvider: () -> Long,
    font: FontFamily
) {
    val wordDurationMs = remember(startMs, endMs) { (endMs - startMs).coerceAtLeast(1L) }
    val overlapTailMs = remember(wordDurationMs) { (wordDurationMs / 8L).coerceAtMost(40L) }
    val sweepStartMs = startMs
    val sweepDurationMs = remember(startMs, endMs, overlapTailMs) {
        ((endMs + overlapTailMs) - startMs).coerceAtLeast(1L)
    }
    val isLongNoteEligible = wordDurationMs >= HELD_LONG_NOTE_THRESHOLD_MS

    Text(
        text = wordText,
        fontFamily = font,
        color = Color.White,
        fontSize = 26.sp,
        lineHeight = 33.sp,
        letterSpacing = (-0.55).sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .drawBehind {
                if (isLongNoteEligible) {
                    val posMs = currentPosProvider()
                    val rawProgress = ((posMs - startMs).toFloat() / wordDurationMs.toFloat()).coerceIn(0f, 1f)
                    val holdEnv = computeHeldNoteEnvelope(rawProgress)
                    if (holdEnv > 0.02f) {
                        val radius = (size.maxDimension * 0.72f).coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to Color.White.copy(alpha = 0.24f * holdEnv),
                                1f to Color.Transparent,
                                center = center,
                                radius = radius
                            ),
                            radius = radius,
                            center = center
                        )
                    }
                }
            }
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                if (isLongNoteEligible) {
                    val posMs = currentPosProvider()
                    val rawProgress = ((posMs - startMs).toFloat() / wordDurationMs.toFloat()).coerceIn(0f, 1f)
                    val holdEnv = computeHeldNoteEnvelope(rawProgress)
                    if (holdEnv > 0.001f) {
                        translationY = -3.dp.toPx() * holdEnv
                        val s = 1f + 0.04f * holdEnv
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0.5f, 0.65f)
                    }
                }
            }
            .drawWithContent {
                val posMs = currentPosProvider()
                val sweepProgress = ((posMs - sweepStartMs).toFloat() / sweepDurationMs.toFloat()).coerceIn(0f, 1f)
                drawContent()
                drawRect(
                    brush = buildSweepBrush(sweepProgress, size.width),
                    blendMode = BlendMode.SrcIn
                )
            }
    )
}

@Composable
private fun InstrumentalBreakDotsRow(
    startMs: Long,
    endMs: Long,
    currentPosProvider: () -> Long,
    modifier: Modifier = Modifier
) {
    val spanMs = remember(startMs, endMs) { (endMs - startMs).coerceAtLeast(1L) }
    Canvas(
        modifier = modifier
            .padding(vertical = 4.dp)
            .size(width = 70.dp, height = 18.dp)
    ) {
        val posMs = currentPosProvider()
        val progress = ((posMs - startMs).toFloat() / spanMs.toFloat()).coerceIn(0f, 1f)
        val breatheWave = (0.5f + 0.5f * sin(posMs / 280.0)).toFloat()
        val baseRadius = 5.5.dp.toPx()
        val haloBaseRadius = 8.dp.toPx()
        val pitchPx = 27.dp.toPx()
        val startCenterX = 8.dp.toPx()
        val cy = size.height * 0.5f

        for (dotIdx in 0 until 3) {
            val dotFill = ((progress * 3f) - dotIdx).coerceIn(0f, 1f)
            val isCurrentDot = dotIdx == (progress * 3f).toInt().coerceIn(0, 2)
            val pulse = if (isCurrentDot) {
                (sin(dotFill * PI).toFloat() * 0.55f + breatheWave * 0.45f).coerceIn(0f, 1f)
            } else {
                0f
            }
            val dotAlpha = (0.24f + 0.74f * dotFill + 0.10f * pulse).coerceIn(0.24f, 1f)
            val dotScale = 0.88f + 0.14f * dotFill + 0.16f * pulse
            val haloAlpha = (0.28f * pulse + 0.16f * dotFill).coerceIn(0f, 0.42f)
            val center = Offset(startCenterX + dotIdx * pitchPx, cy)

            if (haloAlpha > 0.02f) {
                drawCircle(
                    color = Color.White.copy(alpha = haloAlpha),
                    radius = haloBaseRadius * dotScale,
                    center = center
                )
            }
            drawCircle(
                color = Color.White.copy(alpha = dotAlpha),
                radius = baseRadius * dotScale,
                center = center
            )
        }
    }
}

// ------------------------------------------------------------
// 9. Modale Impostazioni & Verifica Stato (con Diagnostica Shader & FPS Reali)
// ------------------------------------------------------------
@Composable
private fun LiquidSettingsModal(
    font: FontFamily,
    cover: Bitmap?,
    tintColor: Color,
    dismissEnabled: Boolean = true,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val composeView = LocalView.current
    val preferredPlayer by AppPreferences.preferredPlayer.collectAsState()
    val defaultOffsetMs by AppPreferences.defaultSyncOffsetMs.collectAsState()
    val activePkg by LyricsPlaybackStore.activePlayerPackage.collectAsState()
    val lastPkg by AppPreferences.lastActiveMusicPackage.collectAsState()
    val shaderStatus by LiquidGlassDiagnostics.shaderStatus.collectAsState()
    val shaderSafeMode by AppPreferences.shaderSafeMode.collectAsState()
    val shaderFailed = shaderSafeMode ||
        (shaderStatus != "AGSL OK" && shaderStatus != "AGSL non inizializzato")
    val lastCrash by AppPreferences.lastUncaughtCrash.collectAsState()

    val notifGranted = BitChordListenerService.isNotificationAccessGranted(context)
    val postNotifOk = BitChordListenerService.areNotificationsEnabled(context)
    val serviceAlive by BitChordListenerService.isServiceConnected.collectAsState()
    val accConnected = false
    val lastAccPkg by LyricsPlaybackStore.lastAccessibilityPackage.collectAsState()
    val lastAccMatch by LyricsPlaybackStore.lastAccessibilityRawMatch.collectAsState()
    val currentAudioSpec by LyricsPlaybackStore.audioSpecBadge.collectAsState()
    var resumeTrigger by remember { mutableIntStateOf(0) }
    val lifecycleOwner = context as? androidx.lifecycle.LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                resumeTrigger++
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
        }
    }
    val bitChordAccessibilityOk = false

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (dismissEnabled) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        val modalShape = LiquidGlassTokens.FrostedSheetGlass.defaultShape
        LiquidGlassContainer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            cover = cover,
            tintColor = tintColor,
            shape = modalShape,
            cornerRadius = LiquidGlassTokens.FrostedSheetGlass.cornerRadius,
            preset = LiquidGlassPreset.SheetGlass
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp)
            ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.42f))
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Impostazioni & Stato",
                    fontFamily = font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.5).sp,
                    color = Color.White
                )
                GlassCircleIconButton(
                    size = 34.dp,
                    elevated = false,
                    onClick = onDismiss
                ) {
                    CloseIcon(size = 13.dp)
                }
            }

            // Legacy shader state remains visible for crash diagnostics.
            if (shaderSafeMode) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = 0.22f))
                        .border(0.8.dp, Color(0xFFFBBF24).copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Shader AGSL disattivato automaticamente dopo crash nativo",
                        fontFamily = font,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFDE68A)
                    )
                    Spacer(Modifier.height(8.dp))
                    GlassPillTextButton(
                        label = "Riattiva Shader AGSL",
                        font = font,
                        onClick = {
                            LiquidGlassDiagnostics.shaderFrameVerified = false
                            AppPreferences.setShaderSafeMode(context, false)
                        }
                    )
                }
            } else if (shaderFailed) {
                // Show prior renderer diagnostics when available.
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Shader Liquid Glass non attivo: $shaderStatus",
                    fontFamily = font,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFFCA5A5),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.24f))
                        .border(0.8.dp, Color(0xFFF87171).copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            // Eventuale crash non gestito catturato all'avvio precedente
            if (lastCrash.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Ultimo crash rilevato (tocca per pulire):\n$lastCrash",
                    fontFamily = font,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    color = Color(0xFFFEE2E2),
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFDC2626).copy(alpha = 0.28f))
                        .border(0.8.dp, Color(0xFFF87171).copy(alpha = 0.60f), RoundedCornerShape(14.dp))
                        .clickable { AppPreferences.clearLastCrash(context) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            Spacer(Modifier.height(18.dp))

            // SEZIONE 1: VERIFICA SISTEMA
            Text(
                text = "VERIFICA SISTEMA",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.8.sp,
                color = Color.White.copy(alpha = 0.62f)
            )
            Spacer(Modifier.height(10.dp))

            DiagnosticRow(
                label = "Notifiche & Pillola",
                status = if (postNotifOk) "Attivo" else "Richiesto",
                ok = postNotifOk,
                font = font,
                onClick = { openAppNotificationSettings(context) }
            )
            Spacer(Modifier.height(8.dp))
            DiagnosticRow(
                label = "Accesso alle notifiche",
                status = if (notifGranted) "Attivo" else "Richiesto",
                ok = notifGranted,
                font = font,
                onClick = { openNotificationListenerSettings(context) }
            )
            Spacer(Modifier.height(8.dp))
            DiagnosticRow(
                label = "QualitÃ  reale BitChord",
                status = if (bitChordAccessibilityOk) "Attivo" else "Non attivo",
                ok = bitChordAccessibilityOk,
                font = font,
                onClick = { openAccessibilitySettings(context) }
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (bitChordAccessibilityOk) {
                    "Attivo"
                } else {
                    "Spento (abilita prima \"Consenti impostazioni con restrizioni\" in Info App)"
                },
                fontFamily = font,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (bitChordAccessibilityOk) Color(0xFF86EFAC) else Color(0xFFFDE68A),
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Pkg: ${lastAccPkg.ifBlank { activePkg.ifBlank { "nessuno" } }} â€¢ " +
                    "Letto: ${currentAudioSpec.ifBlank { lastAccMatch.ifBlank { "nessuno" } }}",
                fontFamily = font,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            Spacer(Modifier.height(8.dp))
            DiagnosticRow(
                label = "Servizio DynamicLyrics",
                status = if (serviceAlive) "Attivo" else "Riaggancia",
                ok = serviceAlive,
                font = font,
                onClick = {
                    if (serviceAlive) {
                        BitChordListenerService.ensureConnected(context, forceRepublish = true)
                    } else {
                        BitChordListenerService.forceHardRebind(context)
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            DiagnosticRow(
                label = "Info App & Batteria",
                status = "Apri impostazioni",
                ok = AppPreferences.appInfoStepDone.collectAsState().value,
                font = font,
                onClick = { openAppInfoSettings(context) }
            )
            Spacer(Modifier.height(8.dp))
            DiagnosticRow(
                label = "Player rilevato",
                status = activePkg.ifBlank { lastPkg.ifBlank { "In attesa di musica" } },
                ok = activePkg.isNotBlank() || lastPkg.isNotBlank(),
                font = font,
                onClick = { BitChordListenerService.ensureConnected(context, forceRepublish = true) }
            )
            Spacer(Modifier.height(8.dp))
            DiagnosticRow(
                label = "Motore Liquid Glass",
                status = if (shaderSafeMode) "Safe Mode (tocca per riattivare)" else shaderStatus,
                ok = !shaderSafeMode && shaderStatus == "AGSL OK",
                font = font,
                onClick = {
                    if (shaderSafeMode) {
                        LiquidGlassDiagnostics.shaderFrameVerified = false
                        AppPreferences.setShaderSafeMode(context, false)
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            DiagnosticRow(
                label = "Log crash precedente",
                status = if (lastCrash.isBlank()) "Nessuno" else "Presente (tocca per pulire)",
                ok = lastCrash.isBlank(),
                font = font,
                onClick = { AppPreferences.clearLastCrash(context) }
            )

            Spacer(Modifier.height(10.dp))

            Spacer(Modifier.height(22.dp))

            // SEZIONE 3: PLAYER PREDEFINITO
            Text(
                text = "PLAYER PREDEFINITO (TASTO PLAY)",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.8.sp,
                color = Color.White.copy(alpha = 0.62f)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Automatico usa sempre l'ultima app musicale avviata senza risvegliare Spotify.",
                fontFamily = font,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.72f)
            )
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PreferredPlayer.entries.forEach { player ->
                    val selected = player == preferredPlayer
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val chipScale by animateFloatAsState(
                        targetValue = if (pressed) 0.94f else 1f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 560f),
                        label = "playerChipScale"
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = chipScale
                                scaleY = chipScale
                            }
                            .iosGlassButton(
                                RoundedCornerShape(50),
                                elevated = selected,
                                pressed = pressed,
                                tintColor = if (selected) Color(0xFF6366F1).copy(alpha = 0.44f) else Color.Transparent
                            )
                            .clickable(
                                interactionSource = interaction,
                                indication = null
                            ) {
                                AppPreferences.setPreferredPlayer(context, player)
                                BitChordListenerService.ensureConnected(context, forceRepublish = true)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = player.label,
                            fontFamily = font,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 13.sp,
                            color = Color.White
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            // SEZIONE 4: OFFSET PREDEFINITO
            Text(
                text = "OFFSET PREDEFINITO",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.8.sp,
                color = Color.White.copy(alpha = 0.62f)
            )
            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .iosGlassButton(
                        LiquidGlassTokens.concentricShape(LiquidGlassTokens.FrostedSheetGlass.cornerRadius, 20.dp),
                        elevated = false
                    )
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = formatSyncOffset(defaultOffsetMs),
                    fontFamily = font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = (-0.4).sp,
                    color = Color.White
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassPillTextButton(
                        label = "-0.10s",
                        font = font,
                        onClick = { AppPreferences.setDefaultSyncOffsetMs(context, defaultOffsetMs - 100L) }
                    )
                    GlassPillTextButton(
                        label = "-0.01s",
                        font = font,
                        onClick = { AppPreferences.setDefaultSyncOffsetMs(context, defaultOffsetMs - 10L) }
                    )
                    GlassPillTextButton(
                        label = "+0.01s",
                        font = font,
                        onClick = { AppPreferences.setDefaultSyncOffsetMs(context, defaultOffsetMs + 10L) }
                    )
                    GlassPillTextButton(
                        label = "+0.10s",
                        font = font,
                        onClick = { AppPreferences.setDefaultSyncOffsetMs(context, defaultOffsetMs + 100L) }
                    )
                }

                if (defaultOffsetMs != AppPreferences.FACTORY_DEFAULT_OFFSET_MS) {
                    Text(
                        text = "Ripristina +0.60s",
                        fontFamily = font,
                        fontSize = 11.5.sp,
                        color = Color(0xFF93C5FD),
                        modifier = Modifier.clickable {
                            AppPreferences.setDefaultSyncOffsetMs(
                                context,
                                AppPreferences.FACTORY_DEFAULT_OFFSET_MS
                            )
                        }
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    status: String,
    ok: Boolean,
    font: FontFamily,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .iosGlassButton(
                LiquidGlassTokens.concentricShape(LiquidGlassTokens.FrostedSheetGlass.cornerRadius, 20.dp),
                elevated = false
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(
                    if (ok) Color(0xFF22C55E).copy(alpha = 0.26f)
                    else Color(0xFFF59E0B).copy(alpha = 0.24f)
                )
        ) {
            CheckIcon(
                color = if (ok) Color(0xFF4ADE80) else Color(0xFFFCD34D),
                size = 14.dp
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            fontFamily = font,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            letterSpacing = (-0.2).sp,
            color = Color.White,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = status,
            fontFamily = font,
            fontSize = 12.sp,
            color = if (ok) Color(0xFF86EFAC) else Color(0xFFFDE68A),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ------------------------------------------------------------
// 10. Pulsanti Modale & Icone Vector
// ------------------------------------------------------------
@Composable
private fun GlassPillTextButton(
    label: String,
    font: FontFamily,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
        label = "pillBtnScale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .iosGlassButton(RoundedCornerShape(50), elevated = pressed, pressed = pressed)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            fontFamily = font,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            letterSpacing = (-0.2).sp,
            color = Color.White,
            maxLines = 1,
            style = GlassTextShadowStyle
        )
    }
}

@Composable
private fun GlassCircleIconButton(
    size: Dp,
    elevated: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val isPressed = enabled && pressed
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.91f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
        label = "circleBtnScale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .iosGlassButton(CircleShape, elevated = elevated || isPressed, pressed = isPressed)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        content()
    }
}

@Composable
private fun HamburgerIcon(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = size.toPx() * 0.12f
        val y1 = this.size.height * 0.24f
        val y2 = this.size.height * 0.50f
        val y3 = this.size.height * 0.76f
        drawLine(Color.White, Offset(0f, y1), Offset(this.size.width, y1), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(0f, y2), Offset(this.size.width, y2), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(0f, y3), Offset(this.size.width, y3), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun CheckIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val path = Path().apply {
            moveTo(this@Canvas.size.width * 0.16f, this@Canvas.size.height * 0.52f)
            lineTo(this@Canvas.size.width * 0.42f, this@Canvas.size.height * 0.78f)
            lineTo(this@Canvas.size.width * 0.86f, this@Canvas.size.height * 0.26f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(
                width = size.toPx() * 0.15f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@Composable
private fun GearIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val outerR = this.size.minDimension * 0.44f
        val innerR = this.size.minDimension * 0.20f
        val strokeW = size.toPx() * 0.12f

        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val x1 = cx + (outerR * 0.72f * cos(angle)).toFloat()
            val y1 = cy + (outerR * 0.72f * sin(angle)).toFloat()
            val x2 = cx + (outerR * cos(angle)).toFloat()
            val y2 = cy + (outerR * sin(angle)).toFloat()
            drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = strokeW, cap = StrokeCap.Round)
        }
        drawCircle(color, radius = outerR * 0.68f, style = Stroke(width = strokeW))
        drawCircle(color, radius = innerR, style = Stroke(width = strokeW * 0.85f))
    }
}

@Composable
private fun CloseIcon(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = size.toPx() * 0.14f
        drawLine(Color.White, Offset(0f, 0f), Offset(this.size.width, this.size.height), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(this.size.width, 0f), Offset(0f, this.size.height), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun PlayIcon(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val path = Path().apply {
            moveTo(this@Canvas.size.width * 0.30f, this@Canvas.size.height * 0.16f)
            lineTo(this@Canvas.size.width * 0.86f, this@Canvas.size.height * 0.50f)
            lineTo(this@Canvas.size.width * 0.30f, this@Canvas.size.height * 0.84f)
            close()
        }
        drawPath(
            path = path,
            color = Color.White,
            style = Stroke(width = 3.5f, join = StrokeJoin.Round, cap = StrokeCap.Round)
        )
        drawPath(path = path, color = Color.White)
    }
}

@Composable
private fun PauseIcon(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width * 0.22f
        val h = this.size.height * 0.64f
        val top = (this.size.height - h) / 2f
        val r = CornerRadius(w / 2f, w / 2f)
        drawRoundRect(Color.White, Offset(this.size.width * 0.22f, top), Size(w, h), r)
        drawRoundRect(Color.White, Offset(this.size.width * 0.56f, top), Size(w, h), r)
    }
}

@Composable
private fun SkipNextIcon(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val path = Path().apply {
            moveTo(this@Canvas.size.width * 0.18f, this@Canvas.size.height * 0.20f)
            lineTo(this@Canvas.size.width * 0.68f, this@Canvas.size.height * 0.50f)
            lineTo(this@Canvas.size.width * 0.18f, this@Canvas.size.height * 0.80f)
            close()
        }
        drawPath(path, Color.White)
        val barW = this.size.width * 0.13f
        drawRoundRect(
            Color.White,
            Offset(this.size.width * 0.72f, this.size.height * 0.20f),
            Size(barW, this.size.height * 0.60f),
            CornerRadius(barW / 2f, barW / 2f)
        )
    }
}

@Composable
private fun SkipPrevIcon(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val path = Path().apply {
            moveTo(this@Canvas.size.width * 0.82f, this@Canvas.size.height * 0.20f)
            lineTo(this@Canvas.size.width * 0.32f, this@Canvas.size.height * 0.50f)
            lineTo(this@Canvas.size.width * 0.82f, this@Canvas.size.height * 0.80f)
            close()
        }
        drawPath(path, Color.White)
        val barW = this.size.width * 0.13f
        drawRoundRect(
            Color.White,
            Offset(this.size.width * 0.15f, this.size.height * 0.20f),
            Size(barW, this.size.height * 0.60f),
            CornerRadius(barW / 2f, barW / 2f)
        )
    }
}

@Composable
private fun LyricsQuoteIcon(size: Dp, active: Boolean) {
    val tint = if (active) Color.White else Color.White.copy(alpha = 0.65f)
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.10f
        val bubbleR = CornerRadius(w * 0.22f, w * 0.22f)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, h * 0.12f),
            size = Size(w * 0.84f, h * 0.68f),
            cornerRadius = bubbleR,
            style = Stroke(width = stroke)
        )
        // Due virgolette stilizzate / righe testi all'interno della bolla (zero allocazioni)
        val lineStroke = w * 0.10f
        drawLine(
            color = tint,
            start = Offset(w * 0.28f, h * 0.36f),
            end = Offset(w * 0.72f, h * 0.36f),
            strokeWidth = lineStroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.28f, h * 0.56f),
            end = Offset(w * 0.58f, h * 0.56f),
            strokeWidth = lineStroke,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = tint,
            radius = w * 0.08f,
            center = Offset(w * 0.30f, h * 0.87f)
        )
    }
}

@Composable
private fun MiniWaveIcon(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val heights = floatArrayOf(0.45f, 0.90f, 0.45f)
        val barW = this.size.width * 0.20f
        val gap = this.size.width * 0.14f
        val startX = (this.size.width - (barW * 3 + gap * 2)) / 2f
        val cy = this.size.height / 2f
        for (i in 0 until 3) {
            val h = this.size.height * heights[i]
            drawRoundRect(
                Color.White.copy(alpha = 0.88f),
                Offset(startX + i * (barW + gap), cy - h / 2f),
                Size(barW, h),
                CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

// ------------------------------------------------------------
// Helper di sistema
// ------------------------------------------------------------
fun openAppInfoSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
    }
}

fun openAppNotificationSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
        openAppInfoSettings(context)
    }
}

fun openNotificationListenerSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
    }
}

fun openAccessibilitySettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
    }
}

private fun formatPlayerTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.US, "%02d:%02d", min, sec)
}

@Composable
private fun rememberIsLifecycleResumed(onResume: (() -> Unit)? = null): Boolean {
    val context = LocalContext.current
    val owner = context as? LifecycleOwner
    var isResumed by remember(owner) {
        mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true)
    }
    val currentOnResume by rememberUpdatedState(onResume)
    DisposableEffect(owner) {
        if (owner == null) return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            isResumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_RESUME) {
                currentOnResume?.invoke()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return isResumed
}
