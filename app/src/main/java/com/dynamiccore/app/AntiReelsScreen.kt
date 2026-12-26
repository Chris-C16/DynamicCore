package com.dynamiccore.app

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dynamiccore.core.ui.glass.LiquidButtonStyle
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.dynamiccore.core.ui.glass.LiquidGlassSwitch
import com.dynamiccore.core.ui.glass.LiquidGlassTokens
import com.dynamiccore.core.ui.glass.liquidPressEffect
import kotlinx.coroutines.delay

private val AntiReelsAccent = Color(0xFF38BDF8)
private val AntiReelsSwitchOn = Color(0xFF34C759)
private val AntiReelsSwitchOff = Color(0xFF1B2438)
private val AntiReelsButtonPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)

@Composable
fun AntiReelsScreen(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues()
) {
    val context = LocalContext.current
    LaunchedEffect(context) { AntiReelsPreferences.init(context) }
    val state by AntiReelsPreferences.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, context) {
        AntiReelsPreferences.refreshServiceStatus(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                AntiReelsPreferences.refreshServiceStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.pauseUntilMillis) {
        while (state.pauseUntilMillis > 0L) {
            AntiReelsPreferences.clearExpiredPause()
            delay(1_000L)
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = maxOf(contentPadding.calculateTopPadding(), 116.dp),
            bottom = maxOf(contentPadding.calculateBottomPadding(), 116.dp) + navBottom + 20.dp,
            start = 18.dp,
            end = 18.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "anti_reels_header") {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "Anti-Reels & Shorts",
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.9).sp,
                    color = Color.White
                )
                Text(
                    text = "Riprendi il controllo del tempo sui social",
                    fontSize = 15.sp,
                    letterSpacing = (-0.2).sp,
                    color = Color.White.copy(alpha = 0.62f)
                )
            }
        }

        item(key = "anti_reels_status") {
            AntiReelsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AntiReelsSwitchRow(
                        title = "Blocco generale",
                        subtitle = when {
                            !state.isBlockingEnabled -> "Blocco disattivato"
                            state.isPaused -> "In pausa per ${state.remainingPauseMinutes()} min"
                            state.isServiceRunning -> "Protezione attiva su tutte le app selezionate"
                            else -> "Attiva il servizio Accessibilità per iniziare"
                        },
                        checked = state.isBlockingEnabled
                    ) { enabled ->
                        AntiReelsPreferences.setBlockingEnabled(context, enabled)
                        if (enabled) {
                            AntiReelsForegroundService.syncNow(context, forceSelect = false)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "Blocchi di oggi",
                                fontSize = 14.sp,
                                color = Color.White.copy(alpha = 0.66f)
                            )
                            Text(
                                text = state.blockedCount.toString(),
                                fontSize = 38.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1).sp,
                                color = Color.White
                            )
                        }
                        val statusBadgeColor = when {
                            !state.isBlockingEnabled -> Color(0xFF94A3B8)
                            state.isPaused -> Color(0xFFF59E0B)
                            state.isServiceRunning -> AntiReelsSwitchOn
                            else -> AntiReelsAccent
                        }
                        val statusBadgeLabel = when {
                            !state.isBlockingEnabled -> "SPENTO"
                            state.isPaused -> "IN PAUSA"
                            state.isServiceRunning -> "ATTIVO"
                            else -> "SETUP"
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(statusBadgeColor.copy(alpha = 0.16f))
                                .border(0.75.dp, statusBadgeColor.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusBadgeColor)
                            )
                            Text(
                                text = statusBadgeLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp,
                                color = Color.White
                            )
                        }
                    }

                    Text(
                        text = state.lastBlockedApp.takeIf(String::isNotBlank)?.let {
                            "Ultimo blocco · ${AntiReelsPreferences.appLabel(it)}"
                        } ?: "Nessun blocco registrato oggi",
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.66f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    AntiReelsActionButton(
                        modifier = Modifier.fillMaxWidth(),
                        label = "Mostra su pillola"
                    ) {
                        AntiReelsPreferences.refreshServiceStatus(context)
                        AntiReelsIslandNotifier(context).publishState(
                            state = AntiReelsPreferences.state.value,
                            forceSelect = true
                        )
                        AntiReelsForegroundService.syncNow(context, forceSelect = true)
                    }
                }
            }
        }

        item(key = "anti_reels_apps") {
            AntiReelsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    AntiReelsSwitchRow(
                        title = "Instagram",
                        subtitle = "Reels · pulsante e feed",
                        checked = state.instagramEnabled
                    ) { AntiReelsPreferences.setInstagramEnabled(context, it) }
                    AntiReelsDivider()
                    AntiReelsSwitchRow(
                        title = "YouTube",
                        subtitle = "Shorts · tab e player",
                        checked = state.youtubeEnabled
                    ) { AntiReelsPreferences.setYouTubeEnabled(context, it) }
                    AntiReelsDivider()
                    AntiReelsSwitchRow(
                        title = "Facebook",
                        subtitle = "Reels e scheda Video",
                        checked = state.facebookEnabled
                    ) { AntiReelsPreferences.setFacebookEnabled(context, it) }
                    AntiReelsDivider()
                    AntiReelsSwitchRow(
                        title = "TikTok",
                        subtitle = "Per Te · feed e sezione video",
                        checked = state.tikTokEnabled
                    ) { AntiReelsPreferences.setTikTokEnabled(context, it) }
                }
            }
        }

        item(key = "anti_reels_pause") {
            AntiReelsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Pausa temporanea",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Text(
                            text = if (state.isPaused) {
                                "Blocco in pausa · riprende tra ${state.remainingPauseMinutes()} min"
                            } else {
                                "Il blocco si riattiva automaticamente alla scadenza"
                            },
                            fontSize = 12.5.sp,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AntiReelsActionButton(
                            modifier = Modifier.weight(1f),
                            label = "5 min",
                            enabled = !state.isPaused
                        ) { AntiReelsPreferences.pauseFor(context, 5 * 60_000L) }
                        AntiReelsActionButton(
                            modifier = Modifier.weight(1f),
                            label = "15 min",
                            enabled = !state.isPaused
                        ) { AntiReelsPreferences.pauseFor(context, 15 * 60_000L) }
                        AntiReelsActionButton(
                            modifier = Modifier.weight(1f),
                            label = "Riprendi",
                            accent = false,
                            enabled = state.isPaused
                        ) { AntiReelsPreferences.resume(context) }
                    }
                }
            }
        }

        item(key = "anti_reels_lite") {
            AntiReelsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Vista Pulita / Lite",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = "Apre Instagram o YouTube nel browser integrato e nasconde i collegamenti e gli scaffali Reels/Shorts riconosciuti.",
                        fontSize = 12.5.sp,
                        color = Color.White.copy(alpha = 0.66f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AntiReelsActionButton(
                            modifier = Modifier.weight(1f),
                            label = "Instagram Lite"
                        ) {
                            context.startActivity(
                                Intent(context, AntiReelsLiteActivity::class.java)
                                    .putExtra(AntiReelsLiteActivity.EXTRA_SITE, AntiReelsLiteActivity.SITE_INSTAGRAM)
                            )
                        }
                        AntiReelsActionButton(
                            modifier = Modifier.weight(1f),
                            label = "YouTube Lite"
                        ) {
                            context.startActivity(
                                Intent(context, AntiReelsLiteActivity::class.java)
                                    .putExtra(AntiReelsLiteActivity.EXTRA_SITE, AntiReelsLiteActivity.SITE_YOUTUBE)
                            )
                        }
                    }
                }
            }
        }

        item(key = "anti_reels_settings") {
            AntiReelsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Impostazioni del modulo",
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    AntiReelsSwitchRow(
                        title = "Blocco tab e pulsanti",
                        subtitle = "Intercetta l’accesso alle sezioni brevi",
                        checked = state.blockNavigationControls
                    ) { AntiReelsPreferences.setBlockNavigationControls(context, it) }
                    AntiReelsDivider()
                    AntiReelsSwitchRow(
                        title = "Avviso dopo il blocco",
                        subtitle = "Mostra una conferma quando torni indietro",
                        checked = state.showBlockNotice
                    ) { AntiReelsPreferences.setShowBlockNotice(context, it) }
                    AntiReelsDivider()
                    AntiReelsSwitchRow(
                        title = "Servizio Accessibilità",
                        subtitle = if (state.isServiceRunning) "Attivo e pronto" else "Da attivare nelle impostazioni Android",
                        checked = state.isServiceRunning,
                        enabled = false,
                        checkedTrackColor = AntiReelsSwitchOn,
                        uncheckedTrackColor = AntiReelsSwitchOff,
                        onRowClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    ) {}
                    AntiReelsActionButton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 8.dp),
                        label = "Apri impostazioni Accessibilità"
                    ) {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    AntiReelsActionButton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        label = "Azzera statistiche",
                        accent = false
                    ) { AntiReelsPreferences.resetStatistics(context) }
                }
            }
        }
    }
}

