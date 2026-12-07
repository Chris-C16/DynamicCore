package com.dynamiccore.app



import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.bitchord.island.BitChordListenerService
import com.bitchord.island.LiquidGlassLyricsPlayerScreen
import com.bitchord.island.LyricsPlaybackStore
import com.bitchord.island.LiquidAmbientBackground
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.ui.BindFrameRateLock
import com.dynamiccore.core.ui.glass.LiquidGlassBackdropLayout
import com.dynamiccore.core.ui.glass.LiquidGlassEdge
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassPreset
import com.dynamiccore.core.ui.glass.LiquidGlassScrollEdgeFade
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.ProvideLiquidGlassCompactWindow
import com.dynamiccore.core.ui.glass.liquidGlassContentTickState
import com.dynamiccore.location.LocationPollingService
import com.dynamiccore.onboarding.PermissionsSetupScreen
import com.dynamiccore.onboarding.readSetupReadiness
import com.dynamiccore.location.LocationScreen
import com.dynamiccore.water.WaterPreferences
import com.dynamiccore.water.WaterScreen
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.livematch.island.engine.MatchClock
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.model.LiveMatch
import com.livematch.island.model.MatchPeriod
import com.livematch.island.ui.HomeScreen
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class HomeTab(val id: String, val label: String, val glyph: String) {
    HUB("hub", "Hub", "⌂"),
    MUSIC("music", "Musica", "♫"),
    FOOTBALL("football", "Partita", "⚽"),
    LOCATION("location", "Luoghi", "⌖"),
    WATER("water", "Acqua", "◉")
}

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        if (DynamicCoreControlStore.isModuleEnabled(this, "lyrics") &&
            BitChordListenerService.isNotificationAccessGranted(this)
        ) {
            BitChordListenerService.ensureConnected(this, forceRepublish = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DynamicCoreTheme {
                DynamicCoreHome()
            }
        }
    }
}

@Composable
private fun IslandCoordinatorSync() {
    val coordinator = HyperIslandCoordinator.shared
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val title by LyricsPlaybackStore.title.collectAsState()
    val artist by LyricsPlaybackStore.artist.collectAsState()
    val playing by LyricsPlaybackStore.isPlaying.collectAsState()
    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()

    LaunchedEffect(title, artist, playing, enabledModules) {
        if ("lyrics" !in enabledModules || title.isBlank()) {
            coordinator.clearModuleContent("lyrics")
        } else {
            coordinator.updateBase(
                IslandContent.Music(
                    title = title,
                    subtitle = artist,
                    details = listOf(if (playing) "In riproduzione" else "In pausa"),
                    isPlaying = playing
                )
            )
        }
    }
    LaunchedEffect(matches, activeMatchId, enabledModules) {
        val activeMatch = matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull()
        if ("football" !in enabledModules || activeMatch == null) {
            coordinator.clearModuleContent("football")
        } else {
            coordinator.updateBase(activeMatch.toIslandContent())
        }
    }
}

