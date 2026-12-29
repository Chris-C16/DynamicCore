package com.dynamiccore.app

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.bitchord.island.BitChordListenerService
import com.bitchord.island.HyperOs3CompatMode
import com.bitchord.island.LyricsPlaybackStore
import com.bitchord.island.LyricsSyncMode
import com.bitchord.island.Pill7901Diagnostics
import com.bitchord.island.PreferredPlayer
import com.bitchord.island.TargetFps as LyricsTargetFps
import com.bitchord.island.openAccessibilitySettings
import com.bitchord.island.openAppInfoSettings
import com.bitchord.island.openAppNotificationSettings
import com.bitchord.island.openNotificationListenerSettings
import com.bitchord.island.rememberFrameRateTelemetry
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.ui.glass.LiquidGlassEdge
import com.dynamiccore.core.ui.glass.LiquidGlassScrollEdgeFade
import com.dynamiccore.core.ui.glass.LiquidGlassSegmentedControl
import com.dynamiccore.core.ui.glass.LiquidGlassSlider
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassSwitch
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.ProvideLiquidGlassBackdrop
import com.dynamiccore.core.ui.glass.currentLiquidGlassAmbientBackdrop
import com.dynamiccore.core.ui.glass.liquidPressEffect
import com.dynamiccore.location.LocationPollingService
import com.dynamiccore.location.LocationScreen
import com.dynamiccore.onboarding.readSetupReadiness
import com.dynamiccore.water.WaterIslandNotifier
import com.dynamiccore.water.WaterPreferences
import com.dynamiccore.water.WaterReminderScheduler
import com.dynamiccore.water.WaterSettings
import com.livematch.island.AppPreferences as FootballPreferences
import com.livematch.island.TargetFps as FootballTargetFps
import com.livematch.island.engine.MatchSimulator
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.engine.SimulatorConfig
import com.livematch.island.island.MatchIslandForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val SettingsActiveChipTint = Color(0x4038BDF8)
private val SettingsInactiveChipTint = Color.White.copy(alpha = 0.08f)
private val SettingsSwitchChecked = Color(0xFF34C759)
private val SettingsSwitchUnchecked = Color(0xFF26334D)

private val SettingsBrandBrush = Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF6366F1), Color(0xFFA855F7)))
private val SettingsSystemBrush = Brush.linearGradient(listOf(Color(0xFF64748B), Color(0xFF334155)))
private val SettingsMusicBrush = Brush.linearGradient(listOf(Color(0xFFFF375F), Color(0xFFEC4899)))
private val SettingsFootballBrush = Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF059669)))
private val SettingsLocationBrush = Brush.linearGradient(listOf(Color(0xFF5E5CE6), Color(0xFF3B82F6)))
private val SettingsWeatherBrush = Brush.linearGradient(listOf(Color(0xFF06B6D4), Color(0xFFF59E0B)))
private val SettingsWaterBrush = Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF38BDF8)))
private val SettingsTrackerBrush = Brush.linearGradient(listOf(Color(0xFFA78BFA), Color(0xFF38BDF8)))
private val SettingsAntiReelsBrush = Brush.linearGradient(listOf(Color(0xFFFB7185), Color(0xFF9333EA)))
private val SettingsFpsBrush = Brush.linearGradient(listOf(Color(0xFFFF9F0A), Color(0xFFF97316)))
private val SettingsSyncBrush = Brush.linearGradient(listOf(Color(0xFF32ADE6), Color(0xFF2563EB)))
private val SettingsAutoMatchBrush = Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF0284C7)))
private val SettingsAutoHomeBrush = Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFF38BDF8)))
private val SettingsRootModuleEntries = listOf(
    Triple("lyrics", "Musica", SettingsMusicBrush to "♫"),
    Triple("football", "Partita", SettingsFootballBrush to "⚽"),
    Triple("location", "Luoghi", SettingsLocationBrush to "⌖"),
    Triple("weather", "Meteo & Nowcast", SettingsWeatherBrush to "☀"),
    Triple("water", "Acqua", SettingsWaterBrush to "💧"),
    Triple("tracker", "Tracker / Contatore", SettingsTrackerBrush to "✦"),
    Triple("anti-reels", "Anti-Reels & Shorts", SettingsAntiReelsBrush to "◉")
)
private val SettingsChip12Shape = RoundedCornerShape(12.dp)
private val SettingsWaterFieldShape = LiquidGlassTokens.concentricShape(
    LiquidGlassTokens.concentricRadius(LiquidGlassTokens.FrostedSheetGlass.cornerRadius, 16.dp),
    10.dp
)
private val SettingsWaterFieldBorderBrush = LiquidGlassTokens.specularBorderBrush(
    LiquidGlassTokens.ClearGlass.specularAlpha * 0.65f
)
private val SettingsWaterCursorBrush = SolidColor(Color(0xFF38BDF8))
private val SettingsWaterFieldTextStyle = TextStyle(color = Color.White, fontSize = 14.sp)
private val SettingsOffsetStepperItems = listOf(
    -100L to "-0.10s",
    -10L to "-0.01s",
    10L to "+0.01s",
    100L to "+0.10s"
)
private val SettingsOffsetChipBorderBrush = LiquidGlassTokens.specularBorderBrush(
    LiquidGlassTokens.ClearGlass.specularAlpha * 0.7f
)
private val SettingsPillTimedOptions = listOf(
    com.dynamiccore.core.IslandPillDuration.SEC_1,
    com.dynamiccore.core.IslandPillDuration.SEC_2,
    com.dynamiccore.core.IslandPillDuration.SEC_3,
    com.dynamiccore.core.IslandPillDuration.SEC_5,
    com.dynamiccore.core.IslandPillDuration.SEC_10
)
private val SettingsPillModeOptions = listOf(
    com.dynamiccore.core.IslandPillDuration.AUTO,
    com.dynamiccore.core.IslandPillDuration.NEVER
)

// GUIDA FUTURI MODULI (Impostazioni):
// 1. Aggiungi una nuova voce a IOSSettingsRoute e mappala in initialRouteForSection() e nell'AnimatedContent.
// 2. Inserisci la riga di accesso in IOSSettingsRootPage() e includi `item { IOSPillDurationSection(moduleId) }`
//    nella sottopagina del modulo per ereditare automaticamente la scelta 1s..10s / Mai / Automatico.
private enum class IOSSettingsRoute(val title: String) {
    ROOT("Impostazioni"),
    SYSTEM("Sistema & Permessi"),
    DIAGNOSTICS("Diagnostica"),
    MUSIC("Musica & Testi"),
    FOOTBALL("Partita & Live Island"),
    LOCATION("Luoghi & Cerchia"),
    WEATHER("Meteo & Nowcast"),
    WATER("Acqua & Promemoria"),
    TRACKER("Tracker / Contatore"),
    ANTI_REELS("Anti-Reels & Shorts")
}

private fun initialRouteForSection(section: String): IOSSettingsRoute = when (section) {
    "Musica" -> IOSSettingsRoute.MUSIC
    "Partita" -> IOSSettingsRoute.FOOTBALL
    "Luoghi" -> IOSSettingsRoute.LOCATION
    "Meteo" -> IOSSettingsRoute.WEATHER
    "Acqua" -> IOSSettingsRoute.WATER
    "Tracker" -> IOSSettingsRoute.TRACKER
    "Anti-Reels" -> IOSSettingsRoute.ANTI_REELS
    else -> IOSSettingsRoute.ROOT
}

