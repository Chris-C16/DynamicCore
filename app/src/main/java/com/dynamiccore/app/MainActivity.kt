package com.dynamiccore.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.bitchord.island.BitChordListenerService
import com.bitchord.island.LiquidAmbientBackground
import com.bitchord.island.LiquidGlassLyricsPlayerScreen
import com.bitchord.island.LyricsPlaybackStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.ui.glass.LiquidGlassBackdropLayout
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.ProvideLiquidGlassCompactWindow
import com.dynamiccore.location.LocationHomeScreen
import com.dynamiccore.onboarding.PermissionsSetupScreen
import com.dynamiccore.onboarding.readSetupReadiness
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
    LOCATION("location", "Luoghi", "⌖")
}

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        if (BitChordListenerService.isNotificationAccessGranted(this)) {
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
    val title by LyricsPlaybackStore.title.collectAsState()
    val artist by LyricsPlaybackStore.artist.collectAsState()
    val playing by LyricsPlaybackStore.isPlaying.collectAsState()
    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()

    LaunchedEffect(title, artist, playing) {
        if (title.isNotBlank()) {
            coordinator.updateBase(
                IslandContent.Music(
                    title = title,
                    subtitle = artist,
                    details = listOf(if (playing) "In riproduzione" else "In pausa"),
                    isPlaying = playing
                )
            )
        } else {
            coordinator.clearModuleContent("lyrics")
        }
    }
    LaunchedEffect(matches, activeMatchId) {
        val activeMatch = matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull()
        if (activeMatch == null) coordinator.clearModuleContent("football")
        else coordinator.updateBase(activeMatch.toIslandContent())
    }
}

@Composable
private fun DynamicAmbientHost(selectedTab: HomeTab) {
    if (selectedTab == HomeTab.MUSIC) {
        val cover by LyricsPlaybackStore.cover.collectAsState()
        val musicPalette by LyricsPlaybackStore.palette.collectAsState()
        LiquidAmbientBackground(cover = cover, palette = musicPalette)
    } else {
        LiquidGlassAmbientBackground(selectedTab)
    }
}

@Composable
private fun KeepAliveTabContainer(
    activeTab: HomeTab,
    visitedTabs: List<HomeTab>,
    modifier: Modifier = Modifier,
    content: @Composable (HomeTab) -> Unit
) {
    val activeIndex = visitedTabs.indexOf(activeTab)
    Layout(
        modifier = modifier,
        content = {
            visitedTabs.forEach { tab ->
                key(tab) {
                    Box(Modifier.fillMaxSize()) {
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
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.HUB) }
    val visitedTabs = remember { mutableStateListOf(selectedTab) }
    val selectTab: (HomeTab) -> Unit = { tab ->
        if (tab !in visitedTabs) visitedTabs.add(tab)
        selectedTab = tab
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
                    ambientContent = { DynamicAmbientHost(selectedTab) },
                    content = {
                        KeepAliveTabContainer(
                            activeTab = selectedTab,
                            visitedTabs = visitedTabs,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = if (compactWindow) 66.dp else 82.dp)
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
                                HomeTab.LOCATION -> LocationHomeScreen(
                                    onOpenSettings = {
                                        settingsSection = "Luoghi"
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
    val (topColor, midColor, bottomColor) = when (tab) {
        HomeTab.FOOTBALL -> Triple(
            Color(0xFF587E70),
            Color(0xFF536B7B),
            Color(0xFF3D526B)
        )
        HomeTab.LOCATION -> Triple(
            Color(0xFF655F79),
            Color(0xFF52677A),
            Color(0xFF655E70)
        )
        else -> Triple(
            Color(0xFF566B87),
            Color(0xFF4F716E),
            Color(0xFF625D78)
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        LiquidGlassPalette.Background,
                        Color(0xFF10151E),
                        Color(0xFF090B11)
                    )
                )
            )
    ) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = (-60).dp, y = 70.dp)
                .size(380.dp)
                .background(
                    Brush.radialGradient(
                        listOf(topColor.copy(alpha = 0.23f), Color.Transparent)
                    ),
                    CircleShape
                )
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 70.dp, y = (-20).dp)
                .size(360.dp)
                .background(
                    Brush.radialGradient(
                        listOf(midColor.copy(alpha = 0.17f), Color.Transparent)
                    ),
                    CircleShape
                )
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 120.dp)
                .size(440.dp)
                .background(
                    Brush.radialGradient(
                        listOf(bottomColor.copy(alpha = 0.13f), Color.Transparent)
                    ),
                    CircleShape
                )
        )
    }
}