@Composable
private fun KeepAliveTabContainer(
    activeTab: HomeTab,
    visitedTabs: List<HomeTab>,
    modifier: Modifier = Modifier,
    content: @Composable (HomeTab) -> Unit
) {
    var previousOrdinal by remember { mutableIntStateOf(activeTab.ordinal) }
    var forwardDirection by remember { mutableStateOf(true) }
    val enterProgress = remember { Animatable(1f) }

    LaunchedEffect(activeTab) {
        if (activeTab.ordinal != previousOrdinal) {
            forwardDirection = activeTab.ordinal > previousOrdinal
            previousOrdinal = activeTab.ordinal
            enterProgress.snapTo(0f)
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            )
        }
    }

    val activeIndex = visitedTabs.indexOf(activeTab)

    Layout(
        modifier = modifier,
        content = {
            visitedTabs.forEach { tab ->
                key(tab) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (tab == activeTab) {
                                    val p = enterProgress.value
                                    if (p >= 1f) {
                                        alpha = 1f
                                        translationX = 0f
                                        scaleX = 1f
                                        scaleY = 1f
                                    } else {
                                        val sign = if (forwardDirection) 1f else -1f
                                        val slidePx = 28.dp.toPx()
                                        alpha = p
                                        translationX = sign * slidePx * (1f - p)
                                        val scale = 0.985f + 0.015f * p
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                }
                            }
                    ) {
                        content(tab)
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val activePlaceable = measurables.getOrNull(activeIndex)?.measure(constraints)
        val width = activePlaceable?.width ?: constraints.minWidth
        val height = activePlaceable?.height ?: constraints.minHeight
        layout(width, height) {
            activePlaceable?.placeRelative(0, 0)
        }
    }
}

@Composable
private fun DynamicCoreHome() {
    val targetFps by LyricsPreferences.targetFps.collectAsState()
    BindFrameRateLock(targetFps.fps)

    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val visibleTabs = remember(enabledModules) {
        HomeTab.entries.filter { tab ->
            when (tab) {
                HomeTab.HUB -> true
                HomeTab.MUSIC -> "lyrics" in enabledModules
                HomeTab.FOOTBALL -> "football" in enabledModules
                HomeTab.LOCATION -> "location" in enabledModules
                HomeTab.WATER -> "water" in enabledModules
            }
        }
    }
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.HUB) }
    val visitedTabs = remember { mutableStateListOf(selectedTab) }
    LaunchedEffect(visibleTabs, selectedTab) {
        if (selectedTab !in visibleTabs) {
            selectedTab = HomeTab.HUB
        }
    }
    val selectTab: (HomeTab) -> Unit = { tab ->
        if (tab in visibleTabs) {
            if (tab !in visitedTabs) visitedTabs.add(tab)
            selectedTab = tab
        }
    }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf("Generale") }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var setupReadiness by remember { mutableStateOf(readSetupReadiness(context)) }

    IslandCoordinatorSync()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                setupReadiness = readSetupReadiness(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!setupReadiness.isReady) {
        LiquidGlassBackdropLayout(
            modifier = Modifier.fillMaxSize(),
            ambientContent = { LiquidGlassAmbientBackground(HomeTab.HUB) },
            content = { PermissionsSetupScreen(Modifier.fillMaxSize()) },
            overlay = {}
        )
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compactWindow = maxHeight < 650.dp || maxWidth < 360.dp
            ProvideLiquidGlassCompactWindow(compactWindow) {
                LiquidGlassBackdropLayout(
                    modifier = Modifier.fillMaxSize(),
                    ambientContent = {
                        if (selectedTab == HomeTab.MUSIC) {
                            val cover by LyricsPlaybackStore.cover.collectAsState()
                            val palette by LyricsPlaybackStore.palette.collectAsState()
                            if (cover != null) {
                                LiquidAmbientBackground(cover = cover, palette = palette)
                            } else {
                                LiquidGlassAmbientBackground(selectedTab)
                            }
                        } else {
                            LiquidGlassAmbientBackground(selectedTab)
                        }
                    },
                    content = {
                        KeepAliveTabContainer(
                            activeTab = selectedTab,
                            visitedTabs = visitedTabs,
                            modifier = Modifier.fillMaxSize()
                        ) { tab ->
                            when (tab) {
                                HomeTab.HUB -> HubScreen(
                                    onNavigate = { id ->
                                        selectTab(
                                            HomeTab.entries.firstOrNull { it.id == id } ?: HomeTab.HUB
                                        )
                                    },
                                    onOpenSettings = {
                                        settingsSection = "Generale"
                                        showSettings = true
                                    }
                                )
                                HomeTab.MUSIC -> LiquidGlassLyricsPlayerScreen(
                                    font = FontFamily.SansSerif,
                                    onPlayPause = { BitChordListenerService.dispatchPlayPause(context) },
                                    onNext = { BitChordListenerService.dispatchNext(context) },
                                    onPrevious = { BitChordListenerService.dispatchPrevious(context) },
                                    onOpenSettings = {
                                        settingsSection = "Musica"
                                        showSettings = true
                                    }
                                )
                                HomeTab.FOOTBALL -> HomeScreen(
                                    font = FontFamily.SansSerif,
                                    onOpenSettings = {
                                        settingsSection = "Partita"
                                        showSettings = true
                                    },
                                    showTopBar = false
                                )
                                HomeTab.LOCATION -> LocationScreen(
                                    onOpenSettings = {
                                        settingsSection = "Luoghi"
                                        showSettings = true
                                    },
                                    onDisableModule = {
                                        ModuleLifecycleManager.setModuleEnabled(context, "location", false)
                                        selectTab(HomeTab.HUB)
                                    },
                                    showTopBar = false
                                )
                                HomeTab.WATER -> WaterScreen(
                                    onOpenSettings = {
                                        settingsSection = "Acqua"
                                        showSettings = true
                                    },
                                    showTopBar = false
                                )
                            }
                        }
                    },
                    overlay = { contentBackdrop ->
                        Box(Modifier.fillMaxSize()) {
                            if (!showSettings) {
                                if (selectedTab != HomeTab.MUSIC) {
                                    LiquidGlassScrollEdgeFade(
                                        backdrop = contentBackdrop,
                                        edge = LiquidGlassEdge.Top,
                                        height = 104.dp,
                                        blurRadius = 12.dp,
                                        tintColor = LiquidGlassTokens.AmbientBackgroundColor,
                                        maxTintAlpha = 0.46f,
                                        modifier = Modifier.align(Alignment.TopCenter)
                                    )
                                    DynamicCoreTopBar(
                                        tab = selectedTab,
                                        onOpenSettings = {
                                            settingsSection = when (selectedTab) {
                                                HomeTab.HUB -> "Generale"
                                                HomeTab.MUSIC -> "Musica"
                                                HomeTab.FOOTBALL -> "Partita"
                                                HomeTab.LOCATION -> "Luoghi"
                                                HomeTab.WATER -> "Acqua"
                                            }
                                            showSettings = true
                                        },
                                        modifier = Modifier.align(Alignment.TopCenter)
                                    )
                                }
                                LiquidGlassScrollEdgeFade(
                                    backdrop = contentBackdrop,
                                    edge = LiquidGlassEdge.Bottom,
                                    height = if (compactWindow) 68.dp else 76.dp,
                                    blurRadius = 8.dp,
                                    tintColor = LiquidGlassTokens.AmbientBackgroundColor,
                                    maxTintAlpha = 0.20f,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                                FloatingLiquidTabBar(
                                    tabs = visibleTabs,
                                    selected = selectedTab,
                                    onSelect = selectTab,
                                    compactWindow = compactWindow,
                                    backdrop = contentBackdrop,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            }
                            if (showSettings) {
                                SettingsSheet(
                                    initialSection = settingsSection,
                                    onDismiss = { showSettings = false }
                                )
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassAmbientBackground(tab: HomeTab) {
    val baseTarget = LiquidGlassTokens.AmbientBackgroundColor
    val (primaryTarget, secondaryTarget, accentTarget) = when (tab) {
        HomeTab.MUSIC -> Triple(Color(0xFFF43F5E), Color(0xFF8B5CF6), Color(0xFF6366F1))
        HomeTab.FOOTBALL -> Triple(Color(0xFF10B981), Color(0xFF14B8A6), Color(0xFFFDE68A))
        HomeTab.LOCATION -> Triple(Color(0xFF2563EB), Color(0xFF38BDF8), Color(0xFF60A5FA))
        HomeTab.WATER -> Triple(Color(0xFF0EA5E9), Color(0xFF38BDF8), Color(0xFFBAE6FD))
        HomeTab.HUB -> Triple(Color(0xFF2563EB), Color(0xFF22D3EE), Color(0xFFA855F7))
    }

    val baseColor = animateColorAsState(baseTarget, tween(240), label = "ambientBase")
    val primaryColor = animateColorAsState(primaryTarget, tween(240), label = "ambientPrimary")
    val secondaryColor = animateColorAsState(secondaryTarget, tween(240), label = "ambientSecondary")
    val accentColor = animateColorAsState(accentTarget, tween(240), label = "ambientAccent")

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val ribbons = List(3) { liquidRibbonPath(size.width, size.height, it) }
                val stadiumArches = List(3) { stadiumArchPath(size.width, size.height, it) }
                val vignette = Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.34f),
                    0.12f to Color.Black.copy(alpha = 0.12f),
                    0.24f to Color.Transparent,
                    0.82f to Color.Transparent,
                    0.93f to Color.Black.copy(alpha = 0.10f),
                    1f to Color.Black.copy(alpha = 0.28f),
                    startY = 0f,
                    endY = size.height
                )

                onDrawBehind {
                    val primary = primaryColor.value
                    val secondary = secondaryColor.value
                    val accent = accentColor.value
                    drawRect(baseColor.value)

                    // Distribuzione uniforme dei bagliori su tutto lo schermo (inclusa metà inferiore)
                    drawRect(
                        Brush.radialGradient(
                            0f to primary.copy(alpha = 0.20f),
                            0.55f to secondary.copy(alpha = 0.08f),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.22f, size.height * 0.24f),
                            radius = size.maxDimension * 0.56f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            0f to secondary.copy(alpha = 0.22f),
                            0.58f to primary.copy(alpha = 0.08f),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.82f, size.height * 0.58f),
                            radius = size.maxDimension * 0.58f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            0f to accent.copy(alpha = 0.22f),
                            0.52f to secondary.copy(alpha = 0.11f),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.28f, size.height * 0.84f),
                            radius = size.maxDimension * 0.60f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            0f to primary.copy(alpha = 0.16f),
                            0.60f to accent.copy(alpha = 0.06f),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.74f, size.height * 0.90f),
                            radius = size.maxDimension * 0.48f
                        )
                    )

                    when (tab) {
                        HomeTab.HUB, HomeTab.MUSIC -> {
                            drawGlassStroke(ribbons[0], primary, secondary, accent, Color.White.copy(alpha = 0.88f))
                            drawGlassStroke(ribbons[1], secondary, accent, primary, Color.White.copy(alpha = 0.88f))
                            drawGlassStroke(ribbons[2], accent, primary, secondary, Color.White.copy(alpha = 0.88f))
                        }
                        HomeTab.FOOTBALL -> {
                            drawGlassStroke(stadiumArches[0], primary, secondary, accent, accent)
                            drawGlassStroke(stadiumArches[1], secondary, primary, accent, accent)
                            drawGlassStroke(stadiumArches[2], primary, secondary, accent, accent)
                        }
                        HomeTab.LOCATION -> {
                            drawGlassStroke(stadiumArches[0], primary, secondary, accent, accent)
                            drawGlassStroke(stadiumArches[1], secondary, primary, accent, accent)
                            drawGlassStroke(stadiumArches[2], primary, secondary, accent, accent)
                        }
                        HomeTab.WATER -> {
                            drawGlassStroke(ribbons[0], primary, secondary, Color(0xFF7DD3FC), Color.White.copy(alpha = 0.88f))
                            drawGlassStroke(ribbons[1], secondary, primary, Color(0xFF7DD3FC), Color.White.copy(alpha = 0.88f))
                            drawGlassStroke(ribbons[2], Color(0xFF7DD3FC), primary, secondary, Color.White.copy(alpha = 0.88f))
                        }
                    }

                    drawRect(vignette)
                }
            }
    ) {}
}

