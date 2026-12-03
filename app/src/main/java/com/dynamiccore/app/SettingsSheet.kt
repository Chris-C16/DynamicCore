package com.dynamiccore.app

import android.app.Activity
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.bitchord.island.BitChordListenerService
import com.bitchord.island.BitChordQualityAccessibilityService
import com.bitchord.island.LyricsPlaybackStore
import com.bitchord.island.PreferredPlayer
import com.bitchord.island.TargetFps as LyricsTargetFps
import com.bitchord.island.openAccessibilitySettings
import com.bitchord.island.openAppInfoSettings
import com.bitchord.island.openAppNotificationSettings
import com.bitchord.island.openNotificationListenerSettings
import com.bitchord.island.rememberFrameRateTelemetry
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.ui.glass.LiquidGlassLayerHost
import com.dynamiccore.core.ui.glass.LiquidGlassPreset
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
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
import com.livematch.island.engine.MatchStateRepository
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

private enum class IOSSettingsRoute(val title: String) {
    ROOT("Impostazioni"),
    SYSTEM("Sistema & Permessi"),
    DIAGNOSTICS("Diagnostica"),
    MUSIC("Musica & Testi"),
    FOOTBALL("Partita & Live Island"),
    LOCATION("Luoghi & Cerchia"),
    WATER("Acqua & Promemoria")
}

