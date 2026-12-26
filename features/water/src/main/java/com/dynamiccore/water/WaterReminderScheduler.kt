package com.dynamiccore.water

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.dynamiccore.core.DynamicCoreControlStore
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object WaterReminderScheduler {
    private const val UNIQUE_WORK_NAME = "dynamiccore_water_reminders"
    private const val SNOOZE_DURATION_MINUTES = 30L
    private const val LIVE_MATCH_POSTPONE_MINUTES = 15L

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    fun ensureScheduled(context: Context) {
        val appContext = context.applicationContext
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "water")) {
            cancel(appContext)
            return
        }
        val snapshot = WaterPreferences(appContext).snapshot()
        if (!snapshot.remindersEnabled) {
            cancel(appContext)
            return
        }
        enqueue(appContext, delayUntilNext(snapshot, LocalDateTime.now()), ExistingWorkPolicy.KEEP)
    }

    fun reschedule(context: Context) {
        val appContext = context.applicationContext
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "water")) {
            cancel(appContext)
            return
        }
        val snapshot = WaterPreferences(appContext).snapshot()
        if (!snapshot.remindersEnabled) {
            cancel(appContext)
            return
        }
        enqueue(appContext, delayUntilNext(snapshot, LocalDateTime.now()), ExistingWorkPolicy.REPLACE)
    }

    fun snooze(context: Context, minutes: Long = SNOOZE_DURATION_MINUTES) {
        val appContext = context.applicationContext
        if (!DynamicCoreControlStore.isModuleEnabled(appContext, "water")) {
            cancel(appContext)
            return
        }
        val snapshot = WaterPreferences(appContext).snapshot()
        if (!snapshot.remindersEnabled) {
            cancel(appContext)
            return
        }
        enqueue(
            appContext,
            TimeUnit.MINUTES.toMillis(minutes.coerceAtLeast(1L)),
            ExistingWorkPolicy.REPLACE
        )
    }

    internal fun postponeDuringLiveMatch(context: Context) {
        snooze(context, LIVE_MATCH_POSTPONE_MINUTES)
    }

    internal fun scheduleFollowingRun(
        context: Context,
        snapshot: WaterSnapshot,
        now: LocalDateTime,
        intervalMultiplier: Int = 1
    ) {
        if (!snapshot.remindersEnabled || !DynamicCoreControlStore.isModuleEnabled(context, "water")) return
        enqueue(
            context.applicationContext,
            delayUntilNext(snapshot, now, intervalMultiplier),
            ExistingWorkPolicy.APPEND_OR_REPLACE
        )
    }

    private fun enqueue(context: Context, delayMs: Long, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<WaterReminderWorker>()
            .setInitialDelay(delayMs.coerceAtLeast(1_000L), TimeUnit.MILLISECONDS)
            .setConstraints(
                androidx.work.Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
    }

    private fun delayUntilNext(
        snapshot: WaterSnapshot,
        now: LocalDateTime,
        intervalMultiplier: Int = 1
    ): Long {
        val start = now.toLocalDate().atStartOfDay().plusMinutes(snapshot.activeStartMinute.toLong())
        val end = now.toLocalDate().atStartOfDay().plusMinutes(snapshot.activeEndMinute.toLong())
        if (now.isBefore(start)) return Duration.between(now, start).toMillis()
        if (!now.isBefore(end)) {
            val nextStart = now.toLocalDate().plusDays(1).atStartOfDay()
                .plusMinutes(snapshot.activeStartMinute.toLong())
            return Duration.between(now, nextStart).toMillis()
        }
        if (snapshot.missedDayNoticePending) return 1_000L
        if (snapshot.goalReached) {
            val nextStart = now.toLocalDate().plusDays(1).atStartOfDay()
                .plusMinutes(snapshot.activeStartMinute.toLong())
            return Duration.between(now, nextStart).toMillis()
        }

        val lastReminder = snapshot.lastReminderAtMs
        val effectiveIntervalMinutes = snapshot.reminderIntervalMinutes.toLong() * intervalMultiplier.coerceAtLeast(1)
        val rawNextReminder = if (lastReminder > 0L) {
            LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(lastReminder),
                ZoneId.systemDefault()
            ).plusMinutes(effectiveIntervalMinutes)
        } else {
            now.plusMinutes(effectiveIntervalMinutes)
        }
        val nextReminder = if (rawNextReminder.isAfter(now)) {
            rawNextReminder
        } else {
            now.plusMinutes(effectiveIntervalMinutes)
        }
        val nextRun = if (nextReminder.isBefore(end)) {
            nextReminder
        } else {
            now.toLocalDate().plusDays(1).atStartOfDay()
                .plusMinutes(snapshot.activeStartMinute.toLong())
        }
        return Duration.between(now, nextRun).toMillis().coerceAtLeast(1_000L)
    }
}