private fun liquidRibbonPath(width: Float, height: Float, variant: Int): Path =
    Path().apply {
        when (variant) {
            0 -> {
                moveTo(-width * 0.12f, height * 0.30f)
                cubicTo(width * 0.16f, height * 0.04f, width * 0.34f, height * 0.52f, width * 0.58f, height * 0.35f)
                cubicTo(width * 0.78f, height * 0.20f, width * 0.91f, height * 0.30f, width * 1.12f, height * 0.12f)
            }
            1 -> {
                moveTo(-width * 0.12f, height * 0.76f)
                cubicTo(width * 0.20f, height * 0.52f, width * 0.35f, height * 0.98f, width * 0.62f, height * 0.75f)
                cubicTo(width * 0.84f, height * 0.56f, width * 0.94f, height * 0.89f, width * 1.12f, height * 0.67f)
            }
            else -> {
                moveTo(width * 0.16f, -height * 0.08f)
                cubicTo(width * 0.45f, height * 0.17f, width * 0.32f, height * 0.52f, width * 0.67f, height * 0.50f)
                cubicTo(width * 0.94f, height * 0.48f, width * 0.77f, height * 0.83f, width * 1.08f, height * 1.04f)
            }
        }
    }

private fun stadiumArchPath(width: Float, height: Float, variant: Int): Path =
    Path().apply {
        when (variant) {
            0 -> {
                moveTo(-width * 0.08f, height * 0.68f)
                cubicTo(width * 0.12f, height * 0.20f, width * 0.68f, height * 0.04f, width * 1.10f, height * 0.48f)
            }
            1 -> {
                moveTo(-width * 0.10f, height * 0.94f)
                cubicTo(width * 0.18f, height * 0.50f, width * 0.66f, height * 0.30f, width * 1.10f, height * 0.74f)
            }
            else -> {
                moveTo(width * 0.18f, -height * 0.08f)
                cubicTo(width * 0.42f, height * 0.20f, width * 0.72f, height * 0.54f, width * 0.92f, height * 1.08f)
            }
        }
    }