private fun initialRouteForSection(section: String): IOSSettingsRoute = when (section) {
    "Musica" -> IOSSettingsRoute.MUSIC
    "Partita" -> IOSSettingsRoute.FOOTBALL
    "Luoghi" -> IOSSettingsRoute.LOCATION
    "Acqua" -> IOSSettingsRoute.WATER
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
                    .background(Color(0xFF04060B).copy(alpha = 0.54f))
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
            LiquidGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.93f)
                    .padding(horizontal = 8.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
                shape = RoundedCornerShape(36.dp),
                tintColor = Color(0xFF0A0D14).copy(alpha = 0.68f),
                preset = LiquidGlassPreset.SheetGlass,
                contentAlignment = Alignment.TopStart
            ) {
                LiquidGlassLayerHost(
                    modifier = Modifier.fillMaxSize(),
                    backgroundContent = {
                        AnimatedContent(
                            targetState = route,
                            transitionSpec = {
                                val forward = targetState != IOSSettingsRoute.ROOT &&
                                    !(initialState == IOSSettingsRoute.DIAGNOSTICS && targetState == IOSSettingsRoute.SYSTEM)
                                if (forward) {
                                    (slideInHorizontally { it / 3 } + fadeIn(tween(200))) togetherWith
                                        (slideOutHorizontally { -it / 4 } + fadeOut(tween(160)))
                                } else {
                                    (slideInHorizontally { -it / 3 } + fadeIn(tween(200))) togetherWith
                                        (slideOutHorizontally { it / 4 } + fadeOut(tween(160)))
                                }
                            },
                            label = "iosSettingsNavigation"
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
                                IOSSettingsRoute.LOCATION -> Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = 64.dp)
                                ) {
                                    LocationScreen(
                                        modifier = Modifier.fillMaxSize(),
                                        onDisableModule = {
                                            ModuleLifecycleManager.setModuleEnabled(sheetContext, "location", false)
                                            route = IOSSettingsRoute.ROOT
                                        }
                                    )
                                }
                                IOSSettingsRoute.WATER -> IOSWaterSettingsPage()
                            }
                        }
                    },
                    overlayContent = {
                        IOSNavigationHeader(
                            title = route.title,
                            showBack = route != IOSSettingsRoute.ROOT,
                            onBack = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                route = if (route == IOSSettingsRoute.DIAGNOSTICS) {
                                    IOSSettingsRoute.SYSTEM
                                } else {
                                    IOSSettingsRoute.ROOT
                                }
                            },
                            onDone = closeSheet,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                )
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
            .background(
                Brush.verticalGradient(
                    0f to Color(0xFF0A0D14).copy(alpha = 0.82f),
                    0.75f to Color(0xFF0A0D14).copy(alpha = 0.52f),
                    1f to Color.Transparent
                )
            )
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
            if (showBack) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .height(34.dp),
                    shape = CircleShape,
                    tintColor = Color.White.copy(alpha = 0.08f),
                    preset = LiquidGlassPreset.FloatingGlass,
                    pressedScale = 0.94f,
                    onClick = onBack
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "‹",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF60A5FA),
                            modifier = Modifier.offset(y = (-1).dp)
                        )
                        Text(
                            text = "Impostazioni",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = (-0.2).sp,
                            color = Color(0xFF60A5FA)
                        )
                    }
                }
            }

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

            LiquidGlassSurface(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .height(34.dp),
                shape = CircleShape,
                tintColor = Color.White.copy(alpha = 0.10f),
                preset = LiquidGlassPreset.FloatingGlass,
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

    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val readiness = remember(resumeTick) { readSetupReadiness(context) }
    val accConnected by BitChordQualityAccessibilityService.isServiceConnected.collectAsState()
    val bitChordQualityOk = remember(accConnected, resumeTick) {
        accConnected || BitChordQualityAccessibilityService.isAccessibilityServiceEnabled(context)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 68.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Text(
                text = "Impostazioni",
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.8).sp,
                color = Color.White,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }

        item {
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
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF38BDF8), Color(0xFF6366F1), Color(0xFFA855F7))
                                )
                            ),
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

        item {
            IOSSectionColumn(header = "MODULI & FUNZIONI") {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF64748B), Color(0xFF334155))),
                    icon = { IOSGearGlyph() },
                    title = "Sistema & Permessi",
                    value = if (readiness.isReady) "Attivo" else "Richiesto",
                    valueColor = if (readiness.isReady) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { onNavigate(IOSSettingsRoute.SYSTEM) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFFFF375F), Color(0xFFEC4899))),
                    icon = { Text("♫", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Musica & Testi",
                    value = player.label,
                    onClick = { onNavigate(IOSSettingsRoute.MUSIC) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF059669))),
                    icon = { Text("⚽", fontSize = 14.sp) },
                    title = "Partita & Live Island",
                    value = "${goalSeconds}s",
                    onClick = { onNavigate(IOSSettingsRoute.FOOTBALL) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF5E5CE6), Color(0xFF3B82F6))),
                    icon = { Text("⌖", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) },
                    title = "Luoghi & Cerchia",
                    value = if (LocationPollingService.isRunning) "Attivo" else "In pausa",
                    onClick = { onNavigate(IOSSettingsRoute.LOCATION) }
                )
                IOSInsetDivider()
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF38BDF8))),
                    icon = { Text("💧", fontSize = 14.sp) },
                    title = "Acqua",
                    value = if (currentWater.remindersEnabled) "${currentWater.goalMl} ml" else "In pausa",
                    onClick = { onNavigate(IOSSettingsRoute.WATER) }
                )
            }
        }

        item {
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
                        IOSIconBadge(
                            Brush.linearGradient(listOf(Color(0xFFFF9F0A), Color(0xFFF97316)))
                        ) {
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

                    IOSSegmentedControl(
                        options = LyricsTargetFps.entries.map { it.label },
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
                        IOSIconBadge(
                            Brush.linearGradient(listOf(Color(0xFF32ADE6), Color(0xFF2563EB)))
                        ) {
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

                    IOSSlider(
                        value = offsetMs.toFloat() / 1000f,
                        valueRange = -5f..5f,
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

        item {
            IOSSectionColumn(header = "STATO SERVIZI") {
                IOSNavRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF34C759), Color(0xFF16A34A))),
                    icon = { IOSCheckGlyph() },
                    title = "Qualità audio BitChord",
                    value = if (bitChordQualityOk) "Attivo" else "Attiva",
                    valueColor = if (bitChordQualityOk) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { openAccessibilitySettings(context) }
                )
            }
        }

        item {
            IOSSectionColumn(
                header = "MODULI ATTIVI",
                footer = "I moduli disattivati vengono nascosti dalla barra inferiore, dall'Hub e dal ciclo ⇄ e arrestano i relativi servizi."
            ) {
                val modules = listOf(
                    Triple("lyrics", "Musica", Brush.linearGradient(listOf(Color(0xFFFF375F), Color(0xFFEC4899))) to "♫"),
                    Triple("football", "Partita", Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF059669))) to "⚽"),
                    Triple("location", "Luoghi", Brush.linearGradient(listOf(Color(0xFF5E5CE6), Color(0xFF3B82F6))) to "⌖"),
                    Triple("water", "Acqua", Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF38BDF8))) to "💧")
                )
                modules.forEachIndexed { index, (moduleId, label, badge) ->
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

        item {
            IOSSectionColumn(
                header = "AUTOMAZIONI SMART",
                footer = "Sinergia automatica tra moduli a costo zero in background."
            ) {
                IOSSwitchRow(
                    iconBg = Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF0284C7))),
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
                    iconBg = Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFF38BDF8))),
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
    val accConnected by BitChordQualityAccessibilityService.isServiceConnected.collectAsState()
    val accEnabled = remember(accConnected, resumeTick) {
        accConnected || BitChordQualityAccessibilityService.isAccessibilityServiceEnabled(context)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 68.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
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
                    iconBg = Brush.linearGradient(listOf(Color(0xFF30D158), Color(0xFF16A34A))),
                    icon = { Text("✦", fontSize = 14.sp, color = Color.White) },
                    title = "Accessibilità qualità BitChord",
                    value = if (accEnabled) "Attivo" else "Attiva",
                    valueColor = if (accEnabled) Color(0xFF86EFAC) else Color(0xFFFCD34D),
                    onClick = { openAccessibilitySettings(context) }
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

        item {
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

        item {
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

        item {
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
    val currentWater = waterSnapshot ?: remember(context) { WaterPreferences(context).snapshot() }

    LaunchedEffect(Unit) {
        DynamicCoreControlStore.refreshWakeups24h(context)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 68.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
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

        item {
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
            }
        }

        item {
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

        item {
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF34C759),
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.18f),
                uncheckedBorderColor = Color.Transparent
            )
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
    val player by LyricsPreferences.preferredPlayer.collectAsState()
    val offsetMs by LyricsPreferences.defaultSyncOffsetMs.collectAsState()
    val fps by LyricsPreferences.targetFps.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 68.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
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

        item {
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

                    IOSSlider(
                        value = offsetMs.toFloat() / 1000f,
                        valueRange = -5f..5f,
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

        item {
            IOSSectionColumn(header = "FREQUENZA ANIMAZIONI TESTI") {
                Box(modifier = Modifier.padding(14.dp)) {
                    IOSSegmentedControl(
                        options = LyricsTargetFps.entries.map { it.label },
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
            }
        }
    }
}

// ------------------------------------------------------------
// Sottopagina 3: Partita & Live Island
// ------------------------------------------------------------
@Composable
private fun IOSFootballSettingsPage() {
    val context = LocalContext.current
    val fps by FootballPreferences.targetFps.collectAsState()
    val goalSeconds by FootballPreferences.goalHighlightSeconds.collectAsState()
    val rawLogs by MatchStateRepository.rawLogs.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 68.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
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
                    IOSSlider(
                        value = goalSeconds.toFloat(),
                        valueRange = FootballPreferences.MIN_GOAL_HIGHLIGHT_SECONDS.toFloat()..
                            FootballPreferences.MAX_GOAL_HIGHLIGHT_SECONDS.toFloat(),
                        onValueChange = { value ->
                            FootballPreferences.setGoalHighlightSeconds(context, value.roundToInt())
                        }
                    )
                }
            }
        }

        item {
            IOSSectionColumn(header = "FREQUENZA INTERFACCIA") {
                Box(modifier = Modifier.padding(14.dp)) {
                    IOSSegmentedControl(
                        options = FootballTargetFps.entries.map { it.label },
                        selectedIndex = FootballTargetFps.entries.indexOf(fps).coerceAtLeast(0),
                        onSelect = { idx ->
                            val chosen = FootballTargetFps.entries[idx]
                            FootballPreferences.setTargetFps(context, chosen)
                            LyricsPreferences.setTargetFps(
                                context,
                                LyricsTargetFps.fromFps(chosen.fps)
                            )
                        }
                    )
                }
            }
        }

        item {
            IOSSectionColumn(header = "LOG NOTIFICHE DIRETTA / FLASHSCORE") {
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
private fun IOSWaterSettingsPage() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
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
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 68.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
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
                            color = Color(0xFF38BDF8)
                        )
                    }
                    IOSSegmentedControl(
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
                    Switch(
                        checked = remindersEnabled,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            remindersEnabled = it
                            validationMessage = null
                            savedMessage = null
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFF34C759),
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.18f),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF0284C7), Color(0xFF0EA5E9))
                        )
                    )
                    .border(0.75.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                    .liquidPressEffect(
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
                    )
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Salva impostazioni",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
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
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF04070D).copy(alpha = 0.42f))
            .border(0.65.dp, Color.White.copy(alpha = 0.16f), shape)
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
            cursorBrush = SolidColor(Color(0xFF38BDF8)),
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ------------------------------------------------------------
// Componenti UI puri stile Apple iOS 26
// ------------------------------------------------------------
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
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF151924).copy(alpha = 0.64f))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.08f),
                        Color.Transparent
                    )
                )
            )
            .border(
                BorderStroke(
                    0.65.dp,
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.30f),
                            Color.White.copy(alpha = 0.06f),
                            Color.White.copy(alpha = 0.16f)
                        )
                    )
                ),
                shape
            ),
        content = content
    )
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

