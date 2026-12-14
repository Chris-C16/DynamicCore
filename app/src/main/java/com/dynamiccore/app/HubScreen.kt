package com.dynamiccore.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchord.island.LyricsPlaybackStore
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.liquidPressEffect
import com.dynamiccore.location.Life360Repository
import com.dynamiccore.location.LocationPollingService
import com.dynamiccore.location.LocationSnapshot
import com.dynamiccore.onboarding.SetupReadiness
import com.dynamiccore.onboarding.readSetupReadiness
import com.dynamiccore.water.WaterPreferences
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.model.LiveMatch
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val HubCardShape = RoundedCornerShape(26.dp)
private val HubModuleCardShape = RoundedCornerShape(24.dp)
private val HubBadgeShape = LiquidGlassTokens.concentricShape(24.dp, 12.dp)
private val HubAlertBrush = Brush.linearGradient(listOf(Color(0xFFFF9F0A), Color(0xFFF97316)))
private val HubMusicBrush = Brush.linearGradient(listOf(Color(0xFFFF375F), Color(0xFFEC4899)))
private val HubFootballBrush = Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF059669)))
private val HubLocationBrush = Brush.linearGradient(listOf(Color(0xFF5E5CE6), Color(0xFF3B82F6)))
private val HubWeatherBrush = Brush.linearGradient(listOf(Color(0xFF06B6D4), Color(0xFFF59E0B)))
private val HubWaterBrush = Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF38BDF8)))
private val HubAntiReelsBrush = Brush.linearGradient(listOf(Color(0xFFFB7185), Color(0xFF9333EA)))
private val HubTrackerBrush = Brush.linearGradient(listOf(Color(0xFFA78BFA), Color(0xFF38BDF8)))

