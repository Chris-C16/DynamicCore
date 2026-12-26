package com.dynamiccore.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LocationPollingService : Service() {
    private val serviceScope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.IO +
            CoroutineExceptionHandler { _, t ->
                Log.e("LocationPollingService", "Eccezione non gestita in LocationPollingService", t)
            }
    )
    private val jobLock = Any()
    private var startupJob: Job? = null
    private var pollingJob: Job? = null
    private lateinit var repository: Life360Repository

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isRunning) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    stopPolling()
                    updateStatus("In pausa a schermo spento")
                }
                Intent.ACTION_SCREEN_ON, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    if (isInteractiveNow()) {
                        startPolling()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = Life360Repository.create(applicationContext)
        ensureNotificationChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(this, screenStateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedViaFgs = intent != null && intent.action != ACTION_STOP
        if (intent?.action == ACTION_STOP || !DynamicCoreControlStore.isModuleEnabled(this, "location")) {
            if (startedViaFgs && !isRunning) {
                runCatching { startForeground(STATUS_NOTIFICATION_ID, buildStatusNotification("Monitoraggio attivo")) }
                stopServiceSilently(startId, startedAsForeground = true)
            } else {
                stopServiceSilently(startId)
            }
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_REFRESH && !isRunning) {
            // Se il modulo non è attivo in polling, soddisfa comunque il contratto startForeground() prima di fermare
            runCatching { startForeground(STATUS_NOTIFICATION_ID, buildStatusNotification("Monitoraggio attivo")) }
            stopServiceSilently(startId, startedAsForeground = true)
            return START_NOT_STICKY
        }

        if (intent == null) {
            stopServiceSilently(startId)
            return START_NOT_STICKY
        }

        val foregroundStarted = runCatching {
            startForeground(STATUS_NOTIFICATION_ID, buildStatusNotification("Monitoraggio attivo"))
            true
        }.onFailure { err ->
            Log.e(TAG, "Impossibile avviare LocationPollingService in foreground", err)
        }.getOrDefault(false)
        if (!foregroundStarted) {
            stopServiceSilently(startId, startedAsForeground = false)
            return START_NOT_STICKY
        }
        isRunning = true

        synchronized(jobLock) {
            startupJob?.cancel()
            startupJob = serviceScope.launch {
                val configured = runCatching {
                    repository.hasBearerToken() && !repository.selectedCircleId().isNullOrBlank()
                }.getOrDefault(false)
                if (!isRunning || !DynamicCoreControlStore.isModuleEnabled(this@LocationPollingService, "location")) {
                    return@launch
                }
                if (!configured) {
                    stopServiceSilently(startId, startedAsForeground = true)
                    return@launch
                }
                if (intent.action == ACTION_REFRESH) {
                    pollOnce()
                }
                if (isRunning && DynamicCoreControlStore.isModuleEnabled(this@LocationPollingService, "location")) {
                    startPolling()
                }
            }
        }
        return START_STICKY
    }

    private fun startPolling() {
        if (!isRunning || !DynamicCoreControlStore.isModuleEnabled(this, "location")) {
            stopPolling()
            return
        }
        if (!isInteractiveNow()) {
            stopPolling()
            updateStatus("In pausa a schermo spento")
            return
        }
        synchronized(jobLock) {
            if (pollingJob?.isActive == true) return
            pollingJob = serviceScope.launch {
                while (isActive && isInteractiveNow()) {
                    pollOnce()

                    if (!isInteractiveNow()) break
                    val baseWaitMinutes = try {
                        repository.pollIntervalMinutes()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (exception: Exception) {
                        Log.e(TAG, "Could not read polling interval", exception)
                        LocationSettingsStore.DEFAULT_POLL_INTERVAL_MINUTES
                    }
                    val waitMinutes = if (isPowerSaveActive()) {
                        baseWaitMinutes.coerceAtLeast(30)
                    } else {
                        baseWaitMinutes
                    }
                    delay(waitMinutes * 60_000L)
                }
                if (!isInteractiveNow() && isRunning) {
                    updateStatus("In pausa a schermo spento")
                }
            }
        }
    }

    private fun isInteractiveNow(): Boolean =
        getSystemService(PowerManager::class.java)?.isInteractive ?: true

    private fun isPowerSaveActive(): Boolean =
        getSystemService(PowerManager::class.java)?.isPowerSaveMode ?: false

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
        synchronized(jobLock) {
            startupJob?.cancel()
            startupJob = null
            pollingJob?.cancel()
            pollingJob = null
        }
    }

    private fun ensureNotificationChannel() {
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
        runCatching { unregisterReceiver(screenStateReceiver) }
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
            val appCtx = context.applicationContext
            if (!DynamicCoreControlStore.isModuleEnabled(appCtx, "location")) return
            val intent = Intent(appCtx, LocationPollingService::class.java).setAction(ACTION_START)
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure { err ->
                Log.w(TAG, "Impossibile avviare LocationPollingService", err)
            }
            LocationWorkScheduler.scheduleFallback(appCtx)
        }

        fun refreshNow(context: Context) {
            val appCtx = context.applicationContext
            if (!isRunning || !DynamicCoreControlStore.isModuleEnabled(appCtx, "location")) return
            val intent = Intent(appCtx, LocationPollingService::class.java).setAction(ACTION_REFRESH)
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure { err ->
                Log.w(TAG, "Impossibile richiedere refresh LocationPollingService", err)
            }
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