@Composable
private fun AntiReelsCard(content: @Composable () -> Unit) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        token = LiquidGlassTokens.RegularGlass,
        shape = LiquidGlassTokens.RegularGlass.defaultShape,
        contentAlignment = Alignment.TopStart
    ) { content() }
}

@Composable
private fun AntiReelsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    checkedTrackColor: Color = AntiReelsSwitchOn,
    uncheckedTrackColor: Color = AntiReelsSwitchOff,
    onRowClick: (() -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val rowModifier = if (onRowClick != null) {
        Modifier
            .fillMaxWidth()
            .liquidPressEffect(
                pressedScale = 0.985f,
                onClick = onRowClick
            )
            .padding(vertical = 12.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    }
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.58f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        LiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            checkedTrackColor = checkedTrackColor,
            uncheckedTrackColor = uncheckedTrackColor,
            containerColor = LiquidGlassTokens.RegularGlass.tintColor
        )
    }
}

@Composable
private fun AntiReelsActionButton(
    modifier: Modifier = Modifier,
    label: String,
    accent: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    LiquidGlassButton(
        modifier = modifier,
        onClick = onClick,
        enabled = enabled,
        style = if (accent) LiquidButtonStyle.Accent else LiquidButtonStyle.Neutral,
        accentColor = AntiReelsAccent,
        contentPadding = AntiReelsButtonPadding
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AntiReelsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .height(0.5.dp)
            .background(Color.White.copy(alpha = 0.12f))
    )
}