@Composable
fun HubScreen(onNavigate: (String) -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val coordinator = HyperIslandCoordinator.shared
    val state by coordinator.state.collectAsState()
    val enabledModules by DynamicCoreControlStore.enabledModules.collectAsState()
    val title by LyricsPlaybackStore.title.collectAsState()
    val artist by LyricsPlaybackStore.artist.collectAsState()
    val playing by LyricsPlaybackStore.isPlaying.collectAsState()
    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()
    val activeMatch by remember {
        derivedStateOf { matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull() }
    }
    val waterSnapshot by WaterPreferences.snapshots.collectAsState()
    val currentWaterSnapshot = waterSnapshot ?: remember(context) {
        WaterPreferences(context).snapshot()
    }
    val weatherState by com.dynamiccore.weather.data.weather.WeatherRepository.state.collectAsState()
    val trackerState by com.dynamiccore.tracker.data.tracker.TrackerPreferences.state.collectAsState()
    val antiReelsState by AntiReelsPreferences.state.collectAsState()
    val locationRepository = remember { Life360Repository.create(context.applicationContext) }
    var location by remember { mutableStateOf<LocationSnapshot?>(null) }
    var readiness by remember { mutableStateOf<SetupReadiness?>(null) }

    fun refreshStatus() {
        readiness = readSetupReadiness(context)
        scope.launch { location = locationRepository.latestSnapshot() }
    }

    LaunchedEffect(Unit) { refreshStatus() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshStatus()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAlertActive by remember { derivedStateOf { state.activeAlert != null } }
    val isNotificationPosted by HyperIslandNotificationRouter.shared.isNotificationPosted.collectAsState()
    val statusColor by remember {
        derivedStateOf {
            when {
                state.activeAlert != null -> LiquidGlassPalette.Accent
                isNotificationPosted && state.selectedModuleId.isNotBlank() -> Color(0xFF34C759)
                else -> Color.White.copy(alpha = 0.45f)
            }
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = 116.dp,
            bottom = 132.dp + maxOf(navBottom, imeBottom),
            start = 18.dp,
            end = 18.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
                item(key = "hub_header") {
                    Column(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "DynamicCore",
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.9).sp,
                            color = Color.White
                        )
                        Text(
                            text = "Un solo spazio per ciò che conta",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            letterSpacing = (-0.2).sp,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                    }
                }

                readiness?.takeIf { !it.isReady }?.let { missing ->
                    item(key = "hub_readiness") {
                        HubGlassGroup {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidPressEffect(pressedScale = 0.985f, onClick = onOpenSettings)
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                HubSquircleBadge(HubAlertBrush) {
                                    Text("!", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "Completa la configurazione",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = (-0.2).sp,
                                        color = Color.White
                                    )
                                    Text(
                                        text = readinessSummary(missing),
                                        fontSize = 12.5.sp,
                                        color = Color(0xFFFCD34D),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                HubChevron()
                            }
                        }
                    }
                }

                item(key = "hub_live_island") {
                    val shownContent = state.activeAlert?.content ?: state.moduleContent[state.selectedModuleId]
                    val selectedIndex = state.modules.indexOf(state.selectedModuleId).coerceAtLeast(0)
                    val heroAccent = moduleAccentColor(state.selectedModuleId)

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "LIVE ISLAND",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.padding(start = 16.dp)
                        )

                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            token = LiquidGlassTokens.RegularGlass,
                            shape = HubCardShape,
                            accentTintColor = heroAccent.copy(alpha = 0.18f),
                            contentAlignment = Alignment.TopStart,
                            onClick = if (state.selectedModuleId.isNotBlank()) {
                                {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNavigate(moduleRouteId(state.selectedModuleId))
                                }
                            } else {
                                null
                            }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(statusColor)
                                            )
                                            Text(
                                                text = when {
                                                    isAlertActive -> "AVVISO LIVE · ${moduleLabel(state.selectedModuleId).uppercase()}"
                                                    isNotificationPosted && state.selectedModuleId.isNotBlank() -> "HYPERISLAND · ${moduleLabel(state.selectedModuleId).uppercase()}"
                                                    else -> "HYPERISLAND · INATTIVA"
                                                },
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 0.5.sp,
                                                color = heroAccent
                                            )
                                        }

                                        Text(
                                            text = shownContent?.title ?: "In attesa di attività",
                                            fontSize = 21.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.5).sp,
                                            color = Color.White,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        Text(
                                            text = shownContent?.subtitle?.takeIf(String::isNotBlank)
                                                ?: "Gli eventi live aggiornano la pillola in tempo reale.",
                                            fontSize = 14.sp,
                                            letterSpacing = (-0.15).sp,
                                            color = Color.White.copy(alpha = 0.68f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (state.modules.size > 1) {
                                        LiquidGlassSurface(
                                            modifier = Modifier.size(44.dp),
                                            token = LiquidGlassTokens.ClearGlass,
                                            shape = CircleShape,
                                            pressedScale = 0.90f,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val next = state.modules[(selectedIndex + 1) % state.modules.size]
                                                HyperIslandNotificationRouter.shared.switchToModule(next)
                                            }
                                        ) {
                                            HubSwitchGlyph()
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(0.5.dp)
                                        .background(Color.White.copy(alpha = 0.12f))
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isAlertActive) "Evento in evidenza" else "Modulo attivo",
                                        fontSize = 12.5.sp,
                                        color = Color.White.copy(alpha = 0.52f)
                                    )
                                    Text(
                                        text = if (state.selectedModuleId.isNotBlank()) {
                                            "${moduleLabel(state.selectedModuleId)} ›"
                                        } else {
                                            "Nessuno"
                                        },
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                }

                // GUIDA FUTURI MODULI (Hub): inserisci l'ID in `primaryModuleIds` (moduli live/core)
                // oppure in `routineModuleIds` (moduli di utilità/routine) e aggiungi la relativa card in HubModuleEntry().
                val primaryModuleIds = listOf("lyrics", "football", "weather", "anti-reels")
                    .filter { it in enabledModules }
                val routineModuleIds = listOf("location", "water", "tracker")
                    .filter { it in enabledModules }

                if (primaryModuleIds.isEmpty() && routineModuleIds.isEmpty()) {
                    item(key = "hub_modules_empty") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "MODULI",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.6.sp,
                                color = Color.White.copy(alpha = 0.56f),
                                modifier = Modifier.padding(start = 16.dp)
                            )
                            HubGlassGroup {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .liquidPressEffect(pressedScale = 0.985f, onClick = onOpenSettings)
                                        .padding(horizontal = 16.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Nessun modulo attivo · Attivali nelle Impostazioni",
                                        fontSize = 14.sp,
                                        color = Color.White.copy(alpha = 0.68f),
                                        modifier = Modifier.weight(1f)
                                    )
                                    HubChevron()
                                }
                            }
                        }
                    }
                } else {
                    if (primaryModuleIds.isNotEmpty()) {
                        item(key = "hub_primary_modules") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "MODULI PRINCIPALI",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = 0.6.sp,
                                    color = Color.White.copy(alpha = 0.56f),
                                    modifier = Modifier.padding(start = 16.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    primaryModuleIds.forEach { id ->
                                        HubModuleEntry(
                                            id = id,
                                            state = state,
                                            isNotificationPosted = isNotificationPosted,
                                            title = title,
                                            artist = artist,
                                            playing = playing,
                                            activeMatch = activeMatch,
                                            location = location,
                                            weatherState = weatherState,
                                            currentWaterSnapshot = currentWaterSnapshot,
                                            trackerState = trackerState,
                                            antiReelsState = antiReelsState,
                                            onNavigate = onNavigate
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (routineModuleIds.isNotEmpty()) {
                        item(key = "hub_routine_modules") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "MODULI DI ROUTINE",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = 0.6.sp,
                                    color = Color.White.copy(alpha = 0.56f),
                                    modifier = Modifier.padding(start = 16.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    routineModuleIds.forEach { id ->
                                        HubModuleEntry(
                                            id = id,
                                            state = state,
                                            isNotificationPosted = isNotificationPosted,
                                            title = title,
                                            artist = artist,
                                            playing = playing,
                                            activeMatch = activeMatch,
                                            location = location,
                                            weatherState = weatherState,
                                            currentWaterSnapshot = currentWaterSnapshot,
                                            trackerState = trackerState,
                                            antiReelsState = antiReelsState,
                                            onNavigate = onNavigate
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
        item(key = "hub_bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun HubModuleEntry(
    id: String,
    state: com.dynamiccore.core.HyperIslandState,
    isNotificationPosted: Boolean,
    title: String,
    artist: String,
    playing: Boolean,
    activeMatch: LiveMatch?,
    location: LocationSnapshot?,
    weatherState: com.dynamiccore.weather.data.weather.WeatherState?,
    currentWaterSnapshot: com.dynamiccore.water.WaterSnapshot,
    trackerState: com.dynamiccore.tracker.data.tracker.TrackerState,
    antiReelsState: AntiReelsState,
    onNavigate: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    when (id) {
        "lyrics" -> HubModuleCard(
            iconBg = HubMusicBrush,
            accentColor = Color(0xFFFF375F),
            icon = { Text("♫", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White) },
            title = "Musica",
            subtitle = title.takeIf(String::isNotBlank) ?: "In attesa del player",
            trailingBadge = if (playing) "LIVE" else null,
            trailingColor = Color(0xFFFF375F),
            detail = artist.takeIf(String::isNotBlank) ?: "Testi sincronizzati",
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onNavigate("music")
            }
        )
        "football" -> HubModuleCard(
            iconBg = HubFootballBrush,
            accentColor = Color(0xFF30D158),
            icon = { Text("⚽", fontSize = 15.sp) },
            title = "Partita",
            subtitle = activeMatch?.let(::matchScore) ?: "Aggancia partita",
            trailingBadge = if (activeMatch != null) "LIVE" else null,
            trailingColor = Color(0xFF34C759),
            detail = activeMatch?.let { "${it.competitionName} · ${it.latestEventSummary()}" }
                ?: "Diretta, Flashscore e simulatore",
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onNavigate("football")
            }
        )
        "location" -> {
            val locationRunning = LocationPollingService.isRunning
            HubModuleCard(
                iconBg = HubLocationBrush,
                accentColor = Color(0xFF5E5CE6),
                icon = { Text("⌖", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                title = "Luoghi",
                subtitle = location?.let { "${it.members.size} persone nella cerchia" }
                    ?: "Configura Life360",
                trailingBadge = if (locationRunning) "ATTIVO" else null,
                trailingColor = Color(0xFF60A5FA),
                detail = if (locationRunning) "Geofencing locale attivo" else "Monitoraggio in pausa",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNavigate("location")
                }
            )
        }
        "weather" -> {
            val w = weatherState
            val symbol = w?.let {
                com.dynamiccore.weather.data.weather.WeatherCodeMapper.symbol(it.weatherCode)
            } ?: "☀"
            val isWeatherLive = state.selectedModuleId == "weather" && isNotificationPosted
            HubModuleCard(
                iconBg = HubWeatherBrush,
                accentColor = Color(0xFF06B6D4),
                icon = { Text(symbol, fontSize = 17.sp, color = Color.White) },
                title = "Meteo & Nowcast",
                subtitle = if (w != null) {
                    "${w.temp.toInt()}° · ${com.dynamiccore.weather.data.weather.WeatherCodeMapper.label(w.weatherCode)}"
                } else {
                    "Open-Meteo pronto"
                },
                trailingBadge = when {
                    w?.isRainImminent == true -> "PIOGGIA"
                    isWeatherLive -> "LIVE"
                    else -> null
                },
                trailingColor = if (w?.isRainImminent == true) Color(0xFF22D3EE) else Color(0xFF34C759),
                detail = when {
                    w == null -> "Tocca per aggiornare previsioni"
                    w.isRainImminent -> "${w.locationLabel} · Pioggia tra ${w.imminentRainInMinutes ?: 30} min"
                    else -> "${w.locationLabel} · Asciutto nei prossimi 60 min"
                },
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNavigate("weather")
                }
            )
        }
        "water" -> HubModuleCard(
            iconBg = HubWaterBrush,
            accentColor = Color(0xFF38BDF8),
            icon = { Text("◉", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White) },
            title = "Acqua",
            subtitle = "${currentWaterSnapshot.intakeMl} / ${currentWaterSnapshot.goalMl} ml oggi",
            trailingBadge = if (currentWaterSnapshot.goalReached) "FATTO" else null,
            trailingColor = Color(0xFF38BDF8),
            detail = if (currentWaterSnapshot.remindersEnabled) {
                "Promemoria ogni ${currentWaterSnapshot.reminderIntervalMinutes} min"
            } else {
                "Promemoria in pausa"
            },
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onNavigate("water")
            }
        )
        "tracker" -> {
            val isTrackerLive = state.selectedModuleId == "tracker" && isNotificationPosted
            HubModuleCard(
                iconBg = HubTrackerBrush,
                accentColor = Color(0xFFA78BFA),
                icon = {
                    Text(
                        com.dynamiccore.tracker.data.tracker.TrackerCatalog.glyphFor(trackerState.iconKey),
                        fontSize = 17.sp,
                        color = Color.White
                    )
                },
                title = "Tracker · ${trackerState.label}",
                subtitle = trackerState.expandedValueText,
                trailingBadge = when {
                    isTrackerLive -> "LIVE"
                    trackerState.isGoalReached -> "FATTO"
                    else -> null
                },
                trailingColor = if (isTrackerLive) Color(0xFF34C759) else Color(0xFFA78BFA),
                detail = "Passo +${trackerState.step}",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNavigate("tracker")
                }
            )
        }
        "anti-reels" -> HubModuleCard(
            iconBg = HubAntiReelsBrush,
            accentColor = Color(0xFFFB7185),
            icon = { Text("◉", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White) },
            title = "Anti-Reels & Shorts",
            subtitle = "${antiReelsState.blockedCount} blocchi oggi",
            trailingBadge = when {
                !antiReelsState.isBlockingEnabled -> "SPENTO"
                antiReelsState.isPaused -> "PAUSA"
                antiReelsState.isServiceRunning -> "ATTIVO"
                else -> null
            },
            trailingColor = when {
                !antiReelsState.isBlockingEnabled -> Color(0xFF94A3B8)
                antiReelsState.isPaused -> Color(0xFFF59E0B)
                else -> Color(0xFFFB7185)
            },
            detail = antiReelsState.lastBlockedApp.takeIf(String::isNotBlank)?.let {
                "Ultimo blocco · ${AntiReelsPreferences.appLabel(it)}"
            } ?: "Instagram · YouTube · Facebook · TikTok",
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onNavigate("anti-reels")
            }
        )
    }
}

@Composable
private fun HubModuleCard(
    iconBg: Brush,
    accentColor: Color,
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    detail: String,
    trailingBadge: String? = null,
    trailingColor: Color = Color(0xFF34C759),
    onClick: () -> Unit
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        token = LiquidGlassTokens.RegularGlass,
        shape = HubModuleCardShape,
        accentTintColor = accentColor.copy(alpha = 0.14f),
        pressedScale = 0.985f,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            HubSquircleBadge(iconBg, icon)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.25).sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (trailingBadge != null) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFF0A0F1A).copy(alpha = 0.35f))
                                .background(trailingColor.copy(alpha = 0.16f))
                                .border(0.6.dp, trailingColor.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(trailingColor)
                            )
                            Text(
                                text = trailingBadge,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp,
                                color = Color.White
                            )
                        }
                    }
                }

                Text(
                    text = subtitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (-0.15).sp,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = detail,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.54f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HubChevron()
        }
    }
}

