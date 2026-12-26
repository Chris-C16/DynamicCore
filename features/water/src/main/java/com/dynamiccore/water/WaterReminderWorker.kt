package com.dynamiccore.water

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.dynamiccore.core.DynamicCoreControlStore
import java.time.LocalDateTime

class WaterReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {
    override fun doWork(): Result {
        DynamicCoreControlStore.init(applicationContext)
        if (!DynamicCoreControlStore.isModuleEnabled(applicationContext, "water")) {
            WaterIslandNotifier(applicationContext).cancelReminder()
            WaterReminderScheduler.cancel(applicationContext)
            return Result.success()
        }
        val preferences = WaterPreferences(applicationContext)
        val snapshot = preferences.snapshot()
        if (!snapshot.remindersEnabled) {
            WaterIslandNotifier(applicationContext).cancelReminder()
            WaterReminderScheduler.cancel(applicationContext)
            return Result.success()
        }

        DynamicCoreControlStore.recordWakeup(applicationContext, "water")

        val now = LocalDateTime.now()
        val minuteOfDay = now.hour * 60 + now.minute
        val insideActiveWindow = minuteOfDay >= snapshot.activeStartMinute &&
            minuteOfDay < snapshot.activeEndMinute
        if (!insideActiveWindow) {
            WaterReminderScheduler.scheduleFollowingRun(applicationContext, snapshot, now)
            return Result.success()
        }

        val automations = DynamicCoreControlStore.automations.value
        if (automations.pauseWaterDuringLiveMatch && DynamicCoreControlStore.liveMatchActive.value) {
            WaterReminderScheduler.postponeDuringLiveMatch(applicationContext)
            return Result.success()
        }

        val quietOutsideHome = automations.quietWaterOutsideHome &&
            DynamicCoreControlStore.outsideHomeGeofence.value == true

        val currentSnapshot = if (snapshot.lastReminderAtMs > 0L && !snapshot.goalReached && !snapshot.missedDayNoticePending) {
            preferences.incrementIgnoredReminders(now.toLocalDate())
        } else {
            snapshot
        }

        if (currentSnapshot.missedDayNoticePending) {
            WaterIslandNotifier(applicationContext).postReminder(
                snapshot = currentSnapshot,
                missedYesterday = true,
                silentOutsideHome = quietOutsideHome
            )
            preferences.consumeMissedDayNotice()
            preferences.markReminderShown(now)
        } else if (!currentSnapshot.goalReached) {
            WaterIslandNotifier(applicationContext).postReminder(
                snapshot = currentSnapshot,
                missedYesterday = false,
                silentOutsideHome = quietOutsideHome
            )
            preferences.markReminderShown(now)
        }

        val updated = preferences.snapshot()
        WaterReminderScheduler.scheduleFollowingRun(
            context = applicationContext,
            snapshot = updated,
            now = LocalDateTime.now(),
            intervalMultiplier = if (quietOutsideHome) 2 else 1
        )
        return Result.success()
    }
}
