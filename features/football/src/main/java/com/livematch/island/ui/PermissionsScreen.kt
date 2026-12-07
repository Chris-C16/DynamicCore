package com.livematch.island.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassSurface
import com.livematch.island.AppPreferences
import com.livematch.island.engine.DirettaListenerService

@Composable
fun PermissionsScreen(
    font: FontFamily,
    refreshTick: Int,
    onRequestNotifications: () -> Unit,
    onContinueToHome: () -> Unit
) {
    val context = LocalContext.current

    val autoStartDone by AppPreferences.autoStartStepDone.collectAsState()
    var postNotifOk by remember { mutableStateOf(DirettaListenerService.areNotificationsEnabled(context)) }
    var listenerGranted by remember { mutableStateOf(DirettaListenerService.isNotificationAccessGranted(context)) }
    var batteryOk by remember { mutableStateOf(DirettaListenerService.isIgnoringBatteryOptimizations(context)) }
    var awaitingAutoStartReturn by remember { mutableStateOf(false) }

    fun recheckAll() {
        val notificationsGranted = DirettaListenerService.areNotificationsEnabled(context)
        val notificationListenerGranted = DirettaListenerService.isNotificationAccessGranted(context)
        val batteryUnrestricted = DirettaListenerService.isIgnoringBatteryOptimizations(context)
        postNotifOk = notificationsGranted
        listenerGranted = notificationListenerGranted
        batteryOk = batteryUnrestricted
        if (batteryUnrestricted) AppPreferences.markBatteryStepDone(context, true)
        if (notificationsGranted && notificationListenerGranted) {
            DirettaListenerService.ensureConnected(context)
        }
    }

    LaunchedEffect(refreshTick) { recheckAll() }

    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (awaitingAutoStartReturn) {
                    awaitingAutoStartReturn = false
                    AppPreferences.markAutoStartStepDone(context, true)
                }
                recheckAll()
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    val essentialReady = postNotifOk && listenerGranted

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidGlassPalette.Background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LiquidGlassSurface(
                modifier = Modifier.size(72.dp),
                token = com.dynamiccore.core.ui.glass.LiquidGlassTokens.RegularGlass,
                shape = com.dynamiccore.core.ui.glass.LiquidGlassTokens.RegularGlass.defaultShape,
                accentTintColor = LiquidGlassPalette.Accent
            ) {
                LiveMatchGlassEmblem(modifier = Modifier.size(48.dp))
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = "LiveMatch Island",
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                letterSpacing = (-0.6).sp,
                color = LiquidGlassPalette.PrimaryText,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Configura i permessi HyperOS per ricevere gli aggiornamenti partita nella pillola.",
                fontFamily = font,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = LiquidGlassPalette.SecondaryText.copy(alpha = 0.78f),
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(24.dp))
            Text(
                text = "CONFIGURAZIONE",
                fontFamily = font,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                color = LiquidGlassPalette.MutedText,
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 10.dp)
            )

            PermissionStepCard(
                stepNumber = "1",
                title = "Notifiche & HyperIsland",
                subtitle = "Necessarie per mostrare punteggi e gol live.",
                buttonLabel = if (postNotifOk) "Attivo" else "Consenti",
                completed = postNotifOk,
                font = font,
                onClick = onRequestNotifications
            )

            Spacer(Modifier.height(12.dp))

            PermissionStepCard(
                stepNumber = "2",
                title = "Accesso alle notifiche",
                subtitle = "Permette di leggere gli aggiornamenti di Diretta e Flashscore.",
                buttonLabel = if (listenerGranted) "Attivo" else "Attiva",
                completed = listenerGranted,
                font = font,
                onClick = { SystemSettingsNavigator.openNotificationListenerSettings(context) }
            )

            Spacer(Modifier.height(12.dp))

            PermissionStepCard(
                stepNumber = "3",
                title = "Batteria senza restrizioni",
                subtitle = "Consigliata per mantenere attivi gli aggiornamenti in background.",
                buttonLabel = if (batteryOk) "Attivo" else "Imposta",
                completed = batteryOk,
                font = font,
                onClick = { SystemSettingsNavigator.requestIgnoreBatteryOptimizations(context) }
            )

            Spacer(Modifier.height(12.dp))

            PermissionStepCard(
                stepNumber = "4",
                title = "Avvio automatico Xiaomi",
                subtitle = "Consente al listener di riagganciarsi dopo il riavvio.",
                buttonLabel = if (autoStartDone) "Aperto" else "Apri",
                completed = autoStartDone,
                font = font,
                onClick = {
                    awaitingAutoStartReturn = true
                    SystemSettingsNavigator.openXiaomiAutoStartOrAppInfo(context)
                }
            )

            Spacer(Modifier.height(22.dp))

            LiquidGlassButton(
                onClick = {
                    DirettaListenerService.ensureConnected(context)
                    onContinueToHome()
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = essentialReady
            ) {
                Text(
                    text = if (essentialReady) "Continua" else "Attiva notifiche per continuare",
                    fontFamily = font,
                    fontWeight = FontWeight.SemiBold,
                    color = if (essentialReady) LiquidGlassPalette.PrimaryText
                    else LiquidGlassPalette.MutedText,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun PermissionStepCard(
    stepNumber: String,
    title: String,
    subtitle: String,
    buttonLabel: String,
    completed: Boolean,
    font: FontFamily,
    onClick: () -> Unit
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        token = com.dynamiccore.core.ui.glass.LiquidGlassTokens.RegularGlass,
        shape = com.dynamiccore.core.ui.glass.LiquidGlassTokens.RegularGlass.defaultShape,
        onClick = onClick,
        pressedScale = 0.98f
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .background(
                        if (completed) LiquidGlassPalette.Success.copy(alpha = 0.18f)
                        else Color.White.copy(alpha = 0.08f),
                        CircleShape
                    )
            ) {
                Text(
                    text = if (completed) "✓" else stepNumber,
                    fontFamily = font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = if (completed) LiquidGlassPalette.Success else LiquidGlassPalette.SecondaryText
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    fontFamily = font,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = LiquidGlassPalette.PrimaryText
                )
                Text(
                    text = subtitle,
                    fontFamily = font,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = LiquidGlassPalette.SecondaryText.copy(alpha = 0.74f)
                )
            }

            Spacer(Modifier.width(10.dp))
            Text(
                text = buttonLabel,
                fontFamily = font,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = if (completed) LiquidGlassPalette.Success else LiquidGlassPalette.Accent
            )
        }
    }
}