@Composable
fun SettingsSheet(
    initialSection: String,
    onDismiss: () -> Unit
) {
    var route by rememberSaveable(initialSection) {
        mutableStateOf(initialRouteForSection(initialSection))
    }
    var visible by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(Unit) {
        visible = true
    }

    val closeSheet: () -> Unit = {
        scope.launch {
            visible = false
            delay(170L)
            onDismiss()
        }
    }

    BackHandler {
        when (route) {
            IOSSettingsRoute.DIAGNOSTICS -> {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                route = IOSSettingsRoute.SYSTEM
            }
            IOSSettingsRoute.ROOT -> closeSheet()
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                route = IOSSettingsRoute.ROOT
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(170))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LiquidGlassTokens.ModalScrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = closeSheet
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                initialOffsetY = { it / 3 },
                animationSpec = spring(
                    dampingRatio = 0.80f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                targetOffsetY = { it / 3 },
                animationSpec = tween(170)
            ) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 12.dp)
        ) {
            val ambientBackdrop = currentLiquidGlassAmbientBackdrop()
            ProvideLiquidGlassBackdrop(ambientBackdrop) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.93f)
                        .padding(horizontal = 8.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 8.dp),
                    token = LiquidGlassTokens.FrostedSheetGlass,
                    shape = LiquidGlassTokens.FrostedSheetGlass.defaultShape,
                    contentAlignment = Alignment.TopStart
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            IOSNavigationHeader(
                                title = route.title,
                                showBack = route != IOSSettingsRoute.ROOT,
                                onBack = {
                                    route = if (route == IOSSettingsRoute.DIAGNOSTICS) {
                                        IOSSettingsRoute.SYSTEM
                                    } else {
                                        IOSSettingsRoute.ROOT
                                    }
                                },
                                onDone = closeSheet,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(Color.White.copy(alpha = 0.09f))
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clipToBounds()
                        ) {
                            AnimatedContent(
                                targetState = route,
                                transitionSpec = {
                                    val forward = targetState != IOSSettingsRoute.ROOT &&
                                        !(initialState == IOSSettingsRoute.DIAGNOSTICS && targetState == IOSSettingsRoute.SYSTEM)
                                    if (forward) {
                                        (slideInHorizontally { it } + fadeIn(tween(180))) togetherWith
                                            (slideOutHorizontally { -it } + fadeOut(tween(90)))
                                    } else {
                                        (slideInHorizontally { -it } + fadeIn(tween(180))) togetherWith
                                            (slideOutHorizontally { it } + fadeOut(tween(90)))
                                    }
                                },
                                label = "iosSettingsNavigation",
                                modifier = Modifier.fillMaxSize()
                            ) { currentRoute ->
                                val sheetContext = LocalContext.current
                                when (currentRoute) {
                                    IOSSettingsRoute.ROOT -> IOSSettingsRootPage(
                                        onNavigate = { target ->
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            route = target
                                        }
                                    )
                                    IOSSettingsRoute.SYSTEM -> IOSSystemPermissionsPage(
                                        onOpenDiagnostics = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            route = IOSSettingsRoute.DIAGNOSTICS
                                        }
                                    )
                                    IOSSettingsRoute.DIAGNOSTICS -> IOSDiagnosticsPage()
                                    IOSSettingsRoute.MUSIC -> IOSMusicSettingsPage()
                                    IOSSettingsRoute.FOOTBALL -> IOSFootballSettingsPage()
                                    IOSSettingsRoute.LOCATION -> LocationScreen(
                                        modifier = Modifier.fillMaxSize(),
                                        showTopBar = false,
                                        topContentPadding = 12.dp,
                                        onDisableModule = {
                                            ModuleLifecycleManager.setModuleEnabled(sheetContext, "location", false)
                                            route = IOSSettingsRoute.ROOT
                                        }
                                    )
                                    IOSSettingsRoute.WEATHER -> IOSWeatherSettingsPage()
                                    IOSSettingsRoute.WATER -> IOSWaterSettingsPage()
                                    IOSSettingsRoute.TRACKER -> IOSTrackerSettingsPage()
                                    IOSSettingsRoute.ANTI_REELS -> IOSAntiReelsSettingsPage()
                                }
                            }

                            LiquidGlassScrollEdgeFade(
                                backdrop = null,
                                edge = LiquidGlassEdge.Bottom,
                                height = 28.dp,
                                tintColor = Color.Black,
                                maxTintAlpha = 0.28f,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------
// Barra di navigazione superiore stile iOS 26
// ------------------------------------------------------------
@Composable
private fun IOSNavigationHeader(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 10.dp, start = 14.dp, end = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.34f))
        )

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .height(34.dp),
                token = LiquidGlassTokens.ClearGlass,
                shape = CircleShape,
                pressedScale = 0.94f,
                onClick = onDone
            ) {
                Text(
                    text = "Fine",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }

            if (showBack) {
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth()
                        .padding(end = 68.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .liquidPressEffect(
                                pressedScale = 0.94f,
                                onClick = onBack
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "‹ Impostazioni",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF60A5FA),
                            maxLines = 1
                        )
                    }
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Text(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.35).sp,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

// ------------------------------------------------------------
// Pagina Principale Impostazioni (iOS Inset Grouped List)
// ------------------------------------------------------------
@Composable
private fun IOSSettingsRootPage(
    onNavigate: (IOSSettingsRoute) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val player by LyricsPreferences.preferredPlayer.collectAsState()
    val offsetMs by LyricsPreferences.defaultSyncOffsetMs.collectAsState()
    val fps by LyricsPreferences.targetFps.collectAsState()
    val goalSeconds by FootballPreferences.goalHighlightSeconds.collectAsState()
    val persistedWater by WaterPreferences.snapshots.collectAsState()
    val currentWater = persistedWater ?: remember(context) { WaterPreferences(context).snapshot() }
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val automations by DynamicCoreControlStore.automations.collectAsState()
    val antiReelsState by AntiReelsPreferences.state.collectAsState()

    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val readiness = remember(resumeTick) { readSetupReadiness(context) }

    val fpsLabels = remember { LyricsTargetFps.entries.map { it.label } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "root_title") {
            Text(
                text = "Impostazioni",
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.8).sp,
                color = Color.White,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }

        item(key = "root_brand") {
            IOSInsetGroup {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidPressEffect(
                            pressedScale = 0.985f,
                            onClick = { onNavigate(IOSSettingsRoute.SYSTEM) }
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(SettingsBrandBrush),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "DC",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                            color = Color.White
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "DynamicCore",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.3).sp,
                            color = Color.White
                        )
                        Text(
                            text = if (readiness.isReady) {
                                "HyperIsland attiva · Tutti i permessi pronti"
                            } else {
                                "Configurazione incompleta · Tocca per verificare"
                            },
                            fontSize = 12.5.sp,
                            color = if (readiness.isReady) {
                                Color(0xFF86EFAC)
                            } else {
                                Color(0xFFFCD34D)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IOSChevron()
                }
            }
        }

        item(key = "root_modules_nav") {
            IOSSectionColumn(header = "MODULI & FUNZIONI") {
                IOSNavRow(
                    iconBg = SettingsSystemBrush,
                    icon = { IOSGearGlyph() },
                    title = "Sistema & Permessi",
                    value = if (readiness.isReady) "Attivo" else "Richiesto",
                    valueColor = if (readiness.isReady) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { onNavigate(IOSSettingsRoute.SYSTEM) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = SettingsMusicBrush,
                    icon = { Text("♫", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Musica & Testi",
                    value = player.label,
                    onClick = { onNavigate(IOSSettingsRoute.MUSIC) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = SettingsFootballBrush,
                    icon = { Text("⚽", fontSize = 14.sp) },
                    title = "Partita & Live Island",
                    value = "${goalSeconds}s",
                    onClick = { onNavigate(IOSSettingsRoute.FOOTBALL) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = SettingsLocationBrush,
                    icon = { Text("⌖", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Luoghi & Cerchia",
                    value = if (LocationPollingService.isRunning) "Attivo" else "In pausa",
                    onClick = { onNavigate(IOSSettingsRoute.LOCATION) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = SettingsWeatherBrush,
                    icon = { Text("☀", fontSize = 15.sp, color = Color.White) },
                    title = "Meteo & Nowcast",
                    value = if ("weather" in enabledModules) "Attivo" else "Disattivato",
                    valueColor = if ("weather" in enabledModules) Color(0xFF86EFAC) else Color.White.copy(alpha = 0.55f),
                    onClick = { onNavigate(IOSSettingsRoute.WEATHER) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = SettingsWaterBrush,
                    icon = { Text("💧", fontSize = 14.sp) },
                    title = "Acqua",
                    value = if (currentWater.remindersEnabled) "${currentWater.goalMl} ml" else "In pausa",
                    onClick = { onNavigate(IOSSettingsRoute.WATER) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = SettingsTrackerBrush,
                    icon = { Text("✦", fontSize = 14.sp, color = Color.White) },
                    title = "Tracker / Contatore",
                    value = if ("tracker" in enabledModules) "Attivo" else "Disattivato",
                    valueColor = if ("tracker" in enabledModules) Color(0xFF86EFAC) else Color.White.copy(alpha = 0.55f),
                    onClick = { onNavigate(IOSSettingsRoute.TRACKER) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = SettingsAntiReelsBrush,
                    icon = { Text("◉", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Anti-Reels & Shorts",
                    value = when {
                        "anti-reels" !in enabledModules -> "Disattivato"
                        !antiReelsState.isBlockingEnabled -> "Spento"
                        antiReelsState.isPaused -> "Pausa"
                        antiReelsState.isServiceRunning -> "Attivo"
                        else -> "Setup"
                    },
                    valueColor = when {
                        "anti-reels" !in enabledModules -> Color.White.copy(alpha = 0.55f)
                        !antiReelsState.isBlockingEnabled -> Color.White.copy(alpha = 0.55f)
                        antiReelsState.isPaused -> Color(0xFFFCD34D)
                        antiReelsState.isServiceRunning -> Color(0xFF86EFAC)
                        else -> Color(0xFFFCA5A5)
                    },
                    onClick = { onNavigate(IOSSettingsRoute.ANTI_REELS) }
                )
            }
        }

        item(key = "root_display_perf") {
            IOSSectionColumn(
                header = "DISPLAY & PRESTAZIONI",
                footer = "60 FPS bilancia fluidità e batteria; 120 FPS sfrutta il massimo refresh rate del pannello."
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IOSIconBadge(SettingsFpsBrush) {
                            Text("⚡", fontSize = 14.sp, color = Color.White)
                        }
                        Text(
                            text = "Frequenza interfaccia",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Normal,
                            letterSpacing = (-0.2).sp,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = fps.label,
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.55f)
                        )
                    }

                    LiquidGlassSegmentedControl(
                        options = fpsLabels,
                        selectedIndex = LyricsTargetFps.entries.indexOf(fps).coerceAtLeast(0),
                        onSelect = { idx ->
                            val chosen = LyricsTargetFps.entries[idx]
                            LyricsPreferences.setTargetFps(context, chosen)
                            FootballPreferences.setTargetFps(
                                context,
                                FootballTargetFps.fromFps(chosen.fps)
                            )
                        }
                    )
                }

                IOSInsetDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IOSIconBadge(SettingsSyncBrush) {
                            Text("≡", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                        Text(
                            text = "Anticipo / ritardo testi",
                            fontSize = 15.5.sp,
                            letterSpacing = (-0.2).sp,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        val sign = if (offsetMs >= 0L) "+" else ""
                        Text(
                            text = String.format(Locale.US, "%s%.2fs", sign, offsetMs / 1000f),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF60A5FA)
                        )
                    }

                    LiquidGlassSlider(
                        value = offsetMs.toFloat() / 1000f,
                        valueRange = -5f..5f,
                        activeTrackColor = Color(0xFF60A5FA),
                        onValueChange = { value ->
                            val snapped = (value * 100f).roundToInt() * 10L
                            LyricsPreferences.setDefaultSyncOffsetMs(context, snapped)
                            LyricsPlaybackStore.syncOffsetMs.value = snapped
                        }
                    )

                    LyricsOffsetStepperRow(
                        offsetMs = offsetMs,
                        onAdjust = { deltaMs ->
                            val next = (offsetMs + deltaMs).coerceIn(-5000L, 5000L)
                            LyricsPreferences.setDefaultSyncOffsetMs(context, next)
                            LyricsPlaybackStore.syncOffsetMs.value = next
                        }
                    )
                }
            }
        }


        item(key = "root_active_modules") {
            IOSSectionColumn(
                header = "MODULI ATTIVI",
                footer = "I moduli disattivati vengono nascosti dalla barra inferiore, dall'Hub e dal ciclo ⇄ e arrestano i relativi servizi."
            ) {
                SettingsRootModuleEntries.forEachIndexed { index, (moduleId, label, badge) ->
                    if (index > 0) IOSInsetDivider()
                    IOSSwitchRow(
                        iconBg = badge.first,
                        icon = { Text(badge.second, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                        title = label,
                        subtitle = if (moduleId in enabledModules) "Modulo attivo" else "Disattivato",
                        checked = moduleId in enabledModules,
                        onCheckedChange = { checked ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ModuleLifecycleManager.setModuleEnabled(context, moduleId, checked)
                        }
                    )
                }
            }
        }

        item(key = "root_automations") {
            IOSSectionColumn(
                header = "AUTOMAZIONI SMART",
                footer = "Sinergia automatica tra moduli a costo zero in background."
            ) {
                IOSSwitchRow(
                    iconBg = SettingsAutoMatchBrush,
                    icon = { Text("⏸", fontSize = 14.sp, color = Color.White) },
                    title = "Pausa Acqua durante partita live",
                    subtitle = "Posticipa i promemoria Acqua mentre segui un match",
                    checked = automations.pauseWaterDuringLiveMatch,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DynamicCoreControlStore.setPauseWaterDuringLiveMatch(context, checked)
                    }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = SettingsAutoHomeBrush,
                    icon = { Text("⌂", fontSize = 15.sp, color = Color.White) },
                    title = "Modalità discreta fuori casa",
                    subtitle = "Silenzia e dirada i promemoria se sei fuori da \"Casa\"",
                    checked = automations.quietWaterOutsideHome,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DynamicCoreControlStore.setQuietWaterOutsideHome(context, checked)
                    }
                )
            }
        }
    }
}

// ------------------------------------------------------------
// Sottopagina 1: Sistema & Permessi + Backup & Diagnostica
// ------------------------------------------------------------
@Composable
private fun IOSSystemPermissionsPage(
    onOpenDiagnostics: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupError by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val json = DynamicCoreBackupManager.exportJson(context)
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Impossibile aprire il file di destinazione")
            }.onSuccess {
                backupError = false
                backupStatus = "Backup esportato con successo ✓"
            }.onFailure { err ->
                backupError = true
                backupStatus = err.message ?: "Errore durante l'esportazione"
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Impossibile leggere il file selezionato")
                DynamicCoreBackupManager.importJson(context, raw)
            }.onSuccess {
                backupError = false
                backupStatus = "Backup importato e applicato ✓"
            }.onFailure { err ->
                backupError = true
                backupStatus = err.message ?: "File di backup non valido"
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val readiness = remember(resumeTick) { readSetupReadiness(context) }
    val serviceConnected by BitChordListenerService.isServiceConnected.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "sys_permissions") {
            IOSSectionColumn(
                header = "AUTORIZZAZIONI RICHIESTE",
                footer = "Per evitare chiusure in background su HyperOS, imposta Risparmio energetico su \"Nessuna restrizione\" in Info App."
            ) {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFFF453A), Color(0xFFDC2626))),
                    icon = { Text("●", fontSize = 13.sp, color = Color.White) },
                    title = "Notifiche & Live Island",
                    value = if (readiness.notificationsGranted) "Attivo" else "Consenti",
                    valueColor = if (readiness.notificationsGranted) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { openAppNotificationSettings(context) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0A84FF), Color(0xFF2563EB))),
                    icon = { Text("♫", fontSize = 14.sp, color = Color.White) },
                    title = "Accesso alle notifiche",
                    value = if (readiness.notificationListenerEnabled) "Attivo" else "Attiva",
                    valueColor = if (readiness.notificationListenerEnabled) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { openNotificationListenerSettings(context) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFFF9F0A), Color(0xFFD97706))),
                    icon = { Text("⚡", fontSize = 14.sp, color = Color.White) },
                    title = "Batteria & Impostazioni limitate",
                    value = if (readiness.batteryUnrestricted) "Senza restrizioni" else "Apri Info App",
                    valueColor = if (readiness.batteryUnrestricted) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { openAppInfoSettings(context) }
                )
            }
        }

        item(key = "sys_bg_service") {
            IOSSectionColumn(header = "SERVIZIO IN BACKGROUND") {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF5E5CE6), Color(0xFF4F46E5))),
                    icon = { Text("↻", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = if (serviceConnected) "Riaggancia pillola musica" else "Forza avvio servizio",
                    value = if (serviceConnected) "Connesso" else "Scollegato",
                    valueColor = if (serviceConnected) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = {
                        if (serviceConnected) {
                            BitChordListenerService.ensureConnected(context, forceRepublish = true)
                        } else {
                            BitChordListenerService.forceHardRebind(context)
                        }
                    }
                )
            }
        }

        item(key = "sys_backup") {
            IOSSectionColumn(
                header = "BACKUP LOCALE (JSON)",
                footer = "Esporta o ripristina moduli attivi, serie e impostazioni Acqua, luoghi/geofence, offset globali/per-brano e automazioni smart."
            ) {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))),
                    icon = { Text("↑", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Esporta backup (JSON)",
                    value = "Salva",
                    valueColor = Color(0xFF60A5FA),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        exportLauncher.launch("dynamiccore_backup_$stamp.json")
                    }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF059669))),
                    icon = { Text("↓", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Importa backup (JSON)",
                    value = "Ripristina",
                    valueColor = Color(0xFF86EFAC),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )
                backupStatus?.let { status ->
                    IOSInsetDivider()
                    Text(
                        text = status,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (backupError) Color(0xFFFCA5A5) else Color(0xFF86EFAC),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        }

        item(key = "sys_tools") {
            IOSSectionColumn(
                header = "STRUMENTI SISTEMA",
                footer = "Mostra servizi attivi, conteggio wake-up nelle ultime 24h e FPS in tempo reale senza overhead extra."
            ) {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFF6366F1))),
                    icon = { Text("◎", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Diagnostica",
                    value = "Apri",
                    valueColor = Color(0xFFA5B4FC),
                    onClick = onOpenDiagnostics
                )
            }
        }
    }
}

