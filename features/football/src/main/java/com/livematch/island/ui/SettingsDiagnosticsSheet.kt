package com.livematch.island.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.livematch.island.crests.Big5ClubProfile
import com.livematch.island.crests.Big5ClubRegistry
import com.livematch.island.crests.Big5League
import com.livematch.island.engine.MatchSimulator
import com.livematch.island.engine.SimulatorConfig
import com.livematch.island.island.Big5GoalCelebrationRenderer
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dynamiccore.core.ui.glass.LiquidGlassSlider
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassSwitch
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.liquidPressEffect
import com.livematch.island.AppPreferences
import com.livematch.island.PillDisplayMode
import com.livematch.island.TargetFps
import com.livematch.island.crests.TeamCrestRepository
import com.livematch.island.engine.DirettaListenerService
import com.livematch.island.engine.InstalledAppInfo
import com.livematch.island.engine.MatchStateRepository
import com.livematch.island.engine.SourceAppMatcher
import com.livematch.island.island.MatchIslandForegroundService
import com.livematch.island.island.MatchIslandPayloadBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDiagnosticsSheet(
    font: FontFamily,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val composeView = LocalView.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val serviceConnected by DirettaListenerService.isServiceConnected.collectAsState()
    val sourceFilter by AppPreferences.sourcePackageFilter.collectAsState()
    val silenceDuplicate by AppPreferences.silenceDuplicate.collectAsState()
    val rightNoCrest by AppPreferences.rightSideNoCrestFallback.collectAsState()
    val pillDisplayMode by AppPreferences.pillDisplayMode.collectAsState()
    val goalHighlightSecs by AppPreferences.goalHighlightSeconds.collectAsState()
    val shaderStatus by LiquidGlassDiagnostics.shaderStatus.collectAsState()
    val shaderSafeMode by AppPreferences.shaderSafeMode.collectAsState()
    val lastCrash by AppPreferences.lastUncaughtCrash.collectAsState()
    val rawLogs by MatchStateRepository.rawLogs.collectAsState()
    val activeMatches by MatchStateRepository.matches.collectAsState()
    val liveJsonPreview by AppPreferences.lastIslandJsonPreview.collectAsState()

    val postNotifOk = DirettaListenerService.areNotificationsEnabled(context)
    val listenerGranted = DirettaListenerService.isNotificationAccessGranted(context)
    val batteryOk = DirettaListenerService.isIgnoringBatteryOptimizations(context)

    var cacheRefreshTick by remember { mutableIntStateOf(0) }
    val cachedCrestCount = remember(cacheRefreshTick, activeMatches) {
        TeamCrestRepository.cacheCount(context)
    }

    val installedApps by produceState<List<InstalledAppInfo>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.IO) {
            SourceAppMatcher.listInstalledCandidateApps(context)
        }
    }

    val formattedJsonPreview = remember(liveJsonPreview, activeMatches, rightNoCrest, pillDisplayMode) {
        val raw = liveJsonPreview.ifBlank {
            val active = MatchStateRepository.getActiveMatch()
            if (active != null) {
                val now = System.currentTimeMillis()
                MatchIslandPayloadBuilder.buildPayload(
                    match = active,
                    nowMs = now,
                    rightSideNoCrestFallback = rightNoCrest,
                    enableFloat = false,
                    totalMatchCount = activeMatches.size,
                    pillDisplayMode = pillDisplayMode
                ).jsonString
            } else {
                ""
            }
        }
        if (raw.isBlank()) {
            "Nessun payload HyperIsland ancora generato. Avvia o simula una partita."
        } else {
            runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        contentColor = Color.White,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.38f))
            )
        }
    ) {
        val sheetRadius = LiquidGlassTokens.FrostedSheetGlass.cornerRadius
        val innerGroupShape = LiquidGlassTokens.concentricShape(sheetRadius, 18.dp)
        val innerCardShape = LiquidGlassTokens.concentricShape(sheetRadius, 20.dp)
        val innerRowShape = LiquidGlassTokens.concentricShape(sheetRadius, 22.dp)
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            token = LiquidGlassTokens.FrostedSheetGlass,
            shape = RoundedCornerShape(topStart = sheetRadius, topEnd = sheetRadius),
            contentAlignment = Alignment.TopStart
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            // Header + Green Service Check
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Impostazioni & Diagnostica",
                        fontFamily = font,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                        letterSpacing = (-0.5).sp,
                        color = Color.White
                    )
                    Text(
                        text = "HyperOS 3 • Motore Diretta & Liquid Glass",
                        fontFamily = font,
                        fontSize = 12.sp,
                        color = Color(0xFF94A3B8)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (serviceConnected) Color(0xFF22C55E).copy(alpha = 0.22f)
                            else Color(0xFFF59E0B).copy(alpha = 0.22f)
                        )
                        .border(
                            1.dp,
                            if (serviceConnected) Color(0xFF4ADE80) else Color(0xFFFBBF24),
                            RoundedCornerShape(50)
                        )
                        .clickable {
                            if (serviceConnected) {
                                DirettaListenerService.ensureConnected(context)
                                Toast.makeText(context, "Servizio connesso e sincronizzato", Toast.LENGTH_SHORT).show()
                            } else {
                                DirettaListenerService.forceHardRebind(context)
                                Toast.makeText(context, "Riaggancio NotificationListener inviato", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = if (serviceConnected) "✓ Servizio OK" else "↻ Riaggancia",
                        fontFamily = font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = if (serviceConnected) Color(0xFF86EFAC) else Color(0xFFFDE68A)
                    )
                }
            }

            if (lastCrash.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Ultimo crash catturato (tocca per pulire):\n$lastCrash",
                    fontFamily = font,
                    fontSize = 11.sp,
                    color = Color(0xFFFEE2E2),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(innerRowShape)
                        .background(Color(0xFFDC2626).copy(alpha = 0.24f))
                        .border(LiquidGlassTokens.RegularGlass.borderWidth, Color(0xFFF87171).copy(alpha = 0.6f), innerRowShape)
                        .clickable { AppPreferences.clearLastCrash(context) }
                        .padding(12.dp)
                )
            }

            Spacer(Modifier.height(18.dp))
            SectionTitle("STILE PILLOLA CHIUSA (HYPEROS 3)", font)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(
                        PillDisplayMode.CRESTS_AND_SCORE,
                        "Stemmi + Gol",
                        "[Stemma] 2  |  1 [Stemma]"
                    ),
                    Triple(
                        PillDisplayMode.TEXT_TEAMS_AND_SCORE,
                        "Sigle + Gol",
                        "NAP 2  |  1 MIL (100% HyperOS)"
                    )
                ).forEach { (mode, title, subtitle) ->
                    val selected = pillDisplayMode == mode
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(innerCardShape)
                            .background(
                                if (selected) Color(0xFF2563EB).copy(alpha = 0.28f)
                                else LiquidGlassTokens.InnerFieldTintColor
                            )
                            .border(
                                width = LiquidGlassTokens.RegularGlass.borderWidth,
                                brush = if (selected) androidx.compose.ui.graphics.SolidColor(Color(0xFF60A5FA))
                                else LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.RegularGlass),
                                shape = innerCardShape
                            )
                            .clickable {
                                AppPreferences.setPillDisplayMode(context, mode)
                                MatchIslandForegroundService.syncNow(
                                    context = context,
                                    forceFloat = false,
                                    isCriticalEvent = true,
                                    forceNotify = true
                                )
                                Toast.makeText(
                                    context,
                                    "Stile pillola aggiornato: $title",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (selected) "✓ $title" else title,
                            fontFamily = font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = Color.White
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            fontFamily = font,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (selected) Color(0xFFBAE6FD) else Color(0xFF94A3B8)
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            GoalBannerTesterSection(context = context, font = font)

            Spacer(Modifier.height(18.dp))
            SectionTitle("STATO PERMESSI & SISTEMA", font)
            Spacer(Modifier.height(8.dp))

            SheetDiagnosticRow(
                label = "Notifiche & HyperIsland",
                status = if (postNotifOk) "Attivo" else "Richiesto",
                ok = postNotifOk,
                font = font,
                onClick = { SystemSettingsNavigator.openAppNotificationSettings(context) }
            )
            Spacer(Modifier.height(6.dp))
            SheetDiagnosticRow(
                label = "Accesso alle Notifiche",
                status = if (listenerGranted) "Attivo" else "Richiesto",
                ok = listenerGranted,
                font = font,
                onClick = { SystemSettingsNavigator.openNotificationListenerSettings(context) }
            )
            Spacer(Modifier.height(6.dp))
            SheetDiagnosticRow(
                label = "Batteria senza restrizioni",
                status = if (batteryOk) "Ottimizzata OFF" else "Imposta",
                ok = batteryOk,
                font = font,
                onClick = { SystemSettingsNavigator.requestIgnoreBatteryOptimizations(context) }
            )
            Spacer(Modifier.height(6.dp))
            SheetDiagnosticRow(
                label = "Avvio Automatico Xiaomi",
                status = "Apri AutoStart",
                ok = AppPreferences.autoStartStepDone.collectAsState().value,
                font = font,
                onClick = {
                    AppPreferences.markAutoStartStepDone(context, true)
                    SystemSettingsNavigator.openXiaomiAutoStartOrAppInfo(context)
                }
            )
            Spacer(Modifier.height(6.dp))
            SheetDiagnosticRow(
                label = "Motore Liquid Glass AGSL",
                status = if (shaderSafeMode) "Safe Mode (tocca per riattivare)" else shaderStatus,
                ok = !shaderSafeMode && shaderStatus == "AGSL Vogel16 OK",
                font = font,
                onClick = {
                    if (shaderSafeMode) {
                        LiquidGlassDiagnostics.shaderFrameVerified = false
                        AppPreferences.setShaderSafeMode(context, false)
                    }
                }
            )

            Spacer(Modifier.height(20.dp))
            SectionTitle("APP SORGENTE (DIRETTA / FLASHSCORE)", font)
            Spacer(Modifier.height(6.dp))
                Text(
                    text = if (sourceFilter.isBlank()) {
                        "Modalità Auto: intercetta Diretta / Flashscore / LiveSport (elenco filtrato solo su app live score)."
                    } else {
                        "Filtro manuale attivo: $sourceFilter"
                    },
                    fontFamily = font,
                    fontSize = 12.sp,
                    color = Color(0xFF94A3B8)
                )
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SourceChip(
                    label = "Automatico",
                    selected = sourceFilter.isBlank(),
                    font = font,
                    onClick = { AppPreferences.setSourcePackageFilter(context, "") }
                )
                installedApps.take(20).forEach { app ->
                    SourceChip(
                        label = if (app.isRecommendedSportApp) "★ ${app.label}" else app.label,
                        selected = sourceFilter.equals(app.packageName, ignoreCase = true),
                        font = font,
                        onClick = { AppPreferences.setSourcePackageFilter(context, app.packageName) }
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionTitle("COMPORTAMENTO HYPERISLAND & STEMMI", font)
            Spacer(Modifier.height(8.dp))

            SheetSwitchRow(
                title = "Silenzia duplicato Diretta",
                subtitle = "Cancella la notifica originale Diretta dopo averla elaborata così resta solo la pillola.",
                checked = silenceDuplicate,
                font = font,
                onCheckedChange = { AppPreferences.setSilenceDuplicate(context, it) }
            )
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(innerCardShape)
                    .background(Color(0xFF0EA5E9).copy(alpha = 0.10f))
                    .border(
                        LiquidGlassTokens.RegularGlass.borderWidth * 0.8f,
                        Color(0xFF38BDF8).copy(alpha = 0.30f),
                        innerCardShape
                    )
                    .clickable {
                        val targetPkg = sourceFilter.takeIf { it.isNotBlank() }
                            ?: installedApps.firstOrNull { it.isRecommendedSportApp }?.packageName
                            ?: "eu.livesport.FlashScore_com"
                        val opened = runCatching {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, targetPkg)
                            }
                            context.startActivity(intent)
                        }.isSuccess
                        if (!opened) {
                            runCatching {
                                val fallbackIntent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", targetPkg, null)
                                )
                                context.startActivity(fallbackIntent)
                            }.onFailure {
                                Toast.makeText(
                                    context,
                                    "Apri manualmente Impostazioni → App → Diretta → Notifiche",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Impostazioni Notifiche Diretta →",
                    fontFamily = font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = Color(0xFF7DD3FC)
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Per il miglior risultato: mantieni notifiche Diretta attive, ma disattiva banner fluttuanti, suono e vibrazione.",
                    fontFamily = font,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    color = Color(0xFF94A3B8)
                )
            }
            Spacer(Modifier.height(8.dp))
            SheetSwitchRow(
                title = "Fallback lato destro senza stemma",
                subtitle = "Usa testo compatto \"1 • 74'\" (type 2) se la build HyperOS non disegna l'icona destra.",
                checked = rightNoCrest,
                font = font,
                onCheckedChange = { enabled ->
                    AppPreferences.setRightSideNoCrestFallback(context, enabled)
                    MatchIslandForegroundService.syncNow(
                        context = context,
                        forceFloat = false,
                        isCriticalEvent = true,
                        forceNotify = true
                    )
                }
            )
            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(innerGroupShape)
                    .background(LiquidGlassTokens.InnerFieldTintColor)
                    .border(
                        LiquidGlassTokens.RegularGlass.borderWidth * 0.8f,
                        LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.RegularGlass),
                        innerGroupShape
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Durata highlight Gol",
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                    Text(
                        text = "${goalHighlightSecs}s",
                        fontFamily = font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color(0xFF4ADE80)
                    )
                }
                LiquidGlassSlider(
                    value = goalHighlightSecs.toFloat(),
                    onValueChange = { v ->
                        AppPreferences.setGoalHighlightSeconds(context, v.roundToInt())
                    },
                    valueRange = AppPreferences.MIN_GOAL_HIGHLIGHT_SECONDS.toFloat()..AppPreferences.MAX_GOAL_HIGHLIGHT_SECONDS.toFloat(),
                    steps = AppPreferences.MAX_GOAL_HIGHLIGHT_SECONDS - AppPreferences.MIN_GOAL_HIGHLIGHT_SECONDS - 1,
                    activeTrackColor = Color(0xFF22C55E)
                )
            }

            Spacer(Modifier.height(10.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(innerCardShape)
                    .background(Color(0xFFEF4444).copy(alpha = 0.18f))
                    .border(
                        LiquidGlassTokens.RegularGlass.borderWidth * 0.9f,
                        Color(0xFFF87171).copy(alpha = 0.45f),
                        innerCardShape
                    )
                    .clickable {
                        scope.launch {
                            TeamCrestRepository.clearCache(context)
                            cacheRefreshTick++
                            Toast.makeText(context, "Cache stemmi svuotata", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(vertical = 12.dp)
            ) {
                Text(
                    text = "Svuota cache stemmi ($cachedCrestCount in cache)",
                    fontFamily = font,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = Color(0xFFFCA5A5)
                )
            }

            Spacer(Modifier.height(22.dp))

            // RAW NOTIFICATION LOGS (Last 10)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("LOG NOTIFICHE GREZZE (ULTIME 10)", font)
                CopyChip(
                    label = "Copia Log",
                    font = font,
                    onClick = {
                        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        val textToCopy = if (rawLogs.isEmpty()) {
                            "Nessuna notifica ricevuta."
                        } else {
                            rawLogs.joinToString("\n---\n") { e ->
                                "[${timeFmt.format(Date(e.timestampMs))}] ${e.packageName}\nTitle: ${e.title}\nText: ${e.text}\nDetails: ${e.details}\nParser: ${e.parseOutcome}"
                            }
                        }
                        copyToClipboard(context, "LiveMatch Notification Logs", textToCopy)
                    }
                )
            }
            Spacer(Modifier.height(8.dp))

            if (rawLogs.isEmpty()) {
                Text(
                    text = "Nessuna notifica ancora intercettata. Avvia una partita su Diretta o usa il Pannello Simulazione.",
                    fontFamily = font,
                    fontSize = 12.sp,
                    color = Color(0xFF94A3B8),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(innerRowShape)
                        .background(LiquidGlassTokens.InnerFieldTintColor)
                        .border(
                            LiquidGlassTokens.RegularGlass.borderWidth * 0.7f,
                            LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.RegularGlass.specularAlpha * 0.75f),
                            innerRowShape
                        )
                        .padding(12.dp)
                )
            } else {
                val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rawLogs.forEach { entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(innerRowShape)
                                .background(LiquidGlassTokens.InnerFieldTintColor)
                                .border(
                                    LiquidGlassTokens.RegularGlass.borderWidth * 0.7f,
                                    LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.RegularGlass.specularAlpha * 0.75f),
                                    innerRowShape
                                )
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "${timeFmt.format(Date(entry.timestampMs))} • ${entry.packageName}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                color = Color(0xFF60A5FA)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Title: ${entry.title}",
                                fontFamily = font,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                color = Color.White
                            )
                            if (entry.text.isNotBlank()) {
                                Text(
                                    text = "Text: ${entry.text}",
                                    fontFamily = font,
                                    fontSize = 11.5.sp,
                                    color = Color(0xFFCBD5E1)
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "Parser → ${entry.parseOutcome}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                color = Color(0xFF86EFAC)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // JSON PREVIEW miui.focus.param
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("ANTEPRIMA JSON MIUI.FOCUS.PARAM", font)
                CopyChip(
                    label = "Copia JSON",
                    font = font,
                    onClick = {
                        copyToClipboard(context, "miui.focus.param", formattedJsonPreview)
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = formattedJsonPreview,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = Color(0xFFBAE6FD),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(innerRowShape)
                    .background(LiquidGlassTokens.InnerFieldTintColor)
                    .border(
                        LiquidGlassTokens.RegularGlass.borderWidth * 0.8f,
                        Color(0x3338BDF8),
                        innerRowShape
                    )
                    .padding(12.dp)
            )
            Spacer(Modifier.height(22.dp))
        }
        }
    }
}

@Composable
private fun GoalBannerTesterSection(
    context: android.content.Context,
    font: FontFamily
) {
    val scope = rememberCoroutineScope()
    val leagueOrder = remember {
        listOf(
            Big5League.SERIE_A,
            Big5League.LA_LIGA,
            Big5League.PREMIER_LEAGUE,
            Big5League.BUNDESLIGA,
            Big5League.LIGUE_1
        )
    }
    val clubsWithBanner = remember(context) {
        Big5ClubRegistry.allClubs()
            .filter { club ->
                Big5GoalCelebrationRenderer.resolveGoalArtResId(context, club) != 0
            }
            .sortedWith(
                compareBy<Big5ClubProfile> { leagueOrder.indexOf(it.league).let { idx -> if (idx < 0) 99 else idx } }
                    .thenBy { it.officialName }
            )
    }
    if (clubsWithBanner.isEmpty()) return

    var selectedIndex by remember { mutableStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    val selectedClub = clubsWithBanner[selectedIndex.coerceIn(0, clubsWithBanner.lastIndex)]
    val accentColor = remember(selectedClub.accentColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(selectedClub.accentColorHex)) }
            .getOrDefault(Color(0xFF38BDF8))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        SectionTitle("TEST ANIMAZIONE GOL", font)
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x1FFFFFFF))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = "${clubsWithBanner.size} banner pronti",
                fontFamily = font,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.5.sp,
                color = Color(0xFFBAE6FD)
            )
        }
    }
    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = {
                selectedIndex = if (selectedIndex <= 0) clubsWithBanner.lastIndex else selectedIndex - 1
            },
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x14FFFFFF))
        ) {
            Text(
                text = "<",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = Color.White
            )
        }

        Spacer(Modifier.width(6.dp))

        Box(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x1AFFFFFF))
                    .border(0.75.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                    .clickable { menuExpanded = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedClub.officialName,
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.White
                    )
                    Text(
                        text = selectedClub.league.displayName,
                        fontFamily = font,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color(0xFF94A3B8)
                    )
                }
                Text(
                    text = "▾",
                    fontSize = 12.sp,
                    color = Color(0xFFCBD5E1)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                modifier = Modifier
                    .background(Color(0xFF111827))
                    .heightIn(max = 320.dp)
            ) {
                clubsWithBanner.forEachIndexed { idx, club ->
                    val dotColor = remember(club.accentColorHex) {
                        runCatching { Color(android.graphics.Color.parseColor(club.accentColorHex)) }
                            .getOrDefault(Color.White)
                    }
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${club.officialName} · ${club.league.displayName}",
                                    fontFamily = font,
                                    fontSize = 12.5.sp,
                                    color = Color.White
                                )
                            }
                        },
                        onClick = {
                            selectedIndex = idx
                            menuExpanded = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        IconButton(
            onClick = {
                selectedIndex = if (selectedIndex >= clubsWithBanner.lastIndex) 0 else selectedIndex + 1
            },
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x14FFFFFF))
        ) {
            Text(
                text = ">",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = Color.White
            )
        }
    }

    Spacer(Modifier.height(8.dp))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accentColor.copy(alpha = 0.22f))
            .border(0.75.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .clickable {
                MatchSimulator.simulateGoalTestAnimation(
                    context = context,
                    scope = scope,
                    config = SimulatorConfig(
                        homeTeam = selectedClub.officialName,
                        awayTeam = resolveTestOpponent(selectedClub)
                    )
                )
            }
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Test Animazione Gol",
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp,
            color = Color.White
        )
    }
}

