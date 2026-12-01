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
        if (intent?.action == ACTION_STOP) {
            stopPolling()
            isRunning = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        startForeground(STATUS_NOTIFICATION_ID, buildStatusNotification("Monitoraggio attivo"))
        isRunning = true
        if (intent?.action == ACTION_REFRESH) {
            serviceScope.launch { pollOnce() }
        }
        startPolling()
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
        } catch (exception: Exception) {
            Log.e(TAG, "Life360 polling failed", exception)
            updateStatus("Errore di aggiornamento: ${exception.message ?: "errore sconosciuto"}")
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
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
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
            val intent = Intent(context, LocationPollingService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
            LocationWorkScheduler.scheduleFallback(context)
        }

        fun refreshNow(context: Context) {
            val intent = Intent(context, LocationPollingService::class.java).setAction(ACTION_REFRESH)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationPollingService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
            LocationWorkScheduler.cancelFallback(context)
        }
    }
}