@Composable
private fun IOSDiagnosticsPage() {
    val context = LocalContext.current
    val targetFps by LyricsPreferences.targetFps.collectAsState()
    val (appFps, displayHz) = rememberFrameRateTelemetry(targetFps)
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val wakeups24h by DynamicCoreControlStore.wakeups24h.collectAsState()
    val liveMatchActive by DynamicCoreControlStore.liveMatchActive.collectAsState()
    val outsideHomeGeofence by DynamicCoreControlStore.outsideHomeGeofence.collectAsState()
    val musicConnected by BitChordListenerService.isServiceConnected.collectAsState()
    val waterSnapshot by WaterPreferences.snapshots.collectAsState()
    val islandEvents by com.dynamiccore.core.HyperIslandNotificationRouter.recentEvents.collectAsState()
    val currentWater = waterSnapshot ?: remember(context) { WaterPreferences(context).snapshot() }

    LaunchedEffect(Unit) {
        DynamicCoreControlStore.refreshWakeups24h(context)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "diag_display") {
            IOSSectionColumn(header = "PRESTAZIONI DISPLAY") {
                IOSStatRow(
                    label = "FPS correnti",
                    value = if (appFps > 0) "$appFps FPS" else "Misurazione...",
                    valueColor = Color(0xFF86EFAC)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Target FPS attivo",
                    value = targetFps.label,
                    valueColor = Color(0xFF60A5FA)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Refresh pannello",
                    value = if (displayHz > 0) "$displayHz Hz" else "N/D"
                )
            }
        }

        item(key = "diag_services") {
            IOSSectionColumn(header = "SERVIZI & MODULI ATTIVI") {
                IOSStatRow(
                    label = "Musica (Listener)",
                    value = when {
                        "lyrics" !in enabledModules -> "Disattivato"
                        musicConnected -> "Attivo"
                        else -> "In attesa"
                    },
                    valueColor = when {
                        "lyrics" !in enabledModules -> Color(0xFFFCA5A5)
                        musicConnected -> Color(0xFF86EFAC)
                        else -> Color(0xFFFCD34D)
                    }
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Partita (Foreground)",
                    value = when {
                        "football" !in enabledModules -> "Disattivato"
                        MatchIslandForegroundService.isRunning -> "Attivo"
                        else -> "In pausa"
                    },
                    valueColor = when {
                        "football" !in enabledModules -> Color(0xFFFCA5A5)
                        MatchIslandForegroundService.isRunning -> Color(0xFF86EFAC)
                        else -> Color.White.copy(alpha = 0.65f)
                    }
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Luoghi (Polling)",
                    value = when {
                        "location" !in enabledModules -> "Disattivato"
                        LocationPollingService.isRunning -> "Attivo"
                        else -> "In pausa"
                    },
                    valueColor = when {
                        "location" !in enabledModules -> Color(0xFFFCA5A5)
                        LocationPollingService.isRunning -> Color(0xFF86EFAC)
                        else -> Color.White.copy(alpha = 0.65f)
                    }
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Acqua (WorkManager)",
                    value = when {
                        "water" !in enabledModules -> "Disattivato"
                        currentWater.remindersEnabled -> "Schedulato"
                        else -> "In pausa"
                    },
                    valueColor = when {
                        "water" !in enabledModules -> Color(0xFFFCA5A5)
                        currentWater.remindersEnabled -> Color(0xFF86EFAC)
                        else -> Color.White.copy(alpha = 0.65f)
                    }
                )
                IOSInsetDivider(startPadding = 16.dp)
                val antiReelsDiagState by AntiReelsPreferences.state.collectAsState()
                IOSStatRow(
                    label = "Anti-Reels (Accessibilità)",
                    value = when {
                        "anti-reels" !in enabledModules -> "Disattivato"
                        antiReelsDiagState.isServiceRunning -> "Attivo"
                        else -> "Accessibilità off"
                    },
                    valueColor = when {
                        "anti-reels" !in enabledModules -> Color(0xFFFCA5A5)
                        antiReelsDiagState.isServiceRunning -> Color(0xFF86EFAC)
                        else -> Color(0xFFFCD34D)
                    }
                )
            }
        }

        item(key = "diag_wakeups") {
            IOSSectionColumn(
                header = "WAKE-UP / POLLING (ULTIME 24H)",
                footer = "Contatori incrementati solo sugli eventi reali dei moduli, senza job aggiuntivi in background."
            ) {
                IOSStatRow("Musica (cambi brano / sync)", "${wakeups24h["lyrics"] ?: 0}")
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow("Partita (sync / scoreboard)", "${wakeups24h["football"] ?: 0}")
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow("Luoghi (poll Life360)", "${wakeups24h["location"] ?: 0}")
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow("Acqua (promemoria worker)", "${wakeups24h["water"] ?: 0}")
            }
        }

        item(key = "diag_automations") {
            IOSSectionColumn(header = "SEGNALI AUTOMAZIONI SMART") {
                IOSStatRow(
                    label = "Partita live attiva",
                    value = if (liveMatchActive) "Sì" else "No",
                    valueColor = if (liveMatchActive) Color(0xFF86EFAC) else Color.White.copy(alpha = 0.65f)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Geofence \"Casa\"",
                    value = when (outsideHomeGeofence) {
                        true -> "Fuori casa"
                        false -> "In casa"
                        null -> "Non configurato"
                    },
                    valueColor = when (outsideHomeGeofence) {
                        true -> Color(0xFFFCD34D)
                        false -> Color(0xFF86EFAC)
                        null -> Color.White.copy(alpha = 0.55f)
                    }
                )
            }
        }

        item(key = "diag_pill7901") {
            IOSPill7901DiagnosticsSection(defaultExpanded = true)
        }

        item(key = "diag_events_log") {
            val diagContext = LocalContext.current
            IOSSectionColumn(header = "LOG EVENTI PILLOLA (ULTIMI 15)") {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF6366F1))),
                    icon = { Text("⧉", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Copia Log Pillola",
                    value = "Diagnostica",
                    valueColor = Color(0xFF7DD3FC),
                    onClick = {
                        val cm = diagContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        val dump = com.dynamiccore.core.PillDiagnosticLog.dump().ifBlank { "Nessun evento registrato" }
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("PillDiagnosticLog", dump))
                        android.widget.Toast.makeText(diagContext, "Log pillola copiato", android.widget.Toast.LENGTH_SHORT).show()
                    }
                )
                IOSInsetDivider()
                if (islandEvents.isEmpty()) {
                    Text(
                        text = "Nessun evento registrato",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        islandEvents.forEach { line ->
                            Text(
                                text = line,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IOSStatRow(
    label: String,
    value: String,
    valueColor: Color = Color.White.copy(alpha = 0.80f)
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            color = Color.White,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

@Composable
private fun IOSSwitchRow(
    iconBg: Brush,
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IOSIconBadge(iconBg, icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                color = Color.White
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.56f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        LiquidGlassSwitch(
            checked = checked,
            checkedTrackColor = SettingsSwitchChecked,
            uncheckedTrackColor = SettingsSwitchUnchecked,
            onCheckedChange = onCheckedChange
        )
    }
}

// ------------------------------------------------------------
// Sottopagina 2: Musica & Testi (Checklist iOS + Slider)
// ------------------------------------------------------------
@Composable
private fun IOSMusicSettingsPage() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(context) { LyricsPreferences.init(context) }
    val player by LyricsPreferences.preferredPlayer.collectAsState()
    val offsetMs by LyricsPreferences.defaultSyncOffsetMs.collectAsState()
    val showAudioQuality by LyricsPreferences.showAudioQualityOnPill.collectAsState()
    val showLyrics by LyricsPreferences.showLyricsOnPill.collectAsState()
    val pillBlurIntensity by LyricsPreferences.pillBlurIntensity.collectAsState()
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "music_pill_content") {
            IOSSectionColumn(
                header = "CONTENUTI SULLA PILLOLA",
                footer = "Le modifiche vengono sincronizzate con il player attivo."
            ) {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))),
                    icon = { Text("♫", fontSize = 14.sp, color = Color.White) },
                    title = "Mostra qualità audio",
                    subtitle = "Visualizza codec e bitrate quando disponibili",
                    checked = showAudioQuality,
                    onCheckedChange = {
                        LyricsPreferences.setShowAudioQualityOnPill(context, it)
                        BitChordListenerService.ensureConnected(context, forceRepublish = true)
                    }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFF6366F1))),
                    icon = { Text("≡", fontSize = 15.sp, color = Color.White) },
                    title = "Mostra testi sincronizzati",
                    subtitle = "Nascondi o mostra le righe del testo sulla pillola",
                    checked = showLyrics,
                    onCheckedChange = {
                        LyricsPreferences.setShowLyricsOnPill(context, it)
                        BitChordListenerService.ensureConnected(context, forceRepublish = true)
                    }
                )
                IOSInsetDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sfocatura strofe (prev/next)",
                                fontSize = 15.5.sp,
                                letterSpacing = (-0.2).sp,
                                color = Color.White
                            )
                            Text(
                                text = "0% = testo nitido senza blur · 100% = standard",
                                fontSize = 12.5.sp,
                                color = Color(0xFF94A3B8)
                            )
                        }
                        Text(
                            text = if (pillBlurIntensity == 0) "Off" else "$pillBlurIntensity%",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF60A5FA)
                        )
                    }
                    Slider(
                        value = pillBlurIntensity.toFloat(),
                        onValueChange = { raw ->
                            val snapped = ((raw / 10f).roundToInt() * 10).coerceIn(0, 150)
                            LyricsPreferences.setPillBlurIntensity(context, snapped)
                        },
                        onValueChangeFinished = {
                            BitChordListenerService.ensureConnected(context, forceRepublish = true)
                        },
                        valueRange = 0f..150f,
                        steps = 14,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFF60A5FA),
                            inactiveTrackColor = Color(0x33FFFFFF)
                        )
                    )
                }
            }
        }

        item(key = "music_module") {
            IOSSectionColumn(
                header = "MODULO MUSICA & TESTI",
                footer = "Il player selezionato viene usato quando apri la pillola musicale."
            ) {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFFF375F), Color(0xFFEC4899))),
                    icon = { Text("♫", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Abilita Musica & Testi",
                    subtitle = if ("lyrics" in enabledModules) "Attivo in Hub e pillola" else "Disattivato",
                    checked = "lyrics" in enabledModules,
                    onCheckedChange = { enabled ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ModuleLifecycleManager.setModuleEnabled(context, "lyrics", enabled)
                    }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))),
                    icon = { Text("↻", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Risincronizza player e pillola",
                    value = "Aggiorna",
                    valueColor = Color(0xFF60A5FA),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        BitChordListenerService.ensureConnected(context, forceRepublish = true)
                    }
                )
            }
        }

        item(key = "music_pill_duration") { IOSPillDurationSection(moduleId = "lyrics") }

        item(key = "music_player") {
            IOSSectionColumn(
                header = "PLAYER PREDEFINITO",
                footer = "Automatico controlla l'ultima app musicale avviata senza aprire player esterni."
            ) {
                PreferredPlayer.entries.forEachIndexed { index, option ->
                    if (index > 0) {
                        IOSInsetDivider(startPadding = 16.dp)
                    }
                    IOSCheckmarkRow(
                        title = option.label,
                        checked = player == option,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            LyricsPreferences.setPreferredPlayer(context, option)
                        }
                    )
                }
            }
        }

        item(key = "music_sync") {
            IOSSectionColumn(
                header = "SINCRONIZZAZIONE TESTI",
                footer = "Valori positivi anticipano il testo rispetto all'audio."
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Offset globale",
                            fontSize = 15.5.sp,
                            color = Color.White
                        )
                        val sign = if (offsetMs >= 0L) "+" else ""
                        Text(
                            text = String.format(Locale.US, "%s%.2f s", sign, offsetMs / 1000f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF60A5FA)
                        )
                    }

                    LiquidGlassSlider(
                        value = offsetMs.toFloat() / 1000f,
                        valueRange = -5f..5f,
                        activeTrackColor = Color(0xFF60A5FA),
                        onValueChange = { value ->
                            val snapped = (value * 100f).roundToInt() * 10L
                            LyricsPreferences.setDefaultSyncOffsetMs(context, snapped)
                            LyricsPlaybackStore.syncOffsetMs.value = snapped
                        }
                    )

                    LyricsOffsetStepperRow(
                        offsetMs = offsetMs,
                        onAdjust = { deltaMs ->
                            val next = (offsetMs + deltaMs).coerceIn(-5000L, 5000L)
                            LyricsPreferences.setDefaultSyncOffsetMs(context, next)
                            LyricsPlaybackStore.syncOffsetMs.value = next
                        }
                    )
                }

                if (offsetMs != LyricsPreferences.FACTORY_DEFAULT_OFFSET_MS) {
                    IOSInsetDivider(startPadding = 16.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val def = LyricsPreferences.FACTORY_DEFAULT_OFFSET_MS
                                LyricsPreferences.setDefaultSyncOffsetMs(context, def)
                                LyricsPlaybackStore.syncOffsetMs.value = def
                            }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Ripristina valore predefinito (+0.60s)",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF60A5FA)
                        )
                    }
                }
            }
        }

        item(key = "music_pill7901_diag") {
            IOSPill7901DiagnosticsSection(defaultExpanded = false)
        }
    }
}