private fun resolveTestScorer(club: Big5ClubProfile): String = when (club.id) {
    "it_roma" -> "Dybala"
    "it_lazio" -> "Zaccagni"
    "it_napoli" -> "S. McTominay"
    "it_inter" -> "Lautaro"
    "it_milan" -> "Leão"
    "it_juventus" -> "Vlahović"
    "es_barcelona" -> "Lamine Yamal"
    "es_real_madrid" -> "Bellingham"
    "es_atletico_madrid" -> "Griezmann"
    "en_arsenal" -> "Saka"
    "en_liverpool" -> "Salah"
    "en_manchester_city" -> "Haaland"
    "en_manchester_united" -> "Bruno Fernandes"
    "en_chelsea" -> "Palmer"
    "en_tottenham" -> "Son"
    "de_bayern_munich" -> "Kane"
    "de_borussia_dortmund" -> "Adeyemi"
    "de_bayer_leverkusen" -> "Wirtz"
    "fr_psg" -> "Dembélé"
    "fr_marseille" -> "Greenwood"
    else -> club.shortCode
}

private fun resolveTestOpponent(club: Big5ClubProfile): String = when (club.id) {
    "it_roma" -> "SS Lazio"
    "it_lazio" -> "AS Roma"
    "it_napoli" -> "AC Milan"
    "it_inter" -> "Juventus"
    "es_barcelona" -> "Real Madrid"
    "es_real_madrid" -> "FC Barcelona"
    "en_arsenal" -> "Tottenham"
    "en_liverpool" -> "Manchester United"
    "en_manchester_city" -> "Arsenal"
    "de_bayern_munich" -> "Borussia Dortmund"
    "fr_psg" -> "Olympique Marsiglia"
    else -> when (club.league) {
        Big5League.SERIE_A -> "Inter"
        Big5League.LA_LIGA -> "Atlético Madrid"
        Big5League.PREMIER_LEAGUE -> "Chelsea"
        Big5League.BUNDESLIGA -> "Bayer Leverkusen"
        Big5League.LIGUE_1 -> "AS Monaco"
    }
}

