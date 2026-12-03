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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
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
import com.dynamiccore.core.ui.glass.LiquidGlassLayerHost
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassPreset
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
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

private val HubCardShape = RoundedCornerShape(24.dp)
private val HubBadgeShape = RoundedCornerShape(11.dp)
private val HubCardTintColor = LiquidGlassPalette.Surface.copy(alpha = 0.08f)
private val HubOverlayPillTint = Color(0xFF0D111A).copy(alpha = 0.14f)
private val HubAlertBrush = Brush.linearGradient(listOf(Color(0xFFFF9F0A), Color(0xFFF97316)))
private val HubMusicBrush = Brush.linearGradient(listOf(Color(0xFFFF375F), Color(0xFFEC4899)))
private val HubFootballBrush = Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF059669)))
private val HubLocationBrush = Brush.linearGradient(listOf(Color(0xFF5E5CE6), Color(0xFF3B82F6)))
private val HubWaterBrush = Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF38BDF8)))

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
    val statusText by remember {
        derivedStateOf {
            if (state.activeAlert != null) {
                "Avviso prioritario · ${moduleLabel(state.selectedModuleId)}"
            } else {
                "HyperIsland attiva · ${moduleLabel(state.selectedModuleId)}"
            }
        }
    }
    val statusColor by remember {
        derivedStateOf {
            if (state.activeAlert != null) LiquidGlassPalette.Accent else Color(0xFF34C759)
        }
    }

    LiquidGlassLayerHost(
        modifier = Modifier.fillMaxSize(),
        backgroundContent = {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 116.dp,
                    bottom = 112.dp,
                    start = 18.dp,
                    end = 18.dp
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp)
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

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "LIVE ISLAND",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.padding(start = 16.dp)
                        )

                        HubGlassGroup {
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
                                                text = if (isAlertActive) {
                                                    "AVVISO LIVE · ${moduleLabel(state.selectedModuleId).uppercase()}"
                                                } else {
                                                    "HYPERISLAND · ${moduleLabel(state.selectedModuleId).uppercase()}"
                                                },
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 0.5.sp,
                                                color = Color(0xFF60A5FA)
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
                                            shape = CircleShape,
                                            tintColor = Color.White.copy(alpha = 0.10f),
                                            preset = LiquidGlassPreset.FloatingGlass,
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
                                        text = moduleLabel(state.selectedModuleId),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "hub_modules") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "I TUOI MODULI",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.padding(start = 16.dp)
                        )

                        HubGlassGroup {
                            val activeModuleIds = listOf("lyrics", "football", "location", "water")
                                .filter { it in enabledModules }
                            if (activeModuleIds.isEmpty()) {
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
                            } else {
                                activeModuleIds.forEachIndexed { idx, id ->
                                    if (idx > 0) HubInsetDivider()
                                    when (id) {
                                        "lyrics" -> IOSModuleRow(
                                            iconBg = HubMusicBrush,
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
                                        "football" -> IOSModuleRow(
                                            iconBg = HubFootballBrush,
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
                                            IOSModuleRow(
                                                iconBg = HubLocationBrush,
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
                                        "water" -> IOSModuleRow(
                                            iconBg = HubWaterBrush,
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
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        overlayContent = {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LiquidGlassSurface(
                    modifier = Modifier.height(36.dp),
                    shape = CircleShape,
                    tintColor = HubOverlayPillTint,
                    preset = LiquidGlassPreset.FloatingGlass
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
                    shape = CircleShape,
                    tintColor = HubOverlayPillTint,
                    preset = LiquidGlassPreset.FloatingGlass,
                    pressedScale = 0.90f,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenSettings()
                    }
                ) {
                    HubGearGlyph()
                }
            }
        }
    )
}

@Composable
private fun HubGlassGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = HubCardShape,
        tintColor = HubCardTintColor,
        preset = LiquidGlassPreset.CardGlass,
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
                    LiquidGlassSurface(
                        shape = CircleShape,
                        tintColor = Color.White.copy(alpha = 0.08f),
                        accentTintColor = trailingColor,
                        preset = LiquidGlassPreset.FloatingGlass
                    ) {
                        Text(
                            text = trailingBadge,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            color = trailingColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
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
private fun HubGearGlyph() {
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
    "water" -> "Acqua"
    else -> id
}

private fun matchScore(match: LiveMatch): String =
    "${match.homeCode} ${match.homeScore} – ${match.awayScore} ${match.awayCode}"