private val SettingsHyperOs3CompatOptions = HyperOs3CompatMode.entries.map { it.label }

@Composable
private fun IOSPill7901DiagnosticsSection(
    defaultExpanded: Boolean = false
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var expanded by rememberSaveable { mutableStateOf(defaultExpanded) }
    var showLyricsDiagnosticsSheet by rememberSaveable { mutableStateOf(false) }
    val diag by Pill7901Diagnostics.state.collectAsState()
    val hyperOs3CompatMode by LyricsPreferences.pillHyperOs3CompatMode.collectAsState()
    var nowElapsedMs by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }

    LaunchedEffect(context) {
        LyricsPreferences.isHyperOs3CompatActive(context)
    }

    LaunchedEffect(expanded) {
        while (expanded) {
            val now = android.os.SystemClock.elapsedRealtime()
            Pill7901Diagnostics.refreshRollingWindow(now)
            nowElapsedMs = now
            delay(1000L)
        }
    }

    val reinflateAgeText = remember(diag.lastCleanReinflateElapsedMs, diag.cleanReinflateCount, diag.lastReinflateReason, nowElapsedMs) {
        if (diag.lastCleanReinflateElapsedMs <= 0L) {
            "In attesa primo post"
        } else {
            val ageSec = ((nowElapsedMs - diag.lastCleanReinflateElapsedMs).coerceAtLeast(0L)) / 1000L
            val ageFormatted = when {
                ageSec < 60L -> "${ageSec}s fa"
                ageSec < 3600L -> "${ageSec / 60L}m ${ageSec % 60L}s fa"
                else -> "${ageSec / 3600L}h ${(ageSec % 3600L) / 60L}m fa"
            }
            "$ageFormatted (#${diag.cleanReinflateCount} · ${diag.lastReinflateReason})"
        }
    }

    IOSSectionColumn(
        header = "DIAGNOSTICA PILLOLA 7901",
        footer = if (expanded) {
            "Telemetria in-memory a costo zero su disco. Usa \"Forza Re-inflate 7901\" per ricreare ViewFlipper e animazioni su HyperOS 3/4."
        } else {
            null
        }
    ) {
        IOSNavRow(
            iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF6366F1))),
            icon = { Text("⚙", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
            title = "Diagnostica Pillola 7901",
            value = if (expanded) "Nascondi" else "Mostra",
            valueColor = Color(0xFF7DD3FC),
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                expanded = !expanded
            }
        )
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Notify ultimi 60s",
                    value = "${diag.notifyCountLastMin} / min",
                    valueColor = Color(0xFF86EFAC)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Skipped da cooldown",
                    value = "${diag.skippedByCooldownCount}",
                    valueColor = Color.White.copy(alpha = 0.85f)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Ultimo re-inflate",
                    value = reinflateAgeText,
                    valueColor = Color(0xFF7DD3FC)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "MonotonicTrackLatch",
                    value = "${diag.highWaterMarkMs} ms · riga ${diag.lastRenderedLineIndex}",
                    valueColor = Color(0xFFFCD34D)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Modalità brano",
                    value = diag.syncMode.label,
                    valueColor = when (diag.syncMode) {
                        LyricsSyncMode.WORD_SYNCED -> Color(0xFF86EFAC)
                        LyricsSyncMode.LINE_SYNCED -> Color(0xFF60A5FA)
                        LyricsSyncMode.NONE -> Color.White.copy(alpha = 0.55f)
                    }
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Vinile (canSpinDisc)",
                    value = if (diag.canSpinDisc) "ON (child 1)" else "OFF (child 0)",
                    valueColor = if (diag.canSpinDisc) Color(0xFF86EFAC) else Color(0xFFFCD34D)
                )
                IOSInsetDivider(startPadding = 16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Compatibilità HyperOS 3",
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                        Text(
                            text = diag.hyperOs3CompatStatusLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (diag.hyperOs3CompatActive) Color(0xFF86EFAC) else Color(0xFF94A3B8)
                        )
                    }
                    LiquidGlassSegmentedControl(
                        options = SettingsHyperOs3CompatOptions,
                        selectedIndex = HyperOs3CompatMode.entries.indexOf(hyperOs3CompatMode).coerceAtLeast(0),
                        onSelect = { idx ->
                            val chosen = HyperOs3CompatMode.entries[idx]
                            if (chosen != hyperOs3CompatMode) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                LyricsPreferences.setPillHyperOs3CompatMode(context, chosen)
                                BitChordListenerService.forceCleanReinflate7901(
                                    context = context,
                                    reason = "compat_${chosen.id}"
                                )
                            }
                        }
                    )
                }
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF6366F1))),
                    icon = { Text("◎", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Diagnostica Live Testi & AA",
                    value = "Apri",
                    valueColor = Color(0xFF7DD3FC),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showLyricsDiagnosticsSheet = true
                    }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFF43F5E), Color(0xFFEC4899))),
                    icon = { Text("↻", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Forza Re-inflate 7901",
                    value = "Esegui",
                    valueColor = Color(0xFFFDA4AF),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        BitChordListenerService.forceCleanReinflate7901(context)
                        android.widget.Toast.makeText(
                            context,
                            "Re-inflate pulito 7901 richiesto",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }
        }
    }

    if (showLyricsDiagnosticsSheet) {
        LyricsDiagnosticsSheet(onDismiss = { showLyricsDiagnosticsSheet = false })
    }
}

