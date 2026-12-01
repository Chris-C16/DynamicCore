package com.dynamiccore.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.bitchord.island.BitChordListenerService
import com.bitchord.island.LiquidGlassLyricsPlayerScreen
import com.bitchord.island.LyricsPlaybackStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.ui.glass.LiquidGlassBackdropLayout
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.ProvideLiquidGlassCompactWindow
import com.dynamiccore.location.LocationHomeScreen
import com.dynamiccore.onboarding.PermissionsSetupScreen
import com.dynamiccore.onboarding.readSetupReadiness
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.model.LiveMatch
import com.livematch.island.ui.HomeScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DynamicCoreHome() {
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.HUB) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf("Generale") }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var setupReadiness by remember { mutableStateOf(readSetupReadiness(context)) }
    val coordinator = HyperIslandCoordinator.shared
    val title by LyricsPlaybackStore.title.collectAsState()
    val artist by LyricsPlaybackStore.artist.collectAsState()
    val playing by LyricsPlaybackStore.isPlaying.collectAsState()
    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                setupReadiness = readSetupReadiness(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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

    if (!setupReadiness.isReady) {
        LiquidGlassBackdropLayout(
            modifier = Modifier.fillMaxSize(),
            content = { LiquidGlassAmbientBackground() },
            overlay = { PermissionsSetupScreen(Modifier.fillMaxSize()) }
        )
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compactWindow = maxHeight < 650.dp || maxWidth < 360.dp
            ProvideLiquidGlassCompactWindow(compactWindow) {
                LiquidGlassBackdropLayout(
                    modifier = Modifier.fillMaxSize(),
                    content = {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LiquidGlassAmbientBackground()
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(bottom = if (compactWindow) 66.dp else 82.dp)
                            ) {
                                when (selectedTab) {
                                    HomeTab.HUB -> HubScreen(
                                        onNavigate = { id ->
                                            selectedTab = HomeTab.entries.firstOrNull { it.id == id }
                                                ?: HomeTab.HUB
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
                                    HomeTab.LOCATION -> LocationHomeScreen(onOpenSettings = {
                                        settingsSection = "Luoghi"
                                        showSettings = true
                                    })
                                }
                            }
                        }
                    },
                    overlay = {
                        Box(Modifier.fillMaxSize()) {
                            FloatingLiquidTabBar(
                                selected = selectedTab,
                                onSelect = { selectedTab = it },
                                compactWindow = compactWindow,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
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
private fun LiquidGlassAmbientBackground() {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF090C12),
                        Color(0xFF111622),
                        Color(0xFF090C12)
                    )
                )
            )
    ) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = (-110).dp, y = 90.dp)
                .size(360.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF4F6FEA).copy(alpha = 0.42f), Color.Transparent)
                    ),
                    CircleShape
                )
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 130.dp, y = (-40).dp)
                .size(330.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF12A89B).copy(alpha = 0.30f), Color.Transparent)
                    ),
                    CircleShape
                )
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 190.dp)
                .size(420.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF754ED8).copy(alpha = 0.28f), Color.Transparent)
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
    modifier: Modifier = Modifier
) {
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 380.dp)
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 8.dp)
            .height(if (compactWindow) 52.dp else 64.dp)
            .clip(CircleShape),
        shape = CircleShape,
        tintColor = Color.White.copy(alpha = 0.08f)
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val slotWidth = maxWidth / HomeTab.entries.size
            val selectedOffset by animateDpAsState(
                targetValue = slotWidth * selected.ordinal,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f),
                label = "tabBubbleOffset"
            )
            Box(
                modifier = Modifier
                    .offset(x = selectedOffset)
                    .width(slotWidth)
                    .padding(4.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.13f))
            )
            Row(Modifier.fillMaxSize()) {
                HomeTab.entries.forEach { tab ->
                    val active = tab == selected
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(if (compactWindow) 52.dp else 64.dp)
                            .clip(CircleShape)
                            .clickable { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            tab.glyph,
                            color = if (active) Color.White else Color(0xFF9AA4B4),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            tab.label,
                            color = if (active) Color.White else Color(0xFF9AA4B4),
                            style = MaterialTheme.typography.labelSmall
                        )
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
