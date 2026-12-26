package com.dynamiccore.app



import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.dynamiccore.weather.data.weather.WeatherCodeMapper
import com.dynamiccore.weather.data.weather.WeatherRepository
import com.dynamiccore.weather.ui.weather.WeatherScreen
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.ui.BindFrameRateLock
import com.dynamiccore.core.ui.glass.LiquidGlassBackdropLayout
import com.dynamiccore.core.ui.glass.LiquidGlassEdge
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * GUIDA PER AGGIUNGERE UN NUOVO MODULO (Navigazione & Dock iOS):
 * 1. Aggiungi il nuovo valore a [HomeTab] con `id` identico a quello registrato in `DynamicCoreControlStore.ALL_MODULE_IDS`.
 * 2. Se il modulo è secondario o supera la capacità della capsula principale (che resta max 3 slot con [HomeTab.HUB]
 *    sempre al centro), aggiungilo a [ALL_GRID_MODULE_ORDER] nella sezione secondaria: comparirà automaticamente nella
 *    griglia scalabile [AllModulesGlassGrid] senza affollare la barra inferiore.
 * 3. Aggiungi il rendering dell'icona vettoriale in [TabVectorIcon] e lo stato sintetico in [AllModulesGlassGrid].
 */
private enum class HomeTab(val id: String, val label: String, val accentColor: Color) {
    HUB("hub", "Home", Color(0xFFFFFFFF)),
    MUSIC("lyrics", "Musica", Color(0xFFFF375F)),
    FOOTBALL("football", "Partita", Color(0xFF30D158)),
    WEATHER("weather", "Meteo", Color(0xFF06B6D4)),
    MODULES("modules", "Moduli", Color(0xFFA78BFA)),
    LOCATION("location", "Luoghi", Color(0xFF6366F1)),
    WATER("water", "Acqua", Color(0xFF38BDF8)),
    TRACKER("tracker", "Tracker", Color(0xFFA78BFA)),
    ANTI_REELS("anti-reels", "Anti-Reels", Color(0xFFFB7185));

    fun toBarTab(capsuleTabs: List<HomeTab>): HomeTab = when {
        this in capsuleTabs -> this
        else -> HUB
    }
}

private val PRIMARY_DOCK_CANDIDATES = listOf(
    HomeTab.MUSIC,
    HomeTab.FOOTBALL,
    HomeTab.WEATHER
)

