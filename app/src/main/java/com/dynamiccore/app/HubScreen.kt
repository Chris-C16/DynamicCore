package com.dynamiccore.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchord.island.LyricsPlaybackStore
import com.dynamiccore.core.DynamicGlassCard
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.ui.DynamicCoreHeader
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.location.Life360Repository
import com.dynamiccore.location.LocationSnapshot
import com.dynamiccore.onboarding.SetupReadiness
import com.dynamiccore.onboarding.readSetupReadiness
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.model.LiveMatch
import kotlinx.coroutines.launch

@Composable
fun HubScreen(onNavigate: (String) -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val coordinator = HyperIslandCoordinator.shared
    val state by coordinator.state.collectAsState()
    val title by LyricsPlaybackStore.title.collectAsState()
    val artist by LyricsPlaybackStore.artist.collectAsState()
    val playing by LyricsPlaybackStore.isPlaying.collectAsState()
    val matches by MatchStateRepository.matches.collectAsState()
    val activeMatchId by MatchStateRepository.activeMatchId.collectAsState()
    val activeMatch = matches.firstOrNull { it.id == activeMatchId } ?: matches.firstOrNull()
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 20.dp,
            top = 18.dp,
            end = 20.dp,
            bottom = 22.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            DynamicCoreHeader(
                title = "DynamicCore",
                subtitle = "Un solo spazio per ciò che conta",
                onOpenSettings = onOpenSettings,
                status = if (state.activeAlert != null) {
                    "Avviso prioritario · ${moduleLabel(state.selectedModuleId)}"
                } else {
                    "HyperIsland attiva · ${moduleLabel(state.selectedModuleId)}"
                },
                statusColor = if (state.activeAlert != null) {
                    LiquidGlassPalette.Accent
                } else {
                    LiquidGlassPalette.Success
                }
            )
        }
        readiness?.takeIf { !it.isReady }?.let { missing ->
            item {
                DynamicGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenSettings
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("Completa la configurazione", style = MaterialTheme.typography.titleMedium)
                        Text(
                            readinessSummary(missing),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Apri impostazioni →", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        item {
            val shownContent = state.activeAlert?.content ?: state.moduleContent[state.selectedModuleId]
            val selectedIndex = state.modules.indexOf(state.selectedModuleId).coerceAtLeast(0)
            DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                if (state.activeAlert != null) "HYPERISLAND · AVVISO LIVE"
                                else "HYPERISLAND · ${moduleLabel(state.selectedModuleId).uppercase()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = LiquidGlassPalette.Accent
                            )
                            Text(
                                shownContent?.title ?: "In attesa di attività",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                shownContent?.subtitle?.takeIf(String::isNotBlank)
                                    ?: "Gli eventi live aggiornano qui il contenuto.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state.modules.size > 1) {
                            LiquidGlassSurface(
                                modifier = Modifier.size(46.dp),
                                shape = CircleShape,
                                preset = com.dynamiccore.core.ui.glass.LiquidGlassPreset.FloatingGlass,
                                onClick = {
                                    val next = state.modules[(selectedIndex + 1) % state.modules.size]
                                    HyperIslandNotificationRouter.shared.switchToModule(next)
                                }
                            ) {
                                Text("⇄", color = Color.White, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color.White.copy(alpha = 0.08f))
                    )
                    Text(
                        if (state.activeAlert != null) "Evento in evidenza"
                        else "Stato base · ${moduleLabel(state.selectedModuleId)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            Text(
                "I TUOI MODULI",
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = LiquidGlassPalette.SecondaryText.copy(alpha = 0.72f),
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        item {
            ModuleCard(
                modifier = Modifier.fillMaxWidth(),
                icon = "♫",
                title = "Musica",
                subtitle = title.takeIf(String::isNotBlank) ?: "In attesa del player",
                detail = artist.takeIf(String::isNotBlank)
                    ?: if (playing) "In riproduzione" else "Testi sincronizzati",
                accent = LiquidGlassPalette.Accent,
                onClick = { onNavigate("music") }
            )
        }
        item {
            ModuleCard(
                modifier = Modifier.fillMaxWidth(),
                icon = "⚽",
                title = "Partita",
                subtitle = activeMatch?.let(::matchScore) ?: "Aggancia partita",
                detail = activeMatch?.let { "${it.competitionName} · ${it.latestEventSummary()}" }
                    ?: "Diretta, Flashscore e simulatore",
                accent = Color(0xFFB7C7D9),
                onClick = { onNavigate("football") }
            )
        }
        item {
            ModuleCard(
                modifier = Modifier.fillMaxWidth(),
                icon = "⌖",
                title = "Luoghi",
                subtitle = location?.let { "${it.members.size} persone nella cerchia" }
                    ?: "Configura Life360 o usa Mock",
                detail = if (com.dynamiccore.location.LocationPollingService.isRunning) {
                    "Geofencing locale attivo"
                } else {
                    "Monitoraggio in pausa"
                },
                accent = LiquidGlassPalette.Success,
                onClick = { onNavigate("location") }
            )
        }
    }
}

@Composable
private fun ModuleCard(
    modifier: Modifier,
    icon: String,
    title: String,
    subtitle: String,
    detail: String,
    accent: Color,
    onClick: () -> Unit
) {
    DynamicGlassCard(modifier = modifier, onClick = onClick) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.10f))
                        .border(1.dp, accent.copy(alpha = 0.20f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(icon, color = accent, style = MaterialTheme.typography.titleLarge)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        subtitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text("›", color = LiquidGlassPalette.MutedText, style = MaterialTheme.typography.headlineSmall)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 13.dp, bottom = 10.dp)
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.07f))
            )
            Text(
                detail,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

private fun readinessSummary(readiness: SetupReadiness): String = buildList {
    if (!readiness.notificationsGranted) add("Notifiche")
    if (!readiness.notificationListenerEnabled) add("Notification Listener e impostazioni limitate")
    if (!readiness.batteryUnrestricted) add("Batteria senza restrizioni")
}.joinToString(" · ")

private fun moduleLabel(id: String): String = when (id) {
    "lyrics" -> "Musica"
    "football" -> "Partita"
    "location" -> "Luoghi"
    else -> id
}

private fun matchScore(match: LiveMatch): String =
    "${match.homeCode} ${match.homeScore} – ${match.awayScore} ${match.awayCode}"