@Composable
private fun FloatingLiquidTabBar(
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
            val slotWidth = maxWidth / HomeTab.entries.size
            val density = LocalDensity.current
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val containerWidthPx = with(density) { maxWidth.toPx() }
            val maxLensOffsetPx = (containerWidthPx - slotWidthPx).coerceAtLeast(0f)
            val currentSelection by rememberUpdatedState(selected)
            val currentOnSelect by rememberUpdatedState(onSelect)
            val hapticFeedback = LocalHapticFeedback.current
            var dragging by remember { mutableStateOf(false) }
            var dragOffsetPx by remember { mutableFloatStateOf(0f) }
            val lastHapticIndex = remember { mutableIntStateOf(selected.ordinal) }
            val selectedOffset by animateDpAsState(
                targetValue = slotWidth * selected.ordinal,
                animationSpec = spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "tabBubbleOffset"
            )
            val lensScale by animateFloatAsState(
                targetValue = if (dragging) 1.08f else 1f,
                animationSpec = spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "tabLensScale"
            )
            val lensHeightScale by animateFloatAsState(
                targetValue = if (dragging) 1.04f else 1f,
                animationSpec = spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "tabLensHeight"
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(slotWidthPx, containerWidthPx) {
                        detectTapGestures { offset ->
                            val index = (offset.x / slotWidthPx).toInt()
                                .coerceIn(HomeTab.entries.indices)
                            if (index != currentSelection.ordinal) {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnSelect(HomeTab.entries[index])
                            }
                        }
                    }
                    .pointerInput(slotWidthPx, maxLensOffsetPx) {
                        fun updateTabAt(positionX: Float) {
                            val index = (positionX / slotWidthPx).toInt()
                                .coerceIn(HomeTab.entries.indices)
                            if (index != lastHapticIndex.intValue) {
                                lastHapticIndex.intValue = index
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnSelect(HomeTab.entries[index])
                            }
                        }

                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                dragOffsetPx = (offset.x - slotWidthPx / 2f)
                                    .coerceIn(0f, maxLensOffsetPx)
                                lastHapticIndex.intValue = currentSelection.ordinal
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
                                x = if (dragging) dragOffsetPx.roundToInt() else selectedOffset.roundToPx(),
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
                                lens(
                                    14.dp.toPx(),
                                    24.dp.toPx(),
                                    chromaticAberration = true
                                )
                            },
                            highlight = {
                                Highlight.Default.copy(alpha = if (dragging) 1f else 0.75f)
                            },
                            shadow = { Shadow(alpha = 0.22f) },
                            layerBlock = {
                                scaleX = lensScale
                                scaleY = lensHeightScale
                            },
                            onDrawSurface = {
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = if (dragging) 0.24f else 0.16f),
                                        0.5f to Color.Transparent,
                                        1f to Color.Transparent
                                    )
                                )
                            }
                        )
                )
                Row(Modifier.fillMaxSize()) {
                    HomeTab.entries.forEach { tab ->
                        val active = tab == selected
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (compactWindow) 52.dp else 64.dp)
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
                                color = if (active) Color.White.copy(alpha = 0.96f) else Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                tab.label,
                                color = if (active) Color.White.copy(alpha = 0.96f) else Color.White.copy(alpha = 0.52f),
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