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
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

object LocationWorkScheduler {
    private const val WORK_NAME = "dynamiccore_life360_fallback"

    fun scheduleFallback(context: Context) {
        val request = PeriodicWorkRequestBuilder<LocationPollWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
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
            if (LocationPollingService.isRunning) return Result.success()
            val repository = Life360Repository.create(applicationContext)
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
