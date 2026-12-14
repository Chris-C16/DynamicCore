package com.dynamiccore.water

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.roundToInt

data class WaterSettings(
    val goalMl: Int = WaterPreferences.DEFAULT_GOAL_ML,
    val weightKg: Float? = null,
    val activeStartMinute: Int = 8 * 60,
    val activeEndMinute: Int = 23 * 60,
    val reminderIntervalMinutes: Int = 60,
    val remindersEnabled: Boolean = true
)

data class WaterSnapshot(
    val date: LocalDate,
    val intakeMl: Int,
    val goalMl: Int,
    val weightKg: Float?,
    val activeStartMinute: Int,
    val activeEndMinute: Int,
    val reminderIntervalMinutes: Int,
    val remindersEnabled: Boolean,
    val streakDays: Int,
    val missedDayNoticePending: Boolean,
    val lastReminderAtMs: Long,
    val ignoredRemindersCount: Int = 0,
    val lostStreakDays: Int = 0
) {
    val goalReached: Boolean
        get() = intakeMl >= goalMl

    val progress: Float
        get() = (intakeMl.toFloat() / goalMl.coerceAtLeast(1)).coerceIn(0f, 1f)
}

class WaterPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun snapshot(today: LocalDate = LocalDate.now()): WaterSnapshot = synchronized(lock) {
        rollOverIfNeeded(today)
        completeGoalIfReached(today)
        readSnapshot(today).also { mutableSnapshots.value = it }
    }

    fun addIntake(amountMl: Int, today: LocalDate = LocalDate.now()): WaterSnapshot {
        require(amountMl in 1..MAX_SINGLE_INTAKE_ML) { "Quantità d'acqua non valida" }
        return synchronized(lock) {
            rollOverIfNeeded(today)
            val newIntake = preferences.getInt(KEY_INTAKE_ML, 0) + amountMl
            val goalMl = preferences.getInt(KEY_GOAL_ML, DEFAULT_GOAL_ML)
            preferences.edit().apply {
                putInt(KEY_INTAKE_ML, newIntake)
                putInt(KEY_IGNORED_REMINDERS, 0)
                if (newIntake >= goalMl) {
                    putInt(KEY_LOST_STREAK_DAYS, 0)
                    putBoolean(KEY_MISSED_DAY_NOTICE, false)
                }
            }.apply()
            completeGoalIfReached(today)
            readSnapshot(today).also { mutableSnapshots.value = it }
        }
    }

    fun resetTodayIntake(today: LocalDate = LocalDate.now()): WaterSnapshot = synchronized(lock) {
        rollOverIfNeeded(today)
        val completedToday = preferences.getString(KEY_COMPLETED_DATE, null) == today.toString()
        preferences.edit().apply {
            putInt(KEY_INTAKE_ML, 0)
            putInt(KEY_IGNORED_REMINDERS, 0)
            if (completedToday) {
                remove(KEY_COMPLETED_DATE)
                putInt(KEY_STREAK_DAYS, (preferences.getInt(KEY_STREAK_DAYS, 0) - 1).coerceAtLeast(0))
            }
        }.apply()
        readSnapshot(today).also { mutableSnapshots.value = it }
    }

    fun saveSettings(settings: WaterSettings, today: LocalDate = LocalDate.now()): WaterSnapshot {
        require(settings.goalMl in MIN_GOAL_ML..MAX_GOAL_ML) { "Obiettivo giornaliero non valido" }
        require(settings.weightKg == null || settings.weightKg in MIN_WEIGHT_KG..MAX_WEIGHT_KG) {
            "Peso non valido"
        }
        require(settings.activeStartMinute in 0 until MINUTES_PER_DAY) { "Orario iniziale non valido" }
        require(settings.activeEndMinute in 1..MINUTES_PER_DAY) { "Orario finale non valido" }
        require(settings.activeStartMinute < settings.activeEndMinute) {
            "L'orario finale deve essere successivo a quello iniziale"
        }
        require(settings.reminderIntervalMinutes in REMINDER_INTERVALS) {
            "Frequenza promemoria non valida"
        }

        return synchronized(lock) {
            rollOverIfNeeded(today)
            preferences.edit()
                .putInt(KEY_GOAL_ML, settings.goalMl)
                .putFloat(KEY_WEIGHT_KG, settings.weightKg ?: 0f)
                .putInt(KEY_ACTIVE_START, settings.activeStartMinute)
                .putInt(KEY_ACTIVE_END, settings.activeEndMinute)
                .putInt(KEY_INTERVAL_MINUTES, settings.reminderIntervalMinutes)
                .putBoolean(KEY_REMINDERS_ENABLED, settings.remindersEnabled)
                .apply()
            completeGoalIfReached(today)
            readSnapshot(today).also { mutableSnapshots.value = it }
        }
    }

    fun markReminderShown(at: LocalDateTime = LocalDateTime.now()) = synchronized(lock) {
        preferences.edit().putLong(KEY_LAST_REMINDER_AT, at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()).apply()
        mutableSnapshots.value = readSnapshot(LocalDate.now())
    }

    fun consumeMissedDayNotice() = synchronized(lock) {
        preferences.edit().putBoolean(KEY_MISSED_DAY_NOTICE, false).apply()
        mutableSnapshots.value = readSnapshot(LocalDate.now())
    }

    fun incrementIgnoredReminders(today: LocalDate = LocalDate.now()): WaterSnapshot = synchronized(lock) {
        rollOverIfNeeded(today)
        val next = (preferences.getInt(KEY_IGNORED_REMINDERS, 0) + 1).coerceAtMost(99)
        preferences.edit().putInt(KEY_IGNORED_REMINDERS, next).apply()
        readSnapshot(today).also { mutableSnapshots.value = it }
    }

    fun resetIgnoredReminders(today: LocalDate = LocalDate.now()): WaterSnapshot = synchronized(lock) {
        rollOverIfNeeded(today)
        preferences.edit().putInt(KEY_IGNORED_REMINDERS, 0).apply()
        readSnapshot(today).also { mutableSnapshots.value = it }
    }

    fun exportBackupJson(today: LocalDate = LocalDate.now()): JSONObject = synchronized(lock) {
        rollOverIfNeeded(today)
        val snap = readSnapshot(today)
        JSONObject().apply {
            put("date", snap.date.toString())
            put("intakeMl", snap.intakeMl)
            put("goalMl", snap.goalMl)
            put("weightKg", snap.weightKg?.toDouble() ?: JSONObject.NULL)
            put("activeStartMinute", snap.activeStartMinute)
            put("activeEndMinute", snap.activeEndMinute)
            put("reminderIntervalMinutes", snap.reminderIntervalMinutes)
            put("remindersEnabled", snap.remindersEnabled)
            put("streakDays", snap.streakDays)
            put("completedDate", preferences.getString(KEY_COMPLETED_DATE, null) ?: JSONObject.NULL)
            put("lostStreakDays", snap.lostStreakDays)
            put("ignoredRemindersCount", snap.ignoredRemindersCount)
        }
    }

    fun importBackupJson(obj: JSONObject, today: LocalDate = LocalDate.now()): WaterSnapshot = synchronized(lock) {
        val goalMl = obj.optInt("goalMl", DEFAULT_GOAL_ML).coerceIn(MIN_GOAL_ML, MAX_GOAL_ML)
        val weightKg = if (obj.isNull("weightKg")) {
            0f
        } else {
            obj.optDouble("weightKg", 0.0).toFloat()
                .takeIf { it in MIN_WEIGHT_KG..MAX_WEIGHT_KG } ?: 0f
        }
        val activeStart = obj.optInt("activeStartMinute", 8 * 60).coerceIn(0, MINUTES_PER_DAY - 2)
        val activeEnd = obj.optInt("activeEndMinute", 23 * 60).coerceIn(activeStart + 1, MINUTES_PER_DAY)
        val rawInterval = obj.optInt("reminderIntervalMinutes", 60)
        val interval = if (rawInterval in REMINDER_INTERVALS) rawInterval else 60
        val remindersEnabled = obj.optBoolean("remindersEnabled", true)
        val streakDays = obj.optInt("streakDays", 0).coerceAtLeast(0)
        val lostStreakDays = obj.optInt("lostStreakDays", 0).coerceAtLeast(0)
        val ignoredCount = obj.optInt("ignoredRemindersCount", 0).coerceIn(0, 99)
        val intakeMl = obj.optInt("intakeMl", 0).coerceIn(0, MAX_GOAL_ML * 2)
        val storedDate = obj.optString("date", today.toString()).takeIf { it.isNotBlank() } ?: today.toString()
        val completedDate = obj.optString("completedDate", "").takeIf { it.isNotBlank() && it != "null" }

        preferences.edit().apply {
            putString(KEY_DATE, storedDate)
            putInt(KEY_INTAKE_ML, intakeMl)
            putInt(KEY_GOAL_ML, goalMl)
            putFloat(KEY_WEIGHT_KG, weightKg)
            putInt(KEY_ACTIVE_START, activeStart)
            putInt(KEY_ACTIVE_END, activeEnd)
            putInt(KEY_INTERVAL_MINUTES, interval)
            putBoolean(KEY_REMINDERS_ENABLED, remindersEnabled)
            putInt(KEY_STREAK_DAYS, streakDays)
            putInt(KEY_LOST_STREAK_DAYS, lostStreakDays)
            putInt(KEY_IGNORED_REMINDERS, ignoredCount)
            if (completedDate != null) putString(KEY_COMPLETED_DATE, completedDate) else remove(KEY_COMPLETED_DATE)
        }.apply()

        rollOverIfNeeded(today)
        completeGoalIfReached(today)
        readSnapshot(today).also { mutableSnapshots.value = it }
    }

    private fun rollOverIfNeeded(today: LocalDate) {
        val todayText = today.toString()
        val storedDayText = preferences.getString(KEY_DATE, null)
        if (storedDayText == null) {
            preferences.edit()
                .putString(KEY_DATE, todayText)
                .putInt(KEY_INTAKE_ML, 0)
                .putInt(KEY_STREAK_DAYS, 0)
                .putBoolean(KEY_MISSED_DAY_NOTICE, false)
                .apply()
            return
        }
        val storedDay = runCatching { LocalDate.parse(storedDayText) }.getOrNull()
        if (storedDay == null) {
            preferences.edit()
                .putString(KEY_DATE, todayText)
                .putInt(KEY_INTAKE_ML, 0)
                .putInt(KEY_STREAK_DAYS, 0)
                .putBoolean(KEY_MISSED_DAY_NOTICE, false)
                .putLong(KEY_LAST_REMINDER_AT, 0L)
                .apply()
            return
        }
        if (!storedDay.isBefore(today)) return

        val wasYesterday = storedDay == today.minusDays(1)
        val reachedGoal = preferences.getInt(KEY_INTAKE_ML, 0) >= preferences.getInt(KEY_GOAL_ML, DEFAULT_GOAL_ML) ||
            preferences.getString(KEY_COMPLETED_DATE, null) == storedDayText
        val missedYesterday = wasYesterday && !reachedGoal
        val previousStreak = preferences.getInt(KEY_STREAK_DAYS, 0)
        val lostStreak = if (!reachedGoal && previousStreak > 0) previousStreak else 0
        val nextStreak = if (wasYesterday && reachedGoal) previousStreak else 0
        preferences.edit()
            .putString(KEY_DATE, todayText)
            .putInt(KEY_INTAKE_ML, 0)
            .putInt(KEY_STREAK_DAYS, nextStreak)
            .putBoolean(KEY_MISSED_DAY_NOTICE, missedYesterday)
            .putInt(KEY_LOST_STREAK_DAYS, lostStreak)
            .putInt(KEY_IGNORED_REMINDERS, 0)
            .putLong(KEY_LAST_REMINDER_AT, 0L)
            .apply()
    }

    private fun completeGoalIfReached(today: LocalDate) {
        val todayText = today.toString()
        if (preferences.getInt(KEY_INTAKE_ML, 0) < preferences.getInt(KEY_GOAL_ML, DEFAULT_GOAL_ML) ||
            preferences.getString(KEY_COMPLETED_DATE, null) == todayText
        ) {
            return
        }
        val yesterdayText = today.minusDays(1).toString()
        val previousCompletion = preferences.getString(KEY_COMPLETED_DATE, null)
        val currentStreak = preferences.getInt(KEY_STREAK_DAYS, 0)
        val nextStreak = if (previousCompletion == yesterdayText) currentStreak + 1 else 1
        preferences.edit()
            .putString(KEY_COMPLETED_DATE, todayText)
            .putInt(KEY_STREAK_DAYS, nextStreak)
            .apply()
    }

    private fun readSnapshot(today: LocalDate): WaterSnapshot {
        val rawWeight = preferences.getFloat(KEY_WEIGHT_KG, 0f)
        return WaterSnapshot(
            date = today,
            intakeMl = preferences.getInt(KEY_INTAKE_ML, 0),
            goalMl = preferences.getInt(KEY_GOAL_ML, DEFAULT_GOAL_ML),
            weightKg = rawWeight.takeIf { it > 0f },
            activeStartMinute = preferences.getInt(KEY_ACTIVE_START, 8 * 60),
            activeEndMinute = preferences.getInt(KEY_ACTIVE_END, 23 * 60),
            reminderIntervalMinutes = preferences.getInt(KEY_INTERVAL_MINUTES, 60),
            remindersEnabled = preferences.getBoolean(KEY_REMINDERS_ENABLED, true),
            streakDays = preferences.getInt(KEY_STREAK_DAYS, 0),
            missedDayNoticePending = preferences.getBoolean(KEY_MISSED_DAY_NOTICE, false),
            lastReminderAtMs = preferences.getLong(KEY_LAST_REMINDER_AT, 0L),
            ignoredRemindersCount = preferences.getInt(KEY_IGNORED_REMINDERS, 0),
            lostStreakDays = preferences.getInt(KEY_LOST_STREAK_DAYS, 0)
        )
    }

    companion object {
        const val DEFAULT_GOAL_ML = 2_000
        const val MIN_GOAL_ML = 250
        const val MAX_GOAL_ML = 10_000
        const val MAX_SINGLE_INTAKE_ML = 5_000
        const val MIN_WEIGHT_KG = 20f
        const val MAX_WEIGHT_KG = 400f
        val REMINDER_INTERVALS = setOf(60, 90, 120)

        private const val PREFERENCES_NAME = "dynamiccore_water"
        private const val KEY_DATE = "date"
        private const val KEY_INTAKE_ML = "intake_ml"
        private const val KEY_GOAL_ML = "goal_ml"
        private const val KEY_WEIGHT_KG = "weight_kg"
        private const val KEY_ACTIVE_START = "active_start"
        private const val KEY_ACTIVE_END = "active_end"
        private const val KEY_INTERVAL_MINUTES = "interval_minutes"
        private const val KEY_REMINDERS_ENABLED = "reminders_enabled"
        private const val KEY_STREAK_DAYS = "streak_days"
        private const val KEY_COMPLETED_DATE = "completed_date"
        private const val KEY_MISSED_DAY_NOTICE = "missed_day_notice"
        private const val KEY_LAST_REMINDER_AT = "last_reminder_at"
        private const val KEY_IGNORED_REMINDERS = "ignored_reminders"
        private const val KEY_LOST_STREAK_DAYS = "lost_streak_days"
        private const val MINUTES_PER_DAY = 24 * 60
        private val lock = Any()
        private val mutableSnapshots = MutableStateFlow<WaterSnapshot?>(null)
        val snapshots: StateFlow<WaterSnapshot?> = mutableSnapshots.asStateFlow()

        fun goalFromWeight(weightKg: Float): Int {
            require(weightKg in MIN_WEIGHT_KG..MAX_WEIGHT_KG) { "Peso non valido" }
            return (weightKg * 33f).roundToInt().coerceIn(MIN_GOAL_ML, MAX_GOAL_ML)
        }

        fun parseTime(value: String): Int? {
            val normalized = value.trim()
            if (normalized == "24:00") return MINUTES_PER_DAY
            val time = runCatching { LocalTime.parse(normalized) }.getOrNull() ?: return null
            return time.hour * 60 + time.minute
        }

        fun formatTime(minuteOfDay: Int): String {
            val bounded = minuteOfDay.coerceIn(0, MINUTES_PER_DAY)
            return "%02d:%02d".format(bounded / 60, bounded % 60)
        }
    }
}