// ------------------------------------------------------------
// Sottopagina 3: Partita & Live Island
// ------------------------------------------------------------
@Composable
private fun IOSFootballSettingsPage() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val goalSeconds by FootballPreferences.goalHighlightSeconds.collectAsState()
    val silenceDuplicate by FootballPreferences.silenceDuplicate.collectAsState()
    val refreshSeconds by FootballPreferences.scoreboardRefreshSeconds.collectAsState()
    val rawLogs by MatchStateRepository.rawLogs.collectAsState()
    var selectedTestClubIndex by rememberSaveable { mutableIntStateOf(0) }
    val testClubPresets = remember {
        listOf(
            "Barça" to SimulatorConfig(
                homeTeam = "Barcellona",
                awayTeam = "Real Madrid",
                competitionName = "La Liga",
                matchdayOrRound = "Giornata 26",
                homeRank = 1,
                awayRank = 2
            ),
            "Real" to SimulatorConfig(
                homeTeam = "Real Madrid",
                awayTeam = "Barcellona",
                competitionName = "La Liga",
                matchdayOrRound = "Giornata 26",
                homeRank = 1,
                awayRank = 2
            ),
            "Roma" to SimulatorConfig(
                homeTeam = "Roma",
                awayTeam = "Lazio",
                competitionName = "Serie A",
                matchdayOrRound = "Giornata 28",
                homeRank = 4,
                awayRank = 6
            ),
            "Lazio" to SimulatorConfig(
                homeTeam = "Lazio",
                awayTeam = "Barcellona",
                competitionName = "Champions League",
                matchdayOrRound = "Ottavi",
                homeRank = null,
                awayRank = null
            )
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "football_module") {
            IOSSectionColumn(header = "MODULO PARTITA & LIVE ISLAND") {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF059669))),
                    icon = { Text("⚽", fontSize = 14.sp, color = Color.White) },
                    title = "Abilita Partita & Live Island",
                    subtitle = if ("football" in enabledModules) "Attivo in Hub e pillola" else "Disattivato",
                    checked = "football" in enabledModules,
                    onCheckedChange = { enabled ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ModuleLifecycleManager.setModuleEnabled(context, "football", enabled)
                    }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFF97316), Color(0xFFDC2626))),
                    icon = { Text("!", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Silenzia notifiche duplicate",
                    subtitle = "Evita avvisi ripetuti per lo stesso evento",
                    checked = silenceDuplicate,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        FootballPreferences.setSilenceDuplicate(context, it)
                    }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))),
                    icon = { Text("↻", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Aggiorna dati partita",
                    value = "Aggiorna",
                    valueColor = Color(0xFF60A5FA),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        MatchIslandForegroundService.refreshScoreboardNow(context)
                    }
                )
                IOSInsetDivider()
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Reattività aggiornamento", fontSize = 15.sp, color = Color.White)
                        Text("$refreshSeconds s", fontSize = 14.sp, color = Color(0xFF86EFAC))
                    }
                    LiquidGlassSegmentedControl(
                        options = FootballPreferences.SCOREBOARD_REFRESH_OPTIONS_SECONDS.map { "${it}s" },
                        selectedIndex = FootballPreferences.SCOREBOARD_REFRESH_OPTIONS_SECONDS
                            .indexOf(refreshSeconds).coerceAtLeast(0),
                        onSelect = { index ->
                            val seconds = FootballPreferences.SCOREBOARD_REFRESH_OPTIONS_SECONDS[index]
                            FootballPreferences.setScoreboardRefreshSeconds(context, seconds)
                            MatchIslandForegroundService.refreshScoreboardNow(context)
                        }
                    )
                }
            }
        }

        item(key = "football_pill_duration") { IOSPillDurationSection(moduleId = "football") }

        item(key = "football_goal_alert") {
            IOSSectionColumn(
                header = "AVVISI GOAL HYPERISLAND",
                footer = "Tempo di permanenza dell'animazione goal nella pillola prima di tornare al risultato."
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Durata evidenza goal",
                            fontSize = 15.5.sp,
                            color = Color.White
                        )
                        Text(
                            text = "${goalSeconds}s",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF34C759)
                        )
                    }
                    LiquidGlassSlider(
                        value = goalSeconds.toFloat(),
                        valueRange = FootballPreferences.MIN_GOAL_HIGHLIGHT_SECONDS.toFloat()..
                            FootballPreferences.MAX_GOAL_HIGHLIGHT_SECONDS.toFloat(),
                        activeTrackColor = Color(0xFF34C759),
                        onValueChange = { value ->
                            FootballPreferences.setGoalHighlightSeconds(context, value.roundToInt())
                        }
                    )
                }
            }
        }

        item(key = "football_goal_test") {
            IOSSectionColumn(
                header = "TEST ANIMAZIONE GOL (BROADCAST PRO)",
                footer = "Simula subito un gol reale su HyperIsland (~4.8s) con il club selezionato e rientra automaticamente alla card partita."
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Club con artwork goal_art_*",
                        fontSize = 13.5.sp,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                    LiquidGlassSegmentedControl(
                        options = testClubPresets.map { it.first },
                        selectedIndex = selectedTestClubIndex.coerceIn(0, testClubPresets.lastIndex),
                        onSelect = { index ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedTestClubIndex = index
                        }
                    )
                }
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFEF4444))),
                    icon = { Text("⚽", fontSize = 14.sp, color = Color.White) },
                    title = "Test Animazione Gol (HyperIsland)",
                    value = "Avvia",
                    valueColor = Color(0xFFFDE047),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val preset = testClubPresets[selectedTestClubIndex.coerceIn(0, testClubPresets.lastIndex)]
                        MatchSimulator.simulateGoalTestAnimation(context, scope, preset.second)
                    }
                )
            }
        }

        item(key = "football_raw_logs") {
            IOSSectionColumn(header = "LOG NOTIFICHE DIRETTA / FLASHSCORE") {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFF991B1B))),
                    icon = { Text("⌫", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Pulisci log",
                    value = "${rawLogs.size} eventi",
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        MatchStateRepository.clearRawNotificationLogs()
                    }
                )
                IOSInsetDivider()
                if (rawLogs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp)
                    ) {
                        Text(
                            text = "Nessun evento registrato.",
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.55f)
                        )
                    }
                } else {
                    val shownLogs = rawLogs.take(20)
                    shownLogs.forEachIndexed { index, entry ->
                        if (index > 0) {
                            IOSInsetDivider(startPadding = 16.dp)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = entry.title.ifBlank { entry.packageName },
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = DateFormat.getTimeInstance().format(Date(entry.timestampMs)),
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.48f)
                                )
                            }
                            Text(
                                text = entry.parseOutcome,
                                fontSize = 12.5.sp,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------
// Sottopagina 4: Acqua & Promemoria
// ------------------------------------------------------------
@Composable
private fun IOSWeatherSettingsPage() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val weatherEnabled = "weather" in enabledModules
    val weatherState by com.dynamiccore.weather.data.weather.WeatherRepository.state.collectAsState()
    val isLoading by com.dynamiccore.weather.data.weather.WeatherRepository.isLoading.collectAsState()
    val weatherError by com.dynamiccore.weather.data.weather.WeatherRepository.error.collectAsState()
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(
            com.dynamiccore.weather.data.weather.WeatherLocationProvider.PREFS_NAME,
            android.content.Context.MODE_PRIVATE
        )
    }
    var rainAlertEnabled by remember {
        mutableStateOf(
            prefs.getBoolean(
                com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_RAIN_ALERT_ENABLED,
                true
            )
        )
    }
    var useGpsLocation by remember {
        mutableStateOf(
            prefs.getBoolean(com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_USE_GPS, true)
        )
    }
    var hasLocationPermission by remember {
        mutableStateOf(com.dynamiccore.weather.data.weather.WeatherLocationProvider.hasLocationPermission(context))
    }
    var weatherModel by remember {
        mutableStateOf(
            prefs.getString(
                com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_MODEL,
                com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODEL_BEST_MATCH
            ) ?: com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODEL_BEST_MATCH
        )
    }
    var detailMode by remember {
        mutableStateOf(
            prefs.getString(
                com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_DETAIL_MODE,
                com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODE_AUTO_NEIGHBORHOOD
            ) ?: com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODE_AUTO_NEIGHBORHOOD
        )
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        hasLocationPermission = permissions.values.any { it }
        if (weatherEnabled) {
            scope.launch {
                com.dynamiccore.weather.data.weather.WeatherRepository.refresh(context, force = true)
            }
        }
    }

    LaunchedEffect(useGpsLocation, hasLocationPermission) {
        if (useGpsLocation && !hasLocationPermission) {
            locationPermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.ACCESS_COARSE_LOCATION,
                    android.Manifest.permission.ACCESS_FINE_LOCATION
                )
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "weather_module") {
            IOSSectionColumn(
                header = "MODULO METEO & NOWCAST",
                footer = "Il modulo abilitato resta disponibile nell'Hub e nella HyperIsland."
            ) {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF06B6D4), Color(0xFFF59E0B))),
                    icon = { Text("☀", fontSize = 14.sp, color = Color.White) },
                    title = "Abilita Meteo & Nowcast",
                    subtitle = if (weatherEnabled) "Attivo in Hub e pillola" else "Disattivato",
                    checked = weatherEnabled,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ModuleLifecycleManager.setModuleEnabled(context, "weather", checked)
                    }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))),
                    icon = { Text("↻", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Aggiornamento manuale",
                    value = if (isLoading) "In corso…" else "Aggiorna ora",
                    valueColor = Color(0xFF60A5FA),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { com.dynamiccore.weather.data.weather.WeatherRepository.refresh(context, force = true) }
                    }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF6366F1))),
                    icon = { Text("◉", fontSize = 14.sp, color = Color.White) },
                    title = "Mostra su pillola",
                    value = "Sincronizza",
                    valueColor = Color(0xFF60A5FA),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val cached = com.dynamiccore.weather.data.weather.WeatherRepository.state.value
                        if (cached == null) {
                            scope.launch {
                                val refreshed = com.dynamiccore.weather.data.weather.WeatherRepository.refresh(context)
                                if (refreshed != null) {
                                    com.dynamiccore.weather.ui.weather.WeatherIslandNotifier(context).publishWeather(refreshed)
                                    com.dynamiccore.core.HyperIslandNotificationRouter.shared.switchToModule("weather")
                                }
                            }
                        } else {
                            com.dynamiccore.weather.ui.weather.WeatherIslandNotifier(context).publishWeather(cached)
                            com.dynamiccore.core.HyperIslandNotificationRouter.shared.switchToModule("weather")
                        }
                    }
                )
                weatherError?.takeIf(String::isNotBlank)?.let { error ->
                    Text(
                        text = error,
                        fontSize = 12.5.sp,
                        color = Color(0xFFFCA5A5),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        item(key = "weather_pill_duration") { IOSPillDurationSection(moduleId = "weather") }

        item(key = "weather_location_nowcast") {
            IOSSectionColumn(
                header = "LOCALITÀ & NOWCAST",
                footer = "Usa la posizione GPS o di rete quando concessa, con cache locale e fallback su Roma solo se non c'è alcun rilevamento disponibile."
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Modello Open-Meteo",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = if (weatherModel == com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODEL_ITALIA_METEO) {
                            "ItaliaMeteo ICON-2i · fallback automatico"
                        } else {
                            "Automatico (Best Match)"
                        },
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.58f)
                    )
                    LiquidGlassSegmentedControl(
                        options = listOf("Automatico", "ItaliaMeteo"),
                        selectedIndex = if (
                            weatherModel == com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODEL_ITALIA_METEO
                        ) 1 else 0,
                        onSelect = { index ->
                            val nextModel = if (index == 1) {
                                com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODEL_ITALIA_METEO
                            } else {
                                com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODEL_BEST_MATCH
                            }
                            weatherModel = nextModel
                            prefs.edit().putString(
                                com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_MODEL,
                                nextModel
                            ).apply()
                            if (weatherEnabled) {
                                com.dynamiccore.weather.data.weather.WeatherRepository.refreshAsync(context)
                            }
                        }
                    )
                }
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF3B82F6), Color(0xFF38BDF8))),
                    icon = { Text("⌖", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Posizione automatica (GPS)",
                    subtitle = weatherState?.locationLabel
                        ?: com.dynamiccore.weather.data.weather.WeatherLocationProvider.getCachedLabel(context)
                        ?: if (hasLocationPermission) "Rilevamento in corso…" else "Consenti posizione · fallback Roma",
                    checked = useGpsLocation,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        useGpsLocation = checked
                        prefs.edit().putBoolean(
                            com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_USE_GPS,
                            checked
                        ).apply()
                        if (weatherEnabled && (!checked || hasLocationPermission)) {
                            com.dynamiccore.weather.data.weather.WeatherRepository.refreshAsync(context, force = true)
                        }
                    }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF06B6D4), Color(0xFF38BDF8))),
                    icon = { Text("🏘", fontSize = 14.sp) },
                    title = "Quartiere & Località",
                    subtitle = if (detailMode == com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODE_AUTO_NEIGHBORHOOD) {
                        "Automatico (es. Tufello, Fonte Nuova)"
                    } else {
                        "Solo Città / Comune (es. Roma)"
                    },
                    checked = detailMode == com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODE_AUTO_NEIGHBORHOOD,
                    onCheckedChange = { preferNeighborhood ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val nextMode = if (preferNeighborhood) {
                            com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODE_AUTO_NEIGHBORHOOD
                        } else {
                            com.dynamiccore.weather.data.weather.WeatherLocationProvider.MODE_CITY_ONLY
                        }
                        detailMode = nextMode
                        prefs.edit().putString(
                            com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_DETAIL_MODE,
                            nextMode
                        ).apply()
                        if (weatherEnabled) {
                            com.dynamiccore.weather.data.weather.WeatherRepository.refreshAsync(context, force = true)
                        }
                    }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF1D4ED8))),
                    icon = { Text("🌧", fontSize = 14.sp) },
                    title = "Avviso pioggia imminente",
                    subtitle = "Mostra Nowcast prioritario se piove entro 30–60 min",
                    checked = rainAlertEnabled,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        rainAlertEnabled = checked
                        prefs.edit().putBoolean(
                            com.dynamiccore.weather.data.weather.WeatherLocationProvider.KEY_RAIN_ALERT_ENABLED,
                            checked
                        ).apply()
                        weatherState?.let {
                            com.dynamiccore.weather.ui.weather.WeatherIslandNotifier(context).publishWeather(it)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun IOSTrackerSettingsPage() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val trackerEnabled = "tracker" in enabledModules
    val trackerState by com.dynamiccore.tracker.data.tracker.TrackerPreferences.state.collectAsState()
    var editingTrackerId by remember { mutableStateOf<String?>(null) }
    var trackerLabelDraft by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        com.dynamiccore.tracker.data.tracker.TrackerPreferences.init(context)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "tracker_module") {
            IOSSectionColumn(
                header = "MODULO TRACKER",
                footer = "Il conteggio non si azzera mai automaticamente: puoi resettarlo solo manualmente."
            ) {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFA78BFA), Color(0xFF38BDF8))),
                    icon = { Text("✦", fontSize = 14.sp, color = Color.White) },
                    title = "Abilita Tracker / Contatore",
                    subtitle = if (trackerEnabled) "Attivo in Hub e pillola" else "Disattivato",
                    checked = trackerEnabled,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ModuleLifecycleManager.setModuleEnabled(context, "tracker", checked)
                    }
                )
            }
        }

        item(key = "tracker_pill_duration") { IOSPillDurationSection(moduleId = "tracker") }

        item(key = "tracker_counters") {
            IOSSectionColumn(
                header = "CONTATORI SULLA PILLOLA (MAX 2)",
                footer = "Scegli i contatori da mostrare, rinominali o azzera i valori singolarmente."
            ) {
                trackerState.items.forEachIndexed { idx, item ->
                    if (idx > 0) IOSInsetDivider()
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IOSIconBadge(Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFF38BDF8)))) {
                                Text(
                                    com.dynamiccore.tracker.data.tracker.TrackerCatalog.glyphFor(item.iconKey),
                                    fontSize = 14.sp,
                                    color = Color.White
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.label, fontSize = 15.5.sp, color = Color.White)
                                Text(
                                    "Valore: ${item.expandedValueText} · Passo +${item.step}",
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.56f)
                                )
                            }
                            LiquidGlassSwitch(
                                checked = item.pinnedToPill,
                                checkedTrackColor = SettingsSwitchChecked,
                                uncheckedTrackColor = SettingsSwitchUnchecked,
                                onCheckedChange = { checked ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val updated = com.dynamiccore.tracker.data.tracker.TrackerPreferences
                                        .setPinnedToPill(context, item.id, checked)
                                    com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(context).publishTracker(updated)
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiquidGlassSurface(
                                token = LiquidGlassTokens.ClearGlass,
                                shape = RoundedCornerShape(10.dp),
                                onClick = {
                                    trackerLabelDraft = item.label
                                    editingTrackerId = if (editingTrackerId == item.id) null else item.id
                                }
                            ) {
                                Text(
                                    "Rinomina",
                                    fontSize = 12.sp,
                                    color = Color(0xFF7DD3FC),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                            LiquidGlassSurface(
                                token = LiquidGlassTokens.ClearGlass,
                                shape = RoundedCornerShape(10.dp),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val updated = com.dynamiccore.tracker.data.tracker.TrackerPreferences.reset(context, item.id)
                                    com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(context).publishTracker(updated)
                                }
                            ) {
                                Text(
                                    "Azzera",
                                    fontSize = 12.sp,
                                    color = Color(0xFFFCA5A5),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        if (editingTrackerId == item.id) {
                            IOSWaterTextField(
                                value = trackerLabelDraft,
                                onValueChange = { trackerLabelDraft = it.take(24) },
                                placeholder = "Nome contatore"
                            )
                            LiquidGlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                token = LiquidGlassTokens.ClearGlass,
                                shape = CircleShape,
                                onClick = {
                                    val updated = com.dynamiccore.tracker.data.tracker.TrackerPreferences.updateConfig(
                                        context,
                                        itemId = item.id,
                                        label = trackerLabelDraft
                                    )
                                    com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(context).publishTracker(updated)
                                    editingTrackerId = null
                                }
                            ) {
                                Text(
                                    "Salva nome",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
                IOSInsetDivider(startPadding = 16.dp)
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFF991B1B))),
                    icon = { Text("↺", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Azzera tutti i contatori",
                    value = "Reset",
                    valueColor = Color(0xFFFCA5A5),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val preferences = com.dynamiccore.tracker.data.tracker.TrackerPreferences
                        trackerState.items.forEach { preferences.reset(context, it.id) }
                        com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(context)
                            .publishTracker(preferences.init(context))
                    }
                )
            }
        }

        item(key = "tracker_presets") {
            IOSSectionColumn(
                header = "AGGIUNGI DA PRESET",
                footer = "Crea rapidamente nuovi contatori salvati nell'app."
            ) {
                com.dynamiccore.tracker.data.tracker.TrackerCatalog.presets.forEachIndexed { idx, preset ->
                    if (idx > 0) IOSInsetDivider()
                    IOSNavRow(
                        iconBg = Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFF38BDF8))),
                        icon = {
                            Text(
                                com.dynamiccore.tracker.data.tracker.TrackerCatalog.glyphFor(preset.iconKey),
                                fontSize = 14.sp,
                                color = Color.White
                            )
                        },
                        title = "Nuovo: ${preset.name}",
                        value = preset.target?.let { "Target $it" } ?: "Libero",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val updated = com.dynamiccore.tracker.data.tracker.TrackerPreferences.addItem(
                                context = context,
                                label = preset.label,
                                step = preset.step,
                                target = preset.target,
                                accentColorHex = preset.accentColorHex,
                                iconKey = preset.iconKey,
                                pinToPill = true
                            )
                            com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(context).publishTracker(updated)
                        }
                    )
                }
            }
        }

        item(key = "tracker_step") {
            IOSSectionColumn(
                header = "PASSO PREDEFINITO (${trackerState.label.uppercase()})",
                footer = "Imposta l'incremento applicato ad ogni tocco sui pulsanti della pillola."
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.dynamiccore.tracker.data.tracker.TrackerCatalog.stepOptions.forEach { stepOption ->
                        val selected = trackerState.step == stepOption
                        LiquidGlassSurface(
                            modifier = Modifier.weight(1f),
                            token = LiquidGlassTokens.ClearGlass,
                            tintColor = if (selected) SettingsActiveChipTint else SettingsInactiveChipTint,
                            shape = RoundedCornerShape(12.dp),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val updated = com.dynamiccore.tracker.data.tracker.TrackerPreferences
                                    .updateConfig(context, step = stepOption)
                                com.dynamiccore.tracker.ui.tracker.TrackerIslandNotifier(context).publishTracker(updated)
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+$stepOption",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IOSAntiReelsSettingsPage() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val moduleEnabled = "anti-reels" in enabledModules
    val state by AntiReelsPreferences.state.collectAsState()
    var statsResetFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(context) { AntiReelsPreferences.init(context) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                AntiReelsPreferences.refreshServiceStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(statsResetFeedback) {
        if (statsResetFeedback) {
            delay(2_200L)
            statsResetFeedback = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "antireels_module") {
            IOSSectionColumn(
                header = "MODULO ANTI-REELS",
                footer = "Quando disattivato, il modulo viene nascosto da Hub, barra inferiore e ciclo ⇄."
            ) {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFFB7185), Color(0xFF9333EA))),
                    icon = { Text("◉", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Abilita Anti-Reels & Shorts",
                    subtitle = if (moduleEnabled) "Attivo in Hub e pillola" else "Disattivato",
                    checked = moduleEnabled,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ModuleLifecycleManager.setModuleEnabled(context, AntiReelsIslandNotifier.MODULE_ID, checked)
                    }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFEC4899), Color(0xFF8B5CF6))),
                    icon = { Text("✦", fontSize = 14.sp, color = Color.White) },
                    title = "Mostra su pillola",
                    value = "Sincronizza",
                    valueColor = Color(0xFF38BDF8),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        AntiReelsPreferences.refreshServiceStatus(context)
                        AntiReelsIslandNotifier(context).publishState(
                            state = AntiReelsPreferences.state.value,
                            forceSelect = true
                        )
                    }
                )
            }
        }

        item(key = "antireels_pill_duration") { IOSPillDurationSection(moduleId = AntiReelsIslandNotifier.MODULE_ID) }

        item(key = "antireels_status") {
            IOSSectionColumn(header = "STATO & PROTEZIONE") {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFF43F5E), Color(0xFFBE123C))),
                    icon = { Text("⊘", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Blocco generale",
                    subtitle = when {
                        !state.isBlockingEnabled -> "Blocco disattivato"
                        state.isPaused -> "In pausa · riprende tra ${state.remainingPauseMinutes()} min"
                        state.isServiceRunning -> "Protezione attiva"
                        else -> "Attiva il servizio Accessibilità"
                    },
                    checked = state.isBlockingEnabled,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        AntiReelsPreferences.setBlockingEnabled(context, checked)
                    }
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Blocchi di oggi",
                    value = "${state.blockedCount}",
                    valueColor = Color(0xFFFB7185)
                )
                IOSInsetDivider(startPadding = 16.dp)
                IOSStatRow(
                    label = "Ultimo blocco",
                    value = state.lastBlockedApp.takeIf(String::isNotBlank)
                        ?.let(AntiReelsPreferences::appLabel)
                        ?: "Nessuno oggi"
                )
            }
        }

        item(key = "antireels_apps") {
            IOSSectionColumn(header = "APP MONITORATE") {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFEC4899), Color(0xFFF59E0B))),
                    icon = { Text("IG", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Instagram",
                    subtitle = "Reels · pulsante e feed",
                    checked = state.instagramEnabled,
                    onCheckedChange = { AntiReelsPreferences.setInstagramEnabled(context, it) }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFFB91C1C))),
                    icon = { Text("YT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "YouTube",
                    subtitle = "Shorts · tab e player",
                    checked = state.youtubeEnabled,
                    onCheckedChange = { AntiReelsPreferences.setYouTubeEnabled(context, it) }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF3B82F6), Color(0xFF1D4ED8))),
                    icon = { Text("FB", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Facebook",
                    subtitle = "Reels e scheda Video",
                    checked = state.facebookEnabled,
                    onCheckedChange = { AntiReelsPreferences.setFacebookEnabled(context, it) }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF14B8A6), Color(0xFF0F172A))),
                    icon = { Text("TT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "TikTok",
                    subtitle = "Per Te · feed e sezione video",
                    checked = state.tikTokEnabled,
                    onCheckedChange = { AntiReelsPreferences.setTikTokEnabled(context, it) }
                )
            }
        }

        item(key = "antireels_pause") {
            IOSSectionColumn(
                header = "PAUSA TEMPORANEA",
                footer = if (state.isPaused) {
                    "Blocco sospeso: riprenderà automaticamente tra ${state.remainingPauseMinutes()} min."
                } else {
                    "Sospende temporaneamente il blocco con riattivazione automatica."
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple("5 min", !state.isPaused) { AntiReelsPreferences.pauseFor(context, 5 * 60_000L) },
                        Triple("15 min", !state.isPaused) { AntiReelsPreferences.pauseFor(context, 15 * 60_000L) },
                        Triple("Riprendi", state.isPaused) { AntiReelsPreferences.resume(context) }
                    ).forEach { (label, active, action) ->
                        LiquidGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer { alpha = if (active) 1f else 0.72f },
                            token = LiquidGlassTokens.ClearGlass,
                            tintColor = if (active) SettingsActiveChipTint else SettingsInactiveChipTint,
                            shape = RoundedCornerShape(12.dp),
                            enabled = active,
                            backdropEffectsEnabled = false,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                action()
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "antireels_lite") {
            IOSSectionColumn(
                header = "VISTA PULITA / LITE",
                footer = "Apre una versione web essenziale con i collegamenti a Reels e Shorts nascosti."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "Instagram Lite" to AntiReelsLiteActivity.SITE_INSTAGRAM,
                        "YouTube Lite" to AntiReelsLiteActivity.SITE_YOUTUBE
                    ).forEach { (label, site) ->
                        LiquidGlassSurface(
                            modifier = Modifier.weight(1f),
                            token = LiquidGlassTokens.ClearGlass,
                            shape = RoundedCornerShape(12.dp),
                            onClick = {
                                context.startActivity(
                                    Intent(context, AntiReelsLiteActivity::class.java)
                                        .putExtra(AntiReelsLiteActivity.EXTRA_SITE, site)
                                )
                            }
                        ) {
                            Text(
                                label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF7DD3FC),
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }

        item(key = "antireels_behavior") {
            IOSSectionColumn(header = "COMPORTAMENTO & ACCESSIBILITÀ") {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFF4F46E5))),
                    icon = { Text("⇥", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Blocco tab e pulsanti",
                    subtitle = "Intercetta l'accesso alle sezioni brevi",
                    checked = state.blockNavigationControls,
                    onCheckedChange = { AntiReelsPreferences.setBlockNavigationControls(context, it) }
                )
                IOSInsetDivider()
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))),
                    icon = { Text("💬", fontSize = 13.sp) },
                    title = "Avviso dopo il blocco",
                    subtitle = "Mostra una conferma quando torni indietro",
                    checked = state.showBlockNotice,
                    onCheckedChange = { AntiReelsPreferences.setShowBlockNotice(context, it) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(
                        if (state.isServiceRunning) listOf(Color(0xFF34C759), Color(0xFF16A34A))
                        else listOf(Color(0xFFF59E0B), Color(0xFFD97706))
                    ),
                    icon = {
                        if (state.isServiceRunning) IOSCheckGlyph()
                        else Text("!", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    },
                    title = "Servizio Accessibilità",
                    value = if (state.isServiceRunning) "Attivo" else "Attiva",
                    valueColor = if (state.isServiceRunning) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { openAccessibilitySettings(context) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFF991B1B))),
                    icon = { Text("↺", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Azzera statistiche",
                    value = if (statsResetFeedback) "Azzerate ✓" else "${state.blockedCount} oggi",
                    valueColor = if (statsResetFeedback) Color(0xFF86EFAC) else Color.White.copy(alpha = 0.55f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        AntiReelsPreferences.resetStatistics(context)
                        statsResetFeedback = true
                    }
                )
            }
        }
    }
}