private val ALL_GRID_MODULE_ORDER = listOf(
    HomeTab.MUSIC,
    HomeTab.FOOTBALL,
    HomeTab.WEATHER,
    HomeTab.ANTI_REELS,
    HomeTab.LOCATION,
    HomeTab.WATER,
    HomeTab.TRACKER
)

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_ANTI_REELS = "com.dynamiccore.app.extra.OPEN_ANTI_REELS"
    }

    private var openAntiReelsRequest by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_ANTI_REELS, false)) {
            openAntiReelsRequest++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.getBooleanExtra(EXTRA_OPEN_ANTI_REELS, false)) {
            openAntiReelsRequest++
        }
        setContent {
            DynamicCoreTheme {
                DynamicCoreHome(openAntiReelsRequest = openAntiReelsRequest)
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
        if ("lyrics" !in enabledModules) {
            coordinator.clearModuleContent("lyrics")
        } else if (title.isNotBlank()) {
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
    val weatherState by WeatherRepository.state.collectAsState()
    val weatherContext = LocalContext.current
    LaunchedEffect(enabledModules) {
        if ("weather" in enabledModules && WeatherRepository.state.value == null) {
            WeatherRepository.refreshAsync(weatherContext)
        }
    }
    LaunchedEffect(weatherState, enabledModules) {
        val w = weatherState
        if ("weather" !in enabledModules) {
            coordinator.clearModuleContent("weather")
            com.dynamiccore.weather.ui.weather.WeatherIslandNotifier(weatherContext).cancelIsland()
        } else if (w != null) {
            val rainAlertEnabled = com.dynamiccore.weather.data.weather.WeatherLocationProvider
                .isRainAlertEnabled(weatherContext)
            val nowcast = when {
                !rainAlertEnabled -> "Avviso pioggia disattivato"
                w.isRainImminent -> "Pioggia prevista tra ${w.imminentRainInMinutes ?: 30} min"
                else -> "Nessuna pioggia nei prossimi 60 min"
            }
            val keepWeatherAvailable = coordinator.state.value.selectedModuleId == "weather" ||
                "weather" in coordinator.state.value.modules
            coordinator.updateBase(
                IslandContent.Custom(
                    moduleId = "weather",
                    title = "${w.temp.roundToInt()}° · ${WeatherCodeMapper.label(w.weatherCode)}",
                    subtitle = w.locationLabel,
                    details = listOf(nowcast)
                ),
                markAvailable = keepWeatherAvailable
            )
        }
    }
    val trackerState by com.dynamiccore.tracker.data.tracker.TrackerPreferences.state.collectAsState()
    LaunchedEffect(trackerState, enabledModules) {
        if ("tracker" !in enabledModules) {
            coordinator.clearModuleContent("tracker")
            com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(weatherContext).cancelIsland()
        } else {
            val keepTrackerAvailable = coordinator.state.value.selectedModuleId == "tracker" ||
                "tracker" in coordinator.state.value.modules
            coordinator.updateBase(
                IslandContent.Custom(
                    moduleId = "tracker",
                    title = "${trackerState.label} · ${trackerState.expandedValueText}",
                    subtitle = if (trackerState.isGoalReached) "Obiettivo raggiunto" else "Passo +${trackerState.step}",
                    details = listOf(trackerState.compactValueText)
                ),
                markAvailable = keepTrackerAvailable
            )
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
    val enterProgress = remember { Animatable(1f) }

    LaunchedEffect(activeTab) {
        if (activeTab.ordinal != previousOrdinal) {
            previousOrdinal = activeTab.ordinal
            enterProgress.snapTo(0.86f)
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 110, easing = FastOutSlowInEasing)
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
                                alpha = if (tab == activeTab) enterProgress.value else 1f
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
private fun DynamicCoreHome(openAntiReelsRequest: Int = 0) {
    val targetFps by LyricsPreferences.targetFps.collectAsState()
    BindFrameRateLock(targetFps.fps)

    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val allGridTabs = remember(enabledModules) {
        ALL_GRID_MODULE_ORDER.filter { tab -> tab.id in enabledModules }
    }
    val visibleTabs = remember(enabledModules) {
        HomeTab.entries.filter { tab ->
            tab == HomeTab.HUB || (tab != HomeTab.MODULES && tab.id in enabledModules)
        }
    }
    // GUIDA FUTURI MODULI (Capsula centrale con Home al centro + Orb Moduli scalabile):
    // - La capsula principale ospita al massimo 1 modulo a sinistra + Home al centro + 1 modulo a destra,
    //   mantenendo sempre proporzioni ariose stile iOS anche quando si aggiungono decine di nuovi moduli.
    // - Tutti i moduli abilitati (attuali e futuri) sono accessibili dalla griglia 2 colonne AllModulesGlassGrid
    //   aperta dal pulsante circolare Liquid Glass "Moduli" staccato sulla destra.
    val capsuleTabs = remember(enabledModules) {
        val enabledPrimary = PRIMARY_DOCK_CANDIDATES.filter { it.id in enabledModules }
        when {
            enabledPrimary.size >= 2 -> listOf(enabledPrimary[0], HomeTab.HUB, enabledPrimary[1])
            enabledPrimary.size == 1 -> listOf(enabledPrimary[0], HomeTab.HUB)
            else -> listOf(HomeTab.HUB)
        }
    }
    var selectedTab by rememberSaveable {
        mutableStateOf(
            when {
                openAntiReelsRequest > 0 -> HomeTab.ANTI_REELS
                HomeTab.MUSIC in visibleTabs -> HomeTab.MUSIC
                else -> HomeTab.HUB
            }
        )
    }
    var showModulesSheet by rememberSaveable { mutableStateOf(false) }
    val visitedTabs = remember { mutableStateListOf(selectedTab) }
    val resumeScope = rememberCoroutineScope()
    LaunchedEffect(openAntiReelsRequest, visibleTabs) {
        if (openAntiReelsRequest > 0 && HomeTab.ANTI_REELS in visibleTabs) {
            if (HomeTab.ANTI_REELS !in visitedTabs) visitedTabs.add(HomeTab.ANTI_REELS)
            selectedTab = HomeTab.ANTI_REELS
            showModulesSheet = false
        }
    }
    LaunchedEffect(visibleTabs, selectedTab) {
        if (selectedTab !in visibleTabs) {
            selectedTab = HomeTab.HUB
        }
    }
    val selectTab: (HomeTab) -> Unit = { tab ->
        if (tab == HomeTab.MODULES) {
            if (allGridTabs.isNotEmpty()) {
                showModulesSheet = !showModulesSheet
            }
        } else if (tab in visibleTabs) {
            if (tab !in visitedTabs) visitedTabs.add(tab)
            selectedTab = tab
            showModulesSheet = false
        }
    }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf("Generale") }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var setupReadiness by remember { mutableStateOf(readSetupReadiness(context)) }

    var syncAfterFirstFrame by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        syncAfterFirstFrame = true
    }
    if (syncAfterFirstFrame) {
        IslandCoordinatorSync()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updatedReadiness = readSetupReadiness(context)
                setupReadiness = updatedReadiness
                if (updatedReadiness.isReady) {
                    val appCtx = context.applicationContext
                    if (BitChordListenerService.isNotificationAccessGranted(appCtx) &&
                        !BitChordListenerService.isServiceConnected.value
                    ) {
                        runCatching {
                            android.service.notification.NotificationListenerService.requestRebind(
                                android.content.ComponentName(appCtx, BitChordListenerService::class.java)
                            )
                        }
                    }
                    if (DynamicCoreControlStore.isModuleEnabled(appCtx, "lyrics") &&
                        BitChordListenerService.isNotificationAccessGranted(appCtx)
                    ) {
                        BitChordListenerService.ensureConnected(appCtx, forceRepublish = false)
                    }
                    resumeScope.launch(Dispatchers.IO) {
                        HyperIslandNotificationRouter.shared.syncActiveIsland(appCtx, forceRepublish = true)
                    }
                }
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
                                HomeTab.WEATHER -> WeatherScreen(
                                    onOpenSettings = {
                                        settingsSection = "Meteo"
                                        showSettings = true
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
                                HomeTab.TRACKER -> com.dynamiccore.tracker.ui.tracker.TrackerScreen(
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 116.dp, bottom = 108.dp),
                                    onOpenSettings = {
                                        settingsSection = "Tracker"
                                        showSettings = true
                                    }
                                )
                                HomeTab.ANTI_REELS -> AntiReelsScreen(
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 116.dp, bottom = 108.dp)
                                )
                                HomeTab.MODULES -> Unit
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
                                        blurRadius = 8.dp,
                                        tintColor = LiquidGlassTokens.AmbientBackgroundColor,
                                        maxTintAlpha = 0.56f,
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
                                                HomeTab.WEATHER -> "Meteo"
                                                HomeTab.WATER -> "Acqua"
                                                HomeTab.TRACKER -> "Tracker"
                                                HomeTab.ANTI_REELS -> "Anti-Reels"
                                                HomeTab.MODULES -> "Generale"
                                            }
                                            showSettings = true
                                        },
                                        modifier = Modifier.align(Alignment.TopCenter)
                                    )
                                }
                                LiquidGlassScrollEdgeFade(
                                    backdrop = contentBackdrop,
                                    edge = LiquidGlassEdge.Bottom,
                                    height = 104.dp,
                                    blurRadius = 8.dp,
                                    tintColor = LiquidGlassTokens.AmbientBackgroundColor,
                                    maxTintAlpha = 0.56f,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                                BackHandler(enabled = showModulesSheet && !showSettings) {
                                    showModulesSheet = false
                                }
                                if (showModulesSheet && allGridTabs.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.38f))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = { showModulesSheet = false }
                                            )
                                    )
                                }
                                AnimatedVisibility(
                                    visible = showModulesSheet && allGridTabs.isNotEmpty(),
                                    enter = scaleIn(
                                        initialScale = 0.68f,
                                        transformOrigin = TransformOrigin(0.92f, 1f),
                                        animationSpec = spring(
                                            dampingRatio = 0.72f,
                                            stiffness = 380f
                                        )
                                    ) + fadeIn(tween(150)),
                                    exit = scaleOut(
                                        targetScale = 0.68f,
                                        transformOrigin = TransformOrigin(0.92f, 1f),
                                        animationSpec = tween(140)
                                    ) + fadeOut(tween(120)),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .padding(start = 16.dp, end = 16.dp, bottom = if (compactWindow) 76.dp else 86.dp)
                                ) {
                                    AllModulesGlassGrid(
                                        tabs = allGridTabs,
                                        selectedTab = selectedTab,
                                        compactWindow = compactWindow,
                                        onSelect = { target ->
                                            showModulesSheet = false
                                            selectTab(target)
                                        }
                                    )
                                }
                                AppleLiquidBottomDock(
                                    capsuleTabs = capsuleTabs,
                                    selectedTab = selectedTab,
                                    isGridOpen = showModulesSheet,
                                    totalModuleCount = allGridTabs.size,
                                    onSelectTab = selectTab,
                                    onToggleModulesGrid = { selectTab(HomeTab.MODULES) },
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

private val WaveColorsHub = listOf(Color(0xFF2563EB), Color(0xFF06B6D4), Color(0xFF4F46E5))
private val WaveColorsMusic = listOf(Color(0xFFE11D48), Color(0xFFC026D3), Color(0xFF6366F1))
private val WaveColorsFootball = listOf(Color(0xFF10B981), Color(0xFF14B8A6), Color(0xFFD97706))
private val WaveColorsLocation = listOf(Color(0xFF2563EB), Color(0xFF4338CA), Color(0xFF38BDF8))
private val WaveColorsWater = listOf(Color(0xFF06B6D4), Color(0xFF38BDF8), Color(0xFF1D4ED8))
private val WaveColorsWeather = listOf(Color(0xFFF59E0B), Color(0xFFD97706), Color(0xFF0284C7))
private val WaveColorsTracker = listOf(Color(0xFFA78BFA), Color(0xFF7C3AED), Color(0xFF38BDF8))
private val WaveColorsAntiReels = listOf(Color(0xFFFB7185), Color(0xFF9333EA), Color(0xFF4F46E5))

@Composable
private fun LiquidGlassAmbientBackground(tab: HomeTab) {
    val waveColors = when (tab) {
        HomeTab.HUB, HomeTab.MODULES -> WaveColorsHub
        HomeTab.MUSIC -> WaveColorsMusic
        HomeTab.FOOTBALL -> WaveColorsFootball
        HomeTab.LOCATION -> WaveColorsLocation
        HomeTab.WATER -> WaveColorsWater
        HomeTab.WEATHER -> WaveColorsWeather
        HomeTab.TRACKER -> WaveColorsTracker
        HomeTab.ANTI_REELS -> WaveColorsAntiReels
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val baseColor = Color(0xFF040710)
                val diagonal = sqrt(size.width * size.width + size.height * size.height)
                val wavePaths = listOf(
                    Path().apply {
                        moveTo(-size.width * 0.15f, size.height * 0.24f)
                        cubicTo(
                            size.width * 0.20f, size.height * 0.00f,
                            size.width * 0.66f, size.height * 0.42f,
                            size.width * 1.15f, size.height * 0.16f
                        )
                    },
                    Path().apply {
                        moveTo(-size.width * 0.15f, size.height * 0.59f)
                        cubicTo(
                            size.width * 0.24f, size.height * 0.82f,
                            size.width * 0.70f, size.height * 0.36f,
                            size.width * 1.15f, size.height * 0.67f
                        )
                    },
                    Path().apply {
                        moveTo(-size.width * 0.15f, size.height * 0.91f)
                        cubicTo(
                            size.width * 0.20f, size.height * 0.65f,
                            size.width * 0.66f, size.height * 1.04f,
                            size.width * 1.15f, size.height * 0.80f
                        )
                    }
                )
                val waveBrushes = wavePaths.indices.map { waveIndex ->
                    val colors = listOf(
                        waveColors[waveIndex % waveColors.size],
                        waveColors[(waveIndex + 1) % waveColors.size],
                        waveColors[(waveIndex + 2) % waveColors.size]
                    )
                    val goldAlphaScale = if (tab == HomeTab.FOOTBALL) 0.55f else 1f
                    listOf(0.28f, 0.48f, 0.68f).map { intensity ->
                        fun waveColor(color: Color, strength: Float): Color {
                            val paletteScale = if (color == Color(0xFFD97706)) goldAlphaScale else 1f
                            return color.copy(alpha = strength * intensity * paletteScale)
                        }
                        Brush.linearGradient(
                            0.00f to colors[0].copy(alpha = 0f),
                            0.20f to waveColor(colors[0], 0.30f),
                            0.50f to waveColor(colors[1], 0.28f),
                            0.82f to waveColor(colors[2], 0.30f),
                            1.00f to colors[2].copy(alpha = 0f),
                            start = Offset(0f, size.height * (0.18f + waveIndex * 0.20f)),
                            end = Offset(size.width, size.height * (0.36f + waveIndex * 0.18f))
                        )
                    }
                }
                val vignette = Brush.radialGradient(
                    0.00f to Color.Transparent,
                    0.68f to Color.Transparent,
                    1.00f to Color.Black.copy(alpha = 0.34f),
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                    radius = diagonal * 0.78f
                )
                onDrawBehind {
                    drawRect(baseColor)
                    wavePaths.forEachIndexed { index, path ->
                        val brushes = waveBrushes[index]
                        drawPath(
                            path = path,
                            brush = brushes[0],
                            style = Stroke(width = diagonal * 0.24f, cap = StrokeCap.Round)
                        )
                        drawPath(
                            path = path,
                            brush = brushes[1],
                            style = Stroke(width = diagonal * 0.15f, cap = StrokeCap.Round)
                        )
                        drawPath(
                            path = path,
                            brush = brushes[2],
                            style = Stroke(width = diagonal * 0.065f, cap = StrokeCap.Round)
                        )
                    }
                    drawRect(vignette)
                }
            }
    ) {}
}

