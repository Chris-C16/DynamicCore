package com.dynamiccore.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bitchord.island.AppPreferences as LyricsPreferences
import com.bitchord.island.AutoLyricsArtProvider
import com.bitchord.island.AutoLyricsBridge
import com.bitchord.island.AutoLyricsWidgetProvider
import com.bitchord.island.LyricsOffsetStore
import com.bitchord.island.LyricsPlaybackStore
import com.bitchord.island.LyricsSource
import com.bitchord.island.Pill7901Diagnostics
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class LiveLyricsDiagnosticsModel(
    val trackTitle: String,
    val trackArtist: String,
    val isPlaying: Boolean,
    val rawPosMs: Long,
    val highWaterMarkMs: Long,
    val driftMs: Long,
    val provider: LyricsSource?,
    val rawProviderLabel: String,
    val appliedOffsetMs: Long,
    val offsetOriginLabel: String,
    val savedTrackOffsetsCount: Int,
    val lastRefillReason: String,
    val cleanReinflateCount: Int,
    val skippedByCooldownCount: Long,
    val notifyCountLastMin: Int,
    val lastRenderedLineIndex: Int,
    val syncModeLabel: String,
    val hyperOs3CompatLabel: String,
    val artVersion: Long,
    val isAutoConnected: Boolean,
    val activeWidgetCount: Int
)

private fun buildLyricsDiagnosticsSnapshotText(model: LiveLyricsDiagnosticsModel): String {
    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
    val signOffset = if (model.appliedOffsetMs >= 0L) "+" else ""
    val signDrift = if (model.driftMs >= 0L) "+" else ""
    val trackLine = listOf(model.trackArtist, model.trackTitle)
        .filter { it.isNotBlank() }
        .joinToString(" - ")
        .ifBlank { "Nessun brano attivo" }
    val providerText = buildString {
        append(model.provider?.label ?: "NONE")
        if (model.rawProviderLabel.isNotBlank()) {
            append(" [")
            append(model.rawProviderLabel)
            append("]")
        }
    }

    return buildString {
        appendLine("=== DynamicCore Lyrics Diagnostics Snapshot ===")
        appendLine("timestamp: $stamp")
        appendLine("track: $trackLine")
        appendLine("isPlaying: ${model.isPlaying}")
        appendLine("rawPosMs: ${model.rawPosMs}")
        appendLine("highWaterMarkMs: ${model.highWaterMarkMs}")
        appendLine("driftMs: ${signDrift}${model.driftMs}")
        appendLine("provider: $providerText")
        appendLine("appliedOffsetMs: ${signOffset}${model.appliedOffsetMs} (${model.offsetOriginLabel})")
        appendLine("savedTrackOffsets: ${model.savedTrackOffsetsCount}/${LyricsOffsetStore.MAX_TRACK_ENTRIES}")
        appendLine("pill7901.lastRefillReason: ${model.lastRefillReason} (#${model.cleanReinflateCount})")
        appendLine("pill7901.skippedByCooldownCount: ${model.skippedByCooldownCount}")
        appendLine("pill7901.notifyCountLastMin: ${model.notifyCountLastMin}")
        appendLine("pill7901.lastRenderedLineIndex: ${model.lastRenderedLineIndex}")
        appendLine("pill7901.syncMode: ${model.syncModeLabel}")
        appendLine("pill7901.hyperOs3Compat: ${model.hyperOs3CompatLabel}")
        appendLine("aa.artVersion: ${model.artVersion}")
        appendLine("aa.isAutoConnected: ${model.isAutoConnected}")
        appendLine("aa.activeWidgetCount: ${model.activeWidgetCount}")
    }.trimEnd()
}

/**
 * Pannello Diagnostica Live (sola lettura su Pill7901Diagnostics, LyricsPlaybackStore,
 * AutoLyricsBridge, AutoLyricsArtProvider, AutoLyricsWidgetProvider e LyricsOffsetStore),
 * con reset rapido offset a 0 ms e copia snapshot diagnostica negli appunti.
 */
