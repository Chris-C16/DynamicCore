package com.dynamiccore.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LocationPollingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private lateinit var repository: Life360Repository

    override fun onCreate() {
        super.onCreate()
        repository = Life360Repository.create(applicationContext)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !DynamicCoreControlStore.isModuleEnabled(this, "location")) {
            stopServiceSilently(startId)
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_REFRESH && !isRunning) {
            // Se il modulo non è attivo in polling, non mostrare notifiche di servizio o errore
            stopServiceSilently(startId, startedAsForeground = true)
            return START_NOT_STICKY
        }

        if (intent == null) {
            stopServiceSilently(startId)
            return START_NOT_STICKY
        }

        startForeground(STATUS_NOTIFICATION_ID, buildStatusNotification("Monitoraggio attivo"))
        isRunning = true

        serviceScope.launch {
            val configured = runCatching {
                repository.hasBearerToken() && !repository.selectedCircleId().isNullOrBlank()
            }.getOrDefault(false)
            if (!configured) {
                stopServiceSilently(startId, startedAsForeground = true)
                return@launch
            }
            if (intent.action == ACTION_REFRESH) {
                pollOnce()
            }
            startPolling()
        }
        return START_STICKY
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = serviceScope.launch {
            while (isActive) {
                pollOnce()

                val waitMinutes = try {
                    repository.pollIntervalMinutes()
                } catch (exception: Exception) {
                    Log.e(TAG, "Could not read polling interval", exception)
                    LocationSettingsStore.DEFAULT_POLL_INTERVAL_MINUTES
                }
                delay(waitMinutes * 60_000L)
            }
        }
    }

    private suspend fun pollOnce() {
        try {
            if (!repository.hasBearerToken() || repository.selectedCircleId().isNullOrBlank()) {
                stopServiceSilently(startedAsForeground = isRunning)
                return
            }
            DynamicCoreControlStore.recordWakeup(applicationContext, "location")
            val snapshot = repository.refresh()
            val places = repository.places()
            val notifier = LocationIslandNotifier(this)
            notifier.publishSnapshot(snapshot, places)
            snapshot.transitions.forEach { transition ->
                notifier.publishTransition(snapshot, places, transition)
            }
            updateStatus(
                if (snapshot.transitions.isEmpty()) {
                    "Ultimo aggiornamento completato"
                } else {
                    "${snapshot.transitions.size} transizioni rilevate"
                }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (illegalState: IllegalStateException) {
            Log.w(TAG, "Life360 polling skipped: ${illegalState.message}")
            stopServiceSilently(startedAsForeground = isRunning)
        } catch (exception: Exception) {
            Log.e(TAG, "Life360 polling failed", exception)
        }
    }

    private fun stopServiceSilently(startId: Int? = null, startedAsForeground: Boolean = isRunning) {
        stopPolling()
        isRunning = false
        if (startedAsForeground) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        }
        getSystemService(NotificationManager::class.java)?.cancel(STATUS_NOTIFICATION_ID)
        if (startId != null) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Life360 monitoraggio",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Stato del polling locale dei luoghi"
                setShowBadge(false)
            }
        )
    }

    private fun buildStatusNotification(status: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.dynamiccore.core.R.drawable.ic_dynamiccore_stat)
            .setContentTitle("DynamicCore · Life360")
            .setContentText(status)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun updateStatus(status: String) {
        getSystemService(NotificationManager::class.java)
            ?.notify(STATUS_NOTIFICATION_ID, buildStatusNotification(status))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopPolling()
        serviceScope.cancel()
        isRunning = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LocationPolling"
        private const val CHANNEL_ID = "dynamiccore_location_polling"
        private const val STATUS_NOTIFICATION_ID = 7910
        private const val LOCATION_ALERT_DURATION_MS = 6_000L
        const val ACTION_START = "com.dynamiccore.location.action.START"
        const val ACTION_STOP = "com.dynamiccore.location.action.STOP"
        const val ACTION_REFRESH = "com.dynamiccore.location.action.REFRESH"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            if (!DynamicCoreControlStore.isModuleEnabled(context, "location")) return
            val intent = Intent(context, LocationPollingService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
            LocationWorkScheduler.scheduleFallback(context)
        }

        fun refreshNow(context: Context) {
            if (!isRunning || !DynamicCoreControlStore.isModuleEnabled(context, "location")) return
            val intent = Intent(context, LocationPollingService::class.java).setAction(ACTION_REFRESH)
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelNotificationIfIdle(context: Context) {
            if (isRunning) return
            context.applicationContext.getSystemService(NotificationManager::class.java)
                ?.cancel(STATUS_NOTIFICATION_ID)
        }

        fun stop(context: Context) {
            LocationWorkScheduler.cancelFallback(context)
            context.applicationContext.getSystemService(NotificationManager::class.java)
                ?.cancel(STATUS_NOTIFICATION_ID)
            if (isRunning) {
                val intent = Intent(context, LocationPollingService::class.java).setAction(ACTION_STOP)
                runCatching { context.startService(intent) }
            }
        }
    }
}
