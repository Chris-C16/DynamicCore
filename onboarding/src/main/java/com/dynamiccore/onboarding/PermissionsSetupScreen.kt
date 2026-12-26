package com.dynamiccore.onboarding

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dynamiccore.core.DynamicGlassCard
import com.dynamiccore.core.ui.glass.LiquidButtonStyle
import com.dynamiccore.core.ui.glass.LiquidGlassPalette
import com.dynamiccore.core.ui.glass.LiquidGlassButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
fun PermissionsSetupScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refresh by remember { mutableIntStateOf(0) }
    var limitedSettingsVisited by rememberSaveable { mutableStateOf(false) }
    var autoPromptIssued by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationGranted = remember(refresh) { hasNotificationPermission(context) }
    val listenerEnabled = remember(refresh) { isNotificationListenerEnabled(context) }
    val batteryUnrestricted = remember(refresh) { ignoresBatteryOptimizations(context) }
    val requestNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh++ }
    LaunchedEffect(notificationGranted, autoPromptIssued) {
        if (!notificationGranted && !autoPromptIssued) {
            autoPromptIssued = true
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val completedCount = (if (notificationGranted) 1 else 0) +
        (if (listenerEnabled) 1 else 0) +
        (if (batteryUnrestricted) 1 else 0)

    LazyColumn(
        modifier = modifier.statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "perm_header") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Configurazione iniziale",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = LiquidGlassPalette.PrimaryText
                )
                Text(
                    "Completa questi passaggi in ordine per mantenere DynamicCore attivo su HyperOS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LiquidGlassPalette.SecondaryText
                )
                Text(
                    "$completedCount di 3 permessi essenziali configurati",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (completedCount == 3) Color(0xFF86EFAC) else Color(0xFF93C5FD)
                )
            }
        }
        item(key = "perm_notifications") {
            SetupCard(
                title = "1 · Notifiche",
                status = if (notificationGranted) "Concesse" else "Da concedere",
                completed = notificationGranted,
                detail = "Permette all’app di pubblicare e aggiornare la HyperIsland.",
                action = { requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
            )
        }
        item(key = "perm_restricted") {
            SetupCard(
                title = "2 · Impostazioni limitate",
                status = when {
                    listenerEnabled -> "Completato"
                    limitedSettingsVisited -> "Informazioni app aperte"
                    else -> "Da verificare su HyperOS"
                },
                completed = listenerEnabled,
                detail = "Apri Informazioni app. Per un APK installato fuori dallo store abilita “Consenti impostazioni limitate”; controlla anche “Altri permessi” e “Sospendi l’attività dell’app se inutilizzata”.",
                action = {
                    limitedSettingsVisited = true
                    SystemSettingsNavigator.openAppInfoSettings(context)
                },
                enabled = notificationGranted || listenerEnabled
            )
        }
        item(key = "perm_listener") {
            SetupCard(
                title = "3 · Accesso alle notifiche",
                status = if (listenerEnabled) "Attivo" else "Da attivare",
                completed = listenerEnabled,
                detail = "Abilita l’unica voce DynamicCore nella schermata di accesso alle notifiche.",
                action = { SystemSettingsNavigator.openNotificationListenerSettings(context) },
                enabled = limitedSettingsVisited || listenerEnabled
            )
        }
        item(key = "perm_battery") {
            SetupCard(
                title = "4 · Batteria senza restrizioni",
                status = if (batteryUnrestricted) "Ottimizzazioni escluse" else "Ottimizzata",
                completed = batteryUnrestricted,
                detail = "Imposta “Nessuna restrizione” e consenti l’avvio automatico nelle impostazioni MIUI/HyperOS. Le voci disponibili dipendono dal dispositivo.",
                action = { SystemSettingsNavigator.requestIgnoreBatteryOptimizations(context) },
                secondaryAction = { SystemSettingsNavigator.openXiaomiAutoStartOrAppInfo(context) },
                secondaryLabel = "Avvio automatico",
                enabled = listenerEnabled
            )
        }
    }
}

data class SetupReadiness(
    val notificationsGranted: Boolean,
    val notificationListenerEnabled: Boolean,
    val batteryUnrestricted: Boolean
) {
    val isReady: Boolean
        get() = notificationsGranted && notificationListenerEnabled && batteryUnrestricted
}

fun readSetupReadiness(context: Context): SetupReadiness = SetupReadiness(
    notificationsGranted = hasNotificationPermission(context),
    notificationListenerEnabled = isNotificationListenerEnabled(context),
    batteryUnrestricted = ignoresBatteryOptimizations(context)
)

@Composable
private fun SetupCard(
    title: String,
    status: String,
    completed: Boolean,
    detail: String,
    action: () -> Unit,
    secondaryAction: (() -> Unit)? = null,
    secondaryLabel: String = "",
    enabled: Boolean = true
) {
    val badgeColor = if (completed) Color(0xFF34C759) else Color(0xFFF59E0B)
    DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = LiquidGlassPalette.PrimaryText,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(badgeColor.copy(alpha = 0.16f))
                        .border(0.75.dp, badgeColor.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(badgeColor)
                    )
                    Text(
                        text = status,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            LiquidGlassButton(
                onClick = action,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                style = if (completed) LiquidButtonStyle.Neutral else LiquidButtonStyle.Accent
            ) {
                Text(if (completed) "Verifica impostazione" else "Apri impostazione")
            }
            if (secondaryAction != null) {
                LiquidGlassButton(
                    onClick = secondaryAction,
                    modifier = Modifier.fillMaxWidth(),
                    outlined = true
                ) {
                    Text(secondaryLabel)
                }
            }
        }
    }
}

private fun hasNotificationPermission(context: Context): Boolean {
    val runtimeGranted =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val notificationsEnabled = context.getSystemService(NotificationManager::class.java)
        ?.areNotificationsEnabled() == true
    return runtimeGranted && notificationsEnabled
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    )
    return enabled?.contains(context.packageName) == true
}

private fun ignoresBatteryOptimizations(context: Context): Boolean {
    return context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) == true
}
