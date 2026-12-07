package com.dynamiccore.location

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import android.util.Log
import com.dynamiccore.core.DynamicCoreControlStore
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

object LocationWorkScheduler {
    private const val WORK_NAME = "dynamiccore_life360_fallback"

    fun scheduleFallback(context: Context) {
        val request = PeriodicWorkRequestBuilder<LocationPollWorker>(30, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelFallback(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

class LocationPollWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "location")) {
                LocationWorkScheduler.cancelFallback(applicationContext)
                return Result.success()
            }
            val pm = applicationContext.getSystemService(android.os.PowerManager::class.java)
            if (pm != null && (!pm.isInteractive || pm.isPowerSaveMode)) {
                return Result.success()
            }
            if (LocationPollingService.isRunning) return Result.success()
            val repository = Life360Repository.create(applicationContext)
            if (!repository.hasBearerToken() || repository.selectedCircleId().isNullOrBlank()) {
                return Result.success()
            }
            DynamicCoreControlStore.recordWakeup(applicationContext, "location")
            val snapshot = repository.refresh()
            val places = repository.places()
            val notifier = LocationIslandNotifier(applicationContext)
            notifier.publishSnapshot(snapshot, places)
            snapshot.transitions.forEach { transition ->
                notifier.publishTransition(snapshot, places, transition)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (exception: Exception) {
            Log.e("LocationPollWorker", "Background Life360 poll failed", exception)
            Result.retry()
        }
    }
}