@Composable
private fun IOSWaterSettingsPage() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val preferences = remember(context) { WaterPreferences(context) }
    val persistedSnapshot by WaterPreferences.snapshots.collectAsState()
    val initialSnapshot = remember(context) { persistedSnapshot ?: preferences.snapshot() }

    var goalText by remember(initialSnapshot.goalMl) {
        mutableStateOf(initialSnapshot.goalMl.toString())
    }
    var weightText by remember(initialSnapshot.weightKg) {
        mutableStateOf(initialSnapshot.weightKg?.toString().orEmpty())
    }
    var startText by remember(initialSnapshot.activeStartMinute) {
        mutableStateOf(WaterPreferences.formatTime(initialSnapshot.activeStartMinute))
    }
    var endText by remember(initialSnapshot.activeEndMinute) {
        mutableStateOf(WaterPreferences.formatTime(initialSnapshot.activeEndMinute))
    }
    val intervals = remember { WaterPreferences.REMINDER_INTERVALS.sorted() }
    var interval by remember(initialSnapshot.reminderIntervalMinutes) {
        mutableIntStateOf(initialSnapshot.reminderIntervalMinutes)
    }
    var remindersEnabled by remember(initialSnapshot.remindersEnabled) {
        mutableStateOf(initialSnapshot.remindersEnabled)
    }
    var validationMessage by remember { mutableStateOf<String?>(null) }
    var savedMessage by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "water_module") {
            IOSSectionColumn(header = "MODULO ACQUA") {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF38BDF8))),
                    icon = { Text("💧", fontSize = 14.sp, color = Color.White) },
                    title = "Abilita Acqua & Promemoria",
                    subtitle = if ("water" in enabledModules) "Attivo in Hub e pillola" else "Disattivato",
                    checked = "water" in enabledModules,
                    onCheckedChange = { enabled ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ModuleLifecycleManager.setModuleEnabled(context, "water", enabled)
                    }
                )
            }
        }

        item(key = "water_pill_duration") { IOSPillDurationSection(moduleId = "water") }

        item(key = "water_goal") {
            IOSSectionColumn(
                header = "OBIETTIVO GIORNALIERO",
                footer = "Imposta il target manualmente oppure calcolalo automaticamente in base al peso (33 ml/kg)."
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Obiettivo manuale (ml)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.86f)
                    )
                    IOSWaterTextField(
                        value = goalText,
                        onValueChange = {
                            goalText = it.filter(Char::isDigit).take(5)
                            validationMessage = null
                            savedMessage = null
                        },
                        placeholder = "2000",
                        keyboardType = KeyboardType.Number
                    )
                }

                IOSInsetDivider(startPadding = 16.dp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Peso (kg), facoltativo",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.86f)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IOSWaterTextField(
                            modifier = Modifier.weight(1f),
                            value = weightText,
                            onValueChange = {
                                weightText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(6)
                                validationMessage = null
                                savedMessage = null
                            },
                            placeholder = "es. 70",
                            keyboardType = KeyboardType.Decimal
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFF38BDF8).copy(alpha = 0.18f))
                                .border(0.65.dp, Color(0xFF38BDF8).copy(alpha = 0.45f), CircleShape)
                                .liquidPressEffect(
                                    pressedScale = 0.95f,
                                    onClick = {
                                        val weight = weightText.replace(',', '.').toFloatOrNull()
                                        if (weight == null || weight !in WaterPreferences.MIN_WEIGHT_KG..WaterPreferences.MAX_WEIGHT_KG) {
                                            validationMessage = "Inserisci un peso valido (20–400 kg) per calcolare il target."
                                            savedMessage = null
                                        } else {
                                            goalText = WaterPreferences.goalFromWeight(weight).toString()
                                            validationMessage = null
                                            savedMessage = null
                                        }
                                    }
                                )
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "33 ml/kg",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF7DD3FC)
                            )
                        }
                    }
                }
            }
        }

        item(key = "water_window_freq") {
            IOSSectionColumn(
                header = "FINESTRA ATTIVA & FREQUENZA",
                footer = "I promemoria vengono inviati solo dentro la fascia oraria selezionata."
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Finestra attiva (inizio – fine)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.86f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IOSWaterTextField(
                            modifier = Modifier.weight(1f),
                            value = startText,
                            onValueChange = {
                                startText = it.take(5)
                                validationMessage = null
                                savedMessage = null
                            },
                            placeholder = "08:00"
                        )
                        IOSWaterTextField(
                            modifier = Modifier.weight(1f),
                            value = endText,
                            onValueChange = {
                                endText = it.take(5)
                                validationMessage = null
                                savedMessage = null
                            },
                            placeholder = "23:00"
                        )
                    }
                }

                IOSInsetDivider(startPadding = 16.dp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Frequenza promemoria",
                            fontSize = 15.5.sp,
                            color = Color.White
                        )
                        Text(
                            text = "$interval min",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF7DD3FC)
                        )
                    }
                    LiquidGlassSegmentedControl(
                        options = intervals.map { "$it min" },
                        selectedIndex = intervals.indexOf(interval).coerceAtLeast(0),
                        onSelect = { idx ->
                            interval = intervals[idx]
                            validationMessage = null
                            savedMessage = null
                        }
                    )
                }
            }
        }

        item(key = "water_toggle") {
            IOSSectionColumn(header = "STATO PROMEMORIA") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Promemoria attivi",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        )
                        Text(
                            text = "Riceverai solo notifiche non bloccanti",
                            fontSize = 12.5.sp,
                            color = Color.White.copy(alpha = 0.56f)
                        )
                    }
                    LiquidGlassSwitch(
                        checked = remindersEnabled,
                        checkedTrackColor = SettingsSwitchChecked,
                        uncheckedTrackColor = SettingsSwitchUnchecked,
                        onCheckedChange = {
                            remindersEnabled = it
                            validationMessage = null
                            savedMessage = null
                        }
                    )
                }
            }
        }

        item(key = "water_quick_actions") {
            IOSSectionColumn(
                header = "AGGIUNTA RAPIDA & RESET",
                footer = "Le aggiunte aggiornano subito il totale di oggi."
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(150, 250, 350).forEach { amount ->
                        LiquidGlassSurface(
                            modifier = Modifier.weight(1f),
                            token = LiquidGlassTokens.ClearGlass,
                            shape = RoundedCornerShape(12.dp),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val updated = preferences.addIntake(amount)
                                val notifier = WaterIslandNotifier(context)
                                if (notifier.hasActiveReminder()) {
                                    notifier.completeReminderAndAutoDismiss(updated, amount)
                                } else {
                                    notifier.cancelReminder()
                                }
                                WaterReminderScheduler.reschedule(context)
                            }
                        ) {
                            Text(
                                "+$amount ml",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF7DD3FC),
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                }
                IOSInsetDivider(startPadding = 16.dp)
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFF991B1B))),
                    icon = { Text("↺", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Azzera acqua di oggi",
                    value = "${(persistedSnapshot ?: initialSnapshot).intakeMl} ml",
                    valueColor = Color(0xFFFCA5A5),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        preferences.resetTodayIntake()
                        WaterIslandNotifier(context).cancelReminder()
                        WaterReminderScheduler.reschedule(context)
                    }
                )
            }
        }

        if (validationMessage != null || savedMessage != null) {
            item(key = "water_feedback") {
                Text(
                    text = validationMessage ?: savedMessage.orEmpty(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (validationMessage != null) Color(0xFFFCA5A5) else Color(0xFF86EFAC),
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }

        item(key = "water_save") {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                token = LiquidGlassTokens.ClearGlass,
                shape = CircleShape,
                accentTintColor = Color(0xFF0EA5E9),
                pressedScale = 0.98f,
                onClick = {
                    val goal = goalText.toIntOrNull()
                    val start = WaterPreferences.parseTime(startText)
                    val end = WaterPreferences.parseTime(endText)
                    val weight = weightText.replace(',', '.').takeIf(String::isNotBlank)?.toFloatOrNull()
                    val error = when {
                        goal == null || goal !in WaterPreferences.MIN_GOAL_ML..WaterPreferences.MAX_GOAL_ML ->
                            "L'obiettivo deve essere tra ${WaterPreferences.MIN_GOAL_ML} e ${WaterPreferences.MAX_GOAL_ML} ml."
                                weightText.isNotBlank() && (weight == null || weight !in WaterPreferences.MIN_WEIGHT_KG..WaterPreferences.MAX_WEIGHT_KG) ->
                                    "Il peso deve essere compreso tra 20 e 400 kg."
                                start == null || end == null || start >= end ->
                                    "Inserisci una finestra oraria valida (es. 08:00–23:00)."
                                else -> null
                            }
                            if (error != null) {
                                validationMessage = error
                                savedMessage = null
                            } else {
                                val updated = preferences.saveSettings(
                                    WaterSettings(
                                        goalMl = requireNotNull(goal),
                                        weightKg = weight,
                                        activeStartMinute = requireNotNull(start),
                                        activeEndMinute = requireNotNull(end),
                                        reminderIntervalMinutes = interval,
                                        remindersEnabled = remindersEnabled
                                    )
                                )
                                if (!updated.remindersEnabled) {
                                    WaterIslandNotifier(context).cancelReminder()
                                }
                                WaterReminderScheduler.reschedule(context)
                                validationMessage = null
                                savedMessage = "Impostazioni Acqua salvate ✓"
                            }
                }
            ) {
                Text(
                    text = "Salva impostazioni",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(vertical = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun IOSWaterTextField(
    modifier: Modifier = Modifier,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(SettingsWaterFieldShape)
            .background(LiquidGlassTokens.InnerFieldTintColor)
            .border(
                LiquidGlassTokens.ClearGlass.borderWidth * 0.7f,
                SettingsWaterFieldBorderBrush,
                SettingsWaterFieldShape
            )
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        if (value.isBlank()) {
            Text(
                text = placeholder,
                fontSize = 14.sp,
                color = Color.White.copy(alpha = 0.38f)
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            cursorBrush = SettingsWaterCursorBrush,
            textStyle = SettingsWaterFieldTextStyle,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ------------------------------------------------------------
// Componenti UI puri stile Apple iOS 26
// ------------------------------------------------------------
@Composable
private fun IOSPillDurationSection(moduleId: String) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val durations by DynamicCoreControlStore.pillDurations.collectAsState()
    val selected = durations[moduleId] ?: com.dynamiccore.core.IslandPillDuration.AUTO

    val timedOptions = SettingsPillTimedOptions
    val modeOptions = SettingsPillModeOptions

    IOSSectionColumn(
        header = "DURATA SULLA PILLOLA",
        footer = when (selected) {
            com.dynamiccore.core.IslandPillDuration.AUTO ->
                "Automatico: dà priorità a moduli live (Partita, Musica) rispetto a moduli di routine."
            com.dynamiccore.core.IslandPillDuration.NEVER ->
                "Mai: resta fissato sulla pillola finché non cambi con ⇄ o disattivi il modulo."
            else ->
                "Resta visibile per ${selected.label} poi passa al modulo attivo più rilevante."
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                timedOptions.forEach { option ->
                    val isSelected = selected == option
                    LiquidGlassSurface(
                        modifier = Modifier.weight(1f),
                        token = LiquidGlassTokens.ClearGlass,
                        tintColor = if (isSelected) SettingsActiveChipTint else SettingsInactiveChipTint,
                        shape = RoundedCornerShape(12.dp),
                        backdropEffectsEnabled = false,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            DynamicCoreControlStore.setPillDuration(context, moduleId, option)
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.78f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                modeOptions.forEach { option ->
                    val isSelected = selected == option
                    LiquidGlassSurface(
                        modifier = Modifier.weight(1f),
                        token = LiquidGlassTokens.ClearGlass,
                        tintColor = if (isSelected) SettingsActiveChipTint else SettingsInactiveChipTint,
                        shape = RoundedCornerShape(12.dp),
                        backdropEffectsEnabled = false,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            DynamicCoreControlStore.setPillDuration(context, moduleId, option)
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.78f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IOSSectionColumn(
    header: String,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = header,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            color = Color.White.copy(alpha = 0.56f),
            modifier = Modifier.padding(start = 16.dp, bottom = 7.dp)
        )
        IOSInsetGroup(content = content)
        if (footer != null) {
            Text(
                text = footer,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = Color.White.copy(alpha = 0.48f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 7.dp)
            )
        }
    }
}

@Composable
private fun IOSInsetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        token = LiquidGlassTokens.RegularGlass,
        tintColor = Color(0xFF1C1C1E),
        shape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.FrostedSheetGlass.cornerRadius, 16.dp),
        contentAlignment = Alignment.TopStart,
        backdropEffectsEnabled = false
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun IOSInsetDivider(startPadding: Dp = 58.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startPadding)
            .height(0.5.dp)
            .background(Color.White.copy(alpha = 0.12f))
    )
}

@Composable
private fun IOSIconBadge(
    brush: Brush,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(brush)
            .border(0.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun IOSNavRow(
    iconBg: Brush,
    icon: @Composable () -> Unit,
    title: String,
    value: String? = null,
    valueColor: Color = Color.White.copy(alpha = 0.55f),
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidPressEffect(pressedScale = 0.99f, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IOSIconBadge(iconBg, icon)
        Text(
            text = title,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = (-0.2).sp,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            Text(
                text = value,
                fontSize = 14.5.sp,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IOSChevron()
    }
}

@Composable
private fun IOSCheckmarkRow(
    title: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            fontSize = 15.5.sp,
            fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
            letterSpacing = (-0.2).sp,
            color = Color.White
        )
        if (checked) {
            IOSCheckGlyph(color = Color(0xFF60A5FA))
        }
    }
}

@Composable
private fun IOSChevron() {
    Text(
        text = "›",
        fontSize = 20.sp,
        fontWeight = FontWeight.Medium,
        color = Color.White.copy(alpha = 0.36f),
        modifier = Modifier.offset(y = (-1).dp)
    )
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun LyricsOffsetStepperRow(
    offsetMs: Long,
    onAdjust: (Long) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SettingsOffsetStepperItems.forEach { (deltaMs, label) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(SettingsWaterFieldShape)
                    .background(LiquidGlassTokens.ClearGlass.tintColor)
                    .border(
                        LiquidGlassTokens.ClearGlass.borderWidth * 0.65f,
                        SettingsOffsetChipBorderBrush,
                        SettingsWaterFieldShape
                    )
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAdjust(deltaMs)
                    }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun IOSGearGlyph() {
    Box(
        modifier = Modifier
            .size(16.dp)
            .drawWithCache {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.44f
                val innerR = size.minDimension * 0.18f
                val strokeW = 1.7.dp.toPx()
                val outerStroke = Stroke(width = strokeW)
                val innerStroke = Stroke(width = strokeW * 0.9f)
                val spokes = Array(8) { i ->
                    val angle = i * (PI / 4.0)
                    Offset(cx + (outerR * 0.70f * cos(angle)).toFloat(), cy + (outerR * 0.70f * sin(angle)).toFloat()) to
                        Offset(cx + (outerR * cos(angle)).toFloat(), cy + (outerR * sin(angle)).toFloat())
                }
                onDrawBehind {
                    spokes.forEach { (start, end) ->
                        drawLine(Color.White, start, end, strokeWidth = strokeW, cap = StrokeCap.Round)
                    }
                    drawCircle(Color.White, radius = outerR * 0.66f, style = outerStroke)
                    drawCircle(Color.White, radius = innerR, style = innerStroke)
                }
            }
    )
}

@Composable
private fun IOSCheckGlyph(color: Color = Color.White) {
    Box(
        modifier = Modifier
            .size(16.dp)
            .drawWithCache {
                val path = Path().apply {
                    moveTo(size.width * 0.18f, size.height * 0.52f)
                    lineTo(size.width * 0.42f, size.height * 0.76f)
                    lineTo(size.width * 0.84f, size.height * 0.26f)
                }
                val stroke = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                onDrawBehind {
                    drawPath(path = path, color = color, style = stroke)
                }
            }
    )
}