@Composable
private fun HubGlassGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        token = LiquidGlassTokens.RegularGlass,
        shape = HubCardShape,
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun HubInsetDivider(startPadding: Dp = 66.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startPadding)
            .height(0.5.dp)
            .background(Color.White.copy(alpha = 0.12f))
    )
}

@Composable
private fun HubSquircleBadge(
    brush: Brush,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(HubBadgeShape)
            .background(brush)
            .border(0.5.dp, Color.White.copy(alpha = 0.30f), HubBadgeShape),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun IOSModuleRow(
    iconBg: Brush,
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    detail: String,
    trailingBadge: String? = null,
    trailingColor: Color = Color(0xFF34C759),
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidPressEffect(pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        HubSquircleBadge(iconBg, icon)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.25).sp,
                    color = Color.White
                )
                if (trailingBadge != null) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF0A0F1A).copy(alpha = 0.35f))
                            .background(trailingColor.copy(alpha = 0.16f))
                            .border(0.6.dp, trailingColor.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(trailingColor)
                        )
                        Text(
                            text = trailingBadge,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            color = Color.White
                        )
                    }
                }
            }

            Text(
                text = subtitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.15).sp,
                color = Color.White.copy(alpha = 0.86f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = detail,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.50f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        HubChevron()
    }
}

