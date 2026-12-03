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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.ProvideLiquidGlassCompactWindow
import com.dynamiccore.onboarding.PermissionsSetupScreen
import com.dynamiccore.onboarding.readSetupReadiness
import com.dynamiccore.location.LocationScreen
import com.dynamiccore.water.WaterScreen
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.model.LiveMatch
import com.livematch.island.ui.HomeScreen
import kotlin.math.roundToInt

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
                                    }
                                )
                                HomeTab.LOCATION -> LocationScreen(
                                    onOpenSettings = {
                                        settingsSection = "Luoghi"
                                        showSettings = true
                                    },
                                    onDisableModule = {
                                        ModuleLifecycleManager.setModuleEnabled(context, "location", false)
                                        selectTab(HomeTab.HUB)
                                    }
                                )
                                HomeTab.WATER -> WaterScreen(
                                    onOpenSettings = {
                                        settingsSection = "Acqua"
                                        showSettings = true
                                    }
                                )
                            }
                        }
                    },
                    overlay = { contentBackdrop ->
                        Box(Modifier.fillMaxSize()) {
                            if (!showSettings) {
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
    val baseTarget = Color(0xFF05070C)
    val (primaryTarget, secondaryTarget, accentTarget) = when (tab) {
        HomeTab.MUSIC -> Triple(Color(0xFFEC4899), Color(0xFF7C3AED), Color(0xFF6366F1))
        HomeTab.FOOTBALL -> Triple(Color(0xFF10B981), Color(0xFF0F766E), Color(0xFFFDE68A))
        HomeTab.LOCATION -> Triple(Color(0xFF1D4ED8), Color(0xFF38BDF8), Color(0xFF3B82F6))
        HomeTab.WATER -> Triple(Color(0xFF0284C7), Color(0xFF38BDF8), Color(0xFF7DD3FC))
        HomeTab.HUB -> Triple(Color(0xFF1D4ED8), Color(0xFF06B6D4), Color(0xFF9333EA))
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
                    0f to Color.Black.copy(alpha = 0.62f),
                    0.14f to Color.Black.copy(alpha = 0.24f),
                    0.30f to Color.Transparent,
                    0.74f to Color.Transparent,
                    0.88f to Color.Black.copy(alpha = 0.24f),
                    1f to Color.Black.copy(alpha = 0.66f),
                    startY = 0f,
                    endY = size.height
                )

                onDrawBehind {
                    val primary = primaryColor.value
                    val secondary = secondaryColor.value
                    val accent = accentColor.value
                    drawRect(baseColor.value)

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
            listOf(primary.copy(alpha = 0.18f), secondary.copy(alpha = 0.24f), accent.copy(alpha = 0.16f)),
            start = gradientStart,
            end = gradientEnd
        ),
        style = Stroke(width = 38.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = secondary.copy(alpha = 0.34f),
        style = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = filament.copy(alpha = 0.88f),
        style = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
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
    val lensBackdrop = rememberCombinedBackdrop(backdrop, barBackdrop)
    val barShape = remember { Capsule() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 380.dp)
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 8.dp)
            .height(if (compactWindow) 52.dp else 64.dp)
            .clip(barShape)
            .drawBackdrop(
                backdrop = backdrop,
                exportedBackdrop = barBackdrop,
                shape = { barShape },
                effects = {
                    vibrancy()
                    blur(5.dp.toPx())
                    lens(14.dp.toPx(), 24.dp.toPx(), chromaticAberration = true)
                },
                highlight = { Highlight.Default.copy(alpha = 0.38f) },
                shadow = { Shadow(alpha = 0.14f) },
                onDrawSurface = {
                    drawRect(Color(0xFF111722).copy(alpha = 0.10f))
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.10f),
                            0.42f to Color.Transparent,
                            1f to Color.White.copy(alpha = 0.012f)
                        )
                    )
                }
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.32f),
                        Color.White.copy(alpha = 0.08f),
                        Color.White.copy(alpha = 0.16f)
                    )
                ),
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
            val currentTabs by rememberUpdatedState(safeTabs)
            val currentSelectionIndex by rememberUpdatedState(selectedIndex)
            val currentOnSelect by rememberUpdatedState(onSelect)
            val hapticFeedback = LocalHapticFeedback.current

            var dragging by remember { mutableStateOf(false) }
            var pressing by remember { mutableStateOf(false) }
            var dragOffsetPx by remember { mutableFloatStateOf(0f) }
            val lastHapticIndex = remember { mutableIntStateOf(selectedIndex) }

            val targetOffsetPx = slotWidthPx * selectedIndex
            val animatedOffsetPx by animateFloatAsState(
                targetValue = if (dragging) dragOffsetPx else targetOffsetPx,
                animationSpec = spring(
                    dampingRatio = 0.52f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "tabBubbleOffset"
            )

            // Distanza residua dal target -> crea l'allungamento elastico ("liquid stretch") in volo
            val travelRatio = (abs(animatedOffsetPx - targetOffsetPx) / slotWidthPx.coerceAtLeast(1f))
                .coerceIn(0f, 1f)
            val activeMorph = dragging || pressing

            val lensScaleX by animateFloatAsState(
                targetValue = when {
                    dragging -> 1.18f
                    pressing -> 1.12f
                    else -> 1f + travelRatio * 0.22f
                },
                animationSpec = spring(
                    dampingRatio = 0.45f,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "tabLensScaleX"
            )
            val lensScaleY by animateFloatAsState(
                targetValue = when {
                    dragging -> 1.10f
                    pressing -> 1.08f
                    else -> 1f - travelRatio * 0.08f
                },
                animationSpec = spring(
                    dampingRatio = 0.45f,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "tabLensScaleY"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(slotWidthPx, containerWidthPx) {
                        detectTapGestures(
                            onPress = {
                                pressing = true
                                tryAwaitRelease()
                                pressing = false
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

                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                dragOffsetPx = (offset.x - slotWidthPx / 2f)
                                    .coerceIn(0f, maxLensOffsetPx)
                                lastHapticIndex.intValue = currentSelectionIndex
                                updateTabAt(offset.x)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetPx = (dragOffsetPx + dragAmount)
                                    .coerceIn(0f, maxLensOffsetPx)
                                updateTabAt(dragOffsetPx + slotWidthPx / 2f)
                            },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false }
                        )
                    }
            ) {
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = animatedOffsetPx.roundToInt(),
                                y = 0
                            )
                        }
                        .width(slotWidth)
                        .padding(3.dp)
                        .fillMaxHeight()
                        .drawBackdrop(
                            backdrop = lensBackdrop,
                            shape = { barShape },
                            effects = {
                                vibrancy()
                                lens(
                                    refractionHeight = (if (activeMorph) 22.dp else 16.dp).toPx(),
                                    refractionAmount = (if (activeMorph) 38.dp else 28.dp).toPx(),
                                    chromaticAberration = true
                                )
                            },
                            highlight = {
                                Highlight.Default.copy(alpha = if (activeMorph) 1f else 0.92f)
                            },
                            shadow = { Shadow(alpha = 0.24f) },
                            layerBlock = {
                                scaleX = lensScaleX
                                scaleY = lensScaleY
                            },
                            onDrawSurface = {
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = if (activeMorph) 0.34f else 0.22f),
                                        0.45f to Color.White.copy(alpha = 0.04f),
                                        1f to Color.White.copy(alpha = 0.12f)
                                    )
                                )
                            }
                        )
                    )
                Row(Modifier.fillMaxSize()) {
                    safeTabs.forEach { tab ->
                        val active = tab == selected
                        val itemScale by animateFloatAsState(
                            targetValue = if (active) 1.08f else 0.96f,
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
                                color = if (active) Color.White else Color.White.copy(alpha = 0.68f),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                tab.label,
                                color = if (active) Color.White else Color.White.copy(alpha = 0.48f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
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