@Composable
private fun DynamicCoreTopBar(
    tab: HomeTab,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val (statusText, statusColor) = when (tab) {
        HomeTab.HUB, HomeTab.MODULES -> {
            val coordinatorState by HyperIslandCoordinator.shared.state.collectAsState()
            val isNotificationPosted by HyperIslandNotificationRouter.shared.isNotificationPosted.collectAsState()
            val label = when (coordinatorState.selectedModuleId) {
                "lyrics" -> "Musica"
                "football" -> "Partita"
                "location" -> "Luoghi"
                "weather" -> "Meteo"
                "water" -> "Acqua"
                "tracker" -> "Tracker"
                "anti-reels" -> "Anti-Reels"
                else -> coordinatorState.selectedModuleId
            }
            val text = when {
                coordinatorState.activeAlert != null -> "Avviso prioritario · $label"
                isNotificationPosted && coordinatorState.selectedModuleId.isNotBlank() -> "HyperIsland attiva · $label"
                else -> "HyperIsland inattiva"
            }
            val color = when {
                coordinatorState.activeAlert != null -> LiquidGlassPalette.Accent
                isNotificationPosted && coordinatorState.selectedModuleId.isNotBlank() -> Color(0xFF34C759)
                else -> Color.White.copy(alpha = 0.45f)
            }
            text to color
        }
        HomeTab.FOOTBALL -> {
            val matches by MatchStateRepository.matches.collectAsState()
            val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()
            val activeMatch = remember(matches, activeMatchId) {
                matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull()
            }
            val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            val isResumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
            var footballNowMs by remember(activeMatch?.id) { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(isResumed, activeMatch?.id, activeMatch?.updatedAtMs, activeMatch?.period) {
                if (!isResumed || activeMatch == null || activeMatch.period == MatchPeriod.FULL_TIME) {
                    footballNowMs = System.currentTimeMillis()
                    return@LaunchedEffect
                }
                while (isActive) {
                    footballNowMs = System.currentTimeMillis()
                    delay(1000L)
                }
            }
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
        HomeTab.WEATHER -> {
            val w by WeatherRepository.state.collectAsState()
            val text = when {
                w == null -> "Meteo · In attesa"
                w!!.isRainImminent -> "${w!!.locationLabel} · Pioggia tra ${w!!.imminentRainInMinutes ?: 30}m"
                else -> "${w!!.locationLabel} · ${w!!.temp.roundToInt()}° ${WeatherCodeMapper.label(w!!.weatherCode)}"
            }
            val color = if (w?.isRainImminent == true) Color(0xFF22D3EE) else Color(0xFFF59E0B)
            text to color
        }
        HomeTab.WATER -> {
            val waterSnapshot by WaterPreferences.snapshots.collectAsState()
            val currentWater = waterSnapshot ?: remember(context) { WaterPreferences(context).snapshot() }
            val text = if (currentWater.remindersEnabled) {
                "Obiettivo ${currentWater.goalMl} ml"
            } else {
                "Promemoria in pausa"
            }
            val color = if (currentWater.remindersEnabled) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.40f)
            text to color
        }
        HomeTab.TRACKER -> {
            val t = com.dynamiccore.tracker.data.tracker.TrackerPreferences.state.collectAsState().value
            "${t.label} · ${t.expandedValueText}" to Color(0xFFA78BFA)
        }
        HomeTab.ANTI_REELS -> {
            val antiReelsState = AntiReelsPreferences.state.collectAsState().value
            "${antiReelsState.blockedCount} blocchi oggi" to
                if (antiReelsState.isServiceRunning) Color(0xFFFB7185) else Color.White.copy(alpha = 0.45f)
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
            onClick = onOpenSettings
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

private val DockBubbleSpring = spring<Float>(dampingRatio = 0.78f, stiffness = 360f)
private val DockItemScaleSpring = spring<Float>(dampingRatio = 0.66f, stiffness = 400f)
private val DockOrbScaleSpring = spring<Float>(dampingRatio = 0.62f, stiffness = 380f)
private val DockClearHighlight = Highlight.Default.copy(alpha = LiquidGlassTokens.ClearGlass.highlightAlpha)
private val DockOrbHighlightActive = Highlight.Default.copy(alpha = 0.72f)
private val DockClearShadow = Shadow(alpha = LiquidGlassTokens.ClearGlass.shadowAlpha)

/**
 * Dock inferiore stile iOS 26 ridisegnata da zero con struttura sdoppiata:
 * - A sinistra/centro: capsula flottante con Home al centro ([Left] · [Home] · [Right]) e bolla vetro
 *   elastica con deformazione dinamica in corsa (morphing continuo su tap e drag orizzontale).
 * - A destra: orb circolare staccato "Moduli" che espande la griglia scalabile a 2 colonne [AllModulesGlassGrid]
 *   capace di ospitare qualsiasi numero di moduli presenti e futuri senza affollare la barra.
 *
 * Conserva unicamente la texture vetro esistente (`drawBackdrop`, `vibrancy()`, `blur()`, `lens()`,
 * `Highlight`, `Shadow`, `activeLensBackdrop`).
 *
 * GUIDA FUTURI MODULI:
 * 1. Aggiungi il nuovo modulo a [HomeTab] e a [ALL_GRID_MODULE_ORDER] (comparirà subito in [AllModulesGlassGrid]).
 * 2. Se vuoi promuoverlo tra i primi accessi rapidi in capsula, inseriscilo in [PRIMARY_DOCK_CANDIDATES].
 * 3. Aggiungi l'icona vettoriale dedicata in [TabVectorIcon].
 */
@Composable
private fun AppleLiquidBottomDock(
    capsuleTabs: List<HomeTab>,
    selectedTab: HomeTab,
    isGridOpen: Boolean,
    totalModuleCount: Int,
    onSelectTab: (HomeTab) -> Unit,
    onToggleModulesGrid: () -> Unit,
    compactWindow: Boolean,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val safeTabs = remember(capsuleTabs) { capsuleTabs.ifEmpty { listOf(HomeTab.HUB) } }
    val selectedInCapsule = selectedTab in safeTabs
    var lastCapsuleIndex by remember {
        mutableIntStateOf(safeTabs.indexOf(HomeTab.HUB).coerceAtLeast(0))
    }
    if (selectedInCapsule) {
        val idx = safeTabs.indexOf(selectedTab)
        if (idx >= 0) lastCapsuleIndex = idx
    }
    val selectedIndex = lastCapsuleIndex.coerceIn(0, (safeTabs.size - 1).coerceAtLeast(0))
    val dockHeight = if (compactWindow) 56.dp else 64.dp
    val orbSize = dockHeight
    val capsuleShape = remember { Capsule() }
    val orbShape = remember { CircleShape }
    val contentTickState = liquidGlassContentTickState()
    val barTintColor = LiquidGlassTokens.ClearGlass.tintColor

    Row(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 428.dp)
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Capsula flottante principale con Home al centro + bolla "goccia d'acqua" elastica iOS
        val barBackdrop = rememberLayerBackdrop()
        val labelsBackdrop = rememberLayerBackdrop()
        val activeLensBackdrop = rememberCombinedBackdrop(barBackdrop, labelsBackdrop)

        Box(
            modifier = Modifier
                .weight(1f)
                .height(dockHeight)
                .drawBackdrop(
                    backdrop = backdrop,
                    exportedBackdrop = barBackdrop,
                    shape = { capsuleShape },
                    effects = {
                        vibrancy()
                        blur(LiquidGlassTokens.ClearGlass.blur.toPx())
                        lens(
                            refractionHeight = LiquidGlassTokens.ClearGlass.refractionHeight.toPx(),
                            refractionAmount = LiquidGlassTokens.ClearGlass.refractionAmount.toPx(),
                            depthEffect = LiquidGlassTokens.ClearGlass.useDepthEffect,
                            chromaticAberration = LiquidGlassTokens.ClearGlass.useChromaticAberration
                        )
                    },
                    highlight = { DockClearHighlight },
                    shadow = { DockClearShadow },
                    onDrawSurface = {
                        @Suppress("UNUSED_VARIABLE")
                        val scrollTick = contentTickState?.value ?: 0
                        drawRect(barTintColor)
                    }
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp)
            ) {
                val density = LocalDensity.current
                val slotWidth = maxWidth / safeTabs.size
                val slotWidthPx = with(density) { slotWidth.toPx() }.coerceAtLeast(1f)
                val maxBubbleX = (slotWidthPx * (safeTabs.size - 1)).coerceAtLeast(0f)
                val maxVelPx = with(density) { 2200.dp.toPx() }.coerceAtLeast(1f)

                val currentTabs by rememberUpdatedState(safeTabs)
                val currentSelectedIndex by rememberUpdatedState(selectedIndex)
                val currentOnSelect by rememberUpdatedState(onSelectTab)
                val haptic = LocalHapticFeedback.current

                val bubbleX = remember { Animatable(slotWidthPx * selectedIndex) }
                val isPressingState = remember { mutableStateOf(false) }
                val isDraggingState = remember { mutableStateOf(false) }
                val dragXState = remember { mutableFloatStateOf(slotWidthPx * selectedIndex) }
                val dragVelPxState = remember { mutableFloatStateOf(0f) }

                val bubblePresenceAlpha by animateFloatAsState(
                    targetValue = if (selectedInCapsule) 1f else 0.24f,
                    animationSpec = tween(180),
                    label = "bubblePresence"
                )
                val activeMorphAnim = remember { Animatable(0f) }

                LaunchedEffect(bubbleX) {
                    var morphJob: kotlinx.coroutines.Job? = null
                    snapshotFlow { isPressingState.value || isDraggingState.value || bubbleX.isRunning }
                        .collect { active ->
                            morphJob?.cancel()
                            morphJob = launch {
                                activeMorphAnim.animateTo(
                                    targetValue = if (active) 1f else 0f,
                                    animationSpec = DockBubbleSpring
                                )
                            }
                        }
                }

                LaunchedEffect(selectedIndex, slotWidthPx, bubbleX) {
                    var motionJob: kotlinx.coroutines.Job? = null
                    snapshotFlow { isDraggingState.value }
                        .collect { dragging ->
                            motionJob?.cancel()
                            motionJob = launch {
                                if (dragging) {
                                    snapshotFlow { dragXState.floatValue }.collect { x ->
                                        bubbleX.snapTo(x)
                                    }
                                } else {
                                    bubbleX.animateTo(
                                        targetValue = slotWidthPx * selectedIndex,
                                        animationSpec = DockBubbleSpring
                                    )
                                }
                            }
                        }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(slotWidthPx, safeTabs.size) {
                            detectTapGestures(
                                onPress = {
                                    isPressingState.value = true
                                    tryAwaitRelease()
                                    isPressingState.value = false
                                },
                                onTap = { offset ->
                                    val tabsList = currentTabs
                                    val idx = (offset.x / slotWidthPx).toInt().coerceIn(tabsList.indices)
                                    val tapped = tabsList[idx]
                                    if (idx != currentSelectedIndex || !selectedInCapsule) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    currentOnSelect(tapped)
                                }
                            )
                        }
                        .pointerInput(slotWidthPx, maxBubbleX, safeTabs.size) {
                            var lastNs = 0L
                            var lastIdx = -1

                            detectHorizontalDragGestures(
                                onDragStart = { start ->
                                    isDraggingState.value = true
                                    isPressingState.value = true
                                    lastNs = System.nanoTime()
                                    dragVelPxState.floatValue = 0f
                                    dragXState.floatValue = (start.x - slotWidthPx / 2f).coerceIn(0f, maxBubbleX)
                                    lastIdx = (start.x / slotWidthPx).toInt().coerceIn(currentTabs.indices)
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    val nowNs = System.nanoTime()
                                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceAtLeast(0.001f)
                                    lastNs = nowNs
                                    dragVelPxState.floatValue = dragVelPxState.floatValue * 0.50f + (dragAmount / dt) * 0.50f
                                    val nextX = (dragXState.floatValue + dragAmount).coerceIn(0f, maxBubbleX)
                                    dragXState.floatValue = nextX

                                    val idx = ((nextX + slotWidthPx / 2f) / slotWidthPx)
                                        .toInt()
                                        .coerceIn(currentTabs.indices)
                                    if (idx != lastIdx) {
                                        lastIdx = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnSelect(currentTabs[idx])
                                    }
                                },
                                onDragEnd = {
                                    isDraggingState.value = false
                                    isPressingState.value = false
                                    dragVelPxState.floatValue = 0f
                                },
                                onDragCancel = {
                                    isDraggingState.value = false
                                    isPressingState.value = false
                                    dragVelPxState.floatValue = 0f
                                }
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(labelsBackdrop),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        safeTabs.forEach { tab ->
                            val isActive = selectedInCapsule && tab == selectedTab
                            val isCenterHome = tab == HomeTab.HUB
                            val itemScale by animateFloatAsState(
                                targetValue = when {
                                    isActive -> 1.05f
                                    isCenterHome -> 1.01f
                                    else -> 0.97f
                                },
                                animationSpec = DockItemScaleSpring,
                                label = "capsuleItemScale"
                            )
                            val tintAlpha by animateFloatAsState(
                                targetValue = when {
                                    isActive -> 1f
                                    isCenterHome -> 0.86f
                                    else -> 0.64f
                                },
                                animationSpec = tween(160),
                                label = "capsuleItemAlpha"
                            )

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .graphicsLayer {
                                        scaleX = itemScale
                                        scaleY = itemScale
                                    }
                                    .clip(capsuleShape)
                                    .semantics(mergeDescendants = true) {
                                        role = Role.Tab
                                        this.selected = isActive
                                        onClick(label = tab.label) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            currentOnSelect(tab)
                                            true
                                        }
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                            ) {
                                TabVectorIcon(
                                    tab = tab,
                                    color = if (isActive && isCenterHome) Color.White else Color.White.copy(alpha = tintAlpha),
                                    sizeDp = if (isCenterHome) 20f else 18f
                                )
                                Text(
                                    text = tab.label,
                                    color = Color.White.copy(alpha = if (isActive) 0.98f else tintAlpha * 0.88f),
                                    fontSize = 10.5.sp,
                                    lineHeight = 12.sp,
                                    letterSpacing = (-0.1).sp,
                                    fontWeight = if (isActive || isCenterHome) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Bolla iOS mobile con rifrazione lens() e deformazione dinamica orizzontale
                    val restingBubbleBrush = remember {
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.24f),
                            0.5f to Color.White.copy(alpha = 0.14f),
                            1f to Color.White.copy(alpha = 0.08f)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                translationX = if (isDraggingState.value) dragXState.floatValue else bubbleX.value
                            }
                            .width(slotWidth)
                            .fillMaxHeight()
                            .drawBackdrop(
                                backdrop = activeLensBackdrop,
                                shape = { capsuleShape },
                                effects = {
                                    val inMotion = isDraggingState.value || bubbleX.isRunning
                                    vibrancy()
                                    blur(0.dp.toPx())
                                    lens(
                                        refractionHeight = 10.dp.toPx(),
                                        refractionAmount = 22.dp.toPx(),
                                        depthEffect = true,
                                        chromaticAberration = !inMotion
                                    )
                                },
                                highlight = {
                                    val morph = activeMorphAnim.value
                                    Highlight.Default.copy(
                                        alpha = (0.36f + 0.34f * morph) * bubblePresenceAlpha
                                    )
                                },
                                shadow = {
                                    val morph = activeMorphAnim.value
                                    Shadow(alpha = (0.10f + 0.12f * morph) * bubblePresenceAlpha)
                                },
                                layerBlock = {
                                    // Goccia d'acqua iOS: allungamento lungo X e lieve compressione su Y in movimento
                                    val dragging = isDraggingState.value
                                    val vel = if (dragging) dragVelPxState.floatValue else bubbleX.velocity
                                    val velRatio = (abs(vel) / maxVelPx).coerceIn(0f, 1f)
                                    val travelRatio = if (!dragging && bubbleX.isRunning) {
                                        (abs(bubbleX.targetValue - bubbleX.value) / slotWidthPx).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    val dropletMotion = (velRatio * 0.72f + travelRatio * 0.55f).coerceIn(0f, 1f)
                                    val pressLift = if (isPressingState.value || dragging) 0.04f else 0f
                                    scaleX = (1f + dropletMotion * 0.19f + pressLift).coerceAtMost(1.22f)
                                    scaleY = (1f - dropletMotion * 0.09f + pressLift * 0.5f).coerceIn(0.89f, 1.04f)
                                    alpha = bubblePresenceAlpha
                                },
                                onDrawSurface = {
                                    val morph = activeMorphAnim.value
                                    drawRect(restingBubbleBrush)
                                    if (morph > 0.01f) {
                                        drawRect(Color.White.copy(alpha = 0.07f * morph))
                                    }
                                }
                            )
                    )
                }
            }
        }

        // 2. Orb circolare staccato "Moduli": accesso ordinato a tutti i moduli senza affollare la capsula
        val isExternalModuleActive = !selectedInCapsule && selectedTab != HomeTab.HUB
        val orbFullGlass = isGridOpen || isExternalModuleActive
        val orbScale by animateFloatAsState(
            targetValue = if (isGridOpen) 1.06f else 1f,
            animationSpec = DockOrbScaleSpring,
            label = "modulesOrbScale"
        )
        val orbAccent = when {
            isGridOpen -> Color.White
            isExternalModuleActive -> selectedTab.accentColor
            else -> Color.White
        }
        val haptic = LocalHapticFeedback.current

        Box(
            modifier = Modifier
                .size(orbSize)
                .graphicsLayer {
                    scaleX = orbScale
                    scaleY = orbScale
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { orbShape },
                    effects = {
                        if (orbFullGlass) {
                            vibrancy()
                            blur(LiquidGlassTokens.ClearGlass.blur.toPx())
                            lens(
                                refractionHeight = LiquidGlassTokens.ClearGlass.refractionHeight.toPx(),
                                refractionAmount = LiquidGlassTokens.ClearGlass.refractionAmount.toPx(),
                                depthEffect = LiquidGlassTokens.ClearGlass.useDepthEffect,
                                chromaticAberration = LiquidGlassTokens.ClearGlass.useChromaticAberration
                            )
                        } else {
                            blur(LiquidGlassTokens.ClearGlass.blur.toPx())
                        }
                    },
                    highlight = {
                        if (orbFullGlass) DockOrbHighlightActive else DockClearHighlight
                    },
                    shadow = { DockClearShadow },
                    onDrawSurface = {
                        @Suppress("UNUSED_VARIABLE")
                        val scrollTick = contentTickState?.value ?: 0
                        drawRect(barTintColor)
                        if (isGridOpen) {
                            drawRect(Color.White.copy(alpha = 0.14f))
                        } else if (isExternalModuleActive) {
                            drawRect(orbAccent.copy(alpha = 0.18f))
                        }
                    }
                )
                .clip(orbShape)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick(label = "Tutti i moduli") {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleModulesGrid()
                        true
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleModulesGrid()
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (isGridOpen) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .drawWithCache {
                                val strokeW = 2.dp.toPx()
                                val pad = size.minDimension * 0.22f
                                val tl = Offset(pad, pad)
                                val br = Offset(size.width - pad, size.height - pad)
                                val tr = Offset(size.width - pad, pad)
                                val bl = Offset(pad, size.height - pad)
                                onDrawBehind {
                                    drawLine(Color.White, tl, br, strokeWidth = strokeW, cap = StrokeCap.Round)
                                    drawLine(Color.White, tr, bl, strokeWidth = strokeW, cap = StrokeCap.Round)
                                }
                            }
                    )
                } else {
                    TabVectorIcon(
                        tab = if (isExternalModuleActive) selectedTab else HomeTab.MODULES,
                        color = if (isExternalModuleActive) orbAccent else Color.White.copy(alpha = 0.92f),
                        sizeDp = 18f
                    )
                }
                Text(
                    text = if (isGridOpen) "Chiudi" else if (isExternalModuleActive) selectedTab.label else "$totalModuleCount mod.",
                    color = Color.White.copy(alpha = if (isGridOpen || isExternalModuleActive) 0.96f else 0.72f),
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                    letterSpacing = (-0.1).sp,
                    fontWeight = if (isGridOpen || isExternalModuleActive) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TabVectorIcon(
    tab: HomeTab,
    color: Color,
    sizeDp: Float = 18f
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val strokePx = 1.75.dp.toPx()
                val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val thinStroke = Stroke(width = strokePx * 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val cachedPath = when (tab) {
                    HomeTab.HUB -> Path().apply {
                        moveTo(w * 0.14f, h * 0.46f)
                        lineTo(w * 0.50f, h * 0.14f)
                        lineTo(w * 0.86f, h * 0.46f)
                        moveTo(w * 0.24f, h * 0.42f)
                        lineTo(w * 0.24f, h * 0.84f)
                        lineTo(w * 0.42f, h * 0.84f)
                        lineTo(w * 0.42f, h * 0.60f)
                        lineTo(w * 0.58f, h * 0.60f)
                        lineTo(w * 0.58f, h * 0.84f)
                        lineTo(w * 0.76f, h * 0.84f)
                        lineTo(w * 0.76f, h * 0.42f)
                    }
                    HomeTab.ANTI_REELS -> Path().apply {
                        moveTo(w * 0.50f, h * 0.12f)
                        lineTo(w * 0.82f, h * 0.24f)
                        lineTo(w * 0.78f, h * 0.58f)
                        quadraticTo(w * 0.66f, h * 0.78f, w * 0.50f, h * 0.88f)
                        quadraticTo(w * 0.34f, h * 0.78f, w * 0.22f, h * 0.58f)
                        lineTo(w * 0.18f, h * 0.24f)
                        close()
                    }
                    HomeTab.WATER -> Path().apply {
                        moveTo(w * 0.50f, h * 0.14f)
                        quadraticTo(w * 0.80f, h * 0.50f, w * 0.74f, h * 0.70f)
                        quadraticTo(w * 0.64f, h * 0.88f, w * 0.50f, h * 0.88f)
                        quadraticTo(w * 0.36f, h * 0.88f, w * 0.26f, h * 0.70f)
                        quadraticTo(w * 0.20f, h * 0.50f, w * 0.50f, h * 0.14f)
                        close()
                    }
                    else -> null
                }
                val sunSpokes = if (tab == HomeTab.WEATHER) {
                    Array(8) { i ->
                        val ang = i * (PI / 4.0)
                        Offset(w * 0.5f + (w * 0.28f * cos(ang)).toFloat(), h * 0.5f + (h * 0.28f * sin(ang)).toFloat()) to
                            Offset(w * 0.5f + (w * 0.40f * cos(ang)).toFloat(), h * 0.5f + (h * 0.40f * sin(ang)).toFloat())
                    }
                } else {
                    null
                }
                val modBoxSize = Size(w * 0.32f, h * 0.32f)
                val modCorner = CornerRadius(w * 0.09f, w * 0.09f)
                val trackerCorner = CornerRadius(w * 0.16f, h * 0.16f)

                onDrawBehind {
                    when (tab) {
                        HomeTab.HUB -> cachedPath?.let { drawPath(it, color = color, style = stroke) }
                        HomeTab.MUSIC -> {
                            drawLine(color, Offset(w * 0.34f, h * 0.72f), Offset(w * 0.34f, h * 0.24f), strokeWidth = strokePx, cap = StrokeCap.Round)
                            drawLine(color, Offset(w * 0.74f, h * 0.64f), Offset(w * 0.74f, h * 0.18f), strokeWidth = strokePx, cap = StrokeCap.Round)
                            drawLine(color, Offset(w * 0.34f, h * 0.24f), Offset(w * 0.74f, h * 0.18f), strokeWidth = strokePx * 1.15f, cap = StrokeCap.Round)
                            drawCircle(color, radius = w * 0.12f, center = Offset(w * 0.25f, h * 0.74f))
                            drawCircle(color, radius = w * 0.12f, center = Offset(w * 0.65f, h * 0.66f))
                        }
                        HomeTab.FOOTBALL -> {
                            drawCircle(color, radius = w * 0.38f, style = stroke)
                            drawCircle(color, radius = w * 0.11f, style = stroke)
                            drawLine(color, Offset(w * 0.50f, h * 0.12f), Offset(w * 0.50f, h * 0.39f), strokeWidth = thinStroke.width)
                            drawLine(color, Offset(w * 0.50f, h * 0.61f), Offset(w * 0.50f, h * 0.88f), strokeWidth = thinStroke.width)
                            drawLine(color, Offset(w * 0.12f, h * 0.50f), Offset(w * 0.39f, h * 0.50f), strokeWidth = thinStroke.width)
                            drawLine(color, Offset(w * 0.61f, h * 0.50f), Offset(w * 0.88f, h * 0.50f), strokeWidth = thinStroke.width)
                        }
                        HomeTab.WEATHER -> {
                            drawCircle(color, radius = w * 0.19f, style = stroke)
                            sunSpokes?.forEach { (start, end) ->
                                drawLine(color, start, end, strokeWidth = strokePx * 0.9f, cap = StrokeCap.Round)
                            }
                        }
                        HomeTab.MODULES -> {
                            drawRoundRect(color, Offset(w * 0.14f, h * 0.14f), modBoxSize, modCorner, style = stroke)
                            drawRoundRect(color, Offset(w * 0.54f, h * 0.14f), modBoxSize, modCorner, style = stroke)
                            drawRoundRect(color, Offset(w * 0.14f, h * 0.54f), modBoxSize, modCorner, style = stroke)
                            drawRoundRect(color, Offset(w * 0.54f, h * 0.54f), modBoxSize, modCorner, style = stroke)
                        }
                        HomeTab.ANTI_REELS -> {
                            cachedPath?.let { drawPath(it, color = color, style = stroke) }
                            drawLine(color, Offset(w * 0.36f, h * 0.38f), Offset(w * 0.64f, h * 0.64f), strokeWidth = strokePx, cap = StrokeCap.Round)
                        }
                        HomeTab.LOCATION -> {
                            drawCircle(color, radius = w * 0.26f, center = Offset(w * 0.50f, h * 0.40f), style = stroke)
                            drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.50f, h * 0.40f))
                            drawLine(color, Offset(w * 0.50f, h * 0.66f), Offset(w * 0.50f, h * 0.88f), strokeWidth = strokePx, cap = StrokeCap.Round)
                        }
                        HomeTab.WATER -> cachedPath?.let { drawPath(it, color = color, style = stroke) }
                        HomeTab.TRACKER -> {
                            drawRoundRect(color, Offset(w * 0.16f, h * 0.16f), Size(w * 0.68f, h * 0.68f), trackerCorner, style = stroke)
                            drawLine(color, Offset(w * 0.50f, h * 0.34f), Offset(w * 0.50f, h * 0.66f), strokeWidth = strokePx, cap = StrokeCap.Round)
                            drawLine(color, Offset(w * 0.34f, h * 0.50f), Offset(w * 0.66f, h * 0.50f), strokeWidth = strokePx, cap = StrokeCap.Round)
                        }
                    }
                }
            }
    )
}

@Composable
private fun AllModulesGlassGrid(
    tabs: List<HomeTab>,
    selectedTab: HomeTab,
    compactWindow: Boolean,
    onSelect: (HomeTab) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val islandState by HyperIslandCoordinator.shared.state.collectAsState()
    val playing by LyricsPlaybackStore.isPlaying.collectAsState()
    val songTitle by LyricsPlaybackStore.title.collectAsState()
    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()
    val activeMatch = remember(matches, activeMatchId) {
        matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull()
    }
    val weatherState by WeatherRepository.state.collectAsState()
    val antiReelsState by AntiReelsPreferences.state.collectAsState()
    val waterSnapshot by WaterPreferences.snapshots.collectAsState()
    val currentWater = waterSnapshot ?: remember(context) { WaterPreferences(context).snapshot() }
    val trackerState by com.dynamiccore.tracker.data.tracker.TrackerPreferences.state.collectAsState()

    val sheetCorner = 28.dp
    val sheetPadding = 14.dp
    val sheetShape = remember { RoundedCornerShape(sheetCorner) }
    val cardCorner = LiquidGlassTokens.concentricRadius(sheetCorner, sheetPadding)
    val badgeCorner = LiquidGlassTokens.concentricRadius(cardCorner, 10.dp)

    val primaryGroup = remember(tabs) { tabs.filter { it in PRIMARY_DOCK_CANDIDATES } }
    val secondaryGroup = remember(tabs) { tabs.filter { it !in PRIMARY_DOCK_CANDIDATES } }

    fun statusFor(tab: HomeTab): String = when (tab) {
        HomeTab.MUSIC -> when {
            playing && songTitle.isNotBlank() -> songTitle
            songTitle.isNotBlank() -> "In pausa · $songTitle"
            else -> "Nessun brano"
        }
        HomeTab.FOOTBALL -> activeMatch?.let {
            "${it.homeCode} ${it.homeScore}-${it.awayScore} ${it.awayCode}"
        } ?: "Nessuna gara live"
        HomeTab.WEATHER -> weatherState?.let {
            "${it.temp.roundToInt()}° · ${it.locationLabel}"
        } ?: "Aggiornamento..."
        HomeTab.ANTI_REELS -> "${antiReelsState.blockedCount} blocchi oggi"
        HomeTab.LOCATION -> if (LocationPollingService.isRunning) "Geofencing attivo" else "Cerchia Life360"
        HomeTab.WATER -> "${currentWater.intakeMl} / ${currentWater.goalMl} ml"
        HomeTab.TRACKER -> "${trackerState.label} · ${trackerState.expandedValueText}"
        else -> ""
    }

    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 408.dp),
        token = LiquidGlassTokens.FrostedSheetGlass,
        shape = sheetShape,
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = if (compactWindow) 330.dp else 430.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = sheetPadding, vertical = sheetPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "TUTTI I MODULI",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp
                )
                Text(
                    text = "${tabs.size} attivi",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            if (primaryGroup.isNotEmpty()) {
                ModuleSectionGrid(
                    header = "PRINCIPALI",
                    items = primaryGroup,
                    selectedTab = selectedTab,
                    activeIslandModuleId = islandState.selectedModuleId,
                    cardCorner = cardCorner,
                    badgeCorner = badgeCorner,
                    statusProvider = ::statusFor,
                    onSelect = onSelect
                )
            }

            if (secondaryGroup.isNotEmpty()) {
                ModuleSectionGrid(
                    header = "ALTRI MODULI & ROUTINE",
                    items = secondaryGroup,
                    selectedTab = selectedTab,
                    activeIslandModuleId = islandState.selectedModuleId,
                    cardCorner = cardCorner,
                    badgeCorner = badgeCorner,
                    statusProvider = ::statusFor,
                    onSelect = onSelect
                )
            }
        }
    }
}

@Composable
private fun ModuleSectionGrid(
    header: String,
    items: List<HomeTab>,
    selectedTab: HomeTab,
    activeIslandModuleId: String,
    cardCorner: androidx.compose.ui.unit.Dp,
    badgeCorner: androidx.compose.ui.unit.Dp,
    statusProvider: (HomeTab) -> String,
    onSelect: (HomeTab) -> Unit
) {
    val cardShape = remember(cardCorner) { RoundedCornerShape(cardCorner) }
    val badgeShape = remember(badgeCorner) { RoundedCornerShape(badgeCorner) }
    val rows = remember(items) { items.chunked(2) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = header,
            color = Color.White.copy(alpha = 0.44f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { tab ->
                    key(tab) {
                        val isSelected = tab == selectedTab
                        val isOnIsland = activeIslandModuleId == tab.id
                        LiquidGlassSurface(
                            modifier = Modifier.weight(1f),
                            token = LiquidGlassTokens.ClearGlass,
                            shape = cardShape,
                            tintColor = when {
                                isSelected -> tab.accentColor.copy(alpha = 0.22f)
                                else -> Color.White.copy(alpha = 0.06f)
                            },
                            backdropEffectsEnabled = false,
                            onClick = { onSelect(tab) }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 11.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(badgeShape)
                                            .background(tab.accentColor.copy(alpha = 0.24f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TabVectorIcon(
                                            tab = tab,
                                            color = tab.accentColor,
                                            sizeDp = 16f
                                        )
                                    }
                                    if (isOnIsland || isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (isOnIsland) Color(0xFF34C759) else Color.White)
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = tab.label,
                                        color = Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = statusProvider(tab),
                                        color = Color.White.copy(alpha = 0.56f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                if (rowItems.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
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