@Composable
private fun HubChevron() {
    Text(
        text = "›",
        fontSize = 22.sp,
        fontWeight = FontWeight.Medium,
        color = Color.White.copy(alpha = 0.36f),
        modifier = Modifier.offset(y = (-1).dp)
    )
}

@Composable
private fun HubSwitchGlyph() {
    Box(
        modifier = Modifier
            .size(18.dp)
            .drawWithCache {
                val strokeW = 1.8.dp.toPx()
                val yTop = size.height * 0.34f
                val yBot = size.height * 0.66f
                val left = size.width * 0.20f
                val right = size.width * 0.80f
                val arrow = size.width * 0.16f
                onDrawBehind {
                    drawLine(Color.White, Offset(left, yTop), Offset(right, yTop), strokeW, StrokeCap.Round)
                    drawLine(Color.White, Offset(right - arrow, yTop - arrow), Offset(right, yTop), strokeW, StrokeCap.Round)
                    drawLine(Color.White, Offset(right - arrow, yTop + arrow), Offset(right, yTop), strokeW, StrokeCap.Round)
                    drawLine(Color.White, Offset(right, yBot), Offset(left, yBot), strokeW, StrokeCap.Round)
                    drawLine(Color.White, Offset(left + arrow, yBot - arrow), Offset(left, yBot), strokeW, StrokeCap.Round)
                    drawLine(Color.White, Offset(left + arrow, yBot + arrow), Offset(left, yBot), strokeW, StrokeCap.Round)
                }
            }
    )
}

