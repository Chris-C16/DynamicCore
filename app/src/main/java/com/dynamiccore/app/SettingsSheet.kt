package com.dynamiccore.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.bitchord.island.PreferredPlayer
import com.bitchord.island.TargetFps as LyricsTargetFps
import com.dynamiccore.core.DynamicGlassCard
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassPreset
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.liquidPressEffect
import com.dynamiccore.location.LocationScreen
import com.dynamiccore.onboarding.PermissionsSetupScreen
import com.livematch.island.AppPreferences as FootballPreferences
import com.livematch.island.TargetFps as FootballTargetFps
import com.livematch.island.engine.MatchStateRepository
import java.text.DateFormat
import java.util.Date

private val settingsSections = listOf("Generale", "Musica", "Partita", "Luoghi")

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SettingsSheet(
    initialSection: String,
    onDismiss: () -> Unit
) {
    val initialIndex = settingsSections.indexOf(initialSection).coerceAtLeast(0)
    var selectedIndex by rememberSaveable(initialSection) { mutableIntStateOf(initialIndex) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = Color.Black.copy(alpha = 0.46f),
        dragHandle = null
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            preset = LiquidGlassPreset.CardGlass,
            contentAlignment = Alignment.TopStart
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 8.dp)
            ) {
                // Barra di trascinamento superiore (Indicator pill)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.15f)
                            .height(4.dp)
                            .padding(vertical = 2.dp)
                    ) {
                        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                            drawRect(color = Color.White.copy(alpha = 0.35f))
                        }
                    }
                }

                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        "Impostazioni",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = LiquidGlassPalette.PrimaryText
                    )
                    Text(
                        "PERSONALIZZA LA TUA ESPERIENZA",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.1.sp,
                        color = LiquidGlassPalette.MutedText
                    )
                }

                Spacer(Modifier.height(8.dp))

                PrimaryTabRow(
                    selectedTabIndex = selectedIndex,
                    containerColor = Color.Transparent,
                    contentColor = LiquidGlassPalette.PrimaryText
                ) {
                    settingsSections.forEachIndexed { index, section ->
                        Tab(
                            selected = selectedIndex == index,
                            onClick = { selectedIndex = index },
                            text = { 
                                Text(
                                    section, 
                                    maxLines = 1,
                                    color = if (selectedIndex == index) {
                                        LiquidGlassPalette.PrimaryText
                                    } else {
                                        LiquidGlassPalette.MutedText
                                    }
                                ) 
                            }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    when (selectedIndex) {
                        0 -> PermissionsSetupScreen(Modifier.fillMaxHeight())
                        1 -> MusicSettingsPanel()
                        2 -> FootballSettingsPanel()
                        else -> LocationScreen(Modifier.fillMaxHeight())
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicSettingsPanel() {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val player by LyricsPreferences.preferredPlayer.collectAsState()
    val offsetMs by LyricsPreferences.defaultSyncOffsetMs.collectAsState()
    val fps by LyricsPreferences.targetFps.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxHeight().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 32.dp)
    ) {
        item {
            SettingsSectionLabel("RIPRODUZIONE")
        }
        item {
            DynamicGlassCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Player predefinito", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PreferredPlayer.entries.forEach { option ->
                            val interactionSource = remember { MutableInteractionSource() }
                            FilterChip(
                                modifier = Modifier.liquidPressEffect(
                                    interactionSource = interactionSource,
                                    pressedScale = 0.90f
                                ),
                                interactionSource = interactionSource,
                                selected = player == option,
                                onClick = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    LyricsPreferences.setPreferredPlayer(context, option)
                                },
                                label = { Text(option.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color.White.copy(alpha = 0.05f),
                                    selectedContainerColor = Color.White.copy(alpha = 0.22f),
                                    labelColor = Color.White.copy(alpha = 0.8f),
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsSectionLabel("SINCRONIZZAZIONE")
        }
        item {
            DynamicGlassCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Sincronizzazione testi", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text("Offset ${if (offsetMs >= 0L) "+" else ""}${"%.1f".format(offsetMs / 1000f)} s", color = Color.White.copy(alpha = 0.7f))
                    Slider(
                        value = offsetMs.toFloat() / 1000f,
                        onValueChange = { value ->
                            LyricsPreferences.setDefaultSyncOffsetMs(context, (value * 1000f).toLong())
                        },
                        valueRange = -5f..5f
                    )
                }
            }
        }
        item {
            SettingsSectionLabel("INTERFACCIA")
        }
        item {
            DynamicGlassCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Frequenza interfaccia", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LyricsTargetFps.entries.forEach { option ->
                            val interactionSource = remember { MutableInteractionSource() }
                            FilterChip(
                                modifier = Modifier.liquidPressEffect(
                                    interactionSource = interactionSource,
                                    pressedScale = 0.90f
                                ),
                                interactionSource = interactionSource,
                                selected = fps == option,
                                onClick = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    LyricsPreferences.setTargetFps(context, option)
                                    FootballPreferences.setTargetFps(
                                        context,
                                        FootballTargetFps.fromFps(option.fps)
                                    )
                                },
                                label = { Text(option.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color.White.copy(alpha = 0.05f),
                                    selectedContainerColor = Color.White.copy(alpha = 0.22f),
                                    labelColor = Color.White.copy(alpha = 0.8f),
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FootballSettingsPanel() {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val fps by FootballPreferences.targetFps.collectAsState()
    val goalSeconds by FootballPreferences.goalHighlightSeconds.collectAsState()
    val rawLogs by MatchStateRepository.rawLogs.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxHeight().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 32.dp)
    ) {
        item {
            SettingsSectionLabel("PREFERENZE PARTITA")
        }
        item {
            DynamicGlassCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Frequenza interfaccia", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FootballTargetFps.entries.forEach { option ->
                            val interactionSource = remember { MutableInteractionSource() }
                            FilterChip(
                                modifier = Modifier.liquidPressEffect(
                                    interactionSource = interactionSource,
                                    pressedScale = 0.90f
                                ),
                                interactionSource = interactionSource,
                                selected = fps == option,
                                onClick = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    FootballPreferences.setTargetFps(context, option)
                                    LyricsPreferences.setTargetFps(
                                        context,
                                        LyricsTargetFps.fromFps(option.fps)
                                    )
                                },
                                label = { Text(option.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color.White.copy(alpha = 0.05f),
                                    selectedContainerColor = Color.White.copy(alpha = 0.22f),
                                    labelColor = Color.White.copy(alpha = 0.8f),
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                    }
                    Text("Durata avvisi goal: ${goalSeconds}s", color = Color.White.copy(alpha = 0.7f))
                    Slider(
                        value = goalSeconds.toFloat(),
                        onValueChange = {
                            FootballPreferences.setGoalHighlightSeconds(context, it.toInt())
                        },
                        valueRange = FootballPreferences.MIN_GOAL_HIGHLIGHT_SECONDS.toFloat()..
                            FootballPreferences.MAX_GOAL_HIGHLIGHT_SECONDS.toFloat(),
                        steps = FootballPreferences.MAX_GOAL_HIGHLIGHT_SECONDS -
                            FootballPreferences.MIN_GOAL_HIGHLIGHT_SECONDS - 1
                    )
                }
            }
        }
        item {
            SettingsSectionLabel("ATTIVITÀ RECENTE")
        }
        item {
            Text(
                "Log notifiche Diretta / Flashscore",
                style = MaterialTheme.typography.titleMedium,
                color = LiquidGlassPalette.PrimaryText
            )
        }
        if (rawLogs.isEmpty()) {
            item { Text("Nessun evento registrato.", color = Color.White.copy(alpha = 0.6f)) }
        } else {
            items(rawLogs.take(20)) { entry ->
                DynamicGlassCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            DateFormat.getTimeInstance().format(Date(entry.timestampMs)),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.5f)
                        )
                        Text(entry.title.ifBlank { entry.packageName }, style = MaterialTheme.typography.titleSmall, color = Color.White)
                        Text(entry.parseOutcome, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun SettingsSectionLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            letterSpacing = 1.1.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = LiquidGlassPalette.SecondaryText.copy(alpha = 0.62f),
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}