private fun DrawScope.drawGlassStroke(
    path: Path,
    primary: Color,
    secondary: Color,
    accent: Color,
    filament: Color
) {
    val gradientStart = Offset(0f, 0f)
    val gradientEnd = Offset(size.width, size.height)
    drawPath(
        path = path,
        brush = Brush.linearGradient(
            listOf(primary.copy(alpha = 0.26f), secondary.copy(alpha = 0.34f), accent.copy(alpha = 0.24f)),
            start = gradientStart,
            end = gradientEnd
        ),
        style = Stroke(width = 46.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = secondary.copy(alpha = 0.50f),
        style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = accent.copy(alpha = 0.42f),
        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = filament.copy(alpha = 0.96f),
        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

@Composable
private fun DynamicCoreTopBar(
    tab: HomeTab,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coordinatorState by HyperIslandCoordinator.shared.state.collectAsState()
    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()
    val activeMatch = remember(matches, activeMatchId) {
        matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull()
    }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isResumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    var footballNowMs by remember(activeMatch?.id) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isResumed, tab, activeMatch?.id, activeMatch?.updatedAtMs, activeMatch?.period) {
        if (!isResumed || tab != HomeTab.FOOTBALL || activeMatch == null || activeMatch.period == MatchPeriod.FULL_TIME) {
            footballNowMs = System.currentTimeMillis()
            return@LaunchedEffect
        }
        while (isActive) {
            footballNowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val waterSnapshot by WaterPreferences.snapshots.collectAsState()
    val currentWater = waterSnapshot ?: remember(context) { WaterPreferences(context).snapshot() }

    val (statusText, statusColor) = when (tab) {
        HomeTab.HUB -> {
            val label = when (coordinatorState.selectedModuleId) {
                "lyrics" -> "Musica"
                "football" -> "Partita"
                "location" -> "Luoghi"
                "water" -> "Acqua"
                else -> coordinatorState.selectedModuleId
            }
            val text = if (coordinatorState.activeAlert != null) {
                "Avviso prioritario · $label"
            } else {
                "HyperIsland attiva · $label"
            }
            val color = if (coordinatorState.activeAlert != null) {
                LiquidGlassPalette.Accent
            } else {
                Color(0xFF34C759)
            }
            text to color
        }
        HomeTab.FOOTBALL -> {
            val text = if (activeMatch == null) {
                "In attesa di una partita live"
            } else {
                "${activeMatch.competitionName} · ${MatchClock.computeDisplay(activeMatch, footballNowMs).label}"
            }
            val color = if (activeMatch == null) Color.White.copy(alpha = 0.45f) else Color(0xFF34C759)
            text to color
        }
        HomeTab.LOCATION -> {
            val running = LocationPollingService.isRunning
            val text = if (running) "Geofencing attivo · Cerchia Life360" else "Monitoraggio in pausa"
            val color = if (running) Color(0xFF34C759) else Color.White.copy(alpha = 0.45f)
            text to color
        }
        HomeTab.WATER -> {
            val text = if (currentWater.remindersEnabled) {
                "Obiettivo ${currentWater.goalMl} ml"
            } else {
                "Promemoria in pausa"
            }
            val color = if (currentWater.remindersEnabled) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.40f)
            text to color
        }
        HomeTab.MUSIC -> "" to Color.Transparent
    }

    val overlayPillTint = LiquidGlassTokens.ClearGlass.tintColor
    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 10.dp)
                .height(36.dp),
            token = LiquidGlassTokens.ClearGlass,
            shape = CircleShape,
            tintColor = overlayPillTint
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = statusText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        LiquidGlassSurface(
            modifier = Modifier.size(40.dp),
            token = LiquidGlassTokens.ClearGlass,
            shape = CircleShape,
            tintColor = overlayPillTint,
            pressedScale = 0.90f,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenSettings()
            }
        ) {
            TopBarGearGlyph()
        }
    }
}

