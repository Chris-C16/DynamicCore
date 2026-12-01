package com.dynamiccore.app

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bitchord.island.LyricsPlaybackStore
import com.dynamiccore.core.DynamicGlassCard
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.IslandContent
import com.dynamiccore.core.ui.DynamicCoreHeader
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
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            DynamicCoreHeader(
                title = "DynamicCore",
                subtitle = "Un solo spazio per ciò che conta",
                onOpenSettings = onOpenSettings
            )
        }
        readiness?.takeIf { !it.isReady }?.let { missing ->
            item {
                DynamicGlassCard(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings)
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
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (state.activeAlert != null) "LIVE ISLAND · PRIORITÀ ALTA"
                            else "LIVE ISLAND · ${moduleLabel(state.selectedModuleId).uppercase()}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.activeAlert != null) Color(0xFFFFC078) else MaterialTheme.colorScheme.primary
                        )
                        Text(shownContent?.title ?: "In attesa di attività", style = MaterialTheme.typography.titleLarge)
                        Text(
                            shownContent?.subtitle?.takeIf(String::isNotBlank)
                                ?: "Gli eventi live sostituiscono per pochi secondi lo stato base.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.modules.size > 1) {
                        Box(
                            modifier = Modifier.size(46.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(Color(0xFF111622))
                                    .border(0.8.dp, Color(0x24FFFFFF), CircleShape)
                                    .clickable {
                                        val next = state.modules[(selectedIndex + 1) % state.modules.size]
                                        HyperIslandNotificationRouter.shared.switchToModule(next)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("⇄", color = Color.White, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                "I tuoi moduli",
                style = MaterialTheme.typography.titleLarge,
                color = Color(0xFFF5F7FA)
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ModuleCard(
                    modifier = Modifier.weight(1f),
                    icon = "♫",
                    title = "Musica",
                    subtitle = title.takeIf(String::isNotBlank) ?: "In attesa del player",
                    detail = artist.takeIf(String::isNotBlank) ?: if (playing) "In riproduzione" else "Testi sincronizzati",
                    onClick = { onNavigate("music") }
                )
                ModuleCard(
                    modifier = Modifier.weight(1f),
                    icon = "⚽",
                    title = "Partita",
                    subtitle = activeMatch?.let(::matchScore) ?: "Aggancia partita",
                    detail = activeMatch?.let { "${it.competitionName} · ${it.latestEventSummary()}" }
                        ?: "Diretta, Flashscore e simulatore",
                    onClick = { onNavigate("football") }
                )
            }
        }
        item {
            ModuleCard(
                modifier = Modifier.fillMaxWidth(),
                icon = "⌖",
                title = "Luoghi",
                subtitle = location?.let { "${it.members.size} persone nella cerchia" } ?: "Configura Life360 o usa Mock",
                detail = if (com.dynamiccore.location.LocationPollingService.isRunning) {
                    "Geofencing locale attivo"
                } else {
                    "Monitoraggio in pausa"
                },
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
    onClick: () -> Unit
) {
    DynamicGlassCard(modifier = modifier.clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(icon, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
            Text(detail, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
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