@Composable
private fun SectionTitle(title: String, font: FontFamily) {
    Text(
        text = title,
        fontFamily = font,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 0.8.sp,
        color = Color(0xFF94A3B8)
    )
}

@Composable
private fun SheetDiagnosticRow(
    label: String,
    status: String,
    ok: Boolean,
    font: FontFamily,
    onClick: () -> Unit
) {
    val rowShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.FrostedSheetGlass.cornerRadius, 22.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(LiquidGlassTokens.InnerFieldTintColor)
            .border(
                LiquidGlassTokens.RegularGlass.borderWidth * 0.8f,
                LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.RegularGlass.specularAlpha * 0.8f),
                rowShape
            )
            .liquidPressEffect(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            fontFamily = font,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = Color.White
        )
        Text(
            text = status,
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = if (ok) Color(0xFF4ADE80) else Color(0xFFFBBF24),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SourceChip(
    label: String,
    selected: Boolean,
    font: FontFamily,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (selected) Color(0xFF2563EB).copy(alpha = 0.42f)
                else LiquidGlassTokens.InnerFieldTintColor
            )
            .border(
                LiquidGlassTokens.ClearGlass.borderWidth,
                if (selected) androidx.compose.ui.graphics.SolidColor(Color(0xFF60A5FA))
                else LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.ClearGlass.specularAlpha * 0.7f),
                CircleShape
            )
            .liquidPressEffect(onClick = onClick, pressedScale = 0.90f)
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            fontFamily = font,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 12.sp,
            color = Color.White,
            maxLines = 1
        )
    }
}