@Composable
private fun TopBarGearGlyph() {
    Box(
        modifier = Modifier
            .size(18.dp)
            .drawWithCache {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.44f
                val innerR = size.minDimension * 0.18f
                val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                val innerStroke = Stroke(width = 1.62.dp.toPx(), cap = StrokeCap.Round)
                val spokes = Array(8) { i ->
                    val angle = i * (PI / 4.0)
                    Offset(cx + (outerR * 0.70f * cos(angle)).toFloat(), cy + (outerR * 0.70f * sin(angle)).toFloat()) to
                        Offset(cx + (outerR * cos(angle)).toFloat(), cy + (outerR * sin(angle)).toFloat())
                }
                onDrawBehind {
                    spokes.forEach { (start, end) ->
                        drawLine(Color.White, start, end, strokeWidth = stroke.width, cap = StrokeCap.Round)
                    }
                    drawCircle(Color.White, radius = outerR * 0.66f, style = stroke)
                    drawCircle(Color.White, radius = innerR, style = innerStroke)
                }
            }
    )
}

@Composable
private fun FloatingLiquidTabBar(
    tabs: List<HomeTab>,
    selected: HomeTab,
    onSelect: (HomeTab) -> Unit,
    compactWindow: Boolean,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val barBackdrop = rememberLayerBackdrop()
    val barShape = remember { Capsule() }
    val barScope = rememberCoroutineScope()
    val contentTickState = liquidGlassContentTickState()
    val surfaceSheen = remember { LiquidGlassTokens.surfaceSheenBrush(LiquidGlassTokens.ClearGlass) }
    val rimBrush = remember {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.14f),
            0.16f to Color.Transparent,
            0.86f to Color.Transparent,
            1f to Color.White.copy(alpha = 0.04f)
        )
    }
    val topSpecularBorder = remember {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.56f),
            0.45f to Color.White.copy(alpha = 0.16f),
            1f to Color.White.copy(alpha = 0.24f)
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 380.dp)
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 8.dp)
            .height(if (compactWindow) 52.dp else 64.dp)
            .drawBackdrop(
                backdrop = backdrop,
                exportedBackdrop = barBackdrop,
                shape = { barShape },
                effects = {
                    @Suppress("UNUSED_VARIABLE")
                    val scrollTick = contentTickState?.value ?: 0
                    vibrancy()
                    blur(LiquidGlassTokens.ClearGlass.blur.toPx())
                    lens(
                        refractionHeight = LiquidGlassTokens.ClearGlass.refractionHeight.toPx(),
                        refractionAmount = LiquidGlassTokens.ClearGlass.refractionAmount.toPx(),
                        depthEffect = LiquidGlassTokens.ClearGlass.useDepthEffect,
                        chromaticAberration = LiquidGlassTokens.ClearGlass.useChromaticAberration
                    )
                },
                highlight = { Highlight.Default.copy(alpha = LiquidGlassTokens.ClearGlass.highlightAlpha) },
                shadow = { Shadow(alpha = LiquidGlassTokens.ClearGlass.shadowAlpha) },
                onDrawSurface = {
                    @Suppress("UNUSED_VARIABLE")
                    val scrollTick = contentTickState?.value ?: 0
                    drawRect(LiquidGlassTokens.ClearGlass.tintColor)
                    drawRect(rimBrush)
                }
            )
            .border(
                0.85.dp,
                topSpecularBorder,
                barShape
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val safeTabs = tabs.ifEmpty { listOf(HomeTab.HUB) }
            val selectedIndex = safeTabs.indexOf(selected).coerceAtLeast(0)
            val slotWidth = maxWidth / safeTabs.size
            val density = LocalDensity.current
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val containerWidthPx = with(density) { maxWidth.toPx() }
            val maxLensOffsetPx = (containerWidthPx - slotWidthPx).coerceAtLeast(0f)
            val maxVelPx = with(density) { 2600.dp.toPx() }.coerceAtLeast(1f)

            val currentTabs by rememberUpdatedState(safeTabs)
            val currentSelectionIndex by rememberUpdatedState(selectedIndex)
            val currentOnSelect by rememberUpdatedState(onSelect)
            val hapticFeedback = LocalHapticFeedback.current

            val isDraggingState = remember { mutableStateOf(false) }
            val isPressingState = remember { mutableStateOf(false) }
            var showActiveLens by remember { mutableStateOf(false) }
            val dragVelocityState = remember { mutableFloatStateOf(0f) }
            val lastHapticIndex = remember { mutableIntStateOf(selectedIndex) }

            val targetOffsetPx = slotWidthPx * selectedIndex
            val bubbleOffsetAnim = remember { Animatable(targetOffsetPx) }
            val morphAnim = remember { Animatable(0f) }
            val morphJobRef = remember { arrayOfNulls<Job>(1) }
            val labelsBackdrop = rememberLayerBackdrop()
            val activeLensBackdrop = rememberCombinedBackdrop(barBackdrop, labelsBackdrop)

            LaunchedEffect(selectedIndex, slotWidthPx) {
                if (!isDraggingState.value) {
                    bubbleOffsetAnim.animateTo(
                        targetValue = slotWidthPx * selectedIndex,
                        animationSpec = spring(
                            dampingRatio = 0.55f,
                            stiffness = 360f
                        )
                    )
                }
            }

            fun updateMorph(active: Boolean) {
                if (active) showActiveLens = true
                morphJobRef[0]?.cancel()
                morphJobRef[0] = barScope.launch {
                    morphAnim.animateTo(
                        targetValue = if (active) 1f else 0f,
                        animationSpec = spring(
                            dampingRatio = 0.55f,
                            stiffness = 360f
                        )
                    )
                    if (!isPressingState.value && !isDraggingState.value) {
                        showActiveLens = false
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(slotWidthPx, containerWidthPx) {
                        detectTapGestures(
                            onPress = {
                                isPressingState.value = true
                                updateMorph(true)
                                tryAwaitRelease()
                                isPressingState.value = false
                                if (!isDraggingState.value) updateMorph(false)
                            },
                            onTap = { offset ->
                                val activeTabs = currentTabs
                                val index = (offset.x / slotWidthPx).toInt()
                                    .coerceIn(activeTabs.indices)
                                if (index != currentSelectionIndex) {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelect(activeTabs[index])
                                }
                            }
                        )
                    }
                    .pointerInput(slotWidthPx, maxLensOffsetPx, safeTabs) {
                        fun updateTabAt(positionX: Float) {
                            val activeTabs = currentTabs
                            val index = (positionX / slotWidthPx).toInt()
                                .coerceIn(activeTabs.indices)
                            if (index != lastHapticIndex.intValue) {
                                lastHapticIndex.intValue = index
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnSelect(activeTabs[index])
                            }
                        }

                        var currentDragOffset = 0f
                        var lastEventNanos = 0L
                        var smoothedVelPxPerSec = 0f

                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDraggingState.value = true
                                updateMorph(true)
                                currentDragOffset = (offset.x - slotWidthPx / 2f)
                                    .coerceIn(0f, maxLensOffsetPx)
                                lastEventNanos = System.nanoTime()
                                smoothedVelPxPerSec = 0f
                                dragVelocityState.floatValue = 0f
                                lastHapticIndex.intValue = currentSelectionIndex
                                barScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    bubbleOffsetAnim.snapTo(currentDragOffset)
                                }
                                updateTabAt(offset.x)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val nowNs = System.nanoTime()
                                val dtSec = ((nowNs - lastEventNanos) / 1_000_000_000f).coerceAtLeast(0.0005f)
                                lastEventNanos = nowNs
                                val instantVel = dragAmount / dtSec
                                smoothedVelPxPerSec = smoothedVelPxPerSec * 0.55f + instantVel * 0.45f
                                dragVelocityState.floatValue = smoothedVelPxPerSec

                                currentDragOffset = (currentDragOffset + dragAmount)
                                    .coerceIn(0f, maxLensOffsetPx)
                                barScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    bubbleOffsetAnim.snapTo(currentDragOffset)
                                }
                                updateTabAt(currentDragOffset + slotWidthPx / 2f)
                            },
                            onDragEnd = {
                                val releaseVel = smoothedVelPxPerSec.coerceIn(-maxVelPx, maxVelPx)
                                isDraggingState.value = false
                                isPressingState.value = false
                                dragVelocityState.floatValue = 0f
                                updateMorph(false)
                                barScope.launch {
                                    bubbleOffsetAnim.animateTo(
                                        targetValue = slotWidthPx * currentSelectionIndex,
                                        animationSpec = spring(
                                            dampingRatio = 0.55f,
                                            stiffness = 360f
                                        ),
                                        initialVelocity = releaseVel
                                    )
                                }
                            },
                            onDragCancel = {
                                isDraggingState.value = false
                                isPressingState.value = false
                                dragVelocityState.floatValue = 0f
                                updateMorph(false)
                                barScope.launch {
                                    bubbleOffsetAnim.animateTo(
                                        targetValue = slotWidthPx * currentSelectionIndex,
                                        animationSpec = spring(
                                            dampingRatio = 0.55f,
                                            stiffness = 360f
                                        )
                                    )
                                }
                            }
                        )
                    }
            ) {
                // A riposo: vero Liquid Glass rifrangente SOTTO icone/etichette (zero bottone grigio)
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = bubbleOffsetAnim.value.roundToInt(),
                                y = 0
                            )
                        }
                        .width(slotWidth)
                        .padding(3.dp)
                        .fillMaxHeight()
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { barShape },
                            effects = {
                                @Suppress("UNUSED_VARIABLE")
                                val scrollTick = contentTickState?.value ?: 0
                                @Suppress("UNUSED_VARIABLE")
                                val offsetPos = bubbleOffsetAnim.value
                                vibrancy()
                                blur(1.dp.toPx())
                                lens(
                                    refractionHeight = 10.dp.toPx(),
                                    refractionAmount = 18.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            },
                            highlight = {
                                Highlight.Default.copy(
                                    alpha = 0.72f * (1f - morphAnim.value).coerceIn(0f, 1f)
                                )
                            },
                            shadow = {
                                Shadow(
                                    alpha = 0.16f * (1f - morphAnim.value).coerceIn(0f, 1f)
                                )
                            },
                            layerBlock = {
                                alpha = (1f - morphAnim.value).coerceIn(0f, 1f)
                            },
                            onDrawSurface = {
                                @Suppress("UNUSED_VARIABLE")
                                val scrollTick = contentTickState?.value ?: 0
                                drawRect(Color.White.copy(alpha = 0.03f))
                                drawRect(surfaceSheen)
                            }
                        )
                        .border(
                            0.8.dp,
                            LiquidGlassTokens.specularBorderBrush(
                                0.58f * (1f - morphAnim.value).coerceIn(0f, 1f)
                            ),
                            barShape
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(labelsBackdrop)
                ) {
                    safeTabs.forEach { tab ->
                        val active = tab == selected
                        val itemScale by animateFloatAsState(
                            targetValue = if (active) 1.04f else 0.97f,
                            animationSpec = spring(
                                dampingRatio = 0.5f,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "tabItemScale"
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (compactWindow) 52.dp else 64.dp)
                                .graphicsLayer {
                                    scaleX = itemScale
                                    scaleY = itemScale
                                }
                                .clip(CircleShape)
                                .semantics(mergeDescendants = true) {
                                    role = Role.Tab
                                    this.selected = active
                                    onClick(label = tab.label) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnSelect(tab)
                                        true
                                    }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                tab.glyph,
                                color = if (active) Color.White else Color.White.copy(alpha = 0.70f),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                tab.label,
                                color = if (active) Color.White else Color.White.copy(alpha = 0.52f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                // Durante press / drag: lente pura SOPRA icone e testi che li ingrandisce e rifrange in tempo reale
                if (showActiveLens) {
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = bubbleOffsetAnim.value.roundToInt(),
                                    y = 0
                                )
                            }
                            .width(slotWidth)
                            .padding(3.dp)
                            .fillMaxHeight()
                            .drawBackdrop(
                                backdrop = activeLensBackdrop,
                                shape = { barShape },
                                effects = {
                                    vibrancy()
                                    lens(
                                        refractionHeight = 12.dp.toPx(),
                                        refractionAmount = 22.dp.toPx(),
                                        depthEffect = true,
                                        chromaticAberration = true
                                    )
                                },
                                highlight = {
                                    Highlight.Default.copy(alpha = 0.78f * morphAnim.value)
                                },
                                shadow = {
                                    Shadow(alpha = 0.22f * morphAnim.value)
                                },
                                layerBlock = {
                                    val m = morphAnim.value
                                    val activeVel = if (isDraggingState.value) {
                                        dragVelocityState.floatValue
                                    } else {
                                        bubbleOffsetAnim.velocity
                                    }
                                    val stretch = (abs(activeVel) / maxVelPx * 0.14f).coerceIn(0f, 0.10f)
                                    val pressInflate = m * 0.06f
                                    scaleX = 1f + pressInflate + stretch
                                    scaleY = (1f + pressInflate) / (1f + stretch * 0.85f)
                                },
                                onDrawSurface = {
                                    drawRect(Color.White.copy(alpha = 0.02f * morphAnim.value))
                                }
                            )
                            .border(
                                0.8.dp,
                                LiquidGlassTokens.specularBorderBrush(0.52f * morphAnim.value),
                                barShape
                            )
                    )
                }
            }
        }
    }
}

private fun LiveMatch.toIslandContent(): IslandContent.Match = IslandContent.Match(
    title = "$homeTeam $homeScore – $awayScore $awayTeam",
    subtitle = competitionName,
    details = listOf(period.name, latestEventSummary()).filter(String::isNotBlank)
)