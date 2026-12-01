package com.dynamiccore.onboarding

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dynamiccore.core.DynamicGlassCard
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
        if (
            !notificationGranted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !autoPromptIssued
        ) {
            autoPromptIssued = true
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LazyColumn(
        modifier = modifier.statusBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Configurazione iniziale",
                style = MaterialTheme.typography.headlineSmall,
                color = LiquidGlassPalette.PrimaryText
            )
            Text(
                "Completa questi passaggi in ordine per mantenere DynamicCore attivo su HyperOS.",
                style = MaterialTheme.typography.bodyMedium,
                color = LiquidGlassPalette.SecondaryText
            )
        }
        item {
            SetupCard(
                title = "1 · Notifiche",
                status = if (notificationGranted) "Concesse" else "Da concedere",
                detail = "Permette all’app di pubblicare e aggiornare la HyperIsland.",
                action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    { requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
                } else {
                    { SystemSettingsNavigator.openAppInfoSettings(context) }
                }
            )
        }
        item {
            SetupCard(
                title = "2 · Impostazioni limitate",
                status = when {
                    listenerEnabled -> "Completato"
                    limitedSettingsVisited -> "Informazioni app aperte"
                    else -> "Da verificare su HyperOS"
                },
                detail = "Apri Informazioni app. Per un APK installato fuori dallo store abilita “Consenti impostazioni limitate”; controlla anche “Altri permessi” e “Sospendi l’attività dell’app se inutilizzata”.",
                action = {
                    limitedSettingsVisited = true
                    SystemSettingsNavigator.openAppInfoSettings(context)
                },
                enabled = notificationGranted || listenerEnabled
            )
        }
        item {
            SetupCard(
                title = "3 · Accesso alle notifiche",
                status = if (listenerEnabled) "Attivo" else "Da attivare",
                detail = "Abilita l’unica voce DynamicCore nella schermata di accesso alle notifiche.",
                action = { SystemSettingsNavigator.openNotificationListenerSettings(context) },
                enabled = limitedSettingsVisited || listenerEnabled
            )
        }
        item {
            SetupCard(
                title = "4 · Batteria senza restrizioni",
                status = if (batteryUnrestricted) "Ottimizzazioni escluse" else "Ottimizzata",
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
    detail: String,
    action: () -> Unit,
    secondaryAction: (() -> Unit)? = null,
    secondaryLabel: String = "",
    enabled: Boolean = true
) {
    DynamicGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(status, style = MaterialTheme.typography.labelLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            LiquidGlassButton(onClick = action, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
                Text("Apri impostazione")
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
    val runtimeGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val notificationsEnabled = context.getSystemService(NotificationManager::class.java)
        ?.areNotificationsEnabled() == true
    return runtimeGranted && notificationsEnabled
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ).orEmpty()
    val expected = ComponentName(
        context.packageName,
        "com.dynamiccore.app.DynamicCoreNotificationListenerService"
    )
    return enabled.split(':').any { entry ->
        ComponentName.unflattenFromString(entry) == expected
    }
}

private fun ignoresBatteryOptimizations(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    return context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) == true
}