@Composable
private fun SheetSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    font: FontFamily,
    onCheckedChange: (Boolean) -> Unit
) {
    val hapticFeedback = LocalHapticFeedback.current
    val rowShape = LiquidGlassTokens.concentricShape(LiquidGlassTokens.FrostedSheetGlass.cornerRadius, 18.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(LiquidGlassTokens.InnerFieldTintColor)
            .border(
                LiquidGlassTokens.RegularGlass.borderWidth * 0.8f,
                LiquidGlassTokens.specularBorderBrush(LiquidGlassTokens.RegularGlass),
                rowShape
            )
            .liquidPressEffect(onClick = { onCheckedChange(!checked) })
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                fontFamily = font,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
                color = Color.White
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontFamily = font,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = Color(0xFF94A3B8)
            )
        }
        LiquidGlassSwitch(
            checked = checked,
            checkedTrackColor = Color(0xFF22C55E),
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun CopyChip(
    label: String,
    font: FontFamily,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF2563EB).copy(alpha = 0.45f), Color(0xFF38BDF8).copy(alpha = 0.35f))
                )
            )
            .border(0.8.dp, Color(0xFF60A5FA), RoundedCornerShape(50))
            .liquidPressEffect(onClick = onClick, pressedScale = 0.90f)
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = Color.White
        )
    }
}

private fun copyToClipboard(context: Context, label: String, content: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, content))
        Toast.makeText(context, "$label copiato negli appunti", Toast.LENGTH_SHORT).show()
    }
}
