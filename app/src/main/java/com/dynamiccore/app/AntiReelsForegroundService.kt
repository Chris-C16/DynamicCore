package com.dynamiccore.app

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dynamiccore.core.DynamicCoreControlStore
import com.dynamiccore.core.HyperIslandCoordinator
import com.dynamiccore.core.HyperIslandNotificationRouter
import com.dynamiccore.core.HyperIslandState
import com.dynamiccore.core.IslandContent
import com.livematch.island.island.MatchIslandForegroundService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AntiReelsForegroundService : Service() {

    companion object {
        private const val FOREGROUND_NOTIFICATION_ID = HyperIslandCoordinator.NOTIFICATION_ID
        const val ACTION_SYNC = "com.dynamiccore.app.anti_reels.ACTION_SYNC"
        const val ACTION_STOP = "com.dynamiccore.app.anti_reels.ACTION_STOP"
        const val EXTRA_FORCE_SELECT = "extra_force_select"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun shouldRunForeground(
            context: Context,
            islandState: HyperIslandState = HyperIslandCoordinator.shared.state.value
        ): Boolean {
            val appCtx = context.applicationContext
            if (!DynamicCoreControlStore.isModuleEnabled(appCtx, AntiReelsIslandNotifier.MODULE_ID)) {
                return false
            }
            val musicPlaying = (islandState.moduleContent["lyrics"] as? IslandContent.Music)?.isPlaying == true
            val footballLive = islandState.moduleContent.containsKey("football") ||
                MatchIslandForegroundService.isRunning
            return !musicPlaying && !footballLive
        }

        fun syncNow(context: Context, forceSelect: Boolean = false) {
            val appCtx = context.applicationContext
            if (!DynamicCoreControlStore.isModuleEnabled(appCtx, AntiReelsIslandNotifier.MODULE_ID) ||
                !shouldRunForeground(appCtx)
            ) {
                runCatching { appCtx.stopService(Intent(appCtx, AntiReelsForegroundService::class.java)) }
                if (forceSelect && DynamicCoreControlStore.isModuleEnabled(appCtx, AntiReelsIslandNotifier.MODULE_ID)) {
                    AntiReelsPreferences.refreshServiceStatus(appCtx)
                    AntiReelsIslandNotifier(appCtx).publishState(
                        state = AntiReelsPreferences.state.value,
                        forceSelect = true
                    )
                }
                return
            }
            val intent = Intent(appCtx, AntiReelsForegroundService::class.java).apply {
                action = ACTION_SYNC
                putExtra(EXTRA_FORCE_SELECT, forceSelect)
            }
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (_: Throwable) {
                runCatching { appCtx.startService(intent) }.onFailure {
                    AntiReelsPreferences.refreshServiceStatus(appCtx)
                    AntiReelsIslandNotifier(appCtx).publishState(
                        state = AntiReelsPreferences.state.value,
                        forceSelect = forceSelect
                    )
                }
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            runCatching { appCtx.stopService(Intent(appCtx, AntiReelsForegroundService::class.java)) }
        }
    }

    private val serviceScope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.IO +
            CoroutineExceptionHandler { _, t ->
                Log.e("AntiReelsFGS", "Eccezione non gestita in AntiReelsForegroundService", t)
            }
    )
    private var syncJob: Job? = null
    private lateinit var notifier: AntiReelsIslandNotifier
    private var isForegroundActive = false

    override fun onCreate() {
        super.onCreate()
        DynamicCoreControlStore.init(this)
        AntiReelsPreferences.init(this)
        notifier = AntiReelsIslandNotifier(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForegroundStarted()
        if (intent?.action == ACTION_STOP || !shouldRunForeground(this)) {
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }

        val forceSelect = intent?.getBooleanExtra(EXTRA_FORCE_SELECT, false) ?: false
        val hasOtherRendered = HyperIslandNotificationRouter.shared.currentRenderedNotification() != null
        val effectiveForceSelect = forceSelect || !hasOtherRendered
        syncJob?.cancel()
        syncJob = serviceScope.launch {
            AntiReelsPreferences.refreshServiceStatus(applicationContext)
            val state = AntiReelsPreferences.state.value
            notifier.publishState(state, forceSelect = effectiveForceSelect)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        isForegroundActive = false
        syncJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureForegroundStarted() {
        if (isForegroundActive) return
        val initialNotif = HyperIslandNotificationRouter.shared.currentRenderedNotification()
            ?: notifier.buildInstantForegroundNotification(AntiReelsPreferences.state.value)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            FOREGROUND_NOTIFICATION_ID,
            initialNotif,
            serviceType
        )
        isForegroundActive = true
        isRunning = true
    }

    private fun stopForegroundAndSelf() {
        isRunning = false
        val moduleEnabled = DynamicCoreControlStore.isModuleEnabled(this, AntiReelsIslandNotifier.MODULE_ID)
        if (!moduleEnabled) {
            notifier.cancelIsland()
        }
        val hasActiveOtherNotification = HyperIslandNotificationRouter.shared.currentRenderedNotification() != null
        if (isForegroundActive) {
            val stopMode = if (hasActiveOtherNotification) {
                STOP_FOREGROUND_DETACH
            } else {
                STOP_FOREGROUND_REMOVE
            }
            stopForeground(stopMode)
            isForegroundActive = false
        }
        if (!moduleEnabled && !hasActiveOtherNotification) {
            getSystemService(NotificationManager::class.java)?.cancel(FOREGROUND_NOTIFICATION_ID)
        }
        stopSelf()
    }
}