private fun readinessSummary(readiness: SetupReadiness): String = buildList {
    if (!readiness.notificationsGranted) add("Notifiche")
    if (!readiness.notificationListenerEnabled) add("Notification Listener")
    if (!readiness.batteryUnrestricted) add("Batteria senza restrizioni")
}.joinToString(" · ")

private fun moduleLabel(id: String): String = when (id) {
    "lyrics" -> "Musica"
    "football" -> "Partita"
    "location" -> "Luoghi"
    "weather" -> "Meteo"
    "water" -> "Acqua"
    "tracker" -> "Tracker"
    "anti-reels" -> "Anti-Reels & Shorts"
    else -> id
}

private fun moduleRouteId(id: String): String = when (id) {
    "lyrics" -> "music"
    else -> id
}

private fun moduleAccentColor(id: String): Color = when (id) {
    "lyrics" -> Color(0xFFFF375F)
    "football" -> Color(0xFF30D158)
    "location" -> Color(0xFF60A5FA)
    "weather" -> Color(0xFF22D3EE)
    "water" -> Color(0xFF38BDF8)
    "tracker" -> Color(0xFFA78BFA)
    "anti-reels" -> Color(0xFFFB7185)
    else -> Color(0xFF60A5FA)
}

private fun matchScore(match: LiveMatch): String =
    "${match.homeCode} ${match.homeScore} – ${match.awayScore} ${match.awayCode}"