@Composable
fun LyricsDiagnosticsSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val pillDiag by Pill7901Diagnostics.state.collectAsState()
    val title by LyricsPlaybackStore.title.collectAsState()
    val artist by LyricsPlaybackStore.artist.collectAsState()
    val isPlaying by LyricsPlaybackStore.isPlaying.collectAsState()
    val appliedOffsetMs by LyricsPlaybackStore.syncOffsetMs.collectAsState()
    val rawLyricsSource by LyricsPlaybackStore.lyricsSource.collectAsState()
    val offsetRevision by LyricsOffsetStore.revision.collectAsState()

    var tickMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var liveArtVersion by remember { mutableLongStateOf(AutoLyricsArtProvider.currentArtVersion()) }
    var liveAutoConnected by remember { mutableStateOf(AutoLyricsBridge.isAutoConnected) }
    var liveWidgetCount by remember { mutableIntStateOf(AutoLyricsBridge.activeWidgetCount) }
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        LyricsPreferences.init(context)
        liveWidgetCount = runCatching { AutoLyricsWidgetProvider.activeWidgetCount(context) }
            .getOrDefault(AutoLyricsBridge.activeWidgetCount)
    }

    LaunchedEffect(Unit) {
        while (true) {
            val now = SystemClock.elapsedRealtime()
            Pill7901Diagnostics.refreshRollingWindow(now)
            tickMs = now
            liveArtVersion = AutoLyricsArtProvider.currentArtVersion()
            liveAutoConnected = AutoLyricsBridge.isAutoConnected
            liveWidgetCount = AutoLyricsBridge.activeWidgetCount
            delay(500L)
        }
    }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(2_000L)
            copiedFeedback = false
        }
    }

    // Calcolo driftMs puramente in sola lettura (zero mutazione sullo stato clock)
    val rawPosMs = remember(tickMs, isPlaying, title, artist) {
        LyricsPlaybackStore.rawPositionMs()
    }
    val highWaterMs = pillDiag.highWaterMarkMs
    val driftMs = remember(rawPosMs, appliedOffsetMs, highWaterMs, isPlaying) {
        if (!isPlaying || highWaterMs <= 0L) {
            0L
        } else {
            val expectedEffectiveMs = (rawPosMs + appliedOffsetMs).coerceAtLeast(0L)
            expectedEffectiveMs - highWaterMs
        }
    }

    val provider = remember(rawLyricsSource) { LyricsSource.fromRawSource(rawLyricsSource) }
    val offsetDetail = remember(artist, title, provider, offsetRevision, appliedOffsetMs) {
        LyricsPreferences.getEffectiveSyncOffsetDetail(context, artist, title, provider)
    }
    val savedTrackOffsetsCount = remember(offsetRevision) { LyricsOffsetStore.trackCount() }

    val model = remember(
        title,
        artist,
        isPlaying,
        rawPosMs,
        highWaterMs,
        driftMs,
        provider,
        rawLyricsSource,
        appliedOffsetMs,
        offsetDetail,
        savedTrackOffsetsCount,
        pillDiag,
        liveArtVersion,
        liveAutoConnected,
        liveWidgetCount
    ) {
        LiveLyricsDiagnosticsModel(
            trackTitle = title,
            trackArtist = artist,
            isPlaying = isPlaying,
            rawPosMs = rawPosMs,
            highWaterMarkMs = highWaterMs,
            driftMs = driftMs,
            provider = provider,
            rawProviderLabel = rawLyricsSource,
            appliedOffsetMs = appliedOffsetMs,
            offsetOriginLabel = offsetDetail.origin.label,
            savedTrackOffsetsCount = savedTrackOffsetsCount,
            lastRefillReason = pillDiag.lastReinflateReason,
            cleanReinflateCount = pillDiag.cleanReinflateCount,
            skippedByCooldownCount = pillDiag.skippedByCooldownCount,
            notifyCountLastMin = pillDiag.notifyCountLastMin,
            lastRenderedLineIndex = pillDiag.lastRenderedLineIndex,
            syncModeLabel = pillDiag.syncMode.label,
            hyperOs3CompatLabel = pillDiag.hyperOs3CompatStatusLabel,
            artVersion = liveArtVersion,
            isAutoConnected = liveAutoConnected,
            activeWidgetCount = liveWidgetCount
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xF50B1220))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(26.dp))
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Diagnostica Live Testi",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        val trackCaption = listOf(artist, title)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                            .ifBlank { "In attesa di riproduzione" }
                        Text(
                            text = trackCaption,
                            fontSize = 12.5.sp,
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "✕",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Sezione 1: Sync & Offset
                    DiagnosticsGroupCard(title = "SYNC & AUTO-OFFSET") {
                        val driftSign = if (model.driftMs >= 0L) "+" else ""
                        val driftColor = when {
                            kotlin.math.abs(model.driftMs) <= 120L -> Color(0xFF86EFAC)
                            kotlin.math.abs(model.driftMs) <= 350L -> Color(0xFFFCD34D)
                            else -> Color(0xFFFCA5A5)
                        }
                        DiagnosticsKeyValueRow(
                            label = "driftMs",
                            value = "${driftSign}${model.driftMs} ms",
                            valueColor = driftColor
                        )
                        DiagnosticsDivider()
                        DiagnosticsKeyValueRow(
                            label = "provider",
                            value = model.provider?.label ?: "Nessuno",
                            subtitle = model.rawProviderLabel.takeIf { it.isNotBlank() },
                            valueColor = Color(0xFF7DD3FC)
                        )
                        DiagnosticsDivider()
                        val offsetSign = if (model.appliedOffsetMs >= 0L) "+" else ""
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "appliedOffsetMs",
                                    fontSize = 13.5.sp,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                                Text(
                                    text = "Origine: ${model.offsetOriginLabel} · LRU ${model.savedTrackOffsetsCount}/${LyricsOffsetStore.MAX_TRACK_ENTRIES}",
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF94A3B8)
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${offsetSign}${model.appliedOffsetMs} ms",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF60A5FA)
                                )
                                if (model.appliedOffsetMs != 0L) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0x33F43F5E))
                                            .border(1.dp, Color(0x66FDA4AF), RoundedCornerShape(10.dp))
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                LyricsPreferences.resetCurrentSyncOffsetToZero(context)
                                                Toast.makeText(
                                                    context,
                                                    "Offset resettato a 0 ms",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "Reset 0 ms",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFFDA4AF)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Sezione 2: Pillola 7901
                    DiagnosticsGroupCard(title = "PILLOLA FOCUS ISLAND 7901") {
                        DiagnosticsKeyValueRow(
                            label = "refillReason",
                            value = "${model.lastRefillReason} (#${model.cleanReinflateCount})",
                            valueColor = Color(0xFF7DD3FC)
                        )
                        DiagnosticsDivider()
                        DiagnosticsKeyValueRow(
                            label = "skippedByCooldownCount",
                            value = "${model.skippedByCooldownCount}",
                            valueColor = Color.White.copy(alpha = 0.88f)
                        )
                        DiagnosticsDivider()
                        DiagnosticsKeyValueRow(
                            label = "notifyCountLastMin",
                            value = "${model.notifyCountLastMin} / min",
                            valueColor = Color(0xFF86EFAC)
                        )
                        DiagnosticsDivider()
                        DiagnosticsKeyValueRow(
                            label = "syncMode · riga",
                            value = "${model.syncModeLabel} · #${model.lastRenderedLineIndex}",
                            valueColor = Color(0xFFFCD34D)
                        )
                    }

                    // Sezione 3: Android Auto & Widget
                    DiagnosticsGroupCard(title = "ANDROID AUTO & WIDGET") {
                        DiagnosticsKeyValueRow(
                            label = "artVersion (AA)",
                            value = "v${model.artVersion}",
                            valueColor = Color(0xFFC4B5FD)
                        )
                        DiagnosticsDivider()
                        DiagnosticsKeyValueRow(
                            label = "isAutoConnected",
                            value = if (model.isAutoConnected) "Connesso" else "Disconnesso",
                            valueColor = if (model.isAutoConnected) Color(0xFF86EFAC) else Color(0xFF94A3B8)
                        )
                        DiagnosticsDivider()
                        DiagnosticsKeyValueRow(
                            label = "activeWidgetCount",
                            value = "${model.activeWidgetCount}",
                            valueColor = if (model.activeWidgetCount > 0) Color(0xFF86EFAC) else Color(0xFF94A3B8)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Pulsante Copia snapshot diagnostica
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                if (copiedFeedback) {
                                    listOf(Color(0xFF10B981), Color(0xFF059669))
                                } else {
                                    listOf(Color(0xFF0EA5E9), Color(0xFF6366F1))
                                }
                            )
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val snapshotText = buildLyricsDiagnosticsSnapshotText(model)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(
                                ClipData.newPlainText("DynamicCoreLyricsDiagnostics", snapshotText)
                            )
                            copiedFeedback = true
                            Toast.makeText(
                                context,
                                "Snapshot diagnostica copiato",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (copiedFeedback) "✓ Snapshot copiato negli appunti" else "Copia snapshot diagnostica",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = Color(0xFF94A3B8),
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
        ) {
            content()
        }
    }
}

@Composable
private fun DiagnosticsKeyValueRow(
    label: String,
    value: String,
    subtitle: String? = null,
    valueColor: Color = Color.White
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 13.5.sp,
                color = Color.White.copy(alpha = 0.78f)
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = Color(0xFF94A3B8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = value,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DiagnosticsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp)
            .height(0.7.dp)
            .background(Color.White.copy(alpha = 0.08f))
    )
}