@Composable
private fun IOSSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(12.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.28f))
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
            .padding(2.dp)
    ) {
        val slotWidth = maxWidth / options.size
        val density = LocalDensity.current
        val slotWidthPx = with(density) { slotWidth.toPx() }
        val offsetPx by animateFloatAsState(
            targetValue = slotWidthPx * selectedIndex,
            animationSpec = spring(
                dampingRatio = 0.68f,
                stiffness = Spring.StiffnessMedium
            ),
            label = "iosSegmentOffset"
        )

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetPx.roundToInt(), 0) }
                .width(slotWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.26f),
                            Color.White.copy(alpha = 0.13f)
                        )
                    )
                )
                .border(0.6.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val active = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (index != selectedIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(index)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        letterSpacing = (-0.15).sp,
                        color = if (active) Color.White else Color.White.copy(alpha = 0.68f)
                    )
                }
            }
        }
    }
}

@Composable
private fun IOSSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1.15f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "iosSliderThumb"
    )
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val f = (offset.x / w).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + f * span)
                }
            }
            .pointerInput(valueRange) {
                var dragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        dragX = offset.x
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val f = (dragX / w).coerceIn(0f, 1f)
                        onValueChange(valueRange.start + f * span)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val f = (dragX / w).coerceIn(0f, 1f)
                        onValueChange(valueRange.start + f * span)
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val knobSize = 24.dp
        val travel = (maxWidth - knobSize).coerceAtLeast(0.dp)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
        )

        Box(
            modifier = Modifier
                .width(knobSize / 2 + travel * fraction)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White)
        )

        Box(
            modifier = Modifier
                .offset(x = travel * fraction)
                .graphicsLayer {
                    scaleX = thumbScale
                    scaleY = thumbScale
                }
                .size(knobSize)
                .clip(CircleShape)
                .background(Color.White)
                .border(0.5.dp, Color.Black.copy(alpha = 0.12f), CircleShape)
        )
    }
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
        listOf(
            -100L to "-0.10s",
            -10L to "-0.01s",
            10L to "+0.01s",
            100L to "+0.10s"
        ).forEach { (deltaMs, label) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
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
    Canvas(modifier = Modifier.size(16.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = size.minDimension * 0.44f
        val innerR = size.minDimension * 0.18f
        val strokeW = 1.7.dp.toPx()

        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            drawLine(
                Color.White,
                Offset(cx + (outerR * 0.70f * cos(angle)).toFloat(), cy + (outerR * 0.70f * sin(angle)).toFloat()),
                Offset(cx + (outerR * cos(angle)).toFloat(), cy + (outerR * sin(angle)).toFloat()),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
        drawCircle(Color.White, radius = outerR * 0.66f, style = Stroke(width = strokeW))
        drawCircle(Color.White, radius = innerR, style = Stroke(width = strokeW * 0.9f))
    }
}

@Composable
private fun IOSCheckGlyph(color: Color = Color.White) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.18f, size.height * 0.52f)
            lineTo(size.width * 0.42f, size.height * 0.76f)
            lineTo(size.width * 0.84f, size.height * 